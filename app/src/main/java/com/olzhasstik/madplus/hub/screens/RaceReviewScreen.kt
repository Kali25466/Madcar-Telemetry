package com.olzhasstik.madplus.hub.screens

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olzhasstik.madplus.hub.state.IncidentFinder
import com.olzhasstik.madplus.hub.state.MadPlusState
import com.olzhasstik.madplus.hub.state.RaceRecorder
import com.olzhasstik.madplus.hub.telemetry.trackTimingRefs
import com.olzhasstik.madplus.hub.theme.HubBackground
import com.olzhasstik.madplus.hub.theme.HubGreen
import com.olzhasstik.madplus.hub.theme.HubSurface
import com.olzhasstik.madplus.hub.theme.HubTextPrimary
import com.olzhasstik.madplus.hub.theme.HubTextSecondary
import com.olzhasstik.madplus.hub.theme.HubTextTertiary
import com.olzhasstik.madplus.net.PhotonPlayerTracker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

private fun lineColor(car: RaceRecorder.CarLine): Color =
    if (car.local) HubGreen else Color.hsv((car.id * 47 % 360).toFloat(), 0.65f, 0.95f)

/** Index of the last sample at or before [timeMs], or -1 when the car had not been heard from yet. */
private fun indexAt(car: RaceRecorder.CarLine, timeMs: Int): Int {
    var lo = 0
    var hi = car.size - 1
    var found = -1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (car.t[mid] <= timeMs) { found = mid; lo = mid + 1 } else hi = mid - 1
    }
    return found
}

private fun mmss(ms: Int): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

private fun incidentColor(type: IncidentFinder.Type): Color = when (type) {
    IncidentFinder.Type.CONTACT -> Color(0xFFE5393A)
    IncidentFinder.Type.OFF_TRACK -> Color(0xFFE5A100)
    IncidentFinder.Type.STOPPED -> Color(0xFF3E8BE0)
}

private enum class LineMode(val label: String) { FULL("Full lines"), SO_FAR("Drawn so far"), TRAIL("Last 30 s") }

/**
 * Replays a recorded session: every driver's own line on the track, with a dot per car moving
 * along it. Runs entirely on this phone from what Mad+ recorded during the session.
 */
@Composable
fun RaceReviewScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val drivers = PhotonPlayerTracker.shared.state.collectAsState().value.drivers
    val saved = remember { RaceRecorder.saved(context) }
    val liveAvailable = MadPlusState.hasTelemetry && RaceRecorder.hasData
    val choices = remember(liveAvailable, saved) {
        buildList {
            if (liveAvailable) add(RaceRecorder.Entry(RaceRecorder.CURRENT_KEY, "Current session", null))
            addAll(saved)
        }
    }
    var picked by remember { mutableIntStateOf(0) }
    var review by remember { mutableStateOf<RaceRecorder.Review?>(null) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(picked, choices) {
        loading = true
        val entry = choices.getOrNull(picked)
        review = if (entry == null) null else withContext(Dispatchers.IO) {
            if (entry.file == null) {
                RaceRecorder.current(MadPlusState.lapTrackerTrackId) { id -> drivers[id]?.label ?: "Driver $id" }
            } else RaceRecorder.load(entry.file)
        }
        loading = false
    }

    Column(
        Modifier.fillMaxSize().background(HubBackground).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(18.dp)).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = HubTextPrimary)
            }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text("RACE REVIEW", color = HubTextPrimary, fontWeight = FontWeight.Black, fontSize = 18.sp)
                Text(
                    review?.trackId?.replace('-', ' ')?.replaceFirstChar { it.uppercase() } ?: "Every driver on their own line",
                    color = HubTextTertiary, fontSize = 12.sp,
                )
            }
        }

        if (choices.size > 1) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                choices.forEachIndexed { i, entry ->
                    Chip(entry.label, picked == i) { picked = i }
                }
            }
        }

        val data = review
        if (data == null) {
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(HubSurface).padding(20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (loading) "Loading…"
                    else "No race saved yet. Mad+ records every driver while a session runs; when the session ends it shows up here.",
                    color = HubTextSecondary, fontSize = 13.sp,
                )
            }
        } else {
            ReviewBody(data)
        }
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(14.dp))
            .background(if (selected) HubGreen else HubSurface)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(text, color = if (selected) Color.Black else HubTextSecondary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
}

