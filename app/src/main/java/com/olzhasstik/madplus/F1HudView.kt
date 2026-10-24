package com.olzhasstik.madplus

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import kotlin.math.exp
import kotlin.math.roundToInt


internal class F1HudView(context: Context) : View(context) {
    companion object {
        private const val DESIGN_SIZE = 346
        private const val MAX_SPEED = 360
        private const val MAX_RPM = 60_000
        private const val GAUGE_CENTER = 173f
        private const val SPEED_ARC_START_DEGREES = 124f
        private const val SPEED_ARC_SWEEP_DEGREES = 291f
        private const val THROTTLE_ARC_START_DEGREES = 124f
        private const val THROTTLE_ARC_END_DEGREES = 312f
        private const val THROTTLE_ARC_RADIUS = 121f
        private const val THROTTLE_ARC_LEFT = GAUGE_CENTER - THROTTLE_ARC_RADIUS
        private const val THROTTLE_ARC_TOP = GAUGE_CENTER - THROTTLE_ARC_RADIUS
        private const val THROTTLE_ARC_RIGHT = GAUGE_CENTER + THROTTLE_ARC_RADIUS
        private const val THROTTLE_ARC_BOTTOM = GAUGE_CENTER + THROTTLE_ARC_RADIUS
        private const val THROTTLE_STROKE_WIDTH = 30f
        private const val MAX_THROTTLE_ASSET = 100
        private val SPEED_LABEL_TEXT = arrayOf("0", "60", "120", "180", "240", "300", "360")
        private val GEAR_TEXT = arrayOf("R", "N", "1", "2", "3", "4", "5", "6", "7", "8", "9", "10")
        private val SPEED_LABEL_X = floatArrayOf(61f, 11f, 61f, 174f, 289f, 335f, 289f)
        private val SPEED_LABEL_Y = floatArrayOf(291f, 172f, 54f, 10f, 60f, 173f, 286f)
        private val SPEED_LABEL_ROTATION = floatArrayOf(-136f, -90f, -45f, 0f, 45f, 90f, 136f)
    }

    private val assets = context.assets
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val textMetrics = Paint.FontMetrics()
    private val font = Typeface.createFromAsset(assets, "fonts/Formula1-Regular.ttf")
    private val source = Rect(0, 0, 345, 345)
    private val destination = Rect(0, 0, DESIGN_SIZE, DESIGN_SIZE)
    private val speedBounds = RectF(15f, 15f, 330f, 330f)
    private val throttleBounds = RectF(
        THROTTLE_ARC_LEFT,
        THROTTLE_ARC_TOP,
        THROTTLE_ARC_RIGHT,
        THROTTLE_ARC_BOTTOM,
    )
    private val background = loadBitmap("f1_2019/bg.png")
    private val labels = loadBitmap("f1_2019/LABLES2.png")
    private val brake = loadBitmap("f1_2019/brake.png")
    private var speed = 0f
    private var gear = "N"
    private var rpm = 0
    private var speedText = "0"
    private var rpmText = "0"
    private var throttle = 0f
    private var animatedThrottle = 0f
    private var brakePressed = 0
    private var lastFrameNanos = 0L
    private var dirty = true

    init {
        isClickable = false
        paint.typeface = font
    }

    fun update(
        speedText: String,
        gearText: String,
        rpmText: String,
        throttlePercent: Int,
        brakePercent: Int,
        steeringDegrees: Float,
    ) {
        val nextSpeed = speedText.toFloatOrNull()?.coerceIn(0f, MAX_SPEED.toFloat()) ?: 0f
        val nextGear = gearText.ifBlank { "N" }
        val nextRpm = rpmText.toIntOrNull()?.coerceIn(0, MAX_RPM) ?: 0
        val nextThrottle = throttlePercent.coerceIn(0, MAX_THROTTLE_ASSET) / 100f
        val nextBrake = if (brakePercent > 0) 1 else 0
        val throttleChanged = nextThrottle != throttle
        dirty = nextSpeed != speed || nextGear != gear || nextRpm != rpm ||
            nextThrottle != throttle || nextBrake != brakePressed ||
            kotlin.math.abs(animatedThrottle - nextThrottle) > 0.002f
        if (nextSpeed != speed) this.speedText = nextSpeed.roundToInt().toString()
        if (nextRpm != rpm) this.rpmText = nextRpm.toString()
        speed = nextSpeed
        gear = nextGear
        rpm = nextRpm
        throttle = nextThrottle
        brakePressed = nextBrake
        if (dirty || throttleChanged) invalidate()
    }

