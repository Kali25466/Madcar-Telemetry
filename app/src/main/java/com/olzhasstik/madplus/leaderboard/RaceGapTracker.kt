package com.olzhasstik.madplus.leaderboard

import android.os.SystemClock
import com.olzhasstik.madplus.hub.telemetry.LapTracker
import com.olzhasstik.madplus.net.PhotonClassificationParser
import com.olzhasstik.madplus.net.TelemetryParser
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min















internal class RaceGapTracker {
    companion object {
        
        const val LAP_GAP_BASE = 1_000_000L
        private const val STALE_MS = 1_500L
        private const val FORGET_MS = 90_000L
        private const val MAX_GAP_MS = 99_999L
        private const val MIN_GAP_SPEED = 8f
        private const val MAX_PLAUSIBLE_SPEED = 250f
        private const val STEP_MARGIN_METERS = 4f
        private const val MIN_SAMPLES = 3
        
        
        
        
        private const val SWAP_HYSTERESIS_SECONDS = 0.15
        private const val HISTORY = 1024 
    }

    
    private class Car(val playerId: Int) {
        @Volatile var progress = 0.0
        @Volatile var lastDistance = 0f
        @Volatile var lastTimeMs = 0L
        @Volatile var ringLength = 0f
        @Volatile var speed = 0f
        @Volatile var outboundMs = 0L
        @Volatile var laps = 0
        @Volatile var samples = 0
        private val historyProgress = DoubleArray(HISTORY)
        private val historyTime = LongArray(HISTORY)
        @Volatile private var written = 0

        fun record(progress: Double, timeMs: Long) {
            val slot = written and (HISTORY - 1)
            historyProgress[slot] = progress
            historyTime[slot] = timeMs
            written += 1
            this.progress = progress
        }

        
        fun clearHistory() {
            written = 0
        }

        
        fun timeAt(target: Double): Long? {
            val total = written
            val count = min(total, HISTORY)
            if (count < 2) return null
            var newerProgress = Double.NaN
            var newerTime = 0L
            for (back in 1..count) {
                val slot = (total - back) and (HISTORY - 1)
                val sampleProgress = historyProgress[slot]
                val sampleTime = historyTime[slot]
                if (sampleProgress <= target) {
                    if (newerProgress.isNaN()) return sampleTime
                    val span = newerProgress - sampleProgress
                    val fraction = if (span > 1e-6) ((target - sampleProgress) / span).coerceIn(0.0, 1.0) else 0.0
                    return sampleTime + ((newerTime - sampleTime) * fraction).toLong()
                }
                newerProgress = sampleProgress
                newerTime = sampleTime
            }
            return null
        }
    }

    private val cars = ConcurrentHashMap<Int, Car>()

    
    private val order = ArrayList<Int>()

    @Volatile private var localPlayerId: Int? = null
    @Volatile private var hasBaseline = false

    









    @Volatile var authoritativeLocalId: Int? = null

    @Synchronized
    fun reset() {
        RaceStatsCollector.reset()
        cars.clear()
        order.clear()
        localPlayerId = null
        hasBaseline = false
    }

    fun setLocalPlayerId(playerId: Int?) {
        localPlayerId = playerId
    }

    




    @Synchronized
    fun lastDistance(playerId: Int, nowMs: Long): Float? =
        cars[playerId]?.takeIf {
            nowMs >= it.lastTimeMs && nowMs - it.lastTimeMs <= STALE_MS
        }?.lastDistance

    




    @Synchronized
    fun beginRace(nowMs: Long) {
        val local = freshLocal(nowMs) ?: return
        val ring = local.ringLength
        if (!ring.isFinite() || ring <= 0f) return
        for (car in cars.values) {
            if (car === local || nowMs < car.lastTimeMs ||
                nowMs - car.lastTimeMs > STALE_MS || car.ringLength != ring
            ) continue
            anchor(car, local, ring)
        }
        hasBaseline = true
    }

    
    fun onRaceStart() {
        RaceStatsCollector.start()
        beginRace(SystemClock.elapsedRealtime())
    }

    




    fun rebase() = beginRace(SystemClock.elapsedRealtime())

    




    @Synchronized
    fun diagnostics(entries: List<PhotonClassificationParser.Entry>, nowMs: Long): String {
        val tracked = cars.values
            .filter {
                nowMs >= it.lastTimeMs && nowMs - it.lastTimeMs <= STALE_MS &&
                    it.samples >= MIN_SAMPLES
            }
            .map { it.playerId }
            .sorted()
        val server = entries.map { it.playerId }.sorted()
        return buildString {
            append("cars ").append(tracked.size).append(' ').append(tracked)
            append(" local ").append(freshLocal(nowMs)?.playerId ?: -1)
            append(if (hasBaseline) " baseline" else " no-baseline")
            append(" | server ").append(entries.size).append(' ').append(server)
            append(" matched ").append(server.count { it in tracked })
        }
    }

    
    @Suppress("UNUSED_PARAMETER")
    fun alignLocalLap(playerId: Int, lapNumber: Int) = Unit

    



