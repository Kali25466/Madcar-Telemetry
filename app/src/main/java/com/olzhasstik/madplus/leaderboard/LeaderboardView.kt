package com.olzhasstik.madplus.leaderboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import com.olzhasstik.madplus.net.PhotonClassificationParser
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min













internal class LeaderboardView(context: Context) : View(context) {
    companion object {
        private const val RENDER_SCALE = 2f
        private const val GRID_WIDTH = 301f

        




        const val DESIGN_WIDTH = 602
        const val DESIGN_HEIGHT = 650

        
        private const val PANEL_END = 201f
        private const val HEADER_BOTTOM = 48f
        private const val LAP_BOTTOM = 73f
        private const val ROWS_TOP = 73f
        private const val ROW_HEIGHT = 25.2f
        private const val ROW_BASELINE = 17.1f
        private const val VISIBLE_ROWS = 10
        private const val POSITION_RIGHT = 17f
        private const val BAR_LEFT = 21.4f
        private const val BAR_WIDTH = 1.7f
        private const val NAME_LEFT = 29f
        private const val NAME_MAX_WIDTH = PANEL_END - NAME_LEFT - 6f
        private const val STATUS_CENTER = 213f
        private const val VALUE_RIGHT = 296f
        private const val NAME_TEXT_SIZE = 13f
        private const val POSITION_TEXT_SIZE = 11.5f
        private const val VALUE_TEXT_SIZE = 12.5f
        private const val BANNER_WIDTH = 241f
        private const val BANNER_HEIGHT = 48f

        
        private const val STANDINGS_INTERVAL_MS = 40L
        private const val VALUE_TEXT_INTERVAL_MS = 100L
        private const val MOVE_FLASH_MS = 3_000L
        private const val LAP_HOLD_MS = 2_500L
        private const val BANNER_MS = 4_000L
        private const val BANNER_FADE_IN_MS = 220f
        private const val BANNER_FADE_OUT_MS = 260f
        private const val MAX_TIMER_EXTRAPOLATION_MS = 250L
        private const val SLIDE_RATE = 12f
        private const val GAP_RATE = 10f
        private const val SETTLED = 0.004f

        private const val COLOR_HEADER = 0xFF0E1320.toInt()
        private const val COLOR_LAP_STRIP = 0xFF0A0C14.toInt()
        private const val COLOR_LINE = 0xFF2A2D36.toInt()
        private const val COLOR_ROW = 0xFF141621.toInt()
        private const val COLOR_ROW_LOCAL = 0xFF1D2030.toInt()
        private const val COLOR_ROW_LINE = 0x0FFFFFFF
        private const val COLOR_SIDE = 0xCD0A101C.toInt()
        private const val COLOR_SIDE_MOVING = 0xF20A101C.toInt()
        private const val COLOR_TEXT_DIM = 0xFFB9BCC4.toInt()
        private const val COLOR_TEXT_MUTED = 0xFF7D818C.toInt()
        private const val COLOR_SESSION = 0xFFA9ADB8.toInt()
        private const val COLOR_ACCENT = 0xFF00E676.toInt()
        private const val COLOR_LOCAL_BAR = 0xFFFFE45C.toInt()
        private const val COLOR_GAINED = 0xFF35D07F.toInt()
        private const val COLOR_LOST = 0xFFEF5350.toInt()
        private const val COLOR_PURPLE = 0xFF9C27B3.toInt()
        private const val COLOR_BANNER = 0xFF06060E.toInt()
        private const val COLOR_SKELETON = 0x1FFFFFFF

        
        private val DRIVER_COLORS = intArrayOf(
            0xFF3671C6.toInt(), 0xFFE8002D.toInt(), 0xFF27F4D2.toInt(), 0xFFFF8000.toInt(),
            0xFF229971.toInt(), 0xFFFF87BC.toInt(), 0xFF64C4FF.toInt(), 0xFFB6BABD.toInt(),
            0xFF52E252.toInt(), 0xFF6692FF.toInt(),
        )
        private val POSITION_LABELS = Array(100) { it.toString() }
        private val NO_VALUE = "--:--.---".toCharArray()
        private val NO_GAP = "-.---".toCharArray()
        private val RICH_TEXT_TAG = Regex("<[^<>]{1,48}>")
        private val WHITESPACE = Regex("\\s+")
    }

