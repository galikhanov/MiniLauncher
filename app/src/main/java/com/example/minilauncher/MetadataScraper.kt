package com.example.minilauncher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.zip.CRC32
import java.util.zip.ZipFile

/*
 * The download behind Options > Metadata: for every game the library
 * (GameLibrary.kt) has no entry for, a lookup in libretro's database for the
 * console's system and, on a hit, the box art from libretro's thumbnail
 * server. Both are what RetroArch's own scanner and thumbnail downloader use,
 * and neither takes an account or a key.
 *
 * A game is matched by CRC32 first - free for a zip, whose central directory
 * carries each entry's hash, streamed for a bare file up to a size limit - and
 * by its file name otherwise, which is how a Redump-named disc image is found:
 * the hash of a cue or chd is never in the database (RetroArch matches those
 * by the disc's serial, which this does not do). An m3u is found through the
 * first disc it lists (DiscSets.kt) - the database has records for discs,
 * none for playlists.
 *
 * One job at a time, on its own thread; [progress] and [stats] are Compose
 * state, read by the metadata screens alone. Cancelling keeps every entry
 * written so far; the way to start over is [reset], which removes every
 * entry, box art and database.
 */
class MetadataScraper(private val library: GameLibrary, private val scope: CoroutineScope) {

    companion object {
        private const val DATABASE_URL =
            "https://raw.githubusercontent.com/libretro/libretro-database/master/rdb/"
        private const val THUMBNAIL_URL = "https://thumbnails.libretro.com/"

        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000

        /** libretro-database's file for [system]. */
        fun databaseUrl(system: String): String = DATABASE_URL + encode("$system.rdb")

        /** The box art of the record named [name] under [system] on the thumbnail server. */
        fun boxArtUrl(system: String, name: String): String =
            THUMBNAIL_URL + encode(system) + "/Named_Boxarts/" + encode(thumbnailFileName(name))

        // URLEncoder is for query strings and spells a space "+", which a
        // path needs as %20
        private fun encode(segment: String): String =
            URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
    }

    /** How far a running job has got; null while none runs. */
    data class Progress(val done: Int, val total: Int, val console: String?)

    /** What the metadata screen shows: the games a run would cover. */
    data class Stats(
        val games: Int,
        val consoles: Int,
        val withMetadata: Int,
        /** Games on consoles whose type names no libretro system. */
        val unscrapeable: Int,
    )

    var progress by mutableStateOf<Progress?>(null)
        private set

    /** As of the last [refreshStatsAsync] or finished run. */
    var stats by mutableStateOf(Stats(0, 0, 0, 0))
        private set

    /** Why the last run stopped short; null after a run that finished or was cancelled. */
    var error by mutableStateOf<String?>(null)
        private set

    private var job: Job? = null

    // Completed rather than active: a cancelled job is inactive at once but
    // may still be inside a download, and a second job beside it would write
    // the same files
    val running: Boolean get() = job?.isCompleted == false

    /**
     * Counts what a run would cover, off the main thread - a ROM folder
     * changed since its last scan is scanned again first. Held by [job] like a
     * run is, so it neither starts beside one nor lets one start beside it;
     * a call made while a run is going is simply dropped, the run ending with
     * a count of its own.
     */
    fun refreshStatsAsync(consoles: List<Console>) {
        if (running) return
        job = scope.launch(Dispatchers.IO) { refreshStats(consoles) }
    }

    // Counts only the consoles whose folder can be read: the games of one
    // that cannot (an SD card taken out) keep their rows, but a run skips them
    private fun refreshStats(consoles: List<Console>) {
        var games = 0
        var withFolder = 0
        var withMetadata = 0
        var unscrapeable = 0
        for (console in consoles) {
            val type = console.type ?: continue
            if (!library.refresh(console)) continue
            val count = library.count(console.typeId)
            withFolder++
            games += count
            if (type.libretroNames.isEmpty()) {
                unscrapeable += count
            } else {
                withMetadata += library.countScraped(console.typeId)
            }
        }
        stats = Stats(games, withFolder, withMetadata, unscrapeable)
    }

