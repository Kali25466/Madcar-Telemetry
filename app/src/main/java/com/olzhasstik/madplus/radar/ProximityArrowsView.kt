package com.olzhasstik.madplus.radar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

internal class ProximityArrowsView(context: Context) : View(context) {
    companion object {
        const val DESIGN_WIDTH = 300
        const val DESIGN_HEIGHT = 170
        private const val CENTER_X = 150f
        private const val CENTER_Y = 45f
        private const val ARC_RADIUS = 80f
        private const val MAX_DISTANCE = 35f
        private const val MAX_CONTACT_AGE_MS = 200L
        const val DEFAULT_RED_DISTANCE_METERS = 8f
        const val MIN_RED_DISTANCE_METERS = 2f
        const val MAX_RED_DISTANCE_METERS = 30f
        private const val RED_RELEASE_MARGIN_METERS = 1f
        private const val DETAIL_START_MARGIN_METERS = 10f
        private const val DETAIL_END_MARGIN_METERS = 4f
        private const val ARROW_SIZE = 64f
        /** Anything this close (centre to centre) is contact range: always red, whatever the red-distance setting. */
        private const val CONTACT_RED_METERS = 4.5f
        /** Opacity floor and the distance scale of the exponential fade (closer = more opaque). */
        private const val MIN_DISTANCE_OPACITY = 0.7f
        private const val OPACITY_DECAY_METERS = 25f
        /** Within this distance the arrow is fully opaque; the fade only starts beyond it. */
        private const val FULL_OPACITY_METERS = 10f
        private const val BRIGHTNESS_PASSES = 2
        private const val WHITE = Color.WHITE
        private const val RED = 0xFFFF1837.toInt()
        private const val MOTION_ANGULAR_FREQUENCY = 46f
        private const val ALPHA_SMOOTHING_MS = 60f
        private const val DETAIL_SMOOTHING_MS = 95f
        private const val COLOR_SMOOTHING_MS = 40f
    }

    private val fullArrow = loadBitmap("proximity/full_arrows.png")
    private val lowerArrow = loadBitmap("proximity/lower_arrow.png")
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val whiteFilter = PorterDuffColorFilter(WHITE, android.graphics.PorterDuff.Mode.SRC_IN)
    private val redFilter = PorterDuffColorFilter(RED, android.graphics.PorterDuff.Mode.SRC_IN)
    private val bitmapBounds = RectF()
    private val arrows = LinkedHashMap<Int, ArrowState>()
    private var lastFrameMs = 0L

