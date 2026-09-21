package com.example.minilauncher

import android.content.pm.PackageManager
import java.io.File

/*
 * The recommended RetroArch setup, written by the Setup screen's Configuration
 * step once the user has confirmed it (MainActivity.kt): keys for the
 * launcher's config, and for each added console's core an override, core
 * options and a shader preset - each a file in the folder RetroArch keeps that
 * core's own under (doc §8.1), so RetroArch loads them exactly as it would its
 * own.
 *
 * Written on that press and RetroArch's from then on - unlike the launcher's
 * essential keys, which RetroArchLaunch re-asserts on every launch. A value the
 * user then changes in RetroArch's menu and saves stays changed; writing again
 * puts the recommended one back, which is what the confirmation warns of.
 *
 * The tables are keyed by Core.file, the id a console stores.
 */
object RecommendedConfig {

    /**
     * Keys set in the launcher's config (RetroArchLaunch.CONFIG_PATH). None of
     * the launcher's essential keys belong here - the next launch would
     * overwrite them anyway.
     */
    val CONFIG: Map<String, String> = emptyMap()

    /**
     * A core's config override, `<config>/<core name>/<core name>.cfg`, which
     * RetroArch loads over the main config whenever that core runs.
     */
    val CORE_OVERRIDES: Map<String, Map<String, String>> = emptyMap()

    /** A core's options, `<config>/<core name>/<core name>.opt`. */
    val CORE_OPTIONS: Map<String, Map<String, String>> = emptyMap()

    /**
     * A core's shader preset, as a path under RetroArch's own `shaders_glsl`
     * folder - the one Online Updater > Update GLSL Shaders fills, which the
     * Shaders step points the user at. Written as `<core name>.glslp`, a
     * `#reference` to that preset (doc §8.1).
     */
    val CORE_SHADERS: Map<String, String> = emptyMap()

    private const val MARKER = "# MiniLauncher recommended"

    /** One file the step writes, and how. */
    private class Write(val file: File, val run: () -> Unit)

    /** The files [apply] would write for [consoles], as paths under LAUNCHER_DIR - what the confirmation lists. */
    fun files(packageManager: PackageManager, consoles: List<Console>): List<String> =
        writes(packageManager, consoles).map { it.file.toRelativeString(File(LAUNCHER_DIR)) }

    /** Writes the tables above for [consoles]; a core with no entry in a table gets no file for it. */
    fun apply(packageManager: PackageManager, consoles: List<Console>) {
        writes(packageManager, consoles).forEach { it.run() }
    }

    // One list behind both, so what the confirmation names is what the press
    // writes. A core shared by two consoles is written once.
    private fun writes(packageManager: PackageManager, consoles: List<Console>): List<Write> {
        val writes = mutableListOf<Write>()
        if (CONFIG.isNotEmpty()) {
            val config = File(RetroArchLaunch.CONFIG_PATH)
            writes += Write(config) { RetroArchLaunch.assertConfigKeys(config, CONFIG, MARKER) }
        }
        for (console in consoles.distinctBy { it.retroarchPkg to it.core }) {
            val core = console.type?.core(console.core) ?: continue
            val dir = File(RetroArchLaunch.CONFIG_DIR, core.name)
            CORE_OVERRIDES[core.file]?.let { keys ->
                val file = File(dir, "${core.name}.cfg")
                writes += Write(file) { RetroArchLaunch.assertConfigKeys(file, keys, MARKER) }
            }
            CORE_OPTIONS[core.file]?.let { keys ->
                val file = File(dir, "${core.name}.opt")
                writes += Write(file) { RetroArchLaunch.assertConfigKeys(file, keys, MARKER) }
            }
            CORE_SHADERS[core.file]?.let { preset ->
                // The shaders live in RetroArch's private storage, under the
                // DATADIR it is launched with (doc §4.1) - a path the launcher
                // can name but not check; no RetroArch, no preset to name
                val dataDir = RetroArchLaunch.dataDir(packageManager, console.retroarchPkg) ?: return@let
                val file = File(dir, "${core.name}.glslp")
                writes += Write(file) {
                    dir.mkdirs()
                    file.writeText("#reference \"$dataDir/shaders/shaders_glsl/$preset\"\n")
                }
            }
        }
        return writes
    }
}
