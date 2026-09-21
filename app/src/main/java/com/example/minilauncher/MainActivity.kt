package com.example.minilauncher

import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.IBinder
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
import java.io.IOException

class MainActivity : AppCompatActivity() {

    private val consoles by lazy { ConsoleStore(this) }
    private val options by lazy { OptionsStore(this) }
    private val metadata by lazy { MetadataStore() }
    // On lifecycleScope, so a download dies with the activity
    private val scraper by lazy { MetadataScraper(metadata, lifecycleScope) }

    // One level of the launcher menu. Navigation is just swapping the current
    // screen; row highlight, scrolling and activation are Compose's own focus
    // behaviour (see MenuList.kt). A screen with rows carries where it was
    // left, so B lands back on the row it left from.
    private sealed interface Screen {
        /** Where B leaves to; null is the home screen. */
        val parent: Screen? get() = null

        /** The console list; its rows are built in homeEntries(). */
        object Home : Screen {
            val position = MenuPosition()
        }

        /** The global options screen; its rows are built in optionEntries(). */
        object Options : Screen {
            val position = MenuPosition()
        }

        /** The console catalogue; its rows are built in consoleTypeEntries(). Opened from Options and from Setup. */
        class ConsolePicker(override val parent: Screen) : Screen {
            val position = MenuPosition()
        }

        /**
         * The setup checklist; its rows are built in setupEntries(). Opened
         * from home while a step the launcher cannot work without is still to
         * do, and from Options at any time - one screen serves the first run
         * and every later visit, and a step is skipped by not entering it.
         */
        class Setup(override val parent: Screen) : Screen {
            val position = MenuPosition()
        }

        /** The setup's permission rows; built in permissionEntries(). */
        class Permissions(override val parent: Screen) : Screen {
            val position = MenuPosition()
        }

        /** The setup's core list (SetupScreens.kt). */
        class Cores(override val parent: Screen) : Screen

        /** The setup's shader instruction (SetupScreens.kt). */
        class Shaders(override val parent: Screen) : Screen

        /** The Configuration step's confirmation (SetupScreens.kt): A writes, B leaves. */
        class Configuration(override val parent: Screen) : Screen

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

