package com.olzhasstik.madplus.hub.data

import android.content.Context
import android.util.Log
import com.olzhasstik.madplus.auth.AccountDataSync
import com.olzhasstik.madplus.auth.SessionStore
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt
import kotlin.math.sqrt
import java.util.concurrent.Executors
import java.util.UUID

/*
 * Sürüş oturumu geçmişi (Home > Last Session / Recent Telemetry).
 *
 * VPN oturumu = bir sürüş oturumu. İçinde:
 *   - her tamamlanan turun süresi
 *   - hangi pist, hangi araç
 *   - oturum başladığındaki kişisel rekor (delta için)
 *   - hareket halindeyken tam gaz / fren yüzdesi
 * Pist değişirse yeni oturum açılır. Hiç tur yoksa kaydedilmez.
 * Her turda cihaza yazılır; uygulama kapansa bile son hali kalır.
 */

data class DrivingSession(
    val id: Long,
    val trackId: String?,
    val startedAt: Long,
    val endedAt: Long,
    val carId: Int?,
    val lapsMs: List<Long>,
    val pbBeforeMs: Long?,
    val fullThrottlePct: Int?,
    val brakingPct: Int?,
    val accountId: String? = null,
) {
    val bestMs: Long? get() = lapsMs.minOrNull()

    /** Tur sürelerinin tutarlılığı (%). 3'ten az temiz tur varsa null. */
    val consistencyPct: Int?
        get() {
            val best = bestMs ?: return null
            // Kaza / pit turları tutarlılığı bozmasın.
            val clean = lapsMs.filter { it <= best * 13 / 10 }
            if (clean.size < 3) return null
            val mean = clean.average()
            val sd = sqrt(clean.sumOf { (it - mean) * (it - mean) } / clean.size)
            val cv = sd / mean
            return (100 - cv * 1000).roundToInt().coerceIn(0, 100)
        }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("trackId", trackId)
        .put("startedAt", startedAt)
        .put("endedAt", endedAt)
        .put("carId", carId)
        .put("laps", JSONArray(lapsMs))
        .put("pbBeforeMs", pbBeforeMs)
        .put("fullThrottlePct", fullThrottlePct)
        .put("brakingPct", brakingPct)
        .put("accountId", accountId)

    companion object {
        fun fromJson(o: JSONObject): DrivingSession {
            val laps = o.optJSONArray("laps")
            return DrivingSession(
                id = o.getLong("id"),
                trackId = o.optString("trackId").takeIf { it.isNotBlank() && it != "null" },
                startedAt = o.optLong("startedAt"),
                endedAt = o.optLong("endedAt"),
                carId = if (o.isNull("carId")) null else o.optInt("carId"),
                lapsMs = if (laps == null) emptyList() else List(laps.length()) { laps.getLong(it) },
                pbBeforeMs = if (o.isNull("pbBeforeMs")) null else o.optLong("pbBeforeMs"),
                fullThrottlePct = if (o.isNull("fullThrottlePct")) null else o.optInt("fullThrottlePct"),
                brakingPct = if (o.isNull("brakingPct")) null else o.optInt("brakingPct"),
                accountId = o.optString("accountId").takeIf { it.isNotBlank() && it != "null" },
            )
        }
    }
}

class SessionHistory(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("madplus_sessions", Context.MODE_PRIVATE)

    /** En yeni başta. */
    fun all(): List<DrivingSession> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { DrivingSession.fromJson(arr.getJSONObject(it)) }
        }.getOrElse { emptyList() }.sortedByDescending { it.endedAt }
    }

    @Synchronized
    fun upsert(s: DrivingSession) {
        val list = (all().filter { it.id != s.id } + s)
            .sortedByDescending { it.endedAt }
            .take(MAX)
        write(list)
    }

    @Synchronized
    fun forAccount(accountId: String): List<DrivingSession> =
        all().filter { it.accountId == null || it.accountId == accountId }

    @Synchronized
    fun merge(accountId: String, sessions: List<DrivingSession>) {
        val owned = all().map { session ->
            if (session.accountId == null && sessions.any { it.id == session.id }) {
                session.copy(accountId = accountId)
            } else {
                session
            }
        }
        val merged = (owned + sessions)
            .groupBy { it.id }
            .values
            .map { candidates -> candidates.maxBy { it.endedAt } }
            .sortedByDescending { it.endedAt }
            .take(MAX)
        write(merged)
    }

    private fun write(sessions: List<DrivingSession>) {
        val arr = JSONArray()
        sessions.forEach { arr.put(it.toJson()) }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    private companion object {
        const val KEY = "sessions"
        const val MAX = 20
    }
}

