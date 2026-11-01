package com.olzhasstik.madplus.hub.data

import android.content.Context
import android.util.Log
import com.olzhasstik.madplus.BuildConfig
import com.olzhasstik.madplus.account.LobbyRealtimeConfig
import com.olzhasstik.madplus.auth.SessionStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.json.JSONArray
import java.net.URLEncoder
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

data class SharedLapTrace(
    val driverName: String,
    val lapTimeMs: Long,
    val trace: LapTrace,
)

data class CommunityLapSummary(
    val trackId: String,
    val carClass: CarCatalog.CarClass,
    val driverName: String,
    val lapTimeMs: Long,
    val source: String,
    val traceAvailable: Boolean,
)

object LapTraceSharing {
    private const val TAG = "MadPlusLapTrace"
    private const val SESSION_LAP_PREFS = "madplus_session_lap_uploads"
    private const val SESSION_LAP_QUEUE = "pending"
    private const val SESSION_LAP_RETRY_INITIAL_MS = 5_000L
    private const val SESSION_LAP_RETRY_MAX_MS = 5 * 60_000L
    private val uploader = Executors.newSingleThreadScheduledExecutor()
    private val sessionLapQueueWriter = Executors.newSingleThreadExecutor()
    private val sessionLapQueueLock = Any()
    private val sessionLapNetworkLock = Any()
    private val sessionLapUploadQueued = AtomicBoolean(false)
    private val sessionLapFlushRequested = AtomicBoolean(false)
    private val sessionLapRetryScheduled = AtomicBoolean(false)
    private val sessionLapRetryDelayMs = AtomicLong(SESSION_LAP_RETRY_INITIAL_MS)
    private val sessionLapRetryTask = AtomicReference<ScheduledFuture<*>?>(null)
    private val benchmarkUpdateEvents = MutableSharedFlow<Unit>(replay = 1, extraBufferCapacity = 1)
    val benchmarkUpdates = benchmarkUpdateEvents.asSharedFlow()

    private data class PendingSessionLap(
        val accountId: String,
        val trackId: String,
        val carId: Int,
        val carClass: String,
        val driverName: String,
        val lapTimeMs: Long,
        val modded: Boolean? = null,
    )

    // Sharing is automatic under the accepted terms; the old toggle preference
    // must not keep existing installations opted out after upgrading.
    private fun canShareSessionTrace(context: Context): Boolean =
        com.olzhasstik.madplus.hub.legal.LegalConsent.isAccepted(context.applicationContext)

