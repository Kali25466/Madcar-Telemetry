package com.olzhasstik.madplus.net

class AutoGearboxController(
    private val redlineRpm: Float = 7_509f,
    private val shiftCooldownMs: Long = 150L,
    private val upshiftRpmFraction: Float = 0.865f,
) {
    private var lastShiftTimeMs = Long.MIN_VALUE

    fun nextGear(
        gear: Int,
        rpm: Float,
        throttle: Float,
        brake: Float,
        direction: Int,
        engineRunning: Boolean,
        nowMs: Long,
    ): Int {
        if (gear !in 0..6 || !rpm.isFinite() || rpm < 0f ||
            !throttle.isFinite() || throttle !in 0f..1f ||
            !brake.isFinite() || brake !in 0f..1f ||
            direction != 1 || !engineRunning || redlineRpm <= 0f
        ) return gear

        if (lastShiftTimeMs != Long.MIN_VALUE && nowMs - lastShiftTimeMs < shiftCooldownMs) {
            return gear
        }

        val rpmFraction = rpm / redlineRpm
        val next = when {
            gear > 0 && brake > 0.10f && rpmFraction < 0.82f -> gear - 1
            gear > 0 && brake <= 0.10f && rpmFraction < 0.55f -> gear - 1
            gear < 6 && throttle >= 0.95f && brake <= 0.10f &&
                rpmFraction >= upshiftRpmFraction -> gear + 1
            else -> gear
        }
        if (next != gear) lastShiftTimeMs = nowMs
        return next
    }
}
