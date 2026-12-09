package com.galikhanov.minilauncher

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

object RetroArchLaunch {
    // The Play Store's 64-bit build, "RetroArch Plus", and the only one
    // supported: the one this design was verified against (doc §4)
    const val PACKAGE = "com.retroarch.aarch64"

    fun configPath(storage: RetroArchStorage): String = "${storage.dir}/retroarch.cfg"

    /** Where RetroArch's menu saves a folder per core: its overrides, options and preset (doc §8.1). */
    fun configDir(storage: RetroArchStorage): String = "${storage.dir}/config"

    // Pinned by key rather than through the SDCARD extra, so a config saved from
    // RetroArch's menu cannot move them: the overlay reads the states, and the
    // user has to reach the saves. Every other user directory (system/BIOS,
    // playlists, remaps, cheats) stays where RetroArch puts it (doc §4.1).
    private fun dirs(storage: RetroArchStorage): Map<String, String> = mapOf(
        "rgui_config_directory" to configDir(storage),
        "savefile_directory" to "${storage.dir}/saves",
        "savestate_directory" to SaveStates.dir(storage),
    )

    private const val CONFIG_MARKER = "# MiniLauncher"

    // The keys re-asserted on every launch (doc §4, §5, §8); everything else in
    // the file is what the user saved from RetroArch's menu. The Read Me lists
    // them too (ReadMeScreen.kt): a key added, removed or changed here is
    // changed there as well.
    private fun requiredConfig(storage: RetroArchStorage, menuButton: MenuButton, resume: Boolean): Map<String, String> = buildMap {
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
        putAll(dirs(storage))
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
    }

    fun writeConfig(storage: RetroArchStorage, menuButton: MenuButton, resume: Boolean) {
        val path = configPath(storage)
        storage.writeText(path, withConfigKeys(storage.readLines(path), requiredConfig(storage, menuButton, resume), CONFIG_MARKER))
        // RetroArch ignores a directory key whose folder does not exist and
        // falls back to its default (verified on 1.22.2)
        dirs(storage).values.forEach(storage::mkdirs)
    }

    /**
     * A RetroArch config's [lines] with [keys] set at the end, every other line
     * kept. Earlier lines for the keys are dropped: on a duplicate RetroArch
     * takes the first occurrence, and its save writes every key it knows (doc
     * §8). RetroArch drops the [marker] line on save. Null [lines] is a file not
     * written yet.
     */
    fun withConfigKeys(lines: List<String>?, keys: Map<String, String>, marker: String): String {
        val kept = lines.orEmpty().filterNot { line ->
            line == marker || line.substringBefore('=').trim() in keys
        }
        return (kept + marker).joinToString(separator = "\n", postfix = "\n") + configLines(keys)
    }

    fun configLines(keys: Map<String, String>): String =
        keys.entries.joinToString(separator = "\n", postfix = "\n") { "${it.key} = \"${it.value}\"" }

    /** Null when RetroArch is not installed. */
    fun installTime(packageManager: PackageManager): Long? =
        try {
            packageManager.getPackageInfo(PACKAGE, 0).firstInstallTime
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }

    /** RetroArch's data dir as the system has it; null when not installed. */
    fun dataDir(packageManager: PackageManager): String? =
        try {
            @Suppress("DEPRECATION")
            packageManager.getApplicationInfo(PACKAGE, 0).dataDir
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }

    /**
     * The message to show when RetroArch could not be started; null when it
     * was. [rom] is a document under [romsTree], whose grant RetroArch is lent.
     */
    fun start(context: Context, console: Console, rom: Uri, romsTree: Uri, storage: RetroArchStorage): String? {
        val dataDir = dataDir(context.packageManager) ?: return "RetroArch is not installed"
        val intent = Intent(Intent.ACTION_MAIN).apply {
            component = ComponentName(PACKAGE, "com.retroarch.browser.retroactivity.RetroActivityFuture")
            // A content:// ROM, read through RetroArch's SAF file layer (RetroArch
            // PR #18805; not in the 1.22.2 tag, in the Play build and nightlies)
            putExtra("ROM", rom.toString())
            // Must be an absolute path (doc §4.3)
            putExtra("LIBRETRO", "$dataDir/cores/${console.core.file}_libretro_android.so")
            putExtra("CONFIGFILE", configPath(storage))
            // Where the installed half lives (assets, shaders, cores, info).
            // No SDCARD: the user directories are pinned in the config instead
            // (doc §4.1).
            putExtra("DATADIR", dataDir)
            putExtra("IME", "com.android.inputmethod.latin/.LatinIME")
            addCategory(Intent.CATEGORY_LAUNCHER)
            // The whole folder rather than the ROM alone: a core opens files
            // beside its content, a .cue's tracks and an .m3u's discs. Lent for
            // as long as RetroArch's activity lives.
            clipData = ClipData.newRawUri(null, romsTree)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
        }
        return try {
            context.startActivity(intent)
            null
        } catch (e: Exception) {
            "Failed to start RetroArch: ${e.message}"
        }
    }
}
