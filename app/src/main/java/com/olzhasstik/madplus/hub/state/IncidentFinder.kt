package com.olzhasstik.madplus.hub.state

import com.olzhasstik.madplus.hub.telemetry.trackTimingRefs
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Finds the moments a steward would want to look at in a recorded session: cars touching, cars
 * leaving the track and cars stopped on it. It only suggests; the numbers are estimates from the
 * positions the game reported about five times a second, so a human still makes the call.
 */
object IncidentFinder {
    enum class Type(val label: String) {
        CONTACT("CONTACT"),
        OFF_TRACK("OFF TRACK"),
        STOPPED("STOPPED ON TRACK"),
    }

    /**
     * [cars] lists the drivers involved; for a rear contact the first one is the car behind.
     * [severity] runs from 1 (light) to 3 (heavy).
     */
    class Incident(
        val type: Type,
        val startMs: Int,
        val endMs: Int,
        val cars: List<Int>,
        val rear: Boolean,
        val severity: Int,
        val detail: String,
        val x: Float,
        val z: Float,
    )

    private const val CONTACT_SURE_M = 1.7f
    private const val CONTACT_NEAR_M = 2.4f
    private const val CONTACT_WINDOW_M = 4.0f
    private const val CONTACT_DROP_KMH = 20f
    private const val MOVING_KMH = 25f
    private const val MERGE_MS = 3_000
    private const val OFF_MIN_MS = 1_000
    private const val STOP_KMH = 8f
    private const val STOP_MIN_MS = 5_000
    private const val RACING_KMH = 50f

    fun find(review: RaceRecorder.Review): List<Incident> {
        val cars = review.cars
        if (cars.isEmpty() || review.durationMs <= 0) return emptyList()
        val out = ArrayList<Incident>()

        val ref = review.trackId?.let { trackTimingRefs[it] }
        val n = ref?.centerline?.size ?: 0
        val cx = FloatArray(n) { ref!!.centerline[it].x }
        val cz = FloatArray(n) { ref!!.centerline[it].z }

        fun distToCenter(x: Float, z: Float): Float {
            if (n < 2) return 0f
            var best = Float.MAX_VALUE
            for (i in 0 until n) {
                val j = if (i + 1 == n) 0 else i + 1
                val ax = cx[i]; val az = cz[i]
                val bx = cx[j]; val bz = cz[j]
                val dx = bx - ax; val dz = bz - az
                val len2 = dx * dx + dz * dz
                val u = if (len2 <= 1e-6f) 0f else (((x - ax) * dx + (z - az) * dz) / len2).coerceIn(0f, 1f)
                val px = ax + dx * u - x
                val pz = az + dz * u - z
                val d2 = px * px + pz * pz
                if (d2 < best) best = d2
            }
            return sqrt(best)
        }

        // How far from the centreline a car normally gets: the edge of the track, estimated from
        // where the cars actually drove.
        val threshold: Float = if (n < 2) Float.MAX_VALUE else {
            val ds = ArrayList<Float>()
            for (c in cars) {
                var last = -10_000
                for (i in 0 until c.size) {
                    if (c.t[i] - last < 1_000 || c.speedKmh[i] < 40f) continue
                    last = c.t[i]
                    ds.add(distToCenter(c.x[i], c.z[i]))
                }
            }
            if (ds.size < 200) Float.MAX_VALUE else {
                ds.sort()
                val p90 = ds[(ds.size * 0.9f).toInt().coerceAtMost(ds.size - 1)]
                max(p90 * 1.3f, p90 + 2f)
            }
        }

        fun indexAt(c: RaceRecorder.CarLine, t: Int): Int {
            var lo = 0
            var hi = c.size - 1
            var found = -1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                if (c.t[mid] <= t) { found = mid; lo = mid + 1 } else hi = mid - 1
            }
            return found
        }

        fun speedAt(c: RaceRecorder.CarLine, t: Int): Float {
            val i = indexAt(c, t)
            if (i < 0) return -1f
            if (i == c.size - 1 && t - c.t[i] > 3_000) return -1f
            return c.speedKmh[i]
        }

