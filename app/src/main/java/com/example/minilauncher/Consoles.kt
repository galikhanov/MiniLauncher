package com.example.minilauncher

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/*
 * The consoles the user has added - the launcher home screen's list, and the
 * values behind a console's settings screen (MainActivity builds both).
 *
 * A console is a ConsoleType from the generated catalogue (ConsoleTypes.kt)
 * plus the choices that catalogue cannot make: which RetroArch build to launch
 * into, which of the type's cores to run, and where its games are kept. The
 * list is Compose state as well as a SharedPreferences entry: reading it
 * inside composition makes the home screen redraw when a console is added or
 * removed, writing it persists the list for the next launch.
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

    /**
     * The ROM files in [romsDir], by name, a multi-file game counted once: a
     * playlist or cue sheet stands in for the files it names (DiscSets.kt).
     * Scanned afresh on every call, so a newly copied ROM appears without an
     * app restart. Finds nothing without All Files Access on stock Android
     * 11+, which is what the home screen's storage row grants (doc §8).
     */
    fun games(): List<File> {
        val extensions = type?.extensions ?: return emptyList()
        if (romsDir.isEmpty()) return emptyList()
        val files = File(romsDir).listFiles()
            .orEmpty()
            .filter {
                it.isFile && !it.name.startsWith(".") && it.extension.lowercase() in extensions
            }
        val members = files.filter(::isDiscSet).flatMap(::discSetMembers).mapTo(HashSet()) { it.lowercase() }
        return files
            .filterNot { it.name.lowercase() in members }
            .sortedBy { it.name.lowercase() }
    }
}

class ConsoleStore(context: Context) {

    companion object {
        private const val KEY_CONSOLES = "consoles"

        private const val FIELD_TYPE = "type"
        private const val FIELD_PKG = "pkg"
        private const val FIELD_CORE = "core"
        private const val FIELD_ROMS_DIR = "roms"

        // The RetroArch builds we can launch into (doc §4), keyed by the label
        // the settings row shows - the package names are too long for a row,
        // so its description names the selected one instead. Every package
        // here must also be in the manifest's <queries> block, or it looks
        // "not installed" to us even when it is (Android 11+ visibility).
        val RETROARCH_BUILDS = mapOf(
            "Universal" to "com.retroarch",
            "AArch32" to "com.retroarch.ra32",
            "AArch64" to "com.retroarch.aarch64",
        )

        // Not the first entry: the 64-bit build is the one this design was
        // verified against (doc §1) and the one the target device runs
        const val DEFAULT_RETROARCH_PKG = "com.retroarch.aarch64"

        // What the Play Store lists each build as - the name to look for
        // there (the setup's Install RetroArch step). The 32-bit build is
        // not on the store at all; it comes from retroarch.com.
        private val RETROARCH_STORE_NAMES = mapOf(
            "com.retroarch" to "RetroArch",
            "com.retroarch.ra32" to "RetroArch (32-bit)",
            "com.retroarch.aarch64" to "RetroArch Plus",
        )

        /** ABI label of a build - what the form's RetroArch row displays. */
        fun retroarchAbi(pkg: String): String =
            RETROARCH_BUILDS.entries.first { it.value == pkg }.key

        /** A build as the Play Store names it. */
        fun retroarchStoreName(pkg: String): String = RETROARCH_STORE_NAMES.getValue(pkg)
    }

    private val prefs = context.getSharedPreferences(LAUNCHER_PREFS, Context.MODE_PRIVATE)

    /** Added consoles, by name - the order the home screen lists them in. */
    val consoles = mutableStateListOf<Console>().apply { addAll(load().sortedBy(::sortKey)) }

    fun find(typeId: String): Console? = consoles.find { it.typeId == typeId }

    /** Adds a console, or replaces the one already registered for its type. */
    fun save(console: Console) {
        val existing = consoles.indexOfFirst { it.typeId == console.typeId }
        if (existing >= 0) {
            consoles[existing] = console
        } else {
            val after = consoles.indexOfFirst { sortKey(it) > sortKey(console) }
            consoles.add(if (after < 0) consoles.size else after, console)
        }
        persist()
    }

    fun remove(typeId: String) {
        consoles.removeAll { it.typeId == typeId }
        persist()
    }

    private fun sortKey(console: Console) = console.type?.name.orEmpty().lowercase()

    private fun load(): List<Console> {
        val stored = prefs.getString(KEY_CONSOLES, null) ?: return emptyList()
        val array = try {
            JSONArray(stored)
        } catch (e: org.json.JSONException) {
            return emptyList()
        }
        return (0 until array.length()).mapNotNull { i ->
            val entry = array.optJSONObject(i) ?: return@mapNotNull null
            val typeId = entry.optString(FIELD_TYPE)
            val type = consoleType(typeId) ?: return@mapNotNull null
            Console(
                typeId = typeId,
                // A build or core that is no longer offered (renamed package,
                // edited catalogue) falls back rather than dropping the
                // console: the user keeps the entry and can re-pick in the form
                retroarchPkg = entry.optString(FIELD_PKG)
                    .takeIf { it in RETROARCH_BUILDS.values } ?: DEFAULT_RETROARCH_PKG,
                core = entry.optString(FIELD_CORE)
                    .takeIf { type.core(it) != null } ?: type.cores.first().file,
                // Empty on an entry written before the field existed, which is
                // the same state as a console whose folder is yet to be picked
                romsDir = entry.optString(FIELD_ROMS_DIR),
            )
        }
    }

    private fun persist() {
        val array = JSONArray()
        for (console in consoles) {
            array.put(
                JSONObject()
                    .put(FIELD_TYPE, console.typeId)
                    .put(FIELD_PKG, console.retroarchPkg)
                    .put(FIELD_CORE, console.core)
                    .put(FIELD_ROMS_DIR, console.romsDir)
            )
        }
        prefs.edit { putString(KEY_CONSOLES, array.toString()) }
    }
}

/** Steps a value to its next/previous position in [this], wrapping at both ends. */
fun <T> List<T>.cycledFrom(current: T, delta: Int): T {
    val next = indexOf(current) + delta
    return this[((next % size) + size) % size]
}