/** VPN servisinden beslenen canlı oturum kaydedici. */
object SessionRecorder {
    private data class RawGearShift(
        val distance: Float,
        val elapsed: Float,
        val fromGear: Int,
        val toGear: Int,
        val speedKmh: Float,
        val rpm: Float?,
    )

    private data class PendingTrace(
        val sessionId: Long,
        val trackId: String,
        val carId: Int?,
        val lapTimeMs: Long,
        val previousBestTraceMs: Long,
        val samples: List<Live.RawLapSample>,
        val gearShifts: List<RawGearShift>,
    )

    private class Live(val id: Long, val accountId: String?) {
        var trackId: String? = null
        var carId: Int? = null
        val laps = ArrayList<Long>()
        var lastLapAt = 0L
        var pbBefore: Long? = null
        var samples = 0L
        var full = 0L
        var braking = 0L
        var previousFraction: Float? = null
        var captureArmed = false
        var pendingLapMs: Long? = null
        var lapSamples = ArrayList<RawLapSample>()
        var gearShifts = ArrayList<RawGearShift>()
        var lastGear: Int? = null
        var bestTraceMs = Long.MAX_VALUE

        data class RawLapSample(
            val distance: Float,
            val elapsed: Float,
            val x: Float,
            val y: Float,
            val z: Float,
            val speedKmh: Float,
            val rpm: Float,
            val throttle: Float,
            val brake: Float,
            val gear: Int,
            val steering: Float,
        )

        fun snapshot() = DrivingSession(
            id = id,
            trackId = trackId,
            startedAt = id,
            endedAt = System.currentTimeMillis(),
            carId = carId,
            lapsMs = laps.toList(),
            pbBeforeMs = pbBefore,
            fullThrottlePct = if (samples >= 50) (full * 100 / samples).toInt() else null,
            brakingPct = if (samples >= 50) (braking * 100 / samples).toInt() else null,
            accountId = accountId,
        )
    }

    private val lock = Any()
    private val traceWriter = Executors.newSingleThreadExecutor()
    private var live: Live? = null

    fun start(context: Context) = synchronized(lock) {
        live = newLive(context)
    }

    /** Su an kayitta olan oturumun id'si; popup'lardaki session code buradan uretilir. */
    fun currentSessionId(): Long? = synchronized(lock) { live?.id }

