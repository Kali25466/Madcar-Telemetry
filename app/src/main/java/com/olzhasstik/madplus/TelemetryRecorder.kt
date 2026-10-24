package com.olzhasstik.madplus

import android.util.Log
import com.olzhasstik.madplus.net.TelemetryParser
import java.io.BufferedWriter
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

internal class TelemetryRecorder(
    private val writer: BufferedWriter,
    private val networkLatencyProvider: () -> Int?,
    private val onClosed: (writtenSamples: Long, droppedSamples: Long, failure: Throwable?) -> Unit,
    private val serialize: (TelemetryParser.Telemetry, Int?) -> String? = { telemetry, latency ->
        telemetry.toJson(latency)
    },
) {
    companion object {
        private const val TAG = "MadPlusRecorder"
        private const val QUEUE_CAPACITY = 2_048
        private const val MAX_BATCH_SIZE = 256
        private const val FLUSH_INTERVAL_NANOS = 1_000_000_000L
    }

    private data class Sample(
        val telemetry: TelemetryParser.Telemetry,
        val networkLatencyMs: Int?,
    )

    private val queue = ArrayBlockingQueue<Sample>(QUEUE_CAPACITY)
    private val accepting = AtomicBoolean(true)
    private val writtenSamples = AtomicLong(0)
    private val droppedSamples = AtomicLong(0)
    @Volatile private var writeFailure: Throwable? = null
    private val worker = Thread({ writeLoop() }, "MadPlus-TelemetryWriter").apply {
        priority = Thread.MIN_PRIORITY
        isDaemon = true
        start()
    }

    @Synchronized
    fun enqueue(telemetry: TelemetryParser.Telemetry) {
        if (!accepting.get()) return
        val sample = Sample(telemetry, networkLatencyProvider())
        if (queue.offer(sample)) return

        queue.poll()
        droppedSamples.incrementAndGet()
        queue.offer(sample)
    }

    fun close() {
        synchronized(this) {
            if (accepting.compareAndSet(true, false)) worker.interrupt()
        }
    }

    fun closeAndWait(timeoutMs: Long = 15_000L): Boolean {
        close()
        return try {
            worker.join(timeoutMs)
            !worker.isAlive
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
    }

    private fun writeLoop() {
        var lastFlushNanos = System.nanoTime()
        try {
            while (accepting.get() || queue.isNotEmpty()) {
                val first = try {
                    queue.poll(250, TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    null
                }

                var written = 0
                var item = first
                while (item != null && written < MAX_BATCH_SIZE) {
                    val jsonLine = serialize(item.telemetry, item.networkLatencyMs)
                    if (jsonLine != null) {
                        writer.write(jsonLine)
                        writer.newLine()
                        writtenSamples.incrementAndGet()
                        written++
                    }
                    item = queue.poll()
                }

                val now = System.nanoTime()
                if (now - lastFlushNanos >= FLUSH_INTERVAL_NANOS) {
                    writer.flush()
                    lastFlushNanos = now
                }
            }
        } catch (e: Exception) {
            accepting.set(false)
            writeFailure = e
            Log.e(TAG, "Telemetry writer stopped: ${e.message}")
        } finally {
            try {
                writer.flush()
                writer.close()
            } catch (error: Exception) {
                if (writeFailure == null) writeFailure = error
                Log.e(TAG, "Telemetry writer close failed", error)
            }
            onClosed(writtenSamples.get(), droppedSamples.get(), writeFailure)
        }
    }
}
