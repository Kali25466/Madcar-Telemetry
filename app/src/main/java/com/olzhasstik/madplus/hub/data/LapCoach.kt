package com.olzhasstik.madplus.hub.data

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Compares a lap with a reference lap corner by corner and says where time is lost and what to
 * change. The corners and the numbers come from the two traces; the advice is plain rules over
 * those numbers, so it never invents anything the data does not show.
 */
object LapCoach {
    /** Both laps are resampled to this many points along the lap so they line up. */
    const val N = 1000

    class Channels(
        val speed: FloatArray,
        val throttle: FloatArray,
        val brake: FloatArray,
        val x: FloatArray,
        val z: FloatArray,
        /** Seconds since the start of the lap. */
        val t: FloatArray,
    )

    class Corner(
        /** Order along the lap, starting at 1. */
        val number: Int,
        val start: Int,
        val apex: Int,
        val end: Int,
        /** Seconds lost to the reference in this corner. Negative means you were faster. */
        val lossSeconds: Float,
        val advice: List<String>,
        val myBrakeOnset: Int?,
        val refBrakeOnset: Int?,
        val myMinSpeed: Float,
        val refMinSpeed: Float,
        val myPeakBrake: Float,
        val refPeakBrake: Float,
        val myPickup: Int?,
        val refPickup: Int?,
    ) {
        val lapPercent: Int get() = (apex * 100f / (N - 1)).toInt()
    }

    class Report(
        val mine: Channels,
        val ref: Channels,
        /** Corners that cost time, biggest loss first. */
        val corners: List<Corner>,
        /** Whole-lap gap to the reference in seconds; positive means you are slower. */
        val totalDeltaSeconds: Float,
        val lengthM: Float?,
    )

    private fun resample(samples: List<LapTraceSample>): Channels? {
        if (samples.size < 50) return null
        val speed = FloatArray(N)
        val throttle = FloatArray(N)
        val brake = FloatArray(N)
        val x = FloatArray(N)
        val z = FloatArray(N)
        val t = FloatArray(N)
        val t0 = samples.first().elapsedSeconds
        var j = 0
        for (i in 0 until N) {
            val g = i / (N - 1f)
            while (j + 1 < samples.size && samples[j + 1].distance <= g) j++
            val a = samples[j]
            val b = samples[min(j + 1, samples.size - 1)]
            val span = b.distance - a.distance
            val f = if (span > 1e-6f && g > a.distance) ((g - a.distance) / span).coerceIn(0f, 1f) else 0f
            fun lerp(p: Float, q: Float) = p + (q - p) * f
            speed[i] = lerp(a.speedKmh, b.speedKmh)
            throttle[i] = lerp(a.throttle, b.throttle)
            brake[i] = lerp(a.brake, b.brake)
            x[i] = lerp(a.x, b.x)
            z[i] = lerp(a.z, b.z)
            t[i] = lerp(a.elapsedSeconds, b.elapsedSeconds) - t0
        }
        return Channels(speed, throttle, brake, x, z, t)
    }

    private fun smooth(values: FloatArray, window: Int): FloatArray {
        val half = window / 2
        return FloatArray(values.size) { i ->
            var sum = 0f
            var n = 0
            for (q in max(0, i - half)..min(values.size - 1, i + half)) { sum += values[q]; n++ }
            sum / n
        }
    }