    @Synchronized
    fun localId(nowMs: Long): Int? = freshLocal(nowMs)?.playerId ?: localPlayerId

    private fun freshLocal(nowMs: Long): Car? {
        authoritativeLocalId?.let { id ->
            cars[id]?.takeIf {
                nowMs >= it.lastTimeMs && nowMs - it.lastTimeMs <= STALE_MS
            }?.let { return it }
        }
        var best: Car? = null
        for (car in cars.values) {
            if (car.outboundMs > 0L && nowMs >= car.outboundMs &&
                nowMs - car.outboundMs <= STALE_MS &&
                (best == null || car.playerId > best.playerId)
            ) {
                best = car
            }
        }
        if (best != null) return best
        return localPlayerId?.let { cars[it] }?.takeIf {
            nowMs >= it.lastTimeMs && nowMs - it.lastTimeMs <= STALE_MS
        }
    }

    
    private fun anchor(car: Car, local: Car, ring: Float) {
        val offset = lapOffset(car.lastDistance, local.lastDistance, ring)
        val laps = local.laps + offset
        if (laps == car.laps) return
        car.laps = laps
        car.clearHistory()
        car.record(laps.toDouble() * ring + car.lastDistance, car.lastTimeMs)
    }

    
    private fun lapOffset(distance: Float, reference: Float, ring: Float): Int = when {
        distance - reference > ring * 0.5f -> -1
        reference - distance > ring * 0.5f -> 1
        else -> 0
    }

    @Synchronized
    fun update(t: TelemetryParser.Telemetry, projected: LapTracker.TrackPosition?, nowMs: Long) {
        update(
            t.playerId, t.x, t.y, t.z, t.isLocalPlayer,
            t.velocityX, t.velocityY, t.velocityZ, projected, nowMs,
        )
    }

    @Synchronized
    fun update(
        playerId: Int,
        x: Float,
        y: Float,
        z: Float,
        isLocalPlayer: Boolean,
        velocityX: Float?,
        velocityY: Float?,
        velocityZ: Float?,
        projected: LapTracker.TrackPosition?,
        nowMs: Long,
    ) {
        if (projected == null) return
        val distance = projected.distanceFromFinish
        val ring = projected.ringLength
        if (!distance.isFinite() || !ring.isFinite() || ring <= 0f ||
            distance < 0f || distance >= ring || nowMs < 0L
        ) return

        val existing = cars[playerId]
        if (existing != null && nowMs <= existing.lastTimeMs) return
        val car: Car
        if (existing == null || nowMs - existing.lastTimeMs > FORGET_MS || existing.ringLength != ring) {
            car = Car(playerId)
            car.lastDistance = distance
            car.ringLength = ring
            car.lastTimeMs = nowMs
            cars[playerId] = car
            
            
            val local = freshLocal(nowMs)
            car.laps = if (local != null && local !== car && local.ringLength == ring) {
                local.laps + lapOffset(distance, local.lastDistance, ring)
            } else {
                0
            }
        } else {
            car = existing
            val silence = nowMs - car.lastTimeMs
            if (silence > STALE_MS) {
                car.clearHistory()
                car.samples = 0
                val local = freshLocal(nowMs)
                car.laps = if (local != null && local !== car && local.ringLength == ring) {
                    local.laps + lapOffset(distance, local.lastDistance, ring)
                } else {
                    0
                }
            } else {
                var delta = distance - car.lastDistance
                if (delta < -ring * 0.5f) {
                    car.laps++
                    delta += ring
                } else if (delta > ring * 0.5f) {
                    car.laps--
                    delta -= ring
                }
                val maxStep = STEP_MARGIN_METERS + MAX_PLAUSIBLE_SPEED * silence / 1000f
                if (abs(delta) > maxStep) return
                val wireSpeed = if (velocityX != null && velocityY != null && velocityZ != null) {
                    kotlin.math.sqrt(
                        velocityX * velocityX + velocityY * velocityY + velocityZ * velocityZ,
                    )
                } else {
                    null
                }
                if (wireSpeed != null && wireSpeed.isFinite() && wireSpeed in 0f..250f) {
                    
                    
                    car.speed = wireSpeed
                } else {
                    
                    
                    val dt = silence.coerceAtLeast(1L) / 1000f
                    val instantSpeed = delta / dt
                    if (instantSpeed in 0f..250f) car.speed = car.speed * 0.7f + instantSpeed * 0.3f
                }
            }
            car.lastDistance = distance
            car.ringLength = ring
            car.lastTimeMs = nowMs
        }
        if (isLocalPlayer) car.outboundMs = nowMs
        car.samples++
        car.record(car.laps.toDouble() * ring + distance, nowMs)
        RaceStatsCollector.onSample(playerId, car.laps, car.laps.toDouble() * ring + distance, nowMs)
    }

    




