package com.olzhasstik.madplus.hub.data

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * A driving-style profile worked out from the lap traces and sessions saved on this phone. The
 * traces are best laps, so this describes how you drive when you are pushing, not every lap.
 */
class DriverDna(
    val axes: List<Axis>,
    val archetype: String,
    val archetypeLine: String,
    val growth: String?,
    val laps: Int,
    val tracks: Int,
    val totalSeconds: Float,
) {
    class Axis(
        val key: String,
        val label: String,
        /** 0..100, or null when there is not enough data. */
        val score: Int?,
        val value: String,
        val explanation: String,
    )

    companion object {
        private class Acc {
            var time = 0f
            var fullThrottle = 0f
            var braking = 0f
            var trailBraking = 0f
            var coasting = 0f
            var overlap = 0f
            var throttleDelta = 0f
            var throttleTime = 0f
            var steerDelta = 0f
            var steerTime = 0f
            val peaks = ArrayList<Float>()
            val rises = ArrayList<Float>()
        }

        private fun scale(value: Float, lo: Float, hi: Float): Float =
            ((value - lo) / (hi - lo)).coerceIn(0f, 1f)

        private fun feed(acc: Acc, samples: List<LapTraceSample>) {
            var zoneStart = -1f
            var zonePeak = 0f
            var zoneRise = -1f
            fun closeZone(endT: Float) {
                if (zoneStart >= 0f && endT - zoneStart >= 0.4f && zonePeak >= 0.2f) {
                    acc.peaks.add(zonePeak)
                    if (zoneRise >= 0f) acc.rises.add(zoneRise)
                }
                zoneStart = -1f
                zonePeak = 0f
                zoneRise = -1f
            }
            for (i in 0 until samples.size - 1) {
                val a = samples[i]
                val b = samples[i + 1]
                val dt = b.elapsedSeconds - a.elapsedSeconds
                if (!(dt > 0f && dt < 0.5f)) { closeZone(a.elapsedSeconds); continue }
                acc.time += dt
                if (a.throttle >= 0.95f) acc.fullThrottle += dt
                val braking = a.brake >= 0.1f
                if (braking) {
                    acc.braking += dt
                    if (abs(a.steering) >= 0.15f) acc.trailBraking += dt
                }
                if (a.throttle < 0.05f && a.brake < 0.05f && a.speedKmh > 30f) acc.coasting += dt
                if (a.throttle > 0.1f && a.brake > 0.1f) acc.overlap += dt
                if (a.speedKmh > 40f) {
                    acc.throttleDelta += abs(b.throttle - a.throttle)
                    acc.throttleTime += dt
                    acc.steerDelta += abs(b.steering - a.steering)
                    acc.steerTime += dt
                }
                if (braking) {
                    if (zoneStart < 0f) { zoneStart = a.elapsedSeconds; zonePeak = a.brake; zoneRise = -1f }
                    if (a.brake > zonePeak) zonePeak = a.brake
                    if (zoneRise < 0f && a.brake >= 0.9f * zonePeak && a.brake >= 0.5f) {
                        zoneRise = a.elapsedSeconds - zoneStart
                    }
                } else closeZone(a.elapsedSeconds)
            }
            closeZone(samples.lastOrNull()?.elapsedSeconds ?: 0f)
        }

        fun compute(traces: List<LapTrace>, sessions: List<DrivingSession>): DriverDna? {
            val usable = traces.filter { it.modded != true && it.samples.size >= 50 }
            if (usable.isEmpty()) return null
            val acc = Acc()
            usable.forEach { feed(acc, it.samples) }
            if (acc.time < 30f) return null

            val fullShare = acc.fullThrottle / acc.time
            val coastShare = acc.coasting / acc.time
            val overlapShare = acc.overlap / acc.time
            val trailShare = if (acc.braking > 1f) acc.trailBraking / acc.braking else 0f
            val meanPeak = if (acc.peaks.isNotEmpty()) acc.peaks.average().toFloat() else null
            val meanRise = if (acc.rises.isNotEmpty()) acc.rises.average().toFloat() else null
            val throttleRate = if (acc.throttleTime > 1f) acc.throttleDelta / acc.throttleTime else null
            val steerRate = if (acc.steerTime > 1f) acc.steerDelta / acc.steerTime else null
            val consistency = sessions.mapNotNull { it.consistencyPct }.takeIf { it.isNotEmpty() }?.average()?.toInt()

            val brakeScore = if (meanPeak == null) null else {
                val force = scale(meanPeak, 0.4f, 1f)
                val bite = if (meanRise == null) force else 1f - scale(meanRise, 0.15f, 0.8f)
                (100f * (0.6f * force + 0.4f * bite)).toInt()
            }
            val smoothScore = if (throttleRate == null || steerRate == null) null else {
                val t = 1f - scale(throttleRate, 0.5f, 4f)
                val s = 1f - scale(steerRate, 0.4f, 3f)
                (100f * (t + s) / 2f).toInt()
            }
            val cleanScore = (100f * (1f - 0.5f * scale(overlapShare, 0f, 0.08f) - 0.5f * scale(coastShare, 0f, 0.15f))).toInt()

            val axes = listOf(
                Axis(
                    "brake", "BRAKING", brakeScore,
                    if (meanPeak != null) "peak ${(meanPeak * 100).toInt()}%" + (meanRise?.let { " · ${"%.2f".format(it)} s to bite" } ?: "") else "no braking zones",
                    "How hard and how fast you get on the brakes",
                ),
                Axis(
                    "trail", "TRAIL BRAKING", (100f * scale(trailShare, 0f, 0.5f)).toInt().takeIf { acc.braking > 1f },
                    "${(trailShare * 100).toInt()}% of braking while turning",
                    "How much brake you carry into the corner instead of braking in a straight line",
                ),
                Axis(
                    "commit", "COMMIT", (100f * scale(fullShare, 0.2f, 0.65f)).toInt(),
                    "${(fullShare * 100).toInt()}% of the lap flat out",
                    "How much of the lap you spend on full throttle. Depends on the track as well",
                ),
                Axis(
                    "smooth", "SMOOTHNESS", smoothScore,
                    if (throttleRate != null && steerRate != null) "pedal ${"%.1f".format(throttleRate)}/s · wheel ${"%.1f".format(steerRate)}/s" else "not enough data",
                    "How gently the throttle and the wheel move. Lower input changes per second is smoother",
                ),
                Axis(
                    "consistency", "CONSISTENCY", consistency,
                    consistency?.let { "$it% lap to lap" } ?: "needs 3 clean laps in a session",
                    "How close your laps are to each other in a session",
                ),
                Axis(
                    "clean", "CLEAN INPUTS", cleanScore,
                    "${(coastShare * 100).toInt()}% coasting · ${(overlapShare * 100).toInt()}% both pedals",
                    "Less time coasting with no pedal and less brake and throttle together is cleaner",
                ),
            )

            val scored = axes.filter { it.score != null }
            val top = scored.maxByOrNull { it.score!! }
            val low = scored.minByOrNull { it.score!! }
            val (name, line) = when (top?.key) {
                "brake" -> "Hard braker" to "You get on the brakes hard and fast, and brake late."
                "trail" -> "Trail braker" to "You carry the brake into the corner and let it off gradually."
                "commit" -> "Flat-out attacker" to "You spend as much of the lap as you can on full throttle."
                "smooth" -> "Smooth operator" to "Your hands are gentle on the pedals and the wheel."
                "consistency" -> "Metronome" to "Your laps barely change from one to the next."
                else -> "Clean driver" to "You rarely coast or mix pedals, so you waste little."
            }
            val growth = low?.takeIf { it.score!! < 60 && it !== top }?.let { "Room to grow: ${it.label.lowercase()}" }

            return DriverDna(
                axes = axes,
                archetype = name,
                archetypeLine = line,
                growth = growth,
                laps = usable.size,
                tracks = usable.map { it.trackId }.distinct().size,
                totalSeconds = acc.time,
            )
        }
    }
}
