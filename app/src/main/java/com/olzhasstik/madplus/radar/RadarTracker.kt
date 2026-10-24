package com.olzhasstik.madplus.radar

import com.olzhasstik.madplus.net.TelemetryParser
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin


internal class RadarTracker {
    companion object {
        const val RANGE = 35f
        const val STALE_MS = 1_500L
        private const val HEIGHT_LIMIT = 5f
        private const val LOCAL_STALE_MS = 1_000L
        private const val INTERVAL_SMOOTHING = 0.08f
        private const val MAX_EXTRAPOLATION_MS = 80L
        private const val MAX_ADAPTIVE_EXTRAPOLATION_MS = 250L
        private const val VELOCITY_WINDOW_MS = 120L
        private const val HISTORY_MS = 600L
        private const val HISTORY_LIMIT = 32
        private const val MAX_OPPONENTS = 256
        private const val RESET_GAP_MS = 2_500L
        private const val MAX_SPEED = 300f
        private const val SMOOTHING_MS = 10f
        private const val MIN_ALONGSIDE_LATERAL_METERS = 1.5f
        private const val FADE_START_MS = 250L
        private const val FADE_END_MS = 650L
    }

    data class Contact(
        var playerId: Int, var right: Float, var forward: Float,
        var headingDeg: Float, var alpha: Float, var alongside: Boolean,
        var ageMs: Long = 0L,
    )
    data class Frame(var hasLocal: Boolean, val contacts: List<Contact>)
    private class Pose {
        var x = 0f
        var y = 0f
        var z = 0f
        var yaw = 0f
        var receivedAt = 0L
        var clock = 0f
        var hasClock = false
    }
    private data class DisplayContact(
        var right: Float, var forward: Float, var yaw: Float,
        var updatedAt: Long, var alongside: Boolean = false,
        var forwardVel: Float = 0f,
        var velAt: Long = 0L, var velForward: Float = 0f,
    )
    private class ScratchPose {
        var x = 0f
        var y = 0f
        var z = 0f
        var yaw = 0f
    }

    private class MotionTrack {
        val history = ArrayDeque<Pose>()
        val latest: Pose get() = history.last()
        var display: DisplayContact? = null

        /** Smoothed packet interval used to bound short prediction through packet jitter. */
        var meanIntervalMs = 33f

        fun extrapolationMs(): Long =
            (meanIntervalMs * 1.3f).toLong()
                .coerceIn(MAX_EXTRAPOLATION_MS, MAX_ADAPTIVE_EXTRAPOLATION_MS)

        
        fun add(pose: Pose, pool: ArrayDeque<Pose>): Int {
            val previous = history.lastOrNull()
            if (previous != null && pose.receivedAt < previous.receivedAt) return 0
            val dt = if (previous == null) 0L else pose.receivedAt - previous.receivedAt
            val limit = maxOf(15f, MAX_SPEED * dt / 1000f)
            val reset = previous != null && (dt > RESET_GAP_MS ||
                distanceSquared(previous, pose) > limit * limit)
            if (reset) {
                recycleAll(pool)
                display = null
                meanIntervalMs = 33f
            } else if (previous != null && dt in 1L..500L) {
                val d = dt.toFloat()
                meanIntervalMs += (d - meanIntervalMs) * INTERVAL_SMOOTHING
            } else if (previous != null && dt == 0L) {
                
                
                pool.addLast(history.removeLast())
            }
            history.addLast(pose)
            while (history.size > HISTORY_LIMIT ||
                (history.size > 2 && pose.receivedAt - history.first().receivedAt > HISTORY_MS)) {
                pool.addLast(history.removeFirst())
            }
            return if (reset) 2 else 1
        }

        fun recycleAll(pool: ArrayDeque<Pose>) {
            while (history.isNotEmpty()) pool.addLast(history.removeFirst())
            display = null
        }