    fun update(
        speedValue: Float,
        gearValue: Int,
        rpmValue: Int,
        throttlePercent: Float,
        brakePercent: Int,
        steeringDegrees: Float,
    ) {
        val nextSpeed = speedValue.coerceIn(0f, MAX_SPEED.toFloat())
        val nextGear = when {
            gearValue < 0 -> "R"
            gearValue == 0 -> "N"
            else -> GEAR_TEXT[gearValue.coerceIn(1, 10) + 1]
        }
        val nextRpm = rpmValue.coerceIn(0, MAX_RPM)
        val nextThrottle = throttlePercent.coerceIn(0f, 1f)
        val nextBrake = if (brakePercent > 0) 1 else 0
        dirty = nextSpeed != speed || nextGear != gear || nextRpm != rpm ||
            nextThrottle != throttle || nextBrake != brakePressed ||
            kotlin.math.abs(animatedThrottle - nextThrottle) > 0.002f
        if (nextSpeed != speed) this.speedText = nextSpeed.roundToInt().toString()
        if (nextRpm != rpm) this.rpmText = nextRpm.toString()
        speed = nextSpeed
        gear = nextGear
        rpm = nextRpm
        throttle = nextThrottle
        brakePressed = nextBrake
        if (dirty) invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val scale = minOf(width / DESIGN_SIZE.toFloat(), height / DESIGN_SIZE.toFloat())
        val left = ((width - DESIGN_SIZE * scale) * 0.5f).roundToInt()
        val top = ((height - DESIGN_SIZE * scale) * 0.5f).roundToInt()
        val right = (left + DESIGN_SIZE * scale).roundToInt()
        val bottom = (top + DESIGN_SIZE * scale).roundToInt()
        destination.set(left, top, right, bottom)

        canvas.drawBitmap(background, source, destination, paint)
        drawSpeedBar(canvas, scale, left, top, speed)
        val now = System.nanoTime()
        val deltaSeconds = if (lastFrameNanos == 0L) {
            0f
        } else {
            ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
        }
        lastFrameNanos = now
        animatedThrottle += (throttle - animatedThrottle) *
            (1f - exp(-deltaSeconds * 32f))
        if (deltaSeconds == 0f) animatedThrottle = throttle
        else if (kotlin.math.abs(throttle - animatedThrottle) <= 0.002f) {
            animatedThrottle = throttle
        }
        drawThrottleBar(canvas, scale, left, top, animatedThrottle)
        if (brakePressed != 0) canvas.drawBitmap(brake, source, destination, paint)
        canvas.drawBitmap(labels, source, destination, paint)
        drawSpeedLabels(canvas, scale, left, top)
        drawValues(canvas, scale, left, top)
        dirty = false
    }

    






    private fun drawSpeedBar(
        canvas: Canvas,
        scale: Float,
        left: Int,
        top: Int,
        value: Float,
    ) {
        drawArcBar(
            canvas = canvas,
            scale = scale,
            left = left,
            top = top,
            value = value / MAX_SPEED,
            bounds = speedBounds,
            startAngle = SPEED_ARC_START_DEGREES,
            sweepAngle = SPEED_ARC_SWEEP_DEGREES,
            color = android.graphics.Color.rgb(10, 91, 209),
            strokeWidth = 30f,
        )
    }

