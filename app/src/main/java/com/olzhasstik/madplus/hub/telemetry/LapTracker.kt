package com.olzhasstik.madplus.hub.telemetry

import android.content.Context
import android.content.SharedPreferences
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

class LapTracker(context: Context) {
    companion object {
        private const val PREFS_NAME = "madplus_lap_timing_v2"
        private const val IDENTIFY_DISTANCE = 400f
        private const val IDENTIFY_SAMPLE_SPACING = 4f
        private const val IDENTIFY_RETRY_DISTANCE = 100f
        private const val IDENTIFY_MAX_SAMPLES = 256
        private const val TRACK_DISTANCE_LIMIT = 35f
        private const val MAX_SPEED_UNITS_PER_SECOND = 300f
        private const val MAX_SAMPLE_GAP_SECONDS = 3f
        private const val NEW_TRACK_GAP_SECONDS = 8f
        private const val TIME_SAMPLES = 512
        private const val MIN_LAP_SECONDS = 10f
        private const val FINISH_DISPLAY_SECONDS = 1.0f
        
        
        
        private const val DEFAULT_PROJECT_ARC_STEP = 200f
    }

    private fun activeSectorColor(index: Int, seconds: Float, progress: Float): SectorColor {
        val personalBest = recordSectors[index].takeIf { it.isFinite() && it > 0f }
            ?: return SectorColor.GREEN
        val expected = personalBest * progress.coerceIn(0f, 1f)
        return if (seconds <= expected + 0.001f) SectorColor.GREEN else SectorColor.NEUTRAL
    }

    enum class SectorColor { NEUTRAL, GREEN, PURPLE, YELLOW }
    data class Sector(val progress: Float = 0f, val seconds: Float? = null,
        val color: SectorColor = SectorColor.NEUTRAL)
    data class TimingSnapshot(
        val trackId: String?, val currentSeconds: Float?, val lastSeconds: Float?,
        val bestSeconds: Float?, val recordSeconds: Float?, val deltaSeconds: Float?,
        val lapNumber: Int, val sectors: List<Sector>, val showingLastLap: Boolean = false,
        val raceSynchronized: Boolean = false,
    )
    data class TrackPosition(val distanceFromFinish: Float, val ringLength: Float)

    private data class Sample(val x: Float, val z: Float, val clock: Float, val y: Float?)
    private data class FinishCrossing(val fraction: Float, val x: Float, val z: Float)
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val identifyBuffer = ArrayDeque<Sample>()
    private var identifyDistance = 0f
    private var lastIdentifyDistance = 0f
    private var lastInput: Sample? = null
    private var identifiedRef: TrackTimingRef? = null
    private var finishDistance: Float? = null
    private var previousSample: Sample? = null
    private var previousProjection: TrackProjection? = null
    private var routeDistance = 0.0
    private var routeLaps = 0
    private var lostSince: Float? = null
    private var lapStartClock: Float? = null
    private var lapStartDistance = 0.0
    private var furthestDistance = 0.0
    private var nextCheckpoint = 1
    private var nextTimeSample = 1
    private var lapTimes = FloatArray(TIME_SAMPLES + 1) { Float.NaN }
    private var bestTimes: FloatArray? = null
    private var sessionBestTimes: FloatArray? = null
    private var sessionBestSeconds: Float? = null
    private val sessionBestSectors = FloatArray(3) { Float.NaN }
    private var recordSectors = FloatArray(3) { Float.NaN }
    private val sectorEnds = FloatArray(3) { Float.NaN }
    private val sectorColors = Array(3) { SectorColor.NEUTRAL }
    private var lastCompletedSectors = List(3) { Sector() }
    private var lastFinishDelta: Float? = null
    private var lastCompletedClock: Float? = null

    @Volatile var currentTrackId: String? = null
        private set
    @Volatile var lastDeltaSeconds: Float? = null
        private set
    @Volatile var lastWasPersonalBest = false
        private set
    @Volatile var lastIdentifyScore: Float? = null
        private set
    @Volatile var checkpointCrossCount = 0
        private set
    @Volatile var completedLapCount = 0
        private set
    @Volatile var lastLapSeconds: Float? = null
        private set
    @Volatile var currentLapProgress: Float? = null
        private set

