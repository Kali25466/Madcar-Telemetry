package com.olzhasstik.madplus.radar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View


internal class RadarView(context: Context) : View(context) {
    companion object { const val DESIGN_SIZE = 240 }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clipCircle = Path().apply {
        addCircle(120f, 126f, 93f, Path.Direction.CW)
    }
    private var frame = RadarTracker.Frame(false, emptyList())
    private var preview = false
    private var lastFrameSignature = Long.MIN_VALUE
    private val alerts = RadarAlerts()
    private var alertState = RadarAlerts.State(
        true,
        Array(4) { RadarAlerts.Level.OFF },
    )
    private val demo = RadarTracker.Frame(true, listOf(
        RadarTracker.Contact(2, -4.5f, 1f, -6f, 1f, true),
        RadarTracker.Contact(3, 5f, 18f, 10f, 1f, false),
    ))

    fun update(
        value: RadarTracker.Frame,
        editMode: Boolean,
        onlyNearby: Boolean = false,
        nearbyRangeMeters: Float = RadarAlerts.DEFAULT_NEARBY_RANGE_METERS,
    ) {
        val nextPreview = editMode && (!value.hasLocal || value.contacts.isEmpty())
        val signature = frameSignature(value, nextPreview, editMode, onlyNearby, nearbyRangeMeters)
        if (signature == lastFrameSignature) return
        frame = value
        preview = nextPreview
        alertState = alerts.update(
            if (preview) demo else frame,
            onlyNearby,
            editMode,
            nearbyRangeMeters,
        )
        lastFrameSignature = signature
        invalidate()
    }

    private fun frameSignature(
        value: RadarTracker.Frame,
        nextPreview: Boolean,
        editMode: Boolean,
        onlyNearby: Boolean,
        nearbyRangeMeters: Float,
    ): Long {
        var signature = 31L * value.hasLocal.hashCode() + nextPreview.hashCode()
        signature = 31L * signature + editMode.hashCode()
        signature = 31L * signature + onlyNearby.hashCode()
        signature = 31L * signature + nearbyRangeMeters.toBits()
        for (contact in value.contacts) {
            signature = 31L * signature + contact.playerId
            signature = 31L * signature + contact.right.toBits()
            signature = 31L * signature + contact.forward.toBits()
            signature = 31L * signature + contact.headingDeg.toBits()
            signature = 31L * signature + contact.alpha.toBits()
            signature = 31L * signature + contact.alongside.hashCode()
        }
        return 31L * signature + value.contacts.size
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!alertState.visible) return
        canvas.save()
        canvas.scale(width / 240f, height / 240f)
        val shown = if (preview) demo else frame
        val cx = 120f
        val cy = 126f
        val radius = 96f
        paint.style = Paint.Style.FILL
        paint.color = 0xFFFFFFFF.toInt()
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 12f
        paint.isFakeBoldText = true
        canvas.drawText(if (preview) "RADAR Â· PREVIEW" else "RADAR", cx, 20f, paint)
        paint.isFakeBoldText = false
        drawGrid(canvas, cx, cy, radius, 0xB8000000.toInt(), 5f)
        drawGrid(canvas, cx, cy, radius, 0xF2FFFFFF.toInt(), 2.5f)
        
        for (direction in 0..3) {
            val level = alertState.lights[direction]
            if (level == RadarAlerts.Level.OFF) continue
            paint.color = if (level == RadarAlerts.Level.RED) 0xFFFF424D.toInt() else 0xFFFFCD57.toInt()
            paint.strokeWidth = 7f
            canvas.drawArc(cx - radius, cy - radius, cx + radius, cy + radius,
                -125f + direction * 90f, 70f, false, paint)
        }
        canvas.save()
        canvas.clipPath(clipCircle)
        val pixelsPerUnit = (radius - 10f) / RadarTracker.RANGE
        for (car in shown.contacts) {
            drawCar(canvas, cx + car.right * pixelsPerUnit, cy - car.forward * pixelsPerUnit,
                car.headingDeg, if (car.alongside) 0xFFFFAD42.toInt() else 0xFFFFFFFF.toInt(), car.alpha)
        }
        drawCar(canvas, cx, cy, 0f, if (shown.hasLocal) 0xFF38E5B0.toInt() else 0xFF647480.toInt(), 1f)
        canvas.restore()
        paint.style = Paint.Style.FILL
        paint.color = if (shown.hasLocal) 0xFF38E5B0.toInt() else 0xFF647480.toInt()
        canvas.drawCircle(221f, 16f, 3f, paint)
        canvas.restore()
    }

    private fun drawGrid(canvas: Canvas, cx: Float, cy: Float, radius: Float, color: Int, width: Float) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = width
        paint.color = color
        paint.alpha = 255
        canvas.drawCircle(cx, cy, radius, paint)
        canvas.drawCircle(cx, cy, radius / 2f, paint)
        canvas.drawLine(cx - radius, cy, cx + radius, cy, paint)
        canvas.drawLine(cx, cy - radius, cx, cy + radius, paint)
    }

    private fun drawCar(canvas: Canvas, x: Float, y: Float, angle: Float, color: Int, alpha: Float) {
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(angle)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = 0xE6000000.toInt()
        paint.alpha = (alpha * 230).toInt().coerceIn(0, 255)
        canvas.drawRoundRect(-5f, -9f, 5f, 9f, 2.5f, 2.5f, paint)
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.alpha = (alpha * 255).toInt().coerceIn(0, 255)
        canvas.drawRoundRect(-5f, -9f, 5f, 9f, 2.5f, 2.5f, paint)
        paint.color = 0xFF101820.toInt()
        paint.alpha = (alpha * 220).toInt().coerceIn(0, 255)
        canvas.drawRect(-3f, -5f, 3f, -2f, paint)
        paint.alpha = 255
        canvas.restore()
    }
}
