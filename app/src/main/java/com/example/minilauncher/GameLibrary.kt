package com.example.minilauncher

import android.content.ContentValues
import android.database.sqlite.SQLiteConstraintException
import android.os.SystemClock
import java.io.File

/*
 * A game row is a file in its console's ROM folder, kept in step with the
 * folder by its modification time, which changes whenever a file in it is
 * added, removed or renamed (verified on the Retroid's exFAT SD card through
 * FUSE). A folder whose time matches the one stored at its last scan is listed
 * from the database alone: listing it through the storage FUSE daemon costs
 * about 0.4 ms per entry, a second for a large folder.
 */

data class Game(val typeId: String, val fileName: String, val title: String)

data class PlayStats(val count: Int, val playedMs: Long)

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
        const val RECENT_LIMIT = 1000
    }

    // Box art is named after the ROM file rather than the game's row id, which
    // a file removed and added again would change
    private val boxArtDir = File(filesDir, "boxart")
    private val databaseDir = File(filesDir, "rdb")

    /** The console's games by title; null when its folder has to be scanned first, which [games] does. */
    fun cachedGames(console: Console): List<Game>? =
        scanned(listOf(console))?.flatMap { list(it.typeId) }

    /** True when the console's folder changed since its last scan. */
    fun stale(console: Console): Boolean = scanned(listOf(console)) == null

    /** Blocks. */
    fun games(console: Console): List<Game> =
        if (refresh(console)) list(console.typeId) else emptyList()

    /** The games last played, latest first; null when a folder has to be scanned first. */
    fun cachedRecentGames(consoles: List<Console>): List<Game>? =
        scanned(consoles)?.let(::recent)

    /** Blocks. */
    fun recentGames(consoles: List<Console>): List<Game> =
        recent(consoles.filter(::refresh))

    /**
     * Brings the console's rows in step with its folder. Blocks. False when
     * there is no folder to read (an SD card taken out): the rows are then left
     * alone rather than taken for an empty folder's, which would drop every
     * game's metadata.
     */
    @Synchronized
    fun refresh(console: Console): Boolean {
        val folder = folder(console) ?: return false
        // Read before the listing: a file copied in meanwhile moves the time
        // past this one, and the next open scans again
        val modified = folder.lastModified()
        if (modified == scannedAt(console.typeId)) return true
        val files = romFiles(folder, console.type.extensions) ?: return false
        try {
            reconcile(console, files, modified)
        } catch (e: SQLiteConstraintException) {
            return false // the console was removed during the scan
        }
        return true
    }

    fun lastPlayStart(): Long? =
        database.readableDatabase.rawQuery("SELECT MAX(started_at) FROM plays", null).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        }

    /*
     * A play runs from a launch to the launcher's return, however RetroArch
     * was left, less the time the screen was off; the overlay and RetroArch's
     * menu count as play. The open play is the one row with no end, so every
     * step is one UPDATE and a killed process loses nothing. Not seen: a switch
     * to another app through Recents counts as play (doc §7.3).
     */

    fun startPlay(typeId: String, fileName: String) {
        endPlays()
        database.writableDatabase.execSQL(
            "INSERT INTO plays (game_id, started_at) SELECT id, ? FROM games WHERE console_type_id = ? AND file_name = ?",
            arrayOf<Any>(System.currentTimeMillis(), typeId, fileName),
        )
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
     * Ends the open play now, or when the screen went off if it is still off:
     * the device went down with it. One started before this boot with no such
     * mark was cut off at an unknown moment, and ends where it began.
     */
    fun endPlays() {
        val now = System.currentTimeMillis()
        val bootedAt = now - SystemClock.elapsedRealtime()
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

    // MAX keeps a wall clock set back mid-play from taking time off the others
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
            // A rescan removed the game meanwhile
        }
    }

    fun clearMetadata() {
        database.writableDatabase.delete("game_metadata", null, null)
        boxArtDir.deleteRecursively()
        databaseDir.deleteRecursively()
    }

    fun boxArt(typeId: String, fileName: String): File =
        File(boxArtDir, "$typeId/${fileName.substringBeforeLast('.')}.png")

    fun removeBoxArt(typeId: String) {
        File(boxArtDir, typeId).deleteRecursively()
    }

    fun database(system: String): File = File(databaseDir, "$system.rdb")

    private fun folder(console: Console): File? =
        console.romsDir.takeIf { it.isNotEmpty() }?.let(::File)?.takeIf { it.isDirectory }

    private fun scannedAt(typeId: String): Long? =
        database.readableDatabase.rawQuery(
            "SELECT roms_dir_modified FROM consoles WHERE type_id = ?",
            arrayOf(typeId),
        ).use { cursor -> if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null }

    // The consoles whose folder can be read; null when one of them changed since its last scan
    private fun scanned(consoles: List<Console>): List<Console>? {
        val readable = ArrayList<Console>()
        for (console in consoles) {
            val folder = folder(console) ?: continue
            if (folder.lastModified() != scannedAt(console.typeId)) return null
            readable += console
        }
        return readable
    }

    // Sorted by what the rows show. A game with no entry sorts by its file
    // name with the extension, which SQLite has no plain way to strip.
    private fun list(typeId: String): List<Game> =
        database.readableDatabase.rawQuery(
            """
            SELECT g.file_name, m.display_title
            FROM games g LEFT JOIN game_metadata m ON m.game_id = g.id
            WHERE g.console_type_id = ?
            ORDER BY COALESCE(m.display_title, g.file_name) COLLATE NOCASE
            """,
            arrayOf(typeId),
        ).use { cursor ->
            buildList { while (cursor.moveToNext()) add(game(typeId, cursor.getString(0), cursor.getString(1))) }
        }

    private fun recent(consoles: List<Console>): List<Game> {
        val listed = consoles.mapTo(HashSet()) { it.typeId }
        return database.readableDatabase.rawQuery(
            """
            SELECT g.console_type_id, g.file_name, m.display_title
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
                    if (cursor.getString(0) in listed) add(game(cursor.getString(0), cursor.getString(1), cursor.getString(2)))
                }
            }
        }
    }

    private fun game(typeId: String, fileName: String, displayTitle: String?) =
        Game(typeId, fileName, displayTitle ?: fileName.substringBeforeLast('.'))

    // Adds and removes rows rather than rewriting them, so a game still in the
    // folder keeps its metadata and plays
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
            // Matched on the folder too: one picked during this scan has had
            // its time cleared, and must keep it cleared to be scanned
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
        // Box art is named without the extension, so a file still in the
        // folder under another extension keeps what it shares
        val kept = files.mapTo(HashSet()) { it.nameWithoutExtension }
        for (fileName in gone.keys) {
            if (fileName.substringBeforeLast('.') !in kept) boxArt(console.typeId, fileName).delete()
        }
    }

    private fun count(sql: String, typeId: String): Int =
        database.readableDatabase.rawQuery(sql, arrayOf(typeId)).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
}

/** Null for a folder that cannot be read: any folder without All Files Access on stock Android 11+ (doc §8). */
private fun romFiles(folder: File, extensions: Set<String>): List<File>? {
    val files = (folder.listFiles() ?: return null)
        // isFile last: it is a stat per file, where the name checks are free
        .filter { !it.name.startsWith(".") && it.extension.lowercase() in extensions && it.isFile }
    val members = files.filter(::isDiscSet).flatMap(::discSetMembers).mapTo(HashSet()) { it.lowercase() }
    return files.filterNot { it.name.lowercase() in members }
}
