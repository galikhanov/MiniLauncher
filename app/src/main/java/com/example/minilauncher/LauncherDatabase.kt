package com.example.minilauncher

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/*
 * The launcher's own database, in private storage: the RetroArch builds a
 * console can launch into, the consoles the user added (Consoles.kt), and
 * their games with what was scraped about them and when they were played
 * (GameLibrary.kt). The console catalogue is not in here - it ships with the
 * code (ConsoleTypes.kt) and is referred to by its type id.
 *
 * A console owns its games and a game its metadata and plays, all through ON
 * DELETE CASCADE, so removing a console is one delete.
 */
class LauncherDatabase private constructor(context: Context) : SQLiteOpenHelper(context, NAME, null, VERSION) {

    companion object {
        private const val NAME = "launcher.db"
        private const val VERSION = 7

        @Volatile
        private var instance: LauncherDatabase? = null

        // One helper for the process: the launcher reads and the overlay
        // service writes the same file, and two helpers would each run the
        // upgrade check on their own connection
        fun get(context: Context): LauncherDatabase =
            instance ?: synchronized(this) {
                instance ?: LauncherDatabase(context.applicationContext).also { instance = it }
            }
    }

    init {
        // The scraper writes from its thread while a game list is read on the
        // main one; with a write-ahead log the read does not wait for it
        setWriteAheadLoggingEnabled(true)
    }

    // In onOpen rather than onConfigure: onUpgrade runs with them off, so a
    // migration that rebuilds a table can drop the old one without ON DELETE
    // CASCADE emptying the tables under it. onOpen comes after onUpgrade and
    // outside its transaction, inside which the setting cannot change.
    override fun onOpen(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE retroarch_builds (
                package TEXT PRIMARY KEY,
                abi TEXT NOT NULL,
                store_name TEXT NOT NULL
            )
            """
        )
        db.execSQL(
            """
            CREATE TABLE consoles (
                type_id TEXT PRIMARY KEY,
                retroarch_package TEXT NOT NULL REFERENCES retroarch_builds(package),
                core TEXT NOT NULL,
                roms_dir TEXT NOT NULL,
                roms_dir_modified INTEGER
            )
            """
        )
        db.execSQL(
            """
            CREATE TABLE games (
                id INTEGER PRIMARY KEY,
                console_type_id TEXT NOT NULL REFERENCES consoles(type_id) ON DELETE CASCADE,
                file_name TEXT NOT NULL,
                UNIQUE (console_type_id, file_name)
            )
            """
        )
        // libretro's record for a found game, one field a column; its NULLs
        // mean "libretro has no value"
        db.execSQL(
            """
            CREATE TABLE game_metadata (
                game_id INTEGER PRIMARY KEY REFERENCES games(id) ON DELETE CASCADE,
                display_title TEXT NOT NULL,
                region TEXT,
                year INTEGER,
                month INTEGER,
                developer TEXT,
                publisher TEXT,
                genre TEXT,
                players INTEGER,
                esrb_rating TEXT,
                franchise TEXT,
                description TEXT
            )
            """
        )
        createPlays(db)
        // In the order a console's form steps through them. Every package
        // here must also be in the manifest's <queries> block, or it looks
        // "not installed" to us even when it is (Android 11+ visibility). The
        // store name is what the Play Store lists a build as; the 32-bit one
        // is not on the store at all, it comes from retroarch.com.
        for ((pkg, abi, storeName) in listOf(
            Triple("com.retroarch", "Universal", "RetroArch"),
            Triple("com.retroarch.ra32", "AArch32", "RetroArch (32-bit)"),
            Triple("com.retroarch.aarch64", "AArch64", "RetroArch Plus"),
        )) {
            db.insertOrThrow(
                "retroarch_builds",
                null,
                ContentValues().apply {
                    put("package", pkg)
                    put("abi", abi)
                    put("store_name", storeName)
                },
            )
        }
    }

    // One step per version, oldest first, each making only its own change so
    // the rows survive it - the rules for writing one are in CLAUDE.md. A
    // database older than the oldest version kept is started again from
    // onCreate rather than migrated.
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 6) {
            recreate(db)
            return
        }
        if (oldVersion < 7) createPlays(db)
    }

    // One row per launch, its edges in epoch milliseconds - wall-clock time,
    // since a play can outlast a boot and the boot-relative clocks restart.
    // Open while ended_at is NULL; screen_off_since is set while the screen is
    // off, and the off time is added to screen_off_ms when it comes back on
    // (GameLibrary.startPlay).
    private fun createPlays(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE plays (
                id INTEGER PRIMARY KEY,
                game_id INTEGER NOT NULL REFERENCES games(id) ON DELETE CASCADE,
                started_at INTEGER NOT NULL,
                ended_at INTEGER,
                screen_off_since INTEGER,
                screen_off_ms INTEGER NOT NULL DEFAULT 0
            )
            """
        )
        db.execSQL("CREATE INDEX plays_game ON plays (game_id, started_at)")
    }

    private fun recreate(db: SQLiteDatabase) {
        val tables = db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' AND name != 'android_metadata'",
            null,
        ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0)) } }
        for (table in tables) db.execSQL("DROP TABLE \"$table\"")
        onCreate(db)
    }
}