    /**
     * Looks up every game without an entry; what has an entry is left as it
     * is. Answers the run's job, which completes once [stats] has the new
     * count - with [error] set if the run failed.
     */
    fun start(consoles: List<Console>): Job {
        error = null
        return after { previous ->
            scope.launch(Dispatchers.IO) {
                previous?.join()
                try {
                    scrape(consoles)
                } catch (e: IOException) {
                    // A cancelled run cut short mid-download has not failed
                    if (isActive) {
                        error = if (e is UnknownHostException || e is ConnectException) "No connection"
                        else "Download failed"
                    }
                } finally {
                    progress = null
                    refreshStats(consoles)
                }
            }
        }
    }

    /** Stops at the next game; [progress] clears once the job has really ended. */
    fun cancel() {
        job?.cancel()
    }

    /**
     * Throws away every entry, box art and database, so the next [start] looks
     * every game up again against fresh databases - for what libretro has
     * added since, and for entries an earlier match got wrong. Held by [job]
     * so a download cannot start beside it.
     */
    fun reset(consoles: List<Console>) {
        error = null
        after { previous ->
            scope.launch(Dispatchers.IO) {
                previous?.join()
                library.clearMetadata()
                refreshStats(consoles)
            }
        }
    }

    // Queued behind the job before, rather than refused while it runs: that
    // one may be a count the screen started a moment ago, or a cancelled run
    // still inside a download, and two jobs side by side would write the same
    // files
    private fun after(launch: (previous: Job?) -> Job): Job = launch(job).also { job = it }

    private suspend fun scrape(consoles: List<Console>) {
        val work = consoles.mapNotNull { console ->
            val type = console.type ?: return@mapNotNull null
            if (type.libretroNames.isEmpty() || !library.refresh(console)) return@mapNotNull null
            console to type
        }
        val total = work.sumOf { (console, _) -> library.count(console.typeId) }
        var done = work.sumOf { (console, _) -> library.countScraped(console.typeId) }
        progress = Progress(done, total, null)
        for ((console, type) in work) {
            val pending = library.unscraped(console.typeId)
            if (pending.isEmpty()) continue
            progress = Progress(done, total, type.name)
            val databases = type.libretroNames.map { system -> system to database(system) }
            for ((gameId, fileName) in pending) {
                currentCoroutineContext().ensureActive()
                val rom = File(console.romsDir, fileName)
                val hit = databases.firstNotNullOfOrNull { (system, database) ->
                    database.find(rom, type.extensions)?.let { system to it }
                }
                if (hit != null) {
                    val (system, record) = hit
                    val art = library.boxArt(console.typeId, fileName)
                    if (!art.exists()) download(boxArtUrl(system, record.name), art)
                    // A playlist is found through one disc but stands for all
                    // of them, so it is not titled after that disc
                    val playlist = rom.extension.equals("m3u", ignoreCase = true)
                    val title = displayTitle(if (playlist) discSetName(record.name) else record.name)
                    library.putMetadata(
                        gameId,
                        GameMetadata(
                            displayTitle = title,
                            region = record.region,
                            year = record.releaseYear,
                            month = record.releaseMonth,
                            developer = record.developer,
                            publisher = record.publisher,
                            genre = record.genre,
                            players = record.users,
                            esrbRating = record.esrbRating,
                            franchise = record.franchise,
                            // Most NES records carry the game's own name as
                            // their description, which describes nothing
                            description = record.description
                                ?.takeUnless { displayTitle(it).equals(displayTitle(record.name), ignoreCase = true) },
                        )
                    )
                }
                done++
                progress = Progress(done, total, type.name)
            }
        }
    }

    // Downloaded once and kept: the next run, for a handful of new games, then
    // costs one small download per game rather than megabytes per console
    private fun database(system: String): DatabaseIndex {
        val file = library.database(system)
        if (!file.exists()) download(databaseUrl(system), file)
        // A system the catalogue names but libretro has no database for
        // (a thumbnail-only folder) simply matches nothing
        if (!file.exists()) return DatabaseIndex(emptyList())
        return try {
            DatabaseIndex(LibretroDatabase.read(file))
        } catch (e: RuntimeException) {
            // Not an rdb, or one that ends mid-record: the reader throws
            // rather than returning. The file is dropped so the next run
            // fetches it again instead of failing here for good.
            file.delete()
            throw IOException("Unreadable database for $system", e)
        }
    }

