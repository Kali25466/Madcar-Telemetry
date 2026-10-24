package com.olzhasstik.madplus.hub.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olzhasstik.madplus.hub.telemetry.LapTracker
import java.util.concurrent.ConcurrentHashMap

/**
 * Where every car is right now, for the Live race screen. Cars are only recorded while that screen
 * is open ([watching]), so it costs nothing the rest of the time. Everything stays on this phone.
 */
object LiveRaceBoard {
    class CarView(val id: Int, val x: Float, val z: Float, val speedKmh: Float, val local: Boolean, val ageMs: Long)

    private class Car {
        @Volatile var x = 0f
        @Volatile var z = 0f
        @Volatile var speedKmh = 0f
        @Volatile var seenAt = 0L
        @Volatile var local = false
    }

    private const val MAX_CARS = 64

    private val holders = java.util.concurrent.atomic.AtomicInteger(0)

    /** True while the Live race screen or a broadcast needs the cars recorded. */
    val watching: Boolean get() = holders.get() > 0

    fun acquire() { holders.incrementAndGet() }

    fun release() {
        if (holders.updateAndGet { if (it > 0) it - 1 else 0 } == 0) clear()
    }

    /** Lap numbers and times, refreshed by the service while the screen is open. */
    var timing by mutableStateOf<LapTracker.TimingSnapshot?>(null)

    private val cars = ConcurrentHashMap<Int, Car>()

    fun onPose(id: Int, x: Float, z: Float, speedKmh: Float, local: Boolean, nowMs: Long) {
        if (!watching) return
        val car = cars[id] ?: run {
            if (cars.size >= MAX_CARS) return
            cars.getOrPut(id) { Car() }
        }
        car.x = x
        car.z = z
        car.speedKmh = if (speedKmh.isFinite()) speedKmh else 0f
        car.seenAt = nowMs
        car.local = local
    }

    /** Cars heard from within [maxAgeMs]. */
    fun snapshot(nowMs: Long, maxAgeMs: Long = 3_000L): List<CarView> =
        cars.entries.mapNotNull { (id, c) ->
            val age = nowMs - c.seenAt
            if (age > maxAgeMs) null else CarView(id, c.x, c.z, c.speedKmh, c.local, age)
        }

    fun clear() {
        cars.clear()
        timing = null
    }
}