    fun update(
        frame: RadarTracker.Frame,
        redDistanceMeters: Float = DEFAULT_RED_DISTANCE_METERS,
    ) {
        if (!frame.hasLocal || frame.contacts.isEmpty()) {
            arrows.clear()
            invalidate()
            return
        }
        val redDistance = (if (redDistanceMeters.isFinite()) redDistanceMeters
        else DEFAULT_RED_DISTANCE_METERS).coerceIn(MIN_RED_DISTANCE_METERS, MAX_RED_DISTANCE_METERS)
        val seen = HashSet<Int>()
        for (contact in frame.contacts) {
            if (!contact.right.isFinite() || !contact.forward.isFinite() ||
                contact.alpha <= 0.05f || contact.ageMs > MAX_CONTACT_AGE_MS
            ) continue
            // Only cars behind or alongside are shown; a car ahead never gets an arrow.
            if (contact.forward >= 0f && !contact.alongside) continue
            val distance = hypot(contact.right, contact.forward)
            if (distance > MAX_DISTANCE) continue
            val isRed = contact.alongside || distance <= maxOf(redDistance, CONTACT_RED_METERS)
            val detail = if (contact.alongside) {
                1f
            } else {
                ((redDistance + DETAIL_START_MARGIN_METERS - distance) /
                    (DETAIL_START_MARGIN_METERS - DETAIL_END_MARGIN_METERS)).coerceIn(0f, 1f)
            }
            val distanceOpacity = MIN_DISTANCE_OPACITY +
                (1f - MIN_DISTANCE_OPACITY) *
                exp(-maxOf(0f, distance - FULL_OPACITY_METERS) / OPACITY_DECAY_METERS)
            val targetOpacity = (contact.alpha * distanceOpacity).coerceIn(0f, 1f)
            // Alongside means exactly beside us: pin the arrow to a full 90 degrees on that side.
            val angle = if (contact.alongside) {
                if (contact.right >= 0f) 90f else -90f
            } else {
                Math.toDegrees(
                    atan2(contact.right.toDouble(), -contact.forward.toDouble()),
                ).toFloat().coerceIn(-90f, 90f)
            }
            val state = arrows[contact.playerId]
            if (state == null) {
                arrows[contact.playerId] = ArrowState(
                    targetAngle = angle,
                    angle = angle,
                    targetAlpha = targetOpacity,
                    targetRed = if (isRed) 1f else 0f,
                    redAmount = 0f,
                    targetDetail = detail,
                )
            } else {
                state.targetAngle = angle
                state.targetAlpha = targetOpacity
                val enterRed = maxOf(redDistance, CONTACT_RED_METERS)
                state.redActive = contact.alongside ||
                    (state.redActive && distance <= enterRed + RED_RELEASE_MARGIN_METERS) ||
                    (!state.redActive && distance <= enterRed)
                state.targetRed = if (state.redActive) 1f else 0f
                state.targetDetail = detail
            }
            seen += contact.playerId
        }
        val iterator = arrows.keys.iterator()
        while (iterator.hasNext()) if (iterator.next() !in seen) iterator.remove()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val nowMs = SystemClock.uptimeMillis()
        val elapsedMs = if (lastFrameMs == 0L) 16f
        else (nowMs - lastFrameMs).coerceIn(1L, 50L).toFloat()
        lastFrameMs = nowMs
        val elapsedSeconds = elapsedMs / 1000f
        val alphaWeight = 1f - exp(-elapsedMs / ALPHA_SMOOTHING_MS)
        val detailWeight = 1f - exp(-elapsedMs / DETAIL_SMOOTHING_MS)
        val colorWeight = 1f - exp(-elapsedMs / COLOR_SMOOTHING_MS)
        val scaleX = width / DESIGN_WIDTH.toFloat()
        val scaleY = height / DESIGN_HEIGHT.toFloat()
        canvas.save()
        canvas.scale(scaleX, scaleY)

        val iterator = arrows.entries.iterator()
        while (iterator.hasNext()) {
            val state = iterator.next().value
            state.advanceAngle(elapsedSeconds)
            state.alpha += (state.targetAlpha - state.alpha) * alphaWeight
            state.redAmount += (state.targetRed - state.redAmount) * colorWeight
            state.detailAmount += (state.targetDetail - state.detailAmount) * detailWeight
            if (state.targetAlpha == 0f && state.alpha < 0.01f) {
                iterator.remove()
                continue
            }

            val radians = Math.toRadians(state.angle.toDouble())
            val x = CENTER_X + sin(radians).toFloat() * ARC_RADIUS
            val y = CENTER_Y + cos(radians).toFloat() * ARC_RADIUS
            canvas.save()
            canvas.rotate(-state.angle, x, y)
            state.bounds.set(
                x - ARROW_SIZE / 2f,
                y - ARROW_SIZE / 2f,
                x + ARROW_SIZE / 2f,
                y + ARROW_SIZE / 2f,
            )
            val whiteFullAmount = state.detailAmount * (1f - state.redAmount)
            val redFullAmount = state.detailAmount * state.redAmount
            val lowerAmount = 1f - state.detailAmount
            // Two passes stack the PNG's soft edges so the arrows read brighter on a busy game view.
            repeat(BRIGHTNESS_PASSES) {
                drawTintedArrow(canvas, lowerArrow, whiteFilter, state.alpha * lowerAmount, state.bounds)
                drawTintedArrow(canvas, fullArrow, whiteFilter, state.alpha * whiteFullAmount, state.bounds)
                drawTintedArrow(canvas, fullArrow, redFilter, state.alpha * redFullAmount, state.bounds)
            }
            canvas.restore()
        }
        paint.alpha = 255
        paint.colorFilter = null
        canvas.restore()

        if (arrows.values.any {
                kotlin.math.abs(it.targetAngle - it.angle) > 0.1f ||
                    kotlin.math.abs(it.angularVelocity) > 0.5f ||
                    kotlin.math.abs(it.targetAlpha - it.alpha) > 0.01f ||
                    kotlin.math.abs(it.targetRed - it.redAmount) > 0.01f ||
                    kotlin.math.abs(it.targetDetail - it.detailAmount) > 0.01f
            }
        ) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawTintedArrow(
        canvas: Canvas,
        bitmap: Bitmap,
        colorFilter: PorterDuffColorFilter,
        alpha: Float,
        bounds: RectF,
    ) {
        val opacity = (alpha.coerceIn(0f, 1f) * 255f).roundToInt()
        if (opacity == 0) return
        paint.alpha = opacity
        paint.colorFilter = colorFilter
        val scale = minOf(bounds.width() / bitmap.width, bounds.height() / bitmap.height)
        val halfWidth = bitmap.width * scale * 0.5f
        val halfHeight = bitmap.height * scale * 0.5f
        val centerX = bounds.centerX()
        val centerY = bounds.centerY()
        bitmapBounds.set(
            centerX - halfWidth,
            centerY - halfHeight,
            centerX + halfWidth,
            centerY + halfHeight,
        )
        canvas.drawBitmap(bitmap, null, bitmapBounds, paint)
    }

    private fun loadBitmap(path: String): Bitmap =
        context.assets.open(path).use { BitmapFactory.decodeStream(it) }

    private data class ArrowState(
        var targetAngle: Float,
        var angle: Float,
        var targetAlpha: Float,
        var targetRed: Float,
        var redAmount: Float,
        var targetDetail: Float,
        var detailAmount: Float = 0f,
        var redActive: Boolean = targetRed > 0f,
        var alpha: Float = 0f,
    ) {
        val bounds = RectF()
        var angularVelocity = 0f

        fun advanceAngle(elapsedSeconds: Float) {
            val omega = MOTION_ANGULAR_FREQUENCY
            val displacement = angle - targetAngle
            val adjustment = angularVelocity + omega * displacement
            val decay = exp(-omega * elapsedSeconds)
            val nextDisplacement = (displacement + adjustment * elapsedSeconds) * decay
            angularVelocity = (angularVelocity - omega * adjustment * elapsedSeconds) * decay
            angle = targetAngle + nextDisplacement
        }
    }
}
