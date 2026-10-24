package com.olzhasstik.madplus.leaderboard

import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Collects per-driver race statistics from the same telemetry that feeds [RaceGapTracker]:
 *  - lap times (consistency), measured between consecutive line crossings of that car,
 *  - overtakes / times overtaken (a decisive change of who is ahead of whom).
 *
 * Everything here is an estimate made from what this phone can see, so it is sent to the
 * server as-is and cross-checked there against the other reporters of the same race.
 * Nothing is collected before the race start ([start]) and sampling stops shortly after
 * the first result event ([markFinish]) so the cool-down lap does not count.
 */
internal object RaceStatsCollector {

    data class DriverStats(
        val lapTimesMs: List<Long>,
        val overtakes: Int,
        val overtaken: Int,
    )

    private const val STALE_MS = 1_500L
    /** A pass only counts when the order flips by more than this (about 1.5 car lengths each way). */
    private const val MARGIN_METERS = 6.0
    private const val MIN_LAP_MS = 8_000L
    private const val MAX_LAPS = 40
    private const val AFTER_FINISH_MS = 45_000L
    private const val RESTART_GUARD_MS = 90_000L
    /** Safety net: a race that never reported a result stops counting as live after this long. */
    private const val MAX_RACE_MS = 3 * 60 * 60 * 1000L

    private class Car {
        var laps = Int.MIN_VALUE
        var lastLapAt = -1L
        var progress = 0.0
        var prevProgress = 0.0
        var updatedAt = 0L
        var prevUpdatedAt = 0L
        var speed = 0.0
        val lapTimes = ArrayList<Long>()
        var overtakes = 0
        var overtaken = 0
    }

    private val cars = HashMap<Int, Car>()

    /** pair key -> true when the lower player id is ahead */
    private val lowAhead = HashMap<Long, Boolean>()
    private var active = false
    private var startedAt = 0L
    private var stopAt = 0L

    @Synchronized
    fun start() {
        val now = SystemClock.elapsedRealtime()
        if (active && stopAt == 0L && now - startedAt < RESTART_GUARD_MS) return
        cars.clear()
        lowAhead.clear()
        active = true
        startedAt = now
        stopAt = 0L
    }

    @Synchronized
    fun reset() {
        cars.clear()
        lowAhead.clear()
        active = false
        stopAt = 0L
    }

    /** First result event: keep sampling a little longer for the cars still racing, then stop. */
    @Synchronized
    fun markFinish(nowMs: Long) {
        if (active && stopAt == 0L) stopAt = nowMs + AFTER_FINISH_MS
    }

    /** A race has started and no result event has arrived yet (used for the "in race" status dot). */
    @Synchronized
    fun inRace(): Boolean = active && stopAt == 0L &&
        SystemClock.elapsedRealtime() - startedAt < MAX_RACE_MS

    @Synchronized
    fun snapshot(): Map<Int, DriverStats> {
        if (!active) return emptyMap()
        val out = HashMap<Int, DriverStats>(cars.size * 2)
        for ((id, car) in cars) {
            out[id] = DriverStats(car.lapTimes.toList(), car.overtakes, car.overtaken)
        }
        return out
    }

    @Synchronized
    fun onSample(playerId: Int, laps: Int, totalMeters: Double, nowMs: Long) {
        if (!active) return
        if (stopAt != 0L && nowMs > stopAt) return
        if (!totalMeters.isFinite()) return

        val car = cars.getOrPut(playerId) { Car() }

        var jumped = false
        if (car.updatedAt != 0L) {
            val dt = nowMs - car.updatedAt
            if (dt in 1L..500L) {
                val step = totalMeters - car.progress
                // 250 m/s is faster than any car; more means the lap counter was re-anchored.
                if (abs(step) > 250.0 * dt / 1000.0 + 4.0) jumped = true
                else if (step >= 0.0) car.speed = step / (dt / 1000.0)
            } else if (dt > STALE_MS) {
                jumped = true
            }
        }
        if (jumped) {
            forgetPairs(playerId)
            car.lastLapAt = -1L
            car.speed = 0.0
        }

        // lap crossings
        if (car.laps == Int.MIN_VALUE || jumped) {
            car.laps = laps
        } else if (laps == car.laps + 1) {
            if (car.lastLapAt >= 0L) {
                val time = nowMs - car.lastLapAt
                if (time >= MIN_LAP_MS && car.lapTimes.size < MAX_LAPS) car.lapTimes.add(time)
            }
            car.lastLapAt = nowMs
            car.laps = laps
        } else if (laps != car.laps) {
            car.laps = laps
            car.lastLapAt = -1L
        }

        car.prevProgress = car.progress
        car.prevUpdatedAt = car.updatedAt
        car.progress = totalMeters
        car.updatedAt = nowMs
        if (jumped) return

        // overtakes: compare with every other car, both projected to the same instant
        for ((otherId, other) in cars) {
            if (otherId == playerId || other.updatedAt == 0L) continue
            val age = nowMs - other.updatedAt
            if (age < 0L || age > STALE_MS) continue
            val otherNow = other.progress + other.speed * (age / 1000.0)
            val diff = totalMeters - otherNow
            if (abs(diff) < MARGIN_METERS) continue

            val low = min(playerId, otherId)
            val high = max(playerId, otherId)
            val key = (low.toLong() shl 32) or (high.toLong() and 0xFFFFFFFFL)
            val lowIsAhead = if (playerId == low) diff > 0.0 else diff < 0.0
            val previous = lowAhead.put(key, lowIsAhead)
            if (previous != null && previous != lowIsAhead) {
                if (diff > 0.0) {
                    car.overtakes++
                    other.overtaken++
                } else {
                    other.overtakes++
                    car.overtaken++
                }
            }
        }
    }

    private fun forgetPairs(playerId: Int) {
        val iterator = lowAhead.keys.iterator()
        while (iterator.hasNext()) {
            val key = iterator.next()
            val low = (key shr 32).toInt()
            val high = key.toInt()
            if (low == playerId || high == playerId) iterator.remove()
        }
    }
}
