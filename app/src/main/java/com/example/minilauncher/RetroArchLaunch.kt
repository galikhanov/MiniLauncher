package com.example.minilauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Environment
import java.io.File

/*
 * The RetroArch half of a launch: the config file the launcher owns and the
 * keys it re-asserts in it (doc §8), the folders that config names (doc §4.1),
 * and the intent that starts RetroArch with them (doc §4). MainActivity decides
 * what to launch and when; nothing here touches a screen.
 */

// Our folder in shared storage: writable by us, readable by RetroArch (our
// Android/data would be unreadable to it). Root derived, not hardcoded - it
// differs per Android user profile.
val LAUNCHER_DIR: String
    get() = "${Environment.getExternalStorageDirectory()}/MiniLauncher"

object RetroArchLaunch {
    val CONFIG_PATH: String
        get() = "$LAUNCHER_DIR/retroarch.cfg"

    /** RetroArch's menu-config directory: a folder per core for its overrides, options and preset (doc §8.1). */
    val CONFIG_DIR: String
        get() = "$LAUNCHER_DIR/config"

    // The RetroArch directories the launcher has a stake in, pinned in the
    // config by key rather than anchored through the SDCARD extra: the overlay
    // reads the states, the user has to reach the saves, and RetroArch's menu
    // saves its per-core overrides and presets into config (doc §8.1). Each
    // is a path the launcher knows and a config saved from RetroArch's menu
    // cannot move. Everything not listed - system (BIOS), playlists, remaps,
    // cheats, cache - lands in RetroArch's private storage until the user
    // points it elsewhere from RetroArch's own directory settings (doc §4.1).
    val RETROARCH_DIRS: Map<String, String>
        get() = mapOf(
            "rgui_config_directory" to CONFIG_DIR,
            "savefile_directory" to "$LAUNCHER_DIR/saves",
            "savestate_directory" to SaveStates.DIR,
        )

    // Heads the launcher's block at the end of the config
    private const val CONFIG_MARKER = "# MiniLauncher"

    // What the launcher needs from RetroArch and nothing else - the keys
    // writeConfig() re-asserts in CONFIG_PATH on every launch (doc §4, §5,
    // §8). Everything else in that file is RetroArch's own: "Save Current
    // Configuration" in its menu writes the user's settings into the config
    // it was launched with, which is this one. Built per launch rather than
    // once because the menu button is an option and a launch may be a resume.
    private fun requiredConfig(menuButton: MenuButton, resume: Boolean): Map<String, String> = buildMap {
        put("network_cmd_enable", "true")
        put("network_cmd_port", NciClient.PORT.toString())
        // Saving is the user's explicit act in RetroArch's menu, not a side
        // effect of every QUIT: an exit that also rewrites a 3000-line file
        // is a slower one, and the overlay's Quit races it (doc §8).
        put("config_save_on_exit", "false")
        // QUIT otherwise needs a confirming second press (default-on)
        put("confirm_quit", "false")
        put("ai_service_enable", "true")
        // trailing slash matters; RetroArch appends its own query params
        put("ai_service_url", "http://localhost:${OverlayService.AI_SERVICE_PORT}/")
        // image mode; the default is 1 (speech), which works too but would
        // stop in-flight audio on the next press instead of posting
        put("ai_service_mode", "0")
        put("input_ai_service", "nul") // the keyboard bind; only the pad button opens the menu
        put("input_ai_service_btn", menuButton.padButton.toString())
        putAll(RETROARCH_DIRS)
        // The overlay finds a slot's state by path (SaveStates.kt): one
        // subfolder per core - a state loads only in the core that made it -
        // and no per-content-folder level. Pinned rather than left at the
        // defaults so a config saved from RetroArch's menu cannot move them.
        put("sort_savestates_enable", "true")
        put("sort_savestates_by_content_enable", "false")
        // Has RetroArch keep the frame it was showing beside every state it
        // saves, <state file>.png - the slot panel's preview (SaveStates.kt).
        // Taken from the core's cached frame, so it works for a save made
        // from the overlay, with RetroArch idle (doc §7.1)
        put("savestate_thumbnail_enable", "true")
        // The resume state (SaveStates.resumeFile): RetroArch writes
        // <content name>.state.auto on every exit, and reads it back at content
        // start on a resume launch alone - a plain launch starts the game from
        // the beginning and still leaves a fresh one on the way out (doc §7.1)
        put("savestate_auto_save", "true")
        put("savestate_auto_load", resume.toString())
        // Defaults to true on mobile (config_overlay_enable_default), and with
        // DATADIR passed the overlay dir resolves, so this is the only thing
        // keeping the on-screen gamepad off a device with real buttons
        // (doc §4.1).
        put("input_overlay_enable", "false")
    }

    /**
     * Keeps what RetroArch saved into the config and re-asserts our keys under
     * it, then creates the folders those keys name.
     */
    fun writeConfig(menuButton: MenuButton, resume: Boolean) {
        assertConfigKeys(File(CONFIG_PATH), requiredConfig(menuButton, resume), CONFIG_MARKER)
        // RetroArch ignores a directory key whose folder does not exist yet
        // and falls back to its default (verified on-device, 1.22.2)
        RETROARCH_DIRS.values.forEach { File(it).mkdirs() }
    }

    /**
     * Sets [keys] in a RetroArch config file, keeping every other line as it
     * is. Existing lines for the keys are dropped rather than merely appended
     * over: on a duplicate key RetroArch takes the *first* occurrence, and its
     * save writes every key it knows, sorted - so a plain append would sit
     * below RetroArch's own copy and lose (doc §8). The [marker] line heads
     * the block for anyone reading the file; RetroArch drops it on save, and
     * the keys are found by name, not by it.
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

    /** [keys] as RetroArch spells them in a config file - the one place that decides how. */
    fun configLines(keys: Map<String, String>): String =
        keys.entries.joinToString(separator = "\n", postfix = "\n") { "${it.key} = \"${it.value}\"" }

    /**
     * RetroArch's data dir as the system knows it (e.g. /data/user/0/<pkg>),
     * instead of assuming the primary-user path. Null if not installed, which
     * doubles as the "is RetroArch there" check.
     */
    fun dataDir(packageManager: PackageManager, retroarchPkg: String): String? =
        try {
            @Suppress("DEPRECATION")
            packageManager.getApplicationInfo(retroarchPkg, 0).dataDir
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }

    // The catalogue stores bare libretro ids (Daijishou's convention); Android
    // cores are <id>_libretro_android.so, and LIBRETRO must be an absolute path
    // (doc §4.3).
    fun corePath(dataDir: String, console: Console) =
        "$dataDir/cores/${console.core}_libretro_android.so"

    /** Starts RetroArch on [romPath]; the message to show the user when it cannot, null when it did. */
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
            putExtra("LIBRETRO", corePath(dataDir, console))
            putExtra("CONFIGFILE", CONFIG_PATH)
            // Where what is installed lives (assets, shaders, cores, info),
            // re-resolved by RetroArch at every start. Deliberately no SDCARD:
            // the user directories are pinned by key in the config instead,
            // RETROARCH_DIRS (doc §4.1).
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
