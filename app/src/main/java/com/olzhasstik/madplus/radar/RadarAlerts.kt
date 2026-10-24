package com.olzhasstik.madplus.radar

import kotlin.math.abs
import kotlin.math.hypot


internal class RadarAlerts {
    companion object {
        const val DEFAULT_NEARBY_RANGE_METERS = 22f
        const val MIN_NEARBY_RANGE_METERS = 8f
        const val MAX_NEARBY_RANGE_METERS = RadarTracker.RANGE
        private const val NEARBY_RELEASE_MARGIN_METERS = 3f
        const val YELLOW_ALERT_METERS = 18f
        private const val YELLOW_RELEASE_METERS = 20f
        const val RED_ALERT_METERS = 6f
        private const val RED_RELEASE_METERS = 7.5f
    }

    enum class Direction { FRONT, RIGHT, REAR, LEFT }
    enum class Level { OFF, YELLOW, RED }
    class State(var visible: Boolean, val lights: Array<Level>)
    private val levels = Array(4) { Level.OFF }
    private val nearest = FloatArray(4)
    private val state = State(true, levels)
    private var nearby = false

    fun update(
        frame: RadarTracker.Frame,
        onlyNearby: Boolean,
        editing: Boolean,
        nearbyRangeMeters: Float = DEFAULT_NEARBY_RANGE_METERS,
    ): State {
        val nearbyRange = (if (nearbyRangeMeters.isFinite()) nearbyRangeMeters
        else DEFAULT_NEARBY_RANGE_METERS).coerceIn(MIN_NEARBY_RANGE_METERS, MAX_NEARBY_RANGE_METERS)
        var nearbyContact = false
        for (index in nearest.indices) nearest[index] = Float.POSITIVE_INFINITY
        if (frame.hasLocal) {
            for (contact in frame.contacts) {
                val right = contact.right
                val forward = contact.forward
                if (!right.isFinite() || !forward.isFinite() || contact.alpha <= 0.2f) continue
                val distance = hypot(right, forward)
                val nearbyReleaseRange = minOf(
                    MAX_NEARBY_RANGE_METERS,
                    nearbyRange + NEARBY_RELEASE_MARGIN_METERS,
                )
                if (distance <= if (nearby) nearbyReleaseRange else nearbyRange) {
                    nearbyContact = true
                }
                if (contact.alpha < 0.99f) continue
                val rightAbs = abs(right)
                val forwardAbs = abs(forward)
                if (forward >= 0f && forwardAbs >= rightAbs * 0.75f && distance < nearest[0]) {
                    nearest[0] = distance
                }
                if (right >= 0f && rightAbs >= forwardAbs * 0.75f && distance < nearest[1]) {
                    nearest[1] = distance
                }
                if (forward < 0f && forwardAbs >= rightAbs * 0.75f && distance < nearest[2]) {
                    nearest[2] = distance
                }
                if (right < 0f && rightAbs >= forwardAbs * 0.75f && distance < nearest[3]) {
                    nearest[3] = distance
                }
            }
        }
        nearby = nearbyContact
        for (direction in 0..3) {
            val previous = levels[direction]
            val distance = nearest[direction]
            levels[direction] = when {
                distance <= if (previous == Level.RED) RED_RELEASE_METERS else RED_ALERT_METERS ->
                    Level.RED
                distance <= if (previous != Level.OFF) YELLOW_RELEASE_METERS else YELLOW_ALERT_METERS ->
                    Level.YELLOW
                else -> Level.OFF
            }
        }
        state.visible = editing || !onlyNearby || nearby
        return state
    }
}
