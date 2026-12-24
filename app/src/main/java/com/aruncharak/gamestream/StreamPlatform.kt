package com.aruncharak.gamestream

enum class StreamPlatform(
    val displayName: String,
    val defaultIngestUrl: String,
    val needsCustomServerUrl: Boolean = false
) {
    YOUTUBE("YouTube", ""),
    TWITCH("Twitch", "rtmp://aps30.contribute.live-video.net/app/"), // Mumbai; use ingest.global-contribute.live-video.net for global
    KICK("Kick", "", needsCustomServerUrl = true),
    FACEBOOK("Facebook", "rtmps://live-api-s.facebook.com:443/rtmp/"),
    CUSTOM("Custom RTMP", "", needsCustomServerUrl = true);

    fun buildIngestUrl(serverOverride: String, streamKey: String): String {
        val base = if (serverOverride.isNotBlank()) serverOverride.trim() else defaultIngestUrl
        val cleanBase = if (base.endsWith("/")) base else "$base/"
        return cleanBase + streamKey.trim()
    }
}