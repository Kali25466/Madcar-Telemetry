package com.olzhasstik.madplus.training

import com.olzhasstik.madplus.net.TelemetryParser
import org.json.JSONObject
import kotlin.math.sqrt

internal object ChamyTrainingSchema {
    const val VERSION = 1

    val stateKeys = listOf(
        "speed", "rpm", "gear", "throttle_pct", "brake_pct",
        "pos_x", "pos_y", "pos_z", "heading", "lap_pct",
    )

    fun encode(
        telemetry: TelemetryParser.Telemetry,
        sessionId: String,
        driverId: String,
        trackId: String?,
        carId: Int?,
        lapNumber: Int,
        lapPct: Float?,
    ): String? {
        if (!telemetry.isLocalPlayer || sessionId.isBlank() || driverId.isBlank()) return null
        val gear = telemetry.gear ?: return null
        val rpm = telemetry.rpm ?: return null
        val throttle = telemetry.throttle ?: return null
        val brake = telemetry.brake ?: return null
        val steering = telemetry.steering ?: return null
        val resolvedTrack = trackId?.takeIf(String::isNotBlank) ?: return null
        val resolvedCar = carId ?: return null
        val progress = lapPct?.takeIf { it.isFinite() && it in 0f..1f } ?: return null
        val vx = telemetry.velocityX ?: return null
        val vy = telemetry.velocityY ?: return null
        val vz = telemetry.velocityZ ?: return null
        val speedKmh = sqrt(vx * vx + vy * vy + vz * vz) * 3.6f
        val headingRadians = Math.toRadians(telemetry.yawDeg.toDouble())

        if (gear !in 0..6 || rpm !in 0..20_000 ||
            !speedKmh.isFinite() || !headingRadians.isFinite() ||
            throttle !in 0f..1f || brake !in 0f..1f || steering !in -1f..1f ||
            !telemetry.x.isFinite() || !telemetry.y.isFinite() || !telemetry.z.isFinite()
        ) return null

        val state = JSONObject()
            .put("speed", speedKmh.toDouble())
            .put("rpm", rpm)
            .put("gear", gear)
            .put("throttle_pct", throttle.toDouble())
            .put("brake_pct", brake.toDouble())
            .put("pos_x", telemetry.x.toDouble())
            .put("pos_y", telemetry.y.toDouble())
            .put("pos_z", telemetry.z.toDouble())
            .put("heading", headingRadians)
            .put("lap_pct", progress.toDouble())
        val action = JSONObject()
            .put("steer", steering.toDouble())
            .put("throttle", throttle.toDouble())
            .put("brake", brake.toDouble())

        return JSONObject()
            .put("schema_version", VERSION)
            .put("t", telemetry.t / 1000.0)
            .put("session_id", sessionId)
            .put("driver_id", driverId)
            .put("track_id", resolvedTrack)
            .put("car_id", resolvedCar.toString())
            .put("lap_number", lapNumber.coerceAtLeast(0))
            .put("state", state)
            .put("action", action)
            .toString()
    }
}
