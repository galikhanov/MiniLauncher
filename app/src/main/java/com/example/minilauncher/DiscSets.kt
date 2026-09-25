package com.example.minilauncher

import java.io.File
import java.io.IOException

/*
 * Games made of several files: an m3u playlist standing for a set of discs,
 * and a cue sheet standing for the track files it names. A game list shows
 * the file that stands for the set and hides the files it names
 * (GameLibrary.kt), so a two-disc game is one row and a Redump cue is not
 * followed by its twenty bins. The scraper looks a playlist up through its
 * first disc (MetadataScraper.kt): libretro's databases know discs, never
 * playlists. The game screen's Files lists the whole set (gameFiles).
 */

/** Whether [file] is a playlist or cue sheet - one that names the files it stands for. */
fun isDiscSet(file: File): Boolean = file.extension.lowercase() in DiscSetExtensions

private val DiscSetExtensions = setOf("m3u", "cue")

/**
 * The names of the files [set] refers to, in its order, without any folder.
 * A playlist's entries are relative paths that are not reliably right
 * (RetroArch resolves them against the playlist's folder, and a hand-written
 * one often carries a folder that is not there), so what a set stands for is
 * looked for by name, beside the set. Unreadable, or not a set: empty.
 */
fun discSetMembers(set: File): List<String> {
    val lines = try {
        set.readLines()
    } catch (e: IOException) {
        return emptyList()
    }
    val entries = when (set.extension.lowercase()) {
        // RetroArch's playlist form: a path, optionally followed by `|label`
        "m3u" -> lines.map { it.trimStart('﻿').trim().substringBefore('|').trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
        "cue" -> lines.mapNotNull { line ->
            CueFileLine.find(line)?.let { it.groups[1]?.value ?: it.groups[2]?.value }
        }
        else -> emptyList()
    }
    return entries.map { it.substringAfterLast('/').substringAfterLast('\\') }
}

/**
 * Every file name [rom] is made of: its own, then what it names if it is a
 * set, each member's own members after it - an m3u of cues of bins. Members
 * are read beside [rom], as [discSetMembers] finds them; one a set names
 * that is not there is still listed, since the set counts on it.
 */
fun gameFiles(rom: File): List<String> {
    val files = LinkedHashSet<String>()
    fun add(file: File) {
        if (!files.add(file.name) || !isDiscSet(file)) return
        for (member in discSetMembers(file)) add(File(file.parentFile, member))
    }
    add(rom)
    return files.toList()
}

// `FILE "Game (Track 1).bin" BINARY`; the quotes are optional in the format
private val CueFileLine = Regex("""^\s*FILE\s+(?:"([^"]*)"|(\S+))\s+\S+\s*$""", RegexOption.IGNORE_CASE)
