package com.olzhasstik.madplus.net

class AutoGearboxController(
    private val redlineRpm: Float = 7_509f,
    private val shiftCooldownMs: Long = 150L,
    private val upshiftRpmFraction: Float = 0.80f,
    private val accelerationDownshiftRpmFraction: Float = 0.68f,
    private val brakingDownshiftRpmFraction: Float = 0.85f,
    private val coastingDownshiftRpmFraction: Float = 0.60f,
) {
    private var lastShiftTimeMs = Long.MIN_VALUE
    private var controlledGear: Int? = null

    fun nextGear(
        gear: Int,
        rpm: Float,
        throttle: Float,
        brake: Float,
        direction: Int,
        engineRunning: Boolean,
        nowMs: Long,
    ): Int? {
        if (gear !in 0..6 || !rpm.isFinite() || rpm < 0f ||
            !throttle.isFinite() || throttle !in 0f..1f ||
            !brake.isFinite() || brake !in 0f..1f ||
            redlineRpm <= 0f
        ) return null

        if (direction != 1 || !engineRunning) {
            controlledGear = gear
            return null
        }

        if (lastShiftTimeMs != Long.MIN_VALUE && nowMs - lastShiftTimeMs < shiftCooldownMs) {
            return controlledGear ?: gear
        }

        val currentGear = controlledGear ?: gear
        val rpmFraction = rpm / redlineRpm
        val next = when {
            currentGear > 0 && brake > 0.10f &&
                rpmFraction < brakingDownshiftRpmFraction -> currentGear - 1
            currentGear > 0 && brake <= 0.10f && throttle >= 0.90f &&
                rpmFraction < accelerationDownshiftRpmFraction -> currentGear - 1
            currentGear > 0 && brake <= 0.10f && throttle < 0.90f &&
                rpmFraction < coastingDownshiftRpmFraction -> currentGear - 1
            currentGear < 6 && brake <= 0.10f && throttle >= 0.90f &&
                rpmFraction >= upshiftRpmFraction -> currentGear + 1
            else -> currentGear
        }
        if (next != currentGear) lastShiftTimeMs = nowMs
        controlledGear = next
        return next
    }
}
