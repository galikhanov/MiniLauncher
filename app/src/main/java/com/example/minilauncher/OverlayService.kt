package com.example.minilauncher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import java.io.File
import java.util.concurrent.Executors

/*
 * Foreground service holding the in-game overlay menu and the AI-service
 * trigger HTTP server. The overlay's window focus is what stops and resumes
 * the game - see doc/retroarch-overlay-launcher.md §6 for the model.
 */
class OverlayService : Service() {

    companion object {
        const val TAG = "OverlayService"
        /** The ROM being launched and the core running it (Core.name): the overlay's title and its slot files. */
        const val EXTRA_ROM_PATH = "rom_path"
        const val EXTRA_CORE_NAME = "core_name"
        /** The label of the button the launch bound to the menu (MenuButton.label), for the notification. */
        const val EXTRA_MENU_BUTTON = "menu_button"
        private const val NOTIFICATION_ID = 1
        // Non-default port (RetroArch's default ai_service_url uses 4404) so a
        // stock RetroArch with the AI service enabled never hits our trigger
        const val AI_SERVICE_PORT = 53716
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var overlayLifecycleOwner: OverlayLifecycleOwner? = null
    private var params: WindowManager.LayoutParams? = null
    private var isShowing = false
    private var httpServer: AiServiceHttpServer? = null
    private val library by lazy { GameLibrary(LauncherDatabase.get(this), filesDir) }

    // The screen's half of a play's time (GameLibrary.startPlay): a play is
    // timed from launch to the launcher's return, less the time the screen was
    // off. Here because the service runs for the whole game, and these
    // broadcasts reach only a receiver registered at run time. Every write
    // goes to the play still open in the database, so nothing is held here
    // that a killed process could lose.
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> library.screenOff()
                Intent.ACTION_SCREEN_ON -> library.screenOn()
                Intent.ACTION_SHUTDOWN -> library.endPlays()
            }
        }
    }
    // Snapshot state: the service outlives a launch, and the title is read
    // in composition
    private var romPath by mutableStateOf<String?>(null)
    private var coreName: String? = null

    private enum class SlotAction(val command: String) {
        Save("SAVE_STATE_SLOT"),
        Load("LOAD_STATE_SLOT"),
    }

    // The slot panel (SlotPicker.kt) follows the highlight, as in MinUI: it is
    // beside the menu whenever Save or Load is the highlighted row, left/right
    // pick the slot, and A on the row is the confirm. The slot is kept across
    // opens, so the next save or load offers the one used last.
    private val selection = Selection()
    private var selectedSlot by mutableIntStateOf(0)
    private var takenSlots by mutableStateOf(List(SaveStates.SLOT_COUNT) { false })
    private var slotImages by mutableStateOf(List<ImageBitmap?>(SaveStates.SLOT_COUNT) { null })
    private val thumbnailLoader = Executors.newSingleThreadExecutor()
    private var slotsRead = 0

    private val menuEntries = listOf(
        MenuEntry("Continue") { hide() },
        MenuEntry("Save") { runSlotAction(SlotAction.Save) },
        MenuEntry("Load") { runSlotAction(SlotAction.Load) },
        MenuEntry("Settings") { openRetroArchMenu() },
        MenuEntry("Quit") { closeGame() },
    )

    // Which rows the slot panel belongs to, by position in the menu above: the
    // panel is up while the highlight is on one of them, and it is that row's
    // command the slot is stepped for. Derived from the highlight rather than
    // reported by the rows, so there is one answer and no order to get wrong.
    private val slotActions = mapOf(1 to SlotAction.Save, 2 to SlotAction.Load)

    private val highlightedAction: SlotAction? get() = slotActions[selection.index]

    // The door into RetroArch's own menu, for the settings the launcher has
    // none of (doc §7.2). MENU_TOGGLE is honoured while RetroArch is idle -
    // the menu toggle check sits before the idle early-out, like the quit
    // check (doc §7.1) - so no wait for the focus regain is needed. Hidden
    // first all the same, so every leaving action starts the same way.
    private fun openRetroArchMenu() {
        hide()
        NciClient.send("MENU_TOGGLE")
    }

    // Slot commands are the argument-taking form, the kind RetroArch executes
    // while the overlay holds focus (doc §7.1). The overlay hides in the same
    // step: for Load that is what resumes the game, and for Save it keeps a
    // stale panel off screen - RetroArch runs the save as a task and the file
    // lands a frame or more after the command, so a panel that stayed up would
    // still show the slot as empty.
    private fun runSlotAction(action: SlotAction) {
        if (action == SlotAction.Load && !takenSlots[selectedSlot]) return
        NciClient.send("${action.command} ${SaveStates.SLOT_BASE + selectedSlot}")
        hide()
    }

    // Which slots are taken is read off the file system once per open. The
    // pictures follow from a worker thread - decoding eight files is not for
    // the frame that shows the menu - and a batch still in flight when the
    // overlay is next opened is dropped.
    private fun readSlots() {
        val rom = romPath
        val core = coreName
        val read = ++slotsRead
        val taken = List(SaveStates.SLOT_COUNT) { slot ->
            rom != null && core != null && SaveStates.slotFile(core, rom, slot).exists()
        }
        takenSlots = taken
        slotImages = List(SaveStates.SLOT_COUNT) { null }
        if (rom == null || core == null) return
        val maxWidth = (MenuDimens.SlotPanelMaxWidth.value * resources.displayMetrics.density).toInt()
        thumbnailLoader.execute {
            val images = List(SaveStates.SLOT_COUNT) { slot ->
                if (taken[slot]) SaveStates.loadThumbnail(SaveStates.thumbnailFile(core, rom, slot), maxWidth)
                else null
            }
            mainHandler.post { if (read == slotsRead) slotImages = images }
        }
    }

    // The shape of the selected slot's picture; without one, that of any
    // picture the game has, since one core's frames share it - a core that
    // switches resolution mid-game is the exception, and then the box
    // follows the slot it is on
    private fun slotAspect(): Float {
        val image = slotImages[selectedSlot] ?: slotImages.firstNotNullOfOrNull { it }
        return if (image != null) image.width.toFloat() / image.height else SlotPreviewAspect
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification(menuButton = null))
        ensureOverlayView()
        httpServer = AiServiceHttpServer(AI_SERVICE_PORT) { onAiServicePost() }
        try {
            httpServer?.start()
        } catch (e: Exception) {
            Log.e(TAG, "failed to start AI service HTTP server", e)
        }
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SHUTDOWN)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        Log.d(TAG, "service created")
    }

    override fun onDestroy() {
        httpServer?.stop()
        httpServer = null
        unregisterReceiver(screenReceiver)
        thumbnailLoader.shutdownNow()
        hide()
        // The window outlives the service otherwise - a service stopped while
        // the process lives on (the system's foreground-service task manager)
        // would leave it attached, and the next launch would add a second
        overlayView?.let { view ->
            try {
                windowManager?.removeViewImmediate(view)
            } catch (e: Exception) {
                Log.e(TAG, "removeView failed", e)
            }
        }
        overlayView = null
        params = null
        overlayLifecycleOwner?.destroy()
        overlayLifecycleOwner = null
        super.onDestroy()
    }

    // Bound as a readiness signal alone (MainActivity.launchGame): the window
    // and the HTTP server are up once onCreate has run, and the binder carries
    // nothing
    override fun onBind(intent: Intent?): IBinder = Binder()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // A launch: keep running so the HTTP server is up before RetroArch,
        // and note which game the overlay is for
        intent?.getStringExtra(EXTRA_ROM_PATH)?.let {
            romPath = it
            coreName = intent.getStringExtra(EXTRA_CORE_NAME)
            selectedSlot = 0
            // From the launch rather than the options store: the running game
            // keeps the button its config was written with
            getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID, buildNotification(intent.getStringExtra(EXTRA_MENU_BUTTON)))
        }
        // Redelivered rather than sticky: the game outlives the launcher
        // process, and a service restarted without its extras would know
        // neither the title to show nor where the slot files are
        return START_REDELIVER_INTENT
    }

    // Called from the HTTP server thread when RetroArch's AI service POSTs
    private fun onAiServicePost() {
        mainHandler.post {
            if (isShowing)
                Log.w(TAG, "AI service POST while overlay already showing - ignoring")
            else
                show()
        }
    }

    fun show() {
        if (isShowing) return
        if (!Settings.canDrawOverlays(this)) {
            Log.w(TAG, "canDrawOverlays false, cannot show")
            return
        }
        ensureOverlayView()
        isShowing = true
        // Opens on the first row, as MinUI reopens on Resume
        selection.moveTo(0, menuEntries.size) { true }
        readSlots()
        overlayView?.visibility = View.VISIBLE
        // Window-focusable, so the window takes the keys and RetroArch loses
        // window focus - which is what pauses it (doc §6.3)
        params?.let { p ->
            p.flags = p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
            try {
                windowManager?.updateViewLayout(overlayView, p)
            } catch (e: Exception) {
                Log.e(TAG, "updateViewLayout show failed", e)
            }
        }
        Log.d(TAG, "overlay shown (focusable)")
    }

    fun hide() {
        if (!isShowing && overlayView?.visibility != View.VISIBLE) return
        isShowing = false
        overlayView?.visibility = View.GONE
        // Relinquish focus - Android returns it to the next focusable window (RetroArch)
        params?.let { p ->
            p.flags = p.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            try {
                if (overlayView?.windowToken != null || overlayView?.parent != null) {
                    windowManager?.updateViewLayout(overlayView, p)
                }
            } catch (e: Exception) {
                Log.e(TAG, "updateViewLayout hide failed", e)
            }
        }
        Log.d(TAG, "overlay hidden")
    }

    // QUIT and nothing more: RetroArch runs in its own task, so its exit
    // returns the launcher to the front by itself. Bringing the launcher up
    // here would cover RetroArch before the command is processed, and an
    // exit that loses its window stalls until it is fronted again. The
    // resume state is RetroArch's own auto-save on the way out (doc §7.1).
    private fun closeGame() {
        hide()
        NciClient.send("QUIT")
    }

    // Every key the window gets, before the ComposeView sees it - and the only
    // reader of one, since nothing in the overlay's composition is focusable
    // (MenuList.kt). B/BACK is taken here rather than through a BackHandler (a
    // service window has no activity back-dispatch), on the down like the
    // launcher's B and for the same latency reason. Up and down walk the menu,
    // left and right step the slot while the highlight is on Save or Load, and
    // A runs the highlighted row.
    private fun onKey(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        val pressed = down && event.repeatCount == 0
        when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                if (pressed) hide()
                return true // consume the UP too, so no one sees half a press
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val walk = if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1
                if (down) selection.step(walk, menuEntries.size) { true }
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (highlightedAction == null) return true
                if (down) {
                    val step = if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                    selectedSlot = (selectedSlot + step).coerceIn(0, SaveStates.SLOT_COUNT - 1)
                }
                return true
            }
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER -> {
                if (pressed) menuEntries[selection.index].onSelect()
                return true
            }
        }
        return false
    }

    private fun ensureOverlayView() {
        if (overlayView != null) return
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        // A ComposeView hosted outside an Activity needs the view-tree owners
        // an Activity's decor view would normally provide - without them its
        // recomposer never starts
        val owner = OverlayLifecycleOwner().apply { start() }
        overlayLifecycleOwner = owner

        val composeView = ComposeView(this).apply {
            setContent {
                CompositionLocalProvider(
                    LocalMenuRowHeight provides remember { MenuRowHeight() }
                ) {
                    OverlayScreen(
                        title = romPath?.let { File(it).nameWithoutExtension } ?: "MiniLauncher",
                        entries = menuEntries,
                        selection = selection,
                        slots = if (highlightedAction == null) null else SlotPanel(
                            taken = takenSlots[selectedSlot],
                            image = slotImages[selectedSlot],
                            aspect = slotAspect(),
                            selected = selectedSlot,
                        ),
                    )
                }
            }
        }

        // Window focusability is flipped in show()/hide(). Every key the
        // window gets reaches onKey() through this root before any child.
        val view = KeyInterceptingFrameLayout(this, ::onKey).apply {
            // The dim over the game must stay on this root: show()/hide()
            // toggle THIS view's visibility, so the dim disappears with the
            // menu. Anywhere below, it would linger over the running game.
            setBackgroundColor(MenuColors.Scrim.toArgb())
            // Owners must sit on the window's ROOT view: Compose resolves the
            // window recomposer's lifecycle from the root, not the ComposeView
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            addView(
                composeView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                )
            )
        }

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        overlayView = view
        view.visibility = View.GONE

        if (Settings.canDrawOverlays(this)) {
            try {
                windowManager?.addView(view, params)
            } catch (e: Exception) {
                Log.e(TAG, "addView failed", e)
            }
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            "overlay",
            "Overlay Service",
            NotificationManager.IMPORTANCE_LOW
        )
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(channel)
    }

    // [menuButton] is null only for the moment between onCreate and the
    // launch's onStartCommand, which names it
    private fun buildNotification(menuButton: String?): Notification {
        return Notification.Builder(this, "overlay")
            .setContentTitle("In-game menu ready")
            .setContentText(if (menuButton != null) "Press $menuButton to open it" else "Press the menu button to open it")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .build()
    }
}

// Root of the overlay window: every key the window receives passes through
// dispatchKeyEvent here first, before any child sees it
private class KeyInterceptingFrameLayout(
    context: Context,
    private val onKey: (KeyEvent) -> Boolean,
) : FrameLayout(context) {
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        onKey(event) || super.dispatchKeyEvent(event)
}

// Minimal owners for the overlay window's view tree: Compose requires a
// lifecycle and a saved-state registry, which a Service does not provide
private class OverlayLifecycleOwner : SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle
        get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry

    fun start() {
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun destroy() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
    }
}
