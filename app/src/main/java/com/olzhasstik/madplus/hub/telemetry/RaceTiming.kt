package com.olzhasstik.madplus.hub.telemetry

import android.content.Context
import com.olzhasstik.madplus.net.TelemetryParser
import com.olzhasstik.madplus.hub.telemetry.LapTracker.Sector
import com.olzhasstik.madplus.hub.telemetry.LapTracker.SectorColor
import kotlin.math.hypot
import kotlin.math.max








class RaceTiming(context: Context) {
    private companion object {
        const val MASK = 0xFFFFFFFFL
        const val MAX_LAP_MS = 20 * 60 * 1000L
        const val PROFILE_SAMPLES = 512
        const val MAX_POSES = 24_000
    }
    private val prefs = context.applicationContext.getSharedPreferences("madplus_race_timing_v1", Context.MODE_PRIVATE)
    private var sessionId: Long? = null
    private var previousStamp: Long? = null
    private var clockMs = 0L
    private var lastSequence: Int? = null
    private var previousGameClock: Float? = null
    private var lapNumber = 0
    private var startMs: Long? = null
    private var lastSeconds: Float? = null
    private var bestSeconds: Float? = null
    private var recordSeconds: Float? = null
    private var bestProfile: FloatArray? = null
    private var sessionBestProfile: FloatArray? = null
    private var trackId: String? = null
    private val recordSectors = FloatArray(3) { Float.NaN }
    private var finishedAt: Long? = null
    private var finishedSectors = List(3) { Sector() }
    private var finishDelta: Float? = null
    private var lastPose: Pose? = null
    private val poses = ArrayDeque<Pose>()
    private var path: LapPath? = null
    private var poseOverflow = false

    private data class Pose(val ms: Long, val x: Float, val y: Float, val z: Float)
    private data class Progress(val fraction: Float, val seconds: Float)

    
    private fun advanceClock(stamp: Long, connection: Long): Long? {
        if (stamp !in 0..MASK) return null
        if (sessionId != connection) {
            resetSession()
            sessionId = connection
        }
        val previous = previousStamp
        if (previous != null) {
            val step = (stamp - previous) and MASK
            if (step > MASK / 2) return null
            clockMs += step
        }
        previousStamp = stamp
        return clockMs
    }

    @Synchronized
    fun onPosition(t: TelemetryParser.Telemetry, identifiedTrackId: String?) {
        onPosition(
            t.isLocalPlayer, t.gameClock, t.x, t.y, t.z,
            t.senderTimeMs, t.senderSessionId, identifiedTrackId,
        )
    }

    @Synchronized
    fun onPosition(
        isLocalPlayer: Boolean,
        gameClock: Float?,
        x: Float,
        y: Float,
        z: Float,
        senderTimeMs: Long?,
        senderSessionId: Long?,
        identifiedTrackId: String?,
    ) {
        if (!isLocalPlayer || gameClock == null || !gameClock.isFinite() ||
            !x.isFinite() || !y.isFinite() || !z.isFinite()) return
        val stamp = senderTimeMs ?: return
        val connection = senderSessionId ?: return
        if (sessionId == connection && previousStamp?.let { ((stamp - it) and MASK) > MASK / 2 } == true) return
        if (sessionId == connection && previousGameClock?.let { gameClock < it - 0.5f } == true) resetSession()
        val time = advanceClock(stamp, connection) ?: return
        previousGameClock = gameClock
        val point = Pose(time, x, y, z)
        if (lastPose?.ms == time) return
        lastPose = point
        if (startMs != null) {
            if (poses.size < MAX_POSES) poses.addLast(point) else poseOverflow = true
        }
        if (identifiedTrackId != null && identifiedTrackId != trackId) {
            selectTrack(identifiedTrackId)
            rebuildPath()
        } else {
            path?.add(point)
        }
    }

    @Synchronized
    fun onLapEvent(event: TelemetryParser.RaceLapEvent) {
        if (event.lapNumber !in 1..1000) return
        if (sessionId == event.senderSessionId) {
            val previous = lastSequence
            
            if (previous != null && event.reliableSequence - previous <= 0) return
        }
        val time = advanceClock(event.senderTimeMs, event.senderSessionId) ?: return
        lastSequence = event.reliableSequence
        if (event.lapNumber != 1 && event.lapNumber <= lapNumber) return
        if (event.lapNumber == 1) {
            lastSeconds = null
            bestSeconds = null
            finishedAt = null
            finishDelta = null
            finishedSectors = List(3) { Sector() }
        } else {
            val start = startMs
            val duration = start?.let { time - it }
            
            if (event.lapNumber == lapNumber + 1 && duration != null && duration in 10_000L..MAX_LAP_MS) {
                completeLap(duration / 1000f, time)
            } else {
                finishedAt = null
                finishDelta = null
            }
        }
        lapNumber = event.lapNumber
        startMs = time
        poses.clear()
        lastPose?.takeIf { time - it.ms in 0..250 }?.let(poses::addLast)
        poseOverflow = false
        rebuildPath()
    }

