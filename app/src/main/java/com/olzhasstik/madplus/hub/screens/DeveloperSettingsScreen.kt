package com.olzhasstik.madplus.hub.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olzhasstik.madplus.hub.debug.CrashLogger
import com.olzhasstik.madplus.hub.theme.*


















@Composable
fun DeveloperSettingsScreen(
    recording: Boolean,
    lastExportPath: String?,
    onRecordingChange: (Boolean) -> Unit,
    lapTrackerTrackId: String? = null,
    lapTrackerScore: Float? = null,
    lapTrackerCheckpoints: Int = 0,
    leaderboardDebug: String? = null,
) {
    val context = LocalContext.current
    var crashText by remember { mutableStateOf(CrashLogger.readLastCrash(context)) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(HubBackground)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        DevSection(title = "TELEMETRY RECORDING", subtitle = "Manual JSONL capture for yaw/pitch/roll research") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.FiberManualRecord,
                    contentDescription = null,
                    tint = if (recording) HubRed else HubTextSecondary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (recording) "Recording…" else "Record",
                        color = HubTextPrimary,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        "Start/stop is very important: keep the toggle on for the full 2-lap sample, then off before you stop the session.",
                        color = HubTextTertiary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = recording,
                    onCheckedChange = onRecordingChange,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = HubGreen,
                        checkedTrackColor = HubGreenDim,
                    ),
                )
            }

            if (lastExportPath != null) {
                DevDivider()
                Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Text(
                        "Last file",
                        color = HubTextSecondary,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        lastExportPath,
                        color = HubTextTertiary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }

        DevSection(
            title = "LAP TRACKER (HUD DELTA)",
            subtitle = "Pist tanıma ve sektör durumu — sahada test ederken izle",
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Tanınan pist",
                        color = HubTextTertiary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Text(
                        lapTrackerTrackId ?: "henüz tanınmadı",
                        color = if (lapTrackerTrackId != null) HubGreen else HubTextPrimary,
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
            DevDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Son eşleşme skoru (< 25 olmalı)",
                        color = HubTextTertiary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Text(
                        lapTrackerScore?.let { "%.1f".format(it) } ?: "—",
                        color = when {
                            lapTrackerScore == null -> HubTextPrimary
                            lapTrackerScore < 25f -> HubGreen
                            lapTrackerScore < 40f -> Color(0xFFFFA726)
                            else -> HubRed
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
            DevDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Sektör/finish geçişi (tur başına 3)",
                        color = HubTextTertiary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Text(
                        lapTrackerCheckpoints.toString(),
                        color = HubTextPrimary,
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        "İlk tam tur referansı kaydeder; sonraki turda delta canlı güncellenir.",
                        color = HubTextTertiary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }

        DevSection(
            title = "LEADERBOARD IDS",
            subtitle = "Tower bir satıra isim yazabilmek için iki id kümesinin eşleşmesi gerekiyor",
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    leaderboardDebug ?: "Leaderboard overlay kapalı — aç ve yarışa gir",
                    color = if (leaderboardDebug != null) HubTextSecondary else HubTextTertiary,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.weight(1f),
                )
                if (leaderboardDebug != null) {
                    IconButton(onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("leaderboard_ids", leaderboardDebug))
                    }) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = "Kopyala", tint = HubTextSecondary, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        DevSection(
            title = "CRASH LOG",
            subtitle = "Son çökme (varsa) — adb gerekmeden burada okunur",
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.BugReport,
                    contentDescription = null,
                    tint = if (crashText != null) HubRed else HubTextTertiary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    if (crashText != null) "Kayıtlı bir çökme var" else "Kayıtlı çökme yok",
                    color = if (crashText != null) HubTextPrimary else HubTextTertiary,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                if (crashText != null) {
                    IconButton(onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("crash_log", crashText))
                    }) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = "Kopyala", tint = HubTextSecondary, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = {
                        CrashLogger.clear(context)
                        crashText = null
                    }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Temizle", tint = HubTextSecondary, modifier = Modifier.size(18.dp))
                    }
                }
            }

            if (crashText != null) {
                DevDivider()
                Text(
                    crashText ?: "",
                    color = HubTextSecondary,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun DevSection(
    title: String,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column {
        Text(
            title,
            color = HubTextTertiary,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
        )
        if (subtitle != null) {
            Spacer(Modifier.height(2.dp))
            Text(subtitle, color = HubTextSecondary, style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.height(8.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(HubSurface)
                .border(1.dp, HubBorder, RoundedCornerShape(16.dp)),
            content = content,
        )
    }
}

@Composable
private fun DevDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp)
            .height(1.dp)
            .background(HubBorder),
    )
}