    @Synchronized
    fun gaps(
        entries: List<PhotonClassificationParser.Entry>,
        nowMs: Long,
    ): List<PhotonClassificationParser.Entry> {
        val localCandidate = freshLocal(nowMs)
        val referenceRing = localCandidate?.ringLength ?: cars.values
            .filter {
                nowMs >= it.lastTimeMs && nowMs - it.lastTimeMs <= STALE_MS &&
                    it.samples >= MIN_SAMPLES
            }
            .groupBy { it.ringLength }
            .maxByOrNull { it.value.size }
            ?.key ?: 0f
        val fresh = HashMap<Int, Car>()
        for (car in cars.values) {
            if (nowMs >= car.lastTimeMs &&
                nowMs - car.lastTimeMs <= STALE_MS &&
                car.samples >= MIN_SAMPLES &&
                car.ringLength == referenceRing
            ) {
                fresh[car.playerId] = car
            }
        }
        val ring = referenceRing
        val local = localCandidate?.takeIf { fresh.containsKey(it.playerId) }
        if (fresh.isEmpty() || ring <= 0f) {
            
            
            order.clear()
            return entries.mapIndexed { index, entry -> entry.copy(position = index + 1, gapMillis = null) }
        }

        
        
        val trustLaps = hasBaseline || local == null
        val effective = HashMap<Int, Double>(fresh.size * 2)
        for ((id, car) in fresh) {
            effective[id] = if (trustLaps) {
                car.progress
            } else {
                local!!.progress +
                    wrapMetres(car.lastDistance - local.lastDistance, ring)
            }
        }

        
        
        order.retainAll { fresh.containsKey(it) }
        for (id in fresh.keys) if (!order.contains(id)) order.add(id)
        var passes = 0
        var swapped = true
        while (swapped && passes <= order.size) {
            swapped = false
            passes++
            for (i in 0 until order.size - 1) {
                val ahead = order[i]
                val behind = order[i + 1]
                val speedRef = max(MIN_GAP_SPEED,
                    max(fresh.getValue(ahead).speed, fresh.getValue(behind).speed))
                val margin = speedRef * SWAP_HYSTERESIS_SECONDS
                if (effective.getValue(behind) > effective.getValue(ahead) + margin) {
                    order[i] = behind
                    order[i + 1] = ahead
                    swapped = true
                }
            }
        }

        val localIndex = if (local != null) order.indexOf(local.playerId) else -1
        val known = HashMap<Int, PhotonClassificationParser.Entry>(entries.size * 2)
        for (entry in entries) known[entry.playerId] = entry
        var matched = false
        val result = ArrayList<PhotonClassificationParser.Entry>(order.size + entries.size)
        for (index in order.indices) {
            val id = order[index]
            val car = fresh.getValue(id)
            val gap: Long? = when {
                local == null -> null
                index == localIndex -> 0L
                index < localIndex -> -gapMillis(car, local, effective, trustLaps, ring)
                else -> gapMillis(local, car, effective, trustLaps, ring)
            }
            val entry = known.remove(id)
            if (entry != null) matched = true
            result.add(
                entry?.copy(position = index + 1, gapMillis = gap)
                    ?: PhotonClassificationParser.Entry(index + 1, id, "", null, gap, false),
            )
        }
        
        
        
        if (matched) {
            for (entry in entries) {
                if (known.remove(entry.playerId) != null) {
                    result.add(entry.copy(position = result.size + 1, gapMillis = null))
                }
            }
        }
        return result
    }

    
    private fun wrapMetres(raw: Float, ring: Float): Double {
        var metres = raw.toDouble() % ring
        if (metres > ring * 0.5) metres -= ring
        if (metres < -ring * 0.5) metres += ring
        return metres
    }

    





    private fun gapMillis(
        leader: Car,
        chaser: Car,
        effective: Map<Int, Double>,
        trustLaps: Boolean,
        ring: Float,
    ): Long {
        val metres = (effective.getValue(leader.playerId) - effective.getValue(chaser.playerId))
            .coerceAtLeast(0.0)
        if (trustLaps) {
            val laps = (metres / ring).toLong()
            if (laps >= 1L) return LAP_GAP_BASE + min(laps, 99L)
        }
        val passedAt = if (trustLaps) leader.timeAt(leader.progress - metres) else null
        val millis = if (passedAt != null) {
            chaser.lastTimeMs - passedAt
        } else {
            (metres / max(MIN_GAP_SPEED, chaser.speed) * 1000.0).toLong()
        }
        return abs(millis).coerceIn(0L, MAX_GAP_MS)
    }
}
