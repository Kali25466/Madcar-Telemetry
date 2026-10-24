package com.olzhasstik.madplus.hub.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import com.olzhasstik.madplus.hub.telemetry.trackTimingRefs
import java.io.OutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class LapAnalysisExport(
    val trackName: String,
    val trackId: String,
    val carLabel: String,
    val sessionDate: String,
    val benchmarkStatus: String,
    val lap: LapTrace,
    val benchmark: SharedLapTrace?,
    val comparisonLabel: String,
)

object LapAnalysisPngExporter {
    private const val WIDTH = 1800
    private const val HEIGHT = 3300
    private const val BACKGROUND = 0xFF303234.toInt()
    private const val PANEL = 0xFF292B2D.toInt()
    private const val GRID = 0xFF6A6D70.toInt()
    private const val TEXT = 0xFFE8E9EA.toInt()
    private const val MUTED = 0xFFAEB1B4.toInt()
    private const val SESSION_LINE = 0xFFEB5964.toInt()
    private const val BENCHMARK_LINE = 0xFFFF982D.toInt()

    fun write(context: Context, output: OutputStream, report: LapAnalysisExport) {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            val regular = Typeface.createFromAsset(
                context.assets,
                "fonts/Archivo-SemiExpanded-Medium.ttf",
            )
            val bold = Typeface.createFromAsset(
                context.assets,
                "fonts/Archivo-SemiExpanded-Bold.ttf",
            )
            drawReport(canvas, report, regular, bold)
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                "Unable to encode lap analysis image"
            }
            output.flush()
        } finally {
            bitmap.recycle()
        }
    }

    private fun drawReport(
        canvas: Canvas,
        report: LapAnalysisExport,
        regular: Typeface,
        bold: Typeface,
    ) {
        canvas.drawColor(BACKGROUND)
        val heading = paint(48f, TEXT, bold)
        val title = paint(36f, TEXT, regular)
        val body = paint(26f, MUTED, regular)
        val legendPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 6f }
        canvas.drawText("Mad+ Telemetry Head-to-Head Analysis", 76f, 102f, heading)
        drawFittedText(canvas, report.trackName, 76f, 158f, title, WIDTH - 152f)
        drawFittedText(
            canvas,
            "${report.carLabel} · Session best ${formatLap(report.lap.lapTimeMs)} · ${report.sessionDate}",
            76f,
            208f,
            body,
            WIDTH - 152f,
        )
        val benchmark = report.benchmark
        val benchmarkLabel = benchmark?.let {
            "${report.comparisonLabel} · ${formatLap(it.lapTimeMs)}"
        } ?: "${report.benchmarkStatus} · showing session telemetry only"
        drawFittedText(canvas, benchmarkLabel, 76f, 254f, body, WIDTH - 152f)
        legendPaint.color = SESSION_LINE
        canvas.drawLine(78f, 304f, 126f, 304f, legendPaint)
        canvas.drawText("Selected lap", 144f, 313f, body.apply { color = TEXT })
        if (benchmark != null) {
            legendPaint.color = BENCHMARK_LINE
            canvas.drawLine(600f, 304f, 648f, 304f, legendPaint)
            drawFittedText(
                canvas,
                report.comparisonLabel,
                666f,
                313f,
                body,
                WIDTH - 740f,
            )
        }
        canvas.drawText(
            "DRS is not in the game telemetry feed; S1/S2 mark distance splits, not named corners.",
            76f,
            343f,
            paint(18f, MUTED, regular),
        )

        val trackLength = trackTimingRefs[report.trackId]?.ringLength
        val plotData = listOf(
            Plot("Speed", "km/h", { it.speedKmh }, false, true),
            Plot("RPM · ×3", "rpm", { it.rpm * CarCatalog.RPM_MULTIPLIER }, false, true),
            Plot("Throttle", "%", { it.throttle * 100f }, true),
            Plot("Brake", "%", { it.brake * 100f }, true),
            Plot("Gear", "gear", { it.gear.toFloat() }, false),
            Plot("Steering", "", { it.steering }, false),
        )
        var top = 370f
        plotData.forEach { plot ->
            drawPlot(canvas, top, 310f, report.lap.samples, benchmark?.trace?.samples.orEmpty(),
                plot, trackLength, regular, bold, report.lap.gearShifts,
                benchmark?.trace?.gearShifts.orEmpty())
            top += 320f
        }
        if (benchmark != null) {
            drawDelta(canvas, top, 310f, report.lap.samples, benchmark.trace.samples,
                trackLength, regular, bold)
            top += 320f
        }
        drawMap(canvas, top, report.lap.samples, benchmark?.trace?.samples.orEmpty(), regular, bold)
    }

    private data class Plot(
        val title: String,
        val unit: String,
        val value: (LapTraceSample) -> Float,
        val percentage: Boolean,
        val showShiftMarkers: Boolean = false,
    )

    private fun drawPlot(
        canvas: Canvas,
        top: Float,
        height: Float,
        local: List<LapTraceSample>,
        benchmark: List<LapTraceSample>,
        plot: Plot,
        trackLength: Float?,
        regular: Typeface,
        bold: Typeface,
        localShifts: List<LapGearShift>,
        benchmarkShifts: List<LapGearShift>,
    ) {
        val localValues = local.map(plot.value).filter(Float::isFinite)
        val benchmarkValues = benchmark.map(plot.value).filter(Float::isFinite)
        val domain = when {
            plot.percentage -> 0f to 100f
            plot.unit == "gear" -> {
                val low = kotlin.math.floor((localValues + benchmarkValues).minOrNull() ?: 0f)
                val high = kotlin.math.ceil((localValues + benchmarkValues).maxOrNull() ?: 1f)
                    .let { if (it <= low) low + 1f else it }
                low to high
            }
            else -> domain(localValues + benchmarkValues)
        }
        drawPlotFrame(canvas, top, height, plot.title, plot.unit, domain, trackLength, regular, bold)
        val bounds = graphBounds(top, height)
        if (plot.showShiftMarkers) {
            listOf(localShifts to SESSION_LINE, benchmarkShifts to BENCHMARK_LINE)
                .forEach { (shifts, color) ->
                    shifts.forEach { shift ->
                        val x = bounds.left + shift.distance.coerceIn(0f, 1f) * bounds.width()
                        canvas.drawLine(
                            x,
                            bounds.top,
                            x,
                            bounds.bottom,
                            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                this.color = color
                                alpha = 72
                                strokeWidth = 2f
                            },
                        )
                    }
                }
        }
        drawSeries(canvas, bounds, local, plot.value, domain, SESSION_LINE, step = plot.title == "Gear")
        drawSeries(
            canvas,
            bounds,
            benchmark,
            plot.value,
            domain,
            BENCHMARK_LINE,
            step = plot.title == "Gear",
        )
    }

    private fun drawDelta(
        canvas: Canvas,
        top: Float,
        height: Float,
        local: List<LapTraceSample>,
        benchmark: List<LapTraceSample>,
        trackLength: Float?,
        regular: Typeface,
        bold: Typeface,
    ) {
        val deltas = lapTimeDeltaByDistance(local, benchmark)
        val limit = (deltas.maxOfOrNull { abs(it.second) } ?: 0.1f).coerceAtLeast(0.05f)
        drawPlotFrame(canvas, top, height, "Time delta", "s", -limit to limit,
            trackLength, regular, bold, zeroLine = true)
        val bounds = graphBounds(top, height)
        val path = Path()
        deltas.forEachIndexed { index, point ->
            val x = bounds.left + point.first.coerceIn(0f, 1f) * bounds.width()
            val y = bounds.bottom - (point.second + limit) / (2f * limit) * bounds.height()
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = SESSION_LINE
            style = Paint.Style.STROKE
            strokeWidth = 4f
        })
    }

    private fun drawPlotFrame(
        canvas: Canvas,
        top: Float,
        height: Float,
        title: String,
        unit: String,
        domain: Pair<Float, Float>,
        trackLength: Float?,
        regular: Typeface,
        bold: Typeface,
        zeroLine: Boolean = false,
    ) {
        val titlePaint = paint(28f, TEXT, bold)
        val axisPaint = paint(19f, MUTED, regular)
        val left = 96f
        val right = WIDTH - 58f
        val graphTop = top + 52f
        val graphBottom = top + height - 42f
        canvas.drawRoundRect(left, top, right, top + height, 12f, 12f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PANEL })
        canvas.drawText(if (unit.isBlank()) title else "$title ($unit)", left + 22f, top + 36f, titlePaint)
        val range = (domain.second - domain.first).coerceAtLeast(0.001f)
        repeat(5) { index ->
            val fraction = index / 4f
            val y = graphBottom - fraction * (graphBottom - graphTop)
            val value = domain.first + range * fraction
            val label = when {
                unit == "rpm" -> "%.1fk".format(value / 1000f)
                unit == "%" -> "${value.toInt()}%"
                unit == "km/h" -> value.toInt().toString()
                unit == "gear" -> value.toInt().toString()
                unit == "s" -> "%+.2f".format(value)
                else -> "%.1f".format(value)
            }
            canvas.drawLine(left + 76f, y, right - 18f, y,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (zeroLine && abs(value) < range / 10f) TEXT else GRID
                    strokeWidth = if (zeroLine && abs(value) < range / 10f) 2f else 1f
                })
            canvas.drawText(label, left + 12f, y + 7f, axisPaint)
        }
        val bounds = graphBounds(top, height)
        listOf(0f, 1f / 3f, 2f / 3f, 1f).forEachIndexed { index, distance ->
            val x = bounds.left + distance * bounds.width()
            canvas.drawLine(x, graphTop, x, graphBottom, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = GRID
                strokeWidth = 1f
            })
            if (index == 0 || index == 3 || title == "Steering" || title == "Time delta") {
                val label = trackLength?.let { "${(distance * it).toInt()}m" }
                    ?: "${(distance * 100).toInt()}%"
                canvas.drawText(label, x - 24f, top + height - 10f, axisPaint)
            } else {
                canvas.drawText("S$index", x - 14f, top + height - 10f, axisPaint)
            }
        }
    }

    private fun drawSeries(
        canvas: Canvas,
        bounds: android.graphics.RectF,
        samples: List<LapTraceSample>,
        value: (LapTraceSample) -> Float,
        domain: Pair<Float, Float>,
        color: Int,
        step: Boolean = false,
    ) {
        if (samples.size < 2) return
        val range = (domain.second - domain.first).coerceAtLeast(0.001f)
        val path = Path()
        var started = false
        var previousY = 0f
        samples.forEach { sample ->
            val raw = value(sample)
            if (!raw.isFinite() || !sample.distance.isFinite()) return@forEach
            val x = bounds.left + sample.distance.coerceIn(0f, 1f) * bounds.width()
            val y = bounds.bottom - (raw.coerceIn(domain.first, domain.second) - domain.first) /
                range * bounds.height()
            if (!started) {
                path.moveTo(x, y)
                started = true
            } else {
                if (step) path.lineTo(x, previousY)
                path.lineTo(x, y)
            }
            previousY = y
        }
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = 4f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        })
    }

    private fun drawMap(
        canvas: Canvas,
        top: Float,
        local: List<LapTraceSample>,
        benchmark: List<LapTraceSample>,
        regular: Typeface,
        bold: Typeface,
    ) {
        val left = 96f
        val right = WIDTH - 58f
        val bottom = HEIGHT - 85f
        val mapTop = min(top + 44f, bottom - 400f)
        canvas.drawRoundRect(left, mapTop, right, bottom, 12f, 12f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PANEL })
        canvas.drawText("Track position", left + 22f, mapTop + 34f, paint(28f, TEXT, bold))
        canvas.drawText("World-space lap traces · equal map scale", left + 22f,
            mapTop + 68f, paint(19f, MUTED, regular))
        val all = local + benchmark
        if (all.isEmpty()) return
        val minX = all.minOf { it.x }
        val maxX = all.maxOf { it.x }
        val minZ = all.minOf { it.z }
        val maxZ = all.maxOf { it.z }
        val plot = android.graphics.RectF(left + 70f, mapTop + 90f, right - 30f, bottom - 28f)
        val xSpan = (maxX - minX).coerceAtLeast(1f)
        val zSpan = (maxZ - minZ).coerceAtLeast(1f)
        val scale = min(plot.width() / xSpan, plot.height() / zSpan)
        fun path(samples: List<LapTraceSample>, color: Int) {
            if (samples.size < 2) return
            val line = Path()
            samples.forEachIndexed { index, sample ->
                val x = plot.left + (sample.x - minX) * scale + (plot.width() - xSpan * scale) / 2f
                val y = plot.bottom - (sample.z - minZ) * scale -
                    (plot.height() - zSpan * scale) / 2f
                if (index == 0) line.moveTo(x, y) else line.lineTo(x, y)
            }
            canvas.drawPath(line, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = Paint.Style.STROKE
                strokeWidth = 4f
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            })
        }
        path(benchmark, BENCHMARK_LINE)
        path(local, SESSION_LINE)
    }

    private fun graphBounds(top: Float, height: Float) = android.graphics.RectF(
        96f + 76f,
        top + 52f,
        WIDTH - 58f - 18f,
        top + height - 42f,
    )

    private fun domain(values: List<Float>): Pair<Float, Float> {
        if (values.isEmpty()) return 0f to 1f
        val low = min(0f, values.minOrNull() ?: 0f)
        val high = max(1f, values.maxOrNull() ?: 1f)
        val pad = ((high - low) * 0.04f).coerceAtLeast(0.1f)
        return low - pad to high + pad
    }

    private fun paint(size: Float, color: Int, typeface: Typeface) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            this.typeface = typeface
        }

    private fun drawFittedText(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        paint: Paint,
        maxWidth: Float,
    ) {
        var end = text.length
        while (end > 1 && paint.measureText(text, 0, end) > maxWidth) end--
        val fitted = if (end < text.length) text.substring(0, end - 1) + "…" else text
        canvas.drawText(fitted, x, y, paint)
    }

    private fun formatLap(milliseconds: Long): String {
        val value = milliseconds.coerceAtLeast(0)
        return "${value / 60_000}:${(value % 60_000 / 1_000).toString().padStart(2, '0')}." +
            (value % 1_000).toString().padStart(3, '0')
    }
}
