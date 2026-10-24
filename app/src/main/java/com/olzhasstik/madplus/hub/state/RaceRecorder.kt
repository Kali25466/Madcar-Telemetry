package com.olzhasstik.madplus.hub.state

import android.content.Context
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Records where every car was during a session so the race can be replayed afterwards, each driver
 * along their own line. It samples about five times a second per car, keeps everything on this
 * phone and holds the newest [KEEP_FILES] sessions.
 */
object RaceRecorder {
    /** One driver's recorded line. [t] is milliseconds since the session started. */
    class CarLine(
        val id: Int,
        val name: String,
        val local: Boolean,
        val t: IntArray,
        val x: FloatArray,
        val z: FloatArray,
        val speedKmh: FloatArray,
    ) {
        val size: Int get() = t.size
    }

    class Review(
        val label: String,
        val startedAtMs: Long,
        val trackId: String?,
        val cars: List<CarLine>,
    ) {
        val durationMs: Int = cars.maxOfOrNull { it.t.lastOrNull() ?: 0 } ?: 0
    }

    class Entry(val key: String, val label: String, val file: File?)

    private class Buffer(val local: Boolean) {
        var t = IntArray(256)
        var x = FloatArray(256)
        var z = FloatArray(256)
        var s = ShortArray(256)
        var n = 0
        val lock = Any()
    }

    private const val SAMPLE_MS = 200
    private const val MAX_POINTS_PER_CAR = 24_000
    private const val MAX_CARS = 64
    private const val MIN_POINTS = 50
    private const val MIN_DURATION_MS = 30_000
    private const val KEEP_FILES = 6
    private const val MAGIC = 0x52523032
    private const val DIR = "race_reviews"
    const val CURRENT_KEY = "current"

    private val buffers = ConcurrentHashMap<Int, Buffer>()

    @Volatile private var startedElapsedMs = 0L
    @Volatile private var startedWallMs = 0L
    @Volatile private var active = false

    /** Number of cars with something recorded, for the review screen. */
    val hasData: Boolean get() = buffers.values.any { it.n >= MIN_POINTS }

    fun begin(nowMs: Long) {
        buffers.clear()
        startedElapsedMs = nowMs
        startedWallMs = System.currentTimeMillis()
        active = true
    }

    fun onPose(id: Int, x: Float, z: Float, speedKmh: Float, local: Boolean, nowMs: Long) {
        if (!active || !x.isFinite() || !z.isFinite()) return
        val buf = buffers[id] ?: run {
            if (buffers.size >= MAX_CARS) return
            buffers.getOrPut(id) { Buffer(local) }
        }
        val rel = (nowMs - startedElapsedMs).toInt()
        synchronized(buf.lock) {
            if (buf.n > 0) {
                val dt = rel - buf.t[buf.n - 1]
                if (dt < SAMPLE_MS) return
                val dx = x - buf.x[buf.n - 1]
                val dz = z - buf.z[buf.n - 1]
                // A parked car does not need five points a second.
                if (dt < 1_000 && dx * dx + dz * dz < 0.09f) return
            }
            if (buf.n >= MAX_POINTS_PER_CAR) return
            if (buf.n == buf.t.size) {
                val cap = minOf(buf.n * 2, MAX_POINTS_PER_CAR)
                buf.t = buf.t.copyOf(cap)
                buf.x = buf.x.copyOf(cap)
                buf.z = buf.z.copyOf(cap)
                buf.s = buf.s.copyOf(cap)
            }
            buf.t[buf.n] = rel
            buf.x[buf.n] = x
            buf.z[buf.n] = z
            val kmh = if (speedKmh.isFinite()) speedKmh else 0f
            buf.s[buf.n] = (kmh * 10f).toInt().coerceIn(0, Short.MAX_VALUE.toInt()).toShort()
            buf.n++
        }
    }

    private fun capture(trackId: String?, nameOf: (Int) -> String, label: String): Review? {
        val cars = buffers.entries.mapNotNull { (id, b) ->
            synchronized(b.lock) {
                if (b.n < MIN_POINTS) null
                else CarLine(
                    id, nameOf(id), b.local,
                    b.t.copyOf(b.n), b.x.copyOf(b.n), b.z.copyOf(b.n),
                    FloatArray(b.n) { b.s[it] / 10f },
                )
            }
        }.sortedBy { it.id }
        if (cars.isEmpty()) return null
        return Review(label, startedWallMs, trackId, cars)
    }

    /** The session that is running right now, as it stands. */
    fun current(trackId: String?, nameOf: (Int) -> String): Review? =
        capture(trackId, nameOf, "Current session")

    /** Ends the session and writes it to disk if it is worth keeping. */
    fun end(context: Context, trackId: String?, nameOf: (Int) -> String) {
        if (!active) return
        active = false
        val review = capture(trackId, nameOf, "") ?: return
        buffers.clear()
        if (review.durationMs < MIN_DURATION_MS) return
        runCatching {
            val dir = File(context.filesDir, DIR).apply { mkdirs() }
            val file = File(dir, "$startedWallMs.rr")
            DataOutputStream(file.outputStream().buffered()).use { out ->
                out.writeInt(MAGIC)
                out.writeLong(review.startedAtMs)
                out.writeUTF(review.trackId.orEmpty())
                out.writeInt(review.cars.size)
                for (c in review.cars) {
                    out.writeInt(c.id)
                    out.writeUTF(c.name)
                    out.writeBoolean(c.local)
                    out.writeInt(c.size)
                    for (i in 0 until c.size) {
                        out.writeInt(c.t[i])
                        out.writeFloat(c.x[i])
                        out.writeFloat(c.z[i])
                        out.writeShort((c.speedKmh[i] * 10f).toInt().coerceIn(0, Short.MAX_VALUE.toInt()))
                    }
                }
            }
            files(context).drop(KEEP_FILES).forEach { it.delete() }
        }
    }

    private fun files(context: Context): List<File> =
        File(context.filesDir, DIR).listFiles { f -> f.extension == "rr" }
            ?.sortedByDescending { it.name.removeSuffix(".rr").toLongOrNull() ?: 0L }
            .orEmpty()

    /** Saved sessions, newest first. */
    fun saved(context: Context): List<Entry> = files(context).map { f ->
        val started = f.name.removeSuffix(".rr").toLongOrNull() ?: f.lastModified()
        val stamp = java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.getDefault()).format(java.util.Date(started))
        Entry(f.name, stamp, f)
    }

    fun load(file: File): Review? = runCatching {
        DataInputStream(file.inputStream().buffered()).use { input ->
            if (input.readInt() != MAGIC) return@use null
            val started = input.readLong()
            val track = input.readUTF().ifBlank { null }
            val count = input.readInt()
            if (count !in 0..MAX_CARS) return@use null
            val cars = ArrayList<CarLine>(count)
            repeat(count) {
                val id = input.readInt()
                val name = input.readUTF()
                val local = input.readBoolean()
                val n = input.readInt()
                if (n !in 0..MAX_POINTS_PER_CAR) return@use null
                val t = IntArray(n)
                val x = FloatArray(n)
                val z = FloatArray(n)
                val s = FloatArray(n)
                for (i in 0 until n) {
                    t[i] = input.readInt()
                    x[i] = input.readFloat()
                    z[i] = input.readFloat()
                    s[i] = input.readShort() / 10f
                }
                cars.add(CarLine(id, name, local, t, x, z, s))
            }
            val stamp = java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.getDefault()).format(java.util.Date(started))
            Review(stamp, started, track, cars)
        }
    }.getOrNull()
}
