package com.example.minilauncher

import android.Manifest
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
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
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

// The keys a screen with no rows takes for itself, through rowlessAction();
// B and SELECT are every screen's and are taken before these. START means
// nothing on any screen, and is listed to be swallowed rather than handed to
// the fallback keymap.
private val ROWLESS_KEYS = setOf(
    KeyEvent.KEYCODE_BUTTON_A,
    KeyEvent.KEYCODE_DPAD_CENTER,
    KeyEvent.KEYCODE_BUTTON_START,
    KeyEvent.KEYCODE_BUTTON_X,
    KeyEvent.KEYCODE_BUTTON_Y,
    KeyEvent.KEYCODE_DPAD_LEFT,
    KeyEvent.KEYCODE_DPAD_RIGHT,
    KeyEvent.KEYCODE_BUTTON_L1,
    KeyEvent.KEYCODE_BUTTON_R1,
)

// The keys the highlighted row of a screen takes; up and down are handled
// before these, being the screen's own rather than any row's. START, as above,
// only to be swallowed.
private val ROW_KEYS = setOf(
    KeyEvent.KEYCODE_BUTTON_A,
    KeyEvent.KEYCODE_DPAD_CENTER,
    KeyEvent.KEYCODE_BUTTON_START,
    KeyEvent.KEYCODE_BUTTON_X,
    KeyEvent.KEYCODE_DPAD_LEFT,
    KeyEvent.KEYCODE_DPAD_RIGHT,
)

// What All Files Access is below Android 11 (manifest); write is what the
// config needs beside the ROM scan's read.
// The grants permissionEntries() lists: home app, overlay, storage
private const val PERMISSION_COUNT = 3

private val LEGACY_STORAGE_PERMISSIONS = arrayOf(
    Manifest.permission.READ_EXTERNAL_STORAGE,
    Manifest.permission.WRITE_EXTERNAL_STORAGE,
)

class MainActivity : AppCompatActivity() {

    private val database by lazy { LauncherDatabase.get(this) }
    private val consoles by lazy { ConsoleStore(database) }
    private val options by lazy { OptionsStore(this) }
    private val library by lazy { GameLibrary(database, filesDir) }
    // On lifecycleScope, so a download dies with the activity
    private val scraper by lazy { MetadataScraper(library, lifecycleScope) }

    // One level of the launcher menu. Moving between screens is swapping the
    // current one; within a screen the highlight is its Selection, and every
    // key is dispatchKeyEvent's (MenuList.kt). A screen with rows carries where
    // it was left, so B lands back on the row it left from.
    private sealed interface Screen {
        /** Where B leaves to; null is the home screen. */
        val parent: Screen? get() = null

        /**
         * The highlighted row and the scroll of a screen built out of rows;
         * null for one with none, which is also what makes it "rowless" to
         * dispatchKeyEvent - there A/X/Y, left/right and L1/R1 are the
         * screen's own, through rowlessAction(), rather than the selected row's.
         */
        val selection: Selection? get() = null

        /**
         * The body's scroll, on a screen with no rows whose content can outgrow
         * the screen (ScrollingBody.kt): up and down move it. Null on
         * the screens with rows, whose Selection moves the list instead, and
         * on the one rowless screen with nothing to scroll (MetadataDownload).
         */
        val scroll: ScrollState? get() = null

        /** Recently Played, the console list and Apps; its rows are built in homeEntries(). */
        object Home : Screen {
            override val selection = Selection()
        }

        /** The global options screen; its rows are built in optionEntries(). */
        object Options : Screen {
            override val selection = Selection()
        }

        /**
         * The console catalogue, where a console is both added and opened for
         * its settings; its rows are built in consoleTypeEntries(). Opened
         * from Options.
         */
        class Consoles(override val parent: Screen) : Screen {
            override val selection = Selection()
        }

        /**
         * The RetroArch setup checklist; its rows are built in setupEntries().
         * Opened from Options - one screen serves the first run and every
         * later visit, and a step is skipped by not entering it.
         */
        class Setup(override val parent: Screen) : Screen {
            override val selection = Selection()
        }

        /** The three grants; built in permissionEntries(). Opened from Options. */
        class Permissions(override val parent: Screen) : Screen {
            override val selection = Selection()
        }

        /** The setup's core list (SetupScreens.kt). */
        class Cores(override val parent: Screen) : Screen {
            override val scroll = ScrollState(0)
        }

        /** The setup's shader instruction (SetupScreens.kt). */
        class Shaders(override val parent: Screen) : Screen {
            override val scroll = ScrollState(0)
        }

        /** The Configuration step's confirmation (SetupScreens.kt): A writes, B leaves. */
        class Configuration(override val parent: Screen) : Screen {
            override val scroll = ScrollState(0)
        }

