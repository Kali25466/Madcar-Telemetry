package com.olzhasstik.madplus.hub.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olzhasstik.madplus.account.AccountRole
import com.olzhasstik.madplus.account.CurrentAccount
import com.olzhasstik.madplus.account.DriverTelemetrySnapshot
import com.olzhasstik.madplus.account.FlagState
import com.olzhasstik.madplus.account.FlagStateBus
import com.olzhasstik.madplus.account.LobbyFlagController
import com.olzhasstik.madplus.hub.theme.*

@Composable
fun FiaProductionDashboardScreen(
    account: CurrentAccount,
    controller: LobbyFlagController,
    telemetryData: List<DriverTelemetrySnapshot>,
) {
    val state by controller.state.collectAsState()
    val canControl = account.role == AccountRole.FIA ||
        account.role == AccountRole.BOTH

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(HubBackground)
            .padding(16.dp),
    ) {
        DashboardHeader(flagState = state)
        if (canControl) {
            SafetyCarControlPanel(controller = controller, flagState = state)
        }
        telemetryData.firstOrNull()?.let { RaceTelemetryOverview(it) }
        DriverTelemetryGrid(
            telemetryData = telemetryData,
            controller = controller,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun DashboardHeader(flagState: FlagState) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "FIA Race Control",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = HubTextPrimary,
        )
        FlagStatusIndicator(flagState = flagState)
    }
}

@Composable
private fun FlagStatusIndicator(flagState: FlagState) {
    val (backgroundColor, textColor, label) = when (flagState) {
        FlagState.NONE -> Triple(Color(0xFF2a2d35), Color(0xFF9ca3af), "CLEAR")
        FlagState.DEPLOYED -> Triple(Color(0xFF78350f), Color(0xFFf59e0b), "DEPLOYED")
        FlagState.ENDING -> Triple(Color(0xFF78350f), Color(0xFFf59e0b), "ENDING")
        FlagState.CONTROL -> Triple(Color(0xFF78350f), Color(0xFFf59e0b), "CONTROL")
        FlagState.GREEN -> Triple(Color(0xFF14532d), Color(0xFF10b981), "GREEN")
        FlagState.RED -> Triple(Color(0xFF7f1d1d), Color(0xFFef4444), "RED")
    }

    Box(
        modifier = Modifier
            .background(backgroundColor, MaterialTheme.shapes.small)
            .border(1.dp, backgroundColor, MaterialTheme.shapes.small)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            color = textColor,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun SafetyCarControlPanel(
    controller: LobbyFlagController,
    flagState: FlagState,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val deployed = flagState == FlagState.NONE
        Button(
            onClick = { controller.deploy() },
            enabled = deployed && controller.canControl,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB71C1C)),
        ) { Text("DEPLOY") }

        val ending = flagState == FlagState.DEPLOYED
        Button(
            onClick = { controller.ending() },
            enabled = ending && controller.canControl,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE65100)),
        ) { Text("ENDING") }

        val control = flagState == FlagState.ENDING
        Button(
            onClick = { controller.control() },
            enabled = control && controller.canControl,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFC107)),
        ) { Text("CONTROL") }

        val green = flagState == FlagState.CONTROL
        Button(
            onClick = { controller.green() },
            enabled = green && controller.canControl,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
        ) { Text("GREEN") }

        Button(
            onClick = { controller.red() },
            enabled = flagState != FlagState.RED && controller.canControl,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7F0000)),
        ) { Text("RED FLAG") }
    }
}

@Composable
private fun DriverTelemetryCard(
    snapshot: DriverTelemetrySnapshot,
    controller: LobbyFlagController,
) {
    val state by controller.state.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(HubSurface, RoundedCornerShape(20.dp))
            .border(1.dp, HubBorder, RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "#${snapshot.number}",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
            )
            Text(
                text = "Lap ${snapshot.lap} · Sector ${snapshot.sector}",
                color = HubTextSecondary,
                fontSize = 12.sp,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            MetricTile(label = "SPEED", value = "${snapshot.speedKmh}", unit = "km/h")
            MetricTile(label = "GEAR", value = snapshot.gear.toString(), unit = "")
            MetricTile(label = "PROGRESS", value = "${(snapshot.trackProgress * 100).toInt()}", unit = "%")
        }

        InputMapBar(throttle = snapshot.throttle, brake = snapshot.brake)
        LapTimeRow(currentLapMs = snapshot.currentLapMs, previousLapDeltaMs = snapshot.previousLapDeltaMs)
        SectorTimesRow(sectorTimes = snapshot.sectorTimes)
    }
}

