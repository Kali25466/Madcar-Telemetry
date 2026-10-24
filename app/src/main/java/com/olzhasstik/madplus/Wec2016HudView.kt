package com.olzhasstik.madplus

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

internal class Wec2016HudView(context: Context) : View(context) {
    companion object {
        const val DESIGN_WIDTH = 653
        const val DESIGN_HEIGHT = 92
        private const val RPM_PER_MARK = 2_438f
        private const val RPM_MARK_COUNT = 8f
        private const val MAX_RPM = RPM_PER_MARK * RPM_MARK_COUNT
        private const val RPM_FRAME_COUNT = 23
        private const val RPM_FRAME_LAST_INDEX = 22f
        private const val SPEED_MAX = 999f
    }

    private val background = loadBitmap("wec2016/background.png")
    private val rpmFrames = Array(RPM_FRAME_COUNT) { index ->
        loadBitmap("wec2016/rpm/rpm_${index.toString().padStart(3, '0')}.png")
    }
    private val reverseGear = loadBitmap("wec2016/gears/gear_0.png")
    private val neutralGear = loadBitmap("wec2016/gears/gear_1.png")
    private val gearSprites = Array(8) { index ->
        loadBitmap("wec2016/gears/gear_${index + 2}.png")
    }
    private val kersBackground = loadBitmap("wec2016/kers/kers_background.png")
    private val kersActive = loadBitmap("wec2016/kers/kers_active.png")
    private val kersFull = loadBitmap("wec2016/kers/kers_17.png")
    private val kersOverlay = loadBitmap("wec2016/kers/kers_overlay.png")
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rpmBlendPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }
    private val shapePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(
        Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG,
    ).apply {
        typeface = Typeface.create(
            Typeface.createFromAsset(context.assets, "fonts/FranckerW1G-CondensedReg.otf"),
            Typeface.BOLD,
        )
        color = Color.rgb(234, 234, 234)
        textAlign = Paint.Align.CENTER
    }
    private val textMetrics = Paint.FontMetrics()
    private val panelPath = Path()
    private val destination = RectF()
    private val rpmFrameBounds = RectF(209f, 35f, 508f, 87f)
    private val source = Rect(0, 0, background.width, background.height)
    private val gearSource = Rect(0, 0, background.width, background.height)
    private val staticBackground = buildStaticBackground()

    private var targetSpeed = 0f
    private var targetRpm = 0f
    private var targetThrottle = 0f
    private var targetBrake = 0f
    private var gearText = "N"
    private var animatedSpeed = 0f
    private var animatedRpm = 0f
    private var animatedThrottle = 0f
    private var animatedBrake = 0f
    private var lastFrameNanos = 0L

    init {
        isClickable = false
        setLayerType(View.LAYER_TYPE_HARDWARE, null)
    }

    fun update(
        speed: Float,
        gear: Int,
        rpm: Int,
        throttle: Float,
        brake: Float,
    ) {
        val nextSpeed = speed.takeIf { it.isFinite() }?.coerceIn(0f, SPEED_MAX) ?: 0f
        val nextRpm = rpm.coerceIn(0, MAX_RPM.toInt()).toFloat()
        val nextThrottle = throttle.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        val nextBrake = brake.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        val nextGear = when {
            gear < 0 -> "R"
            gear == 0 -> "N"
            else -> gear.coerceAtMost(10).toString()
        }
        if (nextSpeed == targetSpeed && nextRpm == targetRpm &&
            nextThrottle == targetThrottle && nextBrake == targetBrake &&
            nextGear == gearText
        ) return

        targetSpeed = nextSpeed
        targetRpm = nextRpm
        targetThrottle = nextThrottle
        targetBrake = nextBrake
        gearText = nextGear
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val scale = minOf(width / DESIGN_WIDTH.toFloat(), height / DESIGN_HEIGHT.toFloat())
        val offsetX = (width - DESIGN_WIDTH * scale) * 0.5f
        val offsetY = (height - DESIGN_HEIGHT * scale) * 0.5f
        val now = System.nanoTime()
        val deltaSeconds = if (lastFrameNanos == 0L) {
            0f
        } else {
            ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
        }
        lastFrameNanos = now
        if (deltaSeconds == 0f) {
            animatedSpeed = targetSpeed
            animatedRpm = targetRpm
            animatedThrottle = targetThrottle
            animatedBrake = targetBrake
        } else {
            val speedAlpha = 1f - exp(-deltaSeconds * 18f)
            val rpmAlpha = 1f - exp(-deltaSeconds * 24f)
            val pedalAlpha = 1f - exp(-deltaSeconds * 22f)
            animatedSpeed += (targetSpeed - animatedSpeed) * speedAlpha
            animatedRpm += (targetRpm - animatedRpm) * rpmAlpha
            animatedThrottle += (targetThrottle - animatedThrottle) * pedalAlpha
            animatedBrake += (targetBrake - animatedBrake) * pedalAlpha
        }

        canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale)
        drawFullCanvasBitmap(canvas, staticBackground)
        drawPedals(canvas)
        drawRpmBar(canvas)
        drawGear(canvas)
        drawText(canvas)
        canvas.restore()

        if (isAnimating()) postInvalidateOnAnimation()
    }

    private fun drawPedals(canvas: Canvas) {
        drawPedal(
            canvas, 14f, 13f, 149f, 44f,
            Color.rgb(23, 61, 39),
            Color.rgb(0, 122, 7),
            Color.rgb(0, 225, 21),
            animatedThrottle,
        )
        drawPedal(
            canvas, 14f, 47f, 138f, 78f,
            Color.rgb(122, 0, 0),
            Color.rgb(173, 10, 10),
            Color.rgb(255, 0, 0),
            animatedBrake,
        )
    }

    private fun drawPedal(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        backgroundColor: Int,
        fillColor: Int,
        outlineColor: Int,
        progress: Float,
    ) {
        panelPath.reset()
        panelPath.moveTo(left + 8f, top)
        panelPath.lineTo(right, top)
        panelPath.lineTo(right - 8f, bottom)
        panelPath.lineTo(left + 8f, bottom)
        panelPath.quadTo(left, bottom, left, bottom - 8f)
        panelPath.lineTo(left, top + 8f)
        panelPath.quadTo(left, top, left + 8f, top)
        panelPath.close()
        shapePaint.color = backgroundColor
        canvas.drawPath(panelPath, shapePaint)
        val clampedProgress = progress.coerceIn(0f, 1f)
        val fillRight = left + (right - left) * clampedProgress
        if (fillRight > left + 1f) {
            canvas.save()
            canvas.clipPath(panelPath)
            canvas.clipRect(left, top, fillRight, bottom)
            shapePaint.color = fillColor
            destination.set(left, top, right, bottom)
            canvas.drawRect(destination, shapePaint)
            canvas.restore()
        }
        shapePaint.style = Paint.Style.STROKE
        shapePaint.strokeWidth = 1.5f
        shapePaint.color = blendColor(backgroundColor, outlineColor, clampedProgress)
        canvas.drawPath(panelPath, shapePaint)
        shapePaint.style = Paint.Style.FILL
    }

    private fun drawRpmBar(canvas: Canvas) {
        val framePosition = animatedRpm.coerceIn(0f, MAX_RPM) / MAX_RPM *
            RPM_FRAME_LAST_INDEX
        val lowerIndex = framePosition.toInt().coerceIn(0, RPM_FRAME_COUNT - 1)
        val upperIndex = (lowerIndex + 1).coerceAtMost(RPM_FRAME_COUNT - 1)
        val frameBlend = framePosition - lowerIndex
        if (lowerIndex == upperIndex || frameBlend <= 0f) {
            drawFullCanvasBitmap(canvas, rpmFrames[lowerIndex])
            return
        }

        val layer = canvas.saveLayer(rpmFrameBounds, null)
        try {
            bitmapPaint.alpha = ((1f - frameBlend) * 255f).roundToInt()
            drawFullCanvasBitmap(canvas, rpmFrames[lowerIndex])
            rpmBlendPaint.alpha = (frameBlend * 255f).roundToInt()
            drawFullCanvasBitmap(canvas, rpmFrames[upperIndex], rpmBlendPaint)
        } finally {
            canvas.restoreToCount(layer)
            bitmapPaint.alpha = 255
            rpmBlendPaint.alpha = 255
        }
    }

    private fun drawGear(canvas: Canvas) {
        val sprite = when {
            gearText == "R" -> reverseGear
            gearText == "N" -> neutralGear
            else -> gearText.toIntOrNull()?.let { gear ->
                gearSprites.getOrNull(gear - 1)
            }
        }
        if (sprite != null) drawFullCanvasBitmap(canvas, sprite)
    }

    private fun drawText(canvas: Canvas) {
        drawCenteredText(canvas, "THROTTLE", 77f, 29f, 18f)
        drawCenteredText(canvas, "BRAKE", 72f, 63f, 18f)
        drawCenteredText(canvas, animatedSpeed.roundToInt().toString(), 574f, 44f, 42f)
    }

    private fun drawFullCanvasBitmap(
        canvas: Canvas,
        bitmap: Bitmap,
        paint: Paint = bitmapPaint,
    ) {
        canvas.drawBitmap(
            bitmap,
            gearSource,
            destination.apply { set(0f, 0f, DESIGN_WIDTH.toFloat(), DESIGN_HEIGHT.toFloat()) },
            paint,
        )
    }

    private fun buildStaticBackground(): Bitmap {
        val bitmap = Bitmap.createBitmap(DESIGN_WIDTH, DESIGN_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawBitmap(background, 0f, 0f, bitmapPaint)
        canvas.drawBitmap(kersBackground, 0f, 0f, bitmapPaint)
        canvas.drawBitmap(kersFull, 0f, 0f, bitmapPaint)
        canvas.drawBitmap(kersActive, 0f, 0f, bitmapPaint)
        canvas.drawBitmap(kersOverlay, 0f, 0f, bitmapPaint)
        return bitmap
    }

    private fun drawCenteredText(
        canvas: Canvas,
        text: String,
        centerX: Float,
        centerY: Float,
        size: Float,
    ) {
        textPaint.textSize = size
        textPaint.getFontMetrics(textMetrics)
        canvas.drawText(
            text,
            centerX,
            centerY - (textMetrics.ascent + textMetrics.descent) * 0.5f,
            textPaint,
        )
    }

    private fun blendColor(start: Int, end: Int, progress: Float): Int {
        val inverse = 1f - progress
        return Color.rgb(
            (Color.red(start) * inverse + Color.red(end) * progress).roundToInt(),
            (Color.green(start) * inverse + Color.green(end) * progress).roundToInt(),
            (Color.blue(start) * inverse + Color.blue(end) * progress).roundToInt(),
        )
    }

    private fun isAnimating(): Boolean =
        abs(targetSpeed - animatedSpeed) > 0.1f ||
            abs(targetRpm - animatedRpm) > 1f ||
            abs(targetThrottle - animatedThrottle) > 0.002f ||
            abs(targetBrake - animatedBrake) > 0.002f

    private fun loadBitmap(path: String): Bitmap =
        context.assets.open(path).use(BitmapFactory::decodeStream)
            ?: error("Unable to decode WEC 2016 HUD asset: $path")
}
