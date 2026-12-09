package com.galikhanov.minilauncher

import android.content.ContentValues
import android.net.Uri
import androidx.compose.runtime.mutableStateListOf

data class Console(
    val type: ConsoleType,
    val core: Core,
    /**
     * The ROM folder, as the tree the user picked, whose kept grant is lent
     * to RetroArch; null until one is picked, as no folder is right by default.
     */
    val romsTree: Uri? = null,
) {
    val typeId: String get() = type.id
}

/** The added consoles: Compose state and `consoles` rows, every change written through. */
class ConsoleStore(private val database: LauncherDatabase) {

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
            put("core", console.core.file)
            put("roms_tree", console.romsTree?.toString())
        }
        if (existing >= 0) {
            if (consoles[existing].romsTree != console.romsTree) values.putNull("roms_tree_modified")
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

    // A type the catalogue has dropped keeps its row but is not listed; a
    // dropped core falls back to the type's default
    private fun load(): List<Console> =
        database.readableDatabase.rawQuery(
            "SELECT type_id, core, roms_tree FROM consoles",
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val type = consoleType(cursor.getString(0)) ?: continue
                    add(
                        Console(
                            type = type,
                            core = type.core(cursor.getString(1)) ?: type.cores.first(),
                            romsTree = cursor.getString(2)?.let(Uri::parse),
                        )
                    )
                }
            }
        }
}
