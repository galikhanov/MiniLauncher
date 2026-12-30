package com.galikhanov.minilauncher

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
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import java.util.concurrent.Executors

/*
 * The in-game overlay and the AI service trigger server, for as long as a game
 * runs. Showing the overlay takes window focus from RetroArch, which is what
 * pauses it; hiding it gives focus back, which resumes it (doc §6).
 */
class OverlayService : Service() {

    companion object {
        private const val TAG = "OverlayService"
        /** SaveStates.contentNames: the names the game's states may have. */
        const val EXTRA_CONTENT_NAMES = "content_names"
        const val EXTRA_TITLE = "title"
        /** Core.name: the folder RetroArch files the game's states under. */
        const val EXTRA_CORE_NAME = "core_name"
        private const val NOTIFICATION_ID = 1
        private const val CHANNEL_ID = "overlay"
        // Not RetroArch's default (4404), so a stock RetroArch with the AI
        // service enabled never opens our menu
        const val AI_SERVICE_PORT = 53716
        /** Sent by the launcher on its return, which no window event shows here (doc §6.4). */
        const val ACTION_LAUNCHER_RETURNED = "com.galikhanov.minilauncher.action.LAUNCHER_RETURNED"
        // Past the start of a RetroArch left right after its launch, which takes
        // its port about 0.6 s in (doc §6.5)
        private const val GAME_OVER_CHECK_MS = 2000L
    }

    private enum class SlotAction(val command: String) {
        Save("SAVE_STATE_SLOT"),
        Load("LOAD_STATE_SLOT"),
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager by lazy { getSystemService(WindowManager::class.java) }
    private val lifecycleOwner = OverlayLifecycleOwner()
    private val httpServer = AiServiceHttpServer(AI_SERVICE_PORT) { mainHandler.post(::show) }
    private val library by lazy { GameLibrary(LauncherDatabase.get(this), filesDir, contentResolver) }
    private lateinit var overlayView: View

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.START }