        // Off the track
        if (n >= 2 && threshold < Float.MAX_VALUE) {
            for (c in cars) {
                var evalT = -10_000
                var start = -1
                var lastOff = 0
                var maxD = 0f
                var sx = 0f
                var sz = 0f
                fun close() {
                    if (start >= 0 && lastOff - start >= OFF_MIN_MS) {
                        val excess = maxD - threshold
                        val sev = if (excess < 3f) 1 else if (excess < 10f) 2 else 3
                        out.add(Incident(Type.OFF_TRACK, start, lastOff, listOf(c.id), false, sev, "${maxD.toInt()} m from the middle of the track", sx, sz))
                    }
                    start = -1
                }
                for (i in 0 until c.size) {
                    if (c.t[i] - evalT < 400) continue
                    evalT = c.t[i]
                    val d = distToCenter(c.x[i], c.z[i])
                    if (d > threshold && c.speedKmh[i] > MOVING_KMH) {
                        if (start < 0) { start = c.t[i]; maxD = d; sx = c.x[i]; sz = c.z[i] }
                        else if (d > maxD) { maxD = d; sx = c.x[i]; sz = c.z[i] }
                        lastOff = c.t[i]
                    } else if (start >= 0) close()
                }
                close()
            }
        }

        // Stopped on the track while the others race past
        for (c in cars) {
            var runStart = -1
            fun end(endT: Int, i: Int) {
                if (runStart >= 0 && endT - runStart >= STOP_MIN_MS) {
                    val mid = (runStart + endT) / 2
                    val moving = cars.count { it !== c && speedAt(it, mid) > RACING_KMH }
                    val needed = min(3, cars.size - 1)
                    val onTrack = n < 2 || threshold == Float.MAX_VALUE || distToCenter(c.x[i], c.z[i]) <= threshold
                    if (needed > 0 && moving >= needed && onTrack) {
                        out.add(Incident(Type.STOPPED, runStart, endT, listOf(c.id), false, 2, "stopped for ${(endT - runStart) / 1000} s", c.x[i], c.z[i]))
                    }
                }
                runStart = -1
            }
            for (i in 0 until c.size) {
                if (c.speedKmh[i] < STOP_KMH) {
                    if (runStart < 0) runStart = c.t[i]
                } else end(c.t[i], max(i - 1, 0))
            }
            if (c.size > 0) end(c.t[c.size - 1], c.size - 1)
        }