    fun analyze(mineSamples: List<LapTraceSample>, refSamples: List<LapTraceSample>, lengthM: Float?): Report? {
        val m = resample(mineSamples) ?: return null
        val r = resample(refSamples) ?: return null
        val delta = FloatArray(N) { m.t[it] - r.t[it] }
        val rs = smooth(r.speed, 9)

        // Corners are the slow points of the reference lap that sit well below the speed around them.
        val found = ArrayList<Pair<Int, Float>>()
        for (i in 10 until N - 10) {
            if (rs[i] <= rs[i - 1] && rs[i] <= rs[i + 1] && (rs[i] < rs[i - 1] || rs[i] < rs[i + 1])) {
                var left = rs[i]
                for (q in max(0, i - 100)..i) left = max(left, rs[q])
                var right = rs[i]
                for (q in i..min(N - 1, i + 100)) right = max(right, rs[q])
                val prominence = min(left, right) - rs[i]
                if (prominence >= 15f) found.add(i to prominence)
            }
        }
        val accepted = ArrayList<Int>()
        for ((idx, _) in found.sortedByDescending { it.second }) {
            if (accepted.none { abs(it - idx) < 30 }) accepted.add(idx)
        }
        accepted.sort()

        fun distance(diffIdx: Int): String =
            if (lengthM != null) "${(abs(diffIdx) / (N - 1f) * lengthM).toInt()} m"
            else "${"%.1f".format(abs(diffIdx) / (N - 1f) * 100f)}% of the lap"

        fun big(diffIdx: Int): Boolean =
            if (lengthM != null) abs(diffIdx) / (N - 1f) * lengthM >= 6f else abs(diffIdx) >= 5

        val corners = ArrayList<Corner>()
        var prevEnd = 0
        for ((n, apex) in accepted.withIndex()) {
            val lo = max(prevEnd, apex - 100)
            var peak = lo
            for (q in lo..apex) if (rs[q] > rs[peak]) peak = q
            fun onset(c: Channels): Int? {
                for (q in lo..apex) if (c.brake[q] >= 0.1f) return q
                return null
            }
            val oM = onset(m)
            val oR = onset(r)
            val start = max(lo, minOf(peak, oM ?: peak, oR ?: peak) - 3)

            val cap = min(N - 1, apex + 90)
            var qr = apex
            while (qr < cap && r.throttle[qr] < 0.95f) qr++
            var qm = apex
            while (qm < cap && m.throttle[qm] < 0.95f) qm++
            var end = max(min(N - 1, apex + 15), max(qr, qm))
            if (n + 1 < accepted.size) end = min(end, max(apex + 5, accepted[n + 1] - 40))
            end = min(end, N - 1)
            prevEnd = end + 1

            val loss = delta[end] - delta[start]
            var myMin = Float.MAX_VALUE
            var refMin = Float.MAX_VALUE
            for (q in start..end) { myMin = min(myMin, m.speed[q]); refMin = min(refMin, r.speed[q]) }
            var myPeak = 0f
            var refPeak = 0f
            for (q in start..apex) { myPeak = max(myPeak, m.brake[q]); refPeak = max(refPeak, r.brake[q]) }
            fun pickup(c: Channels): Int? {
                for (q in apex..end) if (c.throttle[q] >= 0.5f) return q
                return null
            }
            val pM = pickup(m)
            val pR = pickup(r)

            val advice = ArrayList<String>()
            if (oM != null && oR != null) {
                val d = oM - oR
                if (big(d) && d < 0) {
                    advice.add("Brake later: you start braking ${distance(d)} before the reference.")
                } else if (big(d) && d > 0 && myMin < refMin - 3f) {
                    advice.add(
                        "You brake ${distance(d)} later than the reference but end up ${(refMin - myMin).toInt()} km/h slower " +
                            "at the slowest point. Brake a little earlier and lighter.",
                    )
                }
                if (refPeak - myPeak >= 0.15f) {
                    advice.add("Brake harder at the start: ${(myPeak * 100).toInt()}% against ${(refPeak * 100).toInt()}% on the reference.")
                }
            } else if (oM != null && oR == null) {
                advice.add("The reference does not brake here, it only lifts. Try lifting instead of braking.")
            }
            if (refMin - myMin >= 4f && advice.none { it.startsWith("You brake") }) {
                advice.add("Carry more speed through the middle: ${myMin.toInt()} km/h at the slowest point against ${refMin.toInt()}.")
            }
            if (pM != null && pR != null) {
                val d = pM - pR
                if (big(d) && d > 0) advice.add("Get on the throttle ${distance(d)} earlier.")
            }
            val exitGap = r.speed[end] - m.speed[end]
            if (exitGap >= 4f) {
                advice.add("You leave the corner ${exitGap.toInt()} km/h slower, so you carry less speed onto the next straight.")
            }
            val shown = advice.take(3).ifEmpty {
                listOf("Close to the reference here. The line and the inputs are similar, the time is in small details.")
            }
            corners.add(
                Corner(n + 1, start, apex, end, loss, shown, oM, oR, myMin, refMin, myPeak, refPeak, pM, pR),
            )
        }

        val worst = corners.filter { it.lossSeconds >= 0.03f }.sortedByDescending { it.lossSeconds }.take(8)
        return Report(m, r, worst, delta[N - 1], lengthM)
    }
}