@Composable
private fun ReviewBody(data: RaceRecorder.Review) {
    val total = max(data.durationMs, 1)
    var t by remember(data) { mutableFloatStateOf(total.toFloat()) }
    var playing by remember(data) { mutableStateOf(false) }
    var speed by remember(data) { mutableIntStateOf(4) }
    var mode by remember(data) { mutableStateOf(LineMode.FULL) }
    var focus by remember(data) { mutableStateOf<Set<Int>>(emptySet()) }
    var marker by remember(data) { mutableStateOf<IncidentFinder.Incident?>(null) }
    val incidents by produceState(emptyList<IncidentFinder.Incident>(), data) {
        value = withContext(Dispatchers.Default) { IncidentFinder.find(data) }
    }
    val names = remember(data) { data.cars.associate { it.id to it.name } }

    LaunchedEffect(playing, speed, data) {
        if (!playing) return@LaunchedEffect
        if (t >= total) t = 0f
        var last = SystemClock.elapsedRealtime()
        while (isActive && playing) {
            delay(33)
            val now = SystemClock.elapsedRealtime()
            t += (now - last) * speed
            last = now
            if (t >= total) { t = total.toFloat(); playing = false }
        }
    }

    ReviewMap(data, t.toInt(), mode, focus, marker)

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(HubSurface).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.clip(RoundedCornerShape(12.dp)).background(HubGreen)
                    .clickable { playing = !playing }.padding(horizontal = 16.dp, vertical = 8.dp),
            ) { Text(if (playing) "PAUSE" else "PLAY", color = Color.Black, fontWeight = FontWeight.Black, fontSize = 13.sp) }
            Spacer(Modifier.width(12.dp))
            Text("${mmss(t.toInt())} / ${mmss(total)}", color = HubTextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
        Slider(value = t.coerceIn(0f, total.toFloat()), onValueChange = { t = it }, valueRange = 0f..total.toFloat())
        if (incidents.isNotEmpty()) {
            Canvas(Modifier.fillMaxWidth().height(10.dp).padding(horizontal = 10.dp)) {
                incidents.forEach { inc ->
                    val x = size.width * inc.startMs / total
                    drawLine(incidentColor(inc.type), Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx())
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(1, 4, 10, 30).forEach { s -> Chip("×$s", speed == s) { speed = s } }
            Spacer(Modifier.width(8.dp))
            LineMode.values().forEach { m -> Chip(m.label, mode == m) { mode = m } }
        }
    }

    Text("INCIDENTS", color = HubTextTertiary, fontWeight = FontWeight.Bold, fontSize = 11.sp)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(HubSurface).padding(vertical = 6.dp),
    ) {
        if (incidents.isEmpty()) {
            Text("No contact, off-track moments or stopped cars found.", color = HubTextSecondary, fontSize = 12.sp, modifier = Modifier.padding(14.dp))
        }
        incidents.forEach { inc ->
            fun nameOf(id: Int) = names[id] ?: "Driver $id"
            val who = if (inc.type == IncidentFinder.Type.CONTACT && inc.rear && inc.cars.size == 2) {
                "${nameOf(inc.cars[0])} behind ${nameOf(inc.cars[1])}"
            } else inc.cars.joinToString(" & ") { nameOf(it) }
            Row(
                Modifier.fillMaxWidth()
                    .background(if (marker === inc) Color.White.copy(alpha = 0.06f) else Color.Transparent)
                    .clickable {
                        playing = false
                        t = (inc.startMs - 3_000).coerceAtLeast(0).toFloat()
                        focus = inc.cars.toSet()
                        marker = inc
                    }
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(mmss(inc.startMs), color = HubTextSecondary, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.width(44.dp))
                Column(Modifier.weight(1f)) {
                    Text(inc.type.label, color = incidentColor(inc.type), fontWeight = FontWeight.Black, fontSize = 11.sp)
                    Text(who, color = HubTextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(inc.detail, color = HubTextTertiary, fontSize = 11.sp)
                }
                Text("●".repeat(inc.severity), color = incidentColor(inc.type), fontSize = 10.sp)
            }
        }
    }
    Text("DRIVERS", color = HubTextTertiary, fontWeight = FontWeight.Bold, fontSize = 11.sp)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(HubSurface).padding(vertical = 6.dp),
    ) {
        data.cars.forEach { car ->
            val selected = focus == setOf(car.id)
            val idx = indexAt(car, t.toInt())
            val nowSpeed = if (idx >= 0 && t.toInt() <= car.t.last() + 2_000) car.speedKmh[idx] else null
            var top = 0f
            var dist = 0f
            for (i in 0 until car.size) {
                if (car.speedKmh[i] > top) top = car.speedKmh[i]
                if (i > 0) {
                    val dx = car.x[i] - car.x[i - 1]
                    val dz = car.z[i] - car.z[i - 1]
                    dist += sqrt(dx * dx + dz * dz)
                }
            }
            Row(
                Modifier.fillMaxWidth()
                    .background(if (selected) Color.White.copy(alpha = 0.06f) else Color.Transparent)
                    .clickable { focus = if (selected) emptySet() else setOf(car.id)
                        marker = null }
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(12.dp).clip(RoundedCornerShape(6.dp)).background(lineColor(car)))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (car.local) "${car.name} (you)" else car.name, color = HubTextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("top ${top.toInt()} km/h · ${"%.1f".format(dist / 1000f)} km", color = HubTextTertiary, fontSize = 11.sp)
                }
                Text(nowSpeed?.let { "${it.toInt()} km/h" } ?: "–", color = HubTextSecondary, fontSize = 12.sp)
            }
        }
    }
    Text(
        "Tap a driver or an incident to highlight it. Incidents are suggestions worked out from the recorded positions (about five a second), so check them in the replay. Lines come from the positions the game reported during the session, so a driver you only heard from for part of the race has a shorter line.",
        color = HubTextTertiary, fontSize = 11.sp,
    )
}

