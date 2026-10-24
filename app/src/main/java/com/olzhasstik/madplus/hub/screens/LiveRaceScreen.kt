package com.olzhasstik.madplus.hub.screens

import android.os.SystemClock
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olzhasstik.madplus.account.FlagState
import com.olzhasstik.madplus.account.FlagStateBus
import com.olzhasstik.madplus.hub.state.LiveRaceBoard
import com.olzhasstik.madplus.hub.state.MadPlusState
import com.olzhasstik.madplus.hub.telemetry.LapTracker
import com.olzhasstik.madplus.hub.telemetry.TrackTimingRef
import com.olzhasstik.madplus.hub.telemetry.trackTimingRefs
import com.olzhasstik.madplus.hub.theme.HubAmber
import com.olzhasstik.madplus.hub.theme.HubBackground
import com.olzhasstik.madplus.hub.theme.HubBorder
import com.olzhasstik.madplus.hub.theme.HubCyan
import com.olzhasstik.madplus.hub.theme.HubGreen
import com.olzhasstik.madplus.hub.theme.HubPurple
import com.olzhasstik.madplus.hub.theme.HubRed
import com.olzhasstik.madplus.hub.theme.HubSurface
import com.olzhasstik.madplus.hub.theme.HubTextPrimary
import com.olzhasstik.madplus.hub.theme.HubTextSecondary
import com.olzhasstik.madplus.hub.theme.HubTextTertiary
import com.olzhasstik.madplus.net.LiveBroadcaster
import com.olzhasstik.madplus.net.PhotonPlayerTracker
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.max
import kotlin.math.min

private val CarColors = listOf(
    Color(0xFFD96BFF), Color(0xFF3E8BE0), Color(0xFFFFE400), Color(0xFFFF8A1E),
    Color(0xFF2FB5B5), Color(0xFFE5A100), Color(0xFFFF6B9A), Color(0xFF8B5CF6),
)

/**
 * Live race view on this phone: the track with every car the game tells us about, plus your own
 * speed, gear, pedals, lap times and the current flag. All of it comes from the packets Mad+
 * already reads; nothing is sent anywhere.
 */
@Composable
fun LiveRaceScreen(onBack: () -> Unit) {
    DisposableEffect(Unit) {
        LiveRaceBoard.acquire()
        onDispose { LiveRaceBoard.release() }
    }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) {
        while (isActive) {
            now = SystemClock.elapsedRealtime()
            delay(100)
        }
    }
    var flag by remember { mutableStateOf(FlagStateBus.current()) }
    DisposableEffect(Unit) {
        val listener: (FlagState) -> Unit = { flag = it }
        FlagStateBus.subscribe(listener)
        onDispose { FlagStateBus.unsubscribe(listener) }
    }
    val drivers = PhotonPlayerTracker.shared.state.collectAsState().value.drivers
    val cars = remember(now) { LiveRaceBoard.snapshot(now) }
    val timing = LiveRaceBoard.timing
    val trackId = MadPlusState.lapTrackerTrackId ?: timing?.trackId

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
                Text("LIVE RACE", color = HubTextPrimary, fontWeight = FontWeight.Black, fontSize = 18.sp)
                Text(
                    trackId?.replace('-', ' ')?.replaceFirstChar { it.uppercase() } ?: "Track not recognised yet",
                    color = HubTextTertiary, fontSize = 12.sp,
                )
            }
            Text(
                if (timing != null) "LAP ${timing.lapNumber}" else "",
                color = HubTextSecondary, fontWeight = FontWeight.Bold, fontSize = 13.sp,
            )
        }

        FlagBanner(flag)
        BroadcastCard()

        if (!MadPlusState.hasTelemetry) {
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(HubSurface).padding(20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Start a session and join a race. The map, your data and the other drivers show up here as soon as the game sends them.",
                    color = HubTextSecondary, fontSize = 13.sp,
                )
            }
        }

        TrackMapPanel(
            ref = trackId?.let { trackTimingRefs[it] },
            cars = cars,
            nameOf = { id -> drivers[id]?.label ?: "Driver $id" },
        )

        LiveDataPanel()
        TimingPanel(timing)
        DriversPanel(cars, nameOf = { id -> drivers[id]?.label ?: "Driver $id" })
    }
}

