package com.olzhasstik.madplus.net

class AutoGearboxController(
    private val maximumSupportedGear: Int = 6,
    private val redlineRpm: Float = 7_509f,
    private val upshiftCooldownMs: Long = 350L,
    private val downshiftCooldownMs: Long = 250L,
    private val shiftAckTimeoutMs: Long = 1_500L,
    private val fullThrottleUpshiftRpmFraction: Float = 0.86f,
    private val partialThrottleUpshiftRpmFraction: Float = 0.82f,
    private val rpmLimitUpshiftFraction: Float = 0.92f,
    private val brakingDownshiftRpmFraction: Float = 0.68f,
    private val cornerExitDownshiftRpmFraction: Float = 0.72f,
    private val accelerationDownshiftRpmFraction: Float = 0.64f,
    private val coastingDownshiftRpmFraction: Float = 0.54f,
    private val upshiftRearmRpmFraction: Float = 0.76f,
    private val downshiftRearmRpmFraction: Float = 0.82f,
) {
    private var controlledGear: Int? = null
    private var maximumGear = maximumSupportedGear
    private var pendingGear: Int? = null
    private var pendingSinceMs = 0L
    private var lastShiftMs = Long.MIN_VALUE
    private var upshiftArmed = true
    private var downshiftArmed = true
    private var activeProfileKey: String? = null
    private var activeGearLimit = maximumSupportedGear
    private var initialized = false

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
        profileKey: String? = null,
        maximumGearLimit: Int? = null,
    ): Int? {
        val gearLimit = maximumGearLimit ?: maximumSupportedGear
        if (maximumSupportedGear !in 1..6 || gearLimit !in 1..maximumSupportedGear ||
            gear !in 0..maximumSupportedGear ||
            !rpm.isFinite() || rpm !in 0f..20_000f ||
            !throttle.isFinite() || throttle !in 0f..1f ||
            !brake.isFinite() || brake !in 0f..1f ||
            !clutch.isFinite() || clutch !in 0f..1f ||
            !steering.isFinite() || steering !in -1f..1f ||
            redlineRpm <= 0f
        ) return null

        if (!initialized || profileKey != activeProfileKey || gearLimit != activeGearLimit) {
            reset(gear, gearLimit)
            activeProfileKey = profileKey
            activeGearLimit = gearLimit
            initialized = true
        }

        if (direction != 1 || !engineRunning) {
            reset(gear, activeGearLimit)
            return null
        }

        val pending = pendingGear
        if (pending != null) {
            if (gear == pending) {
                controlledGear = gear
                pendingGear = null
                lastShiftMs = nowMs
                updateShiftArms(rpm / redlineRpm)
                return gear
            }
            if (nowMs - pendingSinceMs >= shiftAckTimeoutMs) {
                if (pending > gear) upshiftArmed = true else downshiftArmed = true
                pendingGear = null
                controlledGear = gear
                lastShiftMs = nowMs
                updateShiftArms(rpm / redlineRpm)
                return gear
            }
            return pending
        }

        val current = controlledGear ?: gear.also { controlledGear = it }
        if (changingGear || clutch >= 0.5f) return current
        val rpmFraction = rpm / redlineRpm
        updateShiftArms(rpmFraction)
        val next = when {
            brake > BRAKE_INPUT_THRESHOLD && downshiftArmed && current > 0 &&
                rpmFraction <= brakingDownshiftRpmFraction ->
                current - 1
            brake <= BRAKE_INPUT_THRESHOLD && throttle >= CORNER_EXIT_THROTTLE_THRESHOLD &&
                kotlin.math.abs(steering) >= CORNERING_STEERING_THRESHOLD &&
                downshiftArmed && current > 0 &&
                rpmFraction <= cornerExitDownshiftRpmFraction ->
                current - 1
            brake <= BRAKE_INPUT_THRESHOLD && throttle >= FULL_THROTTLE_THRESHOLD &&
                downshiftArmed && current > 0 &&
                rpmFraction <= accelerationDownshiftRpmFraction ->
                current - 1
            brake <= BRAKE_INPUT_THRESHOLD && throttle < COASTING_THROTTLE_THRESHOLD &&
                downshiftArmed && current > 0 &&
                rpmFraction <= coastingDownshiftRpmFraction ->
                current - 1
            brake <= BRAKE_INPUT_THRESHOLD && current < maximumGear &&
                upshiftArmed && throttle >= FULL_THROTTLE_THRESHOLD &&
                rpmFraction >= fullThrottleUpshiftRpmFraction ->
                current + 1
            brake <= BRAKE_INPUT_THRESHOLD && current < maximumGear &&
                upshiftArmed && throttle >= PARTIAL_THROTTLE_THRESHOLD &&
                rpmFraction >= partialThrottleUpshiftRpmFraction ->
                current + 1
            brake <= BRAKE_INPUT_THRESHOLD && current < maximumGear &&
                upshiftArmed && rpmFraction >= rpmLimitUpshiftFraction ->
                current + 1
            else -> current
        }

        if (next != current) {
            val shiftCooldownMs =
                if (next > current) upshiftCooldownMs else downshiftCooldownMs
            if (lastShiftMs != Long.MIN_VALUE && nowMs - lastShiftMs < shiftCooldownMs) {
                return current
            }
            pendingGear = next
            pendingSinceMs = nowMs
            controlledGear = next
            if (next > current) upshiftArmed = false else downshiftArmed = false
            return next
        }
        return current
    }

    private fun updateShiftArms(rpmFraction: Float) {
        if (rpmFraction <= upshiftRearmRpmFraction) upshiftArmed = true
        if (rpmFraction >= downshiftRearmRpmFraction) downshiftArmed = true
    }

    private fun reset(gear: Int, gearLimit: Int) {
        controlledGear = gear
        maximumGear = gearLimit
        pendingGear = null
        pendingSinceMs = 0L
        lastShiftMs = Long.MIN_VALUE
        upshiftArmed = true
        downshiftArmed = true
    }

    private companion object {
        const val BRAKE_INPUT_THRESHOLD = 0.10f
        const val FULL_THROTTLE_THRESHOLD = 0.90f
        const val PARTIAL_THROTTLE_THRESHOLD = 0.70f
        const val CORNER_EXIT_THROTTLE_THRESHOLD = 0.75f
        const val CORNERING_STEERING_THRESHOLD = 0.30f
        const val COASTING_THROTTLE_THRESHOLD = 0.15f
    }
}