    // Screen off and on are delivered only to a receiver registered at run time,
    // and the service runs for the whole game (GameLibrary's play time)
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_LAUNCHER_RETURNED -> {
                    hide()
                    checkGameOver()
                }
                Intent.ACTION_SCREEN_OFF -> library.screenOff()
                Intent.ACTION_SCREEN_ON -> library.screenOn()
                Intent.ACTION_SHUTDOWN -> library.endPlays()
            }
        }
    }

    private var contentNames: List<String>? = null
    private var coreName: String? = null
    private var gameTitle by mutableStateOf<String?>(null)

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

    // Keyed by menu row
    private val slotActions = mapOf(1 to SlotAction.Save, 2 to SlotAction.Load)

    private val highlightedAction: SlotAction? get() = slotActions[selection.index]

    private val showing: Boolean get() = overlayView.isVisible

    private var lastStartId = 0
    // With the id, a launch that has not reached onStartCommand yet keeps the service
    private val stopIfGameOver = Runnable { if (!NciClient.retroArchRunning()) stopSelf(lastStartId) }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Overlay Service", NotificationManager.IMPORTANCE_LOW)
        )
        startForeground(
            NOTIFICATION_ID,
            Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("In-game menu ready")
                .setContentText("Press the menu button to open it")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .build(),
        )
        lifecycleOwner.start()
        overlayView = createOverlayView()
        try {
            windowManager.addView(overlayView, params)
        } catch (e: Exception) {
            Log.e(TAG, "addView failed", e)
        }
        try {
            httpServer.start()
        } catch (e: Exception) {
            Log.e(TAG, "failed to start AI service HTTP server", e)
        }
        ContextCompat.registerReceiver(
            this,
            receiver,
            IntentFilter().apply {
                addAction(ACTION_LAUNCHER_RETURNED)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SHUTDOWN)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        httpServer.stop()
        unregisterReceiver(receiver)
        thumbnailLoader.shutdownNow()
        // A service stopped while the process lives on would otherwise leave the
        // window attached, and the next launch would add a second
        try {
            windowManager.removeViewImmediate(overlayView)
        } catch (e: Exception) {
            Log.e(TAG, "removeView failed", e)
        }
        lifecycleOwner.destroy()
        super.onDestroy()
    }

    // Bound only as a readiness signal (MainActivity.launchGame)
    override fun onBind(intent: Intent?): IBinder = Binder()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        // Left over from the last game: this one's RetroArch has yet to start
        mainHandler.removeCallbacks(stopIfGameOver)
        intent?.getStringArrayExtra(EXTRA_CONTENT_NAMES)?.let {
            contentNames = it.toList()
            coreName = intent.getStringExtra(EXTRA_CORE_NAME)
            gameTitle = intent.getStringExtra(EXTRA_TITLE)
            selectedSlot = 0
        }
        // Redelivered rather than sticky: the game outlives the launcher's
        // process, and a service restarted without its extras would not know
        // the game's title or where its slot files are
        return START_REDELIVER_INTENT
    }

    private fun show() {
        if (showing) return
        // Opens on Continue, as MinUI reopens on Resume
        selection.moveTo(0, menuEntries.size)
        readSlots()
        setShown(true)
    }

    private fun hide() {
        if (showing) setShown(false)
    }

    private fun setShown(shown: Boolean) {
        overlayView.isVisible = shown
        // Focusable while shown: RetroArch losing window focus is what pauses it (doc §6.3)
        params.flags = if (shown) {
            params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        } else {
            params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        try {
            windowManager.updateViewLayout(overlayView, params)
        } catch (e: Exception) {
            Log.e(TAG, "updateViewLayout failed", e)
        }
    }

    // MENU_TOGGLE is honoured while RetroArch is idle (doc §7.2)
    private fun openRetroArchMenu() {
        hide()
        NciClient.send("MENU_TOGGLE")
    }

    // The argument-taking slot commands are the kind RetroArch runs while idle
    // (doc §7.1). Hidden at once: for a load that is what resumes the game, and
    // a save lands a frame or more later, so a panel left up would show the
    // slot empty.
    private fun runSlotAction(action: SlotAction) {
        if (action == SlotAction.Load && !takenSlots[selectedSlot]) return
        NciClient.send("${action.command} ${SaveStates.SLOT_BASE + selectedSlot}")
        hide()
    }

    // QUIT alone: RetroArch's exit brings the launcher back by itself. Fronting
    // the launcher here would cover RetroArch before the command is processed,
    // and an exit that loses its window stalls until it is fronted again.
    private fun closeGame() {
        hide()
        NciClient.send("QUIT")
        checkGameOver()
    }

    // The launcher's return looks the same after Home, with the game still
    // loaded and its menu still needed, as after the game was closed
    private fun checkGameOver() {
        mainHandler.removeCallbacks(stopIfGameOver)
        mainHandler.postDelayed(stopIfGameOver, GAME_OVER_CHECK_MS)
    }

    private fun readSlots() {
        val content = contentNames
        val core = coreName
        val storage = RetroArchStorage.find(this)
        val read = ++slotsRead
        // One listing rather than a lookup per slot: each is a query to the storage provider
        val names = if (content != null && core != null && storage != null) {
            storage.childNames(SaveStates.coreDir(storage, core))
        } else {
            emptySet()
        }
        val files = List(SaveStates.SLOT_COUNT) { slot -> SaveStates.slotFile(names, content.orEmpty(), slot) }
        val taken = files.map { it != null }
        takenSlots = taken
        slotImages = List(SaveStates.SLOT_COUNT) { null }
        if (content == null || core == null || storage == null) return
        val maxWidth = (MenuDimens.SlotPanelMaxWidth.value * resources.displayMetrics.density).toInt()
        thumbnailLoader.execute {
            val images = files.map { file ->
                // Written by savestate_thumbnail_enable; absent for a state saved before it was set
                file?.let { SaveStates.loadThumbnail(storage, "${SaveStates.coreDir(storage, core)}/$it.png", maxWidth) }
            }
            mainHandler.post { if (read == slotsRead) slotImages = images }
        }
    }

    // A slot with no picture takes the shape of another slot's, so the box holds
    // still while stepping across them
    private fun slotAspect(): Float {
        val image = slotImages[selectedSlot] ?: slotImages.firstNotNullOfOrNull { it }
        return if (image != null) image.width.toFloat() / image.height else SlotPreviewAspect
    }

    // B is taken on the down like the launcher's, and here because a service
    // window has no back dispatcher
    private fun onKey(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        val pressed = down && event.repeatCount == 0
        when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                if (pressed) hide()
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val walk = if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1
                if (down) selection.step(walk, menuEntries.size)
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (down && highlightedAction != null) {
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

    private val pressButton: (Int) -> Unit = { onKey(KeyEvent(KeyEvent.ACTION_DOWN, it)) }

    private fun createOverlayView(): View {
        val composeView = ComposeView(this).apply {
            setContent {
                CompositionLocalProvider(LocalButtonPress provides pressButton) {
                    OverlayScreen(
                        title = gameTitle ?: "MiniLauncher",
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
        return KeyInterceptingFrameLayout(this, ::onKey).apply {
            // On the root, which show and hide toggle: anywhere below, the dim
            // would linger over the running game
            setBackgroundColor(MenuColors.Scrim.toArgb())
            // Compose resolves the window recomposer's lifecycle from the root
            // view, not the ComposeView
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            addView(
                composeView,
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
            )
            isVisible = false
        }
    }
}

// The overlay window's root, so every key reaches onKey before any child (doc §6.2)
private class KeyInterceptingFrameLayout(
    context: Context,
    private val onKey: (KeyEvent) -> Boolean,
) : FrameLayout(context) {
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        onKey(event) || super.dispatchKeyEvent(event)
}

// A ComposeView outside an activity needs the view-tree owners an activity
// would provide; without them its recomposer never starts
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