        fun atInto(time: Long, output: ScratchPose) {
            val first = history.first()
            if (time <= first.receivedAt) {
                copy(first, output)
                return
            }
            var previous = first
            for (next in history) {
                if (next.receivedAt >= time && next.receivedAt > previous.receivedAt) {
                    val fraction = (time - previous.receivedAt).toFloat() /
                        (next.receivedAt - previous.receivedAt)
                    output.x = previous.x + (next.x - previous.x) * fraction
                    output.y = previous.y + (next.y - previous.y) * fraction
                    output.z = previous.z + (next.z - previous.z) * fraction
                    output.yaw = previous.yaw + angleBetween(previous.yaw, next.yaw) * fraction
                    return
                }
                previous = next
            }
            val last = latest
            if (history.size < 2) {
                copy(last, output)
                return
            }
            
            
            var anchor: Pose? = null
            for (candidate in history) {
                if (last.receivedAt - candidate.receivedAt in 30L..maxOf(VELOCITY_WINDOW_MS, (meanIntervalMs * 1.5f).toLong())) {
                    anchor = candidate
                    break
                }
            }
            val anchorPose = anchor ?: run {
                copy(last, output)
                return
            }
            val span = (last.receivedAt - anchorPose.receivedAt).toFloat()
            val ahead = (time - last.receivedAt).coerceIn(0L, extrapolationMs()).toFloat()
            val seconds = span / 1000f
            if (distanceSquared(anchorPose, last) > MAX_SPEED * MAX_SPEED * seconds * seconds) {
                copy(last, output)
                return
            }
            val factor = ahead / span
            val yawStep = (angleBetween(anchorPose.yaw, last.yaw) / seconds)
                .coerceIn(-6f, 6f) * ahead / 1000f
            output.x = last.x + (last.x - anchorPose.x) * factor
            output.y = last.y + (last.y - anchorPose.y) * factor
            output.z = last.z + (last.z - anchorPose.z) * factor
            output.yaw = last.yaw + yawStep
        }

        private fun copy(source: Pose, output: ScratchPose) {
            output.x = source.x
            output.y = source.y
            output.z = source.z
            output.yaw = source.yaw
        }

        private fun distanceSquared(a: Pose, b: Pose): Float {
            val dx = b.x - a.x
            val dy = b.y - a.y
            val dz = b.z - a.z
            return dx * dx + dy * dy + dz * dz
        }
    }

    private var local: MotionTrack? = null
    private val opponents = HashMap<Int, MotionTrack>()
    private val posePool = ArrayDeque<Pose>()
    private val snapshotContacts = ArrayList<Contact>(16)
    private val snapshotFrame = Frame(false, snapshotContacts)
    private val ownScratch = ScratchPose()
    private val otherScratch = ScratchPose()

    @Synchronized
    fun clear() {
        local?.recycleAll(posePool)
        clearOpponents()
        local = null
        snapshotContacts.clear()
        snapshotFrame.hasLocal = false
    }

    private fun clearOpponents() {
        for (track in opponents.values) track.recycleAll(posePool)
        opponents.clear()
    }

    private fun obtainPose(): Pose =
        if (posePool.isEmpty()) Pose() else posePool.removeLast()

    fun onTelemetry(t: TelemetryParser.Telemetry, nowMs: Long) {
        onTelemetry(
            t.playerId, t.x, t.y, t.z, t.rotX, t.rotY, t.rotZ, t.rotW,
            t.gameClock ?: 0f, t.gameClock?.isFinite() == true, t.isLocalPlayer, nowMs,
        )
    }

    fun onTelemetry(
        playerId: Int,
        x: Float,
        y: Float,
        z: Float,
        rotX: Float,
        rotY: Float,
        rotZ: Float,
        rotW: Float,
        clock: Float?,
        isLocalPlayer: Boolean,
        nowMs: Long,
    ) {
        onTelemetry(
            playerId, x, y, z, rotX, rotY, rotZ, rotW,
            clock ?: 0f, clock != null, isLocalPlayer, nowMs,
        )
    }

