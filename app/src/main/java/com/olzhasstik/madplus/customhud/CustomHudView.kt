package com.olzhasstik.madplus.customhud

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.util.Log
import android.view.View
import com.olzhasstik.madplus.account.FlagHudAsset
import com.olzhasstik.madplus.account.FlagState
import com.olzhasstik.madplus.account.loadBitmap
import com.olzhasstik.madplus.customhud.script.HudScriptEngine
import com.olzhasstik.madplus.account.asset
import com.olzhasstik.madplus.hub.telemetry.LapTracker
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/**
 * Draws a user-built layout: a canvas with an ordered list of blocks, each one bound to live
 * telemetry. One failing block never takes the overlay down, it is simply skipped.
 *
 * Every block is drawn in its own local space (origin at its centre) after rotation and skew are
 * applied, so every shape, meter and text supports both.
 */
internal class CustomHudView(context: Context, initial: HudLayout) : View(context) {

    /** Live values the blocks read. The service (or the editor preview) fills one instance. */
    class Frame {
        var speed = 0f
        var gear = 0
        var rpm = 0
        var redline = 8000
        var throttle = 0f
        var brake = 0f
        var steeringDeg = 0f
        var lapCurrent: Float? = null
        var lapLast: Float? = null
        var lapBest: Float? = null
        var delta: Float? = null
        var lapFresh = true
        var flag: FlagState = FlagState.NONE
        var sectors: List<LapTracker.Sector> = emptyList()
    }

    private companion object {
        const val TAG = "CustomHudView"
        const val SCRIPT_STEP_MS = 25L
        const val MUTED = 0xFF94A6B4L
        const val GREEN = 0xFF00F477L
        const val PURPLE = 0xFFD96BFFL
        const val YELLOW = 0xFFFFE400L
    }

    var layout: HudLayout = initial
        private set

    private var frame = Frame()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val pathA = Path()
    private val pathB = Path()
    private val fonts = HashMap<String, Typeface>()
    private val bitmaps = HashMap<String, Bitmap?>()
    private val flagBitmaps = HashMap<FlagHudAsset, Bitmap?>()
    private var smooth = FloatArray(initial.blocks.size)
    private var lastDrawMs = 0L
    private var lapBase: Float? = null
    private var lapAnchorMs = 0L
    private var animating = false
    private var lastScriptMs = 0L
    private var engine: HudScriptEngine? = null

    /** Why the block script stopped, or null while it runs fine. */
    val scriptError: String? get() = engine?.error

    init {
        isClickable = false
        engine = makeEngine(initial)
    }

    private fun makeEngine(l: HudLayout): HudScriptEngine? =
        if (l.program.isEmpty()) null else HudScriptEngine(l)

    fun setLayout(next: HudLayout) {
        if (next === layout) return
        layout = next
        engine = makeEngine(next)
        if (smooth.size != next.blocks.size) smooth = FloatArray(next.blocks.size)
        invalidate()
    }

