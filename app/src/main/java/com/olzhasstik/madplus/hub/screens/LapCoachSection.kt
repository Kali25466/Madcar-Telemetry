package com.olzhasstik.madplus.hub.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olzhasstik.madplus.hub.data.LapCoach
import com.olzhasstik.madplus.hub.data.LapTraceSample
import com.olzhasstik.madplus.hub.theme.HubAmber
import com.olzhasstik.madplus.hub.theme.HubCard
import com.olzhasstik.madplus.hub.theme.HubGreen
import com.olzhasstik.madplus.hub.theme.HubTextPrimary
import com.olzhasstik.madplus.hub.theme.HubTextSecondary
import com.olzhasstik.madplus.hub.theme.HubTextTertiary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private val YouColor = Color(0xFFEB5964)
private val ReferenceColor = Color(0xFFFF982D)
private val ChartBackground = Color(0xFF14161C)

/**
 * Corner-by-corner coaching: where the lap loses time to the reference and what to change, with
 * the racing lines and the brake, throttle and speed traces of each corner side by side.
 */
@Composable
fun LapCoachSection(
    mine: List<LapTraceSample>,
    reference: List<LapTraceSample>,
    trackLengthM: Float?,
    label: String,
) {
    val result by produceState<LapCoach.Report?>(null, mine, reference, trackLengthM) {
        value = withContext(Dispatchers.Default) {
            runCatching { LapCoach.analyze(mine, reference, trackLengthM) }.getOrNull()
        }
    }
    var showAll by remember(mine, reference) { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HubCard {
            Text("COACH", color = HubGreen, fontWeight = FontWeight.Black, fontSize = 13.sp)
            Text(label, color = HubTextSecondary, fontSize = 12.sp)
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).clip(RoundedCornerShape(5.dp)).background(YouColor))
                Text("  You", color = HubTextSecondary, fontSize = 11.sp)
                Spacer(Modifier.width(14.dp))
                Box(Modifier.size(9.dp).clip(RoundedCornerShape(5.dp)).background(ReferenceColor))
                Text("  Reference", color = HubTextSecondary, fontSize = 11.sp)
            }
            val report = result
            when {
                report == null -> Text("Reading the two laps…", color = HubTextTertiary, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                report.corners.isEmpty() -> Text(
                    "No corner stands out. Your lap is within a few hundredths of the reference in every corner.",
                    color = HubTextSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp),
                )
                else -> {
                    val gap = report.totalDeltaSeconds
                    val listed = report.corners.sumOf { it.lossSeconds.toDouble() }.toFloat()
                    Text(
                        (if (gap >= 0f) "You are ${"%.2f".format(gap)} s slower over the lap. " else "You are ${"%.2f".format(-gap)} s faster over the lap. ") +
                            "The corners below cost ${"%.2f".format(listed)} s, biggest first.",
                        color = HubTextPrimary, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
        val report = result
        if (report != null) {
            val visible = if (showAll) report.corners else report.corners.take(3)
            visible.forEachIndexed { rank, corner -> CornerCard(rank + 1, corner, report) }
            if (report.corners.size > 3 && !showAll) {
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF1E1E27))
                        .clickable { showAll = true }.padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("Show ${report.corners.size - 3} more corners", color = HubTextSecondary, fontSize = 13.sp) }
            }
        }
    }
}

@Composable
private fun CornerCard(rank: Int, corner: LapCoach.Corner, report: LapCoach.Report) {
    HubCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(24.dp).clip(RoundedCornerShape(12.dp)).background(ReferenceColor),
                contentAlignment = Alignment.Center,
            ) { Text("$rank", color = Color.Black, fontWeight = FontWeight.Black, fontSize = 12.sp) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("CORNER ${corner.number}", color = HubTextPrimary, fontWeight = FontWeight.Black, fontSize = 14.sp)
                Text("${corner.lapPercent}% into the lap", color = HubTextTertiary, fontSize = 11.sp)
            }
            Text("-${"%.2f".format(corner.lossSeconds)} s", color = YouColor, fontWeight = FontWeight.Black, fontSize = 16.sp)
        }
        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            corner.advice.forEach { line ->
                Row {
                    Text("›  ", color = ReferenceColor, fontWeight = FontWeight.Black, fontSize = 13.sp)
                    Text(line, color = HubTextPrimary, fontSize = 13.sp)
                }
            }
        }
        CornerMap(corner, report, Modifier.padding(top = 10.dp))
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MiniChart(
                "Braking", report.mine.brake, report.ref.brake, corner, 0f, 1f, corner.refBrakeOnset,
                "peak ${(corner.myPeakBrake * 100).toInt()}% · ref ${(corner.refPeakBrake * 100).toInt()}%",
                Modifier.weight(1f),
            )
            MiniChart(
                "Throttle", report.mine.throttle, report.ref.throttle, corner, 0f, 1f, corner.refPickup,
                pickupCaption(corner, report.lengthM),
                Modifier.weight(1f),
            )
            val lo = (corner.start - 15..corner.end + 15).let { range ->
                var v = Float.MAX_VALUE
                for (q in max(0, range.first)..min(LapCoach.N - 1, range.last)) v = min(v, min(report.mine.speed[q], report.ref.speed[q]))
                v
            }
            val hi = (corner.start - 15..corner.end + 15).let { range ->
                var v = 0f
                for (q in max(0, range.first)..min(LapCoach.N - 1, range.last)) v = max(v, max(report.mine.speed[q], report.ref.speed[q]))
                v
            }
            MiniChart(
                "Speed", report.mine.speed, report.ref.speed, corner, lo, max(hi, lo + 1f), corner.apex,
                "min ${corner.myMinSpeed.toInt()} · ref ${corner.refMinSpeed.toInt()} km/h",
                Modifier.weight(1f),
            )
        }
    }
}

