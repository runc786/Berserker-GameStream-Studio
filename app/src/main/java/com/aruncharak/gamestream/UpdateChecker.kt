package com.aruncharak.gamestream

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

object UpdateChecker {

    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/runc786/Berserker-GameStream-Studio/releases/latest"
    private const val RELEASES_PAGE_URL =
        "https://github.com/runc786/Berserker-GameStream-Studio/releases/latest"

    private val client = OkHttpClient()

    data class UpdateResult(
        val isUpdateAvailable: Boolean,
        val latestVersion: String,
        val releaseUrl: String,
        val message: String
    )

    suspend fun checkForUpdate(currentVersion: String): UpdateResult = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(LATEST_RELEASE_API)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "BerserkerStudio-Android")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext UpdateResult(
                        isUpdateAvailable = false,
                        latestVersion = currentVersion,
                        releaseUrl = RELEASES_PAGE_URL,
                        message = "Update check failed (HTTP ${response.code})"
                    )
                }

                val json = JSONObject(body)
                val tagName = json.optString("tag_name", "").trim()
                val htmlUrl = json.optString("html_url", RELEASES_PAGE_URL)

                val cleanLatest = tagName.removePrefix("v").removePrefix("V")
                val cleanCurrent = currentVersion.removePrefix("v").removePrefix("V")

                val hasUpdate = isNewerVersion(cleanLatest, cleanCurrent)
                val msg = if (hasUpdate) {
                    "New version available: v$cleanLatest (Installed: v$cleanCurrent)"
                } else {
                    "You are on the latest version (v$cleanCurrent)"
                }

                UpdateResult(
                    isUpdateAvailable = hasUpdate,
                    latestVersion = cleanLatest,
                    releaseUrl = htmlUrl,
                    message = msg
                )
            }
        } catch (e: Exception) {
            UpdateResult(
                isUpdateAvailable = false,
                latestVersion = currentVersion,
                releaseUrl = RELEASES_PAGE_URL,
                message = "Could not check updates: ${e.message}"
            )
        }
    }

    private fun isNewerVersion(latest: String, current: String): Boolean {
        if (latest.isBlank()) return false
        val latestParts = latest.split(".").map { it.toIntOrNull() ?: 0 }
        val currentParts = current.split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(latestParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val l = latestParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (l > c) return true
            if (l < c) return false
        }
        return false
    }
}