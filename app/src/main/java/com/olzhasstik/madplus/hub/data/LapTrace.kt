package com.olzhasstik.madplus.hub.data

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

data class LapTraceSample(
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

data class LapGearShift(
    val distance: Float,
    val elapsedSeconds: Float,
    val fromGear: Int,
    val toGear: Int,
    val speedKmh: Float,
    val rpm: Float?,
)

data class LapTrace(
    val sessionId: Long,
    val trackId: String,
    val carId: Int?,
    val lapTimeMs: Long,
    val samples: List<LapTraceSample>,
    val gearShifts: List<LapGearShift> = emptyList(),
    val gearShiftsExact: Boolean = true,
    val modded: Boolean? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("sessionId", sessionId)
        put("trackId", trackId)
        put("carId", carId)
        put("lapTimeMs", lapTimeMs)
        put("gearShiftsExact", gearShiftsExact)
        modded?.let { put("modded", it) }
        put("gearShifts", JSONArray().apply {
            gearShifts.forEach { shift ->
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
    }

    companion object {
        fun fromJson(json: JSONObject): LapTrace {
            val rows = json.getJSONArray("samples")
            val samples = List(rows.length()) { index ->
                val row = rows.getJSONArray(index)
                LapTraceSample(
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
            val shifts = json.optJSONArray("gearShifts")?.let { shiftRows ->
                List(shiftRows.length()) { index ->
                    val shift = shiftRows.getJSONObject(index)
                    LapGearShift(
                        distance = shift.getDouble("distance").toFloat(),
                        elapsedSeconds = shift.getDouble("elapsedSeconds").toFloat(),
                        fromGear = shift.getInt("fromGear"),
                        toGear = shift.getInt("toGear"),
                        speedKmh = shift.getDouble("speedKmh").toFloat(),
                        rpm = if (shift.isNull("rpm")) null else shift.getDouble("rpm").toFloat(),
                    )
                }
            }
            return LapTrace(
                sessionId = json.optLong("sessionId"),
                trackId = json.getString("trackId"),
                carId = if (json.isNull("carId")) null else json.getInt("carId"),
                lapTimeMs = json.getLong("lapTimeMs"),
                samples = samples,
                gearShifts = shifts ?: detectLapGearShifts(samples),
                gearShiftsExact = json.optBoolean("gearShiftsExact", json.has("gearShifts")),
                modded = if (json.has("modded") && !json.isNull("modded")) json.getBoolean("modded") else null,
            )
        }
    }
}

object LapTraceStore {
    private const val TAG = "MadPlusLapTrace"
    private const val MAX_TRACES = 20

    fun save(context: Context, trace: LapTrace) {
        val directory = traceDirectory(context)
        if (!directory.exists() && !directory.mkdirs()) {
            error("Unable to create lap trace directory")
        }
        val destination = File(directory, "${trace.sessionId}.json")
        val temporary = File(directory, "${trace.sessionId}.json.tmp")
        FileOutputStream(temporary).use { stream ->
            stream.write(trace.toJson().toString().toByteArray(Charsets.UTF_8))
            stream.fd.sync()
        }
        if (!temporary.renameTo(destination)) {
            temporary.delete()
            error("Unable to save lap trace")
        }
        directory.listFiles { file -> file.extension == "json" }
            ?.sortedByDescending(File::lastModified)
            ?.drop(MAX_TRACES)
            ?.forEach { file ->
                if (!file.delete()) error("Unable to remove expired lap trace")
            }
    }

    fun load(context: Context, sessionId: Long): LapTrace? {
        val file = File(traceDirectory(context), "$sessionId.json")
        if (!file.isFile) return null
        return LapTrace.fromJson(JSONObject(file.readText(Charsets.UTF_8)))
    }

    fun all(context: Context): List<LapTrace> {
        val files = traceDirectory(context).listFiles { file ->
            file.isFile && file.extension == "json"
        } ?: return emptyList()
        return files.mapNotNull { file ->
            try {
                LapTrace.fromJson(JSONObject(file.readText(Charsets.UTF_8)))
            } catch (error: Exception) {
                Log.e(TAG, "Unable to read lap trace ${file.name}", error)
                null
            }
        }.sortedByDescending { it.lapTimeMs }
    }

    private fun traceDirectory(context: Context): File =
        File(context.applicationContext.filesDir, "lap_traces")
}
