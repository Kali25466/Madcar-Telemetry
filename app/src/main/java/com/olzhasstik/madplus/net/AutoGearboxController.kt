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
    private val cornerExitWindowMs: Long = 1_200L,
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
    private var cornering = false
    private var cornerExitReadySinceMs: Long? = null

    @Synchronized
    fun reset() {
        controlledGear = null
        pendingGear = null
        pendingSinceMs = 0L
        lastShiftMs = Long.MIN_VALUE
        upshiftArmed = true
        downshiftArmed = true
        activeProfileKey = null
        activeGearLimit = maximumSupportedGear
        initialized = false
        cornering = false
        cornerExitReadySinceMs = null
    }

    @Synchronized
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

        val cornerExitShiftRequested = updateCornerExit(steering, throttle, nowMs)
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
            brake <= BRAKE_INPUT_THRESHOLD && cornerExitShiftRequested &&
                downshiftArmed && current > 0 &&
                rpmFraction <= cornerExitDownshiftRpmFraction ->
                current - 1
            brake <= BRAKE_INPUT_THRESHOLD && throttle >= FULL_THROTTLE_THRESHOLD &&
                downshiftArmed && current > 0 &&
                kotlin.math.abs(steering) < CORNERING_STEERING_THRESHOLD &&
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

    private fun updateCornerExit(steering: Float, throttle: Float, nowMs: Long): Boolean {
        val steeringMagnitude = kotlin.math.abs(steering)
        if (steeringMagnitude >= CORNERING_STEERING_THRESHOLD) {
            cornering = true
            cornerExitReadySinceMs = null
            return false
        }
        if (!cornering || steeringMagnitude > CORNER_EXIT_STEERING_RELEASE_THRESHOLD) return false

        val readySince = cornerExitReadySinceMs ?: nowMs.also {
            cornerExitReadySinceMs = it
        }
        if (nowMs - readySince > cornerExitWindowMs) {
            cornering = false
            cornerExitReadySinceMs = null
            return false
        }
        if (throttle < CORNER_EXIT_THROTTLE_THRESHOLD) return false

        cornering = false
        cornerExitReadySinceMs = null
        return true
    }

    private fun reset(gear: Int, gearLimit: Int) {
        controlledGear = gear
        maximumGear = gearLimit
        pendingGear = null
        pendingSinceMs = 0L
        lastShiftMs = Long.MIN_VALUE
        upshiftArmed = true
        downshiftArmed = true
        cornering = false
        cornerExitReadySinceMs = null
    }

    companion object {
        private const val BRAKE_INPUT_THRESHOLD = 0.10f
        private const val FULL_THROTTLE_THRESHOLD = 0.90f
        private const val PARTIAL_THROTTLE_THRESHOLD = 0.70f
        private const val CORNER_EXIT_THROTTLE_THRESHOLD = 0.75f
        private const val CORNERING_STEERING_THRESHOLD = 0.30f
        private const val CORNER_EXIT_STEERING_RELEASE_THRESHOLD = 0.18f
        private const val COASTING_THROTTLE_THRESHOLD = 0.15f

        fun boostMode(): AutoGearboxController = AutoGearboxController(
            fullThrottleUpshiftRpmFraction = 0.94f,
            partialThrottleUpshiftRpmFraction = 0.90f,
            rpmLimitUpshiftFraction = 0.97f,
            brakingDownshiftRpmFraction = 0.74f,
            cornerExitDownshiftRpmFraction = 0.70f,
            accelerationDownshiftRpmFraction = 0.76f,
            coastingDownshiftRpmFraction = 0.60f,
            upshiftRearmRpmFraction = 0.84f,
            downshiftRearmRpmFraction = 0.88f,
        )
    }
}
