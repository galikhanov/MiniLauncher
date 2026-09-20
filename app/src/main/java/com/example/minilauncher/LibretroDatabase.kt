package com.example.minilauncher

import java.io.File
import java.nio.ByteBuffer

/*
 * A reader for libretro-database's `.rdb` files - RetroArch's own game
 * database, one file per system - and the naming rules that turn one of its
 * records into a title and a region on screen and a file on the thumbnail
 * server. Pure Kotlin, no Android in it, so it runs under the JVM unit tests.
 *
 * The file is `RARCHDB\0`, an 8-byte big-endian offset to the index, and then
 * one msgpack map per game until a nil. Only the msgpack forms libretro's
 * writer emits are decoded; anything else is a malformed file.
 */

/**
 * One game as the database has it. [name] is the No-Intro / Redump name, tags
 * and all - what the thumbnail server files it under. [crc] is lowercase hex,
 * null for the few records without a hash.
 */
data class LibretroRecord(
    val name: String,
    val romName: String?,
    val crc: String?,
    val releaseYear: Int?,
    val developer: String?,
    val publisher: String?,
    val genre: String?,
)

object LibretroDatabase {
    private val MAGIC = "RARCHDB".toByteArray(Charsets.US_ASCII) + 0

    /** Every game in [file]. Throws on a file that is not an rdb. */
    fun read(file: File): List<LibretroRecord> = read(file.readBytes())

    fun read(bytes: ByteArray): List<LibretroRecord> {
        require(bytes.size > MAGIC.size + 8 && bytes.copyOf(MAGIC.size).contentEquals(MAGIC)) {
            "Not a libretro database"
        }
        val reader = MsgPackReader(ByteBuffer.wrap(bytes, MAGIC.size + 8, bytes.size - MAGIC.size - 8))
        val records = ArrayList<LibretroRecord>()
        while (true) {
            val value = reader.next() ?: break
            val map = value as? Map<*, *> ?: continue
            val name = map["name"] as? String ?: continue
            records.add(
                LibretroRecord(
                    name = name,
                    romName = map["rom_name"] as? String,
                    crc = map["crc"] as? String,
                    releaseYear = (map["releaseyear"] as? Long)?.toInt(),
                    developer = map["developer"] as? String,
                    publisher = map["publisher"] as? String,
                    genre = map["genre"] as? String,
                )
            )
        }
        return records
    }
}

/**
 * Decodes the subset of msgpack libretro-database is written in. Strings come
 * back as String, binary as lowercase hex (the hashes are stored as bytes),
 * integers as Long, maps as Map<Any?, Any?>, arrays as List. [next] is null at
 * a nil, which is how the record stream ends.
 */
private class MsgPackReader(private val buf: ByteBuffer) {
    fun next(): Any? {
        val b = buf.get().toInt() and 0xff
        return when {
            b <= 0x7f -> b.toLong()
            b in 0x80..0x8f -> map(b and 0x0f)
            b in 0x90..0x9f -> array(b and 0x0f)
            b in 0xa0..0xbf -> string(b and 0x1f)
            b == 0xc0 -> null
            b == 0xc2 -> false
            b == 0xc3 -> true
            b == 0xc4 -> binary(u8())
            b == 0xc5 -> binary(u16())
            b == 0xc6 -> binary(u32())
            b == 0xcc -> u8().toLong()
            b == 0xcd -> u16().toLong()
            b == 0xce -> u32().toLong()
            b == 0xcf -> buf.getLong()
            b == 0xd0 -> buf.get().toLong()
            b == 0xd1 -> buf.getShort().toLong()
            b == 0xd2 -> buf.getInt().toLong()
            b == 0xd3 -> buf.getLong()
            b == 0xd9 -> string(u8())
            b == 0xda -> string(u16())
            b == 0xdb -> string(u32())
            b == 0xdc -> array(u16())
            b == 0xdd -> array(u32())
            b == 0xde -> map(u16())
            b == 0xdf -> map(u32())
            b >= 0xe0 -> (b - 0x100).toLong()
            else -> throw IllegalArgumentException("Unsupported msgpack type 0x${b.toString(16)}")
        }
    }