    fun onTelemetry(
        playerId: Int,
        x: Float,
        y: Float,
        z: Float,
        rotX: Float,
        rotY: Float,
        rotZ: Float,
        rotW: Float,
        clockValue: Float,
        hasClock: Boolean,
        isLocalPlayer: Boolean,
        nowMs: Long,
    ) {
        if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return
        val norm = rotX * rotX + rotY * rotY + rotZ * rotZ + rotW * rotW
        if (!norm.isFinite() || norm < 0.0001f) return
        val yaw = atan2(2f * (rotW * rotY + rotX * rotZ),
            norm - 2f * (rotX * rotX + rotY * rotY))
        val pose = obtainPose()
        pose.x = x
        pose.y = y
        pose.z = z
        pose.yaw = yaw
        pose.receivedAt = nowMs
        pose.clock = clockValue
        pose.hasClock = hasClock
        if (isLocalPlayer) {
        val previous = local?.latest
        if (previous != null && nowMs < previous.receivedAt) {
            posePool.addLast(pose)
            return
        }
        if (hasClock && previous?.hasClock == true) {
            if (clockValue < previous.clock - 0.5f) clear()
            else if (clockValue < previous.clock) {
                posePool.addLast(pose)
                return
            }
        }
        val track = local ?: MotionTrack().also { local = it }
        when (track.add(pose, posePool)) {
            0 -> posePool.addLast(pose)
            2 -> clearOpponents()
        }
        } else if (playerId in 0..255) {
            if (opponents.size >= MAX_OPPONENTS && playerId !in opponents) {
                posePool.addLast(pose)
                return
            }
            val track = opponents.getOrPut(playerId) { MotionTrack() }
            if (track.add(pose, posePool) == 0) posePool.addLast(pose)
        } else {
        posePool.addLast(pose)
        }
    }

