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
import android.view.View
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

internal class F12015HudView(context: Context) : View(context) {
    companion object {
        const val DESIGN_WIDTH = 316
        const val DESIGN_HEIGHT = 298
        private const val MAX_SPEED = 999f
        private const val MAX_BAR_SPEED = 360f
        private const val SPEED_BAR_START_ANGLE = 121f
        private const val SPEED_BAR_SOURCE_SWEEP = 200f
        private const val SPEED_BAR_SWEEP = 300f
        private const val THROTTLE_BAR_START_ANGLE = 129f
        private const val THROTTLE_BAR_SWEEP = 179f
        private val GEAR_SEQUENCE =
            arrayOf("R", "N", "1", "2", "3", "4", "5", "6", "7", "8", "9", "10")
    }

    private val background = loadBitmap("f1_2015_17/background.png")
    private val lines = loadBitmap("f1_2015_17/lines.png")
    private val speedLabels = loadBitmap("f1_2015_17/speed_labels_kph.png")
    private val speedBar = expandSpeedBar(loadBitmap("f1_2015_17/speed_full.png"))
    private val throttleBar = loadBitmap("f1_2015_17/throttle_full.png")
    private val brake = loadBitmap("f1_2015_17/brake.png")
    private val drsOff = loadBitmap("f1_2015_17/drs_off.png")
    private val font = Typeface.createFromAsset(context.assets, "fonts/Benton_Sans_Medium.otf")
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val textPaint = Paint(
        Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG,
    ).apply {
        typeface = font
        textAlign = Paint.Align.CENTER
        color = Color.WHITE
    }
    private val textMetrics = Paint.FontMetrics()
    private val bitmapBounds = RectF()
    private val speedBarBounds = RectF(30f, 33f, 286f, 289f)
    private val throttleBarBounds = RectF(57f, 60f, 259f, 262f)
    private val brakeBounds = RectF(57f, 60f, 259f, 262f)
    private val drsBounds = RectF(97f, 90f, 219f, 123f)
    private val wedge = Path()
    private val wedgeOval = RectF()

    private var targetSpeed = 0f
    private var targetThrottle = 0f
    private var targetBrake = false
    private var targetGearIndex = 1
    private var targetRpm = 0
    private var animatedSpeed = 0f
    private var animatedThrottle = 0f
    private var animatedGearPosition = 1f
    private var lastFrameNanos = 0L