    private fun selectTrack(id: String) {
        trackId = id
        recordSeconds = prefs.getFloat("$id:best", Float.NaN).takeIf { it.isFinite() && it >= 10f }
        bestProfile = prefs.getString("$id:profile:$PROFILE_SAMPLES", null)?.split(',')
            ?.map { it.toFloatOrNull() ?: Float.NaN }?.toFloatArray()?.takeIf(::validProfile)
        val sectors = prefs.getString("$id:sectors", null)?.split(',')
        for (i in 0..2) recordSectors[i] = sectors?.getOrNull(i)?.toFloatOrNull()
            ?.takeIf { it.isFinite() && it > 0f } ?: Float.NaN
    }

    private fun rebuildPath() {
        path = startMs?.let { start -> trackTimingRefs[trackId]?.let { ref ->
            LapPath(ref, start).also { p -> poses.forEach(p::add) }
        } }
    }

    private fun completeLap(seconds: Float, time: Long) {
        val profile = if (!poseOverflow) path?.finish(seconds, time) else null
        val oldReference = sessionBestProfile
        finishDelta = oldReference?.let { seconds - it.last() }
        lastSeconds = seconds
        bestSeconds = minOf(bestSeconds ?: seconds, seconds)
        recordSeconds = minOf(recordSeconds ?: seconds, seconds)
        finishedAt = time
        finishedSectors = if (profile != null) List(3) { i ->
            val duration = profileTime(profile, (i + 1) / 3f) - profileTime(profile, i / 3f)
            val color = sectorColor(i, duration)
            recordSectors[i] = minOf(recordSectors[i].takeIf { it.isFinite() } ?: duration, duration)
            Sector(1f, duration, color)
        } else List(3) { Sector(1f) }
        
        
        if (profile != null && (sessionBestProfile == null || seconds < sessionBestProfile!!.last())) {
            sessionBestProfile = profile
            if (finishDelta == null && oldReference != null) finishDelta = 0f
        }
        if (profile != null && (bestProfile == null || seconds < bestProfile!!.last())) {
            bestProfile = profile
        }
        trackId?.let { id ->
            val edit = prefs.edit().putFloat("$id:best", recordSeconds!!)
            bestProfile?.let { edit.putString("$id:profile:$PROFILE_SAMPLES", it.joinToString(",")) }
            edit.putString("$id:sectors", recordSectors.joinToString(",")).apply()
        }
    }

    private fun sectorColor(index: Int, seconds: Float): SectorColor = when {
        !recordSectors[index].isFinite() -> SectorColor.PURPLE
        seconds < recordSectors[index] - 0.001f -> SectorColor.PURPLE
        seconds <= recordSectors[index] + 0.001f -> SectorColor.GREEN
        else -> SectorColor.YELLOW
    }

    
    @Synchronized
    fun snapshot(): LapTracker.TimingSnapshot? {
        val start = startMs ?: return null
        val elapsed = ((clockMs - start) / 1000f).coerceAtLeast(0f)
        val hold = finishedAt == start && clockMs - start < 2500
        val currentPath = path?.takeIf { it.valid && !poseOverflow }
        val fraction = currentPath?.fraction ?: 0f
        val reference = sessionBestProfile
        val delta = if (hold) finishDelta else if (currentPath != null && reference != null) {
            elapsed - profileTime(reference, fraction)
        } else null
        val sectors = if (hold) finishedSectors else List(3) { i ->
            if (currentPath == null) return@List Sector()
            val fill = (fraction * 3f - i).coerceIn(0f, 1f)
            val begin = if (i == 0) 0f else currentPath.timeAt(i / 3f) ?: return@List Sector()
            
            val end = if (i < 2) currentPath.timeAt((i + 1) / 3f) else null
            if (end != null) Sector(1f, end - begin, sectorColor(i, end - begin))
            else if (fill > 0f || i == 0) {
                val seconds = (elapsed - begin).coerceAtLeast(0f)
                Sector(fill, seconds, when {
                    !recordSectors[i].isFinite() -> SectorColor.GREEN
                    seconds <= recordSectors[i] * fill + 0.001f -> SectorColor.GREEN
                    else -> SectorColor.NEUTRAL
                })
            } else Sector()
        }
        return LapTracker.TimingSnapshot(trackId, elapsed, lastSeconds, bestSeconds, recordSeconds,
            delta, lapNumber, sectors, hold, raceSynchronized = true)
    }

