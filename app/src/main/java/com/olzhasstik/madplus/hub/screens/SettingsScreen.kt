package com.olzhasstik.madplus.hub.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.olzhasstik.madplus.MadPlusVpnService
import com.olzhasstik.madplus.hub.data.ManualGearLapStore
import com.olzhasstik.madplus.hub.i18n.AppLanguage
import com.olzhasstik.madplus.hub.i18n.LocalStrings
import com.olzhasstik.madplus.hub.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun SettingsScreen(
    language: AppLanguage,
    hudId: String,
    appVersion: String,
    telemetryFolderConfigured: Boolean,
    chamyDataCollectionEnabled: Boolean,
    onLanguageChange: (AppLanguage) -> Unit,
    onHudIdChange: (String) -> Unit,
    onOpenHudLayout: () -> Unit,
    onOpenManualGearLayout: () -> Unit,
    onChooseTelemetryFolder: () -> Unit,
    onChamyDataCollectionChange: (Boolean) -> Unit,
    onDeleteSharedLapTraces: () -> Unit,
    onDeleteSharedSessionLapTimes: () -> Unit,
    manualGearEnabled: Boolean = false,
    onManualGearEnabledChange: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val strings = LocalStrings.current
    var showLapTraceDeleteConfirmation by remember { mutableStateOf(false) }
    var showSessionLapDeleteConfirmation by remember { mutableStateOf(false) }
    var showManualLapPicker by remember { mutableStateOf(false) }
    var manualLaps by remember {
        mutableStateOf(emptyList<com.olzhasstik.madplus.hub.data.ManualGearLapSummary>())
    }
    LaunchedEffect(Unit) {
        manualLaps = withContext(Dispatchers.IO) { ManualGearLapStore.summaries(context) }
    }
    LaunchedEffect(showManualLapPicker) {
        if (showManualLapPicker) {
            manualLaps = withContext(Dispatchers.IO) { ManualGearLapStore.summaries(context) }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(HubBackground)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        
        SettingsSection(title = strings.language, subtitle = strings.languageDesc) {
            AppLanguage.values().forEachIndexed { index, option ->
                LanguageRow(
                    language = option,
                    selected = option == language,
                    onClick = { onLanguageChange(option) },
                )
                if (index != AppLanguage.values().lastIndex) SectionDivider()
            }
        }

        
        SettingsSection(title = strings.hudSection) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                Text(strings.hudStyle, color = HubTextPrimary, style = MaterialTheme.typography.bodyLarge)
                Text(
                    strings.hudStyleDesc,
                    color = HubTextTertiary,
                    style = MaterialTheme.typography.labelSmall,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HudChip(
                        label = "CMRT",
                        selected = hudId == MadPlusVpnService.HUD_CMRT,
                        onClick = { onHudIdChange(MadPlusVpnService.HUD_CMRT) },
                    )
                    HudChip(
                        label = "FH4",
                        selected = hudId == MadPlusVpnService.HUD_FH4,
                        onClick = { onHudIdChange(MadPlusVpnService.HUD_FH4) },
                    )
                    HudChip(
                        label = "F1 2019",
                        selected = hudId == MadPlusVpnService.HUD_F1_2019,
                        onClick = { onHudIdChange(MadPlusVpnService.HUD_F1_2019) },
                    )
                    HudChip(
                        label = "F1 2004",
                        selected = hudId == MadPlusVpnService.HUD_F1_2004,
                        onClick = { onHudIdChange(MadPlusVpnService.HUD_F1_2004) },
                    )
                }
                if (MadPlusVpnService.FEATURE_HUD_WEC_2016 ||
                    MadPlusVpnService.FEATURE_HUD_F1_2015_17 ||
                    MadPlusVpnService.FEATURE_HUD_F1_2020 ||
                    MadPlusVpnService.FEATURE_HUD_F1_26
                ) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (MadPlusVpnService.FEATURE_HUD_WEC_2016) {
                            HudChip(
                                label = "WEC 2016",
                                selected = hudId == MadPlusVpnService.HUD_WEC_2016,
                                onClick = { onHudIdChange(MadPlusVpnService.HUD_WEC_2016) },
                            )
                        }
                        if (MadPlusVpnService.FEATURE_HUD_F1_2015_17) {
                            HudChip(
                                label = "F1 2015-17",
                                selected = hudId == MadPlusVpnService.HUD_F1_2015_17,
                                onClick = { onHudIdChange(MadPlusVpnService.HUD_F1_2015_17) },
                            )
                        }
                        if (MadPlusVpnService.FEATURE_HUD_F1_2020) {
                            HudChip(
                                label = "F1 2020",
                                selected = hudId == MadPlusVpnService.HUD_F1_2020,
                                onClick = { onHudIdChange(MadPlusVpnService.HUD_F1_2020) },
                            )
                        }
                    }
                    if (MadPlusVpnService.FEATURE_HUD_F1_26) {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            HudChip(
                                label = "F1 26",
                                selected = hudId == MadPlusVpnService.HUD_F1_26,
                                onClick = { onHudIdChange(MadPlusVpnService.HUD_F1_26) },
                            )
                        }
                    }
                }
            }
            SectionDivider()
            PlainRow(
                title = strings.hudLayout,
                subtitle = strings.hudLayoutDesc,
                onClick = onOpenHudLayout,
            )
        }

        SettingsSection(
            title = "Manual gear controls",
            subtitle = "Record every lap while manual mode is on. With manual mode off, the selected lap can drive automatic gear changes on that track.",
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Enable manual shifting buttons", color = HubTextPrimary,
                        style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Manual mode disables automatic shifting and records each completed lap to JSON.",
                        color = HubTextTertiary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                Switch(
                    checked = manualGearEnabled,
                    onCheckedChange = onManualGearEnabledChange,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = HubGreen,
                        checkedTrackColor = HubGreenDim,
                    ),
                )
            }
            SectionDivider()
            PlainRow(
                title = "Button size, position and opacity",
                subtitle = "Drag or pinch the controls in the layout editor, or adjust them with sliders.",
                actionLabel = "Customize",
                onClick = onOpenManualGearLayout,
            )
            SectionDivider()
            val selectedCount = manualLaps.count {
                ManualGearLapStore.selectedId(context, it.trackId) == it.id
            }
            PlainRow(
                title = "Choose a lap for automatic shifting",
                subtitle = if (manualLaps.isEmpty()) {
                    "No recorded manual laps yet."
                } else {
                    "${manualLaps.size} saved laps · $selectedCount selected track profile(s)"
                },
                actionLabel = "Choose",
                onClick = {
                    showManualLapPicker = true
                },
            )
        }

        SettingsSection(title = strings.storage, subtitle = strings.storageDesc) {
            PlainRow(
                title = strings.telemetryDestination,
                subtitle = if (telemetryFolderConfigured) {
                    strings.customFolder
                } else {
                    strings.appStorageDefault
                },
                actionLabel = strings.chooseFolder,
                onClick = onChooseTelemetryFolder,
            )
            SectionDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(strings.chamyCollection, color = HubTextPrimary,
                        style = MaterialTheme.typography.bodyLarge)
                    Text(
                        strings.chamyCollectionDesc,
                        color = HubTextTertiary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                Switch(
                    checked = chamyDataCollectionEnabled,
                    onCheckedChange = onChamyDataCollectionChange,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = HubGreen,
                        checkedTrackColor = HubGreenDim,
                    ),
                )
            }
            SectionDivider()
            PlainRow(
                title = "Delete uploaded lap traces",
                subtitle = "Remove current shared traces. New session-best traces are shared automatically while signed in.",
                actionLabel = "Delete",
                onClick = { showLapTraceDeleteConfirmation = true },
            )
        }

        SettingsSection(title = "Community lap benchmarks") {
            PlainRow(
                title = "Automatic Mad+ session lap times",
                subtitle = "After accepting the current Terms and Privacy Policy, lap times and " +
                    "session-best full telemetry traces are automatically shared while signed in. " +
                    "Benchmark sharing is required; sign out to stop future sharing.",
            )
            SectionDivider()
            PlainRow(
                title = "Delete shared session lap times",
                subtitle = "Remove your current global benchmark times from Mad+",
                actionLabel = "Delete",
                onClick = { showSessionLapDeleteConfirmation = true },
            )
        }

        SettingsSection(title = strings.about) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Mad+", color = HubTextPrimary, style = MaterialTheme.typography.bodyLarge)
                }
                Text(
                    "${strings.version} $appVersion",
                    color = HubTextTertiary,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }

        Spacer(Modifier.height(8.dp))
    }
    if (showLapTraceDeleteConfirmation) {
        AlertDialog(
            onDismissRequest = { showLapTraceDeleteConfirmation = false },
            title = { Text("Delete shared lap traces?") },
            text = {
                Text("This removes your current uploaded lap traces. After accepting the current Terms and Privacy Policy, later session-best traces are shared automatically while signed in.")
            },
            confirmButton = {
                TextButton(onClick = {
                    showLapTraceDeleteConfirmation = false
                    onDeleteSharedLapTraces()
                }) {
                    Text("Delete traces")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLapTraceDeleteConfirmation = false }) {
                    Text("Cancel")
                }
            },
        )
    }
    if (showSessionLapDeleteConfirmation) {
        AlertDialog(
            onDismissRequest = { showSessionLapDeleteConfirmation = false },
            title = { Text("Delete shared session lap times?") },
            text = {
                Text(
                    "This removes your current app-recorded benchmark times. A later completed " +
                        "lap while signed in will be shared again automatically. Full telemetry " +
                        "traces can be deleted separately.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showSessionLapDeleteConfirmation = false
                    onDeleteSharedSessionLapTimes()
                }) {
                    Text("Delete times")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSessionLapDeleteConfirmation = false }) {
                    Text("Cancel")
                }
            },
        )
    }
    if (showManualLapPicker) {
        AlertDialog(
            onDismissRequest = { showManualLapPicker = false },
            title = { Text("Choose a manual lap profile") },
            text = {
                if (manualLaps.isEmpty()) {
                    Text("Enable manual shift buttons and complete a lap to create a profile.")
                } else {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        manualLaps.forEach { lap ->
                            val selected = ManualGearLapStore.selectedId(context, lap.trackId) == lap.id
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            ManualGearLapStore.select(context, lap.trackId, lap.id)
                                        }
                                        MadPlusVpnService.instance?.resetGearboxProfile()
                                        showManualLapPicker = false
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    Text(
                                        "${lap.trackId}${if (selected) " · ACTIVE" else ""}",
                                        color = if (selected) HubGreen else HubTextPrimary,
                                    )
                                    Text(
                                        "${String.format(Locale.US, "%.3f", lap.lapTimeMs / 1000f)} s · " +
                                            "${lap.shiftCount} shifts · car ${lap.carId ?: "unknown"}",
                                        color = HubTextTertiary,
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                            }
                        }
                        TextButton(
                            onClick = {
                                ManualGearLapStore.clearSelected(context)
                                MadPlusVpnService.instance?.resetGearboxProfile()
                                showManualLapPicker = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Clear all selected profiles", color = HubTextSecondary)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showManualLapPicker = false }) { Text("Close") }
            },
        )
    }
}

@Composable
private fun SettingsSection(
    title: String,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column {
        Text(
            title.uppercase(),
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
private fun SectionDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp)
            .height(1.dp)
            .background(HubBorder),
    )
}

@Composable
private fun LanguageRow(language: AppLanguage, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (selected) HubGreenDim else HubSurfaceAlt),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                language.tag,
                color = if (selected) HubGreen else HubTextTertiary,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.width(14.dp))
        Text(
            language.nativeName,
            color = HubTextPrimary,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                tint = HubGreen,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun HudChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) HubGreenDim else HubSurfaceAlt)
            .border(
                1.dp,
                if (selected) HubGreen else HubBorder,
                RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 9.dp),
    ) {
        Text(
            label,
            color = if (selected) HubGreen else HubTextSecondary,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun PlainRow(
    title: String,
    subtitle: String?,
    actionLabel: String? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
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
        if (onClick != null) {
            Icon(
                Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = HubTextTertiary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
