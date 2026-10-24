package com.olzhasstik.madplus.hub.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olzhasstik.madplus.hub.data.DriverDna
import com.olzhasstik.madplus.hub.data.LapTraceStore
import com.olzhasstik.madplus.hub.data.SessionHistory
import com.olzhasstik.madplus.hub.theme.HubBackground
import com.olzhasstik.madplus.hub.theme.HubGreen
import com.olzhasstik.madplus.hub.theme.HubSurface
import com.olzhasstik.madplus.hub.theme.HubTextPrimary
import com.olzhasstik.madplus.hub.theme.HubTextSecondary
import com.olzhasstik.madplus.hub.theme.HubTextTertiary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Driving-style profile from the laps saved on this phone, shown as a tab on the profile. Nothing is sent anywhere. */
@Composable
fun DriverDnaContent() {
    val context = LocalContext.current
    var loading by remember { mutableStateOf(true) }
    var dna by remember { mutableStateOf<DriverDna?>(null) }
    LaunchedEffect(Unit) {
        dna = withContext(Dispatchers.IO) {
            runCatching { DriverDna.compute(LapTraceStore.all(context), SessionHistory(context).all()) }.getOrNull()
        }
        loading = false
    }

    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val result = dna
        if (result == null) {
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(HubSurface).padding(20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (loading) "Reading your laps…"
                    else "Not enough laps yet. Complete some clean laps with Mad+ running and your profile builds from them.",
                    color = HubTextSecondary, fontSize = 13.sp,
                )
            }
        } else {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(HubSurface).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(result.archetype.uppercase(), color = HubGreen, fontWeight = FontWeight.Black, fontSize = 20.sp)
                Text(result.archetypeLine, color = HubTextSecondary, fontSize = 13.sp)
                result.growth?.let { Text(it, color = HubTextTertiary, fontSize = 12.sp) }
            }

            Radar(result.axes)

            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(HubSurface).padding(vertical = 6.dp),
            ) {
                result.axes.forEach { axis ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(axis.label, color = HubTextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            Text(axis.score?.toString() ?: "–", color = HubGreen, fontWeight = FontWeight.Black, fontSize = 15.sp)
                        }
                        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.08f))) {
                            Box(Modifier.fillMaxWidth((axis.score ?: 0) / 100f).height(4.dp).background(HubGreen))
                        }
                        Text(axis.value, color = HubTextSecondary, fontSize = 12.sp)
                        Text(axis.explanation, color = HubTextTertiary, fontSize = 11.sp)
                    }
                }
            }

            Text(
                "Built from ${result.laps} saved best laps on ${result.tracks} track${if (result.tracks == 1) "" else "s"} " +
                    "(${(result.totalSeconds / 60f).toInt()} min of driving). Scores are on a rough scale and describe how you drive when pushing. " +
                    "They are not a ranking.",
                color = HubTextTertiary, fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun Radar(axes: List<DriverDna.Axis>) {
    Box(Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(22.dp)).background(HubSurface)) {
        Canvas(Modifier.fillMaxSize()) {
            val n = axes.size
            val cx = size.width / 2f
            val cy = size.height / 2f
            val radius = min(size.width / 2f - 84.dp.toPx(), size.height / 2f - 34.dp.toPx())
            fun point(i: Int, fraction: Float): Offset {
                val angle = (-Math.PI / 2 + 2 * Math.PI * i / n).toFloat()
                return Offset(cx + cos(angle) * radius * fraction, cy + sin(angle) * radius * fraction)
            }
            for (ring in listOf(0.25f, 0.5f, 0.75f, 1f)) {
                val path = Path()
                for (i in 0 until n) {
                    val p = point(i, ring)
                    if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                }
                path.close()
                drawPath(path, Color.White.copy(alpha = 0.10f), style = Stroke(1.dp.toPx()))
            }
            for (i in 0 until n) drawLine(Color.White.copy(alpha = 0.10f), Offset(cx, cy), point(i, 1f), strokeWidth = 1.dp.toPx())

            val shape = Path()
            axes.forEachIndexed { i, axis ->
                val p = point(i, (axis.score ?: 0) / 100f)
                if (i == 0) shape.moveTo(p.x, p.y) else shape.lineTo(p.x, p.y)
            }
            shape.close()
            drawPath(shape, HubGreen.copy(alpha = 0.28f))
            drawPath(shape, HubGreen, style = Stroke(2.dp.toPx()))
            axes.forEachIndexed { i, axis ->
                drawCircle(HubGreen, 3.5f.dp.toPx(), point(i, (axis.score ?: 0) / 100f))
            }

            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textSize = 10.sp.toPx()
                textAlign = android.graphics.Paint.Align.CENTER
                isFakeBoldText = true
            }
            axes.forEachIndexed { i, axis ->
                val p = point(i, 1f)
                val dx = (p.x - cx) / radius
                // Labels on the sides start after the corner or end before it, so they never sit on the dots.
                paint.textAlign = when {
                    dx > 0.3f -> android.graphics.Paint.Align.LEFT
                    dx < -0.3f -> android.graphics.Paint.Align.RIGHT
                    else -> android.graphics.Paint.Align.CENTER
                }
                val gap = 10.dp.toPx()
                val tx = when {
                    dx > 0.3f -> p.x + gap
                    dx < -0.3f -> p.x - gap
                    else -> p.x
                }
                val ty = when {
                    p.y < cy - radius * 0.9f -> p.y - gap
                    p.y > cy + radius * 0.9f -> p.y + gap + 8.dp.toPx()
                    else -> p.y + 4.dp.toPx()
                }
                drawIntoCanvas { it.nativeCanvas.drawText(axis.label, tx, ty, paint) }
            }
        }
    }
}
