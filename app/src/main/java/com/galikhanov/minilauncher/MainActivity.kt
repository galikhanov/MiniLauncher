package com.galikhanov.minilauncher

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import android.view.KeyEvent
import android.view.WindowManager
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

private const val STATE_PICKING_ROMS_DIR_FOR = "picking_roms_dir_for"

private val DPAD_KEYS = setOf(
    KeyEvent.KEYCODE_DPAD_UP,
    KeyEvent.KEYCODE_DPAD_DOWN,
    KeyEvent.KEYCODE_DPAD_LEFT,
    KeyEvent.KEYCODE_DPAD_RIGHT,
    KeyEvent.KEYCODE_DPAD_CENTER,
)

private val OpenHints = listOf("B" to "BACK", "A" to "OPEN")

class MainActivity : AppCompatActivity() {

    private val database by lazy { LauncherDatabase.get(this) }
    private val consoles by lazy { ConsoleStore(database) }
    private val options by lazy { OptionsStore(this) }
    private val library by lazy { GameLibrary(database, filesDir) }
    private val scraper by lazy { MetadataScraper(library, lifecycleScope) }
    private val apps by lazy { AppStore(database, packageManager) }

    /** One level of the launcher. B leaves to [parent], the screen [open] was called from. */
    private sealed class Screen {
        var parent: Screen? = null
        open val scroll: ScrollState? get() = null

        /** [rows] is called by every draw and every key, so both always see the same list. */
        sealed class Rows(val title: String, val rows: () -> List<MenuEntry>) : Screen() {
            val selection = Selection()

            /** L1/R1 jump by first letter; only for rows in title order. */
            abstract val jumpsByLetter: Boolean
        }

        class Menu(
            title: String,
            rows: () -> List<MenuEntry>,
            val hints: List<Pair<String, String>> = OpenHints,
            val leadingHints: List<Pair<String, String>> = emptyList(),
            val emptyText: () -> String = { "" },
            /** Set on a console's game list: SELECT opens its settings. */
            val consoleId: String? = null,
            /** A rebuilt list when this one has gone stale, null to keep this one, which may refill its rows. */
            val refresh: () -> Screen? = { null },
            override val jumpsByLetter: Boolean = consoleId != null,
            /** START anywhere on the list, whichever row is highlighted. */
            val onStart: (() -> Unit)? = null,
        ) : Rows(title, rows)

        class Table(
            title: String,
            override val jumpsByLetter: Boolean = false,
            rows: () -> List<MenuEntry>,
        ) : Rows(title, rows)

        class Message(
            val content: @Composable (ScrollState) -> Unit,
            val onA: (() -> Unit)? = null,
            val onY: (() -> Unit)? = null,
        ) : Screen() {
            override val scroll = ScrollState(0)
        }

        class Game(val typeId: String, val romPath: String) : Screen() {
            var tab by mutableStateOf(GameTab.Info)
                private set

            private val scrolls = GameTab.entries.associateWith { ScrollState(0) }
            override val scroll: ScrollState get() = scrolls.getValue(tab)

            fun stepTab(delta: Int) {
                tab = GameTab.entries.getOrNull(tab.ordinal + delta) ?: return
            }
        }

        class Download : Screen()
    }

    private class GameEntry(title: String, val typeId: String, val romPath: String, onSelect: () -> Unit) :
        MenuEntry(title, onSelect = onSelect)

    private class AppEntry(val app: LauncherApp, onSelect: () -> Unit) : MenuEntry(app.label, onSelect = onSelect)

    private val home = Screen.Menu(
        title = "MiniLauncher",
        rows = ::homeEntries,
        hints = listOf("A" to "OPEN"),
        leadingHints = listOf("SELECT" to "OPTIONS"),
    )
    private val optionsScreen = Screen.Table("Options", rows = ::optionEntries)
    private val metadataScreen = Screen.Table("Metadata", rows = ::metadataEntries)

    private val currentScreen = mutableStateOf<Screen>(home)

    private var screen: Screen
        get() = currentScreen.value
        set(value) {
            // The rows may have shrunk since the screen was last shown
            if (value is Screen.Rows) {
                val rows = value.rows()
                value.selection.moveTo(value.selection.index, rows.size) { rows[it].enabled }
            }
            currentScreen.value = value
        }

    // Bumped on every return to the launcher: what a game's screen and the
    // resume hint show is read again, since the game just quit has changed both
    private var resumes by mutableIntStateOf(0)