@Composable
private fun ReviewMap(data: RaceRecorder.Review, timeMs: Int, mode: LineMode, focus: Set<Int>, marker: IncidentFinder.Incident?) {
    val ref = remember(data) { data.trackId?.let { trackTimingRefs[it] } }
    val bounds = remember(data, ref) {
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
        var minZ = Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        for (c in data.cars) for (i in 0 until c.size) {
            if (c.x[i] < minX) minX = c.x[i]
            if (c.x[i] > maxX) maxX = c.x[i]
            if (c.z[i] < minZ) minZ = c.z[i]
            if (c.z[i] > maxZ) maxZ = c.z[i]
        }
        ref?.centerline?.forEach {
            if (it.x < minX) minX = it.x
            if (it.x > maxX) maxX = it.x
            if (it.z < minZ) minZ = it.z
            if (it.z > maxZ) maxZ = it.z
        }
        floatArrayOf(minX, maxX, minZ, maxZ)
    }
    Box(Modifier.fillMaxWidth().height(380.dp).clip(RoundedCornerShape(22.dp)).background(HubSurface)) {
        Canvas(Modifier.fillMaxSize()) {
            val pad = 22.dp.toPx()
            val rangeX = max(bounds[1] - bounds[0], 1f)
            val rangeZ = max(bounds[3] - bounds[2], 1f)
            val scale = min((size.width - 2 * pad) / rangeX, (size.height - 2 * pad) / rangeZ)
            val ox = (size.width - rangeX * scale) / 2f
            val oy = (size.height - rangeZ * scale) / 2f
            fun map(x: Float, z: Float) = Offset(ox + (x - bounds[0]) * scale, oy + (bounds[3] - z) * scale)

            if (ref != null) {
                val road = Path()
                ref.centerline.forEachIndexed { i, p ->
                    val o = map(p.x, p.z)
                    if (i == 0) road.moveTo(o.x, o.y) else road.lineTo(o.x, o.y)
                }
                road.close()
                drawPath(road, Color(0xFF2A2D38), style = Stroke(12.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawLine(Color.White, map(ref.finish.a.x, ref.finish.a.y), map(ref.finish.b.x, ref.finish.b.y), strokeWidth = 3.dp.toPx())
            }

            val ordered = data.cars.sortedBy { if (it.id in focus) 2 else if (it.local) 1 else 0 }
            for (car in ordered) {
                val color = lineColor(car)
                val dim = focus.isNotEmpty() && car.id !in focus
                val width = (if (car.id in focus) 3.5f else 2f).dp.toPx()
                val upTo = indexAt(car, timeMs)
                val from = when (mode) {
                    LineMode.TRAIL -> indexAt(car, timeMs - 30_000).coerceAtLeast(0)
                    else -> 0
                }
                val to = when (mode) {
                    LineMode.FULL -> car.size - 1
                    else -> upTo
                }
                if (to > from) {
                    val stride = max(1, (to - from) / 1500)
                    val path = Path()
                    var i = from
                    var first = true
                    while (i <= to) {
                        val o = map(car.x[i], car.z[i])
                        if (first) { path.moveTo(o.x, o.y); first = false } else path.lineTo(o.x, o.y)
                        i += stride
                    }
                    val o = map(car.x[to], car.z[to])
                    path.lineTo(o.x, o.y)
                    val base = if (mode == LineMode.FULL) 0.55f else 0.9f
                    drawPath(
                        path, color.copy(alpha = if (dim) 0.12f else base),
                        style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
            }

            if (marker != null) {
                val at = map(marker.x, marker.z)
                drawCircle(incidentColor(marker.type), 16.dp.toPx(), at, style = Stroke(3.dp.toPx()))
            }

            val label = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textSize = 10.sp.toPx()
                textAlign = android.graphics.Paint.Align.CENTER
            }
            for (car in ordered) {
                val i = indexAt(car, timeMs)
                if (i < 0 || timeMs > car.t.last() + 2_000) continue
                var x = car.x[i]
                var z = car.z[i]
                if (i + 1 < car.size && car.t[i + 1] > car.t[i]) {
                    val f = ((timeMs - car.t[i]).toFloat() / (car.t[i + 1] - car.t[i])).coerceIn(0f, 1f)
                    x += (car.x[i + 1] - x) * f
                    z += (car.z[i + 1] - z) * f
                }
                val at = map(x, z)
                val dim = focus.isNotEmpty() && car.id !in focus
                val a = if (dim) 0.35f else 1f
                drawCircle(Color.Black.copy(alpha = 0.65f * a), (if (car.local) 9.dp else 7.dp).toPx(), at)
                drawCircle(lineColor(car).copy(alpha = a), (if (car.local) 6.5f else 5f).dp.toPx(), at)
                if (!dim && (car.id in focus || data.cars.size <= 12)) {
                    drawIntoCanvas { it.nativeCanvas.drawText(car.name.take(10), at.x, at.y - 11.dp.toPx(), label) }
                }
            }
        }
    }
}