@Composable
private fun BroadcastCard() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val state by LiveBroadcaster.state.collectAsState()
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(HubSurface).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("SHARE THIS RACE LIVE", color = HubTextTertiary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        when (val current = state) {
            is LiveBroadcaster.State.On -> {
                Text(current.code, color = HubGreen, fontWeight = FontWeight.Black, fontSize = 26.sp)
                Text(current.url, color = HubTextSecondary, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BroadcastButton("Copy link", HubSurfaceLift, HubTextPrimary, Modifier.weight(1f)) {
                        clipboard.setText(androidx.compose.ui.text.AnnotatedString(current.url))
                    }
                    BroadcastButton("Share", HubSurfaceLift, HubTextPrimary, Modifier.weight(1f)) {
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(android.content.Intent.EXTRA_TEXT, "Watch the race live: ${current.url}")
                        }
                        context.startActivity(android.content.Intent.createChooser(send, "Share live race")
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                    BroadcastButton("Stop", HubRed, Color.White, Modifier.weight(1f)) { LiveBroadcaster.stop() }
                }
            }
            LiveBroadcaster.State.Starting -> Text("Starting...", color = HubTextSecondary, fontSize = 13.sp)
            else -> {
                if (current is LiveBroadcaster.State.Failed) {
                    Text(current.message, color = HubRed, fontSize = 12.sp)
                }
                BroadcastButton(
                    "Start live view",
                    if (MadPlusState.sessionActive) HubGreen else HubSurfaceLift,
                    if (MadPlusState.sessionActive) Color(0xFF04170C) else HubTextTertiary,
                    Modifier.fillMaxWidth(),
                ) {
                    if (MadPlusState.sessionActive) LiveBroadcaster.start(context)
                }
                Text(
                    if (MadPlusState.sessionActive) {
                        "Anyone with the code can watch on a web page, or in OBS. Only car positions, speeds and driver names are shared, never your pedals or steering. It stops when you stop it or the session ends."
                    } else {
                        "Start a Mad+ session first, the race you are in is what gets shared."
                    },
                    color = HubTextTertiary, fontSize = 11.sp,
                )
            }
        }
    }
}

private val HubSurfaceLift = Color(0xFF232733)

@Composable
private fun BroadcastButton(label: String, background: Color, textColor: Color, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(12.dp)).background(background).clickable(onClick = onClick).padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = textColor, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
}

@Composable
private fun FlagBanner(flag: FlagState) {
    val (label, color) = when (flag) {
        FlagState.GREEN -> "GREEN FLAG · RACING" to Color(0xFF14C864)
        FlagState.RED -> "RED FLAG" to Color(0xFFE5393A)
        FlagState.DEPLOYED -> "SAFETY CAR DEPLOYED" to Color(0xFFE5A100)
        FlagState.ENDING -> "SAFETY CAR ENDING" to Color(0xFFE5A100)
        FlagState.CONTROL -> "RACE CONTROL" to Color(0xFF3E8BE0)
        FlagState.NONE -> null to Color.Transparent
    }
    if (label != null) {
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(color).padding(vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) { Text(label, color = Color.White, fontWeight = FontWeight.Black, fontSize = 15.sp) }
    }
}

private class TrackGeometry(ref: TrackTimingRef) {
    val minX = ref.centerline.minOf { it.x }
    val maxX = ref.centerline.maxOf { it.x }
    val minZ = ref.centerline.minOf { it.z }
    val maxZ = ref.centerline.maxOf { it.z }
}

