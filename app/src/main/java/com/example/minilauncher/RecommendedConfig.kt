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
 * A reset, not a merge: each file is replaced whole, so whatever RetroArch had
 * saved into it - the user's own settings included - is gone, which is what
 * the confirmation warns of. Written on that press and RetroArch's from then
 * on, unlike the launcher's essential keys, which RetroArchLaunch re-asserts on
 * every launch; a value the user then changes in RetroArch's menu and saves
 * stays changed until the step is taken again.
 *
 * The tables are keyed by Core.file, the id a console stores, and hold entries
 * for a system's default core only (the first of its ConsoleType's cores);
 * another core the user picks is theirs to configure.
 */
object RecommendedConfig {

    /**
     * Keys set in the launcher's config (RetroArchLaunch.CONFIG_PATH). None of
     * the launcher's essential keys belong here - the next launch would
     * overwrite them anyway.
     */
    val CONFIG: Map<String, String> = mapOf(
        "video_scale_integer" to "true",
        "menu_swap_ok_cancel_buttons" to "false",
        // RetroArch's main menu is reached from the overlay's Settings row
        // alone, so the tabs that browse content are hidden; netplay's is an
        // enum, 0 hidden
        "content_show_explore" to "false",
        "content_show_favorites" to "false",
        "content_show_images" to "false",
        "content_show_music" to "false",
        "content_show_netplay" to "0",
    )

    /**
     * Preemptive frames: RetroArch re-runs the last frame with the new input,
     * cutting a frame of lag for the cost of emulating twice (the count is
     * `run_ahead_frames`, 1 by default). Only for the 8- and 16-bit cores,
     * which have that headroom on the target device.
     */
    private val LOW_LATENCY = mapOf(
        "preemptive_frames_enable" to "true",
    )

    /**
     * A core's config override, `<config>/<core name>/<core name>.cfg`, which
     * RetroArch loads over the main config whenever that core runs.
     */
    val CORE_OVERRIDES: Map<String, Map<String, String>> = mapOf(
        "nestopia" to LOW_LATENCY,
        "snes9x" to LOW_LATENCY,
        "mgba" to LOW_LATENCY,
        "gambatte" to LOW_LATENCY,
        "genesis_plus_gx" to LOW_LATENCY,
    )

    /** A core's options, `<config>/<core name>/<core name>.opt`. */
    val CORE_OPTIONS: Map<String, Map<String, String>> = mapOf(
        "mgba" to mapOf(
            "mgba_color_correction" to "Auto",
            "mgba_interframe_blending" to "lcd_ghosting",
        ),
        "gambatte" to mapOf(
            "gambatte_gb_colorization" to "internal",
            "gambatte_gb_internal_palette" to "GB - DMG",
            "gambatte_mix_frames" to "lcd_ghosting",
        ),
    )

    /**
     * A core's shader preset, as a path under RetroArch's own `shaders_glsl`
     * folder - the one Online Updater > Update GLSL Shaders fills, which the
     * Shaders step points the user at. Written as `<core name>.glslp`, a
     * `#reference` to that preset (doc §8.1).
     */
    val CORE_SHADERS: Map<String, String> = buildMap {
        // Home consoles and arcade boards of the CRT era, up to the 32/64-bit
        // generation - the systems a CRT look is for. Genesis Plus GX also
        // runs the Game Gear, which gets the CRT preset with the rest of its
        // core: a preset is per core, and the Genesis is the core's main use.
        for (core in listOf(
            "stella", "atari800", "prosystem", "virtualjaguar", "opera", "same_cdi",
            "freechaf", "freeintv", "o2em", "mamemess", "bluemsx", "uzem",
            "nestopia", "fceumm", "snes9x", "mupen64plus_next_gles3",
            "gearsystem", "genesis_plus_gx", "picodrive", "mednafen_saturn",
            "mednafen_pce", "mednafen_supergrafx", "mednafen_pcfx", "pcsx_rearmed",
            "fbneo", "mame2003_plus",
        )) put(core, "crt/crtglow_lanczos.glslp")
        // Handhelds with an LCD
        for (core in listOf(
            "gambatte", "mgba", "handy", "mednafen_ngp", "mednafen_wswan",
            "pokemini", "potator", "sameduck",
        )) put(core, "handheld/lcd3x.glslp")
    }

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
            writes += Write(config) { writeKeys(config, CONFIG) }
        }
        // By core, not by console: every file below is named after the core
        // alone, so two consoles sharing one - and two builds of RetroArch
        // sharing it - are one set of files, written once
        for (console in consoles.distinctBy { it.core }) {
            val core = console.coreEntry ?: continue
            val dir = File(RetroArchLaunch.CONFIG_DIR, core.name)
            CORE_OVERRIDES[core.file]?.let { keys ->
                val file = File(dir, "${core.name}.cfg")
                writes += Write(file) { writeKeys(file, keys) }
            }
            CORE_OPTIONS[core.file]?.let { keys ->
                val file = File(dir, "${core.name}.opt")
                writes += Write(file) { writeKeys(file, keys) }
            }
            CORE_SHADERS[core.file]?.let { preset ->
                // The shaders live in RetroArch's private storage, under the
                // DATADIR it is launched with (doc §4.1) - a path the launcher
                // can name but not check; no RetroArch, no preset to name.
                // One preset file per core, so where two builds run the same
                // core it names the build of the first console using it.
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

    private fun writeKeys(file: File, keys: Map<String, String>) {
        file.parentFile?.mkdirs()
        file.writeText(RetroArchLaunch.configLines(keys))
    }
}
