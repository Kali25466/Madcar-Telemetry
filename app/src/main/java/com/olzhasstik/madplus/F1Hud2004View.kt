package com.olzhasstik.madplus

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.view.View
import kotlin.math.exp
import kotlin.math.roundToInt







internal class F1Hud2004View(context: Context) : View(context) {
    companion object {
        private const val DESIGN_WIDTH = 350
        private const val DESIGN_HEIGHT = 500
        private const val MAX_SPEED = 370f
        private const val MAX_RPM = 20_000f
        private const val RPM_NEEDLE_START = 6_000f
        private const val RPM_NEEDLE_DEGREES_PER_RPM = 0.019286f
        private val SPEED_THRESHOLDS = floatArrayOf(
            0f, 1f, 20f, 40f, 60f, 80f, 100f, 120f, 140f, 160f,
            180f, 200f, 220f, 240f, 260f, 290f, 320f, 327f, 334f, 340f,
        )
        private val RPM_LABELS = arrayOf(
            "6", "7", "8", "9", "10", "11", "12", "13",
            "14", "15", "16", "17", "18", "19", "20",
        )
        private val RPM_LABEL_X = floatArrayOf(
            174f, 126f, 83f, 52f, 31f, 29f, 41f, 69f,
            109f, 158f, 209f, 255f, 291f, 312f, 323f,
        )
        private val RPM_LABEL_Y = floatArrayOf(
            320f, 313f, 288f, 252f, 207f, 157f, 111f, 71f,
            42f, 31f, 34f, 53f, 87f, 130f, 169f,
        )
        private val GEAR_TEXT = arrayOf("R", "N", "1", "2", "3", "4", "5", "6", "7", "8", "9", "10")
    }

    private val assets = context.assets
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textMetrics = Paint.FontMetrics()
    private val font = Typeface.createFromAsset(
        assets,
        "fonts/FranckerW1G-CondensedReg.otf",
    )
    private val background = loadBitmap("f1_2004/bg.png")
    private val needleFront = loadBitmap("f1_2004/needle_F.png")
    private val throttleImage = loadBitmap("f1_2004/throttleon.png")
    private val brakeImage = loadBitmap("f1_2004/brakeon.png")
    private val speedImages = Array(20) { loadBitmap("f1_2004/speed/speed_$it.png") }

    private val backgroundSource = Rect(0, 0, background.width, background.height)
    private val backgroundDestination = Rect(0, 0, DESIGN_WIDTH, DESIGN_HEIGHT)
    private val bitmapDestination = Rect()
    private var speed = 0f
    private var rpm = 0f
    private var gear = "N"
    private var throttle = 0f
    private var brake = 0f
    private var animatedSpeed = 0f
    private var animatedRpm = 0f
    private var animatedThrottle = 0f
    private var animatedBrake = 0f
    private var lastFrameNanos = 0L
    private var lastSpeedValue = Int.MIN_VALUE
    private var lastGearValue = Int.MIN_VALUE
    private var lastRpmValue = Int.MIN_VALUE
    private var lastThrottleValue = Int.MIN_VALUE
    private var lastBrakeValue = Int.MIN_VALUE

    init {
        textPaint.typeface = font
        textPaint.color = android.graphics.Color.WHITE
        textPaint.textAlign = Paint.Align.CENTER
        isClickable = false
    }

    fun update(
        speedText: String,
        gearText: String,
        rpmText: String,
        throttlePercent: Int,
        brakePercent: Int,
        steeringDegrees: Float,
    ) {
        val nextSpeed = speedText.toFloatOrNull()?.coerceIn(0f, MAX_SPEED) ?: 0f
        val nextRpm = rpmText.toFloatOrNull()?.coerceIn(0f, MAX_RPM) ?: 0f
        val nextGear = gearText.ifBlank { "N" }
        val nextThrottle = throttlePercent.coerceIn(0, 100).toFloat()
        val nextBrake = brakePercent.coerceIn(0, 100).toFloat()
        val changed = speed != nextSpeed || rpm != nextRpm || gear != nextGear ||
            throttle != nextThrottle || brake != nextBrake ||
            kotlin.math.abs(animatedSpeed - nextSpeed) > 0.002f ||
            kotlin.math.abs(animatedRpm - nextRpm) > 0.002f ||
            kotlin.math.abs(animatedThrottle - nextThrottle) > 0.002f ||
            kotlin.math.abs(animatedBrake - nextBrake) > 0.002f
        speed = nextSpeed
        rpm = nextRpm
        gear = nextGear
        throttle = nextThrottle
        brake = nextBrake
        lastSpeedValue = Int.MIN_VALUE
        lastGearValue = Int.MIN_VALUE
        lastRpmValue = Int.MIN_VALUE
        lastThrottleValue = Int.MIN_VALUE
        lastBrakeValue = Int.MIN_VALUE
        if (changed) invalidate()
    }

