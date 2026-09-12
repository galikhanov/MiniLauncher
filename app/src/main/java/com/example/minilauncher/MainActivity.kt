package com.example.minilauncher

import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import java.io.File

class MainActivity : AppCompatActivity() {

    companion object {
        // Our folder in shared storage: writable by us, readable by RetroArch
        // (our Android/data would be unreadable to it). Root derived, not
        // hardcoded - it differs per Android user profile.
        val LAUNCHER_DIR: String
            get() = "${Environment.getExternalStorageDirectory()}/MiniLauncher"

        val CONFIG_PATH: String
            get() = "$LAUNCHER_DIR/retroarch.cfg"

        // The RetroArch directories the launcher has a stake in, pinned in
        // the config by key rather than anchored through the SDCARD extra:
        // the overlay reads the states, the user has to reach the saves and
        // put a BIOS in system, and RetroArch's menu saves its per-core
        // overrides and presets into config (doc §8.1). Each is a path the
        // launcher knows and a config saved from RetroArch's menu cannot
        // move. Everything not listed - playlists, remaps, cheats, cache -
        // lands in RetroArch's private storage (doc §4.1).
        val RETROARCH_DIRS: Map<String, String>
            get() = mapOf(
                "rgui_config_directory" to "$LAUNCHER_DIR/config",
                "system_directory" to "$LAUNCHER_DIR/system",
                "savefile_directory" to "$LAUNCHER_DIR/saves",
                "savestate_directory" to SaveStates.DIR,
            )

        // Heads the launcher's block at the end of the config. RetroArch drops
        // it on save, which is fine - the keys are found by name, not by it.
        private const val CONFIG_MARKER = "# MiniLauncher"
    }

