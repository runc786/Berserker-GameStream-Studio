package com.aruncharak.gamestream

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.time.Instant

class YouTubeLiveApi(private val accessToken: String) {

    private val client = OkHttpClient()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    data class LiveStreamResult(
        val broadcastId: String,
        val rtmpsIngestUrl: String,
        val streamKey: String
    )

    suspend fun getChannelName(): String? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://www.googleapis.com/youtube/v3/channels?part=snippet&mine=true")
            .addHeader("Authorization", "Bearer $accessToken")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) return@withContext null
            val items = JSONObject(text).optJSONArray("items") ?: return@withContext null
            if (items.length() == 0) return@withContext null
            items.getJSONObject(0).getJSONObject("snippet").optString("title")
        }
    }

    suspend fun createAndBindBroadcast(
        title: String,
        description: String,
        privacyStatus: String = "unlisted",
        resolution: String = "1080p",
        frameRate: String = "60fps"
    ): LiveStreamResult = withContext(Dispatchers.IO) {

        val broadcastBody = JSONObject().apply {
            put("snippet", JSONObject().apply {
                put("title", title.trim())
                put("description", description)
                put("scheduledStartTime", Instant.now().plusSeconds(15).toString())
            })
            put("status", JSONObject().apply {
                put("privacyStatus", privacyStatus)
                put("selfDeclaredMadeForKids", false)
            })
            put("contentDetails", JSONObject().apply {
                put("enableAutoStart", true)
                put("enableAutoStop", true)
                put("enableDvr", true)
            })
        }

        val broadcastRes = postJson(
            "https://www.googleapis.com/youtube/v3/liveBroadcasts?part=snippet,status,contentDetails",
            broadcastBody
        )
        val broadcastId = broadcastRes.getString("id")

        val streamBody = JSONObject().apply {
            put("snippet", JSONObject().apply {
                put("title", "Berserker Stream - ${title.trim()}")
            })
            put("cdn", JSONObject().apply {
                put("frameRate", frameRate)
                put("ingestionType", "rtmp")
                put("resolution", resolution)
            })
        }

        val streamRes = postJson(
            "https://www.googleapis.com/youtube/v3/liveStreams?part=snippet,cdn",
            streamBody
        )
        val streamId = streamRes.getString("id")
        val ingestion = streamRes.getJSONObject("cdn").getJSONObject("ingestionInfo")
        val streamKey = ingestion.getString("streamName")
        val rtmpsBase = ingestion.getString("rtmpsIngestionAddress")

        postJson(
            "https://www.googleapis.com/youtube/v3/liveBroadcasts/bind?id=$broadcastId&part=id,contentDetails&streamId=$streamId",
            JSONObject()
        )

        LiveStreamResult(
            broadcastId = broadcastId,
            rtmpsIngestUrl = "$rtmpsBase/$streamKey",
            streamKey = streamKey
        )
    }

    suspend fun endBroadcast(broadcastId: String) = withContext(Dispatchers.IO) {
        postJson(
            "https://www.googleapis.com/youtube/v3/liveBroadcasts/transition?broadcastStatus=complete&id=$broadcastId&part=id,status",
            JSONObject()
        )
    }

    private fun postJson(url: String, body: JSONObject): JSONObject {
        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $accessToken")
            .post(body.toString().toRequestBody(jsonType))
            .build()

        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val parsedMessage = try {
                    JSONObject(text).getJSONObject("error").getString("message")
                } catch (_: Exception) {
                    text
                }
                throw RuntimeException("API ${response.code}: $parsedMessage")
            }
            return JSONObject(text)
        }
    }
}