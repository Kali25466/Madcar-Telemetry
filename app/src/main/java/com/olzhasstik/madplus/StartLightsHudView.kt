package com.olzhasstik.madplus

import android.animation.ValueAnimator
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.View
import com.olzhasstik.madplus.account.StartLightsCue
import java.io.IOException
import kotlin.math.roundToInt

internal class StartLightsHudView(context: Context) : View(context) {
    companion object {
        const val DESIGN_WIDTH = 742
        const val DESIGN_HEIGHT = 180
        private const val LIGHT_CHANGE_MS = 140L
        private const val ENTRANCE_MS = 180L
        private const val EXIT_MS = 180L
    }

    private val bitmaps = StartLightsCue.entries
        .filter { it.fileName != null }
        .associateWith(::loadBitmap)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        isFilterBitmap = true
    }
    private val source = Rect()
    private val destination = Rect()
    private var previousCue: StartLightsCue? = null
    private var currentCue: StartLightsCue? = null
    private var transitionProgress = 1f
    private var transitionAnimator: ValueAnimator? = null

    init {
        isClickable = false
        alpha = 0f
        translationY = -12f
    }

    fun showLights(cue: StartLightsCue) {
        require(cue.fileName != null) { "A visible start-light cue is required" }
        animate().cancel()
        visibility = VISIBLE
        if (alpha < 0.999f) {
            animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(ENTRANCE_MS)
                .start()
        }
        if (currentCue == cue) return

        transitionAnimator?.cancel()
        previousCue = currentCue
        currentCue = cue
        if (previousCue == null) {
            transitionProgress = 1f
            invalidate()
            return
        }

        transitionAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = LIGHT_CHANGE_MS
            addUpdateListener {
                transitionProgress = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    previousCue = null
                    transitionProgress = 1f
                    invalidate()
                }
            })
            start()
        }
    }

    fun animateOut(onComplete: () -> Unit) {
        transitionAnimator?.cancel()
        transitionAnimator = null
        previousCue = null
        transitionProgress = 1f
        animate().cancel()
        animate()
            .alpha(0f)
            .translationY(-12f)
            .setDuration(EXIT_MS)
            .withEndAction(onComplete)
            .start()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val previous = previousCue
        val current = currentCue
        if (previous != null && transitionProgress < 1f) {
            drawCue(canvas, previous, ((1f - transitionProgress) * 255f).roundToInt())
        }
        if (current != null) {
            drawCue(
                canvas,
                current,
                if (previous == null) 255 else (transitionProgress * 255f).roundToInt(),
            )
        }
    }

    private fun drawCue(canvas: Canvas, cue: StartLightsCue, opacity: Int) {
        val bitmap = bitmaps[cue] ?: return
        val scale = minOf(
            width / bitmap.width.toFloat(),
            height / bitmap.height.toFloat(),
        )
        val drawWidth = (bitmap.width * scale).roundToInt()
        val drawHeight = (bitmap.height * scale).roundToInt()
        val left = (width - drawWidth) / 2
        val top = (height - drawHeight) / 2
        source.set(0, 0, bitmap.width, bitmap.height)
        destination.set(left, top, left + drawWidth, top + drawHeight)
        paint.alpha = opacity.coerceIn(0, 255)
        canvas.drawBitmap(bitmap, source, destination, paint)
        paint.alpha = 255
    }

    private fun loadBitmap(cue: StartLightsCue): Bitmap {
        val name = checkNotNull(cue.fileName)
        return context.assets.open("start_lights/$name").use { stream ->
            BitmapFactory.decodeStream(
                stream,
                null,
                BitmapFactory.Options().apply {
                    inScaled = false
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                },
            ) ?: throw IOException("Unable to decode start-light asset: $name")
        }
    }
}
