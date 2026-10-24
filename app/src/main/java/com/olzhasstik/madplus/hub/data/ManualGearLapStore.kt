package com.olzhasstik.madplus.hub.data

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

data class ManualGearLapSample(
    val distance: Float,
    val elapsedSeconds: Float,
    val x: Float,
    val y: Float,
    val z: Float,
    val speedKmh: Float,
    val rpm: Float,
    val throttle: Float,
    val brake: Float,
    val gear: Int,
    val steering: Float,
)

data class ManualGearLapShift(
    val distance: Float,
    val elapsedSeconds: Float,
    val fromGear: Int,
    val toGear: Int,
    val speedKmh: Float,
    val rpm: Float?,
)

data class ManualGearLap(
    val id: String,
    val trackId: String,
    val carId: Int?,
    val lapTimeMs: Long,
    val recordedAtMs: Long,
    val samples: List<ManualGearLapSample>,
    val shifts: List<ManualGearLapShift>,
) {
    fun toJson() = JSONObject().apply {
        put("schemaVersion", 1)
        put("id", id)
        put("trackId", trackId)
        put("carId", carId ?: JSONObject.NULL)
        put("lapTimeMs", lapTimeMs)
        put("recordedAtMs", recordedAtMs)
        put("samples", JSONArray().apply {
            samples.forEach { sample ->
                put(
                    JSONArray()
                        .put(sample.distance)
                        .put(sample.elapsedSeconds)
                        .put(sample.x)
                        .put(sample.y)
                        .put(sample.z)
                        .put(sample.speedKmh)
                        .put(sample.rpm)
                        .put(sample.throttle)
                        .put(sample.brake)
                        .put(sample.gear)
                        .put(sample.steering),
                )
            }
        })
        put("shifts", JSONArray().apply {
            shifts.forEach { shift ->
                put(
                    JSONObject()
                        .put("distance", shift.distance)
                        .put("elapsedSeconds", shift.elapsedSeconds)
                        .put("fromGear", shift.fromGear)
                        .put("toGear", shift.toGear)
                        .put("speedKmh", shift.speedKmh)
                        .put("rpm", shift.rpm ?: JSONObject.NULL),
                )
            }
        })
    }

    companion object {
        fun fromJson(json: JSONObject): ManualGearLap {
            require(json.getInt("schemaVersion") == 1) { "Unsupported manual lap schema" }
            val sampleRows = json.getJSONArray("samples")
            val samples = List(sampleRows.length()) { index ->
                val row = sampleRows.getJSONArray(index)
                ManualGearLapSample(
                    distance = row.getDouble(0).toFloat(),
                    elapsedSeconds = row.getDouble(1).toFloat(),
                    x = row.getDouble(2).toFloat(),
                    y = row.getDouble(3).toFloat(),
                    z = row.getDouble(4).toFloat(),
                    speedKmh = row.getDouble(5).toFloat(),
                    rpm = row.getDouble(6).toFloat(),
                    throttle = row.getDouble(7).toFloat(),
                    brake = row.getDouble(8).toFloat(),
                    gear = row.getInt(9),
                    steering = row.getDouble(10).toFloat(),
                )
            }
            val shiftRows = json.getJSONArray("shifts")
            val shifts = List(shiftRows.length()) { index ->
                val row = shiftRows.getJSONObject(index)
                ManualGearLapShift(
                    distance = row.getDouble("distance").toFloat(),
                    elapsedSeconds = row.getDouble("elapsedSeconds").toFloat(),
                    fromGear = row.getInt("fromGear"),
                    toGear = row.getInt("toGear"),
                    speedKmh = row.getDouble("speedKmh").toFloat(),
                    rpm = if (row.isNull("rpm")) null else row.getDouble("rpm").toFloat(),
                )
            }
            return ManualGearLap(
                id = json.getString("id"),
                trackId = json.getString("trackId"),
                carId = if (json.isNull("carId")) null else json.getInt("carId"),
                lapTimeMs = json.getLong("lapTimeMs"),
                recordedAtMs = json.getLong("recordedAtMs"),
                samples = samples,
                shifts = shifts,
            )
        }
    }
}

data class ManualGearLapSummary(
    val id: String,
    val trackId: String,
    val carId: Int?,
    val lapTimeMs: Long,
    val recordedAtMs: Long,
    val shiftCount: Int,
)

object ManualGearLapStore {
    private const val TAG = "ManualGearLapStore"
    private const val MAX_LAPS = 50
    private val cache = HashMap<String, ManualGearLap>()