        /** The Remove Console question (MessageScreen.kt), opened from the console's settings: A removes, B leaves. */
        class RemoveConsole(val consoleId: String, override val parent: Screen) : Screen {
            override val scroll = ScrollState(0)
        }

        /** The metadata download and reset; its rows are built in metadataEntries(). */
        object Metadata : Screen {
            override val parent: Screen get() = Options
            override val selection = Selection()
        }

        /**
         * A running download (MetadataScreen.kt), one per run - startDownload()
         * leaves it for Metadata when its own run ends, and a run started after
         * a cancel must not be left by the cancelled one's ending. B cancels.
         */
        class MetadataDownload : Screen {
            override val parent: Screen get() = Metadata
        }

        /** The reset question (MetadataScreen.kt): A removes, B leaves. */
        class ResetMetadata(override val parent: Screen) : Screen {
            override val scroll = ScrollState(0)
        }

        /**
         * The values an option can take, one row each, the one in force
         * marked; its rows are built in choiceEntries(). [choices] and
         * [current] are read each time the rows are built rather than captured,
         * so they follow the store. A picks and returns to [parent].
         */
        class Choice(
            val title: String,
            val choices: () -> List<String>,
            val current: () -> Int,
            val pick: (Int) -> Unit,
            override val parent: Screen,
        ) : Screen {
            override val selection = Selection()
        }

        /** One game's details and files (GameScreen.kt), opened from its console's game list. */
        class Game(
            val consoleId: String,
            val romPath: String,
            override val parent: Screen,
        ) : Screen {
            var tab by mutableStateOf(GameTab.Info)
                private set

            private val scrolls = GameTab.entries.associateWith { ScrollState(0) }
            override val scroll: ScrollState get() = scrolls.getValue(tab)

            /** Stops at the ends, as a Selection does. */
            fun stepTab(delta: Int) {
                tab = GameTab.entries.getOrNull(tab.ordinal + delta) ?: return
            }
        }

        class Menu(
            val title: String,
            entries: List<MenuEntry>,
            val hints: List<Pair<String, String>>,
            emptyText: String = "Empty",
            override val parent: Screen? = null,
            /** Set on a console's game list: SELECT opens that console's settings. */
            val consoleId: String? = null,
            /** The folder a game list was built from, which is how upToDate() tells it has gone stale. */
            val romsDir: String? = null,
            /**
             * Set on the recently played list: when the latest play it lists
             * started, which is how upToDate() tells it has gone stale.
             */
            val lastPlay: Long? = null,
        ) : Screen {
            override val selection = Selection()

            // Snapshot state, unlike every other screen's rows: a game list
            // whose folder has to be scanned opens empty and is filled when the
            // scan comes back (fillGameList)
            var entries by mutableStateOf(entries)
            var emptyText by mutableStateOf(emptyText)
        }

        /**
         * One console's settings; its rows are built in consoleEntries(). Holds
         * no draft of its own - every row writes straight through to the store,
         * so there is nothing to keep in step and nothing to lose on the way out.
         */
        class ConsoleOptions(
            val consoleId: String,
            override val parent: Screen,
        ) : Screen {
            override val selection = Selection()
        }
    }

    private val currentScreen = mutableStateOf<Screen>(Screen.Home)

    // The game in front - a game list's highlighted row, or the one whose
    // screen is open - and whether it has a resume state, which is what puts
    // the X hint on either screen and what X acts on. Read off the file
    // system per game rather than per list, and again in onResume: the game
    // just quit has a state its list was built without. Set with every screen
    // swap - to the game whose screen it lands on, or to the game of the row
    // the new screen opens on (MenuEntry.onSelected), or to nothing.
    private class FrontGame(val consoleId: String, val romPath: String)

    private var frontGame: FrontGame? = null
    private var frontGameResumable by mutableStateOf(false)

    // Whether anything has been played, which is what puts Recently Played on
    // home. Snapshot state read on the way to home and in onResume rather
    // than a query in homeEntries(), which every key press on home runs.
    private var anyPlayed by mutableStateOf(false)

    // Counts the returns to the launcher, a game's included: the game screen's
    // play count is read again on each
    private var resumes by mutableIntStateOf(0)

    // The play row of a launch still waiting for the service (launchGame)
    private var pendingPlay: Long? = null

    private var screen: Screen
        get() = currentScreen.value
        set(value) {
            currentScreen.value = value
            // The game screen names its own game; every other screen clears it
            // first, so a game list's opening row can name one below
            setFrontGame((value as? Screen.Game)?.let { FrontGame(it.consoleId, it.romPath) })
            if (value === Screen.Home) refreshAnyPlayed()
            selectOpeningRow(value)
        }

    // Where a screen's highlight lands when it is shown, and the game of that
    // row put in front
    private fun selectOpeningRow(screen: Screen) {
        val selection = screen.selection ?: return
        val rows = rowsOf(screen) ?: return
        selection.settle(rows.count, rows.enabled)
        if (rows.count > 0) rows.onSelected(selection.index)
    }

