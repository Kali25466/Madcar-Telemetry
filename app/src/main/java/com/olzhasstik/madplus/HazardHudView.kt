package com.olzhasstik.madplus

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Color
import android.graphics.Typeface
import android.view.View
import java.io.IOException
import kotlin.math.roundToInt
import com.olzhasstik.madplus.account.FlagHudAsset
import com.olzhasstik.madplus.account.FlagState
import com.olzhasstik.madplus.account.asset
import com.olzhasstik.madplus.account.loadBitmap

internal class HazardHudView(context: Context) : View(context) {
    companion object {
        
        
        const val DESIGN_WIDTH = 742
        const val DESIGN_HEIGHT = 126
    }

    private val paint = Paint(
        Paint.ANTI_ALIAS_FLAG or
            Paint.FILTER_BITMAP_FLAG or
            Paint.DITHER_FLAG,
    ).apply {
        isFilterBitmap = true
        isDither = true
    }
    private val source = Rect()
    private val destination = Rect()
    private val bitmaps = HashMap<FlagHudAsset, Bitmap>()
    private var asset = FlagHudAsset.NONE

    init {
        isClickable = false
        FlagHudAsset.entries.filter { it.fileName != null }.forEach { asset ->
            load(asset)?.let { bitmaps[asset] = it }
        }
    }

    fun setState(next: FlagState) = setAsset(next.asset())

    fun setAsset(next: FlagHudAsset) {
        if (asset == next && alpha >= 0.999f && translationY == 0f) return
        asset = next
        visibility = VISIBLE
        animateIn()
        invalidate()
    }

    fun animateOut(onComplete: () -> Unit) {
        animate().cancel()
        animate()
            .alpha(0f)
            .translationY(-8f)
            .setDuration(160L)
            .withEndAction(onComplete)
            .start()
    }

    private fun animateIn() {
        animate().cancel()
        alpha = 0f
        translationY = -8f
        animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(180L)
            .start()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bitmap = bitmaps[asset]
        if (bitmap == null) {
            drawFallback(canvas)
            return
        }
        val scale = minOf(
            width / bitmap.width.toFloat(),
            height / bitmap.height.toFloat(),
        )
        val w = (bitmap.width * scale).roundToInt()
        val h = (bitmap.height * scale).roundToInt()
        val left = (width - w) / 2
        val top = (height - h) / 2
        source.set(0, 0, bitmap.width, bitmap.height)
        destination.set(left, top, left + w, top + h)
        canvas.drawBitmap(bitmap, source, destination, paint)
    }

    private fun drawFallback(canvas: Canvas) {
        val (background, label) = when (asset) {
            FlagHudAsset.DEPLOYED -> Color.rgb(180, 70, 0) to "SAFETY CAR DEPLOYED"
            FlagHudAsset.ENDING -> Color.rgb(220, 120, 0) to "SAFETY CAR ENDING"
            FlagHudAsset.CONTROL -> Color.rgb(220, 170, 0) to "PREPARE TO RESUME RACING"
            FlagHudAsset.FORMATION_LAP -> Color.rgb(180, 70, 0) to "FORMATION LAP"
            FlagHudAsset.VSC_DEPLOYED -> Color.rgb(180, 70, 0) to "VSC DEPLOYED"
            FlagHudAsset.VSC_ENDING -> Color.rgb(220, 120, 0) to "VSC ENDING"
            FlagHudAsset.RETURN_TO_RACING_SPEED -> Color.rgb(220, 170, 0) to "RETURN TO RACING SPEED"
            FlagHudAsset.GREEN -> Color.rgb(20, 130, 50) to "GREEN FLAG"
            FlagHudAsset.RED -> Color.rgb(170, 20, 20) to "RED FLAG"
            FlagHudAsset.NONE -> Color.TRANSPARENT to ""
        }
        paint.color = background
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 12f, 12f, paint)
        paint.color = Color.WHITE
        paint.textSize = height * 0.32f
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText(label, width / 2f, height * 0.63f, paint)
    }

    private fun load(asset: FlagHudAsset): Bitmap? =
        try {
            asset.loadBitmap(context)
        } catch (_: IOException) {
            null
        }
}
