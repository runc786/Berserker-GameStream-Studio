package com.aruncharak.gamestream

import android.content.Context

class AppPrefs(context: Context) {

    private val prefs = context.getSharedPreferences("berserker_studio_prefs", Context.MODE_PRIVATE)

    var selectedPlatformName: String
        get() = prefs.getString("selected_platform", StreamPlatform.TWITCH.name) ?: StreamPlatform.TWITCH.name
        set(value) = prefs.edit().putString("selected_platform", value).apply()

    var streamMode: String
        get() = prefs.getString("stream_mode", "PHONE_SCREEN") ?: "PHONE_SCREEN"
        set(value) = prefs.edit().putString("stream_mode", value).apply()

    var audioCaptureMode: String
        get() = prefs.getString("audio_capture_mode", AudioCaptureMode.MIX.name) ?: AudioCaptureMode.MIX.name
        set(value) = prefs.edit().putString("audio_capture_mode", value).apply()

    var streamTitle: String
        get() = prefs.getString("stream_title", "Rise of the Tomb Raider Live | PC 1080p")
            ?: "Rise of the Tomb Raider Live | PC 1080p"
        set(value) = prefs.edit().putString("stream_title", value).apply()

    var pcRtspUrl: String
        get() = prefs.getString("pc_rtsp_url", "rtsp://192.168.1.100:8554/live")
            ?: "rtsp://192.168.1.100:8554/live"
        set(value) = prefs.edit().putString("pc_rtsp_url", value).apply()

    var selectedRes: String
        get() = prefs.getString("selected_res", "1080p") ?: "1080p"
        set(value) = prefs.edit().putString("selected_res", value).apply()

    var selectedFps: Int
        get() = prefs.getInt("selected_fps", 60)
        set(value) = prefs.edit().putInt("selected_fps", value).apply()

    var selectedPrivacy: String
        get() = prefs.getString("selected_privacy", "unlisted") ?: "unlisted"
        set(value) = prefs.edit().putString("selected_privacy", value).apply()

    fun getStreamKey(platform: StreamPlatform): String {
        return prefs.getString("stream_key_${platform.name}", "") ?: ""
    }

    fun setStreamKey(platform: StreamPlatform, key: String) {
        prefs.edit().putString("stream_key_${platform.name}", key).apply()
    }

    fun getServerUrl(platform: StreamPlatform): String {
        return prefs.getString("server_url_${platform.name}", platform.defaultIngestUrl)
            ?: platform.defaultIngestUrl
    }

    fun setServerUrl(platform: StreamPlatform, url: String) {
        prefs.edit().putString("server_url_${platform.name}", url).apply()
    }
}