    private val romsDirPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree(), ::onRomsDirPicked)

    // The system's "use as home app" dialog; the answer is read back from the
    // package manager in onResume, not from the result
    private val homeRolePicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {}

    // Below Android 11 only: the runtime dialog for the legacy storage pair.
    // Like the two settings screens, the answer is re-read in onResume rather
    // than taken from the result.
    private val legacyStoragePermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}

    // What Permissions and the setup read off the system: the three grants
    // and which RetroArch builds are installed. Snapshot state refreshed in
    // onResume rather than read in composition: every one of them changes on
    // another activity (a settings screen, the store), and nothing else would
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
    // and nothing else. Saved with the instance state: the picker is another
    // app's activity, and the launcher behind it can be killed while it is up.
    private var pickingRomsDirFor: String? = null

    // Held from a launch until the overlay service has come up (launchGame)
    private var overlayConnection: ServiceConnection? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pickingRomsDirFor = savedInstanceState?.getString(STATE_PICKING_ROMS_DIR_FOR)
        // Set here rather than through refreshAnyPlayed(): the first home
        // screen has no highlight to carry along yet
        anyPlayed = library.lastPlayStart() != null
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
                // key(): each screen gets its own remembered state - its
                // list's LazyListState above all - instead of inheriting the
                // previous screen's; what it carries over is its Selection or
                // its scroll. The screens whose rows are rebuilt on every
                // recomposition - so a changed console or option value shows
                // up - stay the same object across the change, so key() keeps
                // their list as it is.
                key(current) {
                    when (current) {
                        Screen.Home -> MenuScreen(
                            title = "MiniLauncher",
                            entries = homeEntries(),
                            hints = listOf("A" to "OPEN"),
                            leadingHints = listOf("SELECT" to "OPTIONS"),
                            selection = Screen.Home.selection,
                        )
                        is Screen.Menu -> MenuScreen(
                            title = current.title,
                            entries = current.entries,
                            hints = current.hints,
                            leadingHints = listOfNotNull(ResumeHint.takeIf { frontGameResumable }),
                            emptyText = current.emptyText,
                            selection = current.selection,
                        )
                        Screen.Options -> OptionsScreen(
                            title = "Options",
                            options = optionEntries(),
                            selection = Screen.Options.selection,
                        )
                        is Screen.Consoles -> OptionsScreen(
                            title = "Consoles",
                            options = consoleTypeEntries(),
                            selection = current.selection,
                        )
                        is Screen.Setup -> OptionsScreen(
                            title = "Setup",
                            options = setupEntries(current),
                            selection = current.selection,
                        )
                        is Screen.Permissions -> OptionsScreen(
                            title = "Permissions",
                            options = permissionEntries(),
                            selection = current.selection,
                        )
                        is Screen.Cores -> CoresScreen(requiredCores().map { it.displayName }, current.scroll)
                        is Screen.Shaders -> ShadersScreen(current.scroll)
                        is Screen.Configuration -> ConfigurationScreen(
                            RecommendedConfig.files(packageManager, consoles.consoles),
                            current.scroll,
                        )
                        is Screen.RemoveConsole -> RemoveConsoleScreen(
                            name = consoles.find(current.consoleId)?.type?.name.orEmpty(),
                            scroll = current.scroll,
                        )
                        is Screen.ConsoleOptions -> OptionsScreen(
                            title = consoles.find(current.consoleId)?.type?.name.orEmpty(),
                            options = consoleEntries(current.consoleId),
                            selection = current.selection,
                        )
                        Screen.Metadata -> OptionsScreen(
                            title = "Metadata",
                            options = metadataEntries(),
                            selection = Screen.Metadata.selection,
                        )
                        is Screen.MetadataDownload -> MetadataDownloadScreen(scraper.progress, scraper.error)
                        is Screen.ResetMetadata -> ResetMetadataScreen(current.scroll)
                        is Screen.Choice -> OptionsScreen(
                            title = current.title,
                            options = choiceEntries(current),
                            selection = current.selection,
                        )
                        is Screen.Game -> gameScreen(current)
                    }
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
        system = SystemState(
            homeApp = isHomeApp(),
            overlay = Settings.canDrawOverlays(this),
            storage = hasStoragePermission(),
            installedBuilds = consoles.builds.map { it.pkg }
                .filterTo(HashSet()) { RetroArchLaunch.dataDir(packageManager, it) != null },
        )
        // The launcher in front is where every play ends, whichever way
        // RetroArch was left (GameLibrary.startPlay)
        library.endPlays()
        refreshAnyPlayed()
        resumes++
        // The game just quit has moved to the top of the recently played list
        val current = screen
        val fresh = upToDate(current)
        if (fresh !== current) screen = fresh
        refreshResumable()
    }

    // The home button and the home swipe, once this is the default home app
    // (manifest): singleTask delivers them here, and the answer is the home
    // screen, whatever was open - as a stock launcher returns to its first page
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) goHome()
    }

    // Every key the launcher reads is read here; nothing in the composition is
    // focusable or listens for one (MenuList.kt). SELECT and B come first,
    // being every screen's. B is taken on the key down: the back dispatch
    // BackHandler listens on runs on the release, this runs before ViewRootImpl
    // routes BACK to that dispatcher, and it catches BUTTON_B before the
    // fallback keymap turns it into BACK. Up and down walk the highlight on a
    // screen with rows and scroll the body on one without. The rest belongs to
    // the highlighted row (its RowKeys) or, on a screen with no rows, to the
    // screen itself (rowlessAction) - consumed either way, whether or not
    // anything gives it a meaning, so the fallback keymap never turns an
    // unhandled press into something else.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        val pressed = down && event.repeatCount == 0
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
        }
        // Up and down act on the repeats of a held key as well
        val walk = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> -1
            KeyEvent.KEYCODE_DPAD_DOWN -> 1
            else -> 0
        }
        val selection = current.selection
        if (selection == null) {
            if (walk != 0) {
                val scroll = current.scroll
                // On Compose's UI dispatcher, not bare lifecycleScope: the step
                // is an animation, and only this context carries the frame
                // clock one needs - without it the first press throws
                if (down && scroll != null) {
                    lifecycleScope.launch(AndroidUiDispatcher.Main) { scroll.stepBody(walk) }
                }
                return true
            }
            if (event.keyCode !in ROWLESS_KEYS) return super.dispatchKeyEvent(event)
            if (pressed) rowlessAction(current, event.keyCode)?.invoke()
            return true
        }
        val rows = rowsOf(current) ?: return super.dispatchKeyEvent(event)
        if (walk != 0) {
            if (down && selection.step(walk, rows.count, rows.enabled)) rows.onSelected(selection.index)
            return true
        }
        // L1 and R1 jump a game list by first letter, on repeats too
        val jump = when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_L1 -> -1
            KeyEvent.KEYCODE_BUTTON_R1 -> 1
            else -> 0
        }
        if (jump != 0 && current is Screen.Menu && current.consoleId != null) {
            if (down) {
                val target = letterJump(current.entries.map { it.label }, selection.index, jump)
                if (selection.jumpTo(target, rows.count, rows.enabled)) rows.onSelected(selection.index)
            }
            return true
        }
        if (event.keyCode !in ROW_KEYS) return super.dispatchKeyEvent(event)
        // Everything below belongs to the highlighted row, and is swallowed on
        // its behalf even where the row gives it no meaning, so the fallback
        // keymap never turns an unhandled press into something else
        val keys = rows.keysAt(selection.index) ?: return true
        if (!pressed) return true
        when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER -> keys.onActivate()
            KeyEvent.KEYCODE_BUTTON_X -> keys.onX?.invoke()
        }
        return true
    }

    /**
     * The rows of a screen as the key handler needs them - how many there are,
     * which can take the highlight, and what each one's keys do - built from
     * the very lists the screen draws, so the two cannot disagree about what
     * row 3 is. Null for a screen with no rows.
     */
    private class Rows(
        val count: Int,
        val enabled: (Int) -> Boolean,
        val keys: (Int) -> RowKeys,
        val onSelected: (Int) -> Unit = {},
    ) {
        /** The keys of the row at [index]; null where there is no row there to act on. */
        fun keysAt(index: Int): RowKeys? =
            if (index in 0 until count && enabled(index)) keys(index) else null
    }

    private fun rowsOf(current: Screen): Rows? = when (current) {
        Screen.Home -> rowsFrom(homeEntries())
        is Screen.Menu -> rowsFrom(current.entries)
        Screen.Options -> rowsFrom(optionEntries())
        is Screen.Consoles -> rowsFrom(consoleTypeEntries())
        is Screen.Setup -> rowsFrom(setupEntries(current))
        is Screen.Permissions -> rowsFrom(permissionEntries())
        is Screen.ConsoleOptions -> rowsFrom(consoleEntries(current.consoleId))
        Screen.Metadata -> rowsFrom(metadataEntries())
        is Screen.Choice -> rowsFrom(choiceEntries(current))
        else -> null
    }

    @JvmName("menuRows")
    private fun rowsFrom(entries: List<MenuEntry>) = Rows(
        count = entries.size,
        enabled = { entries[it].enabled },
        keys = { entries[it].keys() },
        onSelected = { entries[it].onSelected() },
    )

    @JvmName("optionRows")
    private fun rowsFrom(entries: List<OptionEntry>) = Rows(
        count = entries.size,
        enabled = { entries[it].enabled },
        keys = { entries[it].keys() },
    )

    /**
     * What a key does on a screen with no rows; null for one the
     * screen only swallows. A and DPAD_CENTER are the same press (the fallback
     * keymap).
     */
    private fun rowlessAction(current: Screen, keyCode: Int): (() -> Unit)? {
        val activate = keyCode == KeyEvent.KEYCODE_BUTTON_A || keyCode == KeyEvent.KEYCODE_DPAD_CENTER
        val tabStep = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_BUTTON_L1 -> -1
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_BUTTON_R1 -> 1
            else -> 0
        }
        return when (current) {
            is Screen.Game -> when {
                activate -> { { launchGame(current.consoleId, current.romPath) } }
                keyCode == KeyEvent.KEYCODE_BUTTON_X -> { { resumeFrontGame() } }
                tabStep != 0 -> { { current.stepTab(tabStep) } }
                else -> null
            }
            is Screen.Configuration -> if (activate) ({ writeRecommendedConfig() }) else null
            is Screen.RemoveConsole -> if (activate) {
                {
                    consoles.remove(current.consoleId)
                    lifecycleScope.launch(Dispatchers.IO) { library.removeBoxArt(current.consoleId) }
                    // Past the removed console's settings, back to where they
                    // were opened from - home, if that was its game list
                    screen = upToDate(current.parent.parent ?: Screen.Home)
                }
            } else null
            is Screen.ResetMetadata -> if (activate) {
                {
                    scraper.reset(consoles.consoles)
                    screen = current.parent
                }
            } else null
            is Screen.Cores, is Screen.Shaders ->
                if (keyCode == KeyEvent.KEYCODE_BUTTON_Y) ({ openRetroArch() }) else null
            else -> null
        }
    }

    private fun back() {
        val current = screen
        // A download lives as long as its screen is up, so leaving it cancels
        // it; what it wrote stays
        if (current is Screen.MetadataDownload) scraper.cancel()
        screen = upToDate(current.parent ?: Screen.Home)
    }

    // A game list is built when it opens, so one returned to from its console's
    // settings may list a folder since replaced, or a console since removed;
    // and the recently played list one returned to from a game is in the
    // order from before it. A rebuilt list opens on its first row, which for
    // the recently played one is the game just played.
    private fun upToDate(screen: Screen): Screen {
        if (screen is Screen.Menu && screen.lastPlay != null) {
            return if ((library.lastPlayStart() ?: 0L) == screen.lastPlay) screen else recentScreen()
        }
        if (screen !is Screen.Menu || screen.consoleId == null) return screen
        val console = consoles.find(screen.consoleId) ?: return Screen.Home
        if (console.romsDir == screen.romsDir) return screen
        return gameListScreen(console) ?: Screen.Home
    }

    private fun goHome() {
        if (screen is Screen.MetadataDownload) scraper.cancel()
        screen = Screen.Home
    }

    // SELECT opens the options from home, and a console's own settings from
    // its game list
    private fun openSettings() {
        val current = screen
        when {
            current === Screen.Home -> screen = Screen.Options
            current is Screen.Menu && current.consoleId != null ->
                screen = Screen.ConsoleOptions(current.consoleId, parent = current)
        }
    }

    // Recently Played comes and goes at the top of home, and the highlight
    // moves with the row it is on rather than staying on the same index
    private fun refreshAnyPlayed() {
        val played = library.lastPlayStart() != null
        if (played == anyPlayed) return
        anyPlayed = played
        val rows = homeEntries()
        val selection = Screen.Home.selection
        selection.moveTo(selection.index + if (played) 1 else -1, rows.size) { rows[it].enabled }
    }

    private fun homeEntries(): List<MenuEntry> =
        listOfNotNull(MenuEntry("Recently Played") { openRecent() }.takeIf { anyPlayed }) +
            consoles.consoles.mapNotNull { console ->
                console.type?.let { type -> MenuEntry(type.name) { openGameList(console) } }
            } + MenuEntry("Apps") { openApps() }

    // Built like a game list, from the database in the frame that opens it
    // unless a folder among its games changed, in which case those folders are
    // scanned first, off the main thread - so a game deleted since is not
    // offered. No console of its own: SELECT and L1/R1 mean nothing here.
    private fun recentScreen(): Screen.Menu {
        val menu = Screen.Menu(
            title = "Recently Played",
            entries = emptyList(),
            hints = listOf("B" to "BACK", "A" to "OPEN"),
            emptyText = "Scanning the ROM folders",
            lastPlay = library.lastPlayStart() ?: 0L,
        )
        val added = consoles.consoles
        val cached = library.cachedRecentGames(added)
        if (cached != null) {
            fillRecent(menu, cached)
        } else {
            lifecycleScope.launch {
                val games = withContext(Dispatchers.IO) { library.recentGames(added) }
                fillRecent(menu, games)
            }
        }
        return menu
    }

    private fun fillRecent(menu: Screen.Menu, played: List<PlayedGame>) {
        menu.entries = played.mapNotNull { (typeId, game) ->
            val console = consoles.find(typeId) ?: return@mapNotNull null
            gameEntry(typeId, File(console.romsDir, game.fileName).absolutePath, game.title)
        }
        menu.emptyText = "No games played"
        if (screen === menu) selectOpeningRow(menu)
    }

    private fun openRecent() {
        screen = recentScreen()
    }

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
            description = "Gamepad button that opens the in-game menu.",
            value = options.menuButton.label,
            onSelect = {
                openChoice(
                    title = "Menu Button",
                    choices = { MenuButton.entries.map { it.label } },
                    current = { MenuButton.entries.indexOf(options.menuButton) },
                    pick = { options.menuButton = MenuButton.entries[it] },
                )
            },
        ),
        OptionEntry(
            label = "Consoles",
            description = "Add consoles to the home screen and change their settings.",
            onSelect = { screen = Screen.Consoles(parent = Screen.Options) },
        ),
        OptionEntry(
            label = "Permissions",
            description = "Home app, overlay and storage access.",
            value = "${grantedCount()}/$PERMISSION_COUNT",
            onSelect = { screen = Screen.Permissions(parent = Screen.Options) },
        ),
        OptionEntry(
            label = "Setup RetroArch",
            description = "RetroArch, its cores and shaders, and the recommended configuration.",
            onSelect = { screen = Screen.Setup(parent = Screen.Options) },
        ),
        OptionEntry(
            label = "Metadata",
            description = "Titles, details and box art for every game, from libretro's database.",
            onSelect = {
                // The numbers land a moment after the screen does: counting
                // them scans again every ROM folder changed since its last scan
                scraper.refreshStatsAsync(consoles.consoles)
                screen = Screen.Metadata
            },
        ),
    )

    // A opens a system's settings, adding it first if it is not on the home
    // screen yet: everything else a console needs has a default, so adding
    // one is choosing it, and there is no separate add form to keep in step
    // with the settings. Added or not, every system keeps its row, so the
    // catalogue has one stable order to scroll through; the mark tells which
    // are added.
    private fun consoleTypeEntries(): List<OptionEntry> = CONSOLE_TYPES.map { type ->
        val added = consoles.find(type.id) != null
        OptionEntry(
            label = type.name,
            checked = added,
            onSelect = {
                if (!added) {
                    consoles.save(
                        Console(
                            typeId = type.id,
                            retroarchPkg = ConsoleStore.DEFAULT_RETROARCH_PKG,
                            core = type.cores.first().file,
                            romsDir = "",
                        )
                    )
                }
                screen = Screen.ConsoleOptions(type.id, parent = screen)
            },
        )
    }

    // Every value here is read off the system or the console store, so the
    // screen needs no state of its own and reads the same on the first run and
    // on any later visit. Adding consoles is Options' own row, not a step here:
    // the same row twice would suggest two different things.
    private fun setupEntries(setup: Screen.Setup): List<OptionEntry> {
        val cores = requiredCores()
        val installed = retroArchInstalled()
        return listOf(
            OptionEntry(
                label = "RetroArch",
                description = retroArchBuilds().joinToString(" and ") { consoles.build(it).storeName } +
                    " from the Play Store.",
                value = if (installed) "Installed" else "Not installed",
                onSelect = { openStore() },
            ),
            OptionEntry(
                label = "Cores",
                description = "The cores the added consoles run on, installed from RetroArch.",
                value = when (cores.size) {
                    0 -> null
                    1 -> "1 core"
                    else -> "${cores.size} cores"
                },
                onSelect = { screen = Screen.Cores(parent = setup) },
            ),
            OptionEntry(
                label = "Shaders",
                description = "RetroArch's shader pack, downloaded from RetroArch.",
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
    // for what cannot be chosen, not for what is done
    private fun permissionEntries(): List<OptionEntry> = listOf(
        OptionEntry(
            label = "Home App",
            description = "Makes MiniLauncher the home app.",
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
            description = "Lets MiniLauncher read the ROM folders and write RetroArch's config.",
            value = if (system.storage) "Granted" else "Required",
            onSelect = { requestStoragePermission() },
        ),
    )

    // The builds the added consoles launch into - the default one while there
    // are none
    private fun retroArchBuilds(): List<String> =
        consoles.consoles.map { it.retroarchPkg }.distinct()
            .ifEmpty { listOf(ConsoleStore.DEFAULT_RETROARCH_PKG) }

    private fun grantedCount(): Int = listOf(system.homeApp, system.overlay, system.storage).count { it }

    private fun retroArchInstalled(): Boolean = retroArchBuilds().all { it in system.installedBuilds }

    // One row per core, not per console: consoles sharing a core (the Sega
    // systems on Genesis Plus GX) need it installed once
    private fun requiredCores(): List<Core> =
        consoles.consoles.mapNotNull { it.coreEntry }.distinctBy { it.file }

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
                value = consoles.build(console.retroarchPkg).abi,
                onSelect = {
                    openChoice(
                        title = "RetroArch",
                        choices = { consoles.builds.map { it.abi } },
                        current = { consoles.builds.indexOfFirst { it.pkg == consoles.find(consoleId)?.retroarchPkg } },
                        pick = { index -> update(consoleId) { it.copy(retroarchPkg = consoles.builds[index].pkg) } },
                    )
                },
            ),
            OptionEntry(
                label = "Core",
                description = "Emulator core RetroArch loads for this console.",
                value = console.core,
                onSelect = {
                    openChoice(
                        title = "Core",
                        choices = { type.cores.map { it.file } },
                        current = { type.cores.indexOfFirst { it.file == consoles.find(consoleId)?.core } },
                        pick = { index -> update(consoleId) { it.copy(core = type.cores[index].file) } },
                    )
                },
            ),
            OptionEntry(
                label = "ROM Folder",
                description = "Folder scanned for ${type.name} games.",
                // No list of folders to choose from: A hands the choice to the
                // system picker and the row only reports what came back
                value = console.romsDir.ifEmpty { "Not set" },
                onSelect = { pickRomsDir(consoleId) },
            ),
            OptionEntry(
                label = "Remove Console",
                description = "Drops ${type.name} from the home screen.",
                onSelect = { screen = Screen.RemoveConsole(consoleId, parent = screen) },
            ),
        )
    }

    // Re-read rather than close over the console the rows were built from: a
    // choice list outlives the rows that opened it, and a console captured
    // there would undo any change made since.
    private fun update(consoleId: String, change: (Console) -> Console) {
        val console = consoles.find(consoleId) ?: return
        consoles.save(change(console))
    }

    // Opened on the value in force; the rows it lists are the option's values,
    // which name themselves, so they carry no description
    private fun openChoice(title: String, choices: () -> List<String>, current: () -> Int, pick: (Int) -> Unit) {
        val choice = Screen.Choice(title, choices, current, pick, parent = screen)
        choice.selection.openOn(current())
        screen = choice
    }

    private fun choiceEntries(choice: Screen.Choice): List<OptionEntry> {
        val current = choice.current()
        return choice.choices().mapIndexed { index, label ->
            OptionEntry(
                label = label,
                checked = index == current,
                onSelect = {
                    choice.pick(index)
                    back()
                },
            )
        }
    }

    // The count is over the games a download can reach: one on a console
    // libretro has no data for never gets an entry, so it is left out of the
    // total and named in the description instead
    private fun metadataEntries(): List<OptionEntry> {
        val stats = scraper.stats
        val unscrapeable = stats.unscrapeable.let {
            when (it) {
                0 -> ""
                1 -> " Not counted: 1 game on a console libretro has no data for."
                else -> " Not counted: $it games on consoles libretro has no data for."
            }
        }
        return listOf(
            OptionEntry(
                label = "Download",
                description = "Downloads metadata and box art for the games that have none.$unscrapeable",
                value = "${stats.withMetadata}/${stats.games - stats.unscrapeable}",
                onSelect = { startDownload() },
            ),
            OptionEntry(
                label = "Reset",
                description = "Removes all metadata and box art.",
                onSelect = { screen = Screen.ResetMetadata(parent = Screen.Metadata) },
            ),
        )
    }

    private fun startDownload() {
        val download = Screen.MetadataDownload()
        val run = scraper.start(consoles.consoles)
        screen = download
        lifecycleScope.launch {
            run.join()
            // A run that failed stays up with its reason until B
            if (screen === download && scraper.error == null) screen = Screen.Metadata
        }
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
    }

    // Filled in the frame that opens it when the folder is unchanged since its
    // last scan (GameLibrary.kt); otherwise opened empty and filled once a
    // scan off the main thread comes back, since listing a large folder takes
    // about a second
    private fun gameListScreen(console: Console): Screen.Menu? {
        val type = console.type ?: return null
        val menu = Screen.Menu(
            title = type.name,
            entries = emptyList(),
            hints = listOf("B" to "BACK", "A" to "OPEN"),
            emptyText = "Scanning the ROM folder",
            consoleId = console.typeId,
            romsDir = console.romsDir,
        )
        val cached = library.cachedGames(console)
        if (cached != null) {
            fillGameList(menu, console, cached)
        } else {
            lifecycleScope.launch {
                val games = withContext(Dispatchers.IO) { library.games(console) }
                fillGameList(menu, console, games)
            }
        }
        return menu
    }

    private fun fillGameList(menu: Screen.Menu, console: Console, games: List<Game>) {
        menu.entries = games.map {
            gameEntry(console.typeId, File(console.romsDir, it.fileName).absolutePath, it.title)
        }
        menu.emptyText = "No games found\nSELECT for console settings"
        if (screen === menu) selectOpeningRow(menu)
    }

    private fun gameEntry(typeId: String, romPath: String, title: String): MenuEntry {
        val game = FrontGame(typeId, romPath)
        return MenuEntry(
            title,
            onSelected = { setFrontGame(game) },
            onX = { resumeFrontGame() },
            onSelect = { openGame(typeId, romPath) },
        )
    }

    private fun openGameList(console: Console) {
        screen = gameListScreen(console) ?: return
    }

    private fun openGame(typeId: String, romPath: String) {
        screen = Screen.Game(typeId, romPath, parent = screen)
    }

    private fun setFrontGame(game: FrontGame?) {
        frontGame = game
        refreshResumable()
    }

    // The console is looked up here rather than kept with the game: the core,
    // which the resume state is filed under, is a setting the user can change
    // from the list
    private fun refreshResumable() {
        val game = frontGame
        val core = game?.let { consoles.find(it.consoleId) }?.let(::coreName)
        frontGameResumable = core != null && SaveStates.resumeFile(core, game.romPath).isFile
    }

    private fun resumeFrontGame() {
        val game = frontGame ?: return
        if (frontGameResumable) launchGame(game.consoleId, game.romPath, resume = true)
    }

    @Composable
    private fun gameScreen(game: Screen.Game) {
        val rom = File(game.romPath)
        val entry = remember(game) { library.metadata(game.consoleId, rom.name) }
        val stats = remember(game, resumes) { library.playStats(game.consoleId, rom.name) }
        // Read on the Files tab's first showing rather than with the screen:
        // a set is a file read, and the swap is the frame to keep cheap
        val files = remember(game) { lazy { gameFiles(rom) } }
        GameScreen(
            tab = game.tab,
            title = entry?.displayTitle ?: rom.nameWithoutExtension,
            boxArt = library.boxArt(game.consoleId, rom.name).takeIf { entry != null },
            details = entry?.let {
                listOfNotNull(
                    listOfNotNull(it.region, it.year?.toString()).joinToString(" ").ifEmpty { null }?.let { null to it },
                    it.genre?.let { genre -> null to genre },
                    it.developer?.let { developer -> "Developer" to developer },
                    it.publisher?.let { publisher -> "Publisher" to publisher },
                )
            }.orEmpty() + listOfNotNull(playedSummary(stats.count, stats.playedMs)?.let { "Played" to it }),
            files = { files.value },
            resumable = frontGameResumable,
            scroll = game.scroll,
        )
    }

    /** The folder RetroArch files this console's states under (SaveStates.kt); null for a core the catalogue lacks. */
    private fun coreName(console: Console): String? = console.coreEntry?.name

    // [resume] starts the game where its last session ended (SaveStates.kt)
    // instead of from the beginning
    private fun launchGame(typeId: String, romPath: String, resume: Boolean = false) {
        val console = consoles.find(typeId) ?: return
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Grant overlay permission first", Toast.LENGTH_LONG).show()
            requestOverlayPermission()
            return
        }

        // The config lives in shared storage, so a revoked grant or a full
        // volume is a refused write, not a bug: reported like the setup's
        // Configuration step reports it rather than thrown on a key press
        try {
            RetroArchLaunch.writeConfig(options.menuButton, resume)
        } catch (e: IOException) {
            Toast.makeText(this, "Could not write the config: ${e.message}", Toast.LENGTH_LONG).show()
            return
        }

        // Taken back if RetroArch is never started - by a failed start, or by
        // another launch replacing this one before the service came up
        pendingPlay?.let(library::cancelPlay)
        val playId = library.startPlay(typeId, File(romPath).name)
        pendingPlay = playId

        // The overlay window and the trigger server go up in the service's
        // onCreate, so a connection to it is the signal that RetroArch may
        // start; the binding is dropped as soon as it has served that purpose,
        // and the started service carries on without it.
        val overlayIntent = Intent(this, OverlayService::class.java)
            .putExtra(OverlayService.EXTRA_ROM_PATH, romPath)
            .putExtra(OverlayService.EXTRA_CORE_NAME, coreName(console))
            .putExtra(OverlayService.EXTRA_MENU_BUTTON, options.menuButton.label)
        startForegroundService(overlayIntent)
        unbindOverlay()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                if (overlayConnection !== this) return
                unbindOverlay()
                pendingPlay = null
                RetroArchLaunch.start(this@MainActivity, console, romPath)?.let {
                    playId?.let(library::cancelPlay)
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
    // Below 11 the same reach is the legacy pair, asked for with the runtime
    // dialog instead (manifest).
    private fun requestStoragePermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            legacyStoragePermissions.launch(LEGACY_STORAGE_PERMISSIONS)
            return
        }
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

    private fun hasStoragePermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            LEGACY_STORAGE_PERMISSIONS.all {
                checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
            }
        }
}
