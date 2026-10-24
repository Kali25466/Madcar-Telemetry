package com.olzhasstik.madplus.hub.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.olzhasstik.madplus.hub.data.Track3D
import com.olzhasstik.madplus.hub.data.Track3DScene
import com.olzhasstik.madplus.hub.data.Track3DStore
import com.olzhasstik.madplus.hub.theme.HubBorder
import com.olzhasstik.madplus.hub.theme.HubGreen
import com.olzhasstik.madplus.hub.theme.HubSurface
import com.olzhasstik.madplus.hub.theme.HubTextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private const val DEFAULT_TILT_DEG = 58f
private const val MIN_TILT_DEG = 8f
private const val MAX_TILT_DEG = 86f
private const val SPIN_DEG_PER_SEC = 7f

private fun smooth(x: Float, a: Float, b: Float): Float {
    val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun lerpColor(a: Color, b: Color, t: Float) = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
)

// Yumusak, cizgi film tonlari: acik lacivert asfalt, pastel kerb, mint lazer kenar
private val AsphaltLow = Color(0xFF2A2B38)
private val AsphaltHigh = Color(0xFF3A3C4D)
private val PitLaneColor = Color(0xFF3F465C)
private val BoxWallA = Color(0xFF8A93B4)
private val BoxWallB = Color(0xFF727B9C)
private val BoxRoof = Color(0xFFB4BCD8)
private val KerbRed = Color(0xFFE8666B)
private val KerbWhite = Color(0xFFF2F2F7)
private val LaserCore = Color(0xFF3FD0BC)
private val DotColor = Color(0xFFB7C2DA)
private val SectorPurple = Color(0xFF8B5CF6)

/**
 * Pist haritasi karti. Dokununca 2D cizgi, koyu asfalt + kerb'li 3D seride donusur.
 * Tek parmak: saga/sola surukle = dondur, yukari/asagi = egimi degistir.
 * Iki parmak: sikistir/ac = yakinlastir, birlikte kaydir = pisti oynat.
 * Tek dokunus kartı kapatir. 3D verisi olmayan pistlerde eskisi gibi sadece 2D cizgi.
 */