    /** Fetches [url] into [target]. A 404 - a game with no box art - leaves [target] absent. */
    private fun download(url: String, target: File) {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.setRequestProperty("User-Agent", "MiniLauncher")
        try {
            if (connection.responseCode == HttpURLConnection.HTTP_NOT_FOUND) return
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("HTTP ${connection.responseCode} for $url")
            }
            target.parentFile?.mkdirs()
            // Written beside the target and moved over it whole, so a download
            // cut short by a cancel is never taken for a finished file
            val part = File(target.path + ".part")
            connection.inputStream.use { input -> part.outputStream().use { input.copyTo(it) } }
            if (!part.renameTo(target)) throw IOException("Cannot move $part to $target")
        } finally {
            connection.disconnect()
        }
    }
}

/**
 * One system's database, indexed the two ways a ROM is looked up. Records
 * sharing a name are merged into one: a database built from several DAT
 * sources (NES) lists the same title once per dump, and libretro's year,
 * developer, genre and the rest hang off particular dumps - often not the one a ROM's
 * CRC or name lands on, and rarely the first one listed.
 */
private class DatabaseIndex(records: List<LibretroRecord>) {
    private val byCrc = HashMap<String, LibretroRecord>()
    private val byName = HashMap<String, LibretroRecord>()

    init {
        val merged = HashMap<String, LibretroRecord>()
        for (record in records) {
            merged.merge(record.name, record) { known, next ->
                LibretroRecord(
                    name = known.name,
                    romName = known.romName ?: next.romName,
                    crc = known.crc ?: next.crc,
                    region = known.region ?: next.region,
                    releaseYear = known.releaseYear ?: next.releaseYear,
                    releaseMonth = known.releaseMonth ?: next.releaseMonth,
                    developer = known.developer ?: next.developer,
                    publisher = known.publisher ?: next.publisher,
                    genre = known.genre ?: next.genre,
                    users = known.users ?: next.users,
                    esrbRating = known.esrbRating ?: next.esrbRating,
                    franchise = known.franchise ?: next.franchise,
                    description = known.description ?: next.description,
                )
            }
        }
        for (record in records) {
            val whole = merged.getValue(record.name)
            record.crc?.let { byCrc.putIfAbsent(it, whole) }
            byName.putIfAbsent(record.name.lowercase(), whole)
            record.romName?.let { byName.putIfAbsent(File(it).nameWithoutExtension.lowercase(), whole) }
        }
    }

    fun find(rom: File, extensions: Set<String>): LibretroRecord? {
        if (rom.extension.equals("m3u", ignoreCase = true)) {
            // The database has the discs, not the playlist: a playlist is the
            // game its first disc is, however the playlist itself is named
            val disc = discSetMembers(rom).firstOrNull()?.let { byName[File(it).nameWithoutExtension.lowercase()] }
            return disc ?: byName[rom.nameWithoutExtension.lowercase()]
        }
        return romCrc(rom, extensions)?.let { byCrc[it] } ?: byName[rom.nameWithoutExtension.lowercase()]
    }

    // The ROM inside a zip is the entry with one of the console's own
    // extensions, or the only entry; anything else in there is a readme
    private fun romCrc(rom: File, extensions: Set<String>): String? {
        if (rom.extension.equals("zip", ignoreCase = true)) {
            return try {
                ZipFile(rom).use { zip ->
                    val entries = zip.entries().toList().filterNot { it.isDirectory }
                    val entry = entries.firstOrNull { it.name.substringAfterLast('.').lowercase() in extensions }
                        ?: entries.singleOrNull()
                    entry?.crc?.takeIf { it >= 0 }?.let { "%08x".format(it) }
                }
            } catch (e: IOException) {
                null
            }
        }
        if (rom.length() > MAX_HASHED_BYTES) return null
        val crc = CRC32()
        val buffer = ByteArray(64 * 1024)
        rom.inputStream().use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                crc.update(buffer, 0, read)
            }
        }
        return "%08x".format(crc.value)
    }

    private companion object {
        // Past this a bare file is a disc image or a cartridge dump the
        // database has by serial rather than hash, and hashing it would cost
        // seconds per game for nothing
        const val MAX_HASHED_BYTES = 64L * 1024 * 1024
    }
}
