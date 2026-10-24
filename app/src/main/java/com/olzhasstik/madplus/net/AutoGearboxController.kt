package com.olzhasstik.madplus.net

class AutoGearboxController(
    private val maximumSupportedGear: Int = 6,
    private val redlineRpm: Float = 7_509f,
    private val shiftCooldownMs: Long = 350L,
    private val shiftAckTimeoutMs: Long = 1_500L,
    private val upshiftRpmFraction: Float = 0.78f,
    private val accelerationDownshiftRpmFraction: Float = 0.66f,
    private val cornerExitDownshiftRpmFraction: Float = 0.72f,
    private val brakingDownshiftRpmFraction: Float = 0.70f,
    private val coastingDownshiftRpmFraction: Float = 0.55f,
    private val shiftRearmRpmFraction: Float = 0.72f,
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
        preferredGear: Int? = null,
        profileKey: String? = null,
        maximumGearLimit: Int? = null,
        onUnsupportedGear: ((Int) -> Unit)? = null,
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
        if (profileKey != null && preferredGear == null) {
            reset(gear, gearLimit)
            return null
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
                return gear
            }
            if (nowMs - pendingSinceMs >= shiftAckTimeoutMs) {
                if (pending > gear) {
                    upshiftArmed = true
                    onUnsupportedGear?.invoke(gear)
                } else {
                    downshiftArmed = true
                }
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
        if (rpmFraction <= shiftRearmRpmFraction) upshiftArmed = true
        if (rpmFraction >= maxOf(
                accelerationDownshiftRpmFraction,
                cornerExitDownshiftRpmFraction,
                brakingDownshiftRpmFraction,
                coastingDownshiftRpmFraction,
            ) + 0.08f
        ) downshiftArmed = true
        if (lastShiftMs != Long.MIN_VALUE && nowMs - lastShiftMs < shiftCooldownMs) return current

        val next = if (profileKey != null) {
            val scheduledGear = preferredGear?.takeIf { it in 0..maximumGear } ?: return current
            if (scheduledGear == current) current
            else current + if (scheduledGear > current) 1 else -1
        } else {
            when {
                downshiftArmed && current > 0 && brake > BRAKE_INPUT_THRESHOLD &&
                    rpmFraction <= brakingDownshiftRpmFraction ->
                    current - 1
                downshiftArmed && current > 0 && brake <= BRAKE_INPUT_THRESHOLD &&
                    throttle >= 0.75f && kotlin.math.abs(steering) >= 0.30f &&
                    rpmFraction <= cornerExitDownshiftRpmFraction ->
                    current - 1
                downshiftArmed && current > 0 && brake <= BRAKE_INPUT_THRESHOLD &&
                    throttle >= 0.90f && rpmFraction <= accelerationDownshiftRpmFraction ->
                    current - 1
                downshiftArmed && current > 0 && brake <= BRAKE_INPUT_THRESHOLD &&
                    throttle < 0.15f && rpmFraction <= coastingDownshiftRpmFraction ->
                    current - 1
                upshiftArmed && current < maximumGear && brake <= BRAKE_INPUT_THRESHOLD &&
                    throttle >= 0.90f && rpmFraction >= upshiftRpmFraction ->
                    current + 1
                upshiftArmed && current < maximumGear && brake <= BRAKE_INPUT_THRESHOLD &&
                    throttle >= 0.70f && rpmFraction >= upshiftRpmFraction ->
                    current + 1
                else -> current
            }
        }

        if (next !in 0..maximumGear) return current
        if (next != current) {
            pendingGear = next
            pendingSinceMs = nowMs
            controlledGear = next
            if (next > current) upshiftArmed = false else downshiftArmed = false
            return next
        }
        return current
    }

    @Synchronized
    fun resetForModeChange() {
        controlledGear = null
        pendingGear = null
        pendingSinceMs = 0L
        lastShiftMs = Long.MIN_VALUE
        upshiftArmed = true
        downshiftArmed = true
        initialized = false
        activeProfileKey = null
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

    private fun updateShiftArms(rpmFraction: Float) {
        if (rpmFraction <= shiftRearmRpmFraction) upshiftArmed = true
        if (rpmFraction >= maxOf(
                accelerationDownshiftRpmFraction,
                cornerExitDownshiftRpmFraction,
                brakingDownshiftRpmFraction,
                coastingDownshiftRpmFraction,
            ) + 0.08f
        ) downshiftArmed = true
    }

    private companion object {
        const val BRAKE_INPUT_THRESHOLD = 0.10f
    }
}
