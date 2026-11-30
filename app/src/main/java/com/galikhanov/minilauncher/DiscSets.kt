package com.galikhanov.minilauncher

import java.io.File
import java.io.IOException

/*
 * Games made of several files: an m3u playlist of discs, a cue sheet of
 * tracks. The game list shows the set and hides its members, and the scraper
 * looks a playlist up through its first disc.
 */
fun isDiscSet(file: File): Boolean = file.extension.lowercase() in DiscSetExtensions

private val DiscSetExtensions = setOf("m3u", "cue")

/**
 * The names of the files [set] refers to, without any folder: a hand-written
 * playlist's paths are often wrong, so the members are looked for by name
 * beside the set.
 */
fun discSetMembers(set: File): List<String> {
    val lines = try {
        set.readLines()
    } catch (e: IOException) {
        return emptyList()
    }
    val entries = when (set.extension.lowercase()) {
        // RetroArch's form: a path, optionally followed by `|label`
        "m3u" -> lines.map { it.trimStart('\uFEFF').trim().substringBefore('|').trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
        "cue" -> lines.mapNotNull { line ->
            CueFileLine.find(line)?.let { it.groups[1]?.value ?: it.groups[2]?.value }
        }
        else -> emptyList()
    }
    return entries.map { it.substringAfterLast('/').substringAfterLast('\\') }
}

/** Every file name [rom] is made of: an m3u, its cues, their bins. A missing member is listed too. */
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
