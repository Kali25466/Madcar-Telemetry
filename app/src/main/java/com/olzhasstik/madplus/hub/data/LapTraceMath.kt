package com.olzhasstik.madplus.hub.data

fun detectLapGearShifts(samples: List<LapTraceSample>): List<LapGearShift> =
    samples.zipWithNext().mapNotNull { (before, after) ->
        if (before.gear == after.gear) {
            null
        } else {
            LapGearShift(
                distance = after.distance,
                elapsedSeconds = after.elapsedSeconds,
                fromGear = before.gear,
                toGear = after.gear,
                speedKmh = after.speedKmh,
                rpm = after.rpm,
            )
        }
    }

fun interpolateLapTraceValue(
    samples: List<LapTraceSample>,
    distance: Float,
    value: (LapTraceSample) -> Float,
): Float? {
    if (samples.isEmpty() || !distance.isFinite()) return null
    val rightIndex = samples.indexOfFirst { it.distance >= distance }
    if (rightIndex < 0) return value(samples.last()).takeIf(Float::isFinite)
    val right = samples[rightIndex]
    if (rightIndex == 0) return value(right).takeIf(Float::isFinite)
    val left = samples[rightIndex - 1]
    val span = right.distance - left.distance
    val fraction = if (span > 0f) ((distance - left.distance) / span).coerceIn(0f, 1f) else 0f
    val leftValue = value(left)
    val rightValue = value(right)
    if (!leftValue.isFinite() || !rightValue.isFinite()) return null
    return leftValue + (rightValue - leftValue) * fraction
}

fun lapTimeDeltaByDistance(
    local: List<LapTraceSample>,
    benchmark: List<LapTraceSample>,
): List<Pair<Float, Float>> = local.mapNotNull { sample ->
    interpolateLapTraceValue(benchmark, sample.distance) { it.elapsedSeconds }
        ?.let { sample.distance to sample.elapsedSeconds - it }
        ?.takeIf { it.second.isFinite() }
}