    private var system by mutableStateOf(SystemState())

    // The app categories home has a row for; read again only once apps.revision() moves on
    private var appCategories by mutableStateOf(emptySet<String>())
    private var appCategoriesRevision = -1

    // The picker answers with a folder and nothing else. Saved with the
    // instance state: the launcher can be killed while the picker is up.
    private var pickingRomsDirFor: String? = null

    private var overlayConnection: ServiceConnection? = null

    // In memory only: a download that outlives the launcher's process stays in Download
    private val webVisits = mutableListOf<WebVisit>()
    private var sweeping = false
    private var downloadsReview: Screen? = null

    // What SELECT last opened; SELECT anywhere beneath it closes it
    private var openedSettings: Screen? = null

    private val romsDirPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree(), ::onRomsDirPicked)

    // The answers to both are read back from the system in onResume
    private val homeRolePicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    private val legacyStoragePermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pickingRomsDirFor = savedInstanceState?.getString(STATE_PICKING_ROMS_DIR_FOR)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        setContent {
            // The gesture back never becomes a key event; without this an edge
            // swipe would finish the launcher
            BackHandler { back() }
            val current = screen
            // Each screen gets its own remembered state, its list's scroll above all
            key(current) {
                when (current) {
                    is Screen.Menu -> menuScreen(current)
                    is Screen.Table -> OptionsScreen(current.title, current.rows(), current.selection)
                    is Screen.Message -> current.content(current.scroll)
                    is Screen.Game -> gameScreen(current)
                    is Screen.Download -> MetadataDownloadScreen(scraper.progress, scraper.error)
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_PICKING_ROMS_DIR_FOR, pickingRomsDirFor)
    }

    override fun onDestroy() {
        unbindOverlay()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        system = SystemState.read(this, consoles.builds)
        // Every play ends here, however RetroArch was left
        library.endPlays()
        // The overlay sits above every activity, the launcher too (doc §6.4). A
        // broadcast rather than a start command, which would create the service.
        sendBroadcast(Intent(OverlayService.ACTION_HIDE).setPackage(packageName))
        resumes++
        readAppCategories()
        screen = upToDate(screen)
        sweepWebDownloads()
    }

    // The home button, once this is the default home app: singleTask delivers it here
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) goHome()
    }

    // Every gamepad and D-pad key is consumed, so the fallback keymap never
    // turns an unused press into another key (BUTTON_X into DEL, BUTTON_B into
    // BACK). Keys act on the down: every stock path for A and B acts on the
    // release, which on a handheld means waiting out the whole press.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (!KeyEvent.isGamepadButton(code) && code !in DPAD_KEYS && code != KeyEvent.KEYCODE_BACK) {
            return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_DOWN) onKey(code, repeat = event.repeatCount > 0)
        return true
    }

    private fun onKey(code: Int, repeat: Boolean) {
        val current = screen
        val walk = when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> -1
            KeyEvent.KEYCODE_DPAD_DOWN -> 1
            else -> 0
        }
        val jump = when (code) {
            KeyEvent.KEYCODE_BUTTON_L1 -> -1
            KeyEvent.KEYCODE_BUTTON_R1 -> 1
            else -> 0
        }
        // These two repeat while held; every other key acts once per press
        if (walk != 0) {
            if (current is Screen.Rows) {
                val rows = current.rows()
                current.selection.step(walk, rows.size) { rows[it].enabled }
            } else {
                // Compose's dispatcher carries the frame clock the animation needs
                current.scroll?.let { lifecycleScope.launch(AndroidUiDispatcher.Main) { it.stepBody(walk) } }
            }
            return
        }
        if (jump != 0 && current is Screen.Rows && current.jumpsByLetter) {
            val rows = current.rows()
            current.selection.jumpTo(letterJump(rows.map { it.label }, current.selection.index, jump), rows.size) {
                rows[it].enabled
            }
            return
        }
        if (repeat) return
        when (code) {
            KeyEvent.KEYCODE_BUTTON_SELECT -> toggleSettings()
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> back()
            else -> press(current, code)
        }
    }

    private fun press(current: Screen, code: Int) {
        val activate = code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_DPAD_CENTER
        when (current) {
            is Screen.Rows -> {
                if (code == KeyEvent.KEYCODE_BUTTON_START && current is Screen.Menu && current.onStart != null) {
                    current.onStart.invoke()
                    return
                }
                val row = current.rows().getOrNull(current.selection.index) ?: return
                if (!row.enabled) return
                if (activate) row.onSelect()
                if (code == KeyEvent.KEYCODE_BUTTON_X && row is GameEntry) resume(row.typeId, row.romPath)
            }
            is Screen.Game -> when (code) {
                KeyEvent.KEYCODE_BUTTON_X -> resume(current.typeId, current.romPath)
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_BUTTON_L1 -> current.stepTab(-1)
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_BUTTON_R1 -> current.stepTab(1)
                else -> if (activate) launchGame(current.typeId, current.romPath)
            }
            is Screen.Message -> when {
                activate -> current.onA?.invoke()
                code == KeyEvent.KEYCODE_BUTTON_Y -> current.onY?.invoke()
            }
            is Screen.Download -> {}
        }
    }

    private fun open(next: Screen) {
        next.parent = screen
        screen = next
    }

    private fun back() {
        if (screen is Screen.Download) scraper.cancel()
        screen = upToDate(screen.parent ?: home)
    }

    private fun goHome() {
        if (screen is Screen.Download) scraper.cancel()
        screen = home
    }

    // A list is built when it opens, so one returned to may list a folder since
    // replaced, a console since removed, or plays in an old order
    private fun upToDate(screen: Screen): Screen {
        val fresh = (screen as? Screen.Menu)?.refresh?.invoke() ?: return screen
        if (fresh !== home) fresh.parent = screen.parent
        return fresh
    }

    private fun toggleSettings() {
        val current = screen
        val settings = openedSettings
        if (settings != null && generateSequence(current) { it.parent }.any { it === settings }) {
            screen = upToDate(settings.parent ?: home)
            return
        }
        val row = (current as? Screen.Menu)?.let { it.rows().getOrNull(it.selection.index) }
        val next = when {
            current === home -> optionsScreen
            current is Screen.Menu && current.consoleId != null -> consoleSettings(current.consoleId)
            row is AppEntry -> appSettings(row.app)
            else -> return
        }
        open(next)
        openedSettings = next
    }

    @Composable
    private fun menuScreen(menu: Screen.Menu) {
        // Derived, so the screen recomposes only when the answer changes, not
        // at every step of the highlight
        val resumable by remember(menu, resumes) {
            derivedStateOf {
                val game = menu.rows().getOrNull(menu.selection.index) as? GameEntry
                game != null && canResume(game.typeId, game.romPath)
            }
        }
        MenuScreen(
            title = menu.title,
            entries = menu.rows(),
            hints = menu.hints,
            leadingHints = if (resumable) listOf(ResumeHint) else menu.leadingHints,
            emptyText = menu.emptyText(),
            selection = menu.selection,
        )
    }

    @Composable
    private fun gameScreen(game: Screen.Game) {
        val rom = File(game.romPath)
        val entry = remember(game) { library.metadata(game.typeId, rom.name) }
        val stats = remember(game, resumes) { library.playStats(game.typeId, rom.name) }
        val resumable = remember(game, resumes) { canResume(game.typeId, game.romPath) }
        // Read on the Files tab's first showing: the screen swap is the frame to keep cheap
        val files = remember(game) { lazy { gameFiles(rom) } }
        GameScreen(
            tab = game.tab,
            title = entry?.displayTitle ?: rom.nameWithoutExtension,
            boxArt = library.boxArt(game.typeId, rom.name).takeIf { entry != null },
            details = entry?.let {
                listOfNotNull(
                    listOfNotNull(it.region, it.year?.toString()).joinToString(" ").ifEmpty { null }?.let { null to it },
                    it.genre?.let { genre -> null to genre },
                    it.developer?.let { developer -> "Developer" to developer },
                    it.publisher?.let { publisher -> "Publisher" to publisher },
                )
            }.orEmpty() + listOfNotNull(playedSummary(stats.count, stats.playedMs)?.let { "Played" to it }),
            files = { files.value },
            resumable = resumable,
            scroll = game.scroll,
        )
    }

    private fun homeEntries(): List<MenuEntry> =
        listOf(MenuEntry("Recently Played") { open(recentScreen()) }) +
            consoles.consoles.map { console -> MenuEntry(console.type.name) { open(gameListScreen(console)) } } +
            listOfNotNull(
                MenuEntry("Games") { open(appList("Games", AppStore.GAME, "No games found")) }
                    .takeIf { AppStore.GAME in appCategories },
                MenuEntry("Apps") { open(appList("Apps", AppStore.APP, "No apps found")) }
                    .takeIf { AppStore.APP in appCategories },
                MenuEntry("Read Me") { open(Screen.Message({ ReadMeScreen(it) })) }.takeIf { options.showReadMe }
            )

    // Built from the database in the frame that opens it, unless a folder among
    // its games changed since its last scan: it then opens empty and fills once
    // the scan, about a second for a large folder, comes back
    private fun gameList(
        title: String,
        cached: List<Game>?,
        scan: () -> List<Game>,
        emptyText: String,
        consoleId: String? = null,
        refresh: () -> Screen?,
    ): Screen.Menu {
        val entries = mutableStateOf(cached?.let(::gameEntries))
        if (cached == null) {
            lifecycleScope.launch { entries.value = gameEntries(withContext(Dispatchers.IO) { scan() }) }
        }
        return Screen.Menu(
            title = title,
            rows = { entries.value.orEmpty() },
            emptyText = { if (entries.value == null) "Scanning the ROM folder" else emptyText },
            consoleId = consoleId,
            refresh = refresh,
        )
    }

    private fun gameEntries(games: List<Game>): List<MenuEntry> = games.mapNotNull { game ->
        val console = consoles.find(game.typeId) ?: return@mapNotNull null
        val romPath = File(console.romsDir, game.fileName).path
        GameEntry(game.title, game.typeId, romPath) { open(Screen.Game(game.typeId, romPath)) }
    }

    private fun gameListScreen(console: Console): Screen.Menu = gameList(
        title = console.type.name,
        cached = library.cachedGames(console),
        scan = { library.games(console) },
        emptyText = "No games found\nSELECT for console settings",
        consoleId = console.typeId,
        refresh = {
            val now = consoles.find(console.typeId)
            when {
                now == null -> home
                now.romsDir != console.romsDir || library.stale(now) -> gameListScreen(now)
                else -> null
            }
        },
    )

    // Rebuilt after a game is played, so the game just played is its first row
    private fun recentScreen(): Screen.Menu {
        val lastPlay = library.lastPlayStart()
        val added = consoles.consoles.toList()
        return gameList(
            title = "Recently Played",
            cached = library.cachedRecentGames(added),
            scan = { library.recentGames(added) },
            emptyText = "No games played",
            refresh = { if (library.lastPlayStart() != lastPlay) recentScreen() else null },
        )
    }

    // Refilled in place rather than rebuilt, so the highlight stays where it was
    // when an app is installed, removed or moved to the other list
    private fun appList(title: String, categoryId: String, emptyText: String): Screen.Menu {
        fun entries() = apps.launcherApps(packageName)
            .filter { apps.category(it).id == categoryId }
            .map { app -> AppEntry(app) { startApp(app.activity) } }
        var built = apps.revision()
        val rows = mutableStateOf(entries())
        return Screen.Menu(
            title = title,
            rows = { rows.value },
            emptyText = { emptyText },
            jumpsByLetter = true,
            refresh = {
                val now = apps.revision()
                if (now != built) {
                    built = now
                    rows.value = entries()
                }
                null
            },
        )
    }

    private fun startApp(activity: ActivityInfo) {
        startActivity(
            Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                component = ComponentName(activity.packageName, activity.name)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
            }
        )
    }

    private fun readAppCategories() {
        val now = apps.revision()
        if (now == appCategoriesRevision) return
        appCategoriesRevision = now
        appCategories = apps.categoriesInUse(packageName)
    }

    // A move goes back to the list rather than staying here: the app has just left it
    private fun appSettings(app: LauncherApp): Screen.Table = Screen.Table(app.label) {
        val current = apps.category(app)
        apps.categories.filter { it != current }.map { category ->
            MenuEntry(label = "Move to ${category.name}", onSelect = {
                apps.pick(app, category)
                readAppCategories()
                back()
            })
        } + listOf(
            MenuEntry(
                label = "Delete",
                enabled = app.removable,
                onSelect = { open(Screen.Message({ DeleteAppScreen(app.label, it) }, onA = { deleteApp(app) })) },
            ),
        )
    }

    // Android asks once more in a dialog of its own, which no app can skip.
    // Back on the list whatever the answer: it drops the app on return if it went.
    private fun deleteApp(app: LauncherApp) {
        screen = screen.parent?.parent ?: home
        startActivity(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.pkg, null)))
    }

    private fun optionEntries(): List<MenuEntry> = listOf(
        MenuEntry(
            label = "Menu Button",
            description = "Gamepad button that opens the in-game menu.",
            value = options.menuButton.label,
            onSelect = {
                openChoice(
                    title = "Menu Button",
                    choices = MenuButton.entries.map { it.label },
                    current = { MenuButton.entries.indexOf(options.menuButton) },
                    pick = { options.menuButton = MenuButton.entries[it] },
                )
            },
        ),
        MenuEntry(
            label = "Consoles",
            description = "Add consoles to the home screen and change their settings.",
            onSelect = { open(Screen.Table("Consoles", jumpsByLetter = true, rows = ::consoleTypeEntries)) },
        ),
        MenuEntry(
            label = "Permissions",
            description = "Home app, overlay and storage access.",
            value = "${system.grants.count { it }}/${system.grants.size}",
            onSelect = { open(Screen.Table("Permissions", rows = ::permissionEntries)) },
        ),
        MenuEntry(
            label = "Setup RetroArch",
            description = "RetroArch, its cores and shaders, and the recommended configuration.",
            onSelect = { open(Screen.Table("Setup", rows = ::setupEntries)) },
        ),
        MenuEntry(
            label = "Metadata",
            description = "Titles, details and box art for every game, from libretro's database.",
            onSelect = {
                scraper.refreshStatsAsync(consoles.consoles.toList())
                open(metadataScreen)
            },
        ),
        MenuEntry(
            label = if (options.showReadMe) "Hide Read Me" else "Show Read Me",
            description = "The setup instructions on the home screen.",
            onSelect = { options.showReadMe = !options.showReadMe },
        ),
    )

    // Every system keeps its row, added or not, so the catalogue has one stable
    // order; A adds one not added yet, since everything else it needs has a default
    private fun consoleTypeEntries(): List<MenuEntry> = CONSOLE_TYPES.map { type ->
        val added = consoles.find(type.id) != null
        MenuEntry(
            label = type.name,
            checked = added,
            onSelect = {
                if (!added) {
                    consoles.save(Console(type, ConsoleStore.DEFAULT_RETROARCH_PKG, type.cores.first(), romsDir = ""))
                }
                open(consoleSettings(type.id))
            },
        )
    }

    private fun setupEntries(): List<MenuEntry> {
        val cores = requiredCores()
        return listOf(
            MenuEntry(
                label = "RetroArch",
                description = retroArchBuilds().joinToString(" and ") { consoles.build(it).storeName } +
                    " from the Play Store.",
                value = if (retroArchBuilds().all { it in system.installedBuilds }) "Installed" else "Not installed",
                onSelect = { openStore() },
            ),
            MenuEntry(
                label = "Cores",
                description = "The cores the added consoles run on, installed from RetroArch.",
                value = when (cores.size) {
                    0 -> null
                    1 -> "1 core"
                    else -> "${cores.size} cores"
                },
                onSelect = {
                    open(Screen.Message({ CoresScreen(requiredCores().map { it.displayName }, it) }, onY = ::openRetroArch))
                },
            ),
            MenuEntry(
                label = "Shaders",
                description = "RetroArch's shader pack, downloaded from RetroArch.",
                onSelect = { open(Screen.Message({ ShadersScreen(it) }, onY = ::openRetroArch)) },
            ),
            MenuEntry(
                label = "Configuration",
                description = "Writes recommended RetroArch configuration, core options and shaders.",
                onSelect = {
                    open(
                        Screen.Message(
                            { ConfigurationScreen(RecommendedConfig.files(packageManager, consoles.consoles), it) },
                            onA = ::writeRecommendedConfig,
                        )
                    )
                },
            ),
        )
    }

    private fun permissionEntries(): List<MenuEntry> = listOf(
        MenuEntry(
            label = "Home App",
            description = "Makes MiniLauncher the home app.",
            value = if (system.homeApp) "Set" else "Not set",
            onSelect = { homeRolePicker.launch(homeRoleIntent(this)) },
        ),
        MenuEntry(
            label = "Overlay",
            description = "Lets the in-game menu draw over RetroArch.",
            value = if (system.overlay) "Granted" else "Required",
            onSelect = { startActivity(overlaySettingsIntent(this)) },
        ),
        MenuEntry(
            label = "Storage",
            description = "Lets MiniLauncher read the ROM folders and write RetroArch's config.",
            value = if (system.storage) "Granted" else "Required",
            onSelect = {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                    legacyStoragePermissions.launch(LEGACY_STORAGE_PERMISSIONS)
                } else {
                    openAllFilesAccessSettings(this)
                }
            },
        ),
    )

    private fun retroArchBuilds(): List<String> =
        consoles.consoles.map { it.retroarchPkg }.distinct()
            .ifEmpty { listOf(ConsoleStore.DEFAULT_RETROARCH_PKG) }

    private fun requiredCores(): List<Core> = consoles.consoles.map { it.core }.distinct()

    private fun openStore() {
        val builds = retroArchBuilds()
        val pkg = builds.firstOrNull { it !in system.installedBuilds } ?: builds.first()
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")))
        } catch (e: ActivityNotFoundException) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg")))
        }
    }

    // Its launcher activity rather than a named one, so a renamed entry point
    // in a later RetroArch still resolves
    private fun openRetroArch() {
        val pkg = retroArchBuilds().firstOrNull { it in system.installedBuilds }
        val intent = pkg?.let { packageManager.getLaunchIntentForPackage(it) }
        if (intent == null) {
            toast("Install RetroArch first")
            return
        }
        startActivity(intent)
    }

    // The files are in shared storage, and the step can be taken before
    // storage access is granted
    private fun writeRecommendedConfig() {
        val count = RecommendedConfig.files(packageManager, consoles.consoles).size
        try {
            RecommendedConfig.apply(packageManager, consoles.consoles)
        } catch (e: IOException) {
            toast("Could not write the config: ${e.message}")
            return
        }
        toast("Wrote $count file${if (count == 1) "" else "s"}", Toast.LENGTH_SHORT)
        back()
    }

    private fun consoleSettings(consoleId: String): Screen.Table {
        val name = consoles.find(consoleId)?.type?.name.orEmpty()
        return Screen.Table(name) { consoleEntries(consoleId) }
    }

    private fun consoleEntries(consoleId: String): List<MenuEntry> {
        val console = consoles.find(consoleId) ?: return emptyList()
        val type = console.type
        return listOf(
            MenuEntry(
                label = "RetroArch",
                description = "RetroArch build that games are launched into (${console.retroarchPkg}).",
                value = consoles.build(console.retroarchPkg).abi,
                onSelect = {
                    openChoice(
                        title = "RetroArch",
                        choices = consoles.builds.map { it.abi },
                        current = { consoles.builds.indexOfFirst { it.pkg == consoles.find(consoleId)?.retroarchPkg } },
                        pick = { index -> update(consoleId) { it.copy(retroarchPkg = consoles.builds[index].pkg) } },
                    )
                },
            ),
            MenuEntry(
                label = "Core",
                description = "Emulator core RetroArch loads for this console.",
                value = console.core.file,
                onSelect = {
                    openChoice(
                        title = "Core",
                        choices = type.cores.map { it.file },
                        current = { type.cores.indexOf(consoles.find(consoleId)?.core) },
                        pick = { index -> update(consoleId) { it.copy(core = type.cores[index]) } },
                    )
                },
            ),
            MenuEntry(
                label = "ROM Folder",
                description = "Folder scanned for ${type.name} games.",
                value = console.romsDir.ifEmpty { "Not set" },
                onSelect = { pickRomsDir(consoleId) },
            ),
            MenuEntry(
                label = "Open Web Source",
                description = "Opens the web source in the browser. Its downloads are listed on return, to move to the ROM folder.",
                enabled = console.webSource != null && console.romsDir.isNotEmpty(),
                onSelect = { openWebSource(consoleId) },
            ),
            MenuEntry(
                label = "Web Source",
                description = "Page that ${type.name} games are downloaded from.",
                value = console.webSource ?: "Not set",
                onSelect = { editWebSource(consoleId) },
            ),
            MenuEntry(
                label = "Remove Console",
                description = "Drops ${type.name} from the home screen.",
                onSelect = {
                    open(Screen.Message({ RemoveConsoleScreen(type.name, it) }, onA = { removeConsole(consoleId) }))
                },
            ),
        )
    }

    // Looked up again rather than taken from the rows: a choice list outlives
    // the rows that opened it, and a captured console would undo any change since
    private fun update(consoleId: String, change: (Console) -> Console) {
        val console = consoles.find(consoleId) ?: return
        consoles.save(change(console))
    }

    // The one value typed rather than picked. A dialog, so the text field and
    // the keyboard live in a window of their own and nothing in the launcher's
    // composition becomes focusable.
    private fun editWebSource(consoleId: String) {
        val field = EditText(this).apply {
            setText(consoles.find(consoleId)?.webSource.orEmpty())
            hint = "example.com/roms"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_DONE
            isSingleLine = true
        }
        val save = { update(consoleId) { it.copy(webSource = webSourceUrl(field.text.toString())) } }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Web Source")
            .setView(field)
            .setPositiveButton("Save") { _, _ -> save() }
            .setNegativeButton("Cancel", null)
            .create()
        field.setOnEditorActionListener { _, action, _ ->
            if (action != EditorInfo.IME_ACTION_DONE) return@setOnEditorActionListener false
            save()
            dialog.dismiss()
            true
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        // Once shown: the field's focus arriving moves the cursor back to the start
        dialog.setOnShowListener { field.setSelection(field.text.length) }
        dialog.show()
    }

    private fun openWebSource(consoleId: String) {
        val url = consoles.find(consoleId)?.webSource ?: return
        try {
            startActivity(webSourceIntent(url))
        } catch (e: ActivityNotFoundException) {
            toast("No browser installed")
            return
        }
        webVisits += WebVisit(consoleId, nowSeconds())
    }

    // On every return, so a download still running when its tab was closed is
    // listed on a later one. One listing at a time, and none over a review
    // still open: either would put the same file up twice.
    private fun sweepWebDownloads() {
        val now = nowSeconds()
        for (visit in webVisits) if (visit.closedAt == null) visit.closedAt = now
        if (sweeping || screen === downloadsReview) return
        // A visit whose console has gone since has nowhere to move to
        webVisits.removeAll { consoles.find(it.consoleId) == null }
        val visits = webVisits.mapNotNull { visit -> consoles.find(visit.consoleId)?.let { visit to it } }
        if (visits.isEmpty()) return
        sweeping = true
        lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) {
                visits.map { (visit, console) -> webDownloads(this@MainActivity, visit, console) }
            }
            sweeping = false
            visits.zip(found).forEach { (visitAndConsole, downloads) ->
                if (downloads.isEmpty()) webVisits -= visitAndConsole.first
            }
            val review = visits.zip(found).firstOrNull { (_, downloads) -> downloads.any { it.fit != null } }
            if (review == null) {
                val running = found.sumOf { it.size }
                if (running > 0) toast("${fileCount(running)} still downloading")
                return@launch
            }
            val (visitAndConsole, downloads) = review
            open(reviewDownloads(visitAndConsole.first, visitAndConsole.second, downloads))
        }
    }

    private fun reviewDownloads(visit: WebVisit, console: Console, downloads: List<WebDownload>): Screen {
        // Put to the user once: what is left unticked stays in Download, out of later lists
        for (download in downloads) if (download.fit != null) visit.reviewed += download.id
        val ticked = mutableStateMapOf<Long, Boolean>()
        for (download in downloads) ticked[download.id] = download.fit == DownloadFit.New
        // Grey rows are ones that cannot be ticked: still downloading, or not a file the console opens
        val review = Screen.Menu(
            title = "Downloads",
            rows = {
                downloads.map { download ->
                    MenuEntry(
                        download.name,
                        checked = ticked[download.id] == true,
                        enabled = download.fit != null && download.fit != DownloadFit.WrongType,
                    ) { ticked[download.id] = ticked[download.id] != true }
                }
            },
            hints = listOf("B" to "BACK", "A" to "SELECT"),
            leadingHints = listOf("START" to "MOVE"),
            onStart = { moveReviewed(console, downloads.filter { ticked[it.id] == true }) },
        )
        downloadsReview = review
        return review
    }

    private fun moveReviewed(console: Console, picked: List<WebDownload>) {
        screen = upToDate(screen.parent ?: home)
        if (picked.isEmpty()) return
        lifecycleScope.launch {
            val moved = withContext(Dispatchers.IO) { moveDownloads(picked.map { it.file }, console) }
            movedSummary(moved, picked.size - moved, console.type.name)?.let { toast(it) }
            if (moved > 0) screen = upToDate(screen)
        }
    }

    private fun removeConsole(consoleId: String) {
        consoles.remove(consoleId)
        lifecycleScope.launch(Dispatchers.IO) { library.removeBoxArt(consoleId) }
        // Past the console's settings to where they were opened from - home,
        // in place of the console's own game list
        screen = upToDate(screen.parent?.parent ?: home)
    }

    private fun openChoice(title: String, choices: List<String>, current: () -> Int, pick: (Int) -> Unit) {
        val choice = Screen.Table(title) {
            val now = current()
            choices.mapIndexed { index, label ->
                MenuEntry(label, checked = index == now, onSelect = {
                    pick(index)
                    back()
                })
            }
        }
        choice.selection.openOn(current())
        open(choice)
    }

    private fun metadataEntries(): List<MenuEntry> {
        val stats = scraper.stats
        val unscrapeable = when (stats.unscrapeable) {
            0 -> ""
            1 -> " Not counted: 1 game on a console libretro has no data for."
            else -> " Not counted: ${stats.unscrapeable} games on consoles libretro has no data for."
        }
        return listOf(
            MenuEntry(
                label = "Download",
                description = "Downloads metadata and box art for the games that have none.$unscrapeable",
                value = "${stats.withMetadata}/${stats.games - stats.unscrapeable}",
                onSelect = { startDownload() },
            ),
            MenuEntry(
                label = "Reset",
                description = "Removes all metadata and box art.",
                onSelect = {
                    open(Screen.Message({ ResetMetadataScreen(it) }, onA = {
                        scraper.reset(consoles.consoles.toList())
                        back()
                    }))
                },
            ),
        )
    }

    // The screen is the download: leaving it cancels the run (back, goHome)
    private fun startDownload() {
        val download = Screen.Download()
        val run = scraper.start(consoles.consoles.toList())
        open(download)
        lifecycleScope.launch {
            run.join()
            // A run that failed stays up with its reason until B
            if (screen === download && scraper.error == null) screen = metadataScreen
        }
    }

    private fun pickRomsDir(consoleId: String) {
        pickingRomsDirFor = consoleId
        // No initial folder: that is named by a tree uri, which is not kept (RomFolder.kt)
        romsDirPicker.launch(null)
    }

    private fun onRomsDirPicked(tree: Uri?) {
        val consoleId = pickingRomsDirFor ?: return
        pickingRomsDirFor = null
        if (tree == null) return
        val path = romFolderPath(tree)
        if (path == null) {
            // Two lines is all a toast shows
            toast("That folder has no path - pick one under Internal storage or the SD card")
            return
        }
        update(consoleId) { it.copy(romsDir = path) }
    }

    // The state is filed under the core, which can change from the game list
    private fun canResume(typeId: String, romPath: String): Boolean {
        val console = consoles.find(typeId) ?: return false
        return SaveStates.resumeFile(console.core.name, romPath).isFile
    }

    private fun resume(typeId: String, romPath: String) {
        if (canResume(typeId, romPath)) launchGame(typeId, romPath, resume = true)
    }

    private fun launchGame(typeId: String, romPath: String, resume: Boolean = false) {
        val console = consoles.find(typeId) ?: return
        if (!Settings.canDrawOverlays(this)) {
            toast("Grant overlay permission first")
            startActivity(overlaySettingsIntent(this))
            return
        }
        try {
            RetroArchLaunch.writeConfig(options.menuButton, resume)
        } catch (e: IOException) {
            toast("Could not write the config: ${e.message}")
            return
        }
        // RetroArch starts once the service is connected: its onCreate has added
        // the overlay window and started the trigger server by then. The binding
        // serves nothing else and is dropped at once.
        val rom = File(romPath)
        val overlayIntent = Intent(this, OverlayService::class.java)
            .putExtra(OverlayService.EXTRA_ROM_PATH, romPath)
            .putExtra(OverlayService.EXTRA_TITLE, library.metadata(typeId, rom.name)?.displayTitle ?: rom.nameWithoutExtension)
            .putExtra(OverlayService.EXTRA_CORE_NAME, console.core.name)
        startForegroundService(overlayIntent)
        unbindOverlay()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                if (overlayConnection !== this) return
                unbindOverlay()
                val error = RetroArchLaunch.start(this@MainActivity, console, romPath)
                if (error != null) toast(error) else library.startPlay(typeId, rom.name)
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

    private fun toast(text: String, duration: Int = Toast.LENGTH_LONG) {
        Toast.makeText(this, text, duration).show()
    }
}