    private class Row(val playerId: Int) {
        var position = 0
        var rawName = ""
        var displayName = ""
        var name = ""
        var lapGap = 0
        var bestLapMillis: Long? = null
        var targetSlot = 0f
        var slot = 0f
        var gap = Float.NaN
        var moveDirection = 0
        var moveUntilMs = 0L
        var generation = 0
        val gapChars = CharArray(12)
        var gapLength = 0
    }

    private val displayFont = font("fonts/Formula1-Regular.ttf", Typeface.DEFAULT)
    private val heavyFont = font("fonts/Archivo-SemiExpanded-Black.ttf", Typeface.DEFAULT_BOLD)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)

    
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = displayFont
        textSize = VALUE_TEXT_SIZE
        textAlign = Paint.Align.LEFT
    }
    private val glyphWidths = FloatArray(128)
    private val digitCell: Float
    private val path = Path()
    private val timeChars = CharArray(16)

    private val rows = HashMap<Int, Row>()
    private val ordered = ArrayList<Row>()
    private var generation = 0
    private var localPlayerId: Int? = null
    private var lapNumber = 0
    private var raceMode = false

    private var currentSeconds: Float? = null
    private var currentSecondsAnchorMs = 0L
    private var previousLapNumber = 0
    private var heldLapSeconds: Float? = null
    private var holdLapUntilMs = 0L

    private var standingsStampMs = 0L
    private var valueTextStampMs = 0L
    private var gapStepMs = 0L
    private var targetFirst = 0f
    private var first = Float.NaN

    
    private var practicePosition = 0

    private var hasStandingsBaseline = false
    private var overallBestMillis: Long? = null
    private var fastestHolderId: Int? = null
    private var bannerText = ""
    private var bannerFromMs = 0L
    private var bannerUntilMs = 0L

    private var lastFrameMs = 0L
    private var wasAnimating = false

    



    var previewMode = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    private val previewRows: List<Row> by lazy { buildPreviewRows() }

    private fun buildPreviewRows(): List<Row> {
        val centre = VISIBLE_ROWS / 2
        return List(VISIBLE_ROWS) { index ->
            Row(-1 - index).also { row ->
                val offset = index - centre
                row.position = index + 1
                row.displayName = if (offset == 0) "YOU" else "RIVAL ${index + 1}"
                row.rawName = row.displayName
                row.name = row.displayName
                row.slot = index.toFloat()
                row.targetSlot = index.toFloat()
                row.gap = offset * 0.734f
                formatGap(row)
            }
        }
    }

    private fun drawPreview(canvas: Canvas, now: Long) {
        val bottom = ROWS_TOP + VISIBLE_ROWS * ROW_HEIGHT
        fill.color = COLOR_ROW
        canvas.drawRect(0f, ROWS_TOP, PANEL_END, bottom, fill)
        fill.color = COLOR_SIDE
        canvas.drawRect(PANEL_END, ROWS_TOP, GRID_WIDTH, bottom, fill)
        for (index in previewRows.indices) {
            drawRow(canvas, previewRows[index], 0f, now, local = index == VISIBLE_ROWS / 2)
        }
    }

    init {
        val probe = CharArray(1)
        var widest = 0f
        for (code in 32 until 128) {
            val c = code.toChar()
            probe[0] = c
            glyphWidths[code] = valuePaint.measureText(probe, 0, 1)
            if (c in '0'..'9') widest = max(widest, glyphWidths[code])
        }
        digitCell = widest
    }

    fun update(
        entries: List<PhotonClassificationParser.Entry>,
        localPlayerId: Int?,
        lapNumber: Int,
        raceMode: Boolean,
        currentSeconds: Float?,
        lastLapSeconds: Float?,
        nowMs: Long,
    ) {
        var dirty = false
        if (this.localPlayerId != localPlayerId || this.lapNumber != lapNumber ||
            this.raceMode != raceMode
        ) {
            this.localPlayerId = localPlayerId
            this.lapNumber = lapNumber
            this.raceMode = raceMode
            standingsStampMs = 0L
            dirty = true
        }

        val previousSeconds = this.currentSeconds
        if (previousSeconds == null || currentSeconds == null ||
            abs(currentSeconds - previousSeconds) > 0.001f
        ) {
            currentSecondsAnchorMs = nowMs
        }
        if ((previousSeconds == null) != (currentSeconds == null)) dirty = true
        this.currentSeconds = currentSeconds
        if (!raceMode && previousLapNumber > 0 && lapNumber > previousLapNumber &&
            lastLapSeconds != null && lastLapSeconds.isFinite()
        ) {
            heldLapSeconds = lastLapSeconds
            holdLapUntilMs = nowMs + LAP_HOLD_MS
        }
        previousLapNumber = lapNumber

        
        
        if (nowMs - standingsStampMs >= STANDINGS_INTERVAL_MS ||
            entries.isEmpty() != ordered.isEmpty()
        ) {
            standingsStampMs = nowMs
            if (applyStandings(entries, nowMs)) dirty = true
        }
        if (dirty || wasAnimating || (!raceMode && currentSeconds != null) || nowMs < bannerUntilMs) {
            invalidate()
        }
    }

    
    private fun applyStandings(
        entries: List<PhotonClassificationParser.Entry>,
        nowMs: Long,
    ): Boolean {
        if (entries.isEmpty()) {
            if (ordered.isEmpty()) return false
            rows.clear()
            ordered.clear()
            hasStandingsBaseline = false
            overallBestMillis = null
            fastestHolderId = null
            first = Float.NaN
            return true
        }

        var changed = false
        var sorted = true
        for (i in 1 until entries.size) {
            if (entries[i - 1].position > entries[i].position) {
                sorted = false
                break
            }
        }
        val standings = if (sorted) entries else entries.sortedBy { it.position }

        val gapDt = if (gapStepMs == 0L) 0f else ((nowMs - gapStepMs) / 1000f).coerceIn(0f, 0.25f)
        gapStepMs = nowMs
        val gapBlend = (1.0 - exp((-gapDt * GAP_RATE).toDouble())).toFloat()

        generation++
        ordered.clear()
        for (index in standings.indices) {
            val entry = standings[index]
            val slot = index.toFloat()
            var row = rows[entry.playerId]
            if (row == null) {
                row = Row(entry.playerId)
                row.slot = slot
                row.targetSlot = slot
                rows[entry.playerId] = row
                changed = true
            } else if (row.targetSlot != slot) {
                row.moveDirection = if (slot < row.targetSlot) 1 else -1
                row.moveUntilMs = nowMs + MOVE_FLASH_MS
                row.targetSlot = slot
                changed = true
            }
            if (row.position != entry.position) {
                row.position = entry.position
                changed = true
            }
            if (row.rawName != entry.name || row.name.isEmpty()) {
                row.rawName = entry.name
                row.displayName = cleanName(entry.name).ifEmpty { "CAR ${entry.playerId}" }
                row.name = fitName(row.displayName)
                changed = true
            }
            row.bestLapMillis = entry.bestLapMillis
            val gapMillis = entry.gapMillis
            row.lapGap = if (gapMillis != null && abs(gapMillis) >= RaceGapTracker.LAP_GAP_BASE) {
                val laps = (abs(gapMillis) - RaceGapTracker.LAP_GAP_BASE).coerceIn(1L, 99L).toInt()
                if (gapMillis < 0L) -laps else laps
            } else {
                0
            }
            val target = if (gapMillis != null && gapMillis in -99_999L..99_999L) {
                gapMillis / 1000f
            } else {
                Float.NaN
            }
            row.gap = when {
                target.isNaN() -> Float.NaN
                row.gap.isNaN() -> target
                else -> row.gap + (target - row.gap) * gapBlend
            }
            row.generation = generation
            ordered.add(row)
        }
        if (rows.size != ordered.size) {
            val iterator = rows.values.iterator()
            while (iterator.hasNext()) if (iterator.next().generation != generation) iterator.remove()
            changed = true
        }

        val localIndex = ordered.indexOfFirst { it.playerId == localPlayerId }.coerceAtLeast(0)
        val newFirst = (localIndex - (VISIBLE_ROWS - 1) / 2)
            .coerceIn(0, (ordered.size - VISIBLE_ROWS).coerceAtLeast(0)).toFloat()
        if (newFirst != targetFirst || first.isNaN()) {
            targetFirst = newFirst
            if (first.isNaN()) first = newFirst
            changed = true
        }

        val localBest = localPlayerId?.let { rows[it] }?.bestLapMillis
        val newPracticePosition = if (localBest == null || localBest <= 0L) {
            0
        } else {
            1 + ordered.count { row ->
                val lap = row.bestLapMillis
                lap != null && lap > 0L && lap < localBest
            }
        }
        if (newPracticePosition != practicePosition) {
            practicePosition = newPracticePosition
            changed = true
        }

        
        
        if (nowMs - valueTextStampMs >= VALUE_TEXT_INTERVAL_MS) {
            valueTextStampMs = nowMs
            for (row in ordered) if (formatGap(row)) changed = true
        }

        if (detectFastestLap(nowMs)) changed = true
        return changed
    }

    
    private fun detectFastestLap(nowMs: Long): Boolean {
        var holder: Row? = null
        var best = Long.MAX_VALUE
        for (row in ordered) {
            val lap = row.bestLapMillis ?: continue
            if (lap > 0L && lap < best) {
                best = lap
                holder = row
            }
        }
        val previousBest = overallBestMillis
        val previousHolder = fastestHolderId
        overallBestMillis = if (holder == null) null else best
        fastestHolderId = holder?.playerId
        val improved = holder != null && hasStandingsBaseline &&
            (previousBest == null || best < previousBest)
        hasStandingsBaseline = true
        if (improved && holder != null) {
            bannerText = "${holder.displayName.take(22)} - ${formatLap(best)}"
            bannerFromMs = nowMs
            bannerUntilMs = nowMs + BANNER_MS
        }
        return improved || previousHolder != fastestHolderId
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.elapsedRealtime()
        
        val dt = if (!wasAnimating || lastFrameMs == 0L) 0f
            else ((now - lastFrameMs) / 1000f).coerceIn(0f, 0.1f)
        lastFrameMs = now
        var animating = stepSlides(dt)

        canvas.save()
        canvas.scale(RENDER_SCALE, RENDER_SCALE)
        drawHeader(canvas)
        drawLapStrip(canvas)
        when {
            raceMode && ordered.isNotEmpty() -> {
                if (drawRaceRows(canvas, now)) animating = true
            }
            previewMode -> drawPreview(canvas, now)
            !raceMode && (ordered.isNotEmpty() || currentSeconds != null) -> {
                drawPracticeRow(canvas, now)
                if (currentSeconds != null) animating = true
            }
            else -> drawSkeleton(canvas)
        }
        if (drawFastestLap(canvas, now)) animating = true
        canvas.restore()

        wasAnimating = animating
    }

    private fun stepSlides(dt: Float): Boolean {
        val blend = (1.0 - exp((-dt * SLIDE_RATE).toDouble())).toFloat()
        var moving = false
        for (row in ordered) {
            val delta = row.targetSlot - row.slot
            if (abs(delta) < SETTLED) row.slot = row.targetSlot
            else {
                row.slot += delta * blend
                moving = true
            }
        }
        if (!first.isNaN()) {
            val delta = targetFirst - first
            if (abs(delta) < SETTLED) first = targetFirst
            else {
                first += delta * blend
                moving = true
            }
        }
        return moving
    }

    private fun drawHeader(canvas: Canvas) {
        fill.color = COLOR_HEADER
        canvas.drawRect(0f, 0f, PANEL_END, HEADER_BOTTOM, fill)

        text.typeface = heavyFont
        text.isFakeBoldText = false
        text.textAlign = Paint.Align.LEFT
        text.textSize = 25f
        text.textSkewX = -0.22f
        val center = HEADER_BOTTOM / 2f
        val markBaseline = center + text.textSize * 0.35f
        text.color = Color.WHITE
        canvas.drawText("MAD", 11f, markBaseline, text)
        val plusLeft = 11f + text.measureText("MAD") + 1f
        text.color = COLOR_ACCENT
        canvas.drawText("+", plusLeft, markBaseline, text)
        val markEnd = plusLeft + text.measureText("+")
        text.textSkewX = 0f

        val label = if (raceMode || previewMode) "RACE" else "PRACTICE"
        val labelLeft = markEnd + 9f
        text.color = COLOR_SESSION
        fitTextSize(text, label, 17f, PANEL_END - 8f - labelLeft)
        canvas.drawText(label, labelLeft, center + text.textSize * 0.35f, text)

        fill.color = COLOR_LINE
        canvas.drawRect(0f, HEADER_BOTTOM - 1f, PANEL_END, HEADER_BOTTOM, fill)
    }

    private fun drawLapStrip(canvas: Canvas) {
        fill.color = COLOR_LAP_STRIP
        canvas.drawRect(0f, HEADER_BOTTOM, PANEL_END, LAP_BOTTOM, fill)

        val label = "LAP "
        val number = positionLabel(lapNumber.coerceAtLeast(1))
        text.typeface = displayFont
        text.textSkewX = 0f
        text.textAlign = Paint.Align.LEFT
        text.isFakeBoldText = false
        text.textSize = 12f
        val labelWidth = text.measureText(label)
        text.textSize = 15f
        text.isFakeBoldText = true
        val numberWidth = text.measureText(number)
        val left = (PANEL_END - labelWidth - numberWidth) / 2f

        text.color = Color.WHITE
        canvas.drawText(number, left + labelWidth, 65.5f, text)
        text.isFakeBoldText = false
        text.textSize = 12f
        text.color = COLOR_TEXT_DIM
        canvas.drawText(label, left, 65.5f, text)

        fill.color = COLOR_LINE
        canvas.drawRect(0f, LAP_BOTTOM - 1f, PANEL_END, LAP_BOTTOM, fill)
    }

    
    private fun drawRaceRows(canvas: Canvas, now: Long): Boolean {
        val visible = min(VISIBLE_ROWS, ordered.size)
        val bottom = ROWS_TOP + visible * ROW_HEIGHT
        fill.color = COLOR_ROW
        canvas.drawRect(0f, ROWS_TOP, PANEL_END, bottom, fill)
        fill.color = COLOR_SIDE
        canvas.drawRect(PANEL_END, ROWS_TOP, GRID_WIDTH, bottom, fill)

        canvas.save()
        canvas.clipRect(0f, ROWS_TOP, GRID_WIDTH, bottom)
        val origin = if (first.isNaN()) 0f else first
        var flashing = false
        var localRow: Row? = null
        for (row in ordered) {
            if (now < row.moveUntilMs) flashing = true
            if (row.playerId == localPlayerId) localRow = row
            else drawRow(canvas, row, origin, now, local = false)
        }
        
        localRow?.let { drawRow(canvas, it, origin, now, local = true) }
        canvas.restore()
        return flashing
    }

    private fun drawRow(canvas: Canvas, row: Row, origin: Float, now: Long, local: Boolean) {
        val relative = row.slot - origin
        if (relative <= -1f || relative >= VISIBLE_ROWS) return
        val top = ROWS_TOP + relative * ROW_HEIGHT
        val moving = abs(row.slot - row.targetSlot) >= SETTLED
        if (local || moving) {
            fill.color = if (local) COLOR_ROW_LOCAL else COLOR_ROW
            canvas.drawRect(0f, top, PANEL_END, top + ROW_HEIGHT, fill)
        }
        if (moving) {
            
            fill.color = COLOR_SIDE_MOVING
            canvas.drawRect(PANEL_END, top, GRID_WIDTH, top + ROW_HEIGHT, fill)
        }
        drawRowContent(canvas, row, top, local)
        drawStatus(canvas, row, top + ROW_HEIGHT / 2f, now)
        if (local) {
            drawTabular(canvas, NO_VALUE, NO_VALUE.size, top + ROW_BASELINE, COLOR_TEXT_MUTED)
        } else if (row.gapLength > 0) {
            drawTabular(canvas, row.gapChars, row.gapLength, top + ROW_BASELINE, Color.WHITE)
        } else {
            drawTabular(canvas, NO_GAP, NO_GAP.size, top + ROW_BASELINE, COLOR_TEXT_MUTED)
        }
    }

    private fun drawRowContent(
        canvas: Canvas,
        row: Row,
        top: Float,
        local: Boolean,
        position: Int = row.position,
    ) {
        fill.color = COLOR_ROW_LINE
        canvas.drawRect(0f, top + ROW_HEIGHT - 0.5f, GRID_WIDTH, top + ROW_HEIGHT, fill)

        text.typeface = displayFont
        text.textSkewX = 0f
        text.isFakeBoldText = false
        text.textSize = POSITION_TEXT_SIZE
        text.color = COLOR_TEXT_DIM
        text.textAlign = Paint.Align.RIGHT
        canvas.drawText(
            if (position > 0) positionLabel(position) else "-",
            POSITION_RIGHT, top + ROW_BASELINE, text,
        )

        fill.color = if (local) COLOR_LOCAL_BAR
            else DRIVER_COLORS[(row.playerId and Int.MAX_VALUE) % DRIVER_COLORS.size]
        canvas.drawRect(BAR_LEFT, top + 5f, BAR_LEFT + BAR_WIDTH, top + ROW_HEIGHT - 5f, fill)

        text.textSize = NAME_TEXT_SIZE
        text.color = Color.WHITE
        text.textAlign = Paint.Align.LEFT
        canvas.drawText(row.name, NAME_LEFT, top + ROW_BASELINE, text)
    }

    




    private fun drawStatus(canvas: Canvas, row: Row, centerY: Float, now: Long) {
        val cx = STATUS_CENTER
        if (row.moveDirection != 0 && now < row.moveUntilMs) {
            val up = row.moveDirection > 0
            val tip = if (up) centerY - 4f else centerY + 4f
            val base = if (up) centerY + 3.4f else centerY - 3.4f
            path.reset()
            path.moveTo(cx, tip)
            path.lineTo(cx + 4.6f, base)
            path.lineTo(cx - 4.6f, base)
            path.close()
            fill.color = if (up) COLOR_GAINED else COLOR_LOST
            canvas.drawPath(path, fill)
            return
        }
        if (row.playerId != fastestHolderId) return
        fill.color = COLOR_PURPLE
        canvas.drawCircle(cx, centerY, 6.6f, fill)
        drawStopwatch(canvas, cx, centerY + 0.7f, 3.3f, 1.1f)
    }

    private fun drawStopwatch(canvas: Canvas, cx: Float, cy: Float, radius: Float, width: Float) {
        stroke.color = Color.WHITE
        stroke.strokeWidth = width
        canvas.drawCircle(cx, cy, radius, stroke)
        canvas.drawLine(cx, cy - radius - width * 1.6f, cx, cy - radius - width * 0.4f, stroke)
        canvas.drawLine(cx, cy, cx + radius * 0.5f, cy - radius * 0.5f, stroke)
    }

    private fun drawPracticeRow(canvas: Canvas, now: Long) {
        val top = ROWS_TOP
        fill.color = COLOR_ROW
        canvas.drawRect(0f, top, PANEL_END, top + ROW_HEIGHT, fill)
        fill.color = COLOR_SIDE
        canvas.drawRect(PANEL_END, top, GRID_WIDTH, top + ROW_HEIGHT, fill)

        val local = ordered.firstOrNull { it.playerId == localPlayerId }
        if (local != null) {
            drawRowContent(canvas, local, top, local = true, position = practicePosition)
            drawStatus(canvas, local, top + ROW_HEIGHT / 2f, now)
        } else {
            fill.color = COLOR_LOCAL_BAR
            canvas.drawRect(BAR_LEFT, top + 5f, BAR_LEFT + BAR_WIDTH, top + ROW_HEIGHT - 5f, fill)
        }

        val seconds = displayedLapSeconds(now)
        if (seconds != null && seconds.isFinite() && seconds >= 0f) {
            drawTabular(canvas, timeChars, formatTime(seconds), top + ROW_BASELINE, Color.WHITE)
        } else {
            drawTabular(canvas, NO_VALUE, NO_VALUE.size, top + ROW_BASELINE, COLOR_TEXT_MUTED)
        }
    }

    
    private fun drawSkeleton(canvas: Canvas) {
        val bottom = ROWS_TOP + VISIBLE_ROWS * ROW_HEIGHT
        fill.color = COLOR_ROW
        canvas.drawRect(0f, ROWS_TOP, PANEL_END, bottom, fill)
        fill.color = COLOR_SIDE
        canvas.drawRect(PANEL_END, ROWS_TOP, GRID_WIDTH, bottom, fill)
        text.typeface = displayFont
        text.textSkewX = 0f
        text.isFakeBoldText = false
        text.textSize = POSITION_TEXT_SIZE
        text.textAlign = Paint.Align.RIGHT
        text.color = COLOR_TEXT_MUTED
        for (index in 0 until VISIBLE_ROWS) {
            val top = ROWS_TOP + index * ROW_HEIGHT
            val middle = top + ROW_HEIGHT / 2f
            fill.color = COLOR_ROW_LINE
            canvas.drawRect(0f, top + ROW_HEIGHT - 0.5f, GRID_WIDTH, top + ROW_HEIGHT, fill)
            canvas.drawText(positionLabel(index + 1), POSITION_RIGHT, top + ROW_BASELINE, text)
            fill.color = COLOR_SKELETON
            canvas.drawRect(BAR_LEFT, top + 5f, BAR_LEFT + BAR_WIDTH, top + ROW_HEIGHT - 5f, fill)
            val nameWidth = 62f + (index * 37 % 50)
            canvas.drawRoundRect(NAME_LEFT, middle - 3f, NAME_LEFT + nameWidth, middle + 3f, 3f, 3f, fill)
            canvas.drawRoundRect(VALUE_RIGHT - 40f, middle - 3f, VALUE_RIGHT, middle + 3f, 3f, 3f, fill)
        }
    }

    private fun drawFastestLap(canvas: Canvas, now: Long): Boolean {
        if (now >= bannerUntilMs || bannerText.isEmpty()) return false
        val fadeIn = ((now - bannerFromMs) / BANNER_FADE_IN_MS).coerceIn(0f, 1f)
        val fadeOut = ((bannerUntilMs - now) / BANNER_FADE_OUT_MS).coerceIn(0f, 1f)
        val left = (GRID_WIDTH - BANNER_WIDTH) / 2f
        val layer = canvas.saveLayerAlpha(
            left, 0f, left + BANNER_WIDTH, BANNER_HEIGHT,
            (min(fadeIn, fadeOut) * 255f).toInt().coerceIn(0, 255),
        )
        canvas.translate(0f, -(1f - fadeIn) * 6f)

        fill.color = COLOR_PURPLE
        canvas.drawRect(left, 0f, left + BANNER_HEIGHT, BANNER_HEIGHT, fill)
        fill.color = COLOR_BANNER
        canvas.drawRect(left + BANNER_HEIGHT, 0f, left + BANNER_WIDTH, BANNER_HEIGHT, fill)
        drawStopwatch(canvas, left + BANNER_HEIGHT / 2f, BANNER_HEIGHT / 2f + 2.5f, 11f, 2.4f)

        val textLeft = left + BANNER_HEIGHT + 10f
        val textWidth = BANNER_WIDTH - BANNER_HEIGHT - 18f
        text.textAlign = Paint.Align.LEFT
        text.textSkewX = 0f
        text.isFakeBoldText = false
        text.color = Color.WHITE
        text.typeface = heavyFont
        text.textSize = 13.5f
        canvas.drawText("FASTEST LAP", textLeft, 21f, text)
        text.typeface = displayFont
        fitTextSize(text, bannerText, 10.5f, textWidth)
        canvas.drawText(bannerText, textLeft, 37f, text)

        canvas.restoreToCount(layer)
        return true
    }

    



    private fun drawTabular(canvas: Canvas, chars: CharArray, length: Int, baseline: Float, color: Int) {
        valuePaint.color = color
        var x = VALUE_RIGHT
        for (i in length - 1 downTo 0) {
            val c = chars[i]
            val glyph = if (c.code < glyphWidths.size) glyphWidths[c.code]
                else valuePaint.measureText(chars, i, 1)
            val cell = if (c in '0'..'9') digitCell else glyph
            x -= cell
            canvas.drawText(chars, i, 1, x + (cell - glyph) / 2f, baseline, valuePaint)
        }
    }

    private fun displayedLapSeconds(now: Long): Float? {
        if (now < holdLapUntilMs) heldLapSeconds?.let { return it }
        val base = currentSeconds ?: return null
        
        val ahead = (now - currentSecondsAnchorMs).coerceIn(0L, MAX_TIMER_EXTRAPOLATION_MS)
        return base + ahead / 1000f
    }

    
    private fun formatTime(seconds: Float): Int {
        val totalMs = (seconds * 1000f + 0.5f).toLong()
        val minutes = totalMs / 60_000L
        var n = 0
        if (minutes > 0L) {
            n = putDigits(timeChars, n, minutes, 1)
            timeChars[n++] = ':'
            n = putDigits(timeChars, n, totalMs / 1000L % 60L, 2)
        } else {
            n = putDigits(timeChars, n, totalMs / 1000L, 1)
        }
        timeChars[n++] = '.'
        return putDigits(timeChars, n, totalMs % 1000L, 3)
    }

    
    private fun formatGap(row: Row): Boolean {
        if (row.lapGap != 0) return formatLapGap(row)
        val gap = row.gap
        if (gap.isNaN()) {
            val had = row.gapLength > 0
            row.gapLength = 0
            return had
        }
        val millis = (abs(gap) * 1000f + 0.5f).toLong().coerceAtMost(99_999L)
        val buffer = row.gapChars
        val previousLength = row.gapLength
        var checksum = 0
        for (i in 0 until previousLength) checksum = checksum * 31 + buffer[i].code
        var n = 0
        buffer[n++] = if (gap < 0f && millis > 0L) '-' else '+'
        n = putDigits(buffer, n, millis / 1000L, 1)
        buffer[n++] = '.'
        n = putDigits(buffer, n, millis % 1000L, 3)
        row.gapLength = n
        var updated = 0
        for (i in 0 until n) updated = updated * 31 + buffer[i].code
        return n != previousLength || updated != checksum
    }

    
    private fun cleanName(raw: String): String =
        raw.replace(RICH_TEXT_TAG, "")
            .filterNot { it.isISOControl() }
            .replace(WHITESPACE, " ")
            .trim()

    
    private fun formatLapGap(row: Row): Boolean {
        val buffer = row.gapChars
        val previousLength = row.gapLength
        var checksum = 0
        for (i in 0 until previousLength) checksum = checksum * 31 + buffer[i].code
        val laps = abs(row.lapGap)
        var n = 0
        buffer[n++] = if (row.lapGap < 0) '-' else '+'
        n = putDigits(buffer, n, laps.toLong(), 1)
        for (c in if (laps == 1) " LAP" else " LAPS") buffer[n++] = c
        row.gapLength = n
        var updated = 0
        for (i in 0 until n) updated = updated * 31 + buffer[i].code
        return n != previousLength || updated != checksum
    }

    private fun putDigits(buffer: CharArray, start: Int, value: Long, minDigits: Int): Int {
        var count = 1
        var probe = value
        while (probe >= 10L) {
            probe /= 10L
            count++
        }
        if (count < minDigits) count = minDigits
        var remaining = value
        for (i in start + count - 1 downTo start) {
            buffer[i] = '0' + (remaining % 10L).toInt()
            remaining /= 10L
        }
        return start + count
    }

    private fun formatLap(millis: Long): String =
        "%d:%06.3f".format(Locale.US, millis / 60_000L, (millis % 60_000L) / 1000.0)

    private fun fitName(raw: String): String {
        val upper = raw.uppercase(Locale.ROOT)
        text.typeface = displayFont
        text.textSkewX = 0f
        text.isFakeBoldText = false
        text.textSize = NAME_TEXT_SIZE
        val count = text.breakText(upper, true, NAME_MAX_WIDTH, null)
        return if (count >= upper.length) upper else upper.substring(0, count).trimEnd()
    }

    private fun fitTextSize(paint: Paint, value: String, size: Float, maxWidth: Float) {
        paint.textSize = size
        val width = paint.measureText(value)
        if (width > maxWidth && width > 0f) paint.textSize = size * maxWidth / width
    }

    private fun positionLabel(value: Int): String =
        if (value in POSITION_LABELS.indices) POSITION_LABELS[value] else value.toString()

    private fun font(path: String, fallback: Typeface): Typeface =
        runCatching { Typeface.createFromAsset(context.assets, path) }.getOrDefault(fallback)
}