    private fun u8() = buf.get().toInt() and 0xff
    private fun u16() = buf.getShort().toInt() and 0xffff
    private fun u32() = buf.getInt().let { require(it >= 0) { "Length overflow" }; it }

    private fun bytes(length: Int) = ByteArray(length).also { buf.get(it) }
    private fun string(length: Int) = String(bytes(length), Charsets.UTF_8)
    private fun binary(length: Int) = bytes(length).joinToString("") { "%02x".format(it) }
    private fun array(size: Int) = List(size) { next() }
    private fun map(size: Int): Map<Any?, Any?> = HashMap<Any?, Any?>(size * 2).also {
        repeat(size) { _ -> it[next()] = next() }
    }
}

// The trailing groups a No-Intro or Redump name carries: region, language,
// revision, "(Virtual Console)", "[b]". Everything else stays, the article's
// place included - "Legend of Zelda, The" keeps the list in the order the file
// names have it.
private val TrailingTags = Regex("""(\s*[(\[][^()\[\]]*[)\]])+\s*$""")
private val Tag = Regex("""[(\[][^()\[\]]*[)\]]""")

// The one tag kept: a disc shown on its own row (no playlist hides it) needs
// it to be told from the game's other discs
private val DiscTag = Regex("""\((Disc|Disk|CD|Side|Tape)\s[^()]*\)""", RegexOption.IGNORE_CASE)

/** [name] without its disc tag: what a playlist standing for every disc is called. */
fun discSetName(name: String): String =
    DiscTag.replace(name, "").replace(Regex("""\s{2,}"""), " ").trim().ifEmpty { name }

/** [name] as the game list shows it: the database name without its tags, the disc number apart. */
fun displayTitle(name: String): String {
    val tags = TrailingTags.find(name) ?: return name
    val title = name.substring(0, tags.range.first).trim()
    val disc = Tag.findAll(tags.value).map { it.value }.filter { DiscTag.matches(it) }
    return (sequenceOf(title) + disc).filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { name }
}

// The names No-Intro and Redump put in a region tag, a combined one
// ("USA, Europe") being several of them with commas. A tag with anything
// else in it is a language list, a revision or a TOSEC year, not a region.
private val RegionNames = setOf(
    "Argentina", "Asia", "Australia", "Austria", "Belgium", "Brazil", "Bulgaria", "Canada", "Chile", "China",
    "Colombia", "Croatia", "Czech", "Denmark", "Estonia", "Europe", "Finland", "France", "Germany", "Greece",
    "Hong Kong", "Hungary", "Iceland", "India", "Indonesia", "Ireland", "Israel", "Italy", "Japan", "Korea",
    "Latin America", "Latvia", "Lithuania", "Luxembourg", "Malaysia", "Mexico", "Netherlands", "New Zealand",
    "Norway", "Peru", "Philippines", "Poland", "Portugal", "Romania", "Russia", "Scandinavia", "Serbia",
    "Singapore", "Slovakia", "Slovenia", "South Africa", "Spain", "Sweden", "Switzerland", "Taiwan", "Thailand",
    "Turkey", "UK", "Ukraine", "United Kingdom", "USA", "Vietnam", "World",
)

/** The region [name]'s tags give, as written ("USA", "USA, Europe"); null when no tag is one. */
fun region(name: String): String? {
    val tags = TrailingTags.find(name) ?: return null
    return Tag.findAll(tags.value)
        .map { it.value.substring(1, it.value.length - 1) }
        .firstOrNull { tag -> tag.split(',').all { it.trim() in RegionNames } }
}

// The characters the thumbnail repository cannot carry in a file name, each
// replaced by an underscore - libretro's own rule, applied to the database name
private val ThumbnailUnsafe = Regex("""[&*/:`<>?\\|]""")

/** The file on thumbnails.libretro.com for the record named [name], without its folder. */
fun thumbnailFileName(name: String): String = name.replace(ThumbnailUnsafe, "_") + ".png"