    /** Yerel oyuncunun her telemetri örneği. Sadece hareket halindeyken sayılır. */
    fun onSample(
        context: Context,
        trackId: String?,
        carId: Int?,
        distance: Float?,
        gameClock: Float,
        x: Float,
        y: Float,
        z: Float,
        speedMs: Float,
        rpm: Int?,
        gear: Int?,
        throttle: Float,
        brake: Float,
        steering: Float,
        manualGearCaptureEnabled: Boolean = false,
    ) {
        var pendingTrace: PendingTrace? = null
        var manualLap: ManualGearLap? = null
        synchronized(lock) {
            var l = live ?: return
            if (!speedMs.isFinite() || speedMs !in 0f..140f ||
                !throttle.isFinite() || !brake.isFinite() ||
                !steering.isFinite() || (rpm != null && rpm < 0) ||
                (gear != null && gear !in -1..15)
            ) return
            if (carId != null && l.carId != null && l.carId != carId) {
                l = rollover(context, l)
            }
            if (speedMs >= 2f) {
                l.samples++
                if (throttle >= 0.95f) l.full++
                if (brake >= 0.1f) l.braking++
            }
            if (trackId == null || distance == null || !distance.isFinite() ||
                !gameClock.isFinite() || !x.isFinite() || !y.isFinite() || !z.isFinite()
            ) return
            if (l.trackId != null && l.trackId != trackId) {
                l.previousFraction = null
                l.captureArmed = false
                l.pendingLapMs = null
                l.lapSamples.clear()
                l.gearShifts.clear()
                l.lastGear = null
                return
            }
            if (l.trackId == null) l.trackId = trackId
            if (carId != null) l.carId = carId

            val fraction = distance.coerceIn(0f, 1f)
            val previousFraction = l.previousFraction
            val crossedFinish = previousFraction != null &&
                previousFraction > 0.8f && fraction < 0.2f
            if (crossedFinish) {
                val lapMs = l.pendingLapMs
                if (l.captureArmed && manualGearCaptureEnabled && lapMs != null &&
                    l.lapSamples.isNotEmpty()
                ) {
                    val firstElapsed = l.lapSamples.first().elapsed
                    manualLap = ManualGearLap(
                        id = UUID.randomUUID().toString(),
                        trackId = trackId,
                        carId = l.carId ?: carId,
                        lapTimeMs = lapMs,
                        recordedAtMs = System.currentTimeMillis(),
                        samples = l.lapSamples.map { sample ->
                            ManualGearLapSample(
                                distance = sample.distance,
                                elapsedSeconds = (sample.elapsed - firstElapsed).coerceAtLeast(0f),
                                x = sample.x,
                                y = sample.y,
                                z = sample.z,
                                speedKmh = sample.speedKmh,
                                rpm = sample.rpm,
                                throttle = sample.throttle,
                                brake = sample.brake,
                                gear = sample.gear,
                                steering = sample.steering,
                            )
                        },
                        shifts = l.gearShifts.map { shift ->
                            ManualGearLapShift(
                                distance = shift.distance,
                                elapsedSeconds = (shift.elapsed - firstElapsed).coerceAtLeast(0f),
                                fromGear = shift.fromGear,
                                toGear = shift.toGear,
                                speedKmh = shift.speedKmh,
                                rpm = shift.rpm,
                            )
                        },
                    )
                }
                if (l.captureArmed && lapMs != null && lapMs < l.bestTraceMs) {
                    pendingTrace = PendingTrace(
                        sessionId = l.id,
                        trackId = trackId,
                        carId = l.carId ?: carId,
                        lapTimeMs = lapMs,
                        previousBestTraceMs = l.bestTraceMs,
                        samples = l.lapSamples.toList(),
                        gearShifts = l.gearShifts.toList(),
                    )
                    l.bestTraceMs = lapMs
                }
                l.lapSamples.clear()
                l.gearShifts.clear()
                l.captureArmed = true
                l.pendingLapMs = null
                l.lastGear = gear
            }
            if (l.captureArmed && !crossedFinish && gear != null) {
                val previousGear = l.lastGear
                if (previousGear != null && previousGear != gear) {
                    if (l.gearShifts.size >= MAX_GEAR_SHIFTS) {
                        l.lapSamples.clear()
                        l.gearShifts.clear()
                        l.captureArmed = false
                        Log.w("MadPlusLapTrace", "Discarded lap with too many gear shifts")
                    } else {
                        l.gearShifts += RawGearShift(
                            distance = fraction,
                            elapsed = gameClock,
                            fromGear = previousGear,
                            toGear = gear,
                            speedKmh = (speedMs * 3.6f).coerceIn(0f, 500f),
                            rpm = rpm?.coerceAtMost(100_000)?.toFloat(),
                        )
                    }
                }
                l.lastGear = gear
            }
            if (l.captureArmed && l.lapSamples.size < MAX_RAW_LAP_SAMPLES) {
                val last = l.lapSamples.lastOrNull()
                if (last != null && last.distance - fraction > 0.05f) {
                    l.lapSamples.clear()
                    l.gearShifts.clear()
                    l.captureArmed = false
                    l.lastGear = gear
                } else if (last != null &&
                    (fraction - last.distance > 0.05f || gameClock + 0.001f < last.elapsed)
                ) {
                    l.lapSamples.clear()
                    l.gearShifts.clear()
                    l.captureArmed = false
                    l.lastGear = gear
                } else if (last != null && fraction <= last.distance) {
                    l.previousFraction = fraction
                    return
                } else if (rpm != null && gear != null) {
                    l.lapSamples += Live.RawLapSample(
                        distance = fraction,
                        elapsed = gameClock,
                        x = x,
                        y = y,
                        z = z,
                        speedKmh = (speedMs * 3.6f).coerceIn(0f, 500f),
                        rpm = (rpm ?: 0).coerceAtMost(100_000).toFloat(),
                        throttle = throttle.coerceIn(0f, 1f),
                        brake = brake.coerceIn(0f, 1f),
                        gear = gear ?: 0,
                        steering = steering.coerceIn(-1f, 1f),
                    )
                }
            }
            l.previousFraction = fraction
        }
        pendingTrace?.let { candidate ->
            traceWriter.execute {
                try {
                    val trace = createTrace(candidate)
                    if (trace == null) {
                        restoreTraceCandidate(candidate)
                    } else {
                        LapTraceStore.save(context, trace)
                    }
                } catch (error: Exception) {
                    restoreTraceCandidate(candidate)
                    Log.e("MadPlusLapTrace", "Unable to persist local lap trace", error)
                }
            }
        }
        manualLap?.let { candidate ->
            traceWriter.execute {
                try {
                    ManualGearLapStore.save(context, candidate)
                } catch (error: Exception) {
                    Log.e("MadPlusManualGear", "Unable to save manual lap JSON", error)
                }
            }
        }
    }

