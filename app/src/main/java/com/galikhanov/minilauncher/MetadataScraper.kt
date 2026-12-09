package com.galikhanov.minilauncher

import android.os.ParcelFileDescriptor
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.zip.CRC32

/*
 * Metadata and box art from libretro's own data, which takes no account or
 * key: libretro-database's .rdb for the console's system, and the box art from
 * libretro-thumbnails - what RetroArch's own scanner and thumbnail downloader
 * use. A game is matched by CRC32, else by file name, which is how a
 * Redump-named disc image is found: the hash of a cue or chd is never in the
 * database (RetroArch matches discs by serial). An m3u is looked up as its
 * first disc - the database has discs, never playlists.
 */
class MetadataScraper(private val library: GameLibrary, private val scope: CoroutineScope) {

    companion object {
        private const val DATABASE_URL =
            "https://raw.githubusercontent.com/libretro/libretro-database/master/rdb/"
        // The GitHub repos rather than thumbnails.libretro.com, which RetroArch
        // reads: since November 2026 that server lists nothing and 404s every file.
        // HEAD, as some repos' branch is master and others' main.
        private const val THUMBNAIL_URL = "https://raw.githubusercontent.com/libretro-thumbnails/"

        // A repo is named after its system with every space and punctuation mark
        // as "_"; these are the ones that are not
        private val THUMBNAIL_REPOS = mapOf("Philips - Videopac+" to "Philips_-_Videopac")
        private val RepoUnsafe = Regex("""[^A-Za-z0-9_.-]""")

        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000

        private const val HTTP_TOO_MANY_REQUESTS = 429
        private const val FIRST_BACKOFF_SECONDS = 60
        private const val MAX_WAIT_SECONDS = 15 * 60

        fun databaseUrl(system: String): String = DATABASE_URL + encode("$system.rdb")

        fun thumbnailRepo(system: String): String =
            THUMBNAIL_REPOS[system] ?: system.replace(RepoUnsafe, "_")

        fun boxArtUrl(system: String, name: String): String =
            THUMBNAIL_URL + thumbnailRepo(system) + "/HEAD/Named_Boxarts/" + encode(thumbnailFileName(name))

        // URLEncoder spells a space "+", which a path needs as %20
        private fun encode(segment: String): String =
            URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
    }

    /** [retryIn] counts down the seconds left of a wait the server asked for. */
    data class Progress(val done: Int, val total: Int, val console: String?, val retryIn: Int? = null)

    data class Stats(
        val games: Int,
        val withMetadata: Int,
        val unscrapeable: Int,
    )

    var progress by mutableStateOf<Progress?>(null)
        private set

    var stats by mutableStateOf(Stats(0, 0, 0))
        private set

    var error by mutableStateOf<String?>(null)
        private set

    private var job: Job? = null

    fun refreshStatsAsync(consoles: List<Console>) {
        queue { refreshStats(consoles) }
    }

    private fun refreshStats(consoles: List<Console>) {
        var games = 0
        var withMetadata = 0
        var unscrapeable = 0
        for (console in consoles) {
            if (!library.refresh(console)) continue
            val count = library.count(console.typeId)
            games += count
            if (console.type.libretroNames.isEmpty()) {
                unscrapeable += count
            } else {
                withMetadata += library.countScraped(console.typeId)
            }
        }
        stats = Stats(games, withMetadata, unscrapeable)
    }