    suspend fun benchmarkSummaries(
        context: Context,
        carClass: CarCatalog.CarClass? = null,
    ): List<CommunityLapSummary> =
        withContext(Dispatchers.IO) {
            val classQuery = carClass?.let {
                "?class=${URLEncoder.encode(it.name, "UTF-8")}"
            }.orEmpty()
            val url = "${baseUrl(context)}/v1/telemetry/lap-traces/benchmarks$classQuery"
            http.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
                if (!response.isSuccessful) {
                    error("Community benchmark list failed (${response.code})")
                }
                val rows = JSONArray(response.body?.string().orEmpty())
                buildList(rows.length()) {
                    for (index in 0 until rows.length()) {
                        val row = rows.getJSONObject(index)
                        val carClass = CarCatalog.CarClass.entries.firstOrNull {
                            it.name == row.optString("carClass")
                        } ?: continue
                        val trackId = row.optString("trackId").takeIf(String::isNotBlank) ?: continue
                        val lapTimeMs = row.optLong("lapTimeMs").takeIf { it > 0 } ?: continue
                        add(
                            CommunityLapSummary(
                                trackId = trackId,
                                carClass = carClass,
                                driverName = row.optString("driverName", "Mad+ driver"),
                                lapTimeMs = lapTimeMs,
                                source = row.optString("source", "shared_trace"),
                                traceAvailable = row.optBoolean("traceAvailable", false),
                            ),
                        )
                    }
                }
            }
        }

    fun submitSessionLap(
        context: Context,
        trackId: String?,
        carId: Int?,
        lapTimeMs: Long,
    ) {
        val appContext = context.applicationContext
        if (!canShareSessionTrace(appContext)) return
        val track = trackId?.takeIf { it.matches(Regex("[a-z0-9-]{1,64}")) }
        val car = CarCatalog.find(carId)
        val rejectionReason = when {
            track == null -> "invalid track id"
            !isSupportedBenchmarkTrack(track) -> "unsupported track"
            car == null -> "unsupported car id"
            lapTimeMs !in 10_000L..(30 * 60 * 1_000L) -> "lap time outside accepted range"
            else -> null
        }
        if (rejectionReason != null) {
            Log.w(
                TAG,
                "Skipped app-recorded session lap: $rejectionReason " +
                    "(track=$trackId, carId=$carId, lapTimeMs=$lapTimeMs)",
            )
            return
        }
        val validTrack = checkNotNull(track)
        val validCar = checkNotNull(car)
        val moddedNow = com.olzhasstik.madplus.net.PhotonModDetector.status()
        sessionLapQueueWriter.execute {
            try {
                val account = SessionStore(appContext).load() ?: run {
                    Log.w(TAG, "Skipped app-recorded session lap: no signed-in account")
                    return@execute
                }
                val contribution = PendingSessionLap(
                    accountId = account.accountId,
                    trackId = validTrack,
                    carId = validCar.id,
                    carClass = validCar.carClass.name,
                    driverName = account.inGameName?.takeIf { it.isNotBlank() }
                        ?: account.displayName,
                    lapTimeMs = lapTimeMs,
                    modded = moddedNow,
                )
                if (enqueueSessionLap(contribution, appContext)) {
                    flushPendingSessionLaps(appContext)
                }
            } catch (error: Exception) {
                Log.e(TAG, "Unable to queue app-recorded session lap", error)
            }
        }
    }

    private fun enqueueSessionLap(
        contribution: PendingSessionLap,
        context: Context,
    ): Boolean = enqueueSessionLaps(listOf(contribution), context)

    private fun enqueueSessionLaps(
        contributions: List<PendingSessionLap>,
        context: Context,
    ): Boolean = synchronized(sessionLapQueueLock) {
        val preferences = context.getSharedPreferences(SESSION_LAP_PREFS, Context.MODE_PRIVATE)
        val pending = readPendingSessionLaps(preferences.getString(SESSION_LAP_QUEUE, null))
        val updated = pending.toMutableList()
        var changed = false
        contributions.forEach { contribution ->
            val index = updated.indexOfFirst {
                it.accountId == contribution.accountId &&
                    it.trackId == contribution.trackId &&
                    it.carClass == contribution.carClass
            }
            if (index == -1) {
                updated.add(contribution)
                changed = true
            } else if (updated[index].lapTimeMs > contribution.lapTimeMs) {
                updated[index] = contribution
                changed = true
            }
        }
        if (!changed) return@synchronized true
        if (updated.size > 512) {
            Log.e(TAG, "Pending session-lap queue is full")
            false
        } else {
            val persisted = preferences.edit()
                .putString(SESSION_LAP_QUEUE, pendingSessionLapsJson(updated))
                .commit()
            if (!persisted) {
                Log.e(TAG, "Unable to persist pending session-lap uploads")
            }
            persisted
        }
    }

    fun submitSavedSessionLapsOnce(context: Context) {
        val appContext = context.applicationContext
        if (!canShareSessionTrace(appContext)) return
        sessionLapQueueWriter.execute {
            try {
                val account = SessionStore(appContext).load() ?: return@execute
                val preferences = appContext.getSharedPreferences(
                    SESSION_LAP_PREFS,
                    Context.MODE_PRIVATE,
                )
                val backfillKey = "backfilled_${account.accountId}"
                if (preferences.getBoolean(backfillKey, false)) return@execute
                val driverName = account.inGameName?.takeIf { it.isNotBlank() }
                    ?: account.displayName
                val contributions = SessionHistory(appContext)
                    .forAccount(account.accountId)
                    .mapNotNull { session ->
                        val bestTime = session.bestMs ?: return@mapNotNull null
                        val trackId = session.trackId ?: return@mapNotNull null
                        val car = CarCatalog.find(session.carId)
                        if (!isSupportedBenchmarkTrack(trackId) || car == null ||
                            bestTime !in 10_000L..(30 * 60 * 1_000L)
                        ) {
                            return@mapNotNull null
                        }
                        PendingSessionLap(
                            accountId = account.accountId,
                            trackId = trackId,
                            carId = car.id,
                            carClass = car.carClass.name,
                            driverName = driverName,
                            lapTimeMs = bestTime,
                        )
                    }
                if (enqueueSessionLaps(contributions, appContext)) {
                    val persisted = preferences.edit().putBoolean(backfillKey, true).commit()
                    if (!persisted) {
                        Log.e(TAG, "Unable to persist completed session-lap backfill")
                    } else {
                        flushPendingSessionLaps(appContext)
                    }
                }
            } catch (error: Exception) {
                Log.e(TAG, "Unable to backfill saved session laps", error)
            }
        }
    }

    fun flushPendingSessionLaps(context: Context) {
        val appContext = context.applicationContext
        if (!canShareSessionTrace(appContext)) return
        if (!sessionLapUploadQueued.compareAndSet(false, true)) {
            sessionLapFlushRequested.set(true)
            return
        }
        uploader.execute {
            var retry = false
            try {
                retry = uploadPendingSessionLaps(appContext)
            } catch (error: Exception) {
                Log.e(TAG, "Unable to process pending session-lap uploads", error)
                retry = true
            } finally {
                sessionLapUploadQueued.set(false)
                if (retry) {
                    scheduleSessionLapRetry(appContext)
                } else {
                    sessionLapRetryDelayMs.set(SESSION_LAP_RETRY_INITIAL_MS)
                    sessionLapRetryTask.getAndSet(null)?.cancel(false)
                    sessionLapRetryScheduled.set(false)
                }
                if (sessionLapFlushRequested.getAndSet(false)) {
                    flushPendingSessionLaps(appContext)
                }
            }
        }
    }

    private fun scheduleSessionLapRetry(context: Context) {
        if (!sessionLapRetryScheduled.compareAndSet(false, true)) return
        val delayMs = sessionLapRetryDelayMs.getAndUpdate {
            (it * 2).coerceAtMost(SESSION_LAP_RETRY_MAX_MS)
        }
        val task = uploader.schedule(
            {
                sessionLapRetryTask.set(null)
                sessionLapRetryScheduled.set(false)
                flushPendingSessionLaps(context)
            },
            delayMs,
            TimeUnit.MILLISECONDS,
        )
        sessionLapRetryTask.set(task)
    }

    private fun uploadPendingSessionLaps(context: Context): Boolean =
        synchronized(sessionLapNetworkLock) {
            uploadPendingSessionLapsLocked(context)
        }

    private fun uploadPendingSessionLapsLocked(context: Context): Boolean {
        if (!canShareSessionTrace(context)) return false
        val account = SessionStore(context).load() ?: return false
        while (true) {
            val pending = synchronized(sessionLapQueueLock) {
                val preferences = context.getSharedPreferences(
                    SESSION_LAP_PREFS,
                    Context.MODE_PRIVATE,
                )
                readPendingSessionLaps(preferences.getString(SESSION_LAP_QUEUE, null))
                    .firstOrNull { it.accountId == account.accountId }
            } ?: return false
            try {
                val body = JSONObject()
                    .put("trackId", pending.trackId)
                    .put("carId", pending.carId)
                    .put("carClass", pending.carClass)
                    .put("driverName", pending.driverName)
                    .put("lapTimeMs", pending.lapTimeMs)
                    .apply { pending.modded?.let { put("modded", it) } }
                    .toString()
                val responseResult = http.newCall(
                    Request.Builder()
                        .url("${baseUrl(context)}/v1/telemetry/session-laps")
                        .header("Authorization", "Bearer ${account.accessToken}")
                        .post(body.toRequestBody(JSON))
                        .build(),
                ).execute().use { result ->
                    val responseBody = result.body?.string().orEmpty()
                    Triple(
                        result.code,
                        result.isSuccessful && JSONObject(responseBody).optBoolean("updatedBest"),
                        if (result.isSuccessful) "" else responseBody.take(512),
                    )
                }
                val (responseCode, updatedBest, errorBody) = responseResult
                if (responseCode !in 200..299) {
                    Log.w(TAG, "Session lap upload failed ($responseCode): $errorBody")
                    if (responseCode in 400..499 &&
                        responseCode !in setOf(401, 408, 425, 429)
                    ) {
                        removePendingSessionLap(context, pending)
                        continue
                    }
                    return true
                }
                if (updatedBest) {
                    Log.i(TAG, "Uploaded a faster personal lap for ${pending.trackId}")
                }
                benchmarkUpdateEvents.tryEmit(Unit)
                removePendingSessionLap(context, pending)
            } catch (error: Exception) {
                Log.w(TAG, "Unable to upload app-recorded session lap: ${error.message}")
                return true
            }
        }
    }

    private fun removePendingSessionLap(context: Context, uploaded: PendingSessionLap) {
        synchronized(sessionLapQueueLock) {
            val preferences = context.getSharedPreferences(
                SESSION_LAP_PREFS,
                Context.MODE_PRIVATE,
            )
            val updated = readPendingSessionLaps(preferences.getString(SESSION_LAP_QUEUE, null))
                .filterNot {
                    it.accountId == uploaded.accountId &&
                        it.trackId == uploaded.trackId &&
                        it.carClass == uploaded.carClass &&
                        it.lapTimeMs == uploaded.lapTimeMs
                }
            preferences.edit()
                .putString(SESSION_LAP_QUEUE, pendingSessionLapsJson(updated))
                    .commit()
                    .also { persisted ->
                        if (!persisted) {
                            Log.e(TAG, "Unable to persist removal of uploaded session lap")
                        }
                    }
        }
    }

    private fun readPendingSessionLaps(raw: String?): List<PendingSessionLap> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val rows = JSONArray(raw)
            List(rows.length()) { index ->
                val row = rows.getJSONObject(index)
                PendingSessionLap(
                    accountId = row.getString("accountId"),
                    trackId = row.getString("trackId"),
                    carId = row.getInt("carId"),
                    carClass = row.getString("carClass"),
                    driverName = row.getString("driverName"),
                    lapTimeMs = row.getLong("lapTimeMs"),
                    modded = if (row.has("modded") && !row.isNull("modded")) row.getBoolean("modded") else null,
                )
            }
        } catch (error: Exception) {
            Log.e(TAG, "Unable to read pending session-lap uploads", error)
            throw error
        }
    }

    private fun pendingSessionLapsJson(rows: List<PendingSessionLap>): String =
        JSONArray().apply {
            rows.forEach { row ->
                put(
                    JSONObject()
                        .put("accountId", row.accountId)
                        .put("trackId", row.trackId)
                        .put("carId", row.carId)
                        .put("carClass", row.carClass)
                        .put("driverName", row.driverName)
                        .put("lapTimeMs", row.lapTimeMs)
                        .apply { row.modded?.let { put("modded", it) } },
                )
            }
        }.toString()

    suspend fun bestSessionLapBenchmark(
        context: Context,
        trackId: String,
        carClass: CarCatalog.CarClass,
    ): CommunityLapSummary? =
        benchmarkSummaries(context, carClass).firstOrNull { it.trackId == trackId }

    suspend fun deleteMySessionLaps(context: Context): Long = withContext(Dispatchers.IO) {
        val account = SessionStore(context.applicationContext).load()
            ?: error("Sign in before deleting your shared session lap times")
        synchronized(sessionLapNetworkLock) {
            val deleted = http.newCall(
                Request.Builder()
                    .url("${baseUrl(context)}/v1/telemetry/session-laps/me")
                    .header("Authorization", "Bearer ${account.accessToken}")
                    .delete()
                    .build(),
            ).execute().use { response ->
                if (!response.isSuccessful) {
                    error("Session lap deletion failed (${response.code})")
                }
                JSONObject(response.body?.string().orEmpty()).optLong("deleted")
            }
            synchronized(sessionLapQueueLock) {
                val preferences = context.applicationContext.getSharedPreferences(
                    SESSION_LAP_PREFS,
                    Context.MODE_PRIVATE,
                )
                val pending = readPendingSessionLaps(
                    preferences.getString(SESSION_LAP_QUEUE, null),
                ).filterNot { it.accountId == account.accountId }
                preferences.edit()
                    .putString(SESSION_LAP_QUEUE, pendingSessionLapsJson(pending))
                    .apply()
            }
            deleted
        }
    }

    fun uploadSessionBest(context: Context, sessionId: Long) {
        val appContext = context.applicationContext
        if (!canShareSessionTrace(appContext)) return
        uploader.execute {
            runCatching {
                if (!canShareSessionTrace(appContext)) return@runCatching
                val account = SessionStore(appContext).load()
                    ?: error("Sign in before sharing lap traces")
                val trace = LapTraceStore.load(appContext, sessionId) ?: return@runCatching
                val carClass = trace.carId?.let { CarCatalog.find(it)?.carClass }
                    ?: error("Cannot share a trace for an unsupported car")
                val alias = account.inGameName?.takeIf { it.isNotBlank() } ?: account.displayName
                val payload = JSONObject(trace.toJson().toString())
                // sessionId sunucuya gider: session code (moderator sorgusu) ondan uretilir.
                payload.put("carClass", carClass.name)
                    .put("driverName", alias)
                val body = payload.toString()
                val response = http.newCall(
                    Request.Builder()
                        .url("${baseUrl(appContext)}/v1/telemetry/lap-traces")
                        .header("Authorization", "Bearer ${account.accessToken}")
                        .post(body.toRequestBody(JSON))
                        .build(),
                ).execute()
                val cutSuspect = response.use {
                    val text = it.body?.string().orEmpty()
                    if (!it.isSuccessful) {
                        error("Lap trace upload failed (${it.code}): $text")
                    }
                    runCatching { JSONObject(text).optBoolean("cutSuspect") }.getOrDefault(false)
                }
                if (cutSuspect) {
                    com.olzhasstik.madplus.overlay.ModWarningPopup(appContext).show(
                        message = com.olzhasstik.madplus.overlay.ModWarningPopup.cutMessage(
                            SessionCode.forSession(sessionId),
                        ),
                    )
                }
            }.onFailure { Log.w(TAG, "Unable to share session best lap: ${it.message}") }
        }
    }

    suspend fun bestBenchmark(
        context: Context,
        trackId: String,
        carClass: CarCatalog.CarClass,
        atOrSlowerThanMs: Long? = null,
    ): SharedLapTrace? = withContext(Dispatchers.IO) {
        require(atOrSlowerThanMs == null || atOrSlowerThanMs > 0L) {
            "World-record lap time must be positive"
        }
        val url = "${baseUrl(context)}/v1/telemetry/lap-traces/best" +
            "?track=${URLEncoder.encode(trackId, "UTF-8")}" +
            "&class=${URLEncoder.encode(carClass.name, "UTF-8")}" +
            (atOrSlowerThanMs?.let { "&atOrSlowerThanMs=$it" } ?: "")
        http.newCall(
            Request.Builder()
                .url(url)
                .get()
                .build(),
        ).execute().use { response ->
            if (response.code == 404) return@withContext null
            if (!response.isSuccessful) {
                error("Community benchmark request failed (${response.code})")
            }
            val payload = JSONObject(response.body?.string().orEmpty())
            SharedLapTrace(
                driverName = payload.optString("driverName", "Mad+ driver"),
                lapTimeMs = payload.getLong("lapTimeMs"),
                trace = LapTrace.fromJson(payload.getJSONObject("trace")),
            )
        }
    }

    suspend fun deleteMyTraces(context: Context): Long = withContext(Dispatchers.IO) {
        val account = SessionStore(context.applicationContext).load()
            ?: error("Sign in before deleting shared lap traces")
        http.newCall(
            Request.Builder()
                .url("${baseUrl(context)}/v1/telemetry/lap-traces/me")
                .header("Authorization", "Bearer ${account.accessToken}")
                .delete()
                .build(),
        ).execute().use { response ->
            if (!response.isSuccessful) {
                error("Lap trace deletion failed (${response.code})")
            }
            JSONObject(response.body?.string().orEmpty()).optLong("deleted")
        }
    }

    internal fun baseUrl(context: Context): String =
        (
            LobbyRealtimeConfig.load(context.applicationContext).websocketBaseUrl
                .trim()
                .takeIf { it.isNotEmpty() }
                ?: BuildConfig.DEFAULT_LOBBY_URL
            )
            .takeIf { it.isNotBlank() }
            ?.replaceFirst("wss://", "https://", ignoreCase = true)
            ?.replaceFirst("ws://", "http://", ignoreCase = true)
            ?.trimEnd('/')
            ?: error("Lobby server URL is not configured")

    private fun isSupportedBenchmarkTrack(trackId: String): Boolean =
        madcarTracks.any { it.id == trackId && !it.isPlaceholder }

    private val JSON = "application/json".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
}