    private fun restoreTraceCandidate(candidate: PendingTrace) = synchronized(lock) {
        live?.takeIf {
            it.id == candidate.sessionId && it.bestTraceMs == candidate.lapTimeMs
        }?.let { it.bestTraceMs = candidate.previousBestTraceMs }
    }

    /** Tamamlanan her tur. */
    fun onLap(context: Context, trackId: String?, seconds: Float, carId: Int?) {
        val ms = (seconds * 1000).toLong()
        if (ms < 10_000) return
        val snap = synchronized(lock) {
            var l = live ?: newLive(context).also { live = it }
            if (trackId != null && l.trackId != null && l.trackId != trackId) {
                // Pist değişti: eski oturumu kapat, yenisini aç.
                if (l.laps.isNotEmpty()) {
                    val previous = l.snapshot()
                    SessionHistory(context).upsert(previous)
                    traceWriter.execute {
                        LapTraceSharing.uploadSessionBest(context, previous.id)
                        AccountDataSync.schedule(context)
                    }
                }
                l = newLive(context).also { live = it }
            }
            if (carId != null && l.carId != null && l.carId != carId) {
                // Arac degisti: tur yeni arabaya yazilsin, eski oturum kendi arabasiyla kalsin.
                l = rollover(context, l)
            }
            if (l.trackId == null && trackId != null) {
                l.trackId = trackId
                l.pbBefore = personalBest(context, trackId)
            }
            if (carId != null) l.carId = carId
            // Tur hem oyun RPC'sinden hem lap tracker'dan gelebilir: ayni turu iki kez sayma.
            val now = System.currentTimeMillis()
            val lastMs = l.laps.lastOrNull()
            if (lastMs != null && now - l.lastLapAt < 8_000 && kotlin.math.abs(lastMs - ms) < 1_500) {
                return
            }
            l.lastLapAt = now
            l.laps += ms
            l.pendingLapMs = ms
            l.snapshot()
        }
        SessionHistory(context).upsert(snap)
    }

    fun end(context: Context) {
        val snap = synchronized(lock) {
            val l = live
            live = null
            l?.takeIf { it.laps.isNotEmpty() }?.snapshot()
        }
        snap?.let {
            SessionHistory(context).upsert(it)
            traceWriter.execute {
                LapTraceSharing.uploadSessionBest(context, it.id)
                AccountDataSync.schedule(context)
            }
        }
    }

