package com.example.minilauncher

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.io.File

class MainActivity : AppCompatActivity() {

    companion object {
        // Config we generate, in our own shared-storage folder: writable by us,
        // readable by RetroArch (our Android/data would be unreadable to it).
        // Root derived, not hardcoded - it differs per Android user profile.
        // NOTE: permission-free shared-storage writes are a lenient-firmware
        // behaviour (Retroid); stock Android 11+ needs All Files Access, which
        // the ROM browser will require anyway (doc §8).
        val CONFIG_PATH: String
            get() = "${android.os.Environment.getExternalStorageDirectory()}/MiniLauncher/retroarch.cfg"

        // HARDCODED paths for prototype - edit to match device
        // Folder scanned for the GBA game list (configurable later)
        const val ROMS_DIR = "/storage/emulated/0/ROMs/gba"
        // Core filename; resolved against RetroArch's cores dir at launch time
        // (LIBRETRO must be an absolute path since the 2025-01-17 nightly)
        const val CORE_FILE = "mgba_libretro_android.so"

        // Files listed as games; anything else in the folder (saves, box art,
        // stray files) is skipped
        val ROM_EXTENSIONS = setOf("gba", "zip", "7z")

        // Gamepad bind for the AI Service hotkey (RetroArch joypad button id).
        // 4 = Back button on this device, verified via RetroArch's own bind UI.
        // For an analog trigger the key would be input_ai_service_axis instead.
        const val AI_TRIGGER_PAD_BTN = "4"
    }

    // Keys forced into CONFIG_PATH on every launch (doc §4, §5.1, §8)
    private val requiredConfig: Map<String, String> = buildMap {
        put("network_cmd_enable", "true")
        put("network_cmd_port", NciClient.PORT.toString())
        put("config_save_on_exit", "false")
        // QUIT otherwise needs a confirming second press (default-on).
        // confirm_quit is the current key; quit_press_twice its pre-rename
        // form, still read by older builds - set both
        put("confirm_quit", "false")
        put("ai_service_enable", "true")
        // trailing slash matters; RetroArch appends its own query params
        put("ai_service_url", "http://localhost:${GameOverlayService.AI_SERVICE_PORT}/")
        // image mode; the default is 1 (speech), which works too but would
        // stop in-flight audio on the next press instead of posting
        put("ai_service_mode", "0")
        put("input_ai_service", "nul") // clear stale keyboard bind from earlier builds
        put("input_ai_service_btn", AI_TRIGGER_PAD_BTN)
        put("input_menu_toggle_gamepad_combo", "10") // L2 + R2
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    // Global options (Options.kt), reached with SELECT from the home screen
    private val options by lazy { LauncherOptions(this) }

    // One level of the launcher menu. Navigation is just swapping the current
    // screen; row highlight, scrolling and activation are Compose's own focus
    // behaviour (see MenuList.kt).
    private sealed interface Screen {
        class Menu(
            val title: String,
            val entries: List<MenuEntry>,
            val hints: List<Pair<String, String>>,
            val emptyText: String,
        ) : Screen

        /** The global options screen; its rows are built in optionEntries(). */
        object Options : Screen
    }

    private val homeScreen = Screen.Menu(
        title = "MiniLauncher",
        entries = listOf(
            MenuEntry("GBA") { openGameList() },
            MenuEntry("Grant Overlay Permission") { requestOverlayPermission() },
            MenuEntry("Check Status") { showStatus() },
        ),
        hints = listOf("SELECT" to "OPTIONS", "A" to "OPEN"),
        emptyText = "No consoles configured",
    )

    private var screen by mutableStateOf<Screen>(homeScreen)

    // RetroArch's data dir as the system knows it (e.g. /data/user/0/<pkg>),
    // instead of assuming the primary-user path. Null if not installed.
    private fun retroarchCorePath(): String? =
        try {
            @Suppress("DEPRECATION")
            val dataDir = packageManager.getApplicationInfo(options.retroarchPkg, 0).dataDir
            "$dataDir/cores/$CORE_FILE"
        } catch (e: android.content.pm.PackageManager.NameNotFoundException) {
            null
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Fullscreen like a launcher: draw behind the system bars and hide
        // them; a swipe from the edge reveals them transiently
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        setContent {
            val current = screen
            // Reached by the gesture back only, which never becomes a key event
            // (dispatchKeyEvent takes those): it keeps an edge swipe landing on
            // home rather than finishing the launcher activity.
            BackHandler { screen = homeScreen }
            // Outside key(): the measurement has to survive a screen swap
            CompositionLocalProvider(LocalMenuRowHeight provides remember { MenuRowHeight() }) {
                // key(): each screen gets its own scroll and focus state instead
                // of inheriting the previous screen's
                key(current) {
                    when (current) {
                        is Screen.Menu -> MenuScreen(
                            title = current.title,
                            entries = current.entries,
                            hints = current.hints,
                            emptyText = current.emptyText,
                        )
                        // Rebuilt on every recomposition so a changed option value
                        // shows up; the Screen object itself stays the same, so
                        // key() above keeps the row focus across the change
                        Screen.Options -> OptionsScreen(title = "Options", options = optionEntries())
                    }
                }
            }
        }
    }

    // SELECT has no fallback keymapping and can be pressed with nothing focused,
    // so the focus system never sees it. B is taken here because the back
    // dispatch BackHandler listens on runs on the release; this runs before
    // ViewRootImpl routes BACK to that dispatcher, and catches BUTTON_B before
    // the fallback keymap turns it into BACK.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val pressed = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
        when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_SELECT -> {
                if (pressed && screen === homeScreen) screen = Screen.Options
                return true // the launcher gives SELECT no other meaning
            }
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                if (pressed) screen = homeScreen
                return true // on home this only consumes, so the activity never finishes
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun optionEntries(): List<OptionEntry> = listOf(
        OptionEntry(
            label = "RetroArch",
            description = "RetroArch build that games are launched into.",
            value = options.retroarchAbi,
            onCycle = { delta -> options.cycleRetroarchPkg(delta) },
        ),
        OptionEntry(
            label = "Add Console",
            description = "Register another console: ROM folder, core and file extensions. " +
                "Not implemented yet.",
        ),
    )

    // Rescans on every open, so newly copied ROMs appear without an app
    // restart. Reading shared storage permission-free is the same lenient-
    // firmware behaviour the config write relies on (doc §8).
    private fun listGames(): List<File> =
        File(ROMS_DIR).listFiles()
            .orEmpty()
            .filter { it.isFile && !it.name.startsWith(".") && it.extension.lowercase() in ROM_EXTENSIONS }
            .sortedBy { it.name.lowercase() }

    private fun openGameList() {
        screen = Screen.Menu(
            title = "GBA",
            entries = listGames().map { rom ->
                MenuEntry(rom.nameWithoutExtension) { launchGame(rom.absolutePath) }
            },
            hints = listOf("B" to "BACK", "A" to "PLAY"),
            emptyText = if (File(ROMS_DIR).isDirectory) "No games found" else "Folder not found: $ROMS_DIR",
        )
    }

    // Status is debug info - kept off the MinUI-style screen, shown on demand
    private fun showStatus() {
        Toast.makeText(this, buildStatusText(), Toast.LENGTH_LONG).show()
    }

    private fun buildStatusText(): String {
        val overlayOk = Settings.canDrawOverlays(this)
        val configExists = File(CONFIG_PATH).exists()

        return buildString {
            appendLine("Overlay permission: ${if (overlayOk) "OK" else "MISSING"}")
            appendLine("Config: $CONFIG_PATH -> ${if (configExists) "exists" else "MISSING (will create)"}")
            appendLine("ROMs: $ROMS_DIR -> ${if (File(ROMS_DIR).isDirectory) "${listGames().size} games" else "MISSING"}")
            // Core lives in RetroArch's private storage - unreadable from other
            // apps, so existence can't be checked here; RetroArch validates it
            val corePath = retroarchCorePath()
            if (corePath != null)
                appendLine("Core: $corePath (not verifiable from this app)")
            else
                appendLine("Core: RETROARCH NOT INSTALLED (${options.retroarchPkg})")
            appendLine()
            appendLine("Trigger: AI Service hotkey, gamepad button $AI_TRIGGER_PAD_BTN (Back).")
        }
    }

    private fun launchGame(romPath: String) {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Grant overlay permission first", Toast.LENGTH_LONG).show()
            requestOverlayPermission()
            return
        }

        ensureConfig()

        // Start overlay service so the window and the AI service HTTP server
        // are ready before RetroArch comes up
        val overlayIntent = Intent(this, GameOverlayService::class.java)
        startForegroundService(overlayIntent)

        // Small delay to let service create window, then launch RetroArch
        mainHandler.postDelayed({ launchRetroarch(romPath) }, 300)
    }

    private fun ensureConfig() {
        val file = File(CONFIG_PATH)
        file.parentFile?.mkdirs()
        var text = if (file.exists()) file.readText() else ""
        for ((key, value) in requiredConfig) {
            val line = "$key = \"$value\""
            val regex = Regex("(?m)^\\s*$key\\s*=.*$")
            text = if (regex.containsMatchIn(text)) {
                text.replace(regex, Regex.escapeReplacement(line))
            } else {
                text + (if (text.isEmpty() || text.endsWith("\n")) "" else "\n") + line + "\n"
            }
        }
        file.writeText(text)
    }

    private fun launchRetroarch(romPath: String) {
        val romFile = File(romPath)
        if (!romFile.exists()) {
            Toast.makeText(this, "ROM not found: $romPath", Toast.LENGTH_LONG).show()
            return
        }
        val corePath = retroarchCorePath()
        if (corePath == null) {
            Toast.makeText(this, "RetroArch (${options.retroarchPkg}) is not installed", Toast.LENGTH_LONG).show()
            return
        }

        val intent = Intent(Intent.ACTION_MAIN).apply {
            component = ComponentName(
                options.retroarchPkg,
                "com.retroarch.browser.retroactivity.RetroActivityFuture"
            )
            putExtra("ROM", romPath)
            putExtra("LIBRETRO", corePath)
            putExtra("CONFIGFILE", CONFIG_PATH)
            putExtra("IME", "com.android.inputmethod.latin/.LatinIME")
            addCategory(Intent.CATEGORY_LAUNCHER)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        }
        try {
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "Failed to start RetroArch: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun requestOverlayPermission() {
        if (Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Overlay permission already granted", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        startActivity(intent)
    }
}