    @Synchronized
    fun projectCurrentTrack(
        x: Float, z: Float, y: Float? = null,
        nearDistance: Float? = null,
        maxArcStep: Float = DEFAULT_PROJECT_ARC_STEP,
    ): TrackPosition? {
        val ref = identifiedRef ?: return null
        
        
        
        
        
        
        val projection = ref.project(x, z, y, nearDistance, maxArcStep)
        if (projection == null) return null
        if (projection.distanceSquared > TRACK_DISTANCE_LIMIT * TRACK_DISTANCE_LIMIT) return null
        val finish = finishDistance ?: 0f
        return TrackPosition(
            distanceFromFinish = ((projection.distance - finish + ref.ringLength) % ref.ringLength),
            ringLength = ref.ringLength,
        )
    }

    @Synchronized
    fun currentTrackPosition(x: Float, z: Float, y: Float? = null): TrackPosition? {
        val ref = identifiedRef ?: return null
        val sample = previousSample ?: return null
        if (sample.x != x || sample.z != z || sample.y != y) return null
        val projection = previousProjection ?: return null
        if (projection.distanceSquared > TRACK_DISTANCE_LIMIT * TRACK_DISTANCE_LIMIT) return null
        val finish = finishDistance ?: 0f
        return TrackPosition(
            distanceFromFinish = ((projection.distance - finish + ref.ringLength) % ref.ringLength),
            ringLength = ref.ringLength,
        )
    }

    @Synchronized
    fun onPosition(x: Float, z: Float, gameClock: Float, y: Float? = null) {
        if (!x.isFinite() || !z.isFinite() || !gameClock.isFinite() || gameClock <= 0f ||
            (y != null && !y.isFinite())
        ) return
        val sample = Sample(x, z, gameClock, y)
        val last = lastInput
        if (last != null) {
            val dt = gameClock - last.clock
            if (dt <= 0f) {
                if (dt > -0.5f) return
                resetSession()
            } else {
                val moved = hypot(x - last.x, z - last.z)
                if (moved > max(30f, dt * MAX_SPEED_UNITS_PER_SECOND)) {
                    resetSession()
                } else if (dt > NEW_TRACK_GAP_SECONDS) {
                    // Uzun kesinti (menu, oda/pist degisimi): taninan pist bayat olabilir; yeniden taninsin.
                    resetSession()
                } else if (dt > MAX_SAMPLE_GAP_SECONDS) {
                    resetProgress()
                    identifyBuffer.clear()
                    identifyDistance = 0f
                    lastIdentifyDistance = 0f
                }
            }
        }
        lastInput = sample
        val ref = identifiedRef
        if (ref == null) identify(sample) else track(sample, ref)
    }

