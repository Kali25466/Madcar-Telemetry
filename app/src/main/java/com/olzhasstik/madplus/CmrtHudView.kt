package com.olzhasstik.madplus

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import com.olzhasstik.madplus.hub.telemetry.LapTracker
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal class CmrtHudView(context: Context) : View(context) {
    companion object {
        const val DESIGN_WIDTH = 365
        const val DESIGN_HEIGHT = 113
        private const val RPM_DOT_COUNT = 14
        private const val RPM_DOT_START_X = 101.5f
        private const val RPM_DOT_START_Y = 20f
        private const val RPM_DOT_SPACING = 14f
        private const val LAST_LAP_HOLD_MS = 3_500L
        private const val LAP_CROSSFADE_MS = 350L
        private const val LAP_TIME_STALE_MS = 1_000L
    }

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = PorterDuffColorFilter(Color.argb(166, 0, 0, 0), PorterDuff.Mode.SRC_IN)
    }
    private val warningPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = PorterDuffColorFilter(Color.argb(100, 237, 58, 39), PorterDuff.Mode.SRC_ATOP)
    }
    private val shapePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.createFromAsset(context.assets, "fonts/OPTIEdgarBold-Extended.ttf")
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.createFromAsset(context.assets, "fonts/Archivo-SemiExpanded-Medium.ttf")
    }
    private val gearbox = loadBitmap("cmrt/gearbox.png")
    private val rpmGradient = loadBitmap("cmrt/rpm_gauge_gradient.png")
    private val bloom = loadBitmap("cmrt/bloom.png")
    private val steering = loadBitmap("cmrt/steering.png")
    private var speed = 0
    private var rpm = 0
    private var gear = 0
    private var steeringAngle = 0f
    private var rpmLimiter = 22_527
    private var lapTrackId: String? = null
    private var lapNumber: Int? = null
    private var currentLapSeconds: Float? = null
    private var currentLapAnchorMs = 0L
    private var lastLapSeconds: Float? = null
    private var lastLapUntilMs = 0L
    private var lapCrossfadeStartedMs = 0L
    private var lapTimeFresh = false
    private var previousShowingLastLap = false

    init {
        isClickable = false
    }

    fun update(
        speedKmh: Float,
        gearValue: Int,
        rpmValue: Int,
        steeringDegrees: Float,
        limiter: Int,
        timing: LapTracker.TimingSnapshot?,
        telemetryFresh: Boolean,
        nowMs: Long,
    ) {
        val nextSpeed = speedKmh.roundToInt().coerceAtLeast(0)
        val nextRpm = rpmValue.coerceAtLeast(0)
        val nextLimiter = limiter.coerceAtLeast(1)
        val nextSteering = steeringDegrees.coerceIn(-90f, 90f)
        updateLapTime(timing, telemetryFresh, nowMs)
        if (speed != nextSpeed || gear != gearValue || rpm != nextRpm ||
            steeringAngle != nextSteering || rpmLimiter != nextLimiter
        ) {
            speed = nextSpeed
            gear = gearValue
            rpm = nextRpm
            steeringAngle = nextSteering
            rpmLimiter = nextLimiter
            invalidate()
        }
    }

    private fun updateLapTime(timing: LapTracker.TimingSnapshot?, telemetryFresh: Boolean, nowMs: Long) {
        val nextTrackId = timing?.trackId
        if (nextTrackId != null && lapTrackId != null && nextTrackId != lapTrackId) {
            lastLapSeconds = null
            lastLapUntilMs = 0L
            lapCrossfadeStartedMs = 0L
            currentLapSeconds = null
        }
        if (nextTrackId != null) lapTrackId = nextTrackId
        val nextLapNumber = timing?.lapNumber
        val previousLapNumber = lapNumber
        if (nextLapNumber != null && previousLapNumber != null && nextLapNumber < previousLapNumber) {
            lastLapSeconds = null
            lastLapUntilMs = 0L
            lapCrossfadeStartedMs = 0L
        }
        val lapChanged = nextLapNumber != null && previousLapNumber != null &&
            nextLapNumber > previousLapNumber
        val finishJustReported = timing?.showingLastLap == true && !previousShowingLastLap
        if (lapChanged || finishJustReported) {
            lastLapSeconds = timing?.lastSeconds ?: currentLapSeconds
            if (lastLapSeconds != null) {
                lastLapUntilMs = nowMs + LAST_LAP_HOLD_MS
                lapCrossfadeStartedMs = 0L
            }
        }
        if (nextLapNumber != null) lapNumber = nextLapNumber
        previousShowingLastLap = timing?.showingLastLap == true

        val nextSeconds = timing?.currentSeconds?.takeIf { it.isFinite() && it >= 0f }
        if (nextSeconds != null &&
            (currentLapSeconds == null || abs(nextSeconds - currentLapSeconds!!) > 0.0001f)
        ) {
            currentLapSeconds = nextSeconds
            currentLapAnchorMs = nowMs
        }
        lapTimeFresh = telemetryFresh
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val scale = minOf(width / DESIGN_WIDTH.toFloat(), height / DESIGN_HEIGHT.toFloat())
        val left = (width - DESIGN_WIDTH * scale) * 0.5f
        val top = (height - DESIGN_HEIGHT * scale) * 0.5f
        canvas.save()
        canvas.translate(left, top)
        canvas.scale(scale, scale)

        val ratio = (rpm.toFloat() / rpmLimiter).coerceIn(0f, 1f)
        drawBackground(canvas)
        drawRpmRing(canvas, ratio)
        drawRpmDots(canvas, ratio)
        drawReadouts(canvas)
        drawLapTime(canvas)
        drawSteering(canvas)

        canvas.restore()
    }

    private fun drawBackground(canvas: Canvas) {
        canvas.drawBitmap(
            gearbox,
            null,
            RectF(0f, 0f, DESIGN_WIDTH.toFloat(), 100f),
            backgroundPaint,
        )
        canvas.drawBitmap(rpmGradient, null, RectF(0f, 0f, DESIGN_WIDTH.toFloat(), 100f), bitmapPaint)
        val warningProgress = ((rpm - (rpmLimiter - 1_300)).toFloat() / 1_000f).coerceIn(0f, 1f)
        val limiterFlashOff = rpm >= rpmLimiter - 300 &&
            (System.nanoTime() / 100_000_000L) % 2L != 0L
        if (warningProgress > 0f && !limiterFlashOff) {
            warningPaint.colorFilter = PorterDuffColorFilter(
                Color.argb((warningProgress * 100f).roundToInt(), 237, 58, 39),
                PorterDuff.Mode.SRC_ATOP,
            )
            canvas.drawBitmap(gearbox, null, RectF(0f, 0f, DESIGN_WIDTH.toFloat(), 100f), warningPaint)
        }
        shapePaint.style = Paint.Style.STROKE
        shapePaint.strokeWidth = 4f
        shapePaint.color = if (rpm >= rpmLimiter - 300 && limiterFlashOff) {
            Color.TRANSPARENT
        } else {
            Color.rgb(0, 255, 133)
        }
        canvas.drawRoundRect(RectF(2f, 2f, 363f, 98f), 48f, 48f, shapePaint)
        shapePaint.style = Paint.Style.FILL
        if (rpm >= rpmLimiter - 300) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawRpmRing(canvas: Canvas, ratio: Float) {
        val centerX = 50f
        val centerY = 50f
        val radius = 38f
        val warningColor = when {
            rpm >= rpmLimiter - 300 -> Color.rgb(255, 31, 31)
            rpm >= rpmLimiter * 12 / RPM_DOT_COUNT -> Color.rgb(255, 228, 0)
            else -> Color.rgb(0, 255, 133)
        }
        shapePaint.style = Paint.Style.STROKE
        shapePaint.strokeWidth = 6f
        shapePaint.strokeCap = Paint.Cap.ROUND
        shapePaint.color = Color.argb(150, 75, 75, 75)
        val bounds = RectF(centerX - radius, centerY - radius, centerX + radius, centerY + radius)
        canvas.drawArc(bounds, 5.4f, 349.2f, false, shapePaint)
        shapePaint.color = warningColor
        canvas.drawArc(bounds, 5.4f, 349.2f * ratio, false, shapePaint)
        shapePaint.style = Paint.Style.FILL
    }

    private fun drawRpmDots(canvas: Canvas, ratio: Float) {
        val activeDots = ratio * RPM_DOT_COUNT
        for (index in 0 until RPM_DOT_COUNT) {
            val progress = (activeDots - index).coerceIn(0f, 1f)
            val x = RPM_DOT_START_X + RPM_DOT_SPACING * index
            val y = RPM_DOT_START_Y
            val color = when {
                rpm >= rpmLimiter - 300 -> Color.rgb(255, 31, 31)
                rpm >= rpmLimiter * 12 / RPM_DOT_COUNT -> Color.rgb(255, 228, 0)
                else -> Color.rgb(0, 255, 133)
            }
            shapePaint.color = blendColor(Color.rgb(54, 54, 54), color, progress * progress * (3f - 2f * progress))
            canvas.drawCircle(x, y, 4.5f, shapePaint)
            if (progress > 0.05f) {
                bitmapPaint.alpha = (progress * 95).roundToInt().coerceIn(0, 95)
                canvas.drawBitmap(bloom, null, RectF(x - 10f, y - 10f, x + 10f, y + 10f), bitmapPaint)
            }
        }
        bitmapPaint.alpha = 255
    }

    private fun drawReadouts(canvas: Canvas) {
        val gearText = when {
            gear < 0 -> "R"
            gear == 0 -> "N"
            else -> gear.toString()
        }
        drawCenteredText(canvas, gearText, 50f, 50f, 30f, textPaint, Color.WHITE)
        drawTextAtX(canvas, speed.toString(), 96f, 59f, 16f, textPaint, Color.WHITE)
        drawTextAtX(canvas, rpm.toString(), 172f, 59f, 16f, textPaint, Color.WHITE)
        drawCenteredText(canvas, "KMH", 111f, 42f, 10f, labelPaint, Color.LTGRAY)
        drawCenteredText(canvas, "RPM", 184f, 42f, 10f, labelPaint, Color.LTGRAY)
    }

    private fun drawLapTime(canvas: Canvas) {
        shapePaint.color = Color.argb(165, 0, 0, 0)
        shapePaint.style = Paint.Style.FILL
        canvas.drawRoundRect(RectF(69f, 89f, 332f, 111f), 11f, 11f, shapePaint)
        shapePaint.color = Color.argb(190, 90, 90, 90)
        shapePaint.style = Paint.Style.STROKE
        shapePaint.strokeWidth = 3f
        canvas.drawRoundRect(RectF(69f, 89f, 332f, 111f), 11f, 11f, shapePaint)
        shapePaint.style = Paint.Style.FILL
        shapePaint.color = Color.LTGRAY
        canvas.drawCircle(81f, 100f, 5f, shapePaint)
        val nowMs = android.os.SystemClock.elapsedRealtime()
        val showingLast = lastLapSeconds != null && nowMs < lastLapUntilMs
        if (lastLapSeconds != null && !showingLast && lapCrossfadeStartedMs == 0L) {
            lapCrossfadeStartedMs = nowMs
        }
        val transitionProgress = if (showingLast || lapCrossfadeStartedMs == 0L) 0f
            else ((nowMs - lapCrossfadeStartedMs).toFloat() / LAP_CROSSFADE_MS).coerceIn(0f, 1f)
        val lastFade = smoothStep((transitionProgress * 2f).coerceIn(0f, 1f))
        val currentFade = smoothStep(((transitionProgress - 0.5f) * 2f).coerceIn(0f, 1f))
        val lastAlpha = if (showingLast) 1f else if (lastLapSeconds == null) 0f else 1f - lastFade
        val currentAlpha = if (lastLapSeconds == null) 1f else currentFade
        val showingLastLabel = lastLapSeconds != null && (showingLast || transitionProgress < 0.5f)
        val label = if (showingLastLabel) "LAST LAP" else "CURRENT LAP"
        val labelAlpha = if (showingLastLabel) lastAlpha else currentAlpha
        drawLeftText(canvas, label, 96f, 103f, 10f, labelPaint, Color.LTGRAY, labelAlpha)

        val currentElapsed = currentLapSeconds?.let { base ->
            val runningForMs = if (lapTimeFresh) (nowMs - currentLapAnchorMs).coerceAtMost(LAP_TIME_STALE_MS) else 0L
            base + runningForMs / 1000f
        }
        val currentText = formatLapTime(currentElapsed)
        val lastText = formatLapTime(lastLapSeconds)
        if (lastAlpha > 0f) {
            drawRightText(canvas, lastText, 318f, 103f, 10f, textPaint, Color.WHITE, lastAlpha)
        }
        if (currentAlpha > 0f) {
            drawRightText(canvas, currentText, 318f, 103f, 10f, textPaint, Color.WHITE, currentAlpha)
        }
        if (showingLast || (lastLapSeconds != null && transitionProgress < 1f)) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawSteering(canvas: Canvas) {
        val centerX = 322f
        val centerY = 50f
        shapePaint.style = Paint.Style.FILL
        shapePaint.color = Color.argb(190, 0, 0, 0)
        canvas.drawCircle(centerX, centerY, 36f, shapePaint)
        shapePaint.style = Paint.Style.STROKE
        shapePaint.strokeWidth = 5f
        shapePaint.color = Color.rgb(13, 157, 253)
        canvas.drawCircle(centerX, centerY, 33f, shapePaint)
        shapePaint.style = Paint.Style.FILL

        val iconBounds = RectF(centerX - 24f, centerY - 14.4f, centerX + 24f, centerY + 14.4f)
        canvas.save()
        canvas.rotate(steeringAngle, centerX, centerY)
        canvas.drawBitmap(steering, null, iconBounds, bitmapPaint)
        canvas.restore()
    }

    private fun drawCenteredText(
        canvas: Canvas,
        text: String,
        x: Float,
        centerY: Float,
        size: Float,
        paint: Paint,
        color: Int,
    ) {
        paint.color = color
        paint.textSize = size
        paint.textAlign = Paint.Align.CENTER
        val baseline = centerY - (paint.ascent() + paint.descent()) * 0.5f
        canvas.drawText(text, x, baseline, paint)
    }

    private fun drawTextAtX(
        canvas: Canvas,
        text: String,
        x: Float,
        centerY: Float,
        size: Float,
        paint: Paint,
        color: Int,
    ) {
        paint.color = color
        paint.textSize = size
        paint.textAlign = Paint.Align.LEFT
        val baseline = centerY - (paint.ascent() + paint.descent()) * 0.5f
        canvas.drawText(text, x, baseline, paint)
        paint.textAlign = Paint.Align.CENTER
    }

    private fun drawLeftText(
        canvas: Canvas,
        text: String,
        x: Float,
        baseline: Float,
        size: Float,
        paint: Paint,
        color: Int,
        alpha: Float = 1f,
    ) {
        paint.color = color
        paint.alpha = (alpha.coerceIn(0f, 1f) * 255f).roundToInt()
        paint.textAlign = Paint.Align.LEFT
        paint.textSize = size
        canvas.drawText(text, x, baseline, paint)
        paint.alpha = 255
        paint.textAlign = Paint.Align.CENTER
    }

    private fun drawRightText(
        canvas: Canvas,
        text: String,
        x: Float,
        baseline: Float,
        size: Float,
        paint: Paint,
        color: Int,
        alpha: Float,
    ) {
        paint.color = color
        paint.alpha = (alpha.coerceIn(0f, 1f) * 255f).roundToInt()
        paint.textAlign = Paint.Align.RIGHT
        paint.textSize = size
        canvas.drawText(text, x, baseline, paint)
        paint.alpha = 255
        paint.textAlign = Paint.Align.CENTER
    }

    private fun formatLapTime(seconds: Float?): String {
        if (seconds == null || !seconds.isFinite() || seconds < 0f) return "--:--.---"
        val totalMillis = (seconds * 1_000f).roundToInt()
        val minutes = totalMillis / 60_000
        val remainingSeconds = totalMillis / 1_000 % 60
        val millis = totalMillis % 1_000
        return String.format(Locale.US, "%d:%02d.%03d", minutes, remainingSeconds, millis)
    }

    private fun blendColor(start: Int, end: Int, fraction: Float): Int {
        val t = fraction.coerceIn(0f, 1f)
        return Color.argb(
            (Color.alpha(start) + (Color.alpha(end) - Color.alpha(start)) * t).roundToInt(),
            (Color.red(start) + (Color.red(end) - Color.red(start)) * t).roundToInt(),
            (Color.green(start) + (Color.green(end) - Color.green(start)) * t).roundToInt(),
            (Color.blue(start) + (Color.blue(end) - Color.blue(start)) * t).roundToInt(),
        )
    }

    private fun smoothStep(value: Float): Float = value * value * (3f - 2f * value)

    private fun loadBitmap(path: String): Bitmap =
        context.assets.open(path).use { BitmapFactory.decodeStream(it) }
}