    // What the launcher needs from RetroArch and nothing else - the keys
    // writeConfig() re-asserts in CONFIG_PATH on every launch (doc §4, §5.1,
    // §8). Everything else in that file is RetroArch's own: "Save Current
    // Configuration" in its menu writes the user's settings into the config
    // it was launched with, which is this one. Built per launch rather than
    // once because the menu button is an option and a launch may be a resume.
    private fun requiredConfig(resume: Boolean): Map<String, String> = buildMap {
        put("network_cmd_enable", "true")
        put("network_cmd_port", NciClient.PORT.toString())
        // Saving is the user's explicit act in RetroArch's menu, not a side
        // effect of every QUIT: an exit that also rewrites a 3000-line file
        // is a slower one, and the overlay's Quit races it (doc §8).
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
        put("input_ai_service_btn", options.menuButton.padButton.toString())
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
        // L1 + R1, not L2 + R2: the combo tests digital buttons, and the pad
        // profile binds the triggers as axes (doc §4.2)
        put("input_menu_toggle_gamepad_combo", "6")
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    // The consoles the user has added (Consoles.kt) - the home screen's list
    private val consoles by lazy { ConsoleStore(this) }

    // The launcher's own settings (Options.kt) - the options screen's rows
    private val options by lazy { OptionsStore(this) }

    // What is known about the games (Metadata.kt) and the download that fills
    // it (MetadataScraper.kt); the job dies with the activity's scope
    private val metadata by lazy { MetadataStore() }
    private val scraper by lazy { MetadataScraper(metadata, lifecycleScope) }

    // One level of the launcher menu. Navigation is just swapping the current
    // screen; row highlight, scrolling and activation are Compose's own focus
    // behaviour (see MenuList.kt).
    private sealed interface Screen {
        /** Where B leaves to; null is the home screen. */
        val parent: Screen? get() = null

        /** The console list; its rows are built in homeEntries(). */
        object Home : Screen

        /** The global options screen; its rows are built in optionEntries(). */
        object Options : Screen

        /** The console catalogue; its rows are built in consoleTypeEntries(). */
        object ConsolePicker : Screen {
            override val parent: Screen get() = Options
        }

        /** The metadata download (MetadataScreen.kt); its numbers are the scraper's. */
        object Metadata : Screen {
            override val parent: Screen get() = Options
        }

        /** One game's details (GameScreen.kt), opened from its console's game list. */
        class Game(
            val consoleId: String,
            val romPath: String,
            override val parent: Screen,
        ) : Screen

        class Menu(
            val title: String,
            val entries: List<MenuEntry>,
            val hints: List<Pair<String, String>>,
            val emptyText: String = "Empty",
            override val parent: Screen? = null,
            /**
             * Set on a console's game list: SELECT opens that console's form.
             * The id rather than the Console, because the screen outlives an
             * edit made from it - the console has to be looked up again on
             * every use, or the next launch runs the core it had before.
             */
            val consoleId: String? = null,
        ) : Screen

        /**
         * One console's settings; its rows are built in consoleEntries(). Holds
         * no draft of its own - every row writes straight through to the store,
         * so there is nothing to keep in step and nothing to lose on the way out.
         */
        class ConsoleOptions(
            val consoleId: String,
            /**
             * A var, unlike every other screen's: a folder pick makes the game
             * list this form was opened from stale, and replacing that list
             * here leaves the form itself - and the row focus in it - alone.
             * Read from back() only, never in composition, so it needs no
             * snapshot state.
             */
            override var parent: Screen? = null,
        ) : Screen
    }

    private val currentScreen = mutableStateOf<Screen>(Screen.Home)

    // The game in front - a game list's highlighted row, or the one whose
    // screen is open - and whether it has a resume state, which is what puts
    // the X hint on either screen and what X acts on. Read off the file
    // system per game rather than per list, and again in onResume: the game
    // just quit has a state its list was built without. Cleared with every
    // screen swap, which leaves nothing focused.
    //
    // Compared by identity, not by value: a row reports its focus lost while
    // the screen swap that disposes it is being composed, after the game
    // screen opened from that row has recorded the same game - a report that
    // must not clear it.
    private class FocusedGame(val consoleId: String, val romPath: String)

    private var focusedGame: FocusedGame? = null
    private var focusedGameResumable by mutableStateOf(false)

    private var screen: Screen
        get() = currentScreen.value
        set(value) {
            currentScreen.value = value
            focusGame(null)
        }

    // Registered at construction: an activity's result launchers have to exist
    // before it reaches STARTED.
    private val romsDirPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree(), ::onRomsDirPicked)

    // The system's "use as home app" dialog; the answer is read back from the
    // package manager in onResume, not from the result
    private val homeRolePicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {}

    // The one-time setup steps still to do, each a home screen row until it is
    // done. Snapshot state refreshed in onResume rather than read in
    // composition: every one of them is granted on another activity, and
    // nothing else would recompose the home screen on the way back.
    private data class Setup(val homeApp: Boolean, val overlay: Boolean, val storage: Boolean)

    private var setup by mutableStateOf(Setup(homeApp = false, overlay = false, storage = false))

