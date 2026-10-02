package com.example.minilauncher

import android.content.ContentValues
import android.database.sqlite.SQLiteConstraintException
import android.os.SystemClock
import java.io.File

/*
 * Every added console's games, as rows of the launcher database
 * (LauncherDatabase.kt), what MetadataScraper.kt found about them, and their
 * plays: the game list, the recently played list and the game screen read
 * from here; the scraper, the launch and the overlay service write to it.
 *
 * A game row is a file in its console's ROM folder, kept in step with the
 * folder by its modification time, which changes whenever a file in it is
 * added, removed or renamed: a folder whose time matches the one stored at
 * its last scan is listed from the database alone. Listing a folder of
 * thousands of files through the storage FUSE daemon takes about a second,
 * where the time is one stat. A rescan adds and removes rows rather than
 * rewriting them, so a game still in the folder keeps its metadata.
 *
 * Box art and the downloaded libretro databases are files in private storage
 * beside the database: `boxart/<typeId>/<rom name>.png`, the ROM's file name
 * without its extension, and `rdb/<system>.rdb`. A rescan that drops a game's
 * row deletes its box art, and removing a console its box-art folder.
 */

/** One row of a game list: the scraped title where there is one, the file's name otherwise. */
data class Game(val id: Long, val fileName: String, val title: String)

/** A row of the recently played list, which spans the consoles. */
data class PlayedGame(val typeId: String, val game: Game)

/** How many times a game has been launched, and how long it has been played in all. */
data class PlayStats(val count: Int, val playedMs: Long)

/**
 * One game's entry: libretro's record for it, one field a column. [displayTitle]
 * is the database name without its tags, the disc number apart
 * (LibretroDatabase.kt); [region] the record's own ("USA"), [month] 1 to 12,
 * [players] the number the game takes.
 */
data class GameMetadata(
    val displayTitle: String,
    val region: String?,
    val year: Int?,
    val month: Int?,
    val developer: String?,
    val publisher: String?,
    val genre: String?,
    val players: Int?,
    val esrbRating: String?,
    val franchise: String?,
    val description: String?,
)

class GameLibrary(private val database: LauncherDatabase, filesDir: File) {

    companion object {
        /** The longest the recently played list gets. */
        const val RECENT_LIMIT = 1000
    }

    private val boxArtDir = File(filesDir, "boxart")
    private val databaseDir = File(filesDir, "rdb")

    /**
     * The console's games by title, when its folder is as it was at the last
     * scan; null when it has to be scanned first, which is [games]' job.
     * Empty for a console with no folder, or one whose folder is not there.
     */
    fun cachedGames(console: Console): List<Game>? {
        val folder = folder(console) ?: return emptyList()
        if (folder.lastModified() != scannedAt(console.typeId)) return null
        return list(console.typeId)
    }

    /** The console's games by title, scanning its folder first if it changed. Blocks. */
    fun games(console: Console): List<Game> =
        if (refresh(console)) list(console.typeId) else emptyList()

    /**
     * Brings the console's rows in step with its folder, scanning it if it
     * changed since the last scan. Blocks. False when there is no folder to
     * read - not set, not there (an SD card taken out), not readable - in
     * which case the rows are left alone rather than taken for an empty
     * folder, or every game's metadata would go with them.
     */
    @Synchronized
    fun refresh(console: Console): Boolean {
        val type = console.type ?: return false
        val folder = folder(console) ?: return false
        // Read before the listing: a file copied in while it runs moves the
        // time past this one, and the next open scans again
        val modified = folder.lastModified()
        if (modified == scannedAt(console.typeId)) return true
        val files = romFiles(folder, type.extensions) ?: return false
        try {
            reconcile(console, files, modified)
        } catch (e: SQLiteConstraintException) {
            // The console was removed while its folder was being read
            return false
        }
        return true
    }

    /**
     * The games last played, most recent first, as [cachedGames] has them: null
     * when a console with a game among them has to be scanned first, which is
     * [recentGames]' job; a console with no folder to read lists none of them,
     * as its own game list lists nothing.
     */
    fun cachedRecentGames(consoles: List<Console>): List<PlayedGame>? {
        val played = recentRows()
        val listed = HashSet<String>()
        for (typeId in played.mapTo(HashSet()) { it.typeId }) {
            val console = consoles.find { it.typeId == typeId }?.takeIf { it.type != null } ?: continue
            val folder = folder(console) ?: continue
            if (folder.lastModified() != scannedAt(typeId)) return null
            listed += typeId
        }
        return played.filter { it.typeId in listed }
    }