    private fun identify(sample: Sample) {
        val last = identifyBuffer.lastOrNull()
        if (last != null) {
            val moved = hypot(sample.x - last.x, sample.z - last.z)
            if (moved < IDENTIFY_SAMPLE_SPACING) return
            identifyDistance += moved
        }
        identifyBuffer.addLast(sample)
        while (identifyBuffer.size > IDENTIFY_MAX_SAMPLES) identifyBuffer.removeFirst()
        if (identifyDistance < IDENTIFY_DISTANCE ||
            identifyDistance - lastIdentifyDistance < IDENTIFY_RETRY_DISTANCE
        ) return
        lastIdentifyDistance = identifyDistance
        var bestId: String? = null
        var bestScore = Float.POSITIVE_INFINITY
        var secondScore = Float.POSITIVE_INFINITY
        for ((id, ref) in trackTimingRefs) {
            var error = 0f
            var direction = 0f
            var directionSamples = 0
            var previous: Sample? = null
            for (point in identifyBuffer) {
                val projection = ref.project(point.x, point.z, point.y) ?: continue
                error += sqrt(projection.distanceSquared)
                previous?.let {
                    val dx = point.x - it.x
                    val dz = point.z - it.z
                    val length = hypot(dx, dz)
                    if (length > 0.1f) {
                        direction += ((dx * projection.tangentX + dz * projection.tangentZ) / length)
                            .coerceIn(-1f, 1f)
                        directionSamples++
                    }
                }
                previous = point
            }
            val directionPenalty = if (directionSamples > 0) {
                20f * (1f - direction / directionSamples)
            } else 0f
            val score = error / identifyBuffer.size + directionPenalty
            if (score < bestScore) {
                secondScore = bestScore
                bestScore = score
                bestId = id
            } else if (score < secondScore) secondScore = score
        }
        lastIdentifyScore = bestScore.takeIf { it.isFinite() }
        if (bestId == null || bestScore >= 25f || secondScore - bestScore < 3f) return
        val ref = trackTimingRefs.getValue(bestId)
        currentTrackId = bestId
        identifiedRef = ref
        finishDistance = ref.project(
            (ref.finish.a.x + ref.finish.b.x) * 0.5f,
            (ref.finish.a.y + ref.finish.b.y) * 0.5f,
        )?.distance
        bestTimes = loadBestTimes(bestId)
        recordSectors = loadRecordSectors(bestId)
        resetProgress()
        identifyDistance = 0f
        lastIdentifyDistance = 0f
        for (point in identifyBuffer) {
            if (identifiedRef !== ref) break
            track(point, ref)
        }
        identifyBuffer.clear()
    }

    private fun track(sample: Sample, ref: TrackTimingRef) {
        val previous = previousSample
        val lastProjection = previousProjection
        val moved = if (previous == null) 0f else hypot(sample.x - previous.x, sample.z - previous.z)
        val projection = ref.project(
            sample.x, sample.z, sample.y,
            lastProjection?.distance,
            max(15f, moved * 3f + 6f),
        )
        if (projection == null || projection.distanceSquared > TRACK_DISTANCE_LIMIT * TRACK_DISTANCE_LIMIT) {
            invalidateLap(preserveActiveLap = true)
            previousSample = null
            previousProjection = null
            val since = lostSince ?: sample.clock.also { lostSince = it }
            if (sample.clock - since > 2f && lapStartClock == null) {
                resetSession()
                lastInput = sample
                identify(sample)
            }
            return
        }
        lostSince = null
        previousSample = sample
        previousProjection = projection
        if (previous == null || lastProjection == null) {
            routeDistance = projection.distance.toDouble()
            routeLaps = 0
            return
        }
        val wrappedStep = ref.signedDistance(lastProjection.distance, projection.distance)
        val before = routeDistance
        if (wrappedStep > 0f && projection.distance < lastProjection.distance) routeLaps++
        if (wrappedStep < 0f && projection.distance > lastProjection.distance) routeLaps--
        routeDistance = routeLaps.toDouble() * ref.ringLength + projection.distance
        val step = routeDistance - before
        val dt = sample.clock - previous.clock
        if (dt <= 0f) return
        if (lapStartClock != null) {
            furthestDistance = max(furthestDistance, routeDistance)
            if (furthestDistance - routeDistance > 25f) invalidateLap()
        }
        val finishCrossing = if (step > 0.0) {
            finishGateCrossing(previous, sample, ref.finish)
        } else {
            null
        }
        val crossingRouteDistance = finishCrossing?.let { crossing ->
            val routeAtCrossing = before + step * crossing.fraction
            val finish = finishDistance
            if (finish == null) routeAtCrossing
            else routeAtCrossing + ref.signedDistance(
                (routeAtCrossing % ref.ringLength.toDouble()).toFloat(),
                finish,
            ).toDouble()
        }
        val crossingClock = finishCrossing?.let {
            (previous.clock + dt * it.fraction).toFloat()
        }

        if (lapStartClock == null) {
            if (crossingRouteDistance == null || crossingClock == null) return
            beginLap(crossingClock, crossingRouteDistance)
            checkpointCrossCount++
            return
        }

        val start = lapStartClock ?: return
        val timingRouteDistance = crossingRouteDistance ?: routeDistance
        val timingClock = crossingClock ?: sample.clock
        if (step > 0f) {
            recordTimes(ref, before, timingRouteDistance, previous.clock, timingClock)
        }
        var finishDelta: Float? = null
        var crossedFinish = false
        while (step > 0f && nextCheckpoint <= 3) {
            val target = lapStartDistance + if (nextCheckpoint == 3) ref.ringLength
                else ref.ringLength * nextCheckpoint / 3f
            val crossingDistance = if (nextCheckpoint == 3) crossingRouteDistance else routeDistance
            if (crossingDistance == null || crossingDistance < target) break
            val crossClock = if (nextCheckpoint == 3) {
                crossingClock ?: break
            } else {
                (previous.clock + (target - before) / step * dt).toFloat()
            }
            checkpointCrossCount++
            val index = nextCheckpoint - 1
            sectorEnds[index] = crossClock - start
            val sectorSeconds = sectorEnds[index] - if (index == 0) 0f else sectorEnds[index - 1]
            sectorColors[index] = sectorColorForSplit(index, sectorSeconds)
            if (nextCheckpoint == 3) {
                val elapsed = crossClock - start
                finishDelta = sessionBestTimes?.let { elapsed - it.last() }
                completeLap(elapsed, crossClock)
                if (finishDelta == null && sessionBestTimes != null) finishDelta = 0f
                
                
                lastFinishDelta = finishDelta ?: 0f
                beginLap(crossClock, crossingRouteDistance ?: target)
                crossedFinish = true
                break
            }
            nextCheckpoint++
        }
        if (finishCrossing != null && crossingClock != null && !crossedFinish) {
            
            
            completeLap(crossingClock - start, crossingClock)
            beginLap(crossingClock, crossingRouteDistance ?: routeDistance)
            crossedFinish = true
        }
        val best = sessionBestTimes
        val elapsed = sample.clock - (lapStartClock ?: return)
        val fraction = ((routeDistance - lapStartDistance) / ref.ringLength).coerceIn(0.0, 1.0).toFloat()
        currentLapProgress = fraction
        lastDeltaSeconds = if (crossedFinish) finishDelta else best?.let {
            elapsed - referenceTime(it, fraction)
        }
    }

    





