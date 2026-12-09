package com.galikhanov.minilauncher

/*
 * Games made of several files: an m3u playlist of discs, a cue sheet of
 * tracks. The game list shows the set and hides its members, and the scraper
 * looks a playlist up through its first disc.
 */
fun isDiscSet(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in DiscSetExtensions

private val DiscSetExtensions = setOf("m3u", "cue")

/**
 * The names of the files the set [name] refers to, from its [lines] (null for
 * a set that cannot be read), without any folder: a hand-written playlist's
 * paths are often wrong, so the members are looked for by name beside the set.
 */
fun discSetMembers(name: String, lines: List<String>?): List<String> {
    val entries = when (name.substringAfterLast('.', "").lowercase()) {
        // RetroArch's form: a path, optionally followed by `|label`
        "m3u" -> lines.orEmpty().map { it.trimStart('\uFEFF').trim().substringBefore('|').trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
        "cue" -> lines.orEmpty().mapNotNull { line ->
            CueFileLine.find(line)?.let { it.groups[1]?.value ?: it.groups[2]?.value }
        }
        else -> emptyList()
    }
    return entries.map { it.substringAfterLast('/').substringAfterLast('\\') }
}

/**
 * Every file name [rom] is made of: an m3u, its cues, their bins. A missing
 * member is listed too. [readLines] reads a file beside it, null when it cannot.
 */
fun gameFiles(rom: String, readLines: (String) -> List<String>?): List<String> {
    val files = LinkedHashSet<String>()
    fun add(name: String) {
        if (!files.add(name) || !isDiscSet(name)) return
        for (member in discSetMembers(name, readLines(name))) add(member)
    }
    add(rom)
    return files.toList()
}

// `FILE "Game (Track 1).bin" BINARY`; the quotes are optional in the format
private val CueFileLine = Regex("""^\s*FILE\s+(?:"([^"]*)"|(\S+))\s+\S+\s*$""", RegexOption.IGNORE_CASE)
