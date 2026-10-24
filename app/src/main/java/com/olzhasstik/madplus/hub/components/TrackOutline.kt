package com.olzhasstik.madplus.hub.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.olzhasstik.madplus.hub.data.RealTrackShape
import com.olzhasstik.madplus.hub.data.realTrackShapes
import com.olzhasstik.madplus.hub.debug.CrashLogger

private val variants: List<List<Offset>> = listOf(
    listOf(
        Offset(0.15f, 0.50f), Offset(0.20f, 0.25f), Offset(0.40f, 0.12f),
        Offset(0.60f, 0.15f), Offset(0.65f, 0.30f), Offset(0.55f, 0.35f),
        Offset(0.60f, 0.45f), Offset(0.85f, 0.50f), Offset(0.80f, 0.75f),
        Offset(0.55f, 0.88f), Offset(0.30f, 0.85f), Offset(0.15f, 0.70f),
    ),
    listOf(
        Offset(0.10f, 0.60f), Offset(0.15f, 0.35f), Offset(0.35f, 0.15f),
        Offset(0.55f, 0.20f), Offset(0.50f, 0.40f), Offset(0.35f, 0.45f),
        Offset(0.40f, 0.55f), Offset(0.65f, 0.50f), Offset(0.85f, 0.60f),
        Offset(0.88f, 0.80f), Offset(0.60f, 0.90f), Offset(0.30f, 0.85f), Offset(0.15f, 0.75f),
    ),
    listOf(
        Offset(0.10f, 0.40f), Offset(0.12f, 0.20f), Offset(0.30f, 0.10f),
        Offset(0.50f, 0.15f), Offset(0.48f, 0.30f), Offset(0.35f, 0.32f),
        Offset(0.38f, 0.45f), Offset(0.70f, 0.40f), Offset(0.90f, 0.50f),
        Offset(0.85f, 0.70f), Offset(0.60f, 0.65f), Offset(0.55f, 0.80f),
        Offset(0.75f, 0.88f), Offset(0.60f, 0.95f), Offset(0.30f, 0.90f), Offset(0.15f, 0.70f),
    ),
)

private fun scale(pts: List<Offset>, w: Float, h: Float) = pts.map { Offset(it.x * w, it.y * h) }

private fun smoothedClosedPath(pts: List<Offset>, w: Float, h: Float): Path {
    val scaled = scale(pts, w, h)
    val path = Path()
    path.moveTo(scaled[0].x, scaled[0].y)
    for (i in scaled.indices) {
        val cur = scaled[i]
        val next = scaled[(i + 1) % scaled.size]
        val mid = Offset((cur.x + next.x) / 2f, (cur.y + next.y) / 2f)
        path.quadraticBezierTo(cur.x, cur.y, mid.x, mid.y)
    }
    path.close()
    return path
}

/**
 * Noktalarin TAM uzerinden gecen yumusak kapali egri (uniform Catmull-Rom -> kubik Bezier).
 * Gercek pist sinirlarinin sekli bozulmaz, sadece koseler yuvarlanir.
 */
private fun catmullRomClosed(p: List<Offset>): Path {
    val n = p.size
    val path = Path()
    if (n < 3) {
        if (n > 0) path.moveTo(p[0].x, p[0].y)
        for (i in 1 until n) path.lineTo(p[i].x, p[i].y)
        path.close()
        return path
    }
    path.moveTo(p[0].x, p[0].y)
    for (i in 0 until n) {
        val p0 = p[(i - 1 + n) % n]
        val p1 = p[i]
        val p2 = p[(i + 1) % n]
        val p3 = p[(i + 2) % n]
        path.cubicTo(
            p1.x + (p2.x - p0.x) / 6f, p1.y + (p2.y - p0.y) / 6f,
            p2.x - (p3.x - p1.x) / 6f, p2.y - (p3.y - p1.y) / 6f,
            p2.x, p2.y,
        )
    }
    path.close()
    return path
}

/** Yolun basindan [fraction] kadarini dondurur (cizilerek belirme animasyonu). */
private fun partial(path: Path, fraction: Float): Path {
    if (fraction >= 1f) return path
    val measure = PathMeasure()
    measure.setPath(path, false)
    val out = Path()
    measure.getSegment(0f, measure.length * fraction.coerceIn(0f, 1f), out, true)
    return out
}

@Composable
fun TrackOutline(
    variant: Int,
    modifier: Modifier = Modifier,
    color: Color = Color(0xFF00E676),
    strokeWidthDp: Float = 2f,
    trackId: String? = null,
    showBothLines: Boolean = false,
    innerColor: Color = Color(0xFF8B5CF6),
    /** Pist ekrana gelince kendini cizerek belirir. Varsayilan: detay gorunumunde acik. */
    animateDraw: Boolean = showBothLines,
) {
    val context = LocalContext.current

    val realShape: RealTrackShape? = trackId?.let { id ->
        try {
            val normalizedId = id.lowercase()
            realTrackShapes[normalizedId]
                ?: realTrackShapes[normalizedId.removeSuffix("-reverse")]
        } catch (t: Throwable) {
            CrashLogger.logHandled(context, "TrackOutline.realTrackShapes[$id]", t)
            null
        }
    }

    val draw = remember(trackId) { Animatable(if (animateDraw) 0f else 1f) }
    LaunchedEffect(trackId, animateDraw) {
        if (animateDraw) {
            draw.snapTo(0f)
            draw.animateTo(1f, tween(durationMillis = 1100, easing = FastOutSlowInEasing))
        }
    }

    Canvas(modifier = modifier) {
        try {
            val w = size.width
            val h = size.height
            val t = draw.value
            val lineStyle = Stroke(width = strokeWidthDp.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

            if (realShape != null) {
                drawPath(path = partial(catmullRomClosed(scale(realShape.outer, w, h)), t), color = color, style = lineStyle)
                if (showBothLines) {
                    // Ic cizgi biraz geriden gelsin.
                    val ti = ((t - 0.12f) / 0.88f).coerceIn(0f, 1f)
                    drawPath(path = partial(catmullRomClosed(scale(realShape.inner, w, h)), ti), color = innerColor, style = lineStyle)
                }
            } else {
                val pts = variants[variant % variants.size]
                drawPath(path = partial(smoothedClosedPath(pts, w, h), t), color = color, style = lineStyle)
            }
        } catch (t: Throwable) {
            CrashLogger.logHandled(context, "TrackOutline.draw(trackId=$trackId)", t)
        }
    }
}