    private fun drawSpeedLabels(canvas: Canvas, scale: Float, left: Int, top: Int) {
        canvas.save()
        canvas.translate(left.toFloat(), top.toFloat())
        canvas.scale(scale, scale)
        paint.color = android.graphics.Color.WHITE
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 12f
        for (index in SPEED_LABEL_TEXT.indices) {
            canvas.save()
            val x = SPEED_LABEL_X[index]
            val y = SPEED_LABEL_Y[index]
            canvas.rotate(SPEED_LABEL_ROTATION[index], x, y)
            drawCenteredText(canvas, SPEED_LABEL_TEXT[index], x, y, 12f)
            canvas.restore()
        }
        canvas.restore()
    }

    




    private fun drawThrottleBar(
        canvas: Canvas,
        scale: Float,
        left: Int,
        top: Int,
        value: Float,
    ) {
        drawArcBar(
            canvas = canvas,
            scale = scale,
            left = left,
            top = top,
            value = value,
            bounds = throttleBounds,
            startAngle = THROTTLE_ARC_START_DEGREES,
            sweepAngle = THROTTLE_ARC_END_DEGREES - THROTTLE_ARC_START_DEGREES,
            color = android.graphics.Color.rgb(16, 161, 20),
            strokeWidth = THROTTLE_STROKE_WIDTH,
        )
    }

    private fun drawArcBar(
        canvas: Canvas,
        scale: Float,
        left: Int,
        top: Int,
        value: Float,
        bounds: RectF,
        startAngle: Float,
        sweepAngle: Float,
        color: Int,
        strokeWidth: Float,
    ) {
        val ratio = value.coerceIn(0f, 1f)
        if (ratio <= 0f) return
        val effectiveSweep = if (ratio >= 0.995f) sweepAngle else sweepAngle * ratio
        canvas.save()
        canvas.translate(left.toFloat(), top.toFloat())
        canvas.scale(scale, scale)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = strokeWidth
        paint.strokeCap = Paint.Cap.BUTT
        paint.color = color
        canvas.drawArc(
            bounds,
            startAngle,
            effectiveSweep,
            false,
            paint,
        )
        paint.style = Paint.Style.FILL
        canvas.restore()
    }

    private fun drawValues(canvas: Canvas, scale: Float, left: Int, top: Int) {
        canvas.save()
        canvas.translate(left.toFloat(), top.toFloat())
        canvas.scale(scale, scale)
        paint.typeface = font
        paint.textAlign = Paint.Align.CENTER
        paint.color = android.graphics.Color.WHITE
        drawCenteredText(canvas, speedText, 173f, 126f, 58f)
        drawCenteredText(canvas, "KM/H", 173f, 163f, 17f)
        drawCenteredText(canvas, rpmText, 173f, 195f, 29f)
        drawCenteredText(canvas, "RPM", 173f, 222f, 16f)
        drawCenteredText(canvas, "GEAR", 153f, 315f, 14f)
        drawCenteredText(canvas, gear, 201f, 315f, 30f)
        canvas.restore()
    }

    private fun drawCenteredText(
        canvas: Canvas,
        text: String,
        centerX: Float,
        centerY: Float,
        textSize: Float,
    ) {
        paint.textSize = textSize
        paint.getFontMetrics(textMetrics)
        val metrics = textMetrics
        val baseline = centerY - (metrics.ascent + metrics.descent) * 0.5f
        canvas.drawText(text, centerX, baseline, paint)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
    }

    private fun loadBitmap(path: String): Bitmap =
        loadBitmapOrNull(path) ?: error("Missing F1 HUD asset: $path")

    private fun loadBitmapOrNull(path: String): Bitmap? =
        runCatching {
            assets.open(path).use {
                BitmapFactory.decodeStream(
                    it,
                    null,
                    BitmapFactory.Options().apply {
                        inSampleSize = 2
                        inScaled = false
                    },
                )
            }
        }.getOrNull()
}
