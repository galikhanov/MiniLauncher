package com.example.minilauncher

import android.content.ContentValues
import androidx.compose.runtime.mutableStateListOf

/*
 * The consoles the user has added - the launcher home screen's list, and the
 * values behind a console's settings screen (MainActivity builds both).
 *
 * A console is a ConsoleType from the generated catalogue (ConsoleTypes.kt)
 * plus the choices that catalogue cannot make: which RetroArch build to launch
 * into, which of the type's cores to run, and where its games are kept. The
 * list is Compose state as well as rows in the launcher database
 * (LauncherDatabase.kt): reading it inside composition makes the home screen
 * redraw when a console is added or removed, and every change is written
 * through to its row.
 */

/**
 * One configured console. [typeId] is the catalogue key and doubles as the
 * identity of the entry - a console can be added once, and adding it again
 * edits it.
 */
data class Console(
    val typeId: String,
    val retroarchPkg: String,
    val core: String,
    /**
     * Folder scanned for this console's games, empty until one is picked -
     * there is no folder that is right by default, so a new console has none.
     */
    val romsDir: String,
) {
    /** Null once the catalogue no longer carries the stored type. */
    val type: ConsoleType?
        get() = consoleType(typeId)

    /**
     * The stored core as the catalogue knows it - the three names RetroArch
     * files it under (ConsoleTypes.kt). Null for a core the catalogue has
     * dropped, as for a dropped type.
     */
    val coreEntry: Core?
        get() = type?.core(core)
}

/** A RetroArch build games can be launched into (doc §4), as the retroarch_builds table has it. */
data class RetroArchBuild(
    val pkg: String,
    /** What the form's RetroArch row displays - the package names are too long for a row. */
    val abi: String,
    /** What the Play Store lists the build as - the name to look for there. */
    val storeName: String,
)

class ConsoleStore(private val database: LauncherDatabase) {

    companion object {
        // Not the first build: the 64-bit one is what this design was
        // verified against (doc §1) and what the target device runs
        const val DEFAULT_RETROARCH_PKG = "com.retroarch.aarch64"
    }

    /** The builds a console can launch into, in the order its form steps through them. */
    val builds: List<RetroArchBuild> = loadBuilds()

    fun build(pkg: String): RetroArchBuild = builds.first { it.pkg == pkg }

    /** Added consoles, by name - the order the home screen lists them in. */
    val consoles = mutableStateListOf<Console>().apply { addAll(load().sortedBy(::sortKey)) }

    fun find(typeId: String): Console? = consoles.find { it.typeId == typeId }

    /**
     * Adds a console, or replaces the one already registered for its type. A
     * changed folder forgets when the old one was scanned, so the next game
     * list scans the new one (GameLibrary.kt).
     */
    fun save(console: Console) {
        val existing = consoles.indexOfFirst { it.typeId == console.typeId }
        val values = ContentValues().apply {
            put("retroarch_package", console.retroarchPkg)
            put("core", console.core)
            put("roms_dir", console.romsDir)
        }
        if (existing >= 0) {
            if (consoles[existing].romsDir != console.romsDir) values.putNull("roms_dir_modified")
            database.writableDatabase.update("consoles", values, "type_id = ?", arrayOf(console.typeId))
            consoles[existing] = console
        } else {
            values.put("type_id", console.typeId)
            database.writableDatabase.insertOrThrow("consoles", null, values)
            val after = consoles.indexOfFirst { sortKey(it) > sortKey(console) }
            consoles.add(if (after < 0) consoles.size else after, console)
        }
    }

    /** Removes the console, and with it every game and metadata row it had. */
    fun remove(typeId: String) {
        database.writableDatabase.delete("consoles", "type_id = ?", arrayOf(typeId))
        consoles.removeAll { it.typeId == typeId }
    }

    private fun sortKey(console: Console) = console.type?.name.orEmpty().lowercase()

    private fun loadBuilds(): List<RetroArchBuild> =
        database.readableDatabase.rawQuery(
            "SELECT package, abi, store_name FROM retroarch_builds ORDER BY rowid",
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(RetroArchBuild(cursor.getString(0), cursor.getString(1), cursor.getString(2)))
                }
            }
        }

    // A console whose type the catalogue has dropped keeps its row but is not
    // listed; a core the catalogue has dropped falls back to the type's default
    // rather than losing the console, and the user can re-pick it in the form
    private fun load(): List<Console> =
        database.readableDatabase.rawQuery(
            "SELECT type_id, retroarch_package, core, roms_dir FROM consoles",
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val typeId = cursor.getString(0)
                    val type = consoleType(typeId) ?: continue
                    add(
                        Console(
                            typeId = typeId,
                            retroarchPkg = cursor.getString(1),
                            core = cursor.getString(2).takeIf { type.core(it) != null } ?: type.cores.first().file,
                            romsDir = cursor.getString(3),
                        )
                    )
                }
            }
        }
}

/** Steps a value to its next/previous position in [this], wrapping at both ends. */
fun <T> List<T>.cycledFrom(current: T, delta: Int): T {
    val next = indexOf(current) + delta
    return this[((next % size) + size) % size]
}