@Composable
private fun TrackMapPanel(ref: TrackTimingRef?, cars: List<LiveRaceBoard.CarView>, nameOf: (Int) -> String) {
    val geometry = remember(ref) { ref?.let { TrackGeometry(it) } }
    Box(
        Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(22.dp)).background(HubSurface),
        contentAlignment = Alignment.Center,
    ) {
        if (ref == null || geometry == null) {
            Text(
                "The track appears after the lap tracker recognises it. Drive part of a lap.",
                color = HubTextSecondary, fontSize = 13.sp, modifier = Modifier.padding(24.dp),
            )
        } else {
            Canvas(Modifier.fillMaxSize()) {
                val pad = 26.dp.toPx()
                val rangeX = max(geometry.maxX - geometry.minX, 1f)
                val rangeZ = max(geometry.maxZ - geometry.minZ, 1f)
                val scale = min((size.width - 2 * pad) / rangeX, (size.height - 2 * pad) / rangeZ)
                val offsetX = (size.width - rangeX * scale) / 2f
                val offsetY = (size.height - rangeZ * scale) / 2f
                fun map(x: Float, z: Float) = Offset(
                    offsetX + (x - geometry.minX) * scale,
                    offsetY + (geometry.maxZ - z) * scale,
                )
                val path = Path()
                ref.centerline.forEachIndexed { i, p ->
                    val o = map(p.x, p.z)
                    if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
                }
                path.close()
                drawPath(path, Color(0xFF2A2D38), style = Stroke(14.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawPath(path, Color(0xFF3FD0BC).copy(alpha = 0.55f), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                val fa = map(ref.finish.a.x, ref.finish.a.y)
                val fb = map(ref.finish.b.x, ref.finish.b.y)
                drawLine(Color.White, fa, fb, strokeWidth = 3.dp.toPx())

                val label = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.WHITE
                    textSize = 10.sp.toPx()
                    textAlign = android.graphics.Paint.Align.CENTER
                }
                for (car in cars.sortedBy { it.local }) {
                    val at = map(car.x, car.z)
                    val color = if (car.local) HubGreen else CarColors[car.id.mod(CarColors.size)]
                    val alpha = if (car.ageMs > 1_500L) 0.45f else 1f
                    drawCircle(Color.Black.copy(alpha = 0.6f * alpha), (if (car.local) 10.dp else 8.dp).toPx(), at)
                    drawCircle(color.copy(alpha = alpha), (if (car.local) 7.dp else 5.5f.dp).toPx(), at)
                    if (!car.local && cars.size <= 24) {
                        drawIntoCanvas { it.nativeCanvas.drawText(nameOf(car.id).take(10), at.x, at.y - 12.dp.toPx(), label) }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveDataPanel() {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(HubSurface).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("${MadPlusState.speedKmh}", color = HubTextPrimary, fontWeight = FontWeight.Black, fontSize = 44.sp)
            Text(" km/h", color = HubTextSecondary, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat("GEAR", MadPlusState.gear, HubGreen, Modifier.weight(1f))
            Stat("RPM", MadPlusState.rpm.toString(), HubPurple, Modifier.weight(1f))
            Stat("PING", if (MadPlusState.pingMs >= 0) "${MadPlusState.pingMs} ms" else "--", HubAmber, Modifier.weight(1f))
        }
        Pedal("THROTTLE", MadPlusState.throttleInput ?: 0f, HubGreen)
        Pedal("BRAKE", MadPlusState.brakeInput ?: 0f, HubRed)
        Pedal("STEERING", ((MadPlusState.steeringInput ?: 0f) + 1f) / 2f, HubCyan)
    }
}

@Composable
private fun Stat(label: String, value: String, color: Color, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF1A1D26)).padding(10.dp)) {
        Text(label, color = HubTextTertiary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Text(value, color = color, fontSize = 20.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun Pedal(label: String, fraction: Float, color: Color) {
    val f = if (fraction.isNaN()) 0f else fraction.coerceIn(0.001f, 1f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = HubTextTertiary, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(78.dp))
        Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF1A1D26))) {
            Box(Modifier.fillMaxWidth(f).height(8.dp).background(color))
        }
    }
}

@Composable
private fun TimingPanel(timing: LapTracker.TimingSnapshot?) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(HubSurface).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("LAP TIMES", color = HubTextTertiary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat("CURRENT", formatLapSeconds(timing?.currentSeconds), HubTextPrimary, Modifier.weight(1f))
            Stat("LAST", formatLapSeconds(timing?.lastSeconds), HubTextSecondary, Modifier.weight(1f))
            Stat("BEST", formatLapSeconds(timing?.bestSeconds), HubPurple, Modifier.weight(1f))
        }
        val delta = timing?.deltaSeconds
        if (delta != null && delta.isFinite()) {
            Text(
                String.format(java.util.Locale.US, "%+.3f vs best", delta),
                color = if (delta <= 0f) HubGreen else HubRed, fontWeight = FontWeight.Bold, fontSize = 14.sp,
            )
        }
        val sectors = timing?.sectors.orEmpty()
        if (sectors.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                sectors.forEachIndexed { index, sector ->
                    val color = when (sector.color) {
                        LapTracker.SectorColor.PURPLE -> HubPurple
                        LapTracker.SectorColor.GREEN -> HubGreen
                        LapTracker.SectorColor.YELLOW -> HubAmber
                        LapTracker.SectorColor.NEUTRAL -> HubTextSecondary
                    }
                    Stat("S${index + 1}", sector.seconds?.let { formatLapSeconds(it) } ?: "--", color, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun DriversPanel(cars: List<LiveRaceBoard.CarView>, nameOf: (Int) -> String) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(HubSurface).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("ON TRACK  ·  ${cars.size}", color = HubTextTertiary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        if (cars.isEmpty()) {
            Text("No cars yet.", color = HubTextSecondary, fontSize = 13.sp)
        }
        for (car in cars.sortedWith(compareByDescending<LiveRaceBoard.CarView> { it.local }.thenBy { it.id })) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(10.dp).clip(RoundedCornerShape(5.dp))
                        .background(if (car.local) HubGreen else CarColors[car.id.mod(CarColors.size)]),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    if (car.local) "You" else nameOf(car.id),
                    color = HubTextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f),
                )
                Text("${car.speedKmh.toInt()} km/h", color = HubTextSecondary, fontSize = 12.sp)
            }
        }
    }
}

private fun formatLapSeconds(seconds: Float?): String {
    if (seconds == null || !seconds.isFinite() || seconds < 0f) return "--"
    val ms = Math.round(seconds * 1000f)
    return String.format(java.util.Locale.US, "%d:%02d.%03d", ms / 60000, ms / 1000 % 60, ms % 1000)
}