@Composable
private fun MetricTile(label: String, value: String, unit: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .fillMaxWidth()
            .background(HubSurfaceAlt, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(text = label, color = HubTextTertiary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        Text(text = value, color = HubTextPrimary, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        if (unit.isNotEmpty()) {
            Text(text = unit, color = HubTextSecondary, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp))
        }
    }
}

@Composable
private fun InputMapBar(throttle: Int, brake: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        InputMapChannel(
            label = "THROTTLE",
            value = throttle,
            color = HubGreen,
            modifier = Modifier.weight(1f),
        )
        InputMapChannel(
            label = "BRAKE",
            value = brake,
            color = HubRed,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun InputMapChannel(label: String, value: Int, color: Color, modifier: Modifier) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(text = label, color = HubTextTertiary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        Box(
            modifier = Modifier.fillMaxWidth().height(24.dp).background(Color(0xFF1a1d24), MaterialTheme.shapes.small),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val barHeight = (size.height * value / 100f)
                drawRect(color = color, size = Size(barHeight, size.height), style = Fill)
            }
            Text(
                text = "${value}%",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.Center),
                fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun LapTimeRow(currentLapMs: Long?, previousLapDeltaMs: Long?) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column {
            Text(text = "CURRENT LAP", color = Color(0xFF6b7280), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            Text(text = formatLapTime(currentLapMs), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        previousLapDeltaMs?.let { delta ->
            val isFaster = delta < 0
            Box(
                modifier = Modifier
                    .background(if (isFaster) HubGreenDim else HubRed.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = "${if (isFaster) "-" else "+"}${formatDelta(delta)}",
                    color = if (isFaster) HubGreen else HubRed,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                )
            }
        }
    }
}

@Composable
private fun SectorTimesRow(sectorTimes: List<Long?>) {
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        sectorTimes.forEachIndexed { index, time ->
            Column(
                modifier = Modifier.weight(1f).background(Color(0xFF1a1d24), MaterialTheme.shapes.small).padding(8.dp),
            ) {
                Text(text = "S${index + 1}", color = HubTextTertiary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                Text(text = formatLapTime(time), color = HubTextPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun RaceTelemetryOverview(snapshot: DriverTelemetrySnapshot) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .background(
                androidx.compose.ui.graphics.Brush.linearGradient(
                    listOf(Color(0xFF132B2A), HubSurface, Color(0xFF11131B)),
                ),
                RoundedCornerShape(22.dp),
            )
            .border(1.dp, HubGreen.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("RACE ENGINEERING", color = HubCyan, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(3.dp))
                Text("Live telemetry overview", color = HubTextPrimary, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
            }
            Text("MEASURED", color = HubGreen, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("SPEED", "${snapshot.speedKmh}", "km/h", Modifier.weight(1f))
            MetricTile("GEAR", snapshot.gear.toString(), "", Modifier.weight(1f))
            MetricTile("LAP", formatLapTime(snapshot.currentLapMs), "", Modifier.weight(1f))
        }
        Text("INPUT TRACE", color = HubTextTertiary, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        InputTrace(throttle = snapshot.throttle, brake = snapshot.brake)
        Text("SECTOR ANALYSIS", color = HubTextTertiary, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        SectorAnalysisGraph(snapshot.sectorTimes)
        Text(
            "Values shown are decoded session telemetry. No synthetic samples are used.",
            color = HubTextTertiary,
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun InputTrace(throttle: Int, brake: Int) {
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(58.dp)
            .background(HubBackground, RoundedCornerShape(10.dp)),
    ) {
        val track = size.height * 0.3f
        drawRect(
            color = HubSurfaceAlt,
            topLeft = androidx.compose.ui.geometry.Offset(0f, size.height * 0.2f),
            size = Size(size.width, track),
        )
        drawRect(
            color = HubGreen,
            topLeft = androidx.compose.ui.geometry.Offset(0f, size.height * 0.2f),
            size = Size(size.width * throttle.coerceIn(0, 100) / 100f, track),
        )
        drawRect(
            color = HubRed,
            topLeft = androidx.compose.ui.geometry.Offset(0f, size.height * 0.68f),
            size = Size(size.width * brake.coerceIn(0, 100) / 100f, track),
        )
        drawLine(HubGreen.copy(alpha = 0.45f), androidx.compose.ui.geometry.Offset(size.width * throttle / 100f, 0f), androidx.compose.ui.geometry.Offset(size.width * throttle / 100f, size.height), 2.dp.toPx())
        drawLine(HubRed.copy(alpha = 0.45f), androidx.compose.ui.geometry.Offset(size.width * brake / 100f, 0f), androidx.compose.ui.geometry.Offset(size.width * brake / 100f, size.height), 2.dp.toPx())
    }
}

@Composable
private fun SectorAnalysisGraph(sectorTimes: List<Long?>) {
    val values = sectorTimes.mapNotNull { it }.takeIf { it.isNotEmpty() } ?: return
    val fastest = values.minOrNull() ?: return
    Row(
        Modifier.fillMaxWidth().height(64.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        values.forEachIndexed { index, time ->
            val ratio = (fastest.toFloat() / time.coerceAtLeast(1L)).coerceIn(0.35f, 1f)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.fillMaxWidth().weight(1f).background(HubSurfaceAlt, RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Box(
                        Modifier.fillMaxWidth().fillMaxHeight(ratio).background(if (time == fastest) HubGreen else HubCyan, RoundedCornerShape(6.dp)),
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text("S${index + 1}", color = HubTextTertiary, fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun formatLapTime(ms: Long?): String {
    if (ms == null) return "--:--.---"
    val minutes = ms / 60_000
    val seconds = (ms % 60_000) / 1_000
    val millis = ms % 1_000
    return "${minutes}:${seconds.toString().padStart(2, '0')}.${millis.toString().padStart(3, '0')}"
}

@Composable
private fun formatDelta(deltaMs: Long): String {
    val sign = if (deltaMs < 0) "-" else "+"
    val abs = kotlin.math.abs(deltaMs)
    val seconds = abs / 1000
    val millis = abs % 1000
    return "${sign}${seconds}.${millis.toString().padStart(3, '0')}"
}

@Composable
private fun DriverTelemetryGrid(
    telemetryData: List<DriverTelemetrySnapshot>,
    controller: LobbyFlagController,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(telemetryData, key = { it.accountId }) { snapshot ->
            DriverTelemetryCard(snapshot = snapshot, controller = controller)
        }
    }
}