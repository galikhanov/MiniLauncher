package com.example.minilauncher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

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
    private var params: WindowManager.LayoutParams? = null
    private var isShowing = false
    private var httpServer: AiServiceHttpServer? = null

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
        overlayView?.requestFocus()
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

    private fun closeGame() {
        hide()
        NciClient.send("QUIT")
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(launchIntent)
    }

    fun isOverlayShowing(): Boolean = isShowing

    private fun ensureOverlayView() {
        if (overlayView != null) return
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        val ctx = this
        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(0x88000000.toInt())
            isFocusable = true
            isFocusableInTouchMode = true
        }

        val title = TextView(ctx).apply {
            text = "MiniLauncher Overlay (Option A)"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 32)
        }

        val btnResume = Button(ctx).apply {
            text = "Resume"
            setOnClickListener { hide() }
        }
        val btnClose = Button(ctx).apply {
            text = "Close Game"
            setOnClickListener { closeGame() }
        }

        // Slot commands work while the overlay holds focus - they execute at
        // parse time in RetroArch's network poll, unlike the argument-less
        // hotkey commands, which are dropped in this state (doc §6.4)
        val btnSave = Button(ctx).apply {
            text = "Save State (slot 1)"
            setOnClickListener { NciClient.send("SAVE_STATE_SLOT 1") }
        }
        val btnLoad = Button(ctx).apply {
            text = "Load State (slot 1)"
            setOnClickListener { NciClient.send("LOAD_STATE_SLOT 1") }
        }

        val inner = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            setBackgroundColor(0xFF222222.toInt())
        }
        inner.addView(title)
        inner.addView(btnResume)
        inner.addView(btnSave)
        inner.addView(btnLoad)
        inner.addView(btnClose)

        container.addView(inner)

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

        overlayView = container
        overlayView?.visibility = View.GONE

        if (Settings.canDrawOverlays(this)) {
            try {
                windowManager?.addView(overlayView, params)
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
