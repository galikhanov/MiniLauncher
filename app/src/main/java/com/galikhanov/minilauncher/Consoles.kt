package com.galikhanov.minilauncher

import android.content.ContentValues
import androidx.compose.runtime.mutableStateListOf

data class Console(
    val type: ConsoleType,
    val retroarchPkg: String,
    val core: Core,
    /** Empty until one is picked: no folder is right by default. */
    val romsDir: String,
    /** The page its games are downloaded from (WebDownloads.kt); null until one is entered. */
    val webSource: String? = null,
) {
    val typeId: String get() = type.id
}

/** A row of the retroarch_builds table (doc §4). [abi] is what the console's settings show. */
data class RetroArchBuild(val pkg: String, val abi: String, val storeName: String)

/** The added consoles: Compose state and `consoles` rows, every change written through. */
class ConsoleStore(private val database: LauncherDatabase) {

    companion object {
        // The build this design was verified against (doc §1), and what the target device runs
        const val DEFAULT_RETROARCH_PKG = "com.retroarch.aarch64"
    }

    val builds: List<RetroArchBuild> = loadBuilds()

    fun build(pkg: String): RetroArchBuild = builds.first { it.pkg == pkg }

    /** In name order, which is how home lists them. */
    val consoles = mutableStateListOf<Console>().apply { addAll(load().sortedBy(::sortKey)) }

    fun find(typeId: String): Console? = consoles.find { it.typeId == typeId }

    /**
     * Adds a console, or replaces the one of its type. A new folder clears when
     * the old one was scanned, so the next game list scans it (GameLibrary.kt).
     */
    fun save(console: Console) {
        val existing = consoles.indexOfFirst { it.typeId == console.typeId }
        val values = ContentValues().apply {
            put("retroarch_package", console.retroarchPkg)
            put("core", console.core.file)
            put("roms_dir", console.romsDir)
            put("web_source", console.webSource)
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

    /** Takes the console's games, metadata and plays with it (ON DELETE CASCADE). */
    fun remove(typeId: String) {
        database.writableDatabase.delete("consoles", "type_id = ?", arrayOf(typeId))
        consoles.removeAll { it.typeId == typeId }
    }

    private fun sortKey(console: Console) = console.type.name.lowercase()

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

    // A type the catalogue has dropped keeps its row but is not listed; a
    // dropped core falls back to the type's default
    private fun load(): List<Console> =
        database.readableDatabase.rawQuery(
            "SELECT type_id, retroarch_package, core, roms_dir, web_source FROM consoles",
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val type = consoleType(cursor.getString(0)) ?: continue
                    add(
                        Console(
                            type = type,
                            retroarchPkg = cursor.getString(1),
                            core = type.core(cursor.getString(2)) ?: type.cores.first(),
                            romsDir = cursor.getString(3),
                            webSource = cursor.getString(4),
                        )
                    )
                }
            }
        }
}