    fun update(next: Frame) {
        frame = next
        // The script steps once per telemetry update, at most ~40 times a second, never once per
        // drawn frame: counters and timers then behave the same on a slow and a fast phone, and the
        // view no longer redraws in a tight loop just because a script exists.
        val script = engine
        if (script != null) {
            val now = SystemClock.uptimeMillis()
            if (now - lastScriptMs >= SCRIPT_STEP_MS) {
                lastScriptMs = now
                script.run(next)
            }
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        val l = layout
        val now = SystemClock.uptimeMillis()
        val dt = if (lastDrawMs == 0L) 0f else ((now - lastDrawMs) / 1000f).coerceIn(0f, 0.05f)
        lastDrawMs = now
        animating = false

        val scale = min(width / l.canvasW, height / l.canvasH)
        canvas.save()
        canvas.scale(scale, scale)
        try {
            drawCanvasBackground(canvas, l)
        } catch (error: Exception) {
            Log.w(TAG, "background failed: ${error.message}")
        }

        val script = engine
        for (index in l.blocks.indices) {
            val saved = l.blocks[index]
            if (script != null && !script.isVisible(saved)) continue
            val block = script?.effective(saved) ?: saved
            canvas.save()
            try {
                drawBlock(canvas, block, index, dt, now)
            } catch (error: Exception) {
                Log.w(TAG, "block ${block.type} failed: ${error.message}")
            } finally {
                canvas.restore()
            }
        }
        canvas.restore()
        if (animating) postInvalidateOnAnimation()
    }

    private fun drawCanvasBackground(canvas: Canvas, l: HudLayout) {
        if (Color.alpha(l.bgColor) > 0) {
            paint.style = Paint.Style.FILL
            paint.color = withOpacity(l.bgColor, l.bgOpacity)
            canvas.drawRect(0f, 0f, l.canvasW, l.canvasH, paint)
        }
        val bitmap = bitmapFor(l.bgImageRef) ?: return
        rect.set(0f, 0f, l.canvasW, l.canvasH)
        paint.alpha = (l.bgOpacity.coerceIn(0f, 1f) * 255f).roundToInt()
        canvas.drawBitmap(bitmap, null, rect, paint)
        paint.alpha = 255
    }

    private fun drawBlock(canvas: Canvas, b: HudBlock, index: Int, dt: Float, now: Long) {
        val f = frame
        // Local space: origin at the block centre, then rotate and skew around it.
        canvas.translate(b.x + b.w / 2f, b.y + b.h / 2f)
        if (b.rotation != 0f) canvas.rotate(b.rotation)
        if (b.skew != 0f) canvas.skew(tan(Math.toRadians(b.skew.toDouble())).toFloat(), 0f)
        val hw = b.w / 2f
        val hh = b.h / 2f

        when (b.type) {
            BlockType.PANEL -> fillShape(canvas, b, -hw, -hh, hw, hh, withOpacity(b.color, b.opacity))
            BlockType.SHIFT_LIGHT -> drawShiftLight(canvas, b, index, dt, now)
            BlockType.BAR -> {
                val value = ease(index, sourceFraction(b), b.fillSpeed, dt)
                drawBar(canvas, b, value)
            }
            BlockType.DIAL -> drawDial(canvas, b)
            BlockType.NEEDLE -> {
                val value = ease(index, sourceFraction(b), b.fillSpeed, dt)
                drawNeedle(canvas, b, value)
            }
            BlockType.SPEED ->
                drawText(canvas, b, f.speed.roundToInt().coerceAtLeast(0).toString(), b.color, Paint.Align.CENTER)
            BlockType.GEAR -> {
                val text = when {
                    f.gear < 0 -> "R"
                    f.gear == 0 -> "N"
                    else -> f.gear.toString()
                }
                drawText(canvas, b, text, b.color, Paint.Align.CENTER)
            }
            BlockType.STEERING -> drawSteering(canvas, b)
            BlockType.LAP_TIME -> drawLapTime(canvas, b, now)
            BlockType.DELTA -> {
                val d = f.delta?.takeIf { it.isFinite() }
                val text = d?.let { String.format(Locale.US, "%+.2f", it) } ?: "—.--"
                val color = when {
                    d == null -> MUTED.toInt()
                    d <= 0f -> b.color
                    else -> b.colorHigh
                }
                drawText(canvas, b, text, color, Paint.Align.CENTER)
            }
            BlockType.SECTOR -> drawSector(canvas, b)
            BlockType.FLAG -> drawFlag(canvas, b)
            BlockType.TEXT -> {
                val align = when (b.mode) {
                    0 -> Paint.Align.LEFT
                    2 -> Paint.Align.RIGHT
                    else -> Paint.Align.CENTER
                }
                drawText(canvas, b, b.text, b.color, align)
            }
            BlockType.IMAGE -> {
                val bitmap = bitmapFor(b.imageRef) ?: return
                rect.set(-hw, -hh, hw, hh)
                shapePath(b.shape, -hw, -hh, hw, hh, b.cornerRadius, pathA)
                canvas.clipPath(pathA)
                paint.alpha = (b.opacity.coerceIn(0f, 1f) * 255f).roundToInt()
                canvas.drawBitmap(bitmap, null, rect, paint)
                paint.alpha = 255
            }
        }
    }

    /** 0..1 position of the value a block follows. */
    private fun sourceFraction(b: HudBlock): Float {
        val f = frame
        val value = when (b.source) {
            DataSource.RPM -> {
                val top = if (b.maxValue > 0f) b.maxValue * 1000f else f.redline.toFloat()
                if (top > 0f) f.rpm / top else 0f
            }
            DataSource.SPEED -> f.speed / (if (b.maxValue > 0f) b.maxValue else 300f)
            DataSource.THROTTLE -> f.throttle
            DataSource.BRAKE -> f.brake
        }
        return if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
    }

    // ---- shapes ---------------------------------------------------------------------------

    private fun fillShape(canvas: Canvas, b: HudBlock, l: Float, t: Float, r: Float, bm: Float, color: Int) {
        shapePath(b.shape, l, t, r, bm, b.cornerRadius, pathA)
        paint.style = Paint.Style.FILL
        paint.color = color
        canvas.drawPath(pathA, paint)
    }

    private fun shapePath(shape: BlockShape, l: Float, t: Float, r: Float, bm: Float, corner: Float, out: Path) {
        out.reset()
        val w = r - l
        val h = bm - t
        val cx = (l + r) / 2f
        val cy = (t + bm) / 2f
        when (shape) {
            BlockShape.RECT -> out.addRect(l, t, r, bm, Path.Direction.CW)
            BlockShape.ROUND -> {
                val radius = corner.coerceIn(0f, min(w, h) / 2f)
                out.addRoundRect(l, t, r, bm, radius, radius, Path.Direction.CW)
            }
            BlockShape.CIRCLE -> out.addOval(l, t, r, bm, Path.Direction.CW)
            BlockShape.TRIANGLE -> polygon(out, cx, t, r, bm, l, bm)
            BlockShape.DIAMOND -> polygon(out, cx, t, r, cy, cx, bm, l, cy)
            BlockShape.PENTAGON -> regular(out, cx, cy, w / 2f, h / 2f, 5, -90f)
            BlockShape.HEXAGON -> regular(out, cx, cy, w / 2f, h / 2f, 6, 0f)
            BlockShape.OCTAGON -> regular(out, cx, cy, w / 2f, h / 2f, 8, 22.5f)
            BlockShape.TRAPEZOID -> {
                val inset = w * 0.2f
                polygon(out, l + inset, t, r - inset, t, r, bm, l, bm)
            }
            BlockShape.CHEVRON -> {
                val notch = min(w * 0.35f, h * 0.5f)
                polygon(out, l, t, r - notch, t, r, cy, r - notch, bm, l, bm, l + notch, cy)
            }
            BlockShape.STAR -> {
                out.moveTo(cx, t)
                for (i in 1 until 10) {
                    val angle = Math.toRadians(-90.0 + i * 36.0)
                    val scale = if (i % 2 == 0) 1f else 0.42f
                    out.lineTo(cx + (w / 2f) * scale * cos(angle).toFloat(), cy + (h / 2f) * scale * sin(angle).toFloat())
                }
                out.close()
            }
        }
    }

    private fun polygon(out: Path, vararg points: Float) {
        out.moveTo(points[0], points[1])
        var i = 2
        while (i + 1 < points.size) {
            out.lineTo(points[i], points[i + 1])
            i += 2
        }
        out.close()
    }

    private fun regular(out: Path, cx: Float, cy: Float, rx: Float, ry: Float, sides: Int, startDeg: Float) {
        for (i in 0 until sides) {
            val angle = Math.toRadians((startDeg + i * 360.0 / sides))
            val px = cx + rx * cos(angle).toFloat()
            val py = cy + ry * sin(angle).toFloat()
            if (i == 0) out.moveTo(px, py) else out.lineTo(px, py)
        }
        out.close()
    }

    // ---- blocks ---------------------------------------------------------------------------

    private fun drawShiftLight(canvas: Canvas, b: HudBlock, index: Int, dt: Float, now: Long) {
        val f = frame
        val target = if (f.redline > 0) (f.rpm.toFloat() / f.redline).coerceIn(0f, 1f) else 0f
        val ratio = ease(index, target, b.fillSpeed, dt)
        val intensity = if (b.fade <= 0.001f) {
            if (ratio >= b.threshold) 1f else 0f
        } else {
            ((ratio - (b.threshold - b.fade)) / b.fade).coerceIn(0f, 1f)
        }
        val limiter = b.flash && ratio >= 0.985f
        if (limiter) animating = true
        val lit = if (limiter && (now / 90L) % 2L == 0L) 0f else intensity
        val color = blend(b.bgColor, b.color, lit)
        fillShape(canvas, b, -b.w / 2f, -b.h / 2f, b.w / 2f, b.h / 2f, withOpacity(color, b.opacity))
    }

    /**
     * A meter bar bent into a ring segment, like the edge of a round gauge. It lives in the circle
     * that fits the block (the smaller of w and h), from [HudBlock.angleStart] over
     * [HudBlock.angleSweep] degrees, as thick as [HudBlock.thickness] of that circle.
     */
    private fun drawArcBar(canvas: Canvas, b: HudBlock, fraction: Float) {
        val size = min(b.w, b.h)
        val stroke = (size * b.thickness).coerceIn(2f, size / 2f)
        val radius = size / 2f - stroke / 2f
        val fillColor = if (b.ramp) ramp(b, fraction) else b.color
        val reverse = b.direction == 1 || b.direction == 3
        rect.set(-radius, -radius, radius, radius)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        val round = b.shape == BlockShape.ROUND && b.segments < 2
        paint.strokeCap = if (round) Paint.Cap.ROUND else Paint.Cap.BUTT

        paint.color = withOpacity(b.bgColor, b.opacity)
        canvas.drawArc(rect, b.angleStart, b.angleSweep, false, paint)
        if (fraction > 0.001f) {
            if (b.segments > 1) {
                val n = b.segments.coerceIn(2, 40)
                val gap = min(4f, b.angleSweep / n * 0.25f)
                val cell = (b.angleSweep - gap * (n - 1)) / n
                for (i in 0 until n) {
                    val progress = (fraction * n - i).coerceIn(0f, 1f)
                    val offset = i * (cell + gap)
                    val start = if (reverse) b.angleStart + b.angleSweep - offset - cell else b.angleStart + offset
                    paint.color = withOpacity(blend(b.bgColor, fillColor, progress), b.opacity)
                    canvas.drawArc(rect, start, cell, false, paint)
                }
            } else {
                val sweep = b.angleSweep * fraction.coerceAtMost(1f)
                val start = if (reverse) b.angleStart + b.angleSweep - sweep else b.angleStart
                paint.color = withOpacity(fillColor, b.opacity)
                canvas.drawArc(rect, start, sweep, false, paint)
            }
        }
        paint.strokeCap = Paint.Cap.BUTT
    }

    private fun drawBar(canvas: Canvas, b: HudBlock, fraction: Float) {
        if (b.mode == 1) {
            drawArcBar(canvas, b, fraction)
            return
        }
        val hw = b.w / 2f
        val hh = b.h / 2f
        val fillColor = if (b.ramp) ramp(b, fraction) else b.color
        if (b.segments > 1) {
            drawSegmentedBar(canvas, b, fraction, fillColor)
            return
        }
        // Track, then the filled part cut out of the same shape.
        fillShape(canvas, b, -hw, -hh, hw, hh, withOpacity(b.bgColor, b.opacity))
        if (fraction <= 0.001f) return
        shapePath(b.shape, -hw, -hh, hw, hh, b.cornerRadius, pathA)
        if (fraction < 0.999f) {
            when (b.direction) {
                1 -> rect.set(hw - b.w * fraction, -hh, hw, hh)
                2 -> rect.set(-hw, hh - b.h * fraction, hw, hh)
                3 -> rect.set(-hw, -hh, hw, -hh + b.h * fraction)
                else -> rect.set(-hw, -hh, -hw + b.w * fraction, hh)
            }
            pathB.reset()
            pathB.addRect(rect, Path.Direction.CW)
            if (!pathA.op(pathB, Path.Op.INTERSECT)) return
        }
        paint.style = Paint.Style.FILL
        paint.color = withOpacity(fillColor, b.opacity)
        canvas.drawPath(pathA, paint)
    }

    private fun drawSegmentedBar(canvas: Canvas, b: HudBlock, fraction: Float, fillColor: Int) {
        val n = b.segments.coerceIn(2, 40)
        val hw = b.w / 2f
        val hh = b.h / 2f
        val horizontal = b.direction == 0 || b.direction == 1
        val span = if (horizontal) b.w else b.h
        val gap = min(6f, span / n * 0.25f)
        val cell = (span - gap * (n - 1)) / n
        paint.style = Paint.Style.FILL
        for (i in 0 until n) {
            val progress = (fraction * n - i).coerceIn(0f, 1f)
            val offset = i * (cell + gap)
            when (b.direction) {
                1 -> rect.set(hw - offset - cell, -hh, hw - offset, hh)
                2 -> rect.set(-hw, hh - offset - cell, hw, hh - offset)
                3 -> rect.set(-hw, -hh + offset, hw, -hh + offset + cell)
                else -> rect.set(-hw + offset, -hh, -hw + offset + cell, hh)
            }
            shapePath(b.shape, rect.left, rect.top, rect.right, rect.bottom, b.cornerRadius, pathA)
            paint.color = withOpacity(blend(b.bgColor, fillColor, progress), b.opacity)
            canvas.drawPath(pathA, paint)
        }
    }

    private fun drawDial(canvas: Canvas, b: HudBlock) {
        val f = frame
        val size = min(b.w, b.h)
        val outer = size / 2f - size * 0.03f
        val stroke = (size * b.thickness).coerceAtLeast(1.5f)
        val major = outer * 0.12f
        val minor = major * 0.55f
        val n = b.ticks.coerceIn(2, 24)
        val sweep = b.angleSweep
        val hasZone = b.source == DataSource.RPM && b.threshold > 0.01f && b.threshold < 0.99f
        val divisions = (n - 1) * (b.minorTicks + 1)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        paint.strokeCap = Paint.Cap.BUTT

        if (b.mode == 2) {
            rect.set(-outer, -outer, outer, outer)
            paint.color = withOpacity(b.color, b.opacity * 0.5f)
            canvas.drawArc(rect, b.angleStart, sweep, false, paint)
        }
        if (hasZone) {
            val half = outer - stroke * 1.5f
            rect.set(-half, -half, half, half)
            paint.strokeWidth = stroke * 2.5f
            paint.color = withOpacity(b.colorHigh, b.opacity)
            canvas.drawArc(rect, b.angleStart + sweep * b.threshold, sweep * (1f - b.threshold), false, paint)
            paint.strokeWidth = stroke
        }

        for (i in 0..divisions) {
            val fraction = i / divisions.toFloat()
            val isMajor = i % (b.minorTicks + 1) == 0
            val length = if (isMajor) major else minor
            val angle = Math.toRadians((b.angleStart + sweep * fraction).toDouble())
            val inner = outer - length
            val red = hasZone && fraction >= b.threshold
            paint.color = withOpacity(if (red) b.colorHigh else b.color, b.opacity)
            canvas.drawLine(
                (cos(angle) * inner).toFloat(), (sin(angle) * inner).toFloat(),
                (cos(angle) * outer).toFloat(), (sin(angle) * outer).toFloat(),
                paint,
            )
        }

        if (b.mode == 1) return
        val scaleMax = when (b.source) {
            DataSource.RPM -> if (b.maxValue > 0f) b.maxValue else (f.redline / 1000f)
            DataSource.SPEED -> if (b.maxValue > 0f) b.maxValue else 300f
            else -> 100f
        }
        paint.style = Paint.Style.FILL
        paint.typeface = fontFor(b.fontRef)
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = if (b.fontSize > 0f) b.fontSize else outer * 0.15f
        val metrics = paint.fontMetrics
        val labelRadius = outer - major - paint.textSize * 0.85f
        for (i in 0 until n) {
            val fraction = i / (n - 1).toFloat()
            val angle = Math.toRadians((b.angleStart + sweep * fraction).toDouble())
            val value = scaleMax * fraction
            val label = if (scaleMax >= 20f || value % 1f == 0f) value.roundToInt().toString()
            else String.format(Locale.US, "%.1f", value)
            val red = hasZone && fraction >= b.threshold
            paint.color = withOpacity(if (red) b.colorHigh else b.color, b.opacity)
            canvas.drawText(
                label,
                (cos(angle) * labelRadius).toFloat(),
                (sin(angle) * labelRadius).toFloat() - (metrics.ascent + metrics.descent) / 2f,
                paint,
            )
        }
        paint.textAlign = Paint.Align.LEFT
    }

    private fun drawNeedle(canvas: Canvas, b: HudBlock, fraction: Float) {
        val size = min(b.w, b.h)
        val radius = size / 2f * 0.95f
        val width = (size * b.thickness).coerceAtLeast(1.5f)
        val tail = radius * 0.16f
        canvas.rotate(b.angleStart + b.angleSweep * fraction)
        paint.color = withOpacity(b.color, b.opacity)
        when (b.mode) {
            0 -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = width
                paint.strokeCap = Paint.Cap.ROUND
                canvas.drawLine(-tail, 0f, radius, 0f, paint)
                paint.strokeCap = Paint.Cap.BUTT
            }
            1 -> {
                pathA.reset()
                pathA.moveTo(-tail, -width * 1.6f)
                pathA.lineTo(radius, 0f)
                pathA.lineTo(-tail, width * 1.6f)
                pathA.close()
                paint.style = Paint.Style.FILL
                canvas.drawPath(pathA, paint)
            }
            else -> {
                val head = radius * 0.22f
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = width
                canvas.drawLine(-tail, 0f, radius - head, 0f, paint)
                pathA.reset()
                pathA.moveTo(radius - head, -width * 2.4f)
                pathA.lineTo(radius, 0f)
                pathA.lineTo(radius - head, width * 2.4f)
                pathA.close()
                paint.style = Paint.Style.FILL
                canvas.drawPath(pathA, paint)
            }
        }
        // Hub
        paint.style = Paint.Style.FILL
        paint.color = withOpacity(b.colorMid, b.opacity)
        canvas.drawCircle(0f, 0f, width * 2.2f, paint)
        paint.style = Paint.Style.FILL
    }

