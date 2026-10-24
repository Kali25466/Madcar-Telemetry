package com.olzhasstik.madplus.net

class ManualGearCommandQueue(
    private val shiftAckTimeoutMs: Long = 1_500L,
    private val shiftCooldownMs: Long = 250L,
) {
    private var queuedSteps = 0
    private var pendingGear: Int? = null
    private var pendingSinceMs = 0L
    private var lastAckMs = Long.MIN_VALUE

    @Synchronized
    fun request(step: Int) {
        if (step !in -1..1 || step == 0) return
        queuedSteps = (queuedSteps + step).coerceIn(-6, 6)
    }

    @Synchronized
    fun clear() {
        queuedSteps = 0
        pendingGear = null
        pendingSinceMs = 0L
        lastAckMs = Long.MIN_VALUE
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
        if (!enabled || direction != 1 || !engineRunning || gear !in 0..maximumGear ||
            maximumGear !in 1..6 || !clutch.isFinite()
        ) return null

        val pending = pendingGear
        if (pending != null) {
            if (gear == pending) {
                pendingGear = null
                lastAckMs = nowMs
            } else if (nowMs - pendingSinceMs >= shiftAckTimeoutMs) {
                pendingGear = null
                return null
            } else {
                return pending
            }
        }
        if (changingGear || clutch >= 0.5f ||
            (lastAckMs != Long.MIN_VALUE && nowMs - lastAckMs < shiftCooldownMs) ||
            queuedSteps == 0
        ) return null

        val step = queuedSteps.compareTo(0)
        val target = gear + step
        if (target !in 0..maximumGear) {
            queuedSteps = 0
            return null
        }
        queuedSteps -= step
        pendingGear = target
        pendingSinceMs = nowMs
        return target
    }
}