    @Synchronized
    fun save(context: Context, lap: ManualGearLap) {
        val directory = directory(context)
        if (!directory.exists() && !directory.mkdirs()) error("Unable to create manual lap directory")
        val destination = File(directory, "${lap.id}.json")
        val temporary = File(directory, "${lap.id}.json.tmp")
        FileOutputStream(temporary).use { stream ->
            stream.write(lap.toJson().toString().toByteArray(Charsets.UTF_8))
            stream.fd.sync()
        }
        if (!temporary.renameTo(destination)) {
            temporary.delete()
            error("Unable to save manual lap ${lap.id}")
        }
        cache[lap.id] = lap
        directory.listFiles { file -> file.isFile && file.extension == "json" }
            ?.sortedByDescending(File::lastModified)
            ?.drop(MAX_LAPS)
            ?.forEach { file ->
                if (!file.delete()) error("Unable to remove old manual lap ${file.name}")
                cache.remove(file.nameWithoutExtension)
            }
    }

    @Synchronized
    fun load(context: Context, id: String): ManualGearLap? {
        cache[id]?.let { return it }
        val file = File(directory(context), "$id.json")
        if (!file.isFile) return null
        return try {
            ManualGearLap.fromJson(JSONObject(file.readText(Charsets.UTF_8))).also { cache[id] = it }
        } catch (error: Exception) {
            Log.e(TAG, "Unable to read manual lap ${file.name}", error)
            null
        }
    }

    @Synchronized
    fun all(context: Context, trackId: String? = null): List<ManualGearLap> {
        val files = directory(context).listFiles { file ->
            file.isFile && file.extension == "json"
        } ?: return emptyList()
        return files.mapNotNull { file ->
            load(context, file.nameWithoutExtension)
        }.filter { trackId == null || it.trackId == trackId }
            .sortedByDescending { it.recordedAtMs }
    }

    fun select(context: Context, trackId: String, lapId: String?) {
        require(trackId.isNotBlank()) { "Track ID must not be blank" }
        if (lapId != null) {
            require(summaries(context).any { it.id == lapId && it.trackId == trackId }) {
                "Lap does not belong to the selected track"
            }
        }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(profileKey(trackId), lapId)
            .apply()
        synchronized(this) { selectedCache.remove(trackId) }
    }

    @Synchronized
    fun selected(context: Context, trackId: String): ManualGearLap? {
        selectedCache[trackId]?.let { return it }
        val id = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(profileKey(trackId), null) ?: return null
        return load(context, id)?.takeIf { it.trackId == trackId }?.also { selectedCache[trackId] = it }
    }

    @Synchronized
    fun gearAt(
        context: Context,
        trackId: String?,
        distanceFraction: Float,
        carId: Int?,
    ): Int? {
        if (trackId.isNullOrBlank() || !distanceFraction.isFinite() || distanceFraction !in 0f..1f) return null
        val lap = selected(context, trackId) ?: return null
        if (lap.carId != null && carId != null && lap.carId != carId) return null
        val samples = lap.samples
        if (samples.isEmpty()) return null
        var low = 0
        var high = samples.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (samples[middle].distance < distanceFraction) low = middle + 1 else high = middle
        }
        val sample = listOfNotNull(samples.getOrNull(low), samples.getOrNull(low - 1))
            .minByOrNull { kotlin.math.abs(it.distance - distanceFraction) } ?: return null
        return sample.gear.takeIf { it in 0..6 }
    }

    fun selectedId(context: Context, trackId: String): String? =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(profileKey(trackId), null)

    fun clearSelected(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        prefs.all.keys.filter { it.startsWith("profile:") }.forEach(editor::remove)
        editor.apply()
        synchronized(this) { selectedCache.clear() }
    }

    fun summaries(context: Context): List<ManualGearLapSummary> {
        val files = directory(context).listFiles { file ->
            file.isFile && file.extension == "json"
        } ?: return emptyList()
        return files.mapNotNull { file ->
            try {
                val json = JSONObject(file.readText(Charsets.UTF_8))
                ManualGearLapSummary(
                    id = json.getString("id"),
                    trackId = json.getString("trackId"),
                    carId = if (json.isNull("carId")) null else json.getInt("carId"),
                    lapTimeMs = json.getLong("lapTimeMs"),
                    recordedAtMs = json.getLong("recordedAtMs"),
                    shiftCount = json.getJSONArray("shifts").length(),
                )
            } catch (error: Exception) {
                Log.e(TAG, "Unable to read manual lap summary ${file.name}", error)
                null
            }
        }.sortedByDescending { it.recordedAtMs }
    }

    private fun directory(context: Context): File =
        File(context.applicationContext.filesDir, "manual_gear_laps")

    private fun profileKey(trackId: String) = "profile:$trackId"

    private const val PREFS = "madplus_manual_gear_profiles"
    private val selectedCache = HashMap<String, ManualGearLap>()
}
