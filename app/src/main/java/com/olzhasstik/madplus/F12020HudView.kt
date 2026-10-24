package com.olzhasstik.madplus

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.util.LruCache
import android.view.View
import kotlin.math.roundToInt

internal class F12020HudView(context: Context) : View(context) {
    companion object {
        const val DESIGN_WIDTH = 500
        const val DESIGN_HEIGHT = 98
        private const val MAX_FUEL_FRACTION = 0.10f
        private const val SHIFT_LIGHT_FULL_RPM = 19_000
        private const val SHIFT_LIGHT_COUNT = 15
    }

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val textPaint = Paint(
        Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG,
    ).apply {
        typeface = Typeface.createFromAsset(context.assets, "fonts/Formula1-2020-Regular.ttf")
        color = Color.WHITE
        textAlign = Paint.Align.RIGHT
    }
    private val textMetrics = Paint.FontMetrics()
    private val source = Rect()
    private val destination = RectF()
    private val background = loadBitmap("f1_2020/main.png")
    private val ersChargePlaceholder = loadBitmap("f1_2020/ers/e0.png")
    private val ersLapPlaceholder = loadBitmap("f1_2020/ers_lap/el0.png")
    private val ersBrakePlaceholder = loadBitmap("f1_2020/ers_brake/eb0.png")
    private val overtakePlaceholder = loadBitmap("f1_2020/overtake/off.png")
    private val drsPlaceholder = loadBitmap("f1_2020/drs/available.png")
    private val textures = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private var speed = 0f
    private var gear = 0
    private var rpm = 0
    private var throttle = 0f
    private var brake = 0f
    private var fuelFraction: Float? = null

    init {
        isClickable = false
    }

    fun update(
        speed: Float,
        gear: Int,
        rpm: Int,
        throttle: Float,
        brake: Float,
        fuelFraction: Float?,
    ) {
        val nextSpeed = speed.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
        val nextGear = gear.coerceIn(-1, 8)
        val nextRpm = rpm.coerceAtLeast(0)
        val nextThrottle = throttle.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        val nextBrake = brake.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        val nextFuel = fuelFraction?.takeIf { it.isFinite() && it in 0f..1f }
        if (nextSpeed == this.speed && nextGear == this.gear && nextRpm == this.rpm &&
            nextThrottle == this.throttle && nextBrake == this.brake &&
            nextFuel == this.fuelFraction
        ) return

        this.speed = nextSpeed
        this.gear = nextGear
        this.rpm = nextRpm
        this.throttle = nextThrottle
        this.brake = nextBrake
        this.fuelFraction = nextFuel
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
        drawTexture(canvas, background)
        drawTexture(canvas, texture("throttle_frames/t${(throttle * 32f).toInt().coerceIn(0, 32)}.png"))
        drawTexture(canvas, texture("brake/b${(brake * 32f).toInt().coerceIn(0, 32)}.png"))
        drawTexture(canvas, ersChargePlaceholder)
        drawTexture(canvas, ersLapPlaceholder)
        drawTexture(canvas, ersBrakePlaceholder)
        drawTexture(canvas, drsPlaceholder)
        drawTexture(canvas, overtakePlaceholder)
        drawRpm(canvas)
        drawGear(canvas)
        fuelFraction?.let { fraction ->
            val state = if (fraction < MAX_FUEL_FRACTION) "on" else "off"
            drawTexture(canvas, texture("fuel/$state.png"))
        }
        drawTelemetryText(canvas)
        canvas.restore()
    }

    private fun drawRpm(canvas: Canvas) {
        val rpmIndex = 1 + (
            rpm.coerceIn(0, SHIFT_LIGHT_FULL_RPM) * (SHIFT_LIGHT_COUNT - 1) /
                SHIFT_LIGHT_FULL_RPM
            )
        drawTexture(canvas, texture("rpm/r$rpmIndex.png"))
    }

    private fun drawGear(canvas: Canvas) {
        val sprite = when {
            gear < 0 -> "gear/r.png"
            else -> "gear/${gear.coerceIn(0, 8)}.png"
        }
        drawTexture(canvas, texture(sprite))
    }

    private fun drawTelemetryText(canvas: Canvas) {
        textPaint.color = Color.WHITE
        textPaint.alpha = 255
        textPaint.textSize = 18f
        textPaint.textAlign = Paint.Align.RIGHT
        drawTextAtTop(canvas, speed.roundToInt().toString(), 144f, 57f)
        drawTextAtTop(canvas, rpm.toString(), 276f, 57f)
    }

    private fun drawTextAtTop(canvas: Canvas, text: String, right: Float, top: Float) {
        textPaint.getFontMetrics(textMetrics)
        canvas.drawText(text, right, top - textMetrics.ascent, textPaint)
    }

    private fun drawTexture(canvas: Canvas, bitmap: Bitmap) {
        source.set(0, 0, bitmap.width, bitmap.height)
        destination.set(0f, 0f, DESIGN_WIDTH.toFloat(), DESIGN_HEIGHT.toFloat())
        canvas.drawBitmap(bitmap, source, destination, bitmapPaint)
    }

    private fun texture(path: String): Bitmap =
        textures.get(path)?.let { return it } ?: loadBitmap("f1_2020/$path").also {
            textures.put(path, it)
        }

    private fun loadBitmap(path: String): Bitmap =
        context.assets.open(path).use { stream ->
            BitmapFactory.decodeStream(
                stream,
                null,
                BitmapFactory.Options().apply {
                    inSampleSize = 2
                    inScaled = false
                },
            )
        } ?: error("Unable to decode F1 2020 HUD asset: $path")
}
