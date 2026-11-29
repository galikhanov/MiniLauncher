package com.example.minilauncher

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class LauncherDatabase private constructor(context: Context) : SQLiteOpenHelper(context, NAME, null, VERSION) {

    companion object {
        private const val NAME = "launcher.db"
        private const val VERSION = 9

        @Volatile
        private var instance: LauncherDatabase? = null

        // One helper per process: the activity and the overlay service share the file
        fun get(context: Context): LauncherDatabase =
            instance ?: synchronized(this) {
                instance ?: LauncherDatabase(context.applicationContext).also { instance = it }
            }
    }

    init {
        // So a game list read on the main thread does not wait for the scraper's writes
        setWriteAheadLoggingEnabled(true)
    }

    // In onOpen, which runs after onUpgrade and outside its transaction, rather
    // than onConfigure: a migration that rebuilds a table can then drop the old
    // one without ON DELETE CASCADE emptying the tables under it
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
                roms_dir_modified INTEGER,
                web_source TEXT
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
        // A NULL means libretro has no value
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
        createApps(db)
        // Every package must also be in the manifest's <queries>, or it looks
        // not installed on Android 11+. The 32-bit build is not on the Play
        // Store; it comes from retroarch.com.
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

    // One step per version, oldest first, keeping the rows; the rules are in CLAUDE.md
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 6) {
            recreate(db)
            return
        }
        if (oldVersion < 7) createPlays(db)
        if (oldVersion < 8) createApps(db)
        if (oldVersion < 9) db.execSQL("ALTER TABLE consoles ADD COLUMN web_source TEXT")
    }

    // Wall-clock milliseconds: a play can outlast a boot, and the boot-relative
    // clocks restart. Open while ended_at is NULL.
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

    // An app has a row only once its category is picked by hand; any other
    // takes the one Android gives it (Apps.kt)
    private fun createApps(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE app_categories (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL
            )
            """
        )
        for ((id, name) in listOf("app" to "App", "game" to "Game")) {
            db.insertOrThrow(
                "app_categories",
                null,
                ContentValues().apply {
                    put("id", id)
                    put("name", name)
                },
            )
        }
        db.execSQL(
            """
            CREATE TABLE apps (
                package TEXT PRIMARY KEY,
                category TEXT NOT NULL REFERENCES app_categories(id)
            )
            """
        )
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