    @Synchronized
    fun resetSession() {
        sessionId = null; previousStamp = null; clockMs = 0L; lastSequence = null
        previousGameClock = null; lapNumber = 0; startMs = null
        lastSeconds = null; bestSeconds = null; recordSeconds = null
        bestProfile = null; sessionBestProfile = null
        trackId = null; recordSectors.fill(Float.NaN)
        finishedAt = null; finishedSectors = List(3) { Sector() }; finishDelta = null
        lastPose = null; poses.clear(); path = null; poseOverflow = false
    }

    private fun validProfile(p: FloatArray): Boolean = p.size == PROFILE_SAMPLES + 1 &&
        p.first() == 0f && p.last() >= 10f && p.all { it.isFinite() && it >= 0f } &&
        (1 until p.size).all { p[it] >= p[it - 1] }

    private fun profileTime(p: FloatArray, fraction: Float): Float {
        val index = fraction.coerceIn(0f, 1f) * PROFILE_SAMPLES
        val lo = index.toInt().coerceAtMost(PROFILE_SAMPLES - 1)
        return p[lo] + (p[lo + 1] - p[lo]) * (index - lo)
    }

    private inner class LapPath(val ref: TrackTimingRef, val start: Long) {
        var valid = true
        var fraction = 0f
        private var previous: Pose? = null
        private var previousProjection: TrackProjection? = null
        private var distance = 0.0
        private var origin: Double? = null
        private var furthest = 0.0
        private val points = ArrayList<Progress>()

        fun add(pose: Pose) {
            if (!valid) return
            val prev = previous
            if (prev != null && pose.ms <= prev.ms) return
            val moved = prev?.let { hypot(pose.x - it.x, pose.z - it.z) } ?: 0f
            if (prev != null && (pose.ms - prev.ms > 3000 ||
                    moved > max(30f, (pose.ms - prev.ms) * 0.3f))) { valid = false; return }
            val projection = ref.project(pose.x, pose.z, pose.y, previousProjection?.distance, max(15f, moved * 3f + 6f))
            if (projection == null || projection.distanceSquared > 35f * 35f) { valid = false; return }
            val priorProjection = previousProjection
            previous = pose
            previousProjection = projection
            if (prev == null || priorProjection == null) {
                distance = projection.distance.toDouble()
                if (pose.ms == start) {
                    origin = distance; furthest = distance; points.add(Progress(0f, 0f))
                } else if (pose.ms > start) valid = false
                return
            }
            val before = distance
            distance += ref.signedDistance(priorProjection.distance, projection.distance)
            if (origin == null) {
                if (pose.ms < start) return
                val blend = (start - prev.ms).toDouble() / (pose.ms - prev.ms)
                origin = before + (distance - before) * blend.coerceIn(0.0, 1.0)
                furthest = origin!!
                points.add(Progress(0f, 0f))
            }
            furthest = max(furthest, distance)
            if (furthest - distance > 25f) { valid = false; return }
            fraction = ((furthest - origin!!) / ref.ringLength).toFloat().coerceIn(0f, 1f)
            points.add(Progress(fraction, (pose.ms - start) / 1000f))
        }

        fun timeAt(target: Float): Float? {
            if (!valid || points.isEmpty() || target > points.last().fraction) return null
            if (target <= 0f) return 0f
            var lo = 0
            var hi = points.lastIndex
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (points[mid].fraction < target) lo = mid + 1 else hi = mid
            }
            val b = points[lo]
            val a = points[(lo - 1).coerceAtLeast(0)]
            if (b.fraction <= a.fraction) return b.seconds
            return a.seconds + (b.seconds - a.seconds) * ((target - a.fraction) / (b.fraction - a.fraction))
        }

        fun finish(seconds: Float, clock: Long): FloatArray? {
            val pose = previous ?: return null
            if (!valid || origin == null || clock - pose.ms !in 0..250 || fraction < 0.96f || points.isEmpty()) return null
            
            
            points.add(Progress(1f, seconds))
            val profile = FloatArray(PROFILE_SAMPLES + 1) { i ->
                if (i == PROFILE_SAMPLES) seconds else timeAt(i / PROFILE_SAMPLES.toFloat()) ?: Float.NaN
            }
            return profile.takeIf(::validProfile)
        }
    }
}
