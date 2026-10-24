package com.olzhasstik.madplus

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import kotlin.math.abs

internal class Fh4HudView(context: Context) : View(context) {
    companion object {
        private const val DESIGN_SIZE = 512f
        private const val REDLINE_RPM = 8_000f
        private const val NEEDLE_START_DEGREES = -150f
        private const val NEEDLE_SWEEP_DEGREES = 237.5f
        private const val RPM_SMOOTHING = 0.24f
        private const val DIM_ALPHA = 64
    }

    private val background = loadBitmap("fh4/background/background.png")
    private val rpmGauge = loadBitmap("fh4/background/rpm_8000.png")
    private val rpmBar = loadBitmap("fh4/rpm_bar/rpm_bar.png")
    private val gearCircle = loadBitmap("fh4/gears/gear_circle.png")
    private val gearDigits = loadBitmap("fh4/gears/gear_digits.png")
    private val speedDigits = loadBitmap("fh4/speed_digits/speed_digits.png")
    private val speedUom = loadBitmap("fh4/uom/speed_uom.png")

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val tintedPaint = Paint(bitmapPaint)
    private val greenFilter = PorterDuffColorFilter(Color.rgb(23, 255, 143), PorterDuff.Mode.SRC_IN)
    private val whiteFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
    private val gearSource = Rect()
    private val gearDestination = RectF(231f, 223.75f, 281f, 288.75f)
    private val unitSource = Rect(0, 0, speedUom.width, speedUom.height / 2)
    private val unitDestination = RectF(427.5f, 275f, 510f, 305f)
    private val speedSource = Rect()
    private val speedDestination = RectF()
    private val speedDigitsBuffer = IntArray(3)
    private var speed = 0
    private var gear = 0
    private var targetRpm = 0f
    private var displayedRpm = 0f
    private var lastSpeed = -1
    private var lastGear = Int.MIN_VALUE
    private var lastTargetRpm = Float.NaN

    init {
        isClickable = false
    }

    fun update(speedText: String, gearText: String, rpmText: String) {
        val nextSpeed = speedText.toIntOrNull()?.coerceIn(0, 999) ?: 0
        val nextGear = when (gearText) {
            "R" -> -1
            "N" -> 0
            else -> gearText.toIntOrNull()?.coerceIn(0, 10) ?: 0
        }
        val nextRpm = rpmText.toFloatOrNull()?.coerceIn(0f, REDLINE_RPM) ?: 0f
        if (nextSpeed == lastSpeed && nextGear == lastGear && nextRpm == lastTargetRpm) return
        speed = nextSpeed
        gear = nextGear
        targetRpm = nextRpm
        lastSpeed = speed
        lastGear = gear
        lastTargetRpm = targetRpm
        invalidate()
    }

    fun update(speedValue: Int, gearValue: Int, rpmValue: Int, rpmRedline: Int) {
        val nextSpeed = speedValue.coerceIn(0, 999)
        val nextGear = gearValue
        val maxRpm = rpmRedline.takeIf { it > 0 }?.toFloat() ?: REDLINE_RPM
        val nextRpm = (rpmValue.toFloat() / maxRpm * REDLINE_RPM).coerceIn(0f, REDLINE_RPM)
        if (nextSpeed == speed && nextGear == gear && nextRpm == targetRpm) return
        speed = nextSpeed
        gear = nextGear
        targetRpm = nextRpm
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val scale = minOf(width / DESIGN_SIZE, height / DESIGN_SIZE)
        val offsetX = (width - DESIGN_SIZE * scale) * 0.5f
        val offsetY = (height - DESIGN_SIZE * scale) * 0.5f

        canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale)

        draw(canvas, background)
        drawGear(canvas)
        drawSpeedUnit(canvas)
        drawSpeed(canvas)
        draw(canvas, rpmGauge)
        drawNeedle(canvas)
        canvas.restore()

        if (abs(targetRpm - displayedRpm) > 0.5f) {
            displayedRpm += (targetRpm - displayedRpm) * RPM_SMOOTHING
        } else if (displayedRpm != targetRpm) {
            displayedRpm = targetRpm
        }
    }

    private fun drawGear(canvas: Canvas) {
        val active = gear > 1
        tintedPaint.colorFilter = if (active) greenFilter else whiteFilter
        canvas.drawBitmap(gearCircle, 206.25f, 206.25f, tintedPaint)

        val sourceWidth = gearDigits.width / 11
        val digitIndex = when {
            gear < 0 -> 0
            gear > 10 -> 10
            else -> gear
        }
        gearSource.set(
            digitIndex * sourceWidth,
            0,
            (digitIndex + 1) * sourceWidth,
            gearDigits.height,
        )
        canvas.drawBitmap(gearDigits, gearSource, gearDestination, tintedPaint)
        tintedPaint.colorFilter = null
    }

    private fun drawSpeedUnit(canvas: Canvas) {
        tintedPaint.alpha = 128
        canvas.drawBitmap(speedUom, unitSource, unitDestination, tintedPaint)
        tintedPaint.alpha = 255
    }

    private fun drawSpeed(canvas: Canvas) {
        var value = speed
        speedDigitsBuffer[0] = value % 10
        value /= 10
        speedDigitsBuffer[1] = value % 10
        value /= 10
        speedDigitsBuffer[2] = value % 10
        val sourceWidth = speedDigits.width / 10
        val digitCount = when {
            speed >= 100 -> 3
            speed >= 10 -> 2
            else -> 1
        }
        for (index in 0 until digitCount) {
            val digit = speedDigitsBuffer[index]
            val leading = when (index) {
                0 -> speed < 9
                1 -> speed < 10
                else -> true
            }
            tintedPaint.alpha = if (digit == 0 && leading) DIM_ALPHA else 255
            speedSource.set(
                digit * sourceWidth,
                0,
                (digit + 1) * sourceWidth,
                speedDigits.height,
            )
            val left = 391.25f - index * 93f
            speedDestination.set(left, 317.5f, left + 112.5f, 487.5f)
            canvas.drawBitmap(speedDigits, speedSource, speedDestination, tintedPaint)
        }
        tintedPaint.alpha = 255
    }

    private fun drawNeedle(canvas: Canvas) {
        val degrees = NEEDLE_START_DEGREES +
            (displayedRpm / REDLINE_RPM).coerceIn(0f, 1f) * NEEDLE_SWEEP_DEGREES
        canvas.save()
        canvas.rotate(degrees, 256f, 256f)
        draw(canvas, rpmBar)
        canvas.restore()
    }

    private fun draw(canvas: Canvas, bitmap: Bitmap) {
        canvas.drawBitmap(bitmap, 0f, 0f, bitmapPaint)
    }

    private fun loadBitmap(path: String): Bitmap =
        context.assets.open(path).use(BitmapFactory::decodeStream)
            ?: error("Unable to decode FH4 HUD asset: $path")
}