    init {
        isClickable = false
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    fun update(speed: Float, gear: Int, rpm: Int, throttle: Float, brake: Int) {
        val nextSpeed = speed.takeIf { it.isFinite() }?.coerceIn(0f, MAX_SPEED) ?: 0f
        val nextThrottle = throttle.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        val nextBrake = brake > 0
        val nextGear = when {
            gear < 0 -> "R"
            gear == 0 -> "N"
            else -> gear.coerceAtMost(10).toString()
        }
        val nextGearIndex = GEAR_SEQUENCE.indexOf(nextGear).coerceAtLeast(0)
        val nextRpm = rpm.coerceAtLeast(0)
        if (nextSpeed == targetSpeed && nextThrottle == targetThrottle &&
            nextBrake == targetBrake && nextGearIndex == targetGearIndex &&
            nextRpm == targetRpm
        ) return

        targetSpeed = nextSpeed
        targetThrottle = nextThrottle
        targetBrake = nextBrake
        targetGearIndex = nextGearIndex
        targetRpm = nextRpm
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val scale = minOf(
            width / DESIGN_WIDTH.toFloat(),
            height / DESIGN_HEIGHT.toFloat(),
        )
        val offsetX = (width - DESIGN_WIDTH * scale) * 0.5f
        val offsetY = (height - DESIGN_HEIGHT * scale) * 0.5f
        val now = System.nanoTime()
        val deltaSeconds = if (lastFrameNanos == 0L) 0f else
            ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
        lastFrameNanos = now
        if (deltaSeconds == 0f) {
            animatedSpeed = targetSpeed
            animatedThrottle = targetThrottle
            animatedGearPosition = targetGearIndex.toFloat()
        } else {
            val speedAlpha = 1f - exp(-deltaSeconds * 20f)
            val throttleAlpha = 1f - exp(-deltaSeconds * 26f)
            val gearAlpha = 1f - exp(-deltaSeconds * 10f)
            animatedSpeed += (targetSpeed - animatedSpeed) * speedAlpha
            animatedThrottle += (targetThrottle - animatedThrottle) * throttleAlpha
            animatedGearPosition += (targetGearIndex - animatedGearPosition) * gearAlpha
        }

        canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale)
        drawBitmap(canvas, background, 0f, 0f, DESIGN_WIDTH.toFloat(), DESIGN_HEIGHT.toFloat())
        drawProgressBar(
            canvas,
            speedBar,
            speedBarBounds,
            animatedSpeed / MAX_BAR_SPEED,
            SPEED_BAR_SWEEP,
            SPEED_BAR_START_ANGLE,
        )
        drawProgressBar(
            canvas,
            throttleBar,
            throttleBarBounds,
            animatedThrottle,
            THROTTLE_BAR_SWEEP,
            THROTTLE_BAR_START_ANGLE,
        )
        if (targetBrake) {
            drawBitmap(canvas, brake, brakeBounds.left, brakeBounds.top, brakeBounds.width(), brakeBounds.height())
        }
        drawBitmap(canvas, speedLabels, 0f, 0f, DESIGN_WIDTH.toFloat(), DESIGN_HEIGHT.toFloat())
        drawGears(canvas)
        textPaint.setShadowLayer(2f, 0f, 0f, Color.BLACK)
        drawCenteredText(
            canvas,
            animatedSpeed.roundToInt().toString(),
            158f,
            255f,
            40f,
            speedTextColor(animatedSpeed),
        )
        drawCenteredText(canvas, targetRpm.toString().padStart(5, '0'), 158f, 198.5f, 23f)
        textPaint.clearShadowLayer()
        drawCenteredText(canvas, "rpm", 158f, 217.5f, 14f)
        drawBitmap(canvas, drsOff, drsBounds.left, drsBounds.top, drsBounds.width(), drsBounds.height())
        drawCenteredText(canvas, "DRS", 158f, 108f, 20f, Color.WHITE, 153)
        drawBitmap(canvas, lines, 0f, 0f, DESIGN_WIDTH.toFloat(), DESIGN_HEIGHT.toFloat())
        canvas.restore()

        if (isAnimating()) postInvalidateOnAnimation()
    }

    private fun drawProgressBar(
        canvas: Canvas,
        bitmap: Bitmap,
        bounds: RectF,
        progress: Float,
        sweep: Float,
        startAngle: Float,
    ) {
        val ratio = progress.coerceIn(0f, 1f)
        if (ratio <= 0f) return
        canvas.save()
        canvas.translate(bounds.left, bounds.top)
        canvas.scale(bounds.width() / bitmap.width, bounds.height() / bitmap.height)
        wedge.reset()
        val centerX = bitmap.width * 0.5f
        val centerY = bitmap.height * 0.5f
        val radius = maxOf(bitmap.width, bitmap.height).toFloat() * 1.5f
        val startRadians = Math.toRadians(startAngle.toDouble())
        val startX = centerX + cos(startRadians).toFloat() * radius
        val startY = centerY + sin(startRadians).toFloat() * radius
        wedge.moveTo(centerX, centerY)
        wedge.lineTo(startX, startY)
        wedgeOval.set(
            centerX - radius,
            centerY - radius,
            centerX + radius,
            centerY + radius,
        )
        wedge.arcTo(wedgeOval, startAngle, sweep * ratio, false)
        wedge.close()
        canvas.clipPath(wedge)
        bitmapBounds.set(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat())
        canvas.drawBitmap(bitmap, null, bitmapBounds, bitmapPaint)
        canvas.restore()
    }

    private fun drawGears(canvas: Canvas) {
        for (index in GEAR_SEQUENCE.indices) {
            if (GEAR_SEQUENCE[index] == "8") continue
            val distance = index - animatedGearPosition
            val absoluteDistance = abs(distance)
            if (absoluteDistance >= 3f) continue
            val centerX = 158f + distance * 36f
            val textSize = when {
                absoluteDistance < 1f -> 46f - absoluteDistance * 8f
                absoluteDistance < 2f -> 38f - (absoluteDistance - 1f) * 8f
                else -> 30f
            }
            val alpha = when {
                absoluteDistance < 1f -> (255f - absoluteDistance * 38f).roundToInt()
                absoluteDistance < 2f ->
                    (217f - (absoluteDistance - 1f) * 77f).roundToInt()
                else -> (140f * (3f - absoluteDistance)).roundToInt()
            }
            textPaint.setShadowLayer(2f, 2f, 2f, Color.BLACK)
            drawCenteredText(
                canvas,
                GEAR_SEQUENCE[index],
                centerX,
                153f,
                textSize,
                Color.WHITE,
                alpha,
            )
            textPaint.clearShadowLayer()
        }
    }

