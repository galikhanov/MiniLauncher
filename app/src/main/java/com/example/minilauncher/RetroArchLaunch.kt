package com.example.minilauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Environment
import java.io.File

// Writable by us and readable by RetroArch, which our Android/data is not.
// Derived rather than hardcoded: the root differs per Android user profile.
val LAUNCHER_DIR: String
    get() = "${Environment.getExternalStorageDirectory()}/MiniLauncher"

object RetroArchLaunch {
    val CONFIG_PATH: String
        get() = "$LAUNCHER_DIR/retroarch.cfg"

    /** Where RetroArch's menu saves a folder per core: its overrides, options and preset (doc §8.1). */
    val CONFIG_DIR: String
        get() = "$LAUNCHER_DIR/config"

    // Pinned by key rather than through the SDCARD extra, so a config saved from
    // RetroArch's menu cannot move them: the overlay reads the states, and the
    // user has to reach the saves. Every other user directory (system/BIOS,
    // playlists, remaps, cheats) stays in RetroArch's private storage (doc §4.1).
    val RETROARCH_DIRS: Map<String, String>
        get() = mapOf(
            "rgui_config_directory" to CONFIG_DIR,
            "savefile_directory" to "$LAUNCHER_DIR/saves",
            "savestate_directory" to SaveStates.DIR,
        )

    private const val CONFIG_MARKER = "# MiniLauncher"

    // The keys re-asserted on every launch (doc §4, §5, §8); everything else in
    // the file is what the user saved from RetroArch's menu
    private fun requiredConfig(menuButton: MenuButton, resume: Boolean): Map<String, String> = buildMap {
        put("network_cmd_enable", "true")
        put("network_cmd_port", NciClient.PORT.toString())
        // Saving is the user's act in RetroArch's menu: an exit that also
        // rewrites a 3000-line file is slower, and the overlay's Quit races it
        put("config_save_on_exit", "false")
        // QUIT otherwise needs a confirming second press
        put("confirm_quit", "false")
        put("ai_service_enable", "true")
        // The trailing slash matters: RetroArch appends its own query params
        put("ai_service_url", "http://localhost:${OverlayService.AI_SERVICE_PORT}/")
        // Image mode. The default, speech, would stop in-flight audio on the
        // next press instead of posting.
        put("ai_service_mode", "0")
        // The keyboard bind; only the pad button opens the menu
        put("input_ai_service", "nul")
        put("input_ai_service_btn", menuButton.padButton.toString())
        putAll(RETROARCH_DIRS)
        // The overlay finds a slot's state by path (SaveStates.kt): a subfolder
        // per core, since a state loads only in the core that made it, and no
        // per-content-folder level
        put("sort_savestates_enable", "true")
        put("sort_savestates_by_content_enable", "false")
        // <state file>.png beside every state, the slot panel's preview. Taken
        // from the core's cached frame, so a save made from the overlay, with
        // RetroArch idle, gets one too (doc §7.1)
        put("savestate_thumbnail_enable", "true")
        // <content>.state.auto, written on every exit and read back at content
        // start on a resume launch alone (doc §7.1)
        put("savestate_auto_save", "true")
        put("savestate_auto_load", resume.toString())
        // Defaults to true on mobile, and with DATADIR passed the overlay dir
        // resolves: this alone keeps the on-screen gamepad off a device with
        // real buttons (doc §4.1)
        put("input_overlay_enable", "false")
    }

    fun writeConfig(menuButton: MenuButton, resume: Boolean) {
        assertConfigKeys(File(CONFIG_PATH), requiredConfig(menuButton, resume), CONFIG_MARKER)
        // RetroArch ignores a directory key whose folder does not exist and
        // falls back to its default (verified on 1.22.2)
        RETROARCH_DIRS.values.forEach { File(it).mkdirs() }
    }

    /**
     * Sets [keys] at the end of a RetroArch config file, keeping every other
     * line. Earlier lines for the keys are dropped: on a duplicate RetroArch
     * takes the first occurrence, and its save writes every key it knows (doc
     * §8). RetroArch drops the [marker] line on save.
     */
    fun assertConfigKeys(file: File, keys: Map<String, String>, marker: String) {
        file.parentFile?.mkdirs()
        val kept = if (file.exists()) {
            file.readLines().filterNot { line ->
                line == marker || line.substringBefore('=').trim() in keys
            }
        } else {
            emptyList()
        }
        file.writeText((kept + marker).joinToString(separator = "\n", postfix = "\n") + configLines(keys))
    }

    fun configLines(keys: Map<String, String>): String =
        keys.entries.joinToString(separator = "\n", postfix = "\n") { "${it.key} = \"${it.value}\"" }

    /** RetroArch's data dir as the system has it; null when not installed. */
    fun dataDir(packageManager: PackageManager, retroarchPkg: String): String? =
        try {
            @Suppress("DEPRECATION")
            packageManager.getApplicationInfo(retroarchPkg, 0).dataDir
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }

    /** The message to show when RetroArch could not be started; null when it was. */
    fun start(context: Context, console: Console, romPath: String): String? {
        if (!File(romPath).exists()) return "ROM not found: $romPath"
        val dataDir = dataDir(context.packageManager, console.retroarchPkg)
            ?: return "RetroArch (${console.retroarchPkg}) is not installed"
        val intent = Intent(Intent.ACTION_MAIN).apply {
            component = ComponentName(
                console.retroarchPkg,
                "com.retroarch.browser.retroactivity.RetroActivityFuture"
            )
            putExtra("ROM", romPath)
            // Must be an absolute path (doc §4.3)
            putExtra("LIBRETRO", "$dataDir/cores/${console.core.file}_libretro_android.so")
            putExtra("CONFIGFILE", CONFIG_PATH)
            // Where the installed half lives (assets, shaders, cores, info).
            // No SDCARD: the user directories are pinned in the config instead
            // (doc §4.1).
            putExtra("DATADIR", dataDir)
            putExtra("IME", "com.android.inputmethod.latin/.LatinIME")
            addCategory(Intent.CATEGORY_LAUNCHER)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        }
        return try {
            context.startActivity(intent)
            null
        } catch (e: Exception) {
            "Failed to start RetroArch: ${e.message}"
        }
    }
}
