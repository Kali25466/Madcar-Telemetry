package com.olzhasstik.madplus.radar

import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicLongArray

internal class RadarTelemetryRing(
    private val capacity: Int = 256,
) {
    private val write = AtomicLong(0L)
    private val read = AtomicLong(0L)
    private val ready = AtomicLongArray(capacity)
    private val playerId = IntArray(capacity)
    private val x = FloatArray(capacity)
    private val y = FloatArray(capacity)
    private val z = FloatArray(capacity)
    private val rotX = FloatArray(capacity)
    private val rotY = FloatArray(capacity)
    private val rotZ = FloatArray(capacity)
    private val rotW = FloatArray(capacity)
    private val gameClock = FloatArray(capacity)
    private val hasGameClock = BooleanArray(capacity)
    private val local = BooleanArray(capacity)
    private val receivedAt = LongArray(capacity)

    init {
        for (index in 0 until capacity) ready.set(index, index.toLong())
    }

    fun offer(
        id: Int,
        px: Float,
        py: Float,
        pz: Float,
        rx: Float,
        ry: Float,
        rz: Float,
        rw: Float,
        clock: Float,
        hasClock: Boolean,
        isLocal: Boolean,
        nowMs: Long,
    ) {
        while (true) {
            val position = write.get()
            val index = (position % capacity).toInt()
            val state = ready.get(index)
            if (state == position) {
                if (!write.compareAndSet(position, position + 1L)) continue
                playerId[index] = id
                x[index] = px
                y[index] = py
                z[index] = pz
                rotX[index] = rx
                rotY[index] = ry
                rotZ[index] = rz
                rotW[index] = rw
                if (hasClock) {
                    gameClock[index] = clock
                    hasGameClock[index] = true
                } else {
                    hasGameClock[index] = false
                }
                local[index] = isLocal
                receivedAt[index] = nowMs
                ready.set(index, position + 1L)
                return
            }
            val consumer = read.get()
            if (position - consumer >= capacity) return
        }
    }

    fun drain(consumer: Consumer) {
        while (true) {
            val position = read.get()
            val index = (position % capacity).toInt()
            if (ready.get(index) != position + 1L) return
            consumer.accept(
                playerId[index],
                x[index],
                y[index],
                z[index],
                rotX[index],
                rotY[index],
                rotZ[index],
                rotW[index],
                gameClock[index],
                hasGameClock[index],
                local[index],
                receivedAt[index],
            )
            ready.set(index, position + capacity.toLong())
            read.compareAndSet(position, position + 1L)
        }
    }

    fun interface Consumer {
        fun accept(
            playerId: Int,
            x: Float,
            y: Float,
            z: Float,
            rotX: Float,
            rotY: Float,
            rotZ: Float,
            rotW: Float,
            gameClock: Float,
            hasGameClock: Boolean,
            isLocal: Boolean,
            receivedAt: Long,
        )
    }
}