private fun pickupCaption(corner: LapCoach.Corner, lengthM: Float?): String {
    val m = corner.myPickup
    val r = corner.refPickup
    if (m == null || r == null) return "no pickup"
    val d = m - r
    val amount = if (lengthM != null) "${(abs(d) / (LapCoach.N - 1f) * lengthM).toInt()} m" else "${abs(d)}‰"
    return when {
        d > 0 -> "you $amount later"
        d < 0 -> "you $amount earlier"
        else -> "same point"
    }
}

@Composable
private fun CornerMap(corner: LapCoach.Corner, report: LapCoach.Report, modifier: Modifier) {
    Box(modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(12.dp)).background(ChartBackground)) {
        Canvas(Modifier.fillMaxWidth().height(150.dp)) {
            val from = max(0, corner.start - 60)
            val to = min(LapCoach.N - 1, corner.end + 40)
            var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
            var minZ = Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
            for (c in listOf(report.mine, report.ref)) for (q in from..to) {
                minX = min(minX, c.x[q]); maxX = max(maxX, c.x[q])
                minZ = min(minZ, c.z[q]); maxZ = max(maxZ, c.z[q])
            }
            val pad = 16.dp.toPx()
            val rx = max(maxX - minX, 1f)
            val rz = max(maxZ - minZ, 1f)
            val scale = min((size.width - 2 * pad) / rx, (size.height - 2 * pad) / rz)
            val ox = (size.width - rx * scale) / 2f
            val oy = (size.height - rz * scale) / 2f
            fun point(c: LapCoach.Channels, q: Int) = Offset(ox + (c.x[q] - minX) * scale, oy + (maxZ - c.z[q]) * scale)
            fun line(c: LapCoach.Channels, a: Int, b: Int): Path {
                val path = Path()
                for (q in a..b) {
                    val o = point(c, q)
                    if (q == a) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
                }
                return path
            }
            val style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val zone = Stroke(8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawPath(line(report.ref, from, to), ReferenceColor.copy(alpha = 0.55f), style = style)
            drawPath(line(report.mine, from, to), YouColor.copy(alpha = 0.55f), style = style)
            drawPath(line(report.ref, corner.start, corner.end), HubAmber.copy(alpha = 0.22f), style = zone)
            drawPath(line(report.ref, corner.start, corner.end), ReferenceColor, style = style)
            drawPath(line(report.mine, corner.start, corner.end), YouColor, style = style)
            corner.refBrakeOnset?.let { drawCircle(ReferenceColor, 5.dp.toPx(), point(report.ref, it)) }
            corner.myBrakeOnset?.let { drawCircle(YouColor, 5.dp.toPx(), point(report.mine, it)) }
        }
    }
}

@Composable
private fun MiniChart(
    title: String,
    mine: FloatArray,
    ref: FloatArray,
    corner: LapCoach.Corner,
    minV: Float,
    maxV: Float,
    marker: Int?,
    caption: String,
    modifier: Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, color = HubTextSecondary, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        Box(Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(10.dp)).background(ChartBackground)) {
            Canvas(Modifier.fillMaxWidth().height(96.dp)) {
                val from = max(0, corner.start - 15)
                val to = min(LapCoach.N - 1, corner.end + 15)
                val span = max(to - from, 1)
                fun px(q: Int) = (q - from).toFloat() / span * size.width
                drawRect(
                    HubAmber.copy(alpha = 0.18f),
                    Offset(px(corner.start), 0f),
                    Size(px(corner.end) - px(corner.start), size.height),
                )
                marker?.let {
                    drawLine(
                        Color.White.copy(alpha = 0.5f), Offset(px(it), 0f), Offset(px(it), size.height),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
                    )
                }
                series(ref, from, to, minV, maxV, ReferenceColor)
                series(mine, from, to, minV, maxV, YouColor)
            }
        }
        Text(caption, color = HubTextTertiary, fontSize = 10.sp)
    }
}

private fun DrawScope.series(values: FloatArray, from: Int, to: Int, minV: Float, maxV: Float, color: Color) {
    val span = max(to - from, 1)
    val range = max(maxV - minV, 1e-3f)
    val inset = 4.dp.toPx()
    val path = Path()
    for (q in from..to) {
        val x = (q - from).toFloat() / span * size.width
        val y = size.height - inset - ((values[q] - minV) / range).coerceIn(0f, 1f) * (size.height - 2 * inset)
        if (q == from) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(path, color, style = Stroke(1.8f.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}