    private fun finishGateCrossing(
        previous: Sample,
        current: Sample,
        gate: TrackCheckpoint,
    ): FinishCrossing? {
        val moveX = current.x - previous.x
        val moveZ = current.z - previous.z
        val gateX = gate.b.x - gate.a.x
        val gateZ = gate.b.y - gate.a.y
        val denominator = cross(moveX, moveZ, gateX, gateZ)
        if (kotlin.math.abs(denominator) < 1e-6f) return null

        val fromGateX = gate.a.x - previous.x
        val fromGateZ = gate.a.y - previous.z
        val alongMove = cross(fromGateX, fromGateZ, gateX, gateZ) / denominator
        val alongGate = cross(fromGateX, fromGateZ, moveX, moveZ) / denominator
        
        
        if (alongMove !in 0f..1f || alongGate !in -0.25f..1.25f) return null

        
        
        val tangent = previousProjection ?: return null
        if (moveX * tangent.tangentX + moveZ * tangent.tangentZ <= 0f) return null
        return FinishCrossing(
            fraction = alongMove,
            x = previous.x + moveX * alongMove,
            z = previous.z + moveZ * alongMove,
        )
    }

    private fun cross(ax: Float, az: Float, bx: Float, bz: Float): Float =
        ax * bz - az * bx

    private fun beginLap(clock: Float, distance: Double) {
        lapStartClock = clock
        currentLapProgress = 0f
        lapStartDistance = distance
        furthestDistance = distance
        nextCheckpoint = 1
        nextTimeSample = 1
        lapTimes = FloatArray(TIME_SAMPLES + 1) { Float.NaN }
        lapTimes[0] = 0f
        sectorEnds.fill(Float.NaN)
        sectorColors.fill(SectorColor.NEUTRAL)
        lastDeltaSeconds = null
    }

