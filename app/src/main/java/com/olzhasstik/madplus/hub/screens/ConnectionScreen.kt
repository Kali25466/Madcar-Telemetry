package com.olzhasstik.madplus.hub.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olzhasstik.madplus.MadPlusVpnService
import com.olzhasstik.madplus.hub.i18n.LocalStrings
import com.olzhasstik.madplus.hub.state.MadPlusState
import com.olzhasstik.madplus.hub.theme.*

@Composable
fun ConnectionScreen(
    hudId: String,
    hudPlaced: Boolean,
    onStartSession: () -> Unit,
    onStopSession: () -> Unit,
    onOpenHudLayout: () -> Unit,
) {
    val strings = LocalStrings.current
    val active = MadPlusState.sessionActive
    val hudMissing = MadPlusState.hudPermissionMissing

    HubPage {
        Column(
            modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
        HubPageHeader(
            title = strings.connectionTitle,
            subtitle = strings.connectionSubtitle,
        )

            StatusCard(
                active = active,
                hudMissing = hudMissing,
                label = when {
                    active && hudMissing -> strings.statusHudPermission
                    active -> strings.statusActive
                    else -> strings.statusDisconnected
                },
            )

            HubAccentButton(
                text = if (active) strings.stopSession else strings.startSession,
                icon = if (active) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                destructive = active,
                onClick = { if (active) onStopSession() else onStartSession() },
            )

            AnimatedVisibility(
                visible = active,
                enter = fadeIn(tween(280)) + expandVertically(tween(320)),
                exit = fadeOut(tween(180)) + shrinkVertically(tween(220)),
            ) {
                LiveDataCard()
            }

            SettingRow(
                icon = Icons.Filled.Tune,
                title = strings.activeHud,
                subtitle = buildString {
                    append(when (hudId) {
                        MadPlusVpnService.HUD_FH4 -> "FH4"
                        MadPlusVpnService.HUD_F1_2019 -> "F1 2019"
                        MadPlusVpnService.HUD_F1_2020 -> "F1 2020"
                        MadPlusVpnService.HUD_F1_26 -> "F1 26"
                        MadPlusVpnService.HUD_F1_2004 -> "F1 2004"
                        MadPlusVpnService.HUD_F1_2015_17 -> "F1 2015-17"
                        MadPlusVpnService.HUD_WEC_2016 -> "WEC 2016"
                        MadPlusVpnService.HUD_CUSTOM -> "Custom"
                        else -> "CMRT"
                    })
                    append(" · ")
                    append(if (hudPlaced) strings.hudGhostLocked else strings.hudPlacement)
                },
                onClick = onOpenHudLayout,
            )

            HubCard(accent = HubCyan.copy(alpha = 0.35f)) {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Filled.Info, contentDescription = null, tint = HubCyan, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        HubEyebrow("On-device tunnel", HubCyan)
                        Spacer(Modifier.height(4.dp))
                        Text(strings.vpnNotice, color = HubTextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun StatusCard(active: Boolean, hudMissing: Boolean, label: String) {
    val accent = when {
        active && hudMissing -> HubPurple
        active -> HubGreen
        else -> HubTextTertiary
    }
    
    val pulse = rememberInfiniteTransition(label = "status-pulse")
    val glow by pulse.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "status-glow",
    )

    Row(
        modifier = Modifier.fillMaxWidth().padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HubCard(accent = accent.copy(alpha = 0.62f)) {
            HubPill(label, accent, Modifier.alpha(if (active) glow else 1f))
        }
    }
}

@Composable
private fun LiveDataCard() {
    val strings = LocalStrings.current
    HubCard(accent = HubGreen.copy(alpha = 0.42f)) {
        HubEyebrow(strings.liveData, HubGreen)
        Spacer(Modifier.height(12.dp))
        if (!MadPlusState.hasTelemetry) {
            Text(
                strings.waitingForData,
                color = HubTextTertiary,
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HubMetric(strings.speed, "${MadPlusState.speedKmh}", "km/h", HubCyan, Modifier.weight(1f))
                HubMetric(strings.gear, MadPlusState.gear, accent = HubGreen, modifier = Modifier.weight(1f))
                HubMetric(strings.rpm, "${MadPlusState.rpm}", accent = HubPurple, modifier = Modifier.weight(1f))
                HubMetric(strings.ping, if (MadPlusState.pingMs >= 0) "${MadPlusState.pingMs}" else "--", "ms", HubAmber, Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WireInputMetric("THROTTLE", MadPlusState.throttleInput, HubGreen, Modifier.weight(1f))
                WireInputMetric("BRAKE", MadPlusState.brakeInput, HubRed, Modifier.weight(1f))
                WireInputMetric("CLUTCH", MadPlusState.clutchInput, HubPurple, Modifier.weight(1f))
                WireInputMetric("STEERING", MadPlusState.steeringInput, HubCyan, Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Text(
                buildString {
                    append("ACTOR ")
                    append(MadPlusState.actorId ?: "--")
                    append("  ·  WIRE ")
                    append(formatWireSpeed(MadPlusState.vectorSpeedKmh))
                    append(" km/h  ·  FUEL ")
                    append(formatWirePercent(MadPlusState.fuel))
                    append("  ·  ")
                    append(if (MadPlusState.engineRunning == true) "ENGINE ON" else "ENGINE OFF")
                    if (MadPlusState.changingGear == true) append("  ·  SHIFTING")
                },
                color = HubTextTertiary,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun WireInputMetric(
    label: String,
    value: Float?,
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(label, color = HubTextTertiary, style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.height(3.dp))
        Text(
            formatWirePercent(value),
            color = color,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
    }
}

private fun formatWirePercent(value: Float?): String =
    value?.takeIf { it.isFinite() }?.let { "${(it.coerceIn(0f, 1f) * 100f).toInt()}%" } ?: "--"

private fun formatWireSpeed(value: Float?): String =
    value?.takeIf { it.isFinite() }?.let { it.coerceAtLeast(0f).toInt().toString() } ?: "--"

@Composable
internal fun SettingRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String? = null,
    actionLabel: String? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(HubSurface)
            .border(1.dp, HubBorder, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = HubTextSecondary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = HubTextPrimary, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(subtitle, color = HubTextTertiary, style = MaterialTheme.typography.labelSmall)
            }
        }
        if (actionLabel != null) {
            Text(actionLabel, color = HubGreen, style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.width(6.dp))
        }
        Icon(
            Icons.Filled.ChevronRight,
            contentDescription = null,
            tint = HubTextTertiary,
            modifier = Modifier.size(20.dp),
        )
    }
}
