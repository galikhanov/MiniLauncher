package com.example.minilauncher

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/*
 * The launcher's own database, in private storage: the RetroArch builds a
 * console can launch into, the consoles the user added (Consoles.kt), and
 * their games with what was scraped about them (GameLibrary.kt). The console
 * catalogue is not in here - it ships with the code (ConsoleTypes.kt) and is
 * referred to by its type id.
 *
 * A console owns its games and a game its metadata, both through ON DELETE
 * CASCADE, so removing a console is one delete.
 */
class LauncherDatabase(context: Context) : SQLiteOpenHelper(context, NAME, null, VERSION) {

    companion object {
        private const val NAME = "launcher.db"
        private const val VERSION = 6
    }

    init {
        // The scraper writes from its thread while a game list is read on the
        // main one; with a write-ahead log the read does not wait for it
        setWriteAheadLoggingEnabled(true)
    }

    override fun onConfigure(db: SQLiteDatabase) {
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
        createDerivedTables(db)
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

    // The games and what was scraped about them are derived - from the ROM
    // folders and libretro's databases - so an upgrade rebuilds them empty
    // rather than migrating them: the consoles are kept, each folder's scan
    // time cleared so its next game list scans it again, and the metadata is
    // downloaded again. The list is every derived table any version has had,
    // referencing tables before the ones they reference.
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        for (table in listOf("game_genres", "genres", "scrape_misses", "game_metadata", "games")) {
            db.execSQL("DROP TABLE IF EXISTS $table")
        }
        createDerivedTables(db)
        db.execSQL("UPDATE consoles SET roms_dir_modified = NULL")
    }

    // game_metadata holds libretro's record for a found game, one field a
    // column; its NULLs mean "libretro has no value"
    private fun createDerivedTables(db: SQLiteDatabase) {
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
    }
}