        // Contact between two cars
        if (cars.size >= 2) {
            val step = max(200, review.durationMs / 30_000)
            val steps = review.durationMs / step + 1
            val cn = cars.size
            val px = Array(cn) { FloatArray(steps) }
            val pz = Array(cn) { FloatArray(steps) }
            val sp = Array(cn) { FloatArray(steps) }
            for (ci in 0 until cn) {
                val c = cars[ci]
                var j = 0
                for (s in 0 until steps) {
                    val t = s * step
                    while (j + 1 < c.size && c.t[j + 1] <= t) j++
                    val before = c.size == 0 || t < c.t[0]
                    if (before) { px[ci][s] = Float.NaN; pz[ci][s] = Float.NaN; sp[ci][s] = 0f; continue }
                    if (j + 1 < c.size && c.t[j + 1] - c.t[j] <= 1_500) {
                        val f = (t - c.t[j]).toFloat() / (c.t[j + 1] - c.t[j]).coerceAtLeast(1)
                        px[ci][s] = c.x[j] + (c.x[j + 1] - c.x[j]) * f
                        pz[ci][s] = c.z[j] + (c.z[j + 1] - c.z[j]) * f
                        sp[ci][s] = c.speedKmh[j] + (c.speedKmh[j + 1] - c.speedKmh[j]) * f
                    } else if (t - c.t[j] <= 3_000) {
                        px[ci][s] = c.x[j]; pz[ci][s] = c.z[j]; sp[ci][s] = c.speedKmh[j]
                    } else {
                        px[ci][s] = Float.NaN; pz[ci][s] = Float.NaN; sp[ci][s] = 0f
                    }
                }
            }

            class Candidate(val a: Int, val b: Int, val s: Int, val d: Float, val drop: Float, val score: Float)
            val found = ArrayList<Candidate>()
            val lookBack = max(1, 400 / step)
            val lookAhead = max(2, 1_200 / step)

            for (a in 0 until cn) for (b in a + 1 until cn) {
                var inWindow = false
                var minD = Float.MAX_VALUE
                var minS = 0
                fun finish() {
                    if (!inWindow) return
                    inWindow = false
                    val s = minS
                    val beforeFrom = max(0, s - lookBack)
                    val afterTo = min(steps - 1, s + lookAhead)
                    var maxA = 0f; var maxB = 0f
                    for (k in beforeFrom..s) { maxA = max(maxA, sp[a][k]); maxB = max(maxB, sp[b][k]) }
                    var minA = Float.MAX_VALUE; var minB = Float.MAX_VALUE
                    for (k in s..afterTo) { minA = min(minA, sp[a][k]); minB = min(minB, sp[b][k]) }
                    val dropA = maxA - minA
                    val dropB = maxB - minB
                    val drop = max(dropA, dropB)
                    if (max(maxA, maxB) < MOVING_KMH) return
                    val hit = minD < CONTACT_SURE_M || (minD < CONTACT_NEAR_M && drop >= CONTACT_DROP_KMH)
                    if (!hit) return
                    found.add(Candidate(a, b, s, minD, drop, drop + (CONTACT_NEAR_M - minD) * 10f))
                }
                for (s in 0 until steps) {
                    val ax = px[a][s]; val bx = px[b][s]
                    if (ax.isNaN() || bx.isNaN()) { finish(); continue }
                    val dx = ax - bx
                    if (abs(dx) > CONTACT_WINDOW_M) { finish(); continue }
                    val dz = pz[a][s] - pz[b][s]
                    val d = sqrt(dx * dx + dz * dz)
                    if (d < CONTACT_WINDOW_M) {
                        if (!inWindow) { inWindow = true; minD = d; minS = s }
                        else if (d < minD) { minD = d; minS = s }
                    } else finish()
                }
                finish()
            }

            // One incident per pair per few seconds: keep the strongest.
            found.sortWith(compareBy<Candidate>({ it.a }, { it.b }, { it.s }))
            val kept = ArrayList<Candidate>()
            for (cand in found) {
                val prev = kept.lastOrNull()
                if (prev != null && prev.a == cand.a && prev.b == cand.b && (cand.s - prev.s) * step < MERGE_MS) {
                    if (cand.score > prev.score) kept[kept.size - 1] = cand
                } else kept.add(cand)
            }

            for (cand in kept) {
                val a = cand.a; val b = cand.b; val s = cand.s
                val s0 = max(0, s - 1); val s1 = min(steps - 1, s + 1)
                var fax = px[a][s1] - px[a][s0]; var faz = pz[a][s1] - pz[a][s0]
                var fbx = px[b][s1] - px[b][s0]; var fbz = pz[b][s1] - pz[b][s0]
                val la = sqrt(fax * fax + faz * faz)
                val lb = sqrt(fbx * fbx + fbz * fbz)
                var rx = px[b][s] - px[a][s]; var rz = pz[b][s] - pz[a][s]
                val lr = sqrt(rx * rx + rz * rz)
                var behind = -1
                if (la > 0.5f && lb > 0.5f && lr > 0.01f) {
                    fax /= la; faz /= la; fbx /= lb; fbz /= lb; rx /= lr; rz /= lr
                    val aToB = fax * rx + faz * rz        // A points at B
                    val bAway = fbx * rx + fbz * rz       // B drives away from A
                    val bToA = -(fbx * rx + fbz * rz)     // B points at A
                    val aAway = -(fax * rx + faz * rz)    // A drives away from B
                    if (aToB > 0.7f && bAway > 0.5f) behind = a
                    else if (bToA > 0.7f && aAway > 0.5f) behind = b
                }
                val rear = behind >= 0
                val ids = if (rear) {
                    if (behind == a) listOf(cars[a].id, cars[b].id) else listOf(cars[b].id, cars[a].id)
                } else listOf(cars[a].id, cars[b].id)
                val sev = if (cand.drop >= 60f) 3 else if (cand.drop >= 30f) 2 else 1
                val kind = if (rear) "rear contact" else "side contact"
                val detail = if (cand.drop >= 10f) "$kind, speed dropped ${cand.drop.toInt()} km/h" else kind
                val t = s * step
                out.add(
                    Incident(
                        Type.CONTACT, max(0, t - 500), t + 500, ids, rear, sev, detail,
                        (px[a][s] + px[b][s]) / 2f, (pz[a][s] + pz[b][s]) / 2f,
                    ),
                )
            }
        }

        out.sortBy { it.startMs }
        return out
    }
}
