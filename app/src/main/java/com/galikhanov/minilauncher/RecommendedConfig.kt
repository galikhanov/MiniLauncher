package com.galikhanov.minilauncher

import android.content.pm.PackageManager
import java.io.File

/*
 * The setup's Configuration step: keys for the launcher's config, and for each
 * added console's core its options and a shader preset, in the folder RetroArch
 * keeps that core's own under (doc §8.1). A reset, not a merge: each file is
 * replaced whole. Written once on that press and RetroArch's from then on,
 * unlike the essential keys RetroArchLaunch re-asserts on every launch (doc
 * §8.2). The tables hold a system's default core only.
 */
object RecommendedConfig {

    // None of the essential keys belong here: the next launch would overwrite them
    val CONFIG: Map<String, String> = mapOf(
        "video_scale_integer" to "true",
        // Smart: overscale, dropping to underscale when that crops too much and
        // to a non-integer scale when the underscale's borders are too wide
        "video_scale_integer_scaling" to "2",
        // Defaults to true on mobile, and with DATADIR passed the overlay dir
        // resolves: this alone keeps the on-screen gamepad off a device with
        // real buttons (doc §4.1)
        "input_overlay_enable" to "false",
        "menu_swap_ok_cancel_buttons" to "false",
        // RetroArch's menu is reached only from the overlay's Settings row, so
        // the tabs that browse content are hidden; netplay's is an enum, 0 hidden
        "content_show_explore" to "false",
        "content_show_favorites" to "false",
        "content_show_images" to "false",
        "content_show_music" to "false",
        "content_show_netplay" to "0",
    )

    /** `<config>/<core name>/<core name>.opt`, by Core.file. */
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
     * `<core name>.glslp`, a `#reference` to a preset under RetroArch's own
     * `shaders_glsl` folder - the one Online Updater > Update GLSL Shaders fills.
     */
    val CORE_SHADERS: Map<String, String> = buildMap {
        // The CRT era. A preset is per core, so the Game Gear gets the CRT look
        // with the rest of Genesis Plus GX.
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

    private class Write(val file: File, val run: () -> Unit)

    /** What [apply] would write, as paths under LAUNCHER_DIR. */
    fun files(packageManager: PackageManager, consoles: List<Console>): List<String> =
        writes(packageManager, consoles).map { it.file.toRelativeString(File(LAUNCHER_DIR)) }

    fun apply(packageManager: PackageManager, consoles: List<Console>) {
        writes(packageManager, consoles).forEach { it.run() }
    }

    // One list behind both, so what the confirmation names is what the press writes
    private fun writes(packageManager: PackageManager, consoles: List<Console>): List<Write> {
        val config = File(RetroArchLaunch.CONFIG_PATH)
        val writes = mutableListOf(Write(config) { writeKeys(config, CONFIG) })
        // Every file is named after the core alone, so consoles sharing one,
        // on one RetroArch build or two, share its files
        for (console in consoles.distinctBy { it.core }) {
            val core = console.core
            val dir = File(RetroArchLaunch.CONFIG_DIR, core.name)
            CORE_OPTIONS[core.file]?.let { keys ->
                val file = File(dir, "${core.name}.opt")
                writes += Write(file) { writeKeys(file, keys) }
            }
            CORE_SHADERS[core.file]?.let { preset ->
                // The shaders are in RetroArch's private storage: a path we can
                // name but not check, and RetroArch follows it from our file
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
