package com.olzhasstik.madplus.laptimer

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import com.olzhasstik.madplus.hub.telemetry.LapTracker
import java.util.Locale

internal class CmrtDeltaView(context: Context) : View(context) {
    companion object {
        const val DESIGN_WIDTH = 602
        const val DESIGN_HEIGHT = 168
        private const val MUTED = 0xFF94A6B4.toInt()
        private const val GREEN = 0xFF00F477.toInt()
        private const val RED = 0xFFFF3F56.toInt()
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val numberFont = Typeface.createFromAsset(
        context.assets,
        "fonts/Archivo-SemiExpanded-Black.ttf",
    )
    private val backgroundShader = LinearGradient(
        0f, 8f, 0f, 158f,
        intArrayOf(0xFF1A1B1C.toInt(), 0xFF111213.toInt(), 0xFF171819.toInt()),
        floatArrayOf(0f, 0.55f, 1f),
        Shader.TileMode.CLAMP,
    )
    private val greenTextShader = LinearGradient(
        0f, 36f, 0f, 125f,
        0xFF00FF78.toInt(),
        0xFF00E867.toInt(),
        Shader.TileMode.CLAMP,
    )
    private var shownText = "—.--"
    private var shownColor = MUTED
    private var shownValue: Float? = null
    private var delta: Float? = null
    private var fresh = false
    private var preview = false

    init {
        
        
        
        
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    fun update(snapshot: LapTracker.TimingSnapshot, receiving: Boolean, editing: Boolean) {
        val nextDelta = snapshot.deltaSeconds
        val nextPreview = editing && snapshot.trackId == null
        if (delta == nextDelta && fresh == receiving && preview == nextPreview) return
        delta = nextDelta
        fresh = receiving
        preview = nextPreview
        shownValue = nextDelta?.takeIf { (receiving || nextPreview) && it.isFinite() }
        shownText = shownValue?.let { String.format(Locale.US, "%+.2f", it) } ?: "—.--"
        shownColor = when {
            shownValue == null -> MUTED
            shownValue!! <= 0f -> GREEN
            else -> RED
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.save()
        canvas.scale(width / DESIGN_WIDTH.toFloat(), height / DESIGN_HEIGHT.toFloat())

        paint.shader = backgroundShader
        paint.setShadowLayer(5f, 0f, 3f, 0xB0000000.toInt())
        canvas.drawRoundRect(24f, 8f, 590f, 158f, 75f, 75f, paint)
        paint.clearShadowLayer()
        paint.shader = null
        paint.color = 0xFF080909.toInt()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.5f
        canvas.drawRoundRect(24f, 8f, 590f, 158f, 75f, 75f, paint)
        paint.style = Paint.Style.FILL

        paint.color = shownColor
        paint.typeface = numberFont
        paint.textSize = 112f
        paint.textAlign = Paint.Align.CENTER
        val metrics = paint.fontMetrics
        val baseline = 83f - (metrics.ascent + metrics.descent) / 2f
        if (shownValue != null && shownValue!! <= 0f) {
            paint.shader = greenTextShader
        }
        canvas.drawText(shownText, DESIGN_WIDTH / 2f, baseline, paint)
        paint.shader = null
        canvas.restore()
    }
}