    /**
     * Arac degisti (ayni lobide): eski oturumu kapat, ayni pistte yeni oturum ac.
     * Boylece her oturumda tek arac olur ve turlar yanlis sinifa yazilmaz. lock icinden cagrilir.
     */
    private fun rollover(context: Context, old: Live): Live {
        if (old.laps.isNotEmpty()) {
            val previous = old.snapshot()
            SessionHistory(context).upsert(previous)
            traceWriter.execute {
                LapTraceSharing.uploadSessionBest(context, previous.id)
                AccountDataSync.schedule(context)
            }
        }
        val fresh = newLive(context)
        fresh.trackId = old.trackId
        fresh.pbBefore = old.trackId?.let { personalBest(context, it) }
        live = fresh
        return fresh
    }

    private fun personalBest(context: Context, trackId: String): Long? {
        val accountId = runCatching { SessionStore(context).load()?.accountId }.getOrNull() ?: return null
        return TrackRecordsStore(context).personalBests(accountId)
            .firstOrNull { it.trackId == trackId }?.timeMillis
    }

    private fun newLive(context: Context) = Live(
        System.currentTimeMillis(),
        runCatching { SessionStore(context).load()?.accountId }.getOrNull(),
    )

    private fun createTrace(candidate: PendingTrace): LapTrace? {
        val raw = candidate.samples
        val lapTimeMs = candidate.lapTimeMs
        if (raw.size < MIN_RAW_LAP_SAMPLES ||
            raw.first().distance > 0.08f ||
            raw.last().distance < 0.92f ||
            raw.last().elapsed <= raw.first().elapsed
        ) return null
        val duration = lapTimeMs / 1000f
        val firstElapsed = raw.first().elapsed
        var rightIndex = 0
        val samples = List(TRACE_SAMPLE_COUNT) { index ->
            val distance = index / (TRACE_SAMPLE_COUNT - 1f)
            while (rightIndex < raw.lastIndex && raw[rightIndex].distance < distance) {
                rightIndex++
            }
            val right = raw[rightIndex]
            val left = raw[(rightIndex - 1).coerceAtLeast(0)]
            val span = right.distance - left.distance
            val ratio = if (span > 0f) ((distance - left.distance) / span).coerceIn(0f, 1f) else 0f
            fun lerp(a: Float, b: Float) = a + (b - a) * ratio
            LapTraceSample(
                distance = distance,
                elapsedSeconds = ((lerp(left.elapsed, right.elapsed) - firstElapsed) /
                    (raw.last().elapsed - firstElapsed) * duration).coerceIn(0f, duration),
                x = lerp(left.x, right.x),
                y = lerp(left.y, right.y),
                z = lerp(left.z, right.z),
                speedKmh = lerp(left.speedKmh, right.speedKmh),
                rpm = lerp(left.rpm, right.rpm),
                throttle = lerp(left.throttle, right.throttle),
                brake = lerp(left.brake, right.brake),
                gear = if (ratio < 0.5f) left.gear else right.gear,
                steering = lerp(left.steering, right.steering),
            )
        }
        val gearShifts = candidate.gearShifts.map { shift ->
            LapGearShift(
                distance = shift.distance.coerceIn(0f, 1f),
                elapsedSeconds = ((shift.elapsed - firstElapsed) /
                    (raw.last().elapsed - firstElapsed) * duration).coerceIn(0f, duration),
                fromGear = shift.fromGear,
                toGear = shift.toGear,
                speedKmh = shift.speedKmh,
                rpm = shift.rpm,
            )
        }
        return LapTrace(
            candidate.sessionId,
            candidate.trackId,
            candidate.carId,
            lapTimeMs,
            samples,
            gearShifts,
            modded = com.olzhasstik.madplus.net.PhotonModDetector.status(),
        )
    }

    private const val MAX_RAW_LAP_SAMPLES = 12_000
    private const val MAX_GEAR_SHIFTS = 512
    private const val MIN_RAW_LAP_SAMPLES = 50
    private const val TRACE_SAMPLE_COUNT = 512
}