    private fun drawSector(canvas: Canvas, b: HudBlock) {
        val hw = b.w / 2f
        val hh = b.h / 2f
        val sector = frame.sectors.getOrNull(b.mode.coerceIn(0, 2))
        val progress = (sector?.progress ?: 0f).coerceIn(0f, 1f)
        val fillColor = when (sector?.color) {
            LapTracker.SectorColor.GREEN -> GREEN.toInt()
            LapTracker.SectorColor.PURPLE -> PURPLE.toInt()
            LapTracker.SectorColor.YELLOW -> YELLOW.toInt()
            else -> MUTED.toInt()
        }
        fillShape(canvas, b, -hw, -hh, hw, hh, withOpacity(b.bgColor, b.opacity))
        if (progress > 0.001f) {
            shapePath(b.shape, -hw, -hh, hw, hh, b.cornerRadius, pathA)
            rect.set(-hw, -hh, -hw + b.w * progress, hh)
            pathB.reset()
            pathB.addRect(rect, Path.Direction.CW)
            if (pathA.op(pathB, Path.Op.INTERSECT)) {
                paint.style = Paint.Style.FILL
                paint.color = withOpacity(fillColor, b.opacity * 0.55f)
                canvas.drawPath(pathA, paint)
            }
        }
        val label = "S${b.mode.coerceIn(0, 2) + 1}"
        val seconds = sector?.seconds?.takeIf { it.isFinite() }
        val time = seconds?.let { String.format(Locale.US, "%.3f", it) } ?: "—"
        paint.style = Paint.Style.FILL
        paint.typeface = fontFor(b.fontRef)
        paint.textSize = if (b.fontSize > 0f) b.fontSize else b.h * 0.42f
        paint.color = withOpacity(b.color, b.opacity)
        val metrics = paint.fontMetrics
        val baseline = -(metrics.ascent + metrics.descent) / 2f
        paint.textAlign = Paint.Align.LEFT
        canvas.drawText(label, -hw + b.h * 0.25f, baseline, paint)
        paint.textAlign = Paint.Align.RIGHT
        canvas.drawText(time, hw - b.h * 0.25f, baseline, paint)
        paint.textAlign = Paint.Align.LEFT
    }