    fun update(
        speedValue: Int,
        gearValue: Int,
        rpmValue: Int,
        throttlePercent: Int,
        brakePercent: Int,
        steeringDegrees: Float,
    ) {
        val nextSpeed = speedValue.coerceIn(0, MAX_SPEED.toInt())
        val nextRpm = rpmValue.coerceIn(0, MAX_RPM.toInt())
        val nextGear = (gearValue + 1).coerceIn(0, GEAR_TEXT.lastIndex)
        val nextThrottle = throttlePercent.coerceIn(0, 100)
        val nextBrake = brakePercent.coerceIn(0, 100)
        if (nextSpeed == lastSpeedValue && nextGear == lastGearValue &&
            nextRpm == lastRpmValue && nextThrottle == lastThrottleValue &&
            nextBrake == lastBrakeValue
        ) return
        lastSpeedValue = nextSpeed
        lastGearValue = nextGear
        lastRpmValue = nextRpm
        lastThrottleValue = nextThrottle
        lastBrakeValue = nextBrake
        speed = nextSpeed.toFloat()
        rpm = nextRpm.toFloat()
        gear = GEAR_TEXT[nextGear]
        throttle = nextThrottle.toFloat()
        brake = nextBrake.toFloat()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val scale = minOf(
            width / DESIGN_WIDTH.toFloat(),
            height / DESIGN_HEIGHT.toFloat(),
        )
        val left = ((width - DESIGN_WIDTH * scale) * 0.5f).roundToInt()
        val top = ((height - DESIGN_HEIGHT * scale) * 0.5f).roundToInt()

        canvas.save()
        canvas.translate(left.toFloat(), top.toFloat())
        canvas.scale(scale, scale)
        canvas.drawBitmap(background, backgroundSource, backgroundDestination, paint)

        val now = System.nanoTime()
        if (lastFrameNanos == 0L) lastFrameNanos = now
        val delta = ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
        lastFrameNanos = now
        animatedSpeed += (speed - animatedSpeed) * (1f - exp(-delta * 22f))
        animatedRpm += (rpm - animatedRpm) * (1f - exp(-delta * 40f))
        animatedThrottle += (throttle - animatedThrottle) * (1f - exp(-delta * 24f))
        animatedBrake += (brake - animatedBrake) * (1f - exp(-delta * 30f))

        drawPedals(canvas)
        drawSpeed(canvas, animatedSpeed)
        drawNeedles(canvas, animatedRpm)
        drawText(canvas)
        canvas.restore()

    }

    private fun drawPedals(canvas: Canvas) {
        drawGauge(canvas, throttleImage, 205f, 224f, 145f, 44f, animatedThrottle / 100f)
        drawGauge(canvas, brakeImage, 205f, 268f, 145f, 43f, animatedBrake / 100f)
        drawTextCentered(canvas, "Throttle", 277.5f, 246f, 30f)
        drawTextCentered(canvas, "Brake", 277.5f, 289.5f, 30f)
    }

    private fun drawSpeed(canvas: Canvas, value: Float) {
        var index = 0
        for (candidate in SPEED_THRESHOLDS.indices) {
            if (value > SPEED_THRESHOLDS[candidate]) index = candidate
        }
        drawBitmapScaled(canvas, speedImages[index], 8f, 314f, 282f, 127f)
    }

    private fun drawNeedles(canvas: Canvas, value: Float) {
        val rotation = rpmNeedleRotation(value)
        drawRotatedBitmap(canvas, needleFront, 152f, 52f, 46f, 246f, rotation)
    }

    private fun rpmNeedleRotation(value: Float): Float {
        val rpm = value.coerceIn(0f, MAX_RPM)
        return if (rpm < RPM_NEEDLE_START) {
            -180f
        } else {
            -180f + (rpm - RPM_NEEDLE_START) * RPM_NEEDLE_DEGREES_PER_RPM
        }
    }

    private fun drawText(canvas: Canvas) {
        for (index in RPM_LABELS.indices) {
            drawTextCentered(canvas, RPM_LABELS[index], RPM_LABEL_X[index], RPM_LABEL_Y[index], 28f)
        }
        drawTextCentered(canvas, "Gear", 262f, 203.5f, 30f, android.graphics.Color.BLACK)
        drawTextCentered(canvas, gear, 326f, 203.5f, 28f, android.graphics.Color.BLACK)
        drawTextCentered(canvas, "370", 317.5f, 328f, 28f)
        drawTextCentered(canvas, "340", 300.5f, 386f, 28f)
        drawTextCentered(canvas, "300", 252.5f, 442f, 28f)
        drawTextCentered(canvas, "200", 181.5f, 463f, 28f)
        drawTextCentered(canvas, "0 km/h", 52.5f, 463f, 28f)
    }

    private fun drawTextCentered(
        canvas: Canvas,
        value: String,
        centerX: Float,
        centerY: Float,
        size: Float,
        color: Int = android.graphics.Color.WHITE,
    ) {
        textPaint.color = color
        textPaint.textSize = size
        textPaint.getFontMetrics(textMetrics)
        val metrics = textMetrics
        canvas.drawText(
            value,
            centerX,
            centerY - (metrics.ascent + metrics.descent) * 0.5f,
            textPaint,
        )
    }

    private fun drawBitmapScaled(
        canvas: Canvas,
        bitmap: Bitmap,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
    ) {
        canvas.drawBitmap(
            bitmap,
            null,
            bitmapDestination.apply {
                set(
                    left.roundToInt(),
                    top.roundToInt(),
                    (left + width).roundToInt(),
                    (top + height).roundToInt(),
                )
            },
            paint,
        )
    }

    private fun drawGauge(
        canvas: Canvas,
        bitmap: Bitmap,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        progress: Float,
    ) {
        val fraction = progress.coerceIn(0f, 1f)
        if (fraction <= 0f) return
        val right = left + width * fraction
        canvas.save()
        canvas.clipRect(left, top, right, top + height)
        drawBitmapScaled(canvas, bitmap, left, top, width, height)
        canvas.restore()
    }

    private fun drawRotatedBitmap(
        canvas: Canvas,
        bitmap: Bitmap,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        rotation: Float,
    ) {
        canvas.save()
        canvas.rotate(rotation, left + width * 0.5f, top + height * 0.5f)
        drawBitmapScaled(canvas, bitmap, left, top, width, height)
        canvas.restore()
    }

    private fun loadBitmap(path: String): Bitmap =
        assets.open(path).use { BitmapFactory.decodeStream(it) }
            ?: error("Missing F1 2004 HUD asset: $path")
}
