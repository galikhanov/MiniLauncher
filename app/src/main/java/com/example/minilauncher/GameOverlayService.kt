package com.example.minilauncher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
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
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/*
 * Foreground service holding the in-game overlay menu and the AI-service
 * trigger HTTP server. The overlay's window focus is what stops and resumes
 * the game - see doc/retroarch-overlay-launcher.md §6.4 for the model.
 */
class GameOverlayService : Service() {

    companion object {
        const val TAG = "GameOverlayService"
        const val ACTION_HIDE = "com.example.minilauncher.HIDE_OVERLAY"
        // Non-default port (RetroArch's default ai_service_url uses 4404) so a
        // stock RetroArch with the AI service enabled never hits our trigger
        const val AI_SERVICE_PORT = 53716
        var instance: GameOverlayService? = null
            private set
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var overlayLifecycleOwner: OverlayLifecycleOwner? = null
    private var params: WindowManager.LayoutParams? = null
    private var isShowing = false
    private var httpServer: AiServiceHttpServer? = null

    // Slot commands work while the overlay holds focus - they execute at
    // parse time in RetroArch's network poll, unlike the argument-less hotkey
    // commands, which are dropped in this state (doc §6.4)
    private val entries = listOf(
        MenuEntry("Resume") { hide() },
        MenuEntry("Save State (slot 1)") { NciClient.send("SAVE_STATE_SLOT 1") },
        MenuEntry("Load State (slot 1)") { NciClient.send("LOAD_STATE_SLOT 1") },
        MenuEntry("Close Game") { closeGame() },
    )

    override fun onCreate() {
        super.onCreate()
        instance = this
        createNotificationChannel()
        startForeground(1, buildNotification())
        ensureOverlayView()
        httpServer = AiServiceHttpServer(AI_SERVICE_PORT) { onAiServicePost() }
        try {
            httpServer?.start()
        } catch (e: Exception) {
            Log.e(TAG, "failed to start AI service HTTP server", e)
        }
        Log.d(TAG, "service created")
    }

    override fun onDestroy() {
        httpServer?.stop()
        httpServer = null
        hide()
        overlayLifecycleOwner?.destroy()
        overlayLifecycleOwner = null
        instance = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_HIDE -> hide()
            else -> {
                // started without action - keep running so the HTTP server is up before RetroArch
            }
        }
        return START_STICKY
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
        overlayView?.visibility = View.VISIBLE
        // Make focusable so D-pad/keys go to overlay and RetroArch loses focus
        params?.let { p ->
            p.flags = p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
            try {
                windowManager?.updateViewLayout(overlayView, p)
            } catch (e: Exception) {
                Log.e(TAG, "updateViewLayout show failed", e)
            }
        }
        // No requestFocus() here: nothing is focused until the first D-pad
        // press, same as the launcher screens (MenuList.kt)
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
    // exit that loses its window stalls until it is fronted again.
    private fun closeGame() {
        hide()
        NciClient.send("QUIT")
    }

    fun isOverlayShowing(): Boolean = isShowing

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
                    MenuScreen(
                        title = "MiniLauncher Overlay (Option A)",
                        entries = entries,
                        hints = listOf("B" to "BACK", "A" to "OKAY"),
                    )
                }
            }
        }

        // Window focusability is flipped in show()/hide(). Only B/BACK is
        // intercepted here (a service window has no activity back-dispatch,
        // so BackHandler cannot be used); everything else flows down to the
        // ComposeView, where focus navigation drives the menu (MenuList.kt).
        //
        // The root must stay NON-focusable: a focusable root fills the window
        // and would hold the view focus itself, and a D-pad focus search from
        // it finds no candidate below (the ComposeView occupies the same
        // rect), so focus could never reach the menu rows.
        val view = KeyInterceptingFrameLayout(this) { event ->
            when (event.keyCode) {
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) hide()
                    true // consume the UP too, so no one sees half a press
                }
                else -> false
            }
        }.apply {
            isFocusable = false
            isFocusableInTouchMode = false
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

    private fun buildNotification(): Notification {
        return Notification.Builder(this, "overlay")
            .setContentTitle("MiniLauncher overlay ready")
            .setContentText("AI Service hotkey opens the menu in RetroArch")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .build()
    }
}

// Root of the overlay window: every key the window receives passes through
// dispatchKeyEvent here first, before any child (or Compose focus) sees it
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