    private fun recordTimes(ref: TrackTimingRef, from: Double, to: Double, fromClock: Float, toClock: Float) {
        val start = lapStartClock ?: return
        if (to <= from) return
        while (nextTimeSample <= TIME_SAMPLES) {
            val distance = lapStartDistance + ref.ringLength * nextTimeSample / TIME_SAMPLES
            if (distance > to) break
            val fraction = ((distance - from) / (to - from)).coerceIn(0.0, 1.0).toFloat()
            lapTimes[nextTimeSample++] = fromClock + (toClock - fromClock) * fraction - start
        }
    }

    private fun referenceTime(times: FloatArray, fraction: Float): Float {
        val index = (fraction * TIME_SAMPLES).coerceIn(0f, TIME_SAMPLES.toFloat())
        val lo = index.toInt().coerceAtMost(TIME_SAMPLES - 1)
        return times[lo] + (times[lo + 1] - times[lo]) * (index - lo)
    }

    private fun sectorColorForSplit(index: Int, seconds: Float): SectorColor {
        
        
        val personalBest = recordSectors[index].takeIf { it.isFinite() && it > 0f }
        return when {
            personalBest == null -> SectorColor.PURPLE
            seconds < personalBest - 0.001f -> SectorColor.PURPLE
            seconds <= personalBest + 0.001f -> SectorColor.GREEN
            else -> SectorColor.YELLOW
        }
    }

    private fun completeLap(elapsed: Float, clock: Float) {
        if (elapsed < MIN_LAP_SECONDS) return
        lapTimes[TIME_SAMPLES] = elapsed
        val finalizedProfile = finalizeProfile(lapTimes, elapsed)
        completedLapCount++
        lastLapSeconds = elapsed
        lastCompletedClock = clock
        sessionBestSeconds = minOf(sessionBestSeconds ?: elapsed, elapsed)
        lastCompletedSectors = List(3) { i ->
            if (!sectorEnds[i].isFinite()) {
                Sector()
            } else {
                val seconds = sectorEnds[i] - if (i == 0) 0f else sectorEnds[i - 1]
                sessionBestSectors[i] =
                    minOf(sessionBestSectors[i].takeIf { it.isFinite() } ?: seconds, seconds)
                recordSectors[i] =
                    minOf(recordSectors[i].takeIf { it.isFinite() } ?: seconds, seconds)
                Sector(1f, seconds, sectorColors[i])
            }
        }
        currentTrackId?.let { id ->
            prefs.edit().putString("$id:sectors1", recordSectors.joinToString(",")).apply()
        }
        lastWasPersonalBest = bestTimes?.let { elapsed < it.last() } ?: true
        if (sessionBestTimes == null || elapsed < sessionBestTimes!!.last()) {
            sessionBestTimes = finalizedProfile.copyOf()
        }
        if (lastWasPersonalBest) {
            bestTimes = finalizedProfile.copyOf()
            currentTrackId?.let { id ->
                prefs.edit().putString(profileKey(id), finalizedProfile.joinToString(",")).apply()
            }
        }
    }

    private fun finalizeProfile(source: FloatArray, elapsed: Float): FloatArray {
        val result = source.copyOf()
        result[0] = 0f
        result[TIME_SAMPLES] = elapsed
        var previous = 0f
        for (i in 1 until TIME_SAMPLES) {
            val value = result[i]
            result[i] = if (value.isFinite()) max(previous, value) else previous
            previous = result[i]
        }
        for (i in TIME_SAMPLES - 1 downTo 1) {
            if (result[i] > elapsed) result[i] = elapsed
        }
        return result
    }

    private fun profileKey(trackId: String) = "$trackId:profile1:$TIME_SAMPLES"