    private fun drawSteering(canvas: Canvas, b: HudBlock) {
        val hw = b.w / 2f
        val hh = b.h / 2f
        if (Color.alpha(b.bgColor) > 0) {
            fillShape(canvas, b, -hw, -hh, hw, hh, withOpacity(b.bgColor, b.opacity))
        }
        val bitmap = bitmapFor(b.imageRef ?: DEFAULT_STEERING_IMAGE) ?: return
        rect.set(-hw, -hh, hw, hh)
        canvas.rotate(frame.steeringDeg)
        paint.alpha = (b.opacity.coerceIn(0f, 1f) * 255f).roundToInt()
        canvas.drawBitmap(bitmap, null, rect, paint)
        paint.alpha = 255
    }

    private fun drawLapTime(canvas: Canvas, b: HudBlock, now: Long) {
        val f = frame
        val seconds: Float? = when (b.mode) {
            1 -> f.lapLast
            2 -> f.lapBest
            else -> {
                val current = f.lapCurrent
                if (current != lapBase) {
                    lapBase = current
                    lapAnchorMs = now
                }
                current?.let {
                    val running = if (f.lapFresh) min(now - lapAnchorMs, 1_000L) else 0L
                    it + running / 1000f
                }
            }
        }
        drawText(canvas, b, formatLap(seconds), b.color, Paint.Align.CENTER)
    }