    fun snapshot(nowMs: Long): Frame {
        val iterator = opponents.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (nowMs - entry.value.latest.receivedAt > maxOf(STALE_MS, entry.value.extrapolationMs() + 600L)) {
                entry.value.recycleAll(posePool)
                iterator.remove()
            }
        }
        val ownTrack = local ?: return snapshotFrame.also {
            snapshotContacts.clear()
            it.hasLocal = false
        }
        if (nowMs - ownTrack.latest.receivedAt > LOCAL_STALE_MS) {
            clearOpponents()
            snapshotContacts.clear()
            snapshotFrame.hasLocal = false
            return snapshotFrame
        }
        var contactIndex = 0
        var ownPoseTime = Long.MIN_VALUE
        var ownSine = 0f
        var ownCosine = 0f
        for ((id, track) in opponents) {
            
            
            // Sparse (far) cars are legitimately silent for longer; only age beyond their own horizon counts.
            val sparseSlack = track.extrapolationMs() - MAX_EXTRAPOLATION_MS
            val age = maxOf(0L, nowMs - track.latest.receivedAt - sparseSlack,
                nowMs - ownTrack.latest.receivedAt)
            if (age >= FADE_END_MS) {
                track.display = null
                continue
            }
            val alpha = (1f - (age - FADE_START_MS).coerceAtLeast(0L).toFloat() /
                (FADE_END_MS - FADE_START_MS)).coerceIn(0f, 1f)
            val time = maxOf(nowMs, ownTrack.history.first().receivedAt, track.history.first().receivedAt)
            val canAdvance = time <= track.latest.receivedAt + track.extrapolationMs() &&
                time <= ownTrack.latest.receivedAt + ownTrack.extrapolationMs()
            if (!canAdvance) {
                
                
                
                track.display?.let { previous ->
                    previous.alongside = false
                    val contact = reusableContact(contactIndex++)
                    contact.playerId = id
                    contact.right = previous.right
                    contact.forward = previous.forward
                    contact.headingDeg = Math.toDegrees(previous.yaw.toDouble()).toFloat()
                    contact.alpha = alpha
                    contact.alongside = false
                    contact.ageMs = age
                }
                continue
            }
            
            
            // Opponents commonly share a render time; sample the local pose once.
            if (time != ownPoseTime) {
                ownTrack.atInto(time, ownScratch)
                ownSine = sin(ownScratch.yaw)
                ownCosine = cos(ownScratch.yaw)
                ownPoseTime = time
            }
            track.atInto(time, otherScratch)
            val dx = otherScratch.x - ownScratch.x
            val dz = otherScratch.z - ownScratch.z
            if (dx * dx + dz * dz > RANGE * RANGE ||
                abs(otherScratch.y - ownScratch.y) > HEIGHT_LIMIT
            ) {
                track.display = null
                continue
            }
            val sine = ownSine
            val cosine = ownCosine
            val right = dx * cosine - dz * sine
            val forward = dx * sine + dz * cosine
            val relativeYaw = angleBetween(ownScratch.yaw, otherScratch.yaw)
            val display = track.display ?: DisplayContact(right, forward, relativeYaw, nowMs)
                .also { track.display = it }
            
            
            val elapsed = (nowMs - display.updatedAt).coerceIn(0L, 100L)
            val weight = 1f - exp(-elapsed.toFloat() / SMOOTHING_MS)
            display.right += (right - display.right) * weight
            display.forward += (forward - display.forward) * weight
            // Relative speed over a >=60 ms window: per-frame deltas are far too noisy (packets arrive in steps).
            if (display.velAt == 0L) {
                display.velAt = nowMs
                display.velForward = display.forward
            } else if (nowMs - display.velAt >= 60L) {
                val vel = (display.forward - display.velForward) / ((nowMs - display.velAt) / 1000f)
                display.forwardVel += (vel.coerceIn(-25f, 25f) - display.forwardVel) * 0.35f
                display.velAt = nowMs
                display.velForward = display.forward
            }
            display.yaw = angleBetween(0f, display.yaw + angleBetween(display.yaw, relativeYaw) * weight)
            display.updatedAt = nowMs
            
            val lateralDistance = abs(display.right)
            val lead = (display.forwardVel * track.extrapolationMs() / 1000f)
                .coerceIn(-2.5f, 2.5f)
            val longitudinalDistance = abs(display.forward + lead)
            val distance = kotlin.math.hypot(display.right, display.forward)
            // Alongside = bodies truly overlapping lengthwise; anything further ahead/behind is not.
            val releaseMargin = if (display.alongside) 0.2f else 0f
            display.alongside =
                lateralDistance >= MIN_ALONGSIDE_LATERAL_METERS - releaseMargin &&
                    lateralDistance <= 5.5f + releaseMargin &&
                    longitudinalDistance <= 2.2f + releaseMargin &&
                    distance <= 6f + releaseMargin
            val contact = reusableContact(contactIndex++)
            contact.playerId = id
            contact.right = display.right
            contact.forward = display.forward
            contact.headingDeg = Math.toDegrees(display.yaw.toDouble()).toFloat()
            contact.alpha = alpha
            contact.alongside = display.alongside
            contact.ageMs = age
        }
        while (snapshotContacts.size > contactIndex) snapshotContacts.removeAt(snapshotContacts.lastIndex)
        snapshotContacts.sortWith(
            compareBy<Contact> { it.right * it.right + it.forward * it.forward }
                .thenBy { it.playerId },
        )
        snapshotFrame.hasLocal = true
        return snapshotFrame
    }

    private fun reusableContact(index: Int): Contact {
        if (index < snapshotContacts.size) return snapshotContacts[index]
        return Contact(0, 0f, 0f, 0f, 0f, false).also { snapshotContacts.add(it) }
    }
}

private fun angleBetween(from: Float, to: Float): Float = atan2(sin(to - from), cos(to - from))
