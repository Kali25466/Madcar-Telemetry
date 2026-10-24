package com.olzhasstik.madplus.net

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

internal class BoostController(
    private val rampDurationMs: Long = 1_500L,
    private val maximumMultiplier: Float = 2.5f,
    private val minimumSpeed: Float = 3f,
    private val maximumInputSpeed: Float = 103f,
    private val maximumBoostedSpeed: Float = 103f,
) {
    data class Velocity(val x: Float, val y: Float, val z: Float)

    private var boostStartedAtMs: Long? = null
    private var startingSpeed: Float? = null

    @Synchronized
    fun apply(
        velocityX: Float,
        velocityY: Float,
        velocityZ: Float,
        throttle: Float,
        brake: Float,
        direction: Int,
        engineRunning: Boolean,
        active: Boolean,
        nowMs: Long,
    ): Velocity? {
        val speed = sqrt(velocityX * velocityX + velocityY * velocityY + velocityZ * velocityZ)
        if (!active || !engineRunning || direction != 1 ||
            !throttle.isFinite() || throttle !in MINIMUM_THROTTLE..1f ||
            !brake.isFinite() || brake !in 0f..MAXIMUM_BRAKE ||
            !velocityX.isFinite() || !velocityY.isFinite() || !velocityZ.isFinite() ||
            !speed.isFinite() || speed !in minimumSpeed..maximumInputSpeed
        ) {
            reset()
            return null
        }

        if (boostStartedAtMs == null) {
            boostStartedAtMs = nowMs
            startingSpeed = speed
        }
        val startTime = boostStartedAtMs ?: return null
        val initialSpeed = startingSpeed ?: return null
        val elapsed = (nowMs - startTime).coerceAtLeast(0L)
        val progress = (elapsed.toFloat() / rampDurationMs.coerceAtLeast(1L))
            .coerceIn(0f, 1f)
        val requestedSpeed = (initialSpeed * exp(ln(maximumMultiplier) * progress))
            .coerceAtMost(maximumBoostedSpeed)
        val targetSpeed = maxOf(speed, requestedSpeed)
        val scale = targetSpeed / speed
        return Velocity(velocityX * scale, velocityY * scale, velocityZ * scale)
    }

    @Synchronized
    fun reset() {
        boostStartedAtMs = null
        startingSpeed = null
    }

    private companion object {
        const val MINIMUM_THROTTLE = 0.75f
        const val MAXIMUM_BRAKE = 0.10f
    }
}