        /** The files a game is made of (FilesScreen.kt), opened from the game's screen. */
        class Files(
            val files: List<String>,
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
        ) : Screen {
            val position = MenuPosition()
        }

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
        ) : Screen {
            val position = MenuPosition()
        }
    }

    private val currentScreen = mutableStateOf<Screen>(Screen.Home)

    // The game in front - a game list's highlighted row, or the one whose
    // screen is open - and whether it has a resume state, which is what puts
    // the X hint on either screen and what X acts on. Read off the file
    // system per game rather than per list, and again in onResume: the game
    // just quit has a state its list was built without. Set with every screen
    // swap - to the game whose screen it lands on, or to nothing, for the row
    // the new screen opens on to set again.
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
            focusGame((value as? Screen.Game)?.let { FocusedGame(it.consoleId, it.romPath) })
            confirmingReset = false
        }

    /** The metadata screen is asking whether to remove everything downloaded (Y, then A or B). */
    private var confirmingReset by mutableStateOf(false)

    private val romsDirPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree(), ::onRomsDirPicked)

    // The system's "use as home app" dialog; the answer is read back from the
    // package manager in onResume, not from the result
    private val homeRolePicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {}

    // What the setup reads off the system: the three grants and which
    // RetroArch builds are installed. Snapshot state refreshed in onResume
    // rather than read in composition: every one of them changes on another
    // activity (a settings screen, the store), and nothing else would
    // recompose the screen on the way back.
    private data class SystemState(
        val homeApp: Boolean,
        val overlay: Boolean,
        val storage: Boolean,
        val installedBuilds: Set<String>,
    )

    private var system by mutableStateOf(
        SystemState(homeApp = false, overlay = false, storage = false, installedBuilds = emptySet())
    )

    // Which console the open picker is for - the picker brings back a folder
    // and nothing else.
    private var pickingRomsDirFor: String? = null

    // Held from a launch until the overlay service has come up (launchGame)
    private var overlayConnection: ServiceConnection? = null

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
                // of inheriting the previous screen's; what it carries over is
                // its MenuPosition. The screens whose rows are rebuilt on every
                // recomposition - so a changed console or option value shows
                // up - stay the same object across the change, so key() keeps
                // their row focus.
                key(current) {
                    when (current) {
                        Screen.Home -> MenuScreen(
                            title = "MiniLauncher",
                            entries = homeEntries(),
                            hints = listOf("A" to "OPEN"),
                            leadingHints = listOf("SELECT" to "OPTIONS"),
                            position = Screen.Home.position,
                        )
                        is Screen.Menu -> MenuScreen(
                            title = current.title,
                            entries = current.entries,
                            hints = current.hints,
                            leadingHints = listOfNotNull(ResumeHint.takeIf { focusedGameResumable }),
                            emptyText = current.emptyText,
                            position = current.position,
                        )
                        Screen.Options -> OptionsScreen(
                            title = "Options",
                            options = optionEntries(),
                            position = Screen.Options.position,
                        )
                        is Screen.ConsolePicker -> OptionsScreen(
                            title = "Add Console",
                            options = consoleTypeEntries(),
                            position = current.position,
                        )
                        is Screen.Setup -> OptionsScreen(
                            title = "Setup",
                            options = setupEntries(current),
                            position = current.position,
                        )
                        is Screen.Permissions -> OptionsScreen(
                            title = "Permissions",
                            options = permissionEntries(),
                            position = current.position,
                        )
                        is Screen.Cores -> CoresScreen(requiredCores().map { it.displayName })
                        is Screen.Shaders -> ShadersScreen()
                        is Screen.Configuration -> ConfigurationScreen(
                            RecommendedConfig.files(packageManager, consoles.consoles)
                        )
                        is Screen.ConsoleOptions -> OptionsScreen(
                            title = consoles.find(current.consoleId)?.type?.name.orEmpty(),
                            options = consoleEntries(current.consoleId),
                            position = current.position,
                        )
                        Screen.Metadata -> MetadataScreen(
                            stats = scraper.stats,
                            progress = scraper.progress,
                            error = scraper.error,
                            confirmingReset = confirmingReset,
                        )
                        is Screen.Game -> gameScreen(current)
                        is Screen.Files -> FilesScreen(current.files)
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        unbindOverlay()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        system = SystemState(
            homeApp = isHomeApp(),
            overlay = Settings.canDrawOverlays(this),
            storage = hasStoragePermission(),
            installedBuilds = ConsoleStore.RETROARCH_BUILDS.values
                .filterTo(HashSet()) { RetroArchLaunch.dataDir(packageManager, it) != null },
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
    // the fallback keymap turns it into BACK. A, START, X and Y are taken here
    // only on the screens with no row to focus (Metadata, Game, Files, the
    // setup's Cores, Shaders and Configuration); everywhere else they reach
    // the focused row through Compose (MenuList.kt).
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
                            if (confirmingReset) {
                                confirmingReset = false
                                scraper.reset(consoles.consoles)
                            } else {
                                scraper.start(consoles.consoles)
                            }
                        }
                        return true
                    }
                    is Screen.Game -> {
                        if (pressed) launchGame(current.consoleId, current.romPath)
                        return true
                    }
                    is Screen.Files -> return true
                    is Screen.Cores, is Screen.Shaders -> return true
                    is Screen.Configuration -> {
                        if (pressed && event.keyCode != KeyEvent.KEYCODE_BUTTON_START) writeRecommendedConfig()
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
                if (current is Screen.Files || current is Screen.Cores || current is Screen.Shaders ||
                    current is Screen.Configuration
                ) {
                    return true
                }
            }
            KeyEvent.KEYCODE_BUTTON_Y -> {
                if (current === Screen.Metadata) {
                    if (pressed && !scraper.running) confirmingReset = true
                    return true
                }
                if (current is Screen.Game) {
                    if (pressed) screen = Screen.Files(gameFiles(File(current.romPath)), parent = current)
                    return true
                }
                if (current is Screen.Files || current is Screen.Configuration) return true
                if (current is Screen.Cores || current is Screen.Shaders) {
                    if (pressed) openRetroArch()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun back() {
        val current = screen
        if (current === Screen.Metadata) {
            // B answers the reset question with "keep" before it leaves anything
            if (confirmingReset) {
                confirmingReset = false
                return
            }
            // B is the metadata screen's cancel: the download lives as long as
            // the screen is open, and what it wrote stays
            scraper.cancel()
        }
        screen = current.parent ?: Screen.Home
    }

    private fun goHome() {
        if (screen === Screen.Metadata) scraper.cancel()
        screen = Screen.Home
    }

    // SELECT opens whatever settings the current screen has: the global options
    // from home, a console's own form from that console's game list. Keeping
    // the game list as the form's parent is what lets B land back on it with
    // its scroll and focus intact (its MenuPosition).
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
            // Home carries the setup while the launcher cannot work without
            // it; the optional steps (cores, shaders, recommended config) are
            // the user's to take from the screen itself, so they never hold
            // the row here
            MenuEntry("Setup") { screen = Screen.Setup(parent = Screen.Home) }.takeUnless {
                system.homeApp && system.overlay && system.storage &&
                    consoles.consoles.isNotEmpty() && retroArchInstalled()
            },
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
            onSelect = { screen = Screen.ConsolePicker(parent = Screen.Options) },
        ),
        OptionEntry(
            label = "Setup RetroArch",
            description = "Permissions, RetroArch, its cores and shaders, and the recommended configuration.",
            onSelect = { screen = Screen.Setup(parent = Screen.Options) },
        ),
        OptionEntry(
            label = "Metadata",
            description = "Download titles, years and box art for every game, from libretro's database.",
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
                // B from the form lands back in the catalogue, on the row just
                // added - now disabled, so the highlight falls to its neighbour
                // (MenuPosition.target) - ready for the next system
                screen = Screen.ConsoleOptions(type.id, parent = screen)
            },
        )
    }

    // Every value here is read off the system or the console store, so the
    // screen needs no state of its own and reads the same on the first run and
    // on any later visit. Adding consoles is Options' own row, not a step here:
    // the same row twice would suggest two different things.
    private fun setupEntries(setup: Screen.Setup): List<OptionEntry> {
        val granted = listOf(system.homeApp, system.overlay, system.storage).count { it }
        val cores = requiredCores()
        val installed = retroArchInstalled()
        return listOf(
            OptionEntry(
                label = "Permissions",
                description = "Home app, overlay and storage access - what the launcher needs from Android.",
                value = "$granted of 3",
                onSelect = { screen = Screen.Permissions(parent = setup) },
            ),
            OptionEntry(
                label = "RetroArch",
                description = retroArchBuilds().joinToString(" and ") { ConsoleStore.retroarchStoreName(it) } +
                    " from the Play Store, the build games are launched into. A opens its store page.",
                value = if (installed) "Installed" else "Not installed",
                onSelect = { openStore() },
            ),
            OptionEntry(
                label = "Cores",
                description = "The emulator cores the added consoles run on, to install from RetroArch's own menu.",
                value = when (cores.size) {
                    0 -> "None"
                    1 -> "1 core"
                    else -> "${cores.size} cores"
                },
                onSelect = { screen = Screen.Cores(parent = setup) },
            ),
            OptionEntry(
                label = "Shaders",
                description = "RetroArch's shader pack, to download from its own menu.",
                onSelect = { screen = Screen.Shaders(parent = setup) },
            ),
            OptionEntry(
                label = "Configuration",
                description = "Writes recommended RetroArch configuration, core options and shaders.",
                onSelect = { screen = Screen.Configuration(parent = setup) },
            ),
        )
    }

    // A granted row stays a live link to its settings screen: disabled is
    // for what cannot be chosen (a system already in the catalogue), not for
    // what is done
    private fun permissionEntries(): List<OptionEntry> = listOf(
        OptionEntry(
            label = "Home App",
            description = "Makes MiniLauncher the home app, so the home button and swipe land on it.",
            value = if (system.homeApp) "Set" else "Not set",
            onSelect = { requestHomeRole() },
        ),
        OptionEntry(
            label = "Overlay",
            description = "Lets the in-game menu draw over RetroArch.",
            value = if (system.overlay) "Granted" else "Required",
            onSelect = { requestOverlayPermission() },
        ),
        OptionEntry(
            label = "Storage",
            description = "All Files Access, to read the ROM folders and write RetroArch's config.",
            value = if (system.storage) "Granted" else "Required",
            onSelect = { requestStoragePermission() },
        ),
    )

    // The builds the added consoles launch into - the default one while there
    // are none
    private fun retroArchBuilds(): List<String> =
        consoles.consoles.map { it.retroarchPkg }.distinct()
            .ifEmpty { listOf(ConsoleStore.DEFAULT_RETROARCH_PKG) }

    private fun retroArchInstalled(): Boolean = retroArchBuilds().all { it in system.installedBuilds }

    // One row per core, not per console: consoles sharing a core (the Sega
    // systems on Genesis Plus GX) need it installed once
    private fun requiredCores(): List<Core> =
        consoles.consoles.mapNotNull { it.type?.core(it.core) }.distinctBy { it.file }

    // The store page of the first build still to install, or of the first
    // build once all are there - the row stays a link to the store either
    // way. A build the store does not carry, or a device without the store,
    // gets the browser.
    private fun openStore() {
        val builds = retroArchBuilds()
        val pkg = builds.firstOrNull { it !in system.installedBuilds } ?: builds.first()
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")))
        } catch (e: ActivityNotFoundException) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg")))
        }
    }

    // RetroArch's own menu, for the steps only it can do (cores, shaders).
    // Its launcher activity rather than a named one, so a renamed entry point
    // in a later RetroArch still resolves.
    private fun openRetroArch() {
        val pkg = retroArchBuilds().firstOrNull { it in system.installedBuilds }
        val intent = pkg?.let { packageManager.getLaunchIntentForPackage(it) }
        if (intent == null) {
            Toast.makeText(this, "Install RetroArch first", Toast.LENGTH_LONG).show()
            return
        }
        startActivity(intent)
    }

    // Confirmed on the Configuration screen, which leaves once written. The
    // step can be taken before storage access is, and the files live in
    // shared storage: a refused write is reported, not thrown.
    private fun writeRecommendedConfig() {
        val files = RecommendedConfig.files(packageManager, consoles.consoles)
        if (files.isEmpty()) return
        try {
            RecommendedConfig.apply(packageManager, consoles.consoles)
        } catch (e: IOException) {
            Toast.makeText(this, "Could not write the config: ${e.message}", Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(this, "Wrote ${files.size} file${if (files.size == 1) "" else "s"}", Toast.LENGTH_SHORT).show()
        back()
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
                    listOfNotNull(it.region, it.year?.toString()).joinToString(" ").ifEmpty { null }?.let { null to it },
                    it.genre?.let { genre -> null to genre },
                    it.developer?.let { developer -> "Developer" to developer },
                    it.publisher?.let { publisher -> "Publisher" to publisher },
                )
            }.orEmpty(),
        )
    }

    /** The folder RetroArch files this console's states under (SaveStates.kt); null for a core the catalogue lacks. */
    private fun coreName(console: Console): String? = console.type?.core(console.core)?.name

    private fun showStatus() {
        Toast.makeText(this, buildStatusText(), Toast.LENGTH_LONG).show()
    }

    private fun buildStatusText(): String {
        val overlayOk = Settings.canDrawOverlays(this)
        val configPath = RetroArchLaunch.CONFIG_PATH
        val configExists = File(configPath).exists()

        return buildString {
            appendLine("Home app: ${if (isHomeApp()) "OK" else "NOT SET"}")
            appendLine("Overlay permission: ${if (overlayOk) "OK" else "MISSING"}")
            appendLine("Storage permission: ${if (hasStoragePermission()) "OK" else "MISSING"}")
            appendLine("Config: $configPath -> ${if (configExists) "exists" else "MISSING (will create)"}")
            if (consoles.consoles.isEmpty()) appendLine("Consoles: none added")
            for (console in consoles.consoles) {
                val type = console.type ?: continue
                // Core lives in RetroArch's private storage - unreadable from
                // other apps, so existence can't be checked here; RetroArch
                // validates it
                val corePath = RetroArchLaunch.dataDir(packageManager, console.retroarchPkg)
                    ?.let { RetroArchLaunch.corePath(it, console) }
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

        RetroArchLaunch.writeConfig(options.menuButton, resume)

        // The overlay window and the trigger server go up in the service's
        // onCreate, so a connection to it is the signal that RetroArch may
        // start; the binding is dropped as soon as it has served that purpose,
        // and the started service carries on without it.
        val overlayIntent = Intent(this, OverlayService::class.java)
            .putExtra(OverlayService.EXTRA_ROM_PATH, romPath)
            .putExtra(OverlayService.EXTRA_CORE_NAME, coreName(console))
        startForegroundService(overlayIntent)
        unbindOverlay()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                if (overlayConnection !== this) return
                unbindOverlay()
                RetroArchLaunch.start(this@MainActivity, console, romPath)?.let {
                    Toast.makeText(this@MainActivity, it, Toast.LENGTH_LONG).show()
                }
            }

            override fun onServiceDisconnected(name: ComponentName) {}
        }
        overlayConnection = connection
        bindService(overlayIntent, connection, BIND_AUTO_CREATE)
    }

    private fun unbindOverlay() {
        overlayConnection?.let {
            unbindService(it)
            overlayConnection = null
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
