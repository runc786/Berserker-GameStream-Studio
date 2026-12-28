package com.aruncharak.gamestream

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.projection.MediaProjectionManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.sources.audio.MicrophoneSource
import com.pedro.encoder.input.sources.video.NoVideoSource
import com.pedro.encoder.input.sources.video.ScreenSource
import com.pedro.library.generic.GenericStream
import com.pedro.library.util.BitrateAdapter

class StreamStudioService : Service(), ConnectChecker {

    private val binder = LocalBinder()
    private var genericStream: GenericStream? = null
    private var bitrateAdapter: BitrateAdapter? = null

    var isLive: Boolean = false
        private set
    var isMicMuted: Boolean = false
        private set
    var currentModeLabel: String = "Offline"
        private set
    var currentBitrateKbps: Int = 0
        private set

    var onStatusChanged: ((String) -> Unit)? = null
    var onMuteChanged: ((Boolean) -> Unit)? = null
    var onBitrateChanged: ((Int) -> Unit)? = null
    var onStreamEndedUnexpectedly: ((String) -> Unit)? = null

    companion object {
        private const val CHANNEL_SERVICE = "berserker_stream_service"
        private const val CHANNEL_ALERTS = "berserker_stream_alerts"
        private const val NOTIF_SERVICE_ID = 1001
        private const val NOTIF_ALERT_ID = 1002
        private const val MIN_VIDEO_BITRATE_BPS = 800_000 // 800 kbps floor to prevent freezing
    }

    inner class LocalBinder : Binder() {
        fun getService(): StreamStudioService = this@StreamStudioService
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        // Never call startForeground() here — Android 14+ crashes if permissions aren't granted yet
    }

    private fun initGenericStream() {
        if (genericStream == null) {
            genericStream = GenericStream(baseContext, this, NoVideoSource(), MicrophoneSource()).apply {
                getGlInterface().setForceRender(true, 15)
            }
        }
    }

    private fun setupAutoBitrate(maxBitrateBps: Int) {
        bitrateAdapter = BitrateAdapter { adaptedBitrate ->
            val clamped = adaptedBitrate.coerceIn(MIN_VIDEO_BITRATE_BPS, maxBitrateBps)
            genericStream?.setVideoBitrateOnFly(clamped)
            currentBitrateKbps = clamped / 1000
            onBitrateChanged?.invoke(currentBitrateKbps)
        }.apply {
            setMaxBitrate(maxBitrateBps)
        }
    }

    private fun startForegroundSafe(text: String, withMediaProjection: Boolean) {
        val notification = buildServiceNotification(text)
        val hasMicPerm = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
                var type = 0
                if (withMediaProjection) {
                    type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                }
                if (hasMicPerm) {
                    type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
                if (type != 0) {
                    startForeground(NOTIF_SERVICE_ID, notification, type)
                } else {
                    startForeground(NOTIF_SERVICE_ID, notification)
                }
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && withMediaProjection -> {
                startForeground(
                    NOTIF_SERVICE_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            }
            else -> {
                startForeground(NOTIF_SERVICE_ID, notification)
            }
        }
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
        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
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
        if (isLive) updateServiceNotification(status)
        onStatusChanged?.invoke(status)
        return isMicMuted
    }

    @Suppress("UNUSED_PARAMETER")
    fun startBroadcast(
        pcLocalStreamUrl: String,
        youtubeRtmpUrl: String,
        width: Int,
        height: Int,
        fps: Int,
        bitrateMbps: Int
    ) {
        initGenericStream()
        val stream = genericStream ?: return
        currentModeLabel = "PC RTSP"

        try {
            startForegroundSafe("Connecting [$currentModeLabel]...", withMediaProjection = false)

            if (stream.isStreaming) stream.stopStream()
            val maxBitrateBps = bitrateMbps * 1_000_000
            val prepared = stream.prepareVideo(
                width = width,
                height = height,
                bitrate = maxBitrateBps,
                fps = fps,
                rotation = 0
            ) && stream.prepareAudio(
                sampleRate = 44100,
                isStereo = true,
                bitrate = 128 * 1000
            )

            if (!prepared) {
                stopBroadcast("Encoder prepare failed")
                return
            }

            setupAutoBitrate(maxBitrateBps)
            isLive = true
            applyMuteState()
            onStatusChanged?.invoke("Connecting [$currentModeLabel]...")
            stream.startStream(youtubeRtmpUrl)
        } catch (e: Exception) {
            stopBroadcast("Start error: ${e.message}")
        }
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
        initGenericStream()
        val stream = genericStream ?: return
        currentModeLabel = "Phone Screen"

        try {
            startForegroundSafe("Connecting [$currentModeLabel]...", withMediaProjection = true)

            if (stream.isStreaming) stream.stopStream()

            val mpManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val mediaProjection = mpManager.getMediaProjection(resultCode, data)
            if (mediaProjection == null) {
                stopBroadcast("MediaProjection permission denied")
                return
            }

            val screenSource = ScreenSource(this, mediaProjection)
            stream.changeVideoSource(screenSource)

            val maxBitrateBps = bitrateMbps * 1_000_000
            val prepared = stream.prepareVideo(
                width = width,
                height = height,
                bitrate = maxBitrateBps,
                fps = fps,
                rotation = 0
            ) && stream.prepareAudio(
                sampleRate = 44100,
                isStereo = true,
                bitrate = 128 * 1000
            )

            if (!prepared) {
                stopBroadcast("Screen encoder prepare failed")
                return
            }

            setupAutoBitrate(maxBitrateBps)
            isLive = true
            applyMuteState()
            onStatusChanged?.invoke("Connecting [$currentModeLabel]...")
            stream.startStream(youtubeRtmpUrl)
        } catch (e: Exception) {
            stopBroadcast("Screen start error: ${e.message}")
        }
    }

    fun stopBroadcast(reason: String? = null) {
        try {
            if (genericStream?.isStreaming == true) {
                genericStream?.stopStream()
            }
        } catch (_: Exception) {
        }
        bitrateAdapter = null
        currentBitrateKbps = 0
        onBitrateChanged?.invoke(0)

        val wasLive = isLive
        isLive = false
        currentModeLabel = "Offline"
        val status = if (reason != null) "Offline ($reason)" else "Offline"
        stopForeground(STOP_FOREGROUND_REMOVE)
        onStatusChanged?.invoke(status)

        if (wasLive && reason != null) {
            sendDisconnectAlert(reason)
            onStreamEndedUnexpectedly?.invoke(reason)
        }
    }

    // --- ConnectChecker callbacks ---
    override fun onConnectionStarted(url: String) {
        onStatusChanged?.invoke("Connecting [$currentModeLabel]...")
    }

    override fun onConnectionSuccess() {
        isLive = true
        applyMuteState()
        val status = if (isMicMuted) "LIVE [$currentModeLabel] • MIC MUTED" else "LIVE [$currentModeLabel]"
        updateServiceNotification(status)
        onStatusChanged?.invoke(status)
    }

    override fun onConnectionFailed(reason: String) {
        stopBroadcast("Connection failed: $reason")
    }

    override fun onNewBitrate(bitrate: Long) {
        bitrateAdapter?.adaptBitrate(bitrate)
    }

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
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager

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
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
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

        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ALERT_ID, alert)
    }

    override fun onDestroy() {
        stopBroadcast()
        genericStream?.release()
        genericStream = null
        super.onDestroy()
    }
}