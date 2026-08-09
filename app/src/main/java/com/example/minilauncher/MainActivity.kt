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
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.io.File

class MainActivity : AppCompatActivity() {

    companion object {
        const val RETROARCH_PKG = "com.retroarch.aarch64"

        // Config we generate, in our own shared-storage folder: writable by us,
        // readable by RetroArch (our Android/data would be unreadable to it).
        // Root derived, not hardcoded - it differs per Android user profile.
        // NOTE: permission-free shared-storage writes are a lenient-firmware
        // behaviour (Retroid); stock Android 11+ needs All Files Access, which
        // the ROM browser will require anyway (doc §8).
        val CONFIG_PATH: String
            get() = "${android.os.Environment.getExternalStorageDirectory()}/MiniLauncher/retroarch.cfg"

        // HARDCODED paths for prototype - edit to match device
        // ROM path - change to an existing ROM on your device
        const val ROM_PATH = "/storage/emulated/0/ROMs/gba/Castlevania - Aria of Sorrow (USA).zip"
        // Core filename; resolved against RetroArch's cores dir at launch time
        // (LIBRETRO must be an absolute path since the 2025-01-17 nightly)
        const val CORE_FILE = "mgba_libretro_android.so"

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

    // No onBack: BACK keeps its default, launcher-style do-nothing behaviour
    private val menu = MenuSelection(
        entries = listOf(
            MenuEntry("Launch RetroArch") { onLaunchClicked() },
            MenuEntry("Grant Overlay Permission") { requestOverlayPermission() },
            MenuEntry("Check Status") { showStatus() },
        )
    )

    // RetroArch's data dir as the system knows it (e.g. /data/user/0/<pkg>),
    // instead of assuming the primary-user path. Null if not installed.
    private fun retroarchCorePath(): String? =
        try {
            @Suppress("DEPRECATION")
            val dataDir = packageManager.getApplicationInfo(RETROARCH_PKG, 0).dataDir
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
            MainMenu(
                entries = menu.entries,
                selectedIndex = menu.selectedIndex,
                onEntryClick = menu::activate,
            )
        }
    }

    // Intercept before the view tree so Compose focus search never competes
    // with our own selection highlight
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        menu.onKeyEvent(event) || super.dispatchKeyEvent(event)

    // Status is debug info - kept off the MinUI-style screen, shown on demand
    private fun showStatus() {
        Toast.makeText(this, buildStatusText(), Toast.LENGTH_LONG).show()
    }

    private fun buildStatusText(): String {
        val overlayOk = Settings.canDrawOverlays(this)
        val configExists = File(CONFIG_PATH).exists()
        val romExists = File(ROM_PATH).exists()

        return buildString {
            appendLine("Overlay permission: ${if (overlayOk) "OK" else "MISSING"}")
            appendLine("Config: $CONFIG_PATH -> ${if (configExists) "exists" else "MISSING (will create)"}")
            appendLine("ROM: $ROM_PATH -> ${if (romExists) "exists" else "MISSING - edit MainActivity.kt"}")
            // Core lives in RetroArch's private storage - unreadable from other
            // apps, so existence can't be checked here; RetroArch validates it
            val corePath = retroarchCorePath()
            if (corePath != null)
                appendLine("Core: $corePath (not verifiable from this app)")
            else
                appendLine("Core: RETROARCH NOT INSTALLED ($RETROARCH_PKG)")
            appendLine()
            appendLine("Trigger: AI Service hotkey, gamepad button $AI_TRIGGER_PAD_BTN (Back).")
        }
    }

    private fun onLaunchClicked() {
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
        mainHandler.postDelayed({ launchRetroarch() }, 300)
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

    private fun launchRetroarch() {
        val romFile = File(ROM_PATH)
        if (!romFile.exists()) {
            Toast.makeText(this, "ROM not found: $ROM_PATH\nEdit MainActivity.kt", Toast.LENGTH_LONG).show()
            return
        }
        val corePath = retroarchCorePath()
        if (corePath == null) {
            Toast.makeText(this, "RetroArch ($RETROARCH_PKG) is not installed", Toast.LENGTH_LONG).show()
            return
        }

        val intent = Intent(Intent.ACTION_MAIN).apply {
            component = ComponentName(
                RETROARCH_PKG,
                "com.retroarch.browser.retroactivity.RetroActivityFuture"
            )
            putExtra("ROM", ROM_PATH)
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