    private fun drawCenteredText(
        canvas: Canvas,
        text: String,
        centerX: Float,
        centerY: Float,
        size: Float,
        color: Int = Color.WHITE,
        alpha: Int = 255,
    ) {
        textPaint.textSize = size
        textPaint.color = color
        textPaint.alpha = alpha
        textPaint.getFontMetrics(textMetrics)
        canvas.drawText(
            text,
            centerX,
            centerY - (textMetrics.ascent + textMetrics.descent) * 0.5f,
            textPaint,
        )
        textPaint.alpha = 255
    }

    private fun speedTextColor(speed: Float): Int {
        val cyan = Color.rgb(0, 219, 194)
        val brightCyan = Color.rgb(0, 247, 219)
        return when {
            speed < 190f -> Color.WHITE
            speed < 210f -> blendColor(Color.WHITE, cyan, (speed - 190f) / 20f)
            speed < 290f -> cyan
            speed < 310f -> blendColor(cyan, brightCyan, (speed - 290f) / 20f)
            else -> brightCyan
        }
    }

    private fun blendColor(start: Int, end: Int, progress: Float): Int {
        val ratio = progress.coerceIn(0f, 1f)
        val inverse = 1f - ratio
        return Color.rgb(
            (Color.red(start) * inverse + Color.red(end) * ratio).roundToInt(),
            (Color.green(start) * inverse + Color.green(end) * ratio).roundToInt(),
            (Color.blue(start) * inverse + Color.blue(end) * ratio).roundToInt(),
        )
    }

    private fun drawBitmap(
        canvas: Canvas,
        bitmap: Bitmap,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
    ) {
        bitmapBounds.set(left, top, left + width, top + height)
        canvas.drawBitmap(bitmap, null, bitmapBounds, bitmapPaint)
    }

    private fun expandSpeedBar(source: Bitmap): Bitmap {
        val pixels = IntArray(source.width * source.height)
        source.getPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
        val expandedPixels = IntArray(pixels.size)
        val centerX = source.width * 0.5f
        val centerY = source.height * 0.5f
        for (y in 0 until source.height) {
            val deltaY = y + 0.5f - centerY
            for (x in 0 until source.width) {
                val deltaX = x + 0.5f - centerX
                val radius = Math.hypot(deltaX.toDouble(), deltaY.toDouble()).toFloat()
                val angle = Math.toDegrees(atan2(deltaY, deltaX).toDouble()).toFloat()
                val progress = (angle - SPEED_BAR_START_ANGLE + 360f) % 360f
                if (progress > SPEED_BAR_SWEEP) continue
                val sourceAngle = Math.toRadians(
                    (SPEED_BAR_START_ANGLE +
                        progress * SPEED_BAR_SOURCE_SWEEP / SPEED_BAR_SWEEP).toDouble(),
                )
                val sourceX = (centerX + cos(sourceAngle).toFloat() * radius)
                    .roundToInt()
                    .coerceIn(0, source.width - 1)
                val sourceY = (centerY + sin(sourceAngle).toFloat() * radius)
                    .roundToInt()
                    .coerceIn(0, source.height - 1)
                expandedPixels[y * source.width + x] =
                    pixels[sourceY * source.width + sourceX]
            }
        }
        return Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888).apply {
            setPixels(expandedPixels, 0, source.width, 0, 0, source.width, source.height)
        }
    }

    private fun isAnimating(): Boolean =
        abs(targetSpeed - animatedSpeed) > 0.1f ||
            abs(targetThrottle - animatedThrottle) > 0.002f ||
            abs(targetGearIndex - animatedGearPosition) > 0.002f

    private fun loadBitmap(path: String): Bitmap =
        context.assets.open(path).use(BitmapFactory::decodeStream)
            ?: error("Unable to decode F1 2015-17 HUD asset: $path")
}