    fun start(consoles: List<Console>): Job {
        error = null
        return queue {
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

    fun cancel() {
        job?.cancel()
    }

    fun reset(consoles: List<Console>) {
        error = null
        queue {
            library.clearMetadata()
            refreshStats(consoles)
        }
    }

    // Each job waits for the one before: that may be a cancelled run still
    // inside a download, and two side by side would write the same files
    private fun queue(work: suspend CoroutineScope.() -> Unit): Job {
        val previous = job
        return scope.launch(Dispatchers.IO) {
            previous?.join()
            work()
        }.also { job = it }
    }

    private suspend fun scrape(consoles: List<Console>) {
        val work = consoles.filter { it.type.libretroNames.isNotEmpty() && library.refresh(it) }
        val total = work.sumOf { library.count(it.typeId) }
        var done = work.sumOf { library.countScraped(it.typeId) }
        progress = Progress(done, total, null)
        for (console in work) {
            val type = console.type
            val pending = library.unscraped(console.typeId)
            if (pending.isEmpty()) continue
            progress = Progress(done, total, type.name)
            val folder = library.folder(console) ?: continue
            val databases = type.libretroNames.map { system -> system to database(system) }
            for ((gameId, fileName) in pending) {
                currentCoroutineContext().ensureActive()
                val hit = databases.firstNotNullOfOrNull { (system, database) ->
                    database.find(fileName, folder, type.extensions)?.let { system to it }
                }
                if (hit != null) {
                    val (system, record) = hit
                    val art = library.boxArt(console.typeId, fileName)
                    for (name in boxArtNames(record)) {
                        if (art.exists()) break
                        download(boxArtUrl(system, name), art)
                    }
                    // A playlist found through one disc stands for all of them
                    val playlist = fileName.endsWith(".m3u", ignoreCase = true)
                    val title = displayTitle(if (playlist) discSetName(record.name) else record.name)
                    library.putMetadata(
                        gameId,
                        GameMetadata(
                            displayTitle = title,
                            region = record.region,
                            year = record.releaseYear,
                            developer = record.developer,
                            publisher = record.publisher,
                            genre = record.genre,
                        )
                    )
                }
                done++
                progress = Progress(done, total, type.name)
            }
        }
    }

    private suspend fun database(system: String): DatabaseIndex {
        val file = library.database(system)
        if (!file.exists()) download(databaseUrl(system), file)
        // Some systems have thumbnails but no database
        if (!file.exists()) return DatabaseIndex(emptyList())
        return try {
            DatabaseIndex(LibretroDatabase.read(file))
        } catch (e: RuntimeException) {
            // Not an rdb, or cut short: dropped, so the next run fetches it again
            file.delete()
            throw IOException("Unreadable database for $system", e)
        }
    }

    /**
     * A 404 - a game with no box art - leaves [target] absent. A 429 waits as
     * long as the server's Retry-After says, else for a doubling backoff, and
     * tries again: a large library can run into GitHub's unpublished limit.
     */
    private suspend fun download(url: String, target: File) {
        var backoff = FIRST_BACKOFF_SECONDS
        while (true) {
            val throttle = fetch(url, target) ?: return
            waitOut((throttle.retryAfter ?: backoff).coerceIn(1, MAX_WAIT_SECONDS))
            backoff = (backoff * 2).coerceAtMost(MAX_WAIT_SECONDS)
        }
    }

    private class Throttle(val retryAfter: Int?)

    private suspend fun waitOut(seconds: Int) {
        for (left in seconds downTo 1) {
            progress = progress?.copy(retryIn = left)
            delay(1_000)
        }
        progress = progress?.copy(retryIn = null)
    }

    private fun fetch(url: String, target: File): Throttle? {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.setRequestProperty("User-Agent", "MiniLauncher")
        try {
            if (connection.responseCode == HttpURLConnection.HTTP_NOT_FOUND) return null
            if (connection.responseCode == HTTP_TOO_MANY_REQUESTS) {
                // Its HTTP-date form is left to the backoff
                return Throttle(connection.getHeaderField("Retry-After")?.trim()?.toIntOrNull())
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("HTTP ${connection.responseCode} for $url")
            }
            target.parentFile?.mkdirs()
            // Moved into place whole, so a cancelled download is never taken for a finished file
            val part = File(target.path + ".part")
            connection.inputStream.use { input -> part.outputStream().use { input.copyTo(it) } }
            if (!part.renameTo(target)) throw IOException("Cannot move $part to $target")
            return null
        } finally {
            connection.disconnect()
        }
    }
}

/**
 * One system's database, by CRC and by name. Records sharing a name are merged:
 * a database built from several DAT sources (NES) lists a title once per dump,
 * and libretro's year, developer and genre hang off particular dumps - often
 * not the one a ROM's CRC lands on. A match by CRC or ROM name keeps that
 * dump's own ROM name, which its box art may be filed under ([boxArtNames]).
 */
internal class DatabaseIndex(records: List<LibretroRecord>) {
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
                    developer = known.developer ?: next.developer,
                    publisher = known.publisher ?: next.publisher,
                    genre = known.genre ?: next.genre,
                )
            }
        }
        for (record in records) {
            val whole = merged.getValue(record.name)
            val dump = if (record.romName == null) whole else whole.copy(romName = record.romName)
            record.crc?.let { byCrc.putIfAbsent(it, dump) }
            byName.putIfAbsent(record.name.lowercase(), whole)
            record.romName?.let { byName.putIfAbsent(File(it).nameWithoutExtension.lowercase(), dump) }
        }
    }

    fun find(rom: String, folder: RomFolder, extensions: Set<String>): LibretroRecord? =
        find(
            rom,
            crc = { folder.open(rom)?.use { romCrc(rom, it, extensions) } },
            discs = { discSetMembers(rom, folder.readLines(rom)) },
        )

    /** [crc] is the ROM's, null when unknown; [discs] are a playlist's members. */
    fun find(rom: String, crc: () -> String?, discs: () -> List<String>): LibretroRecord? {
        val byRomName = byName[rom.substringBeforeLast('.').lowercase()]
        if (rom.endsWith(".m3u", ignoreCase = true)) {
            val disc = discs().firstOrNull()?.let { byName[it.substringBeforeLast('.').lowercase()] }
            return disc ?: byRomName
        }
        return crc()?.let { byCrc[it] } ?: byRomName
    }

    // A zip's central directory carries each entry's CRC; the ROM is the entry
    // with one of the console's extensions, or the only one
    private fun romCrc(rom: String, file: ParcelFileDescriptor, extensions: Set<String>): String? {
        // Left open: closing it would close the caller's descriptor
        val input = FileInputStream(file.fileDescriptor)
        if (rom.endsWith(".zip", ignoreCase = true)) {
            return try {
                val entries = zipEntries(input.channel).filterNot { it.name.endsWith('/') }
                val entry = entries.firstOrNull { it.name.substringAfterLast('.').lowercase() in extensions }
                    ?: entries.singleOrNull()
                entry?.let { "%08x".format(it.crc) }
            } catch (e: IOException) {
                null
            }
        }
        if (file.statSize > MAX_HASHED_BYTES) return null
        val crc = CRC32()
        val buffer = ByteArray(64 * 1024)
        try {
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                crc.update(buffer, 0, read)
            }
        } catch (e: IOException) {
            return null
        }
        return "%08x".format(crc.value)
    }

    private companion object {
        // Past this a file is a disc image, which the database has by serial
        // rather than hash; hashing it would cost seconds for nothing
        const val MAX_HASHED_BYTES = 64L * 1024 * 1024
    }
}
