package com.olzhasstik.madplus.net

import android.content.Context
import android.os.SystemClock
import com.olzhasstik.madplus.BuildConfig
import com.olzhasstik.madplus.account.FlagStateBus
import com.olzhasstik.madplus.account.LobbyRealtimeConfig
import com.olzhasstik.madplus.auth.SessionStore
import com.olzhasstik.madplus.hub.state.LiveRaceBoard
import com.olzhasstik.madplus.hub.state.MadPlusState
import com.olzhasstik.madplus.hub.telemetry.trackTimingRefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Shares the race this phone sees with anyone who has the code, through the lobby server's live
 * view page. Only car positions, speeds and driver names leave the phone, a few times a second;
 * pedals, steering and the like never do. The person starts and stops it; it also stops when the
 * session ends.
 */
object LiveBroadcaster {

    sealed class State {
        object Off : State()
        object Starting : State()
        data class On(val code: String, val url: String, val lastOkMs: Long) : State()
        data class Failed(val message: String) : State()
    }

    private const val PUSH_INTERVAL_MS = 300L
    private const val TRACK_RESEND_MS = 30_000L
    private const val MAX_FAILURES = 8
    private val JSON = "application/json; charset=utf-8".toMediaType()

    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .build()
    private val executor = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "MadPlus-Live").apply { isDaemon = true }
    }

    private val _state = MutableStateFlow<State>(State.Off)
    val state: StateFlow<State> = _state.asStateFlow()

    private var job: ScheduledFuture<*>? = null
    private var holdsBoard = false
    private var failures = 0
    private var lastTrackId: String? = null
    private var lastTrackSentAt = 0L

    @Synchronized
    fun start(context: Context) {
        if (_state.value is State.Starting || _state.value is State.On) return
        _state.value = State.Starting
        val app = context.applicationContext
        executor.execute {
            try {
                val session = SessionStore(app).load() ?: error("Sign in to Mad+ first")
                val base = baseUrl(app) ?: error("Lobby server URL is not set")
                val request = Request.Builder()
                    .url("$base/v1/live/start")
                    .header("Authorization", "Bearer ${session.accessToken}")
                    .post(JSONObject().toString().toRequestBody(JSON))
                    .build()
                val (code, key) = http.newCall(request).execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        error(runCatching { JSONObject(text).optString("error") }.getOrNull()
                            ?.takeIf { it.isNotBlank() } ?: "Could not start (${response.code})")
                    }
                    val o = JSONObject(text)
                    o.getString("code") to o.getString("key")
                }
                val name = session.inGameName?.takeIf { it.isNotBlank() } ?: session.displayName
                synchronized(this) {
                    LiveRaceBoard.acquire()
                    holdsBoard = true
                    remoteKey = key; remoteBase = base; remoteToken = session.accessToken
                    failures = 0
                    lastTrackId = null
                    lastTrackSentAt = 0L
                    _state.value = State.On(code, "$base/live/$code", SystemClock.elapsedRealtime())
                    job = executor.scheduleWithFixedDelay(
                        { push(app, base, session.accessToken, code, key, name) },
                        0L, PUSH_INTERVAL_MS, TimeUnit.MILLISECONDS,
                    )
                }
            } catch (error: Exception) {
                _state.value = State.Failed(error.message ?: "Could not start the live view")
            }
        }
    }

    @Synchronized
    fun stop() {
        val on = _state.value as? State.On
        job?.cancel(false)
        job = null
        if (holdsBoard) {
            holdsBoard = false
            LiveRaceBoard.release()
        }
        _state.value = State.Off
        if (on != null) {
            // The server expires it on its own; this just ends it right away.
            executor.execute { runCatching { endRemote(on) } }
        }
    }

    private var remoteKey: String? = null
    private var remoteBase: String? = null
    private var remoteToken: String? = null

    private fun endRemote(on: State.On) {
        val key = remoteKey ?: return
        val base = remoteBase ?: return
        val token = remoteToken ?: return
        val request = Request.Builder()
            .url("$base/v1/live/${on.code}")
            .header("Authorization", "Bearer $token")
            .header("X-Live-Key", key)
            .delete()
            .build()
        http.newCall(request).execute().use { }
        remoteKey = null
    }

    private fun push(context: Context, base: String, token: String, code: String, key: String, myName: String) {
        remoteKey = key; remoteBase = base; remoteToken = token
        try {
            val now = SystemClock.elapsedRealtime()
            val drivers = PhotonPlayerTracker.shared.state.value.drivers
            val cars = JSONArray()
            for (car in LiveRaceBoard.snapshot(now, maxAgeMs = 2_500L)) {
                cars.put(JSONObject().apply {
                    put("id", car.id)
                    put("name", if (car.local) myName else (drivers[car.id]?.label ?: "Driver ${car.id}"))
                    put("x", car.x.toDouble())
                    put("z", car.z.toDouble())
                    put("spd", car.speedKmh.toInt())
                    if (car.local) put("me", true)
                })
            }
            val body = JSONObject().put("cars", cars).put("flag", FlagStateBus.current().name)
            LiveRaceBoard.timing?.lapNumber?.let { body.put("lap", it) }
            val trackId = MadPlusState.lapTrackerTrackId ?: LiveRaceBoard.timing?.trackId
            if (trackId != null) {
                body.put("trackId", trackId)
                val ref = trackTimingRefs[trackId]
                if (ref != null && (trackId != lastTrackId || now - lastTrackSentAt > TRACK_RESEND_MS)) {
                    val line = JSONArray()
                    val step = maxOf(1, ref.centerline.size / 400)
                    var i = 0
                    while (i < ref.centerline.size) {
                        val p = ref.centerline[i]
                        line.put(JSONArray().put(p.x.toDouble()).put(p.z.toDouble()))
                        i += step
                    }
                    body.put("track", JSONObject().put("line", line).put("finish", JSONArray()
                        .put(ref.finish.a.x.toDouble()).put(ref.finish.a.y.toDouble())
                        .put(ref.finish.b.x.toDouble()).put(ref.finish.b.y.toDouble())))
                    lastTrackId = trackId
                    lastTrackSentAt = now
                }
            }
            val request = Request.Builder()
                .url("$base/v1/live/$code/push")
                .header("Authorization", "Bearer $token")
                .header("X-Live-Key", key)
                .post(body.toString().toRequestBody(JSON))
                .build()
            http.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    failures = 0
                    (_state.value as? State.On)?.let { _state.value = it.copy(lastOkMs = now) }
                } else {
                    val text = response.body?.string().orEmpty()
                    // The server says it ended, or the access token expired: stop for good.
                    if (response.code == 400 || response.code == 401) {
                        fail(runCatching { JSONObject(text).optString("error") }.getOrNull()
                            ?.takeIf { it.isNotBlank() } ?: "The live view ended")
                    } else if (++failures >= MAX_FAILURES) {
                        fail("The connection to the server was lost")
                    } else {
                        Unit
                    }
                }
            }
        } catch (error: Exception) {
            if (++failures >= MAX_FAILURES) fail("The connection to the server was lost")
        }
    }

    private fun fail(message: String) {
        synchronized(this) {
            job?.cancel(false)
            job = null
            if (holdsBoard) {
                holdsBoard = false
                LiveRaceBoard.release()
            }
            remoteKey = null
            _state.value = State.Failed(message)
        }
    }

    private fun baseUrl(context: Context): String? =
        (LobbyRealtimeConfig.load(context.applicationContext).websocketBaseUrl
            .trim()
            .takeIf { it.isNotEmpty() }
            ?: BuildConfig.DEFAULT_LOBBY_URL)
            .takeIf { it.isNotBlank() }
            ?.replaceFirst("wss://", "https://", ignoreCase = true)
            ?.replaceFirst("ws://", "http://", ignoreCase = true)
            ?.trimEnd('/')
}
