package com.olzhasstik.madplus.hub.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.min

/**
 * Mad+ Rating seviye renkleri: L1 gri, L2-3 yesil, L4-7 sari, L8-9 turuncu, L10 kirmizi.
 */
object LevelTier {
    val Grey = Color(0xFFD1D5DB)
    val Green = Color(0xFF22C55E)
    val Yellow = Color(0xFFFACC15)
    val Orange = Color(0xFFFB923C)
    val Red = Color(0xFFEF4444)

    fun color(level: Int): Color = when {
        level <= 1 -> Grey
        level <= 3 -> Green
        level <= 7 -> Yellow
        level <= 9 -> Orange
        else -> Red
    }
}

/** Butun seviyelerin rozetleri ve puan araliklari (Leaderboard'da aciklama olarak). */
@Composable
fun LevelLegend(modifier: Modifier = Modifier) {
    val rows = listOf(
        Triple(10, true, "Level 10 + top 10 drivers"),
        Triple(10, false, "2001+"),
        Triple(9, false, "1751 – 2000"),
        Triple(8, false, "1531 – 1750"),
        Triple(7, false, "1351 – 1530"),
        Triple(6, false, "1201 – 1350"),
        Triple(5, false, "1051 – 1200"),
        Triple(4, false, "901 – 1050"),
        Triple(3, false, "751 – 900"),
        Triple(2, false, "501 – 750"),
        Triple(1, false, "100 – 500"),
    )
    androidx.compose.foundation.layout.Column(
        modifier,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
    ) {
        rows.forEach { (level, challenger, range) ->
            androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                LevelBadge(level = level, challenger = challenger, size = 38.dp)
                androidx.compose.foundation.layout.Spacer(Modifier.size(12.dp))
                androidx.compose.foundation.layout.Column {
                    Text(
                        if (challenger) "Challenger" else "Level $level",
                        color = if (challenger) LevelTier.Red else LevelTier.color(level),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(range, color = Color(0xFF9CA3AF), fontSize = 12.sp)
                }
            }
        }
    }
}

private const val START_ANGLE = 135f   // sol alt
private const val SWEEP = 270f         // devir saati kadrani
private const val SEGMENTS = 10
private const val GAP_DEG = 5f

/**
 * Seviye rozeti: devir saati (takometre) kadrani, Canvas ile cizilir.
 * 10 bolum var, seviye kadar bolum yanar; ortada seviye numarasi.
 * Challenger (Level 10 + ilk 10): butun bolumler kirmizi, ortada numara yerine
 * tac, arkada rev-limiter gibi atan kirmizi parlama.
 */
@Composable
fun LevelBadge(
    level: Int,
    modifier: Modifier = Modifier,
    challenger: Boolean = false,
    size: Dp = 40.dp,
    animate: Boolean = true,
) {
    val lv = level.coerceIn(1, 10)
    val tint = if (challenger) LevelTier.Red else LevelTier.color(lv)
    val target = if (challenger) SEGMENTS.toFloat() else lv.toFloat()

    val fill = remember(lv, challenger) { Animatable(if (animate) 0f else target) }
    LaunchedEffect(lv, challenger) {
        fill.animateTo(target, tween(durationMillis = 700, easing = FastOutSlowInEasing))
    }

    val glow = if (challenger) {
        val pulse = rememberInfiniteTransition(label = "challenger")
        pulse.animateFloat(
            initialValue = 0.2f,
            targetValue = 0.65f,
            animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
            label = "glow",
        ).value
    } else 0f

    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val d = min(this.size.width, this.size.height)
            val cx = this.size.width / 2f
            val cy = this.size.height / 2f
            val stroke = d * 0.11f
            val inset = stroke / 2f + d * 0.07f
            val arcSize = Size(d - inset * 2f, d - inset * 2f)
            val topLeft = Offset(cx - d / 2f + inset, cy - d / 2f + inset)

            // Zemin + ince cerceve
            drawCircle(Color(0xFF0D0E11), radius = d / 2f)
            if (challenger) drawCircle(LevelTier.Red.copy(alpha = glow * 0.35f), radius = d / 2f)
            drawCircle(
                Color.White.copy(alpha = 0.08f),
                radius = d / 2f - 0.5.dp.toPx(),
                style = Stroke(width = 1.dp.toPx()),
            )

            // Kadran bolumleri
            val seg = SWEEP / SEGMENTS
            val lit = fill.value
            for (i in 0 until SEGMENTS) {
                val start = START_ANGLE + i * seg + GAP_DEG / 2f
                val sweep = seg - GAP_DEG
                drawArc(
                    color = Color.White.copy(alpha = 0.09f),
                    startAngle = start, sweepAngle = sweep, useCenter = false,
                    topLeft = topLeft, size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Butt),
                )
                val amount = (lit - i).coerceIn(0f, 1f)
                if (amount > 0f) {
                    drawArc(
                        color = tint,
                        startAngle = start, sweepAngle = sweep * amount, useCenter = false,
                        topLeft = topLeft, size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Butt),
                    )
                }
            }

            if (challenger) {
                // Tac: bes kose, altinda serit
                val w = d * 0.34f
                val h = d * 0.22f
                val top = cy - h * 0.62f
                val bottom = cy + h * 0.38f
                val crown = Path().apply {
                    moveTo(cx - w / 2f, bottom)
                    lineTo(cx - w / 2f, top + h * 0.12f)
                    lineTo(cx - w / 4f, cy - h * 0.05f)
                    lineTo(cx, top)
                    lineTo(cx + w / 4f, cy - h * 0.05f)
                    lineTo(cx + w / 2f, top + h * 0.12f)
                    lineTo(cx + w / 2f, bottom)
                    close()
                }
                drawPath(crown, LevelTier.Red)
                drawRect(
                    LevelTier.Red,
                    topLeft = Offset(cx - w / 2f, bottom + d * 0.035f),
                    size = Size(w, d * 0.055f),
                )
            }
        }
        if (!challenger) {
            Text(
                text = lv.toString(),
                color = tint,
                // "10" iki hane: kadrana tasmasin diye biraz kucuk
                fontSize = (size.value * if (lv >= 10) 0.27f else 0.34f).sp,
                fontWeight = FontWeight.Black,
            )
        }
    }
}
