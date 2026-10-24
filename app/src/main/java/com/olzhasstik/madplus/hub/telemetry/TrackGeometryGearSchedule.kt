package com.olzhasstik.madplus.hub.telemetry

import com.olzhasstik.madplus.hub.data.CarCatalog
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.min
import kotlin.math.sqrt

object TrackGeometryGearSchedule {
    private const val CURVATURE_WINDOW = 2
    private const val GRAVITY = 9.81f
    // Conservative defaults; replace with measured tire grip and per-car ratios when available.
    private const val LATERAL_ACCELERATION_G = 1.3f

    private data class CarSetup(
        val maximumRawGear: Int,
        val topSpeedKmh: Float,
        val gearSpeedLimitsKmh: FloatArray,
    )

    private val setups = mapOf(
        CarCatalog.CarClass.F1_1991 to CarSetup(
            maximumRawGear = 5,
            topSpeedKmh = 250f,
            gearSpeedLimitsKmh = floatArrayOf(65f, 95f, 130f, 165f, 210f, 250f),
        ),
        CarCatalog.CarClass.F1_2004 to CarSetup(
            maximumRawGear = 6,
            topSpeedKmh = 370f,
            gearSpeedLimitsKmh = floatArrayOf(85f, 125f, 170f, 220f, 275f, 325f, 370f),
        ),
    )
    private data class Schedule(val finishDistance: Float, val gears: IntArray)

    private val schedules = HashMap<Pair<String, CarCatalog.CarClass>, Schedule>()

    @Synchronized
    fun preferredGear(
        trackId: String?,
        distanceFraction: Float,
        carClass: CarCatalog.CarClass?,
    ): Int? {
        if (trackId.isNullOrBlank() || !distanceFraction.isFinite() ||
            distanceFraction !in 0f..1f
        ) return null
        val selectedClass = carClass ?: return null
        val setup = setups[selectedClass] ?: return null
        val ref = trackTimingRefs[trackId] ?: return null
        val key = trackId to selectedClass
        val schedule = schedules[key] ?: buildSchedule(ref, setup).also { schedules[key] = it }
        val gears = schedule.gears
        val distance = (schedule.finishDistance + distanceFraction * ref.ringLength) % ref.ringLength
        var low = 0
        var high = ref.centerline.lastIndex
        while (low <= high) {
            val middle = (low + high) ushr 1
            if (ref.centerline[middle].dist < distance) {
                low = middle + 1
            } else {
                high = middle - 1
            }
        }
        val nearestIndex = listOf(
            (low - 1).coerceAtLeast(0),
            low.coerceAtMost(ref.centerline.lastIndex),
            0,
            ref.centerline.lastIndex,
        ).distinct().minBy { index ->
            abs(ref.signedDistance(distance, ref.centerline[index].dist))
        }
        return gears[nearestIndex]
    }

    private fun buildSchedule(ref: TrackTimingRef, setup: CarSetup): Schedule {
        val points = ref.centerline
        val finishX = (ref.finish.a.x + ref.finish.b.x) * 0.5f
        val finishZ = (ref.finish.a.y + ref.finish.b.y) * 0.5f
        val finishDistance = ref.project(finishX, finishZ)?.distance
            ?: error("Unable to project finish line onto track centerline")
        val gears = IntArray(points.size) { index ->
            val before = points[(index - CURVATURE_WINDOW + points.size) % points.size]
            val after = points[(index + CURVATURE_WINDOW) % points.size]
            val center = points[index]
            val firstX = center.x - before.x
            val firstZ = center.z - before.z
            val secondX = after.x - center.x
            val secondZ = after.z - center.z
            val cross = firstX * secondZ - firstZ * secondX
            val dot = firstX * secondX + firstZ * secondZ
            val angle = abs(atan2(cross, dot))
            val arcSpan = abs(ref.signedDistance(before.dist, after.dist))
            val radius = if (angle < 0.001f || arcSpan <= 0f) {
                Float.POSITIVE_INFINITY
            } else {
                arcSpan / angle
            }
            val cornerSpeed = if (radius.isFinite()) {
                sqrt(LATERAL_ACCELERATION_G * GRAVITY * radius) * 3.6f
            } else {
                setup.topSpeedKmh
            }
            val targetSpeed = min(cornerSpeed, setup.topSpeedKmh)
            val physicalGear = setup.gearSpeedLimitsKmh.indexOfFirst { targetSpeed <= it }
                .takeIf { it >= 0 } ?: setup.gearSpeedLimitsKmh.lastIndex
            physicalGear.coerceAtMost(setup.maximumRawGear)
        }
        return Schedule(finishDistance, gears)
    }
}
