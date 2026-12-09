package com.galikhanov.minilauncher

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class LauncherDatabase private constructor(context: Context) : SQLiteOpenHelper(context, NAME, null, VERSION) {

    companion object {
        private const val NAME = "launcher.db"
        private const val VERSION = 1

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
            CREATE TABLE consoles (
                type_id TEXT PRIMARY KEY,
                core TEXT NOT NULL,
                roms_tree TEXT,
                roms_tree_modified INTEGER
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
                developer TEXT,
                publisher TEXT,
                genre TEXT
            )
            """
        )
        // Wall-clock milliseconds: a play can outlast a boot, and the boot-relative
        // clocks restart. Open while ended_at is NULL.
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
        // An app has a row only once its category is picked by hand; any other
        // takes the one Android gives it (Apps.kt)
        db.execSQL(
            """
            CREATE TABLE apps (
                package TEXT PRIMARY KEY,
                category TEXT NOT NULL REFERENCES app_categories(id)
            )
            """
        )
    }

    // One step per version, oldest first, keeping the rows; the rules are in AGENTS.md
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
}
