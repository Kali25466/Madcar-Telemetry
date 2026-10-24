package com.olzhasstik.madplus.net

class AutoGearboxController(
    private val maximumSupportedGear: Int = 7,
    private val redlineRpm: Float = 7_509f,
    private val shiftCooldownMs: Long = 350L,
    private val shiftAckTimeoutMs: Long = 1_500L,
    private val upshiftRpmFraction: Float = 0.80f,
    private val accelerationDownshiftRpmFraction: Float = 0.68f,
    private val cornerExitDownshiftRpmFraction: Float = 0.72f,
    private val brakingDownshiftRpmFraction: Float = 0.85f,
    private val coastingDownshiftRpmFraction: Float = 0.60f,
    private val shiftRearmRpmFraction: Float = 0.72f,
) {
    private var controlledGear: Int? = null
    private var maximumGear = maximumSupportedGear
    private var pendingGear: Int? = null
    private var pendingSinceMs = 0L
    private var lastShiftMs = Long.MIN_VALUE
    private var upshiftArmed = true
    private var downshiftArmed = true

    fun nextGear(
        gear: Int,
        rpm: Float,
        throttle: Float,
        brake: Float,
        clutch: Float,
        steering: Float,
        direction: Int,
        engineRunning: Boolean,
        changingGear: Boolean,
        nowMs: Long,
    ): Int? {
        if (maximumSupportedGear !in 1..7 || gear !in 0..maximumSupportedGear ||
            !rpm.isFinite() || rpm !in 0f..20_000f ||
            !throttle.isFinite() || throttle !in 0f..1f ||
            !brake.isFinite() || brake !in 0f..1f ||
            !clutch.isFinite() || clutch !in 0f..1f ||
            !steering.isFinite() || steering !in -1f..1f ||
            redlineRpm <= 0f
        ) return null

        if (direction != 1 || !engineRunning) {
            reset(gear)
            return null
        }

        val pending = pendingGear
        if (pending != null) {
            if (gear == pending) {
                controlledGear = gear
                pendingGear = null
                lastShiftMs = nowMs
                return gear
            }
            if (nowMs - pendingSinceMs >= shiftAckTimeoutMs) {
                if (pending > gear) maximumGear = minOf(maximumGear, gear)
                pendingGear = null
                controlledGear = gear
                lastShiftMs = nowMs
                return gear
            }
            return pending
        }

        val current = controlledGear ?: gear.also { controlledGear = it }
        if (changingGear || clutch >= 0.5f) return current
        val rpmFraction = rpm / redlineRpm
        if (rpmFraction <= shiftRearmRpmFraction) upshiftArmed = true
        if (rpmFraction >= maxOf(
                accelerationDownshiftRpmFraction,
                cornerExitDownshiftRpmFraction,
                brakingDownshiftRpmFraction,
                coastingDownshiftRpmFraction,
            ) + 0.08f
        ) downshiftArmed = true
        if (lastShiftMs != Long.MIN_VALUE && nowMs - lastShiftMs < shiftCooldownMs) {
            return current
        }

        val next = when {
            downshiftArmed && current > 0 && brake > 0.10f &&
                rpmFraction < brakingDownshiftRpmFraction -> current - 1
            downshiftArmed && current > 0 && brake <= 0.10f &&
                throttle >= 0.90f && kotlin.math.abs(steering) >= 0.30f &&
                rpmFraction < cornerExitDownshiftRpmFraction -> current - 1
            downshiftArmed && current > 0 && brake <= 0.10f &&
                throttle >= 0.90f && rpmFraction < accelerationDownshiftRpmFraction -> current - 1
            downshiftArmed && current > 0 && brake <= 0.10f && throttle < 0.90f &&
                rpmFraction < coastingDownshiftRpmFraction -> current - 1
            upshiftArmed && current < maximumGear && brake <= 0.10f &&
                throttle >= 0.90f && rpmFraction >= upshiftRpmFraction -> current + 1
            else -> current
        }

        if (next != current) {
            pendingGear = next
            pendingSinceMs = nowMs
            controlledGear = next
            if (next > current) upshiftArmed = false else downshiftArmed = false
            return next
        }
        return current
    }

    private fun reset(gear: Int) {
        controlledGear = gear
        maximumGear = maximumSupportedGear
        pendingGear = null
        pendingSinceMs = 0L
        lastShiftMs = Long.MIN_VALUE
        upshiftArmed = true
        downshiftArmed = true
    }
}
