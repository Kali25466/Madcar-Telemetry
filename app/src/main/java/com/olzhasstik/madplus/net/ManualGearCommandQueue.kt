package com.olzhasstik.madplus.net

class ManualGearCommandQueue(
    private val shiftCooldownMs: Long = 250L,
) {
    private var queuedSteps = 0
    private var heldGear: Int? = null
    private var lastShiftMs = Long.MIN_VALUE
    private var activeMaximumGear: Int? = null

    @Synchronized
    fun request(step: Int) {
        if (step !in -1..1 || step == 0) return
        queuedSteps = (queuedSteps + step).coerceIn(-6, 6)
    }

    @Synchronized
    fun clear() {
        queuedSteps = 0
        heldGear = null
        lastShiftMs = Long.MIN_VALUE
        activeMaximumGear = null
    }

    @Synchronized
    fun nextGear(
        gear: Int,
        direction: Int,
        engineRunning: Boolean,
        changingGear: Boolean,
        clutch: Float,
        enabled: Boolean,
        maximumGear: Int,
        nowMs: Long,
    ): Int? {
        if (!enabled || direction != 1 || !engineRunning || gear !in 0..6 ||
            maximumGear !in 1..6 || !clutch.isFinite()
        ) return null

        if (activeMaximumGear != maximumGear) {
            activeMaximumGear = maximumGear
            heldGear = gear.coerceAtMost(maximumGear)
            queuedSteps = 0
        }
        var held = heldGear ?: gear.coerceAtMost(maximumGear).also { heldGear = it }
        if (!changingGear && clutch < 0.5f && queuedSteps != 0 &&
            (lastShiftMs == Long.MIN_VALUE || nowMs - lastShiftMs >= shiftCooldownMs)
        ) {
            val step = queuedSteps.compareTo(0)
            val target = held + step
            if (target in 0..maximumGear) {
                held = target
                heldGear = held
                queuedSteps -= step
                lastShiftMs = nowMs
            } else {
                queuedSteps = 0
            }
        }
        return held
    }
}