    // Which console the open picker is for - the picker brings back a folder
    // and nothing else.
    private var pickingRomsDirFor: String? = null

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
            BackHandler { back() }
            // Outside key(): the measurement has to survive a screen swap
            CompositionLocalProvider(LocalMenuRowHeight provides remember { MenuRowHeight() }) {
                // key(): each screen gets its own scroll and focus state instead
                // of inheriting the previous screen's. The screens whose rows
                // are rebuilt on every recomposition - so a changed console or
                // option value shows up - stay the same object across the
                // change, so key() keeps their row focus.
                key(current) {
                    when (current) {
                        Screen.Home -> MenuScreen(
                            title = "MiniLauncher",
                            entries = homeEntries(),
                            hints = listOf("A" to "OPEN"),
                            leadingHints = listOf("SELECT" to "OPTIONS"),
                        )
                        is Screen.Menu -> MenuScreen(
                            title = current.title,
                            entries = current.entries,
                            hints = current.hints,
                            leadingHints = listOfNotNull(ResumeHint.takeIf { focusedGameResumable }),
                            emptyText = current.emptyText,
                        )
                        Screen.Options -> OptionsScreen(
                            title = "Options",
                            options = optionEntries(),
                        )
                        Screen.ConsolePicker -> OptionsScreen(
                            title = "Add Console",
                            options = consoleTypeEntries(),
                        )
                        is Screen.ConsoleOptions -> OptionsScreen(
                            title = consoles.find(current.consoleId)?.type?.name.orEmpty(),
                            options = consoleEntries(current.consoleId),
                        )
                        Screen.Metadata -> MetadataScreen(
                            stats = scraper.stats,
                            progress = scraper.progress,
                            error = scraper.error,
                        )
                        is Screen.Game -> gameScreen(current)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        setup = Setup(
            homeApp = isHomeApp(),
            overlay = Settings.canDrawOverlays(this),
            storage = hasStoragePermission(),
        )
        refreshResumable()
    }

    // The home button and the home swipe, once this is the default home app
    // (manifest): singleTask delivers them here, and the answer is the home
    // screen, whatever was open - as a stock launcher returns to its first page
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) goHome()
    }

