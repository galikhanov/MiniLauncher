package com.galikhanov.minilauncher

import android.content.Context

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
        // RetroArch's own notices, each a glimpse of RetroArch behind the game:
        // the card at content load, named after the percent-encoded document id
        // (doc §4), the pad's "configured in port 1", and a state's save or load
        "menu_show_load_content_animation" to "false",
        "notification_show_autoconfig" to "false",
        "notification_show_save_state" to "false",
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

    private class Write(val name: String, val run: () -> Unit)

    /** What [apply] would write, as paths under the launcher's folder. */
    fun files(context: Context, consoles: List<Console>): List<String> = writes(context, consoles).map { it.name }

    fun apply(context: Context, consoles: List<Console>) {
        writes(context, consoles).forEach { it.run() }
    }

    // One list behind both, so what the confirmation names is what the press
    // writes. Empty until the folder is granted: the Configuration row asks
    // for it first.
    private fun writes(context: Context, consoles: List<Console>): List<Write> {
        val storage = RetroArchStorage.find(context) ?: return emptyList()
        val writes = mutableListOf<Write>()
        fun write(path: String, text: () -> String) {
            writes += Write(path.removePrefix("${storage.dir}/")) { storage.writeText(path, text()) }
        }
        write(RetroArchLaunch.configPath(storage)) { RetroArchLaunch.configLines(CONFIG) }
        // Every file is named after the core alone, so consoles sharing one share its files
        for (core in consoles.map { it.core }.distinct()) {
            val dir = "${RetroArchLaunch.configDir(storage)}/${core.name}"
            CORE_OPTIONS[core.file]?.let { keys ->
                write("$dir/${core.name}.opt") { RetroArchLaunch.configLines(keys) }
            }
            CORE_SHADERS[core.file]?.let { preset ->
                val dataDir = RetroArchLaunch.dataDir(context.packageManager) ?: return@let
                write("$dir/${core.name}.glslp") { "#reference \"$dataDir/shaders/shaders_glsl/$preset\"\n" }
            }
        }
        return writes
    }
}
