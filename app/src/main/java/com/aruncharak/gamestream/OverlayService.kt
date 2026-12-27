package com.aruncharak.gamestream

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

class OverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private var rootView: LinearLayout? = null
    private var rootBackground: GradientDrawable? = null
    private var livePillView: TextView? = null
    private var menuRow: LinearLayout? = null
    private var micBtn: TextView? = null
    private var camBtn: TextView? = null
    private var params: WindowManager.LayoutParams? = null

    private var studioService: StreamStudioService? = null
    private var isBound = false
    private var isMenuExpanded = false
    private var isCamOn = false
    private val mainHandler = Handler(Looper.getMainLooper())

    companion object {
        const val ACTION_TOGGLE_CAM = "com.aruncharak.gamestream.TOGGLE_CAM"
        const val ACTION_FLIP_CAM = "com.aruncharak.gamestream.FLIP_CAM"
        const val ACTION_STOP_STREAM = "com.aruncharak.gamestream.STOP_STREAM"
        const val ACTION_OVERLAY_CLOSED = "com.aruncharak.gamestream.OVERLAY_CLOSED"
    }

    private val syncRunnable = object : Runnable {
        override fun run() {
            updateStatusUi()
            mainHandler.postDelayed(this, 1000)
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as StreamStudioService.LocalBinder
            studioService = binder.getService()
            isBound = true
            updateStatusUi()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            studioService = null
            isBound = false
            updateStatusUi()
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        bindService(Intent(this, StreamStudioService::class.java), connection, Context.BIND_AUTO_CREATE)

        val bg = GradientDrawable().apply {
            setColor(Color.parseColor("#DD14181F"))
            cornerRadius = 36f
            setStroke(3, Color.parseColor("#FFFFB74D"))
        }
        rootBackground = bg

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 14, 24, 14)
            background = bg
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val livePill = TextView(this).apply {
            text = "● OFFLINE  ▾"
            setTextColor(Color.parseColor("#FFFFB74D"))
            textSize = 14f
        }
        livePillView = livePill

        val closeBtn = TextView(this).apply {
            text = "   ✕"
            setTextColor(Color.WHITE)
            textSize = 14f
            setOnClickListener { stopSelf() }
        }

        headerRow.addView(livePill)
        headerRow.addView(closeBtn)

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setPadding(0, 14, 0, 4)
        }

        val muteButton = makeActionButton("Mute") {
            studioService?.toggleMute()
            updateStatusUi()
        }
        micBtn = muteButton

        val camButton = makeActionButton("Cam") {
            isCamOn = !isCamOn
            camBtn?.text = if (isCamOn) "Cam Off" else "Cam"
            sendBroadcast(Intent(ACTION_TOGGLE_CAM).setPackage(packageName))
        }
        camBtn = camButton

        val flipButton = makeActionButton("Flip") {
            sendBroadcast(Intent(ACTION_FLIP_CAM).setPackage(packageName))
        }

        val stopButton = makeActionButton("End", Color.parseColor("#FFFF5252")) {
            studioService?.stopBroadcast()
            sendBroadcast(Intent(ACTION_STOP_STREAM).setPackage(packageName))
            updateStatusUi()
        }

        controls.addView(muteButton)
        controls.addView(camButton)
        controls.addView(flipButton)
        controls.addView(stopButton)

        root.addView(headerRow)
        root.addView(controls)
        menuRow = controls

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 180
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        livePill.setOnTouchListener { _, event ->
            val p = params ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = p.x
                    initialY = p.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    p.x = initialX + dx
                    p.y = initialY + dy
                    windowManager.updateViewLayout(rootView, p)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        isMenuExpanded = !isMenuExpanded
                        menuRow?.visibility = if (isMenuExpanded) View.VISIBLE else View.GONE
                        updateStatusUi()
                    }
                    true
                }
                else -> false
            }
        }

        rootView = root
        windowManager.addView(rootView, params)
        mainHandler.post(syncRunnable)
    }

    private fun updateStatusUi() {
        val live = studioService?.isLive == true
        val muted = studioService?.isMicMuted == true
        val arrow = if (isMenuExpanded) "▴" else "▾"
        val color = if (live) Color.parseColor("#FF4CAF50") else Color.parseColor("#FFFFB74D")

        livePillView?.text = if (live) "● LIVE  $arrow" else "● OFFLINE  $arrow"
        livePillView?.setTextColor(color)
        rootBackground?.setStroke(3, color)

        micBtn?.text = if (muted) "Unmute" else "Mute"
        micBtn?.setTextColor(if (muted) Color.parseColor("#FFFFB74D") else Color.WHITE)
    }

    private fun makeActionButton(
        label: String,
        textColor: Int = Color.WHITE,
        onClick: () -> Unit
    ): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(textColor)
            textSize = 13f
            setPadding(18, 10, 18, 10)
            setOnClickListener { onClick() }
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(syncRunnable)
        if (isBound) {
            unbindService(connection)
            isBound = false
        }
        rootView?.let { windowManager.removeView(it) }
        rootView = null
        sendBroadcast(Intent(ACTION_OVERLAY_CLOSED).setPackage(packageName))
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}