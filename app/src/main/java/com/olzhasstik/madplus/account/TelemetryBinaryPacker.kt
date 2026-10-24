package com.olzhasstik.madplus.account

import java.nio.ByteBuffer
import java.nio.ByteOrder



















object TelemetryBinaryPacker {
    const val BINARY_SIZE = 36

    fun pack(snapshot: DriverTelemetrySnapshot): ByteBuffer {
        val buffer = ByteBuffer.allocate(BINARY_SIZE).order(ByteOrder.LITTLE_ENDIAN)

        buffer.putInt(snapshot.accountId.hashCode())
        buffer.putShort(snapshot.speedKmh.coerceIn(0, 65535).toShort())
        buffer.put(snapshot.throttle.coerceIn(0, 255).toByte())
        buffer.put(snapshot.brake.coerceIn(0, 255).toByte())
        buffer.put(snapshot.gear.coerceIn(0, 255).toByte())
        buffer.putShort(snapshot.lap.coerceIn(0, 65535).toShort())
        buffer.put(snapshot.sector.coerceIn(0, 255).toByte())
        buffer.putFloat(snapshot.trackProgress.coerceIn(0f, 1f))
        buffer.putInt((snapshot.currentLapMs ?: -1L).toInt())
        buffer.putInt((snapshot.previousLapDeltaMs ?: -1L).toInt())
        buffer.putInt((snapshot.bestLapDeltaMs ?: -1L).toInt())
        buffer.putLong(snapshot.issuedAt)

        buffer.flip()
        return buffer
    }

    fun unpack(buffer: ByteBuffer): DriverTelemetrySnapshot {
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        buffer.position(0)

        val accountIdHash = buffer.int
        val speedKmh = buffer.short.toInt() and 0xFFFF
        val throttle = buffer.get().toInt() and 0xFF
        val brake = buffer.get().toInt() and 0xFF
        val gear = buffer.get().toInt() and 0xFF
        val lap = buffer.short.toInt() and 0xFFFF
        val sector = buffer.get().toInt() and 0xFF
        val trackProgress = buffer.float
        val currentLapMs = buffer.int.takeIf { it >= 0 }?.toLong()
        val previousLapDeltaMs = buffer.int.takeIf { it >= 0 }?.toLong()
        val bestLapDeltaMs = buffer.int.takeIf { it >= 0 }?.toLong()
        val issuedAt = buffer.long

        return DriverTelemetrySnapshot(
            accountId = "account_$accountIdHash",
            number = 0,
            speedKmh = speedKmh,
            throttle = throttle,
            brake = brake,
            gear = gear,
            lap = lap,
            sector = sector,
            trackProgress = trackProgress,
            currentLapMs = currentLapMs,
            previousLapDeltaMs = previousLapDeltaMs,
            bestLapDeltaMs = bestLapDeltaMs,
            issuedAt = issuedAt,
        )
    }
}