    private fun drawFlag(canvas: Canvas, b: HudBlock) {
        val asset = frame.flag.asset()
        if (asset == FlagHudAsset.NONE) return
        val bitmap = flagBitmap(asset) ?: return
        val fit = min(b.w / bitmap.width, b.h / bitmap.height)
        val w = bitmap.width * fit
        val h = bitmap.height * fit
        rect.set(-w / 2f, -h / 2f, w / 2f, h / 2f)
        paint.alpha = (b.opacity.coerceIn(0f, 1f) * 255f).roundToInt()
        canvas.drawBitmap(bitmap, null, rect, paint)
        paint.alpha = 255
    }

    private fun drawText(canvas: Canvas, b: HudBlock, text: String, color: Int, align: Paint.Align) {
        if (text.isEmpty()) return
        paint.style = Paint.Style.FILL
        paint.typeface = fontFor(b.fontRef)
        var size = if (b.fontSize > 0f) b.fontSize else b.h * 0.8f
        paint.textSize = size
        val measured = paint.measureText(text)
        if (measured > b.w && measured > 0f) {
            size *= b.w / measured
            paint.textSize = size
        }
        paint.color = withOpacity(color, b.opacity)
        paint.textAlign = align
        val x = when (align) {
            Paint.Align.LEFT -> -b.w / 2f
            Paint.Align.RIGHT -> b.w / 2f
            else -> 0f
        }
        val metrics = paint.fontMetrics
        canvas.drawText(text, x, -(metrics.ascent + metrics.descent) / 2f, paint)
        paint.textAlign = Paint.Align.LEFT
    }

    private fun ease(index: Int, target: Float, speed: Float, dt: Float): Float {
        if (index >= smooth.size) return target
        if (speed >= 0.98f || dt == 0f) {
            smooth[index] = target
            return target
        }
        val current = smooth[index]
        val rate = 2f + 58f * speed * speed
        val next = current + (target - current) * (1f - exp(-dt * rate))
        val settled = abs(target - next) < 0.002f
        smooth[index] = if (settled) target else next
        if (!settled) animating = true
        return smooth[index]
    }

    private fun ramp(b: HudBlock, ratio: Float): Int = when {
        ratio < 0.6f -> b.color
        ratio < 0.85f -> blend(b.color, b.colorMid, (ratio - 0.6f) / 0.25f)
        else -> blend(b.colorMid, b.colorHigh, (ratio - 0.85f) / 0.15f)
    }

    private fun fontFor(ref: String): Typeface = fonts.getOrPut(ref) { loadFont(ref) }

    private fun loadFont(ref: String): Typeface = try {
        val builtin = CustomHudAssets.builtinFonts.firstOrNull { it.ref == ref }
        if (builtin != null) {
            Typeface.createFromAsset(context.assets, builtin.path)
        } else {
            CustomHudAssets.fileFor(context, ref)?.let { Typeface.Builder(it).build() }
                ?: Typeface.DEFAULT_BOLD
        }
    } catch (_: Exception) {
        Typeface.DEFAULT_BOLD
    }