    /** The games last played, scanning first every folder among theirs that changed. Blocks. */
    fun recentGames(consoles: List<Console>): List<PlayedGame> {
        val typeIds = recentRows().mapTo(HashSet()) { it.typeId }
        val listed = consoles.filter { it.typeId in typeIds && refresh(it) }.mapTo(HashSet()) { it.typeId }
        return recentRows().filter { it.typeId in listed }
    }

    /** When the latest play started; null before the first. */
    fun lastPlayStart(): Long? =
        database.readableDatabase.rawQuery("SELECT MAX(started_at) FROM plays", null).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        }

    /**
     * Records a launch of the game [fileName] of the console [typeId], starting
     * now, and answers its id; null for a game with no row.
     *
     * A play is timed from its launch to the launcher's return - whatever
     * route RetroArch was left by, the overlay's Quit, its own, a crash or the
     * home button - less the time the screen was off ([screenOff],
     * [screenOn]); the overlay and RetroArch's own menu count as play. The play
     * still open is the one row with no end, which is what lets every step be
     * one UPDATE and a killed process lose nothing. Any play still open is
     * ended here first, so none runs past the next launch.
     */
    fun startPlay(typeId: String, fileName: String): Long? {
        endPlays()
        val db = database.writableDatabase
        val gameId = db.rawQuery(
            "SELECT id FROM games WHERE console_type_id = ? AND file_name = ?",
            arrayOf(typeId, fileName),
        ).use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null } ?: return null
        val values = ContentValues().apply {
            put("game_id", gameId)
            put("started_at", System.currentTimeMillis())
        }
        return try {
            db.insertOrThrow("plays", null, values)
        } catch (e: SQLiteConstraintException) {
            null // the game's row went with a rescan in between
        }
    }

    /** Takes back a launch that never started. */
    fun cancelPlay(playId: Long) {
        database.writableDatabase.delete("plays", "id = ?", arrayOf(playId.toString()))
    }

    fun screenOff() {
        database.writableDatabase.execSQL(
            "UPDATE plays SET screen_off_since = ? WHERE ended_at IS NULL AND screen_off_since IS NULL",
            arrayOf<Any>(System.currentTimeMillis()),
        )
    }

    fun screenOn() {
        database.writableDatabase.execSQL(
            """
            UPDATE plays SET screen_off_ms = screen_off_ms + MAX(0, ? - screen_off_since), screen_off_since = NULL
            WHERE ended_at IS NULL AND screen_off_since IS NOT NULL
            """,
            arrayOf<Any>(System.currentTimeMillis()),
        )
    }

    /**
     * Ends the play still open, now - or when the screen went off, if it is
     * still marked off: the device went down with it off and nothing after
     * that was play. A play started before this boot that the screen does not
     * date was cut off by a power loss at an unknown moment, and ends where it
     * began: counted, with no time.
     */
    fun endPlays() {
        val now = System.currentTimeMillis()
        val bootedAt = now - SystemClock.elapsedRealtime()
        // Every right-hand side reads the row as it was before the update
        database.writableDatabase.execSQL(
            """
            UPDATE plays SET
                ended_at = CASE
                    WHEN screen_off_since IS NOT NULL THEN screen_off_since
                    WHEN started_at < ? THEN started_at
                    ELSE ?
                END,
                screen_off_ms = CASE
                    WHEN screen_off_since IS NULL AND started_at < ? THEN 0
                    ELSE screen_off_ms
                END,
                screen_off_since = NULL
            WHERE ended_at IS NULL
            """,
            arrayOf<Any>(bootedAt, now, bootedAt),
        )
    }

    // A play still open counts with no time; MAX keeps a wall clock set back
    // mid-play from taking time off the others
    fun playStats(typeId: String, fileName: String): PlayStats =
        database.readableDatabase.rawQuery(
            """
            SELECT COUNT(p.id), COALESCE(SUM(MAX(0, p.ended_at - p.started_at - p.screen_off_ms)), 0)
            FROM games g JOIN plays p ON p.game_id = g.id
            WHERE g.console_type_id = ? AND g.file_name = ?
            """,
            arrayOf(typeId, fileName),
        ).use { cursor ->
            if (cursor.moveToFirst()) PlayStats(cursor.getInt(0), cursor.getLong(1)) else PlayStats(0, 0)
        }

    /** What the scraper found for the game [fileName] of the console [typeId]; null for a game it has not found. */
    fun metadata(typeId: String, fileName: String): GameMetadata? =
        database.readableDatabase.rawQuery(
            """
            SELECT m.display_title, m.region, m.year, m.month, m.developer, m.publisher, m.genre,
                m.players, m.esrb_rating, m.franchise, m.description
            FROM games g JOIN game_metadata m ON m.game_id = g.id
            WHERE g.console_type_id = ? AND g.file_name = ?
            """,
            arrayOf(typeId, fileName),
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            fun int(column: Int) = if (cursor.isNull(column)) null else cursor.getInt(column)
            GameMetadata(
                displayTitle = cursor.getString(0),
                region = cursor.getString(1),
                year = int(2),
                month = int(3),
                developer = cursor.getString(4),
                publisher = cursor.getString(5),
                genre = cursor.getString(6),
                players = int(7),
                esrbRating = cursor.getString(8),
                franchise = cursor.getString(9),
                description = cursor.getString(10),
            )
        }

    /** The console's games the scraper has not found yet, as ids and file names. */
    fun unscraped(typeId: String): List<Pair<Long, String>> =
        database.readableDatabase.rawQuery(
            """
            SELECT g.id, g.file_name
            FROM games g LEFT JOIN game_metadata m ON m.game_id = g.id
            WHERE g.console_type_id = ? AND m.game_id IS NULL
            ORDER BY g.file_name
            """,
            arrayOf(typeId),
        ).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getLong(0) to cursor.getString(1)) }
        }

    fun count(typeId: String): Int =
        count("SELECT COUNT(*) FROM games WHERE console_type_id = ?", typeId)

    fun countScraped(typeId: String): Int = count(
        "SELECT COUNT(*) FROM games g JOIN game_metadata m ON m.game_id = g.id WHERE g.console_type_id = ?",
        typeId,
    )

    /** Stores what was found for the game [gameId]. Nothing is stored for a game a rescan has just removed. */
    fun putMetadata(gameId: Long, metadata: GameMetadata) {
        val values = ContentValues().apply {
            put("game_id", gameId)
            put("display_title", metadata.displayTitle)
            put("region", metadata.region)
            put("year", metadata.year)
            put("month", metadata.month)
            put("developer", metadata.developer)
            put("publisher", metadata.publisher)
            put("genre", metadata.genre)
            put("players", metadata.players)
            put("esrb_rating", metadata.esrbRating)
            put("franchise", metadata.franchise)
            put("description", metadata.description)
        }
        try {
            database.writableDatabase.insertOrThrow("game_metadata", null, values)
        } catch (e: SQLiteConstraintException) {
            // Its game row is gone - or it already has an entry, which a
            // single scraper job never writes twice
        }
    }

    /** Removes every entry, box art and database, so the next download starts from nothing. */
    fun clearMetadata() {
        database.writableDatabase.delete("game_metadata", null, null)
        boxArtDir.deleteRecursively()
        databaseDir.deleteRecursively()
    }

    /** Where the box art of the game [fileName] of the console [typeId] is, whether or not the file exists yet. */
    fun boxArt(typeId: String, fileName: String): File =
        File(boxArtDir, "$typeId/${fileName.substringBeforeLast('.')}.png")

    /** The local copy of libretro's database for [system], downloaded or not. */
    fun database(system: String): File = File(databaseDir, "$system.rdb")

    private fun folder(console: Console): File? =
        console.romsDir.takeIf { it.isNotEmpty() }?.let(::File)?.takeIf { it.isDirectory }

    private fun scannedAt(typeId: String): Long? =
        database.readableDatabase.rawQuery(
            "SELECT roms_dir_modified FROM consoles WHERE type_id = ?",
            arrayOf(typeId),
        ).use { cursor -> if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null }

    // Sorted by what the rows show rather than by file name, so the list's
    // order and its titles never disagree on screen. A game with no entry sorts
    // by its file name, extension included: that moves it only among names
    // alike up to the dot, and SQLite has no plain way to strip an extension.
    private fun list(typeId: String): List<Game> =
        database.readableDatabase.rawQuery(
            """
            SELECT g.id, g.file_name, m.display_title
            FROM games g LEFT JOIN game_metadata m ON m.game_id = g.id
            WHERE g.console_type_id = ?
            ORDER BY COALESCE(m.display_title, g.file_name) COLLATE NOCASE
            """,
            arrayOf(typeId),
        ).use { cursor ->
            buildList { while (cursor.moveToNext()) add(game(cursor.getLong(0), cursor.getString(1), cursor.getString(2))) }
        }

    // Every console's, before the caller drops those it does not list
    private fun recentRows(): List<PlayedGame> =
        database.readableDatabase.rawQuery(
            """
            SELECT g.console_type_id, g.id, g.file_name, m.display_title
            FROM plays p
                JOIN games g ON g.id = p.game_id
                LEFT JOIN game_metadata m ON m.game_id = g.id
            GROUP BY g.id
            ORDER BY MAX(p.started_at) DESC
            LIMIT $RECENT_LIMIT
            """,
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(PlayedGame(cursor.getString(0), game(cursor.getLong(1), cursor.getString(2), cursor.getString(3))))
                }
            }
        }

    private fun game(id: Long, fileName: String, displayTitle: String?) =
        Game(id, fileName, displayTitle ?: fileName.substringBeforeLast('.'))

    private fun reconcile(console: Console, files: List<File>, modified: Long) {
        val db = database.writableDatabase
        val gone = HashMap<String, Long>()
        db.beginTransaction()
        try {
            db.rawQuery(
                "SELECT id, file_name FROM games WHERE console_type_id = ?",
                arrayOf(console.typeId),
            ).use { cursor -> while (cursor.moveToNext()) gone[cursor.getString(1)] = cursor.getLong(0) }
            val insert = db.compileStatement(
                "INSERT INTO games (console_type_id, file_name) VALUES (?, ?)"
            )
            for (file in files) {
                if (gone.remove(file.name) != null) continue
                insert.bindString(1, console.typeId)
                insert.bindString(2, file.name)
                insert.executeInsert()
            }
            for (id in gone.values) db.delete("games", "id = ?", arrayOf(id.toString()))
            // Matched on the folder too: one picked while this scan ran has
            // had its time cleared, and must keep it cleared to be scanned
            db.update(
                "consoles",
                ContentValues().apply { put("roms_dir_modified", modified) },
                "type_id = ? AND roms_dir = ?",
                arrayOf(console.typeId, console.romsDir),
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        // After the commit, so a scan that failed leaves the pictures of the
        // rows it kept. Box art is named without the extension, so a file
        // still in the folder under another extension keeps what it shares.
        val kept = files.mapTo(HashSet()) { it.nameWithoutExtension }
        for (fileName in gone.keys) {
            if (fileName.substringBeforeLast('.') !in kept) boxArt(console.typeId, fileName).delete()
        }
    }

    /** Removes the box art of every game of the console [typeId]; its rows go with the console's. */
    fun removeBoxArt(typeId: String) {
        File(boxArtDir, typeId).deleteRecursively()
    }

    private fun count(sql: String, typeId: String): Int =
        database.readableDatabase.rawQuery(sql, arrayOf(typeId)).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
}

/**
 * The ROM files in [folder], a multi-file game counted once: a playlist or cue
 * sheet stands in for the files it names (DiscSets.kt). Null for a folder that
 * cannot be read, which finds nothing without All Files Access on stock
 * Android 11+ (doc §8).
 */
private fun romFiles(folder: File, extensions: Set<String>): List<File>? {
    val files = (folder.listFiles() ?: return null)
        // isFile last: it is a stat per file, where the name checks are free
        .filter { !it.name.startsWith(".") && it.extension.lowercase() in extensions && it.isFile }
    val members = files.filter(::isDiscSet).flatMap(::discSetMembers).mapTo(HashSet()) { it.lowercase() }
    return files.filterNot { it.name.lowercase() in members }
}