    private fun loadRecordSectors(trackId: String): FloatArray {
        val stored = prefs.getString("$trackId:sectors1", null)?.split(',')
            ?.takeIf { it.size == 3 }?.map { it.toFloatOrNull() ?: Float.NaN }
        if (stored != null && stored.all { it.isFinite() && it > 0f }) return stored.toFloatArray()
        return FloatArray(3) { i -> bestTimes?.let {
            referenceTime(it, (i + 1) / 3f) - referenceTime(it, i / 3f)
        } ?: Float.NaN }
    }

    
    @Synchronized
    fun snapshot(): TimingSnapshot {
        val start = lapStartClock
        val elapsed = start?.let { (lastInput!!.clock - it).coerceAtLeast(0f) }
        val fraction = if (start != null && identifiedRef != null) {
            ((routeDistance - lapStartDistance) / identifiedRef!!.ringLength).toFloat().coerceIn(0f, 1f)
        } else 0f
        val showFinish = elapsed != null && start == lastCompletedClock && elapsed < FINISH_DISPLAY_SECONDS
        val sectors = if (showFinish) lastCompletedSectors else List(3) { i ->
            val fill = (fraction * 3f - i).coerceIn(0f, 1f)
            val previousEnd = if (i == 0) 0f else sectorEnds[i - 1]
            when {
                sectorEnds[i].isFinite() -> Sector(1f, sectorEnds[i] - previousEnd, sectorColors[i])
                elapsed != null && i == nextCheckpoint - 1 -> {
                    val sectorElapsed = (elapsed - previousEnd).coerceAtLeast(0f)
                    val color = activeSectorColor(i, sectorElapsed, fill)
                    Sector(fill, sectorElapsed, color)
                }
                else -> Sector()
            }
        }
        return TimingSnapshot(currentTrackId, elapsed, lastLapSeconds, sessionBestSeconds,
            bestTimes?.last(), if (showFinish) lastFinishDelta else lastDeltaSeconds,
            completedLapCount + 1, sectors, showFinish)
    }

    private fun loadBestTimes(trackId: String): FloatArray? {
        val packed = prefs.getString(profileKey(trackId), null) ?: return null
        val parts = packed.split(',')
        if (parts.size != TIME_SAMPLES + 1) return null
        val result = FloatArray(parts.size)
        for (i in parts.indices) result[i] = parts[i].toFloatOrNull() ?: return null
        return result.takeIf { validProfile(it) }
    }

    /** Her pist icin kayitli en iyi tur suresi (saniye). Hub PB listesini doldurmak icin. */
    @Synchronized
    fun storedBestLaps(): Map<String, Float> =
        trackTimingRefs.keys.mapNotNull { id ->
            loadBestTimes(id)?.last()?.takeIf { it.isFinite() && it >= MIN_LAP_SECONDS }?.let { id to it }
        }.toMap()

    private fun validProfile(times: FloatArray): Boolean =
        times.size == TIME_SAMPLES + 1 && times.first() == 0f && times.last() >= MIN_LAP_SECONDS &&
            times.all { it.isFinite() && it >= 0f } &&
            (1 until times.size).all { times[it] >= times[it - 1] }

    private fun invalidateLap(preserveActiveLap: Boolean = false) {
        if (!preserveActiveLap) {
            lapStartClock = null
            currentLapProgress = null
        }
        lastDeltaSeconds = null
        lastWasPersonalBest = false
        if (!preserveActiveLap) lastCompletedClock = null
        sectorEnds.fill(Float.NaN)
        sectorColors.fill(SectorColor.NEUTRAL)
    }

    private fun resetProgress() {
        previousSample = null
        previousProjection = null
        routeDistance = 0.0
        routeLaps = 0
        lostSince = null
        invalidateLap()
    }

    @Synchronized
    fun resetSession() {
        currentTrackId = null
        identifiedRef = null
        finishDistance = null
        bestTimes = null
        sessionBestTimes = null
        lastInput = null
        lastIdentifyScore = null
        checkpointCrossCount = 0
        completedLapCount = 0
        lastLapSeconds = null
        currentLapProgress = null
        sessionBestSeconds = null
        sessionBestSectors.fill(Float.NaN)
        recordSectors.fill(Float.NaN)
        lastCompletedSectors = List(3) { Sector() }
        lastFinishDelta = null
        identifyBuffer.clear()
        identifyDistance = 0f
        lastIdentifyDistance = 0f
        resetProgress()
    }

    @Synchronized
    fun resetBestTimes(trackId: String) {
        prefs.edit().remove(profileKey(trackId)).remove("$trackId:sectors1").apply()
        if (currentTrackId == trackId) {
            bestTimes = null
            recordSectors.fill(Float.NaN)
            invalidateLap()
        }
    }
}
