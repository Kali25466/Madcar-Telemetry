package com.olzhasstik.madplus.net

class AutoGearboxController(
    private val driverTriggeredBoost: Boolean = false,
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
    private val minimumPostUpshiftRpmFraction: Float = 0.68f,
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
    private var floorDownshiftArmed = true
    private var cornering = false
    private var cornerExitPendingUntilMs: Long? = null
    private var boostActive = false
    private var boostEntryDownshiftPending = false
    private var boostEntryDownshiftAwaitingAck = false
    private var boostDownshiftCompleted = false
    private var postBoostUpshiftPending = false
    private var postBoostUpshiftAwaitingAck = false
    private var postBoostStartedMs = 0L
    private val ratioGearSlots = maximumSupportedGear.coerceIn(1, 6) + 1
    private val rpmPerSpeedByGear = FloatArray(ratioGearSlots)
    private val ratioSamplesByGear = IntArray(ratioGearSlots)
    private val ratioSeedSamples =
        Array(ratioGearSlots) { FloatArray(INITIAL_RATIO_SAMPLES) }
    private var ratioProfileKey: String? = null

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
        floorDownshiftArmed = true
        cornering = false
        cornerExitPendingUntilMs = null
        boostActive = false
        boostEntryDownshiftPending = false
        boostEntryDownshiftAwaitingAck = false
        boostDownshiftCompleted = false
        postBoostUpshiftPending = false
        postBoostUpshiftAwaitingAck = false
        postBoostStartedMs = 0L
    }

    @Synchronized
    fun setBoostActive(active: Boolean) {
        if (!driverTriggeredBoost || boostActive == active) return
        boostActive = active
        if (active) {
            boostEntryDownshiftPending = true
            boostEntryDownshiftAwaitingAck = false
            boostDownshiftCompleted = false
            postBoostUpshiftPending = false
            postBoostUpshiftAwaitingAck = false
            postBoostStartedMs = 0L
        } else {
            boostEntryDownshiftPending = false
            postBoostUpshiftPending =
                boostDownshiftCompleted || boostEntryDownshiftAwaitingAck
            postBoostStartedMs = 0L
        }
    }

    @Synchronized
    fun shouldContinueAfterBoost(): Boolean =
        driverTriggeredBoost &&
            (postBoostUpshiftPending || postBoostUpshiftAwaitingAck || pendingGear != null)

    @Synchronized
    fun clearBoostSequence() {
        boostEntryDownshiftPending = false
        boostEntryDownshiftAwaitingAck = false
        boostDownshiftCompleted = false
        postBoostUpshiftPending = false
        postBoostUpshiftAwaitingAck = false
        postBoostStartedMs = 0L
        pendingGear = null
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
        speedMps: Float? = null,
        ratioLearningKey: String? = profileKey,
    ): Int? {
        val gearLimit = maximumGearLimit ?: maximumSupportedGear
        if (maximumSupportedGear !in 1..6 || gearLimit !in 1..maximumSupportedGear ||
            gear !in 0..maximumSupportedGear ||
            !rpm.isFinite() || rpm !in 0f..20_000f ||
            !throttle.isFinite() || throttle !in 0f..1f ||
            !brake.isFinite() || brake !in 0f..1f ||
            !clutch.isFinite() || clutch !in 0f..1f ||
            !steering.isFinite() || steering !in -1f..1f ||
            redlineRpm <= 0f ||
            (speedMps != null && (!speedMps.isFinite() || speedMps !in 0f..150f))
        ) return null

        if (ratioProfileKey != ratioLearningKey || gearLimit != activeGearLimit) {
            rpmPerSpeedByGear.fill(0f)
            ratioSamplesByGear.fill(0)
            ratioSeedSamples.forEach { it.fill(0f) }
            ratioProfileKey = ratioLearningKey
        }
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
        if (rpm >= MIN_RPM_FLOOR_REARM_RPM) floorDownshiftArmed = true

        val cornerExitShiftRequested = updateCornerExit(
            steering = steering,
            throttle = throttle,
            brake = brake,
            nowMs = nowMs,
        )
        val pending = pendingGear
        if (pending != null) {
            if (gear == pending) {
                controlledGear = gear
                pendingGear = null
                lastShiftMs = nowMs
                updateShiftArms(rpm / redlineRpm)
                if (postBoostUpshiftAwaitingAck && gear > 0) {
                    postBoostUpshiftAwaitingAck = false
                    postBoostUpshiftPending = false
                    boostDownshiftCompleted = false
                }
                if (boostEntryDownshiftAwaitingAck) {
                    boostEntryDownshiftAwaitingAck = false
                    boostDownshiftCompleted = true
                    if (!boostActive) postBoostUpshiftPending = true
                }
                return gear
            }
            if (nowMs - pendingSinceMs >= shiftAckTimeoutMs) {
                if (pending > gear) upshiftArmed = true else downshiftArmed = true
                if (pending < gear && rpm <= MIN_RPM_FLOOR) {
                    floorDownshiftArmed = true
                }
                pendingGear = null
                controlledGear = gear
                lastShiftMs = nowMs
                updateShiftArms(rpm / redlineRpm)
                if (postBoostUpshiftAwaitingAck) {
                    postBoostUpshiftAwaitingAck = false
                    val stillInPostBoostWindow =
                        nowMs - postBoostStartedMs < POST_BOOST_TIMEOUT_MS
                    postBoostUpshiftPending = stillInPostBoostWindow
                    if (!stillInPostBoostWindow) boostDownshiftCompleted = false
                }
                if (boostEntryDownshiftAwaitingAck) {
                    boostEntryDownshiftAwaitingAck = false
                    boostDownshiftCompleted = false
                    if (boostActive && gear > 1 && pending < gear) {
                        boostEntryDownshiftPending = true
                    } else {
                        postBoostUpshiftPending = false
                    }
                }
                return gear
            }
            return pending
        }

        val current = controlledGear ?: gear.also { controlledGear = it }
        if (changingGear || clutch >= 0.5f) return current
        if (ratioLearningKey != null) {
            observeGearRatio(
                gear = gear,
                rpm = rpm,
                throttle = throttle,
                brake = brake,
                clutch = clutch,
                steering = steering,
                changingGear = changingGear,
                speedMps = speedMps,
            )
        }
        if (driverTriggeredBoost) {
            return nextDriverTriggeredBoostGear(
                current = current,
                rpm = rpm,
                throttle = throttle,
                nowMs = nowMs,
            )
        }
        val rpmFraction = rpm / redlineRpm
        updateShiftArms(rpmFraction)
        val next = when {
            brake > BRAKE_INPUT_THRESHOLD && downshiftArmed && current > 0 &&
                rpmFraction <= brakingDownshiftRpmFraction &&
                canDownshift(current, rpm, minimumRpmFraction = 0f) ->
                current - 1
            brake <= BRAKE_INPUT_THRESHOLD && cornerExitShiftRequested &&
                downshiftArmed && current > 0 &&
                canDownshift(
                    current,
                    rpm,
                    minimumRpmFraction = cornerExitDownshiftRpmFraction,
                    fallbackRpmFraction = cornerExitDownshiftRpmFraction,
                ) ->
                current - 1
            brake <= BRAKE_INPUT_THRESHOLD && throttle >= FULL_THROTTLE_THRESHOLD &&
                downshiftArmed && current > 0 &&
                kotlin.math.abs(steering) < CORNERING_STEERING_THRESHOLD &&
                rpmFraction <= accelerationDownshiftRpmFraction &&
                canDownshift(current, rpm, minimumRpmFraction = 0f) ->
                current - 1
            brake <= BRAKE_INPUT_THRESHOLD && throttle < COASTING_THROTTLE_THRESHOLD &&
                downshiftArmed && current > 0 &&
                rpmFraction <= coastingDownshiftRpmFraction &&
                canDownshift(current, rpm, minimumRpmFraction = 0f) ->
                current - 1
            brake <= BRAKE_INPUT_THRESHOLD && current < maximumGear &&
                upshiftArmed && throttle >= FULL_THROTTLE_THRESHOLD &&
                rpmFraction >= fullThrottleUpshiftRpmFraction &&
                canUpshift(current, rpm) ->
                current + 1
            brake <= BRAKE_INPUT_THRESHOLD && current < maximumGear &&
                upshiftArmed && throttle >= PARTIAL_THROTTLE_THRESHOLD &&
                rpmFraction >= partialThrottleUpshiftRpmFraction &&
                canUpshift(current, rpm) ->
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
            if (next < current) cornerExitPendingUntilMs = null
            return next
        }
        return current
    }

    private fun nextDriverTriggeredBoostGear(
        current: Int,
        rpm: Float,
        throttle: Float,
        nowMs: Long,
    ): Int {
        if (!boostActive && postBoostUpshiftPending) {
            if (postBoostStartedMs == 0L) postBoostStartedMs = nowMs
            if (nowMs - postBoostStartedMs >= POST_BOOST_TIMEOUT_MS) {
                postBoostUpshiftPending = false
                boostDownshiftCompleted = false
            } else if (throttle >= FULL_THROTTLE_THRESHOLD && rpm >= redlineRpm &&
                current > 0 && current < maximumGear
            ) {
                postBoostUpshiftAwaitingAck = true
                postBoostUpshiftPending = false
                return requestShift(current, current + 1, nowMs, bypassCooldown = true)
            }
        }

        if (current > 1 && rpm <= MIN_RPM_FLOOR && floorDownshiftArmed &&
            canFloorDownshift(current, rpm)
        ) {
            val target = requestShift(current, current - 1, nowMs)
            if (target != current) {
                floorDownshiftArmed = false
                if (boostActive && boostEntryDownshiftPending) {
                    boostEntryDownshiftPending = false
                    boostEntryDownshiftAwaitingAck = true
                }
            }
            return target
        }

        if (!boostActive) return current

        if (boostEntryDownshiftPending) {
            if (current <= 1) {
                boostEntryDownshiftPending = false
            } else {
                val safeDownshift = downshiftArmed && canDownshift(
                    currentGear = current,
                    rpm = rpm,
                    minimumRpmFraction = MIN_SAFE_DOWNSHIFT_RPM_FRACTION,
                    fallbackRpmFraction = MAX_FALLBACK_DOWNSHIFT_RPM_FRACTION,
                )
                if (!safeDownshift) {
                    if (throttle >= FULL_THROTTLE_THRESHOLD &&
                        current < maximumGear && rpm >= redlineRpm
                    ) {
                        boostEntryDownshiftPending = false
                        return requestShift(current, current + 1, nowMs, bypassCooldown = true)
                    }
                    return current
                }
                val target = requestShift(current, current - 1, nowMs)
                if (target != current) {
                    boostEntryDownshiftPending = false
                    boostEntryDownshiftAwaitingAck = true
                }
                return target
            }
        }

        if (throttle >= FULL_THROTTLE_THRESHOLD &&
            current < maximumGear && rpm >= redlineRpm
        ) {
            return requestShift(current, current + 1, nowMs, bypassCooldown = true)
        }
        return current
    }

    private fun canFloorDownshift(currentGear: Int, rpm: Float): Boolean {
        val targetRpm = projectedRpm(currentGear, currentGear - 1, rpm)
            ?: return rpm <= MAX_FALLBACK_DOWNSHIFT_RPM_FRACTION * redlineRpm
        val targetRpmFraction = targetRpm / redlineRpm
        return targetRpm >= MIN_RPM_FLOOR &&
            targetRpmFraction <= MAX_SAFE_DOWNSHIFT_RPM_FRACTION
    }

    private fun requestShift(
        current: Int,
        next: Int,
        nowMs: Long,
        bypassCooldown: Boolean = false,
    ): Int {
        val shiftCooldownMs =
            if (next > current) upshiftCooldownMs else downshiftCooldownMs
        if (!bypassCooldown && lastShiftMs != Long.MIN_VALUE &&
            nowMs - lastShiftMs < shiftCooldownMs
        ) {
            return current
        }
        pendingGear = next
        pendingSinceMs = nowMs
        controlledGear = next
        if (next > current) upshiftArmed = false else downshiftArmed = false
        if (next < current) floorDownshiftArmed = false
        return next
    }

    private fun updateShiftArms(rpmFraction: Float) {
        if (rpmFraction <= upshiftRearmRpmFraction) upshiftArmed = true
        if (rpmFraction >= downshiftRearmRpmFraction) downshiftArmed = true
    }

    private fun updateCornerExit(
        steering: Float,
        throttle: Float,
        brake: Float,
        nowMs: Long,
    ): Boolean {
        val steeringMagnitude = kotlin.math.abs(steering)
        if (steeringMagnitude >= CORNERING_STEERING_THRESHOLD) {
            cornering = true
            cornerExitPendingUntilMs = null
            return false
        }
        if (cornering && steeringMagnitude <= CORNER_EXIT_STEERING_RELEASE_THRESHOLD) {
            cornering = false
            cornerExitPendingUntilMs = nowMs + cornerExitWindowMs
        }
        val pendingUntil = cornerExitPendingUntilMs ?: return false
        if (nowMs > pendingUntil) {
            cornerExitPendingUntilMs = null
            return false
        }
        return throttle >= CORNER_EXIT_THROTTLE_THRESHOLD && brake <= BRAKE_INPUT_THRESHOLD
    }

    private fun observeGearRatio(
        gear: Int,
        rpm: Float,
        throttle: Float,
        brake: Float,
        clutch: Float,
        steering: Float,
        changingGear: Boolean,
        speedMps: Float?,
    ) {
        val speed = speedMps ?: return
        if (gear !in 1..maximumGear || speed < MIN_RATIO_SAMPLE_SPEED_MPS ||
            rpm !in MIN_RATIO_SAMPLE_RPM..redlineRpm * MAX_RATIO_SAMPLE_RPM_FRACTION ||
            throttle !in MIN_RATIO_SAMPLE_THROTTLE..MAX_RATIO_SAMPLE_THROTTLE ||
            brake > BRAKE_INPUT_THRESHOLD || clutch > MAX_RATIO_SAMPLE_CLUTCH ||
            kotlin.math.abs(steering) > MAX_RATIO_SAMPLE_STEERING || changingGear
        ) return

        val ratio = rpm / speed
        if (!ratio.isFinite() || ratio <= 0f) return
        val samples = ratioSamplesByGear[gear]
        if (samples < INITIAL_RATIO_SAMPLES) {
            ratioSeedSamples[gear][samples] = ratio
            val updatedSamples = samples + 1
            ratioSamplesByGear[gear] = updatedSamples
            if (updatedSamples == INITIAL_RATIO_SAMPLES) {
                val first = ratioSeedSamples[gear][0]
                val second = ratioSeedSamples[gear][1]
                val third = ratioSeedSamples[gear][2]
                rpmPerSpeedByGear[gear] =
                    first + second + third - minOf(first, second, third) - maxOf(first, second, third)
            }
            return
        }

        val previous = rpmPerSpeedByGear[gear]
        if (ratio !in previous * MIN_RATIO_SAMPLE_RATIO_SCALE..
            previous * MAX_RATIO_SAMPLE_RATIO_SCALE
        ) return

        rpmPerSpeedByGear[gear] = previous + (ratio - previous) * RATIO_ESTIMATE_ALPHA
        ratioSamplesByGear[gear] = (samples + 1).coerceAtMost(MAX_RATIO_SAMPLES)
    }

    private fun projectedRpm(currentGear: Int, targetGear: Int, rpm: Float): Float? {
        if (currentGear !in 1..maximumGear || targetGear !in 1..maximumGear ||
            ratioSamplesByGear[currentGear] < MIN_CONFIDENT_RATIO_SAMPLES ||
            ratioSamplesByGear[targetGear] < MIN_CONFIDENT_RATIO_SAMPLES
        ) return null
        val currentRatio = rpmPerSpeedByGear[currentGear]
        val targetRatio = rpmPerSpeedByGear[targetGear]
        if (!currentRatio.isFinite() || !targetRatio.isFinite() ||
            currentRatio <= 0f || targetRatio <= 0f
        ) return null
        return (rpm * targetRatio / currentRatio).takeIf { it.isFinite() && it >= 0f }
    }

    private fun canUpshift(currentGear: Int, rpm: Float): Boolean {
        val postShiftRpm = projectedRpm(currentGear, currentGear + 1, rpm) ?: return true
        return postShiftRpm / redlineRpm >= minimumPostUpshiftRpmFraction
    }

    private fun canDownshift(
        currentGear: Int,
        rpm: Float,
        minimumRpmFraction: Float,
        fallbackRpmFraction: Float = 1f,
    ): Boolean {
        val targetRpm = projectedRpm(currentGear, currentGear - 1, rpm)
            ?: return rpm / redlineRpm <= fallbackRpmFraction
        val targetFraction = targetRpm / redlineRpm
        return targetFraction <= MAX_SAFE_DOWNSHIFT_RPM_FRACTION &&
            targetFraction >= minimumRpmFraction
    }

    private fun reset(gear: Int, gearLimit: Int) {
        controlledGear = gear
        maximumGear = gearLimit
        pendingGear = null
        pendingSinceMs = 0L
        lastShiftMs = Long.MIN_VALUE
        upshiftArmed = true
        downshiftArmed = true
        floorDownshiftArmed = true
        cornering = false
        cornerExitPendingUntilMs = null
    }

    companion object {
        private const val BRAKE_INPUT_THRESHOLD = 0.10f
        private const val FULL_THROTTLE_THRESHOLD = 0.90f
        private const val PARTIAL_THROTTLE_THRESHOLD = 0.70f
        private const val CORNER_EXIT_THROTTLE_THRESHOLD = 0.75f
        private const val CORNERING_STEERING_THRESHOLD = 0.30f
        private const val CORNER_EXIT_STEERING_RELEASE_THRESHOLD = 0.18f
        private const val COASTING_THROTTLE_THRESHOLD = 0.15f
        private const val MIN_RATIO_SAMPLE_SPEED_MPS = 8f
        private const val MIN_RATIO_SAMPLE_RPM = 1_500f
        private const val MAX_RATIO_SAMPLE_RPM_FRACTION = 1.05f
        private const val MIN_RATIO_SAMPLE_THROTTLE = 0.20f
        private const val MAX_RATIO_SAMPLE_THROTTLE = 0.85f
        private const val MAX_RATIO_SAMPLE_CLUTCH = 0.15f
        private const val MAX_RATIO_SAMPLE_STEERING = 0.25f
        private const val MIN_RATIO_SAMPLE_RATIO_SCALE = 0.70f
        private const val MAX_RATIO_SAMPLE_RATIO_SCALE = 1.30f
        private const val INITIAL_RATIO_SAMPLES = 3
        private const val MIN_CONFIDENT_RATIO_SAMPLES = INITIAL_RATIO_SAMPLES
        private const val MAX_RATIO_SAMPLES = 32
        private const val RATIO_ESTIMATE_ALPHA = 0.15f
        private const val MIN_SAFE_DOWNSHIFT_RPM_FRACTION = 0.70f
        private const val MAX_SAFE_DOWNSHIFT_RPM_FRACTION = 0.97f
        private const val MAX_FALLBACK_DOWNSHIFT_RPM_FRACTION = 0.70f
        private const val MIN_RPM_FLOOR = 5_000f
        private const val MIN_RPM_FLOOR_REARM_RPM = 5_500f
        private const val POST_BOOST_TIMEOUT_MS = 5_000L

        fun boostMode(): AutoGearboxController = AutoGearboxController(
            driverTriggeredBoost = true,
            fullThrottleUpshiftRpmFraction = 1f,
            partialThrottleUpshiftRpmFraction = 0.90f,
            rpmLimitUpshiftFraction = 1f,
            brakingDownshiftRpmFraction = 0.74f,
            cornerExitDownshiftRpmFraction = 0.70f,
            accelerationDownshiftRpmFraction = 0.76f,
            coastingDownshiftRpmFraction = 0.60f,
            upshiftRearmRpmFraction = 0.84f,
            downshiftRearmRpmFraction = 0.88f,
            minimumPostUpshiftRpmFraction = 0f,
        )
    }
}
