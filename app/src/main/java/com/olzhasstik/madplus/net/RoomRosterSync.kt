package com.olzhasstik.madplus.net

import android.content.Context
import android.util.Log
import com.olzhasstik.madplus.BuildConfig
import com.olzhasstik.madplus.account.LobbyRealtimeConfig
import com.olzhasstik.madplus.auth.SessionStore
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit














class RoomRosterSync(
    private val context: Context,
    private val tracker: PhotonPlayerTracker = PhotonPlayerTracker.shared,
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
    private val json = "application/json; charset=utf-8".toMediaType()
    private var scheduler: ScheduledExecutorService? = null
    private var task: ScheduledFuture<*>? = null

    
    @Volatile private var lastSubmitted: Set<String> = emptySet()

    @Synchronized
    fun start() {
        if (task != null) return
        val exec = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "MadPlus-Roster").apply { isDaemon = true }
        }
        scheduler = exec
        lastSubmitted = emptySet()
        task = exec.scheduleWithFixedDelay(::tick, INITIAL_DELAY_S, INTERVAL_S, TimeUnit.SECONDS)
    }

    @Synchronized
    fun stop() {
        task?.cancel(true)
        task = null
        scheduler?.shutdownNow()
        scheduler = null
        lastSubmitted = emptySet()
    }

    private fun tick() {
        runCatching {
            val room = tracker.state.value.roomCode ?: return
            val session = SessionStore(context).load()?.takeUnless { it.isExpired } ?: return
            val base = baseUrl() ?: return
            submit(base, session.accessToken, room)
            fetch(base, session.accessToken, room)
        }.onFailure { Log.d(TAG, "roster sync skipped: ${it.message}") }
    }

    private fun submit(base: String, token: String, room: String) {
        val observed = tracker.exportForSharing()
        if (observed.isEmpty()) return
        val signature = observed.map { "${it.actorNr}:${it.nick}:${it.carId}" }.toSet()
        if (signature == lastSubmitted) return

        val entries = JSONArray()
        observed.forEach { d ->
            entries.put(
                JSONObject()
                    .put("actorNr", d.actorNr)
                    .put("nick", d.nick)
                    
                    .putOpt("playerId", d.playerId)
                    .putOpt("carId", d.carId)
                    .putOpt("controlMethod", d.controlMethod)
            )
        }
        val body = JSONObject().put("roomCode", room).put("entries", entries).toString()
        val request = Request.Builder()
            .url("$base/v1/rooms/roster")
            .header("Authorization", "Bearer $token")
            .post(body.toRequestBody(json))
            .build()
        http.newCall(request).execute().use { response ->
            if (response.isSuccessful) lastSubmitted = signature
        }
    }

    private fun fetch(base: String, token: String, room: String) {
        
        val encoded = java.net.URLEncoder.encode(room, "UTF-8").replace("+", "%20")
        val request = Request.Builder()
            .url("$base/v1/rooms/$encoded/roster")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        val text = http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return
            response.body?.string().orEmpty()
        }
        val arr = JSONObject(text).optJSONArray("entries") ?: return
        val shared = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val nick = o.optString("nick").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            PhotonPlayerTracker.Driver(
                actorNr = o.optInt("actorNr").takeIf { it > 0 } ?: return@mapNotNull null,
                carId = o.optInt("carId").takeIf { it > 0 },
                nick = nick,
                controlMethod = o.optString("controlMethod").takeIf { it.isNotBlank() },
            )
        }
        
        if (shared.isNotEmpty()) tracker.mergeShared(shared)
    }

    private fun baseUrl(): String? =
        (LobbyRealtimeConfig.load(context).websocketBaseUrl.trim().takeIf { it.isNotEmpty() }
            ?: BuildConfig.DEFAULT_LOBBY_URL)
            .takeIf { it.isNotBlank() }
            ?.replaceFirst("wss://", "https://", ignoreCase = true)
            ?.replaceFirst("ws://", "http://", ignoreCase = true)
            ?.trimEnd('/')

    private companion object {
        const val TAG = "RoomRosterSync"
        const val INITIAL_DELAY_S = 5L
        const val INTERVAL_S = 10L
    }
}
