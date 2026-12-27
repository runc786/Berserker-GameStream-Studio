package com.aruncharak.gamestream

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.sources.audio.MicrophoneSource
import com.pedro.library.generic.GenericStream

class StreamStudioService : Service(), ConnectChecker {

    private val binder = LocalBinder()
    private var genericStream: GenericStream? = null

    var isLive: Boolean = false
        private set
    var isMicMuted: Boolean = false
        private set
    var currentModeLabel: String = "Offline"
        private set

    var onStatusChanged: ((String) -> Unit)? = null
    var onMuteChanged: ((Boolean) -> Unit)? = null
    var onStreamEndedUnexpectedly: ((String) -> Unit)? = null

    companion object {
        private const val CHANNEL_SERVICE = "berserker_stream_service"
        private const val CHANNEL_ALERTS = "berserker_stream_alerts"
        private const val NOTIF_SERVICE_ID = 1001
        private const val NOTIF_ALERT_ID = 1002
    }

    inner class LocalBinder : Binder() {
        fun getService(): StreamStudioService = this@StreamStudioService
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        startForeground(NOTIF_SERVICE_ID, buildServiceNotification("Ready to stream"))
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    private fun applyMuteState() {
        val micSource = genericStream?.audioSource as? MicrophoneSource
        if (isMicMuted) {
            micSource?.mute()
        } else {
            micSource?.unMute()
        }
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioManager.isMicrophoneMute = isMicMuted
    }

    fun reapplyMuteState() {
        applyMuteState()
    }

    fun toggleMute(): Boolean {
        isMicMuted = !isMicMuted
        applyMuteState()
        onMuteChanged?.invoke(isMicMuted)
        val status = when {
            isLive && isMicMuted -> "LIVE [$currentModeLabel] • MIC MUTED"
            isLive -> "LIVE [$currentModeLabel]"
            isMicMuted -> "Offline • MIC MUTED"
            else -> "Offline"
        }
        updateServiceNotification(status)
        onStatusChanged?.invoke(status)
        return isMicMuted
    }

    fun startBroadcast(
        pcLocalStreamUrl: String,
        youtubeRtmpUrl: String,
        width: Int,
        height: Int,
        fps: Int,
        bitrateMbps: Int
    ) {
        currentModeLabel = "PC RTSP"
        updateServiceNotification("Connecting [$currentModeLabel]...")
        onStatusChanged?.invoke("Connecting [$currentModeLabel]...")
        applyMuteState()
        // Keep your existing RootEncoder PC RTSP source setup here if customized
        genericStream?.startStream(youtubeRtmpUrl)
    }

    fun startScreenBroadcast(
        resultCode: Int,
        data: Intent,
        youtubeRtmpUrl: String,
        width: Int,
        height: Int,
        fps: Int,
        bitrateMbps: Int
    ) {
        currentModeLabel = "Phone Screen"
        updateServiceNotification("Connecting [$currentModeLabel]...")
        onStatusChanged?.invoke("Connecting [$currentModeLabel]...")
        applyMuteState()
        // Keep your existing RootEncoder MediaProjection source setup here if customized
        genericStream?.startStream(youtubeRtmpUrl)
    }

    fun stopBroadcast(reason: String? = null) {
        try {
            if (genericStream?.isStreaming == true) {
                genericStream?.stopStream()
            }
        } catch (_: Exception) {
        }
        val wasLive = isLive
        isLive = false
        currentModeLabel = "Offline"
        val status = if (reason != null) "Offline ($reason)" else "Offline"
        updateServiceNotification(status)
        onStatusChanged?.invoke(status)

        if (wasLive && reason != null) {
            sendDisconnectAlert(reason)
            onStreamEndedUnexpectedly?.invoke(reason)
        }
    }

    // --- ConnectChecker callbacks ---
    override fun onConnectionStarted(url: String) {
        onStatusChanged?.invoke("Connecting...")
    }

    override fun onConnectionSuccess() {
        isLive = true
        applyMuteState() // Re-enforce mute after encoder starts
        val status = if (isMicMuted) "LIVE [$currentModeLabel] • MIC MUTED" else "LIVE [$currentModeLabel]"
        updateServiceNotification(status)
        onStatusChanged?.invoke(status)
    }

    override fun onConnectionFailed(reason: String) {
        stopBroadcast("Connection failed: $reason")
    }

    override fun onNewBitrate(bitrate: Long) {}

    override fun onDisconnect() {
        if (isLive) {
            stopBroadcast("Stream disconnected")
        }
    }

    override fun onAuthError() {
        stopBroadcast("Stream key / auth error")
    }

    override fun onAuthSuccess() {}

    // --- Notifications ---
    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val serviceChannel = NotificationChannel(
                CHANNEL_SERVICE,
                "Berserker Studio Service",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(serviceChannel)

            val alertChannel = NotificationChannel(
                CHANNEL_ALERTS,
                "Stream Disconnect Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                enableVibration(true)
            }
            nm.createNotificationChannel(alertChannel)
        }
    }

    private fun buildServiceNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_SERVICE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Berserker Studio")
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }

    private fun updateServiceNotification(text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_SERVICE_ID, buildServiceNotification(text))
    }

    private fun sendDisconnectAlert(reason: String) {
        val openIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val alert = NotificationCompat.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Stream Ended Unexpectedly")
            .setContentText(reason)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ALERT_ID, alert)
    }

    override fun onDestroy() {
        stopBroadcast()
        super.onDestroy()
    }
}