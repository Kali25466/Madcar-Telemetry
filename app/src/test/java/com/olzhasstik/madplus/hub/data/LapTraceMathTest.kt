package com.olzhasstik.madplus.hub.data

import kotlin.test.Test
import kotlin.test.assertEquals

class LapTraceMathTest {
    @Test
    fun comparesElapsedTimeAtMatchingDistanceWhenTraceSpacingDiffers() {
        val local = listOf(sample(0f, 0f), sample(0.5f, 10f), sample(1f, 20f))
        val benchmark = listOf(sample(0f, 0f), sample(0.25f, 4f), sample(1f, 16f))

        val delta = lapTimeDeltaByDistance(local, benchmark)

        assertEquals(listOf(0f to 0f, 0.5f to 2f, 1f to 4f), delta)
    }

    @Test
    fun doesNotProduceDeltaWhenBenchmarkHasNoSamples() {
        assertEquals(emptyList(), lapTimeDeltaByDistance(listOf(sample(0f, 1f)), emptyList()))
    }

    @Test
    fun keepsEveryObservedGearChangeAtItsCapturedDistance() {
        val samples = listOf(
            sample(0f, 0f).copy(gear = 2),
            sample(0.2f, 4f).copy(gear = 3),
            sample(0.4f, 8f).copy(gear = 4),
            sample(0.6f, 12f).copy(gear = 4),
            sample(0.8f, 16f).copy(gear = 3),
        )

        val shifts = detectLapGearShifts(samples)

        assertEquals(listOf(0.2f, 0.4f, 0.8f), shifts.map { it.distance })
        assertEquals(listOf(2 to 3, 3 to 4, 4 to 3), shifts.map { it.fromGear to it.toGear })
    }

    private fun sample(distance: Float, elapsed: Float) = LapTraceSample(
        distance = distance,
        elapsedSeconds = elapsed,
        x = distance,
        y = 0f,
        z = 0f,
        speedKmh = 100f,
        rpm = 8_000f,
        throttle = 1f,
        brake = 0f,
        gear = 5,
        steering = 0f,
    )
}
