package com.olzhasstik.madplus.net

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.olzhasstik.madplus.BuildConfig
import com.olzhasstik.madplus.account.LobbyRealtimeConfig
import com.olzhasstik.madplus.auth.SessionStore
import com.olzhasstik.madplus.leaderboard.RaceStatsCollector
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Tells the lobby server whether this driver is online or in a race so other drivers see a status dot
 * on the leaderboard. Anything that keeps Mad+ "alive" (the open app, the telemetry service) calls
 * [acquire] and later [release]; while at least one holder exists a heartbeat goes out every
 * [INTERVAL_MS]. The server treats a missing heartbeat as offline, so a crash needs no cleanup.
 */
object PresenceReporter {

    private const val INTERVAL_MS = 40_000L
    private val JSON = "application/json".toMediaType()

    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "MadPlus-Presence").apply { isDaemon = true }
    }
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private var holders = 0
    private var appContext: Context? = null

    private val tick = object : Runnable {
        override fun run() {
            val ctx = appContext ?: return
            if (holders <= 0) return
            send(ctx, if (RaceStatsCollector.inRace()) "race" else "online")
            handler.postDelayed(this, INTERVAL_MS)
        }
    }

    fun acquire(context: Context) {
        handler.post {
            appContext = context.applicationContext
            holders++
            if (holders == 1) {
                handler.removeCallbacks(tick)
                tick.run()
            }
        }
    }

    fun release() {
        handler.post {
            if (holders > 0) holders--
            if (holders == 0) {
                handler.removeCallbacks(tick)
                appContext?.let { send(it, "offline") }
            }
        }
    }

    private fun send(context: Context, state: String) {
        executor.execute {
            runCatching {
                val session = SessionStore(context).load() ?: return@runCatching
                val base = (LobbyRealtimeConfig.load(context).websocketBaseUrl
                    .trim()
                    .takeIf { it.isNotEmpty() }
                    ?: BuildConfig.DEFAULT_LOBBY_URL)
                    .takeIf { it.isNotBlank() }
                    ?.replaceFirst("wss://", "https://", ignoreCase = true)
                    ?.replaceFirst("ws://", "http://", ignoreCase = true)
                    ?: return@runCatching
                val body = JSONObject().apply {
                    put("state", state)
                    session.avatarUrl?.let { put("avatarUrl", it) }
                }.toString()
                val request = Request.Builder()
                    .url("${base.trimEnd('/')}/v1/presence")
                    .header("Authorization", "Bearer ${session.accessToken}")
                    .post(body.toRequestBody(JSON))
                    .build()
                http.newCall(request).execute().use { }
            }
        }
    }
}