    // SELECT has no fallback keymapping and can be pressed with nothing focused,
    // so the focus system never sees it. B is taken here because the back
    // dispatch BackHandler listens on runs on the release; this runs before
    // ViewRootImpl routes BACK to that dispatcher, and catches BUTTON_B before
    // the fallback keymap turns it into BACK. A, START and X are taken here
    // only on the two screens with no row to focus (Metadata, Game); everywhere
    // else they reach the focused row through Compose (MenuList.kt).
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val pressed = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
        val current = screen
        when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_SELECT -> {
                if (pressed) openSettings()
                return true // the launcher gives SELECT no other meaning
            }
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                if (pressed) back()
                return true // on home this only consumes, so the activity never finishes
            }
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BUTTON_START -> {
                when (current) {
                    Screen.Metadata -> {
                        if (pressed && event.keyCode != KeyEvent.KEYCODE_BUTTON_START) {
                            scraper.start(consoles.consoles)
                        }
                        return true
                    }
                    is Screen.Game -> {
                        if (pressed) launchGame(current.consoleId, current.romPath)
                        return true
                    }
                    else -> {}
                }
            }
            KeyEvent.KEYCODE_BUTTON_X -> {
                if (current is Screen.Game) {
                    if (pressed) resumeFocusedGame()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun back() {
        val current = screen
        // B is the metadata screen's cancel: the download lives as long as
        // the screen is open, and what it wrote stays
        if (current === Screen.Metadata) scraper.cancel()
        screen = current.parent ?: Screen.Home
    }

    private fun goHome() {
        if (screen === Screen.Metadata) scraper.cancel()
        screen = Screen.Home
    }

    // SELECT opens whatever settings the current screen has: the global options
    // from home, a console's own form from that console's game list. Keeping
    // the game list as the form's parent is what lets B land back on it with
    // its scroll and focus intact.
    private fun openSettings() {
        val current = screen
        when {
            current === Screen.Home -> screen = Screen.Options
            current is Screen.Menu && current.consoleId != null ->
                screen = Screen.ConsoleOptions(current.consoleId, parent = current)
        }
    }

    private fun homeEntries(): List<MenuEntry> =
        consoles.consoles.mapNotNull { console ->
            console.type?.let { type -> MenuEntry(type.name) { openGameList(console) } }
        } + listOfNotNull(
            MenuEntry("Apps") { openApps() },
            MenuEntry("Set As Home") { requestHomeRole() }.takeUnless { setup.homeApp },
            MenuEntry("Grant Overlay Permission") { requestOverlayPermission() }.takeUnless { setup.overlay },
            MenuEntry("Grant Storage Permission") { requestStoragePermission() }.takeUnless { setup.storage },
            MenuEntry("Check Status") { showStatus() },
        )

    // Every app a home screen would list, built when the screen opens like a
    // game list is. Resolved to a component rather than a package so an app
    // with two launcher activities gets two rows, as on any other launcher.
    private fun appsScreen(): Screen.Menu {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcherIntent, 0)
            .filter { it.activityInfo.packageName != packageName }
            .map { it.loadLabel(packageManager).toString() to it.activityInfo }
            .sortedBy { (label, _) -> label.lowercase() }
        return Screen.Menu(
            title = "Apps",
            entries = apps.map { (label, activity) ->
                MenuEntry(label) {
                    startActivity(
                        Intent(Intent.ACTION_MAIN).apply {
                            addCategory(Intent.CATEGORY_LAUNCHER)
                            component = ComponentName(activity.packageName, activity.name)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                        }
                    )
                }
            },
            hints = listOf("B" to "BACK", "A" to "OPEN"),
            emptyText = "No apps found",
        )
    }

    private fun openApps() {
        screen = appsScreen()
    }

    private fun optionEntries(): List<OptionEntry> = listOf(
        OptionEntry(
            label = "Menu Button",
            description = "Gamepad button that opens the in-game menu. " +
                "A running game keeps the one it started with.",
            value = options.menuButton.label,
            onCycle = { delta ->
                options.menuButton = MenuButton.entries.cycledFrom(options.menuButton, delta)
            },
        ),
        OptionEntry(
            label = "Add Console",
            description = "Put another system on the home screen.",
            onSelect = { screen = Screen.ConsolePicker },
        ),
        OptionEntry(
            label = "Download Metadata",
            description = "Titles, years and box art for every game, from libretro's database.",
            onSelect = {
                scraper.refreshStats(consoles.consoles)
                screen = Screen.Metadata
            },
        ),
    )

    // Adding a console is picking one: everything else it needs has a default,
    // and the screen that opens next is the same one SELECT opens later, so
    // there is no separate add form to keep in step with the edit form.
    // A console already on the home screen stays listed but disabled - dimmed,
    // and stepped over by the D-pad - so the catalogue keeps one stable order
    // to scroll through however much has been added.
    private fun consoleTypeEntries(): List<OptionEntry> = CONSOLE_TYPES.map { type ->
        OptionEntry(
            label = type.name,
            enabled = consoles.find(type.id) == null,
            onSelect = {
                consoles.save(
                    Console(
                        typeId = type.id,
                        retroarchPkg = ConsoleStore.DEFAULT_RETROARCH_PKG,
                        core = type.cores.first().file,
                        romsDir = "",
                    )
                )
                screen = Screen.ConsoleOptions(type.id)
            },
        )
    }

    private fun consoleEntries(consoleId: String): List<OptionEntry> {
        val console = consoles.find(consoleId) ?: return emptyList()
        val type = console.type ?: return emptyList()
        return listOf(
            OptionEntry(
                label = "RetroArch",
                description = "RetroArch build that games are launched into " +
                    "(${console.retroarchPkg}).",
                value = ConsoleStore.retroarchAbi(console.retroarchPkg),
                onCycle = { delta ->
                    update(consoleId) {
                        val builds = ConsoleStore.RETROARCH_BUILDS.values.toList()
                        it.copy(retroarchPkg = builds.cycledFrom(it.retroarchPkg, delta))
                    }
                },
            ),
            OptionEntry(
                label = "Core",
                description = "Emulator core RetroArch loads for this console. " +
                    "RetroArch has to have it installed.",
                value = console.core,
                onCycle = { delta ->
                    update(consoleId) {
                        it.copy(core = type.cores.map { core -> core.file }.cycledFrom(it.core, delta))
                    }
                },
            ),
            OptionEntry(
                label = "ROM Folder",
                description = "Folder scanned for ${type.name} games. " +
                    "A opens the system folder picker.",
                // The one row that shows a value without stepping it: there is
                // no list of folders to walk, so A hands the choice to the
                // picker and the row only reports what came back
                value = console.romsDir.ifEmpty { "Not set" },
                onSelect = { pickRomsDir(consoleId) },
            ),
            OptionEntry(
                label = "Remove Console",
                description = "Drops ${type.name} from the home screen. ROM files are left alone.",
                onSelect = {
                    consoles.remove(consoleId)
                    screen = Screen.Home
                },
            ),
        )
    }

    // Re-read rather than close over the console the rows were built from: two
    // presses inside one frame would otherwise both step from the same value.
    private fun update(consoleId: String, change: (Console) -> Console) {
        val console = consoles.find(consoleId) ?: return
        consoles.save(change(console))
    }

    private fun pickRomsDir(consoleId: String) {
        pickingRomsDirFor = consoleId
        // Opened at the picker's own last place rather than the console's
        // current folder: what is stored is a path, and an initial folder is
        // named by the tree uri we deliberately do not keep (RomFolder.kt)
        romsDirPicker.launch(null)
    }

    private fun onRomsDirPicked(tree: Uri?) {
        val consoleId = pickingRomsDirFor ?: return
        pickingRomsDirFor = null
        if (tree == null) return // cancelled
        val path = romFolderPath(tree)
        if (path == null) {
            // Two lines is all a toast gets; longer than that and the system
            // clips the end off
            Toast.makeText(
                this,
                "That folder has no path - pick one under Internal storage or the SD card",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        update(consoleId) { it.copy(romsDir = path) }
        refreshParentGameList(consoleId)
    }

    // A game list is scanned when it opens, so the one this form was opened
    // from holds what the folder before it held. Replacing the form's parent
    // rather than the form is what keeps the focus on the row just used.
    private fun refreshParentGameList(consoleId: String) {
        val current = screen
        if (current !is Screen.ConsoleOptions || current.parent !is Screen.Menu) return
        val console = consoles.find(consoleId) ?: return
        current.parent = gameListScreen(console) ?: return
    }

    // RetroArch's data dir as the system knows it (e.g. /data/user/0/<pkg>),
    // instead of assuming the primary-user path. Null if not installed, which
    // doubles as the "is RetroArch there" check.
    private fun retroarchDataDir(console: Console): String? =
        try {
            @Suppress("DEPRECATION")
            packageManager.getApplicationInfo(console.retroarchPkg, 0).dataDir
        } catch (e: android.content.pm.PackageManager.NameNotFoundException) {
            null
        }

    // The catalogue stores bare libretro ids (Daijishou's convention); Android
    // cores are <id>_libretro_android.so, and LIBRETRO must be an absolute path
    // since the 2025-01-17 nightly.
    private fun retroarchCorePath(dataDir: String, console: Console) =
        "$dataDir/cores/${console.core}_libretro_android.so"


    // Rows carry the downloaded title where there is one, sorted by what they
    // show rather than by file name so the two orders never disagree on screen
    private fun gameListScreen(console: Console): Screen.Menu? {
        val type = console.type ?: return null
        val typeId = console.typeId
        val titles = metadata.entries(typeId)
        return Screen.Menu(
            title = type.name,
            entries = console.games()
                .map { rom -> rom to (titles[rom.name]?.displayTitle ?: rom.nameWithoutExtension) }
                .sortedBy { (_, label) -> label.lowercase() }
                .map { (rom, label) ->
                    val game = FocusedGame(typeId, rom.absolutePath)
                    MenuEntry(
                        label,
                        // Lost and gained arrive in either order when the
                        // highlight moves, hence the check before clearing
                        onFocused = { focused ->
                            if (focused) focusGame(game)
                            else if (focusedGame === game) focusGame(null)
                        },
                        onStart = { launchGame(typeId, game.romPath) },
                        onX = { resumeFocusedGame() },
                        onSelect = { openGame(typeId, game.romPath) },
                    )
                },
            // SELECT and START go unhinted here: four pairs overrun the target
            // screen's width at the menu font size, and the home screen already
            // names SELECT
            hints = listOf("B" to "BACK", "A" to "OPEN"),
            emptyText = when {
                console.romsDir.isEmpty() -> "No ROM folder set - SELECT to pick one"
                !File(console.romsDir).isDirectory -> "Folder not found: ${console.romsDir}"
                else -> "No games found"
            },
            consoleId = typeId,
        )
    }

    private fun openGameList(console: Console) {
        screen = gameListScreen(console) ?: return
    }

    private fun openGame(typeId: String, romPath: String) {
        screen = Screen.Game(typeId, romPath, parent = screen)
        focusGame(FocusedGame(typeId, romPath))
    }

    private fun focusGame(game: FocusedGame?) {
        focusedGame = game
        refreshResumable()
    }

    // The console is looked up here rather than kept with the game: the core,
    // which the resume state is filed under, is a setting the user can change
    // from the list
    private fun refreshResumable() {
        val game = focusedGame
        val core = game?.let { consoles.find(it.consoleId) }?.let(::coreName)
        focusedGameResumable = core != null && SaveStates.resumeFile(core, game.romPath).isFile
    }

    private fun resumeFocusedGame() {
        val game = focusedGame ?: return
        if (focusedGameResumable) launchGame(game.consoleId, game.romPath, resume = true)
    }

    @Composable
    private fun gameScreen(game: Screen.Game) {
        val rom = File(game.romPath)
        val entry = metadata.get(game.consoleId, rom)
        GameScreen(
            title = entry?.displayTitle ?: rom.nameWithoutExtension,
            boxArt = metadata.boxArt(game.consoleId, rom).takeIf { entry != null },
            details = entry?.let {
                listOfNotNull(
                    it.year?.let { year -> "Year" to year.toString() },
                    it.developer?.let { developer -> "Developer" to developer },
                    it.publisher?.let { publisher -> "Publisher" to publisher },
                    it.genre?.let { genre -> "Genre" to genre },
                )
            }.orEmpty(),
            resumable = focusedGameResumable,
        )
    }

    /** The folder RetroArch files this console's states under (SaveStates.kt); null for a core the catalogue lacks. */
    private fun coreName(console: Console): String? = console.type?.core(console.core)?.name

    // Status is debug info - kept off the MinUI-style screen, shown on demand
    private fun showStatus() {
        Toast.makeText(this, buildStatusText(), Toast.LENGTH_LONG).show()
    }

    private fun buildStatusText(): String {
        val overlayOk = Settings.canDrawOverlays(this)
        val configExists = File(CONFIG_PATH).exists()

        return buildString {
            appendLine("Home app: ${if (isHomeApp()) "OK" else "NOT SET"}")
            appendLine("Overlay permission: ${if (overlayOk) "OK" else "MISSING"}")
            appendLine("Storage permission: ${if (hasStoragePermission()) "OK" else "MISSING"}")
            appendLine("Config: $CONFIG_PATH -> ${if (configExists) "exists" else "MISSING (will create)"}")
            if (consoles.consoles.isEmpty()) appendLine("Consoles: none added")
            for (console in consoles.consoles) {
                val type = console.type ?: continue
                // Core lives in RetroArch's private storage - unreadable from
                // other apps, so existence can't be checked here; RetroArch
                // validates it
                val corePath = retroarchDataDir(console)?.let { retroarchCorePath(it, console) }
                    ?: "RETROARCH NOT INSTALLED (${console.retroarchPkg})"
                val folder = console.romsDir.ifEmpty { "no folder set" }
                appendLine("${type.name}: ${console.games().size} games in $folder, $corePath")
            }
            appendLine()
            val button = options.menuButton
            appendLine("Trigger: AI Service hotkey, ${button.label} (button ${button.padButton}).")
        }
    }

    // [resume] starts the game where its last session ended (SaveStates.kt)
    // instead of from the beginning
    private fun launchGame(typeId: String, romPath: String, resume: Boolean = false) {
        val console = consoles.find(typeId) ?: return
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Grant overlay permission first", Toast.LENGTH_LONG).show()
            requestOverlayPermission()
            return
        }

        writeConfig(resume)
        // RetroArch ignores a directory key whose folder does not exist yet
        // and falls back to its default (verified on-device, 1.22.2)
        RETROARCH_DIRS.values.forEach { File(it).mkdirs() }

        // Start overlay service so the window and the AI service HTTP server
        // are ready before RetroArch comes up
        val overlayIntent = Intent(this, GameOverlayService::class.java)
            .putExtra(GameOverlayService.EXTRA_ROM_PATH, romPath)
            .putExtra(GameOverlayService.EXTRA_CORE_NAME, coreName(console))
        startForegroundService(overlayIntent)

        // Small delay to let service create window, then launch RetroArch
        mainHandler.postDelayed({ launchRetroarch(console, romPath) }, 300)
    }

    // Keeps what RetroArch saved and re-asserts our keys under it. Existing
    // lines for those keys are dropped rather than merely appended over: on a
    // duplicate key RetroArch takes the *first* occurrence, and its save
    // writes every key it knows, sorted - so from the second launch on a plain
    // append would sit below RetroArch's own copy and lose (doc §8).
    private fun writeConfig(resume: Boolean) {
        val config = requiredConfig(resume)
        val file = File(CONFIG_PATH)
        file.parentFile?.mkdirs()
        val kept = if (file.exists()) {
            file.readLines().filterNot { line ->
                line == CONFIG_MARKER || line.substringBefore('=').trim() in config
            }
        } else {
            emptyList()
        }
        file.writeText(
            (kept + CONFIG_MARKER + config.map { "${it.key} = \"${it.value}\"" })
                .joinToString(separator = "\n", postfix = "\n")
        )
    }

    private fun launchRetroarch(console: Console, romPath: String) {
        val romFile = File(romPath)
        if (!romFile.exists()) {
            Toast.makeText(this, "ROM not found: $romPath", Toast.LENGTH_LONG).show()
            return
        }
        val dataDir = retroarchDataDir(console)
        if (dataDir == null) {
            Toast.makeText(
                this,
                "RetroArch (${console.retroarchPkg}) is not installed",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val intent = Intent(Intent.ACTION_MAIN).apply {
            component = ComponentName(
                console.retroarchPkg,
                "com.retroarch.browser.retroactivity.RetroActivityFuture"
            )
            putExtra("ROM", romPath)
            putExtra("LIBRETRO", retroarchCorePath(dataDir, console))
            putExtra("CONFIGFILE", CONFIG_PATH)
            // Where what is installed lives (assets, shaders, cores, info).
            // Every launch - RetroArch persists "default" for an untouched
            // directory and re-resolves it from this at each start. The user
            // directories are not anchored through the SDCARD extra but pinned
            // by key in the config, RETROARCH_DIRS (doc §4.1).
            putExtra("DATADIR", dataDir)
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

    private fun isHomeApp(): Boolean {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName == packageName
    }

    // The home button and the home swipe go to whichever app holds the home
    // role; nothing an app does for itself can take it, only the user through
    // the system's dialog. Below Android 10 there is no role, only the
    // default-apps settings screen.
    private fun requestHomeRole() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roles = getSystemService(RoleManager::class.java)
            if (roles.isRoleAvailable(RoleManager.ROLE_HOME)) {
                homeRolePicker.launch(roles.createRequestRoleIntent(RoleManager.ROLE_HOME))
                return
            }
        }
        startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
    }

    private fun requestOverlayPermission() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        startActivity(intent)
    }

    // All Files Access, which is what reading arbitrary ROM folders (and
    // writing the config) takes on stock Android 11+ - the target handheld's
    // firmware happens not to enforce it, but nothing else does (doc §8).
    private fun requestStoragePermission() {
        // Not a runtime permission dialog: this one is granted on a settings
        // screen. Builds without the per-app screen get the list of every app
        // that asks for it.
        try {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (e: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }

    // Below Android 11 the legacy storage model applies and the scan needs no
    // grant of its own.
    private fun hasStoragePermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()
}
