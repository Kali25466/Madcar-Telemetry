package com.olzhasstik.madplus

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import com.olzhasstik.madplus.hub.data.CarCatalog
import com.olzhasstik.madplus.hub.data.LapTrace

internal class PedalTraceHudView(context: Context) : View(context) {
    companion object {
        const val DESIGN_WIDTH = 720
        const val DESIGN_HEIGHT = 160
        private const val SAMPLE_COUNT = 512
        private const val VIEWPORT_FRACTION = 0.05f
        private const val THROTTLE_COLOR = 0xFF39F56A.toInt()
        private const val BRAKE_COLOR = 0xFFFF354B.toInt()
    }

    private val throttleLive = FloatArray(SAMPLE_COUNT) { Float.NaN }
    private val brakeLive = FloatArray(SAMPLE_COUNT) { Float.NaN }
    private var bestTrace: LapTrace? = null
    private var carClass: CarCatalog.CarClass? = null
    private var traceCarClass: CarCatalog.CarClass? = null
    private var worldRecordMs: Long? = null
    private var trackId: String? = null
    private var progress = Float.NaN
    private var throttle = 0f
    private var brake = 0f
    private var lapProgress = Float.NaN
    private var currentLap = 0

    private val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE60B1013.toInt() }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x667B8B8E
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x3DFFFFFF
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(dp(3f), dp(5f)), 0f)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFCED8DA.toInt()
        textSize = dp(10f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF2F6F5.toInt()
        textSize = dp(12f)
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }
    private val tracePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xAAFFFFFF.toInt()
        strokeWidth = dp(1f)
    }
    private val panel = RectF()
    private val graph = RectF()

    fun update(
        trackId: String?,
        lapProgress: Float?,
        throttle: Float,
        brake: Float,
        bestTrace: LapTrace?,
        carClass: CarCatalog.CarClass?,
        worldRecordMs: Long?,
        currentLap: Int,
    ) {
        if (this.trackId != trackId || this.traceCarClass != carClass || currentLap != this.currentLap ||
            (lapProgress != null && lapProgress + 0.25f < progress)
        ) {
            throttleLive.fill(Float.NaN)
            brakeLive.fill(Float.NaN)
        }
        this.trackId = trackId
        this.currentLap = currentLap
        this.bestTrace = bestTrace
        this.carClass = carClass
        this.traceCarClass = carClass
        this.worldRecordMs = worldRecordMs
        this.throttle = throttle.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0f
        this.brake = brake.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0f
        this.lapProgress = lapProgress?.takeIf { it.isFinite() && it in 0f..1f } ?: Float.NaN
        if (this.lapProgress.isFinite()) {
            progress = this.lapProgress
            val index = (progress * (SAMPLE_COUNT - 1)).toInt().coerceIn(0, SAMPLE_COUNT - 1)
            throttleLive[index] = this.throttle
            brakeLive[index] = this.brake
        } else {
            progress = Float.NaN
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val sx = width / DESIGN_WIDTH.toFloat()
        val sy = height / DESIGN_HEIGHT.toFloat()
        canvas.save()
        canvas.scale(sx, sy)

        panel.set(1f, 1f, DESIGN_WIDTH - 1f, DESIGN_HEIGHT - 1f)
        canvas.drawRoundRect(panel, dp(12f), dp(12f), panelPaint)
        canvas.drawRoundRect(panel, dp(12f), dp(12f), borderPaint)

        titlePaint.color = 0xFFF2F6F5.toInt()
        canvas.drawText("PEDAL TRACE", dp(16f), dp(19f), titlePaint)
        textPaint.color = 0xFF9EADB0.toInt()
        val best = bestTrace
        val displayedCarClass = carClass
        val displayedWorldRecordMs = worldRecordMs
        val summary = when {
            trackId == null -> "WAITING FOR TRACK"
            displayedCarClass == null -> "WAITING FOR CAR CLASS"
            displayedWorldRecordMs == null -> "NO CONFIGURED WORLD RECORD"
            best == null -> "NO MAD+ TRACE AT/ABOVE WR"
            else -> "${displayedCarClass.label} · WR ${formatLap(displayedWorldRecordMs)} · " +
                "MAD+ ${formatLap(best.lapTimeMs)} · 20×"
        }
        canvas.drawText(summary, dp(126f), dp(19f), textPaint)
        if (lapProgress.isFinite()) {
            textPaint.color = 0xFFDCE6E2.toInt()
            canvas.drawText("${(lapProgress * 100f).toInt()}%", DESIGN_WIDTH - dp(34f), dp(19f), textPaint)
        }

        graph.set(dp(34f), dp(28f), DESIGN_WIDTH - dp(14f), DESIGN_HEIGHT - dp(25f))
        for (line in 0..4) {
            val y = graph.bottom - graph.height() * line / 4f
            canvas.drawLine(graph.left, y, graph.right, y, gridPaint)
        }
        for (fraction in 0..4) {
            val x = graph.left + graph.width() * fraction / 4f
            canvas.drawLine(x, graph.top, x, graph.bottom, gridPaint)
        }
        textPaint.color = 0xFF87989B.toInt()
        canvas.drawText("100", dp(5f), graph.top + dp(3f), textPaint)
        canvas.drawText("0", dp(15f), graph.bottom, textPaint)

        val viewportCenter = lapProgress.takeIf { it.isFinite() } ?: 0f
        val viewportStart = viewportCenter - VIEWPORT_FRACTION / 2f
        canvas.save()
        canvas.clipRect(graph)
        best?.let { trace ->
            drawTrace(
                canvas,
                trace.samples.size,
                { trace.samples[it].throttle },
                0x9939F56A.toInt(),
                viewportStart,
            )
            drawTrace(
                canvas,
                trace.samples.size,
                { trace.samples[it].brake },
                0x99FF354B.toInt(),
                viewportStart,
            )
        }
        drawLiveTrace(canvas, throttleLive, THROTTLE_COLOR, viewportStart)
        drawLiveTrace(canvas, brakeLive, BRAKE_COLOR, viewportStart)

        if (lapProgress.isFinite()) {
            val x = graph.centerX()
            cursorPaint.color = 0xCCFFFFFF.toInt()
            canvas.drawLine(x, graph.top, x, graph.bottom, cursorPaint)
            tracePaint.color = 0xFFFFFFFF.toInt()
            tracePaint.style = Paint.Style.FILL
            canvas.drawCircle(x, graph.top, dp(2.5f), tracePaint)
        }
        canvas.restore()

        drawLegend(canvas, "THROTTLE", THROTTLE_COLOR, dp(16f), DESIGN_HEIGHT - dp(6f))
        drawLegend(canvas, "BRAKE", BRAKE_COLOR, dp(116f), DESIGN_HEIGHT - dp(6f))
        textPaint.color = 0xFF708084.toInt()
        canvas.drawText("5% WINDOW · 20×", DESIGN_WIDTH - dp(103f), DESIGN_HEIGHT - dp(6f), textPaint)
        canvas.restore()
    }

    private fun drawTrace(
        canvas: Canvas,
        count: Int,
        valueAt: (Int) -> Float,
        color: Int,
        viewportStart: Float,
    ) {
        if (count < 2) return
        val path = Path()
        var previousIndex = -1
        for (i in 0 until count) {
            val value = valueAt(i).takeIf(Float::isFinite)?.coerceIn(0f, 1f)
            if (value == null) {
                previousIndex = -1
                continue
            }
            val x = graph.left + graph.width() *
                ((i.toFloat() / (count - 1) - viewportStart) / VIEWPORT_FRACTION)
            val y = graph.bottom - graph.height() * value
            if (previousIndex >= 0 && i - previousIndex <= 2) path.lineTo(x, y)
            else path.moveTo(x, y)
            previousIndex = i
        }
        tracePaint.color = color
        tracePaint.strokeWidth = dp(3f)
        tracePaint.style = Paint.Style.STROKE
        canvas.drawPath(path, tracePaint)
    }

    private fun drawLiveTrace(
        canvas: Canvas,
        values: FloatArray,
        color: Int,
        viewportStart: Float,
    ) {
        var previousIndex = -1
        val path = Path()
        values.forEachIndexed { index, value ->
            if (!value.isFinite()) {
                return@forEachIndexed
            }
            val x = graph.left + graph.width() *
                ((index.toFloat() / (SAMPLE_COUNT - 1) - viewportStart) / VIEWPORT_FRACTION)
            val y = graph.bottom - graph.height() * value.coerceIn(0f, 1f)
            if (previousIndex >= 0 && index - previousIndex <= 2) {
                path.lineTo(x, y)
            } else {
                path.moveTo(x, y)
            }
            previousIndex = index
        }
        tracePaint.color = color
        tracePaint.strokeWidth = dp(11f)
        tracePaint.alpha = 70
        tracePaint.style = Paint.Style.STROKE
        canvas.drawPath(path, tracePaint)
        tracePaint.alpha = 255
        tracePaint.strokeWidth = dp(4.2f)
        canvas.drawPath(path, tracePaint)
    }

    private fun drawLegend(canvas: Canvas, label: String, color: Int, x: Float, y: Float) {
        tracePaint.color = color
        tracePaint.strokeWidth = dp(2.5f)
        tracePaint.style = Paint.Style.STROKE
        canvas.drawLine(x, y - dp(3f), x + dp(14f), y - dp(3f), tracePaint)
        textPaint.color = 0xFFB4C0C2.toInt()
        canvas.drawText(label, x + dp(19f), y, textPaint)
    }

    private fun formatLap(timeMs: Long): String {
        val seconds = timeMs / 1000
        return "%d:%02d.%03d".format(
            java.util.Locale.ROOT,
            seconds / 60,
            seconds % 60,
            timeMs % 1000,
        )
    }

    private fun dp(value: Float): Float = value
}