    private fun bitmapFor(ref: String?): Bitmap? {
        if (ref == null) return null
        if (bitmaps.containsKey(ref)) return bitmaps[ref]
        val bitmap = try {
            if (ref == DEFAULT_STEERING_IMAGE) {
                context.assets.open("cmrt/steering.png").use { BitmapFactory.decodeStream(it) }
            } else {
                CustomHudAssets.fileFor(context, ref)?.let { CustomHudAssets.decodeStored(it) }
            }
        } catch (error: Exception) {
            Log.w(TAG, "image $ref failed: ${error.message}")
            null
        }
        bitmaps[ref] = bitmap
        return bitmap
    }

    private fun flagBitmap(asset: FlagHudAsset): Bitmap? {
        if (flagBitmaps.containsKey(asset)) return flagBitmaps[asset]
        val bitmap = try {
            asset.loadBitmap(context)
        } catch (_: Exception) {
            null
        }
        flagBitmaps[asset] = bitmap
        return bitmap
    }

    private fun formatLap(seconds: Float?): String {
        if (seconds == null || !seconds.isFinite() || seconds < 0f) return "--:--.---"
        val millis = (seconds * 1000f).roundToInt()
        return String.format(Locale.US, "%d:%02d.%03d", millis / 60_000, millis / 1_000 % 60, millis % 1_000)
    }

    private fun withOpacity(color: Int, opacity: Float): Int =
        Color.argb(
            (Color.alpha(color) * opacity.coerceIn(0f, 1f)).roundToInt().coerceIn(0, 255),
            Color.red(color), Color.green(color), Color.blue(color),
        )

    private fun blend(start: Int, end: Int, fraction: Float): Int {
        val t = fraction.coerceIn(0f, 1f)
        return Color.argb(
            (Color.alpha(start) + (Color.alpha(end) - Color.alpha(start)) * t).roundToInt(),
            (Color.red(start) + (Color.red(end) - Color.red(start)) * t).roundToInt(),
            (Color.green(start) + (Color.green(end) - Color.green(start)) * t).roundToInt(),
            (Color.blue(start) + (Color.blue(end) - Color.blue(start)) * t).roundToInt(),
        )
    }
}
