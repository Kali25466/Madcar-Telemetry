package com.olzhasstik.madplus.hub.data

import android.content.Context
import android.content.SharedPreferences
import kotlin.math.roundToInt

class AdaptiveGearboxProfileStore private constructor(context: Context) {
    companion object {
        @Volatile private var instance: AdaptiveGearboxProfileStore? = null
        private const val MIN_SAMPLES = 50
        private const val PROFILE_SIZE = 512
        private const val MAX_GEAR = 6

        fun get(context: Context): AdaptiveGearboxProfileStore =
            instance ?: synchronized(this) {
                instance ?: AdaptiveGearboxProfileStore(context.applicationContext)
                    .also { instance = it }
            }
    }

    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences("madplus_adaptive_gearbox", Context.MODE_PRIVATE)
    private val cache = HashMap<String, Profile?>()

    @Synchronized
    fun recordBestLap(trace: LapTrace): Boolean {
        val carId = trace.carId ?: return false
        if (trace.trackId.isBlank() || trace.lapTimeMs <= 0L ||
            trace.samples.size < MIN_SAMPLES
        ) return false

        val key = profileKey(carId, trace.trackId)
        val previous = readProfile(key)
        if (previous != null && previous.lapTimeMs <= trace.lapTimeMs) return false

        val gears = IntArray(PROFILE_SIZE) { index ->
            val sampleIndex = (index * (trace.samples.lastIndex.toFloat() /
                (PROFILE_SIZE - 1))).roundToInt()
            nearestValidGear(trace.samples, sampleIndex)
        }
        if (gears.any { it !in 1..MAX_GEAR }) return false

        prefs.edit()
            .putString(key, "${trace.lapTimeMs}|${gears.joinToString(",")}")
            .apply()
        cache[key] = Profile(trace.lapTimeMs, gears)
        return true
    }

    @Synchronized
    fun preferredGear(carId: Int?, trackId: String?, distanceFraction: Float): Int? {
        if (carId == null || trackId.isNullOrBlank() ||
            !distanceFraction.isFinite() || distanceFraction !in 0f..1f
        ) return null
        val profile = readProfile(profileKey(carId, trackId)) ?: return null
        val index = (distanceFraction * (profile.gears.lastIndex)).roundToInt()
        return profile.gears.getOrNull(index)?.takeIf { it in 1..MAX_GEAR }
    }

    fun maximumGearForCar(carId: Int?): Int =
        carId?.let { prefs.getInt(maximumGearKey(it), MAX_GEAR) }?.coerceIn(1, MAX_GEAR)
            ?: MAX_GEAR

    @Synchronized
    fun recordUnsupportedGear(carId: Int?, actualGear: Int) {
        if (carId == null || actualGear !in 1..MAX_GEAR) return
        val key = maximumGearKey(carId)
        val previous = prefs.getInt(key, MAX_GEAR)
        if (actualGear < previous) prefs.edit().putInt(key, actualGear).apply()
    }

    @Synchronized
    private fun readProfile(key: String): Profile? {
        if (cache.containsKey(key)) return cache[key]
        val encoded = prefs.getString(key, null)
        if (encoded == null) {
            cache[key] = null
            return null
        }
        val parts = encoded.split('|', limit = 2)
        val lapTimeMs = parts.firstOrNull()?.toLongOrNull()?.takeIf { it > 0L }
        if (lapTimeMs == null) {
            cache[key] = null
            return null
        }
        val gears = parts.getOrNull(1)
            ?.split(',')
            ?.mapNotNull(String::toIntOrNull)
            ?.takeIf { it.size == PROFILE_SIZE && it.all { gear -> gear in 1..MAX_GEAR } }
        if (gears == null) {
            cache[key] = null
            return null
        }
        return Profile(lapTimeMs, gears.toIntArray()).also { cache[key] = it }
    }

    private fun nearestValidGear(samples: List<LapTraceSample>, index: Int): Int {
        val direct = samples[index].gear
        if (direct in 1..MAX_GEAR) return direct
        for (offset in 1..samples.lastIndex) {
            val before = (index - offset).takeIf { it >= 0 }?.let { samples[it].gear }
            if (before in 1..MAX_GEAR) return before
            val after = (index + offset).takeIf { it <= samples.lastIndex }?.let { samples[it].gear }
            if (after in 1..MAX_GEAR) return after
        }
        return 0
    }

    private fun profileKey(carId: Int, trackId: String): String {
        val carProfile = CarCatalog.find(carId)?.carClass?.name ?: "car-$carId"
        return "profile:$carProfile:$trackId"
    }

    private fun maximumGearKey(carId: Int) = "maximum-gear:$carId"

    private data class Profile(val lapTimeMs: Long, val gears: IntArray)
}
