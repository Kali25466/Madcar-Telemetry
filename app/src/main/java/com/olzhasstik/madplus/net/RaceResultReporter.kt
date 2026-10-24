package com.olzhasstik.madplus.net

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.olzhasstik.madplus.BuildConfig
import com.olzhasstik.madplus.account.LobbyRealtimeConfig
import com.olzhasstik.madplus.auth.SessionStore
import com.olzhasstik.madplus.leaderboard.RaceStatsCollector
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit














class RaceResultReporter(private val context: Context) {

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "MadPlus-RaceReport").apply { isDaemon = true }
    }

    @Volatile private var lastSignature: String? = null
    @Volatile private var lastSentAt = 0L

    private class Pending(
        val state: PhotonPlayerTracker.RoomState,
        val localActorNr: Int?,
        val trackId: String?,
        val firstAt: Long,
    )

    private val handler = Handler(Looper.getMainLooper())
    private val lock = Any()
    private var pending: Pending? = null
    private val flushRunnable = Runnable { flush() }

    /**
     * The game sends the result list when the first drivers cross the line, so everyone who is
     * still racing arrives with position = null (they used to be counted as DNF). Instead of
     * reporting that first snapshot, wait [SETTLE_MS] after the latest result event (at most
     * [MAX_WAIT_MS] in total) and report the most complete list we saw.
     */
    fun submit(state: PhotonPlayerTracker.RoomState, localActorNr: Int?, trackId: String?) {
        if (state.results.size < 2) return
        val now = SystemClock.elapsedRealtime()
        RaceStatsCollector.markFinish(now)
        val classified = state.results.count { it.position != null }
        Log.i(TAG, "result event: ${state.results.size} entries, $classified classified")
        synchronized(lock) {
            val first = pending?.firstAt ?: now
            pending = Pending(state, localActorNr, trackId, first)
            handler.removeCallbacks(flushRunnable)
            val remaining = (MAX_WAIT_MS - (now - first)).coerceAtLeast(0L)
            handler.postDelayed(flushRunnable, minOf(SETTLE_MS, remaining))
        }
    }

    /** Sends whatever is waiting right now (also called when telemetry stops). */
    fun flush() {
        val ready = synchronized(lock) {
            handler.removeCallbacks(flushRunnable)
            pending.also { pending = null }
        } ?: return
        dispatch(ready.state, ready.localActorNr, ready.trackId)
    }

    private fun dispatch(state: PhotonPlayerTracker.RoomState, localActorNr: Int?, trackId: String?) {
        val results = state.results
        if (results.size < 2) return

        val signature = (state.roomCode ?: "") + "|" +
            results.joinToString(",") { "${it.position}:${it.actorNr}:${it.nick}" }
        val now = SystemClock.elapsedRealtime()
        if (signature == lastSignature && now - lastSentAt < DUPLICATE_WINDOW_MS) return
        lastSignature = signature
        lastSentAt = now

        val stats = RaceStatsCollector.snapshot()
        val body = JSONObject().apply {
            put("roomCode", state.roomCode ?: JSONObject.NULL)
            put("trackId", trackId ?: JSONObject.NULL)
            put("finishedAt", System.currentTimeMillis())
            put("entries", JSONArray().apply {
                for (entry in results) {
                    val driver = state.drivers[entry.actorNr]
                    put(JSONObject().apply {
                        put("position", entry.position ?: JSONObject.NULL)
                        put("actorNr", entry.actorNr)
                        put("nick", entry.nick)
                        put("madcarId", driver?.playerId ?: JSONObject.NULL)
                        put("carId", driver?.carId ?: JSONObject.NULL)
                        put("bestLap", entry.bestLap)
                        put("fastestLap", entry.fastestLap)
                        put("local", localActorNr != null && entry.actorNr == localActorNr)
                        stats[entry.actorNr]?.let { st ->
                            if (st.lapTimesMs.isNotEmpty()) {
                                put("lapTimesMs", JSONArray().apply { st.lapTimesMs.take(40).forEach { put(it) } })
                            }
                            put("overtakes", st.overtakes)
                            put("overtaken", st.overtaken)
                        }
                    })
                }
            })
        }.toString()

        executor.execute { send(body) }
    }

    private fun send(body: String) {
        val session = runCatching { SessionStore(context).load() }.getOrNull() ?: return
        val base = baseUrl() ?: return
        repeat(3) { attempt ->
            val done = runCatching {
                val request = Request.Builder()
                    .url("${base.trimEnd('/')}/v1/races/report")
                    .header("Authorization", "Bearer ${session.accessToken}")
                    .post(body.toRequestBody(JSON))
                    .build()
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) Log.w(TAG, "race report rejected: ${response.code}")
                    
                    response.isSuccessful || response.code in 400..499
                }
            }.getOrElse {
                Log.w(TAG, "race report failed: ${it.message}")
                false
            }
            if (done) return
            Thread.sleep(5_000L * (attempt + 1))
        }
    }

    private fun baseUrl(): String? =
        (LobbyRealtimeConfig.load(context).websocketBaseUrl
            .trim()
            .takeIf { it.isNotEmpty() }
            ?: BuildConfig.DEFAULT_LOBBY_URL)
            .takeIf { it.isNotBlank() }
            ?.replaceFirst("wss://", "https://", ignoreCase = true)
            ?.replaceFirst("ws://", "http://", ignoreCase = true)

    private companion object {
        const val TAG = "MadPlusRaceReport"
        const val DUPLICATE_WINDOW_MS = 30 * 60 * 1000L
        const val SETTLE_MS = 60_000L
        const val MAX_WAIT_MS = 4 * 60_000L
        val JSON = "application/json".toMediaType()
        val http: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
