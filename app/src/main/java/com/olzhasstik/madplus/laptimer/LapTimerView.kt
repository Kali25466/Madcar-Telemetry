package com.olzhasstik.madplus.laptimer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import com.olzhasstik.madplus.hub.telemetry.LapTracker
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToLong

internal class LapTimerView(context: Context) : View(context) {
    companion object {
        const val DESIGN_WIDTH = 600
        const val DESIGN_HEIGHT = 194
        private const val WHITE = 0xFFF2F6F8.toInt()
        private const val MUTED = 0xFF94A6B4.toInt()
        private const val GREEN = 0xFF38E5A0.toInt()
        private const val PURPLE = 0xFFD96BFF.toInt()
        private const val YELLOW = 0xFFFFCD57.toInt()
        private val EMPTY = LapTracker.TimingSnapshot(null, null, null, null, null, null, 1,
            List(3) { LapTracker.Sector() })
        private val PREVIEW = LapTracker.TimingSnapshot("lap-timer", 42.386f, 83.124f, 82.710f,
            81.943f, -0.245f, 3, listOf(
                LapTracker.Sector(1f, 26.383f, LapTracker.SectorColor.PURPLE),
                LapTracker.Sector(0.58f, 16.003f, LapTracker.SectorColor.GREEN),
                LapTracker.Sector(),
            ))
        private val SECTOR_LABELS = arrayOf("S1", "S2", "S3")
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val classicLabelFont = Typeface.create("sans-serif", Typeface.BOLD)
    private val classicNumberFont = Typeface.create("monospace", Typeface.BOLD)
    private var frame = EMPTY
    private var fresh = false
    private var preview = false
    private var updatedAt = 0L
    private val fills = FloatArray(3)
    private var lapLabel = "LAP 1"
    private var statusText = "WAITING FOR TELEMETRY"
    private var currentText = "—:——.———"
    private var bestText = "—:——.———"
    private var lastText = "—:——.———"
    private var recordText = "—:——.———"
    private var deltaText = "—"
    private var deltaColor = MUTED
    private val sectorTexts = arrayOf("—", "—", "—")

    init { isClickable = false }

    fun update(next: LapTracker.TimingSnapshot, receiving: Boolean, editing: Boolean, nowMs: Long) {
        val demo = editing && next.trackId == null
        val shown = if (demo) PREVIEW else next
        val previous = frame
        val presentationChanged = fresh != receiving || preview != demo
        val textChanged = shown != previous || presentationChanged
        val reset = frame.trackId != shown.trackId || frame.lapNumber != shown.lapNumber ||
            frame.showingLastLap != shown.showingLastLap || preview != demo
        val weight = 1f - exp(-(nowMs - updatedAt).coerceIn(0L, 100L).toFloat() / 60f)
        var changed = textChanged
        for (i in fills.indices) {
            val target = shown.sectors[i].progress.coerceIn(0f, 1f)
            val value = if (reset || target == 0f || target == 1f) target
                else fills[i] + (target - fills[i]) * weight
            if (abs(value - fills[i]) > 0.0001f) changed = true
            fills[i] = value
        }
        frame = shown
        fresh = receiving
        preview = demo
        updatedAt = nowMs
        if (textChanged) refreshText(previous, presentationChanged)
        if (changed) invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.save()
        canvas.scale(width / DESIGN_WIDTH.toFloat(), height / DESIGN_HEIGHT.toFloat())
        paint.color = 0xF4101722.toInt()
        canvas.drawRoundRect(0f, 0f, 600f, 194f, 12f, 12f, paint)
        paint.color = 0xFF273342.toInt()
        canvas.drawLine(18f, 29f, 582f, 29f, paint)
        text(canvas, lapLabel, 18f, 20f, 12f, GREEN)
        text(canvas, statusText, 582f, 20f, 12f, MUTED, right = true)
        timeField(canvas, "CURRENT", currentText, 18f, 288f, 58f)
        timeField(canvas, "BEST", bestText, 318f, 582f, 58f)
        timeField(canvas, "LAST", lastText, 18f, 288f, 98f)
        timeField(canvas, "RECORD", recordText, 318f, 582f, 98f)

        drawClassicDelta(canvas)

        for (i in 0..2) {
            val sector = frame.sectors[i]
            val left = 18f + i * 190.66667f
            val right = left + 182.66667f
            val color = when (sector.color) {
                LapTracker.SectorColor.GREEN -> GREEN
                LapTracker.SectorColor.PURPLE -> PURPLE
                LapTracker.SectorColor.YELLOW -> YELLOW
                LapTracker.SectorColor.NEUTRAL -> MUTED
            }
            paint.color = 0xFF202B39.toInt()
            canvas.drawRoundRect(left, 145f, right, 184f, 5f, 5f, paint)
            val edge = left + (right - left) * fills[i]
            if (fills[i] > 0f) {
                canvas.save()
                canvas.clipRect(left, 145f, edge, 184f)
                paint.color = (color and 0x00FFFFFF) or 0x65000000
                canvas.drawRoundRect(left, 145f, right, 184f, 5f, 5f, paint)
                paint.color = color
                canvas.drawRect(left, 180f, right, 184f, paint)
                canvas.restore()
            }
            text(canvas, SECTOR_LABELS[i], left + 10f, 169f, 14f, if (fills[i] > 0f) WHITE else MUTED)
            text(canvas, sectorTexts[i], right - 9f, 171f, 20f, WHITE, right = true, number = true)
        }
        canvas.restore()
    }

    private fun timeField(canvas: Canvas, label: String, value: String, left: Float, right: Float, y: Float) {
        text(canvas, label, left, y, 13f, MUTED)
        text(canvas, value, right, y + 5f, 28f, WHITE, right = true, number = true)
    }

    private fun drawClassicDelta(canvas: Canvas) {
        paint.color = (deltaColor and 0x00FFFFFF) or 0x18000000
        canvas.drawRoundRect(18f, 109f, 582f, 137f, 5f, 5f, paint)
        classicText(canvas, "DELTA", 28f, 128f, 12f, deltaColor)
        classicText(canvas, deltaText, 572f, 131f, 24f, deltaColor, right = true, number = true)
    }

    private fun refreshText(previous: LapTracker.TimingSnapshot, presentationChanged: Boolean) {
        if (frame.showingLastLap != previous.showingLastLap || frame.lapNumber != previous.lapNumber) {
            lapLabel = if (frame.showingLastLap) "LAST LAP" else "LAP ${frame.lapNumber}"
        }
        if (presentationChanged || frame.raceSynchronized != previous.raceSynchronized ||
            frame.trackId != previous.trackId ||
            (frame.currentSeconds == null) != (previous.currentSeconds == null)
        ) statusText = when {
            preview -> "PREVIEW"
            !fresh -> "WAITING FOR TELEMETRY"
            frame.raceSynchronized -> "RACE · " + (frame.trackId?.replace('-', ' ')
                ?.uppercase(Locale.ROOT) ?: "IDENTIFYING TRACK")
            frame.trackId == null -> "IDENTIFYING TRACK"
            frame.currentSeconds == null -> "CROSS START LINE"
            else -> "MAP EST. · " + frame.trackId!!.replace('-', ' ').uppercase(Locale.ROOT)
        }
        if (frame.currentSeconds != previous.currentSeconds) currentText = formatTime(frame.currentSeconds)
        if (frame.bestSeconds != previous.bestSeconds) bestText = formatTime(frame.bestSeconds)
        if (frame.lastSeconds != previous.lastSeconds) lastText = formatTime(frame.lastSeconds)
        if (frame.recordSeconds != previous.recordSeconds) recordText = formatTime(frame.recordSeconds)
        if (presentationChanged || frame.deltaSeconds != previous.deltaSeconds) {
            val shownDelta = frame.deltaSeconds.takeIf { fresh || preview }
            deltaText = shownDelta?.let { String.format(Locale.US, "%+.3f", it) } ?: "—"
            deltaColor = when {
                shownDelta == null -> MUTED
                shownDelta <= 0f -> GREEN
                else -> 0xFFFF6C73.toInt()
            }
        }
        for (i in sectorTexts.indices) {
            val seconds = frame.sectors[i].seconds
            if (seconds == previous.sectors[i].seconds) continue
            sectorTexts[i] = seconds?.let {
                if (it < 60f) String.format(Locale.US, "%.3f", it) else formatTime(it)
            } ?: "—"
        }
    }

    private fun classicText(canvas: Canvas, value: String, x: Float, y: Float, size: Float,
        color: Int, right: Boolean = false, number: Boolean = false) {
        paint.color = color
        paint.textSize = size
        paint.typeface = if (number) classicNumberFont else classicLabelFont
        paint.textAlign = if (right) Paint.Align.RIGHT else Paint.Align.LEFT
        canvas.drawText(value, x, y, paint)
    }

    private fun text(canvas: Canvas, value: String, x: Float, y: Float, size: Float,
        color: Int, right: Boolean = false, number: Boolean = false) =
        classicText(canvas, value, x, y, size, color, right, number)

    private fun formatTime(seconds: Float?): String {
        if (seconds == null || !seconds.isFinite() || seconds < 0f) return "—:——.———"
        val ms = (seconds * 1000.0).roundToLong()
        return String.format(Locale.US, "%d:%02d.%03d", ms / 60_000, ms / 1000 % 60, ms % 1000)
    }
}