@Composable
fun TrackMapCard(
    trackId: String,
    outlineVariant: Int,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var data by remember(trackId) { mutableStateOf<Track3D?>(null) }
    var expanded by remember(trackId) { mutableStateOf(false) }

    LaunchedEffect(trackId) {
        data = if (Track3DStore.available(trackId)) {
            withContext(Dispatchers.IO) { runCatching { Track3DStore.load(context, trackId) }.getOrNull() }
        } else null
    }
    val scene = remember(data) { data?.let { Track3DScene(it) } }
    val can3d = scene != null

    val tState = animateFloatAsState(
        targetValue = if (expanded && can3d) 1f else 0f,
        animationSpec = tween(durationMillis = 1100, easing = FastOutSlowInEasing),
        label = "track3d",
    )
    val t = tState.value
    val yaw = remember(trackId) { Animatable(0f) }
    val tilt = remember(trackId) { Animatable(DEFAULT_TILT_DEG) }
    val zoom = remember(trackId) { Animatable(1f) }
    val panX = remember(trackId) { Animatable(0f) }
    val panY = remember(trackId) { Animatable(0f) }
    var touching by remember(trackId) { mutableStateOf(false) }

    // Acikken (dokunmuyorsan) yavasca doner; kapanirken en yakin tam turda durup 2D cizgiyle hizalanir.
    LaunchedEffect(expanded, can3d) {
        if (expanded && can3d) {
            var last = 0L
            while (true) {
                val now = withFrameNanos { it }
                // acilis animasyonu bitene kadar ve parmak ekrandayken donmesin
                if (last != 0L && tState.value > 0.6f && !touching) {
                    yaw.snapTo(yaw.value + (now - last) / 1_000_000_000f * SPIN_DEG_PER_SEC)
                }
                last = now
            }
        } else {
            val spec = tween<Float>(durationMillis = 800, easing = FastOutSlowInEasing)
            scope.launch { zoom.animateTo(1f, spec) }
            scope.launch { panX.animateTo(0f, spec) }
            scope.launch { panY.animateTo(0f, spec) }
            scope.launch { tilt.animateTo(DEFAULT_TILT_DEG, spec) }
            val target = (yaw.value / 360f).roundToInt() * 360f
            yaw.animateTo(target, tween(durationMillis = 900, easing = FastOutSlowInEasing))
            yaw.snapTo(0f)
        }
    }

    val shape = RoundedCornerShape(16.dp)
    val heightDp = (190f + 190f * t).dp
    val outlineAlpha = 1f - smooth(t, 0f, 0.3f)
    val sceneAlpha = smooth(t, 0.05f, 0.45f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(heightDp)
            .clip(shape)
            .background(HubSurface)
            .border(1.dp, HubBorder, shape)
            .clickable(
                enabled = can3d,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { expanded = !expanded }
            .pointerInput(expanded) {
                if (!expanded) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    touching = true
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val pressed = event.changes.count { it.pressed }
                        if (pressed >= 2) {
                            // iki parmak: yakinlastir + pisti oynat
                            val z = event.calculateZoom()
                            val pan = event.calculatePan()
                            if (z != 1f || pan != Offset.Zero) {
                                scope.launch {
                                    zoom.snapTo((zoom.value * z).coerceIn(0.5f, 6f))
                                    panX.snapTo(panX.value + pan.x)
                                    panY.snapTo(panY.value + pan.y)
                                }
                            }
                        } else if (pressed == 1) {
                            // tek parmak: dondur (yatay) + egimi degistir (dikey)
                            val c = event.changes.firstOrNull { it.pressed }
                            if (c != null) {
                                val d = c.position - c.previousPosition
                                if (d != Offset.Zero) {
                                    scope.launch {
                                        yaw.snapTo(yaw.value + d.x * 0.35f)
                                        tilt.snapTo((tilt.value - d.y * 0.25f).coerceIn(MIN_TILT_DEG, MAX_TILT_DEG))
                                    }
                                }
                            }
                        }
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    } while (event.changes.any { it.pressed })
                    touching = false
                }
            },
    ) {
        if (outlineAlpha > 0.01f) {
            TrackOutline(
                variant = outlineVariant,
                trackId = trackId,
                showBothLines = true,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp)
                    .graphicsLayer { alpha = outlineAlpha },
            )
        }

        if (scene != null && sceneAlpha > 0.01f) {
            val path = remember { Path() }
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = sceneAlpha },
            ) {
                drawScene(
                    s = scene,
                    t = tState.value,
                    yawDeg = yaw.value,
                    tiltDeg = tilt.value,
                    zoom = zoom.value,
                    panX = panX.value,
                    panY = panY.value,
                    path = path,
                )
            }
        }

        if (can3d) {
            Text(
                text = "3D",
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .graphicsLayer { alpha = 1f - smooth(t, 0f, 0.3f) }
                    .clip(RoundedCornerShape(8.dp))
                    .background(HubGreen.copy(alpha = 0.16f))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                color = HubGreen,
                style = MaterialTheme.typography.labelMedium,
            )
            Text(
                text = "1 finger: rotate · tilt   2 fingers: zoom · move   tap: close",
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 10.dp)
                    .graphicsLayer { alpha = smooth(t, 0.7f, 1f) },
                color = HubTextSecondary,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

private fun DrawScope.drawScene(
    s: Track3DScene,
    t: Float,
    yawDeg: Float,
    tiltDeg: Float,
    zoom: Float,
    panX: Float,
    panY: Float,
    path: Path,
) {
    val deg = PI.toFloat() / 180f
    val tilt = tiltDeg * t * deg          // t=0: tam ustten (2D cizgiyle ayni), t=1: secilen egim
    val yaw = yawDeg * deg
    val cy = cos(yaw); val sy = sin(yaw)
    val ct = cos(tilt); val st = sin(tilt)
    val tr = s.t
    val relief = tr.maxY
    // yukseklik abartisi: duz pistte buyutme, cok tepeli pistte ezilmesin
    val zs = if (relief > 0.5f) (0.06f * tr.radius / relief).coerceIn(1f, 4f) else 1f
    val hz = relief * zs

    val w = size.width; val h = size.height
    val extentV = tr.radius * ct + hz * st
    val scale = min(w * 0.5f / tr.radius, h * 0.5f / max(extentV, 1f)) * 0.88f * zoom
    val cx = w / 2f + panX
    val cyScreen = h / 2f + hz * st * scale * 0.5f + panY

    // Arka plan isigi
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(LaserCore.copy(alpha = 0.06f * t), Color.Transparent),
            center = Offset(w / 2f, h / 2f),
            radius = max(w, h) * 0.6f,
        ),
        radius = max(w, h) * 0.6f,
        center = Offset(w / 2f, h / 2f),
    )

    // Noktali zemin (y=0): dunyaya sabit, pistle birlikte doner/yakinlasir; uzaga gittikce silikles
    run {
        val step = tr.radius / 10f
        val half = 24
        val nearPts = ArrayList<Offset>(1200)
        val farPts = ArrayList<Offset>(1200)
        for (gi in -half..half) {
            for (gj in -half..half) {
                val x = gi * step; val z = gj * step
                val xr = x * cy - z * sy
                val zr = x * sy + z * cy
                val px = cx + xr * scale
                val py = cyScreen + zr * ct * scale
                if (px < -8f || px > w + 8f || py < -8f || py > h + 8f) continue
                val d = max(kotlin.math.abs(gi), kotlin.math.abs(gj))
                if (d <= 12) nearPts.add(Offset(px, py)) else farPts.add(Offset(px, py))
            }
        }
        val dotW = 1.8.dp.toPx()
        drawPoints(farPts, PointMode.Points, DotColor.copy(alpha = 0.10f * t), strokeWidth = dotW, cap = StrokeCap.Round)
        drawPoints(nearPts, PointMode.Points, DotColor.copy(alpha = 0.26f * t), strokeWidth = dotW, cap = StrokeCap.Round)
    }

    // Cizilerek belirme: seri baslangictan sonuna dogru uzar.
    val reveal = smooth(t, 0.1f, 0.85f)
    val n = tr.n
    val maxSample = (reveal * n).toInt()

    val m = s.count
    val sx = FloatArray(m * 4)
    val sY = FloatArray(m * 4)
    val keys = LongArray(m)
    var visible = 0
    for (p in 0 until m) {
        if (s.sample[p] >= maxSample) continue
        var depth = 0f
        for (k in 0 until 4) {
            val o = p * 12 + k * 3
            val x = s.corners[o]; val z = s.corners[o + 1]; val y = s.corners[o + 2] * zs
            val xr = x * cy - z * sy
            val zr = x * sy + z * cy
            sx[p * 4 + k] = cx + xr * scale
            sY[p * 4 + k] = cyScreen + (zr * ct - y * st) * scale
            depth += zr * st + y * ct
        }
        val bits = java.lang.Float.floatToIntBits(depth * 0.25f)
        val ordered = if (bits < 0) bits xor 0x7fffffff else bits
        keys[visible++] = (ordered.toLong() shl 32) or p.toLong()
    }
    java.util.Arrays.sort(keys, 0, visible)   // uzaktan yakina

    val seam = Stroke(width = 1.4f, join = StrokeJoin.Round)
    val glowW = 3.2.dp.toPx()
    val laserW = 1.1.dp.toPx()
    val ballR = 2.4.dp.toPx()
    for (q in 0 until visible) {
        val p = (keys[q] and 0xffffffffL).toInt()
        if (s.kind[p] == 3) {
            val a = Offset(sx[p * 4], sY[p * 4])
            val b = Offset(sx[p * 4 + 1], sY[p * 4 + 1])
            drawLine(LaserCore.copy(alpha = 0.10f), a, b, strokeWidth = glowW, cap = StrokeCap.Round)
            drawLine(LaserCore.copy(alpha = 0.85f), a, b, strokeWidth = laserW, cap = StrokeCap.Round)
            // yere degen noktada kucuk top
            drawCircle(LaserCore.copy(alpha = 0.18f), radius = ballR * 2.2f, center = b)
            drawCircle(LaserCore, radius = ballR, center = b)
            continue
        }
        path.reset()
        path.moveTo(sx[p * 4], sY[p * 4])
        path.lineTo(sx[p * 4 + 1], sY[p * 4 + 1])
        path.lineTo(sx[p * 4 + 2], sY[p * 4 + 2])
        path.lineTo(sx[p * 4 + 3], sY[p * 4 + 3])
        path.close()
        when (s.kind[p]) {
            0 -> {
                val c = lerpColor(AsphaltLow, AsphaltHigh, s.heightFrac[p])
                drawPath(path, c)
                drawPath(path, c, style = seam)   // parcalar arasi ince cizgileri kapatir
            }
            1 -> drawPath(path, KerbRed)
            2 -> drawPath(path, KerbWhite)
            4 -> { drawPath(path, PitLaneColor); drawPath(path, PitLaneColor, style = seam) }
            5 -> { drawPath(path, BoxWallA); drawPath(path, BoxWallA, style = seam) }
            6 -> { drawPath(path, BoxWallB); drawPath(path, BoxWallB, style = seam) }
            else -> { drawPath(path, BoxRoof); drawPath(path, BoxRoof, style = seam) }
        }
    }

    // Start/bitis cizgisi (mor)
    if (maxSample >= 2) {
        val ends = FloatArray(4)
        var k = 0
        for (side in 0..1) {
            val x = if (side == 0) tr.lx[0] else tr.rx[0]
            val z = if (side == 0) tr.lz[0] else tr.rz[0]
            val y = (tr.y[0] + 0.4f) * zs
            val xr = x * cy - z * sy
            val zr = x * sy + z * cy
            ends[k++] = cx + xr * scale
            ends[k++] = cyScreen + (zr * ct - y * st) * scale
        }
        drawLine(SectorPurple, Offset(ends[0], ends[1]), Offset(ends[2], ends[3]), strokeWidth = 4f, cap = StrokeCap.Round)
    }
}
