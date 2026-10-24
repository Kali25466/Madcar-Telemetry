package com.olzhasstik.madplus

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

internal class F126HudView(context: Context) : View(context) {
    companion object {
        const val DESIGN_WIDTH = 800
        const val DESIGN_HEIGHT = 348

        private const val SHIFT_LIGHT_COUNT = 15
        private const val SHIFT_LIGHT_START_RPM = 10_000
        private const val SHIFT_LIGHT_FULL_RPM = 19_000
        private const val PEDAL_DEADZONE = 0.015f
        private const val SHIFT_GREEN = 0xFF75EB65.toInt()
        private const val SHIFT_RED = 0xFFFF414A.toInt()
        private const val SHIFT_MAGENTA = 0xFFE843E8.toInt()
        private const val SHIFT_PURPLE = 0xFFAC43F5.toInt()
        private const val PEDAL_GREEN = 0xFF68D94F.toInt()
        private const val PEDAL_RED = 0xFFFF343D.toInt()
    }

    private val base = loadBase(context)
    private val sMode = loadBitmap(context, "f1_26/s_mode.png")
    private val numberTypeface = Typeface.createFromAsset(
        context.assets,
        "f1_26/fonts/batt-percent-rpm-speed.ttf",
    )
    private val gearTypeface = Typeface.createFromAsset(
        context.assets,
        "f1_26/fonts/gear.ttf",
    )
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = Color.WHITE
    }
    private val brakeTrack = Path()
    private val throttleTrack = Path()
    private val brakeFill = Path()
    private val throttleFill = Path()
    private val brakeCover = Path().apply {
        moveTo(176f, 315f)
        lineTo(340f, 315f)
        lineTo(326f, 338f)
        lineTo(168f, 338f)
        close()
    }
    private val throttleCover = Path().apply {
        moveTo(440f, 315f)
        lineTo(610f, 315f)
        lineTo(596f, 338f)
        lineTo(428f, 338f)
        close()
    }

    private var speedKmh = 0f
    private var gear = 0
    private var rpm = 0
    private var throttle = 0f
    private var brake = 0f
    private var animatedRpm = 0f
    private var animatedThrottle = 0f
    private var animatedBrake = 0f
    private var lastAnimationFrameMs = 0L

    init {
        isClickable = false
    }

    fun update(
        speed: Float,
        gear: Int,
        rpm: Int,
        throttle: Float,
        brake: Float,
    ) {
        val nextSpeed = speed.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
        val nextGear = gear.coerceIn(-1, 8)
        val nextRpm = rpm.coerceAtLeast(0)
        val nextThrottle = throttle.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        val nextBrake = brake.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        if (speedKmh == nextSpeed && this.gear == nextGear && this.rpm == nextRpm &&
            this.throttle == nextThrottle && this.brake == nextBrake
        ) return

        speedKmh = nextSpeed
        this.gear = nextGear
        this.rpm = nextRpm
        this.throttle = nextThrottle
        this.brake = nextBrake
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val scale = minOf(width / DESIGN_WIDTH.toFloat(), height / DESIGN_HEIGHT.toFloat())
        val offsetX = (width - DESIGN_WIDTH * scale) * 0.5f
        val offsetY = (height - DESIGN_HEIGHT * scale) * 0.5f

        canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale)
        canvas.drawBitmap(
            base,
            null,
            RectF(0f, 0f, DESIGN_WIDTH.toFloat(), DESIGN_HEIGHT.toFloat()),
            bitmapPaint,
        )
        canvas.drawBitmap(
            sMode,
            null,
            RectF(0f, 0f, DESIGN_WIDTH.toFloat(), DESIGN_HEIGHT.toFloat()),
            bitmapPaint,
        )
        advanceAnimations()
        drawReadouts(canvas)
        drawShiftLights(canvas)
        drawPedalBars(canvas)
        canvas.restore()
    }

    private fun advanceAnimations() {
        val now = SystemClock.uptimeMillis()
        val deltaSeconds = if (lastAnimationFrameMs == 0L) {
            1f / 60f
        } else {
            ((now - lastAnimationFrameMs) / 1_000f).coerceIn(0f, 0.1f)
        }
        lastAnimationFrameMs = now

        val smoothing = 1f - exp(-deltaSeconds * 24f)
        animatedRpm += (rpm - animatedRpm) * smoothing
        animatedThrottle += (throttle - animatedThrottle) * smoothing
        animatedBrake += (brake - animatedBrake) * smoothing

        if (abs(rpm - animatedRpm) > 1f ||
            abs(throttle - animatedThrottle) > 0.001f ||
            abs(brake - animatedBrake) > 0.001f
        ) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawReadouts(canvas: Canvas) {
        drawCenteredText(
            canvas,
            when {
                gear < 0 -> "R"
                gear == 0 -> "N"
                else -> gear.toString()
            },
            centerX = 383f,
            baseline = 254f,
            size = 116f,
            typeface = gearTypeface,
        )
        drawCenteredText(
            canvas,
            speedKmh.roundToInt().toString(),
            centerX = 620f,
            baseline = 198f,
            size = 55f,
            typeface = numberTypeface,
        )
        drawCenteredText(
            canvas,
            rpm.toString(),
            centerX = 620f,
            baseline = 254f,
            size = 35f,
            typeface = numberTypeface,
        )
    }

    private fun drawShiftLights(canvas: Canvas) {
        val centerY = 125.5f
        val firstCenterX = 265.5f
        val spacing = 17.35f

        fillPaint.color = 0xFF070B19.toInt()
        canvas.drawRoundRect(RectF(258f, 111f, 518f, 140f), 12f, 12f, fillPaint)
        for (index in 0 until SHIFT_LIGHT_COUNT) {
            val centerX = firstCenterX + index * spacing
            fillPaint.color = 0xFF232B39.toInt()
            canvas.drawCircle(centerX, centerY, 4.5f, fillPaint)

            val threshold = SHIFT_LIGHT_START_RPM +
                (index * (SHIFT_LIGHT_FULL_RPM - SHIFT_LIGHT_START_RPM) /
                    (SHIFT_LIGHT_COUNT - 1))
            if (animatedRpm < threshold) continue

            val color = when (index) {
                in 0..4 -> SHIFT_GREEN
                in 5..9 -> SHIFT_RED
                10 -> SHIFT_MAGENTA
                else -> SHIFT_PURPLE
            }
            fillPaint.color = withAlpha(color, 76)
            canvas.drawCircle(centerX, centerY, 9f, fillPaint)
            fillPaint.color = color
            canvas.drawCircle(centerX, centerY, 5.2f, fillPaint)
        }
    }

    private fun drawPedalBars(canvas: Canvas) {
        fillPaint.color = 0xFF070B19.toInt()
        canvas.drawPath(brakeCover, fillPaint)
        canvas.drawPath(throttleCover, fillPaint)

        setBrakePath(brakeTrack, 1f)
        setThrottlePath(throttleTrack, 1f)
        fillPaint.color = 0xFF222A3A.toInt()
        canvas.drawPath(brakeTrack, fillPaint)
        canvas.drawPath(throttleTrack, fillPaint)

        if (animatedBrake >= PEDAL_DEADZONE) {
            setBrakePath(brakeFill, animatedBrake)
            fillPaint.color = withAlpha(PEDAL_RED, 72)
            canvas.drawPath(brakeFill, fillPaint)
            fillPaint.color = PEDAL_RED
            canvas.drawPath(brakeFill, fillPaint)
        }
        if (animatedThrottle >= PEDAL_DEADZONE) {
            setThrottlePath(throttleFill, animatedThrottle)
            fillPaint.color = withAlpha(PEDAL_GREEN, 72)
            canvas.drawPath(throttleFill, fillPaint)
            fillPaint.color = PEDAL_GREEN
            canvas.drawPath(throttleFill, fillPaint)
        }
    }

    private fun setBrakePath(path: Path, progress: Float) {
        val amount = progress.coerceIn(0f, 1f)
        val topLeft = 336f - 156f * amount
        val bottomLeft = 322f - 148f * amount
        path.reset()
        path.moveTo(topLeft, 321f)
        path.lineTo(336f, 321f)
        path.lineTo(322f, 333f)
        path.lineTo(bottomLeft, 333f)
        path.close()
    }

    private fun setThrottlePath(path: Path, progress: Float) {
        val amount = progress.coerceIn(0f, 1f)
        path.reset()
        path.moveTo(444f, 321f)
        path.lineTo(444f + 162f * amount, 321f)
        path.lineTo(444f + 150f * amount, 333f)
        path.lineTo(444f, 333f)
        path.close()
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    private fun drawCenteredText(
        canvas: Canvas,
        text: String,
        centerX: Float,
        baseline: Float,
        size: Float,
        typeface: Typeface,
    ) {
        textPaint.typeface = typeface
        textPaint.textSize = size
        canvas.drawText(text, centerX, baseline, textPaint)
    }

    private fun loadBase(context: Context): Bitmap =
        loadBitmap(context, "f1_26/base.png")

    private fun loadBitmap(context: Context, assetPath: String): Bitmap =
        context.assets.open(assetPath).use { stream ->
            BitmapFactory.decodeStream(
                stream,
                null,
                BitmapFactory.Options().apply {
                    inSampleSize = 2
                    inScaled = false
                },
            )
        } ?: error("Unable to decode F1 26 HUD asset: $assetPath")
}
