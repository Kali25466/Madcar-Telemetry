package com.olzhasstik.madplus.hub.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.Crossfade
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Tune
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import com.olzhasstik.madplus.R
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.ContentScale
import android.graphics.BitmapFactory
import com.olzhasstik.madplus.hub.data.TrackRecord
import com.olzhasstik.madplus.hub.i18n.LocalStrings
import com.olzhasstik.madplus.hub.theme.*
import com.olzhasstik.madplus.MadPlusVpnService
import com.olzhasstik.madplus.customhud.CustomHudStore
import com.olzhasstik.madplus.customhud.HudCategory
import com.olzhasstik.madplus.radar.ProximityArrowsView
import com.olzhasstik.madplus.radar.RadarAlerts
import com.olzhasstik.madplus.account.StartLightsCue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

enum class OverlayTarget(val label: String) {
    HUD("HUD"), RADAR("Radar"), PROXIMITY("Proximity arrows"), LAP_TIMER("Lap timer"), DELTA("CMRT delta"),
    PEDAL_TRACE("Pedal trace"), LEADERBOARD("Leaderboard"), HAZARD("Hazards"), START_LIGHTS("Start Lights")
}

@Composable
fun HudLayoutScreen(
    hudId: String,
    scale: Float,
    opacity: Float,
    hudPlaced: Boolean,
    selectedTarget: OverlayTarget,
    editing: Boolean,
    hudEnabled: Boolean,
    radarEnabled: Boolean,
    proximityEnabled: Boolean,
    radarOnlyNearby: Boolean,
    onRadarOnlyNearbyChange: (Boolean) -> Unit,
    radarNearbyRange: Float,
    onRadarNearbyRangeChange: (Float) -> Unit,
    proximityRedDistance: Float,
    onProximityRedDistanceChange: (Float) -> Unit,
    lapTimerEnabled: Boolean,
    deltaEnabled: Boolean,
    pedalTraceEnabled: Boolean,
    hazardEnabled: Boolean,
    startLightsEnabled: Boolean,
    leaderboardEnabled: Boolean,
    onTargetChange: (OverlayTarget) -> Unit,
    onHudEnabledChange: (Boolean) -> Unit,
    onRadarEnabledChange: (Boolean) -> Unit,
    onProximityEnabledChange: (Boolean) -> Unit,
    onLapTimerEnabledChange: (Boolean) -> Unit,
    onDeltaEnabledChange: (Boolean) -> Unit,
    onPedalTraceEnabledChange: (Boolean) -> Unit,
    onHazardEnabledChange: (Boolean) -> Unit,
    onStartLightsEnabledChange: (Boolean) -> Unit,
    onLeaderboardEnabledChange: (Boolean) -> Unit,
    overlayPermissionGranted: Boolean,
    onScaleChange: (Float) -> Unit,
    onOpacityChange: (Float) -> Unit,
    onHudIdChange: (String) -> Unit,
    onStartPlacing: () -> Unit,
    onStopPlacing: () -> Unit,
    onReset: () -> Unit,
    onRequestPermission: () -> Unit,
    personalBestRecords: List<TrackRecord> = emptyList(),
    onOpenCustomEditor: () -> Unit = {},
    onOpenMarket: () -> Unit = {},
    tuneRequest: Int = 0,
    onBack: () -> Unit = {},
) {
    val strings = LocalStrings.current
    val selectedEnabled = when (selectedTarget) {
        OverlayTarget.HUD -> hudEnabled
        OverlayTarget.RADAR -> radarEnabled
        OverlayTarget.PROXIMITY -> proximityEnabled
        OverlayTarget.LAP_TIMER -> lapTimerEnabled
        OverlayTarget.DELTA -> deltaEnabled
        OverlayTarget.PEDAL_TRACE -> pedalTraceEnabled
        OverlayTarget.HAZARD -> hazardEnabled
        OverlayTarget.START_LIGHTS -> startLightsEnabled
        OverlayTarget.LEADERBOARD -> leaderboardEnabled
    }


    var stage by rememberSaveable { mutableIntStateOf(0) }
    var optionsOpen by rememberSaveable { mutableStateOf(false) }
    // Overlay'e tek dokununca cikan ayar dugmesine basilinca sag kart acilir
    LaunchedEffect(tuneRequest) { if (tuneRequest > 0) optionsOpen = true }
    // Ekran acilinca secili overlay dogrudan sahnede gelsin
    LaunchedEffect(Unit) { if (overlayPermissionGranted && selectedEnabled) onStartPlacing() }
    val items = listOf(
        Triple(OverlayTarget.HUD, hudEnabled, onHudEnabledChange),
        Triple(OverlayTarget.RADAR, radarEnabled, onRadarEnabledChange),
        Triple(OverlayTarget.PROXIMITY, proximityEnabled, onProximityEnabledChange),
        Triple(OverlayTarget.LAP_TIMER, lapTimerEnabled, onLapTimerEnabledChange),
        Triple(OverlayTarget.DELTA, deltaEnabled, onDeltaEnabledChange),
        Triple(OverlayTarget.PEDAL_TRACE, pedalTraceEnabled, onPedalTraceEnabledChange),
        Triple(OverlayTarget.HAZARD, hazardEnabled, onHazardEnabledChange),
        Triple(OverlayTarget.START_LIGHTS, startLightsEnabled, onStartLightsEnabledChange),
        Triple(OverlayTarget.LEADERBOARD, leaderboardEnabled, onLeaderboardEnabledChange),
    ).filter { it.first != OverlayTarget.LEADERBOARD || MadPlusVpnService.FEATURE_HUD_LEADERBOARD }

    // Tam ekran yatay sahne: oyun goruntusu arkada. Overlay pencereleri ekranin gercek koordinatlarinda
    // durdugu icin burada surukledigin yer oyunda da ayni yer olur.
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Crossfade(targetState = stage, animationSpec = tween(350), label = "stage") { s ->
            Image(
                painter = painterResource(STAGE_IMAGES[s]),
                contentDescription = null,
                modifier = Modifier.fillMaxSize().clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null,
                ) { optionsOpen = false },
                contentScale = ContentScale.Crop,
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color(0x80000000), Color.Transparent, Color.Transparent, Color(0xB3000000))),
            ),
        )

        // Sol sutun: geri + overlay listesi (secmek icin dokun, acmak/kapatmak icin anahtar)
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .width(214.dp)
                .background(Brush.horizontalGradient(listOf(Color(0xF00B0F12), Color(0xCC0B0F12), Color.Transparent)))
                .padding(start = 8.dp, top = 8.dp, bottom = 8.dp, end = 30.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = HubTextPrimary)
                }
                Text("Overlays", color = HubTextPrimary, fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items.forEach { (target, enabled, onToggle) ->
                    val selected = selectedTarget == target
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) HubGreenDim else Color(0x99101418))
                            .border(1.dp, if (selected) HubGreen else Color(0x33FFFFFF), RoundedCornerShape(12.dp))
                            .clickable {
                                if (!selected) onTargetChange(target)
                                if (enabled && overlayPermissionGranted && (!selected || !editing)) onStartPlacing()
                            }
                            .padding(start = 12.dp, end = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            target.label,
                            modifier = Modifier.weight(1f),
                            color = if (selected) HubGreen else HubTextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Switch(
                            checked = enabled,
                            onCheckedChange = { on ->
                                onToggle(on)
                                if (on && overlayPermissionGranted) {
                                    if (!selected) onTargetChange(target)
                                    onStartPlacing()
                                }
                            },
                            modifier = Modifier.scale(0.78f),
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = HubBackground,
                                checkedTrackColor = HubGreen,
                                uncheckedThumbColor = HubTextSecondary,
                                uncheckedTrackColor = HubSurfaceAlt,
                                uncheckedBorderColor = HubBorder,
                            ),
                        )
                    }
                }
            }
        }

        // Sag ust: oyun gorunumunu degistir (arac/kamera)
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0x99101418))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            STAGE_IMAGES.forEachIndexed { i, res ->
                Image(
                    painter = painterResource(res),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(width = 44.dp, height = 20.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .border(
                            if (i == stage) 2.dp else 1.dp,
                            if (i == stage) HubGreen else Color(0x44FFFFFF),
                            RoundedCornerShape(6.dp),
                        )
                        .clickable { stage = i },
                )
            }
        }

        // Ust orta: izin kartı ya da yerlestirme ipucu
        Column(
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 56.dp).widthIn(max = 360.dp),
        ) {
            if (!overlayPermissionGranted) {
                PermissionCard(
                    title = strings.overlayPermission,
                    description = strings.overlayPermissionDesc,
                    action = strings.grantPermission,
                    onClick = onRequestPermission,
                )
            } else if (editing) {
                Text(
                    "Drag to move · pinch to resize · tap once for options",
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xCC0B0F12))
                        .border(1.dp, HubGreen, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    color = HubGreen,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }

        // Sag kart: secili overlay'in tum ayarlari (overlay'e tek dokununca cikan ayar dugmesiyle acilir)
        AnimatedVisibility(
            visible = optionsOpen,
            modifier = Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(340.dp)
                    .background(HubBackground.copy(alpha = 0.96f))
                    .border(1.dp, HubBorder)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        selectedTarget.label,
                        color = HubTextPrimary,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (hudPlaced) {
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier.clip(RoundedCornerShape(6.dp)).background(HubGreenDim)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(strings.hudPlacement, color = HubGreen, style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { optionsOpen = false }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Close", tint = HubTextSecondary)
                    }
                }
                Column(
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LabeledSlider(
                        label = strings.scale,
                        value = scale,
                        valueLabel = "${(scale * 100).roundToInt()}%",
                        range = if (selectedTarget == OverlayTarget.DELTA) 0.25f..2.0f else 0.45f..2.0f,
                        onValueChange = onScaleChange,
                    )
                    LabeledSlider(
                        label = strings.opacity,
                        value = opacity,
                        valueLabel = "${(opacity * 100).roundToInt()}%",
                        range = 0.0f..1.0f,
                        onValueChange = onOpacityChange,
                    )
                    OutlinedButton(
                        onClick = onReset,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, HubBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = HubTextPrimary),
                    ) {
                        Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(strings.resetLayout, maxLines = 1)
                    }
                    HorizontalDivider(color = HubBorder)
                    TargetOptions(
                        selectedTarget = selectedTarget,
                        hudId = hudId,
                        onHudIdChange = onHudIdChange,
                        radarOnlyNearby = radarOnlyNearby,
                        onRadarOnlyNearbyChange = onRadarOnlyNearbyChange,
                        radarNearbyRange = radarNearbyRange,
                        onRadarNearbyRangeChange = onRadarNearbyRangeChange,
                        proximityRedDistance = proximityRedDistance,
                        onProximityRedDistanceChange = onProximityRedDistanceChange,
                        onOpenCustomEditor = onOpenCustomEditor,
                    )
                }
            }
        }
    }
}

/** Sahne icin oyun goruntuleri (farkli araclarin kamera acilari). */
private val STAGE_IMAGES = intArrayOf(
    R.drawable.stage_1, R.drawable.stage_2, R.drawable.stage_3, R.drawable.stage_4,
    R.drawable.stage_5, R.drawable.stage_6, R.drawable.stage_7,
)

@Composable
private fun TargetOptions(
    selectedTarget: OverlayTarget,
    hudId: String,
    onHudIdChange: (String) -> Unit,
    radarOnlyNearby: Boolean,
    onRadarOnlyNearbyChange: (Boolean) -> Unit,
    radarNearbyRange: Float,
    onRadarNearbyRangeChange: (Float) -> Unit,
    proximityRedDistance: Float,
    onProximityRedDistanceChange: (Float) -> Unit,
    onOpenCustomEditor: () -> Unit,
) {
    val strings = LocalStrings.current
    if (selectedTarget == OverlayTarget.HAZARD) {
        Text(
            "Race hazards and flag alerts are shown while joined to a lobby.",
            color = HubTextSecondary,
            style = MaterialTheme.typography.bodySmall,
        )
    }
        if (selectedTarget == OverlayTarget.RADAR) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(HubSurface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OverlaySwitch("Show only near other cars", radarOnlyNearby, onRadarOnlyNearbyChange)
                Text(if (radarOnlyNearby) "Radar appears when another car approaches."
                    else "Radar is always visible. Background is transparent.",
                    color = HubTextSecondary, style = MaterialTheme.typography.bodySmall)
                Text(
                    "Directional alerts: yellow below " +
                        "${RadarAlerts.YELLOW_ALERT_METERS.roundToInt()} m, " +
                        "red below ${RadarAlerts.RED_ALERT_METERS.roundToInt()} m.",
                    color = HubTextSecondary, style = MaterialTheme.typography.bodySmall)
                LabeledSlider(
                    label = "Nearby visibility threshold",
                    value = radarNearbyRange,
                    valueLabel = "${radarNearbyRange.roundToInt()} m",
                    range = RadarAlerts.MIN_NEARBY_RANGE_METERS..RadarAlerts.MAX_NEARBY_RANGE_METERS,
                    onValueChange = onRadarNearbyRangeChange,
                )
            }

        }

        if (selectedTarget == OverlayTarget.PROXIMITY) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(HubSurface).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "Arrows show only cars behind you within 35 m on a rear 180° arc. " +
                        "Nearby cars turn red; " +
                        "alongside cars always use the full red arrow.",
                    color = HubTextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
                LabeledSlider(
                    label = "Red-arrow distance",
                    value = proximityRedDistance,
                    valueLabel = "${proximityRedDistance.roundToInt()} m",
                    range = ProximityArrowsView.MIN_RED_DISTANCE_METERS..
                        ProximityArrowsView.MAX_RED_DISTANCE_METERS,
                    onValueChange = onProximityRedDistanceChange,
                )
            }
        }

        if (selectedTarget == OverlayTarget.DELTA) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(HubSurface).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("CMRT delta-only widget", color = HubTextPrimary,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold)
                Text("Shows only the live delta value using the CMRT Archivo font.",
                    color = HubTextSecondary, style = MaterialTheme.typography.bodySmall)
            }

            if (selectedTarget == OverlayTarget.PEDAL_TRACE) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .background(HubSurface).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "Live trace against your fastest saved Mad+ lap at or above the configured " +
                            "world-record time for the detected car class and track.",
                        color = HubTextPrimary,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "Throttle is green, brake is red. The vertical marker follows lap distance; " +
                            "save a complete Mad+ lap to create a reference; no other track or class is used.",
                        color = HubTextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

        }

        if (selectedTarget == OverlayTarget.LEADERBOARD) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(HubSurface).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "F1-style local leaderboard",
                    color = HubTextPrimary,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Shows the game-provided driver order with the local driver centered. " +
                        "The RACE header is retained; the blue top-right reference panel is omitted.",
                    color = HubTextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        if (selectedTarget == OverlayTarget.START_LIGHTS) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(HubSurface).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Five-light race start",
                    color = HubTextPrimary,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "5L through 1L progressively add lights; GO smoothly clears the banner.",
                    color = HubTextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
                StartLightsPreview()
            }
        }

        if (selectedTarget == OverlayTarget.HUD) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(HubSurface)
                    .border(1.dp, HubBorder, RoundedCornerShape(16.dp))
                    .padding(16.dp),
            ) {
                Text(
                    strings.hudStyle,
                    color = HubTextPrimary,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HudChoice(
                        label = "CMRT",
                        selected = hudId == MadPlusVpnService.HUD_CMRT,
                        onClick = { onHudIdChange(MadPlusVpnService.HUD_CMRT) },
                    )
                    HudChoice(
                        label = "FH4",
                        selected = hudId == MadPlusVpnService.HUD_FH4,
                        onClick = { onHudIdChange(MadPlusVpnService.HUD_FH4) },
                    )
                    HudChoice(
                        label = "F1 2019",
                        selected = hudId == MadPlusVpnService.HUD_F1_2019,
                        onClick = { onHudIdChange(MadPlusVpnService.HUD_F1_2019) },
                    )
                    HudChoice(
                        label = "F1 2004",
                        selected = hudId == MadPlusVpnService.HUD_F1_2004,
                        onClick = { onHudIdChange(MadPlusVpnService.HUD_F1_2004) },
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (MadPlusVpnService.FEATURE_HUD_WEC_2016) {
                        HudChoice(
                            label = "WEC 2016",
                            selected = hudId == MadPlusVpnService.HUD_WEC_2016,
                            onClick = { onHudIdChange(MadPlusVpnService.HUD_WEC_2016) },
                        )
                    }
                    if (MadPlusVpnService.FEATURE_HUD_F1_2015_17) {
                        HudChoice(
                            label = "F1 2015-17",
                            selected = hudId == MadPlusVpnService.HUD_F1_2015_17,
                            onClick = { onHudIdChange(MadPlusVpnService.HUD_F1_2015_17) },
                        )
                    }
                    if (MadPlusVpnService.FEATURE_HUD_F1_2020) {
                        HudChoice(
                            label = "F1 2020",
                            selected = hudId == MadPlusVpnService.HUD_F1_2020,
                            onClick = { onHudIdChange(MadPlusVpnService.HUD_F1_2020) },
                        )
                    }
                    if (MadPlusVpnService.FEATURE_HUD_CUSTOM) {
                        HudChoice(
                            label = "Custom",
                            selected = hudId == MadPlusVpnService.HUD_CUSTOM,
                            onClick = { onHudIdChange(MadPlusVpnService.HUD_CUSTOM) },
                        )
                    }
                }
                if (MadPlusVpnService.FEATURE_HUD_F1_26) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HudChoice(
                            label = "F1 26",
                            selected = hudId == MadPlusVpnService.HUD_F1_26,
                            onClick = { onHudIdChange(MadPlusVpnService.HUD_F1_26) },
                        )
                    }
                }
                if (MadPlusVpnService.FEATURE_HUD_CUSTOM) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onOpenCustomEditor,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, HubGreen),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = HubGreen),
                    ) {
                        Text("Open HUD editor", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        val styleCategory = when (selectedTarget) {
            OverlayTarget.LAP_TIMER -> HudCategory.LAP_TIMER
            OverlayTarget.DELTA -> HudCategory.DELTA
            OverlayTarget.HAZARD -> HudCategory.FLAGS
            else -> null
        }
        if (styleCategory != null && MadPlusVpnService.FEATURE_HUD_CUSTOM) {
            CommunityStyleCard(styleCategory, onOpenCustomEditor)
        }


}

@Composable
private fun StartLightsPreview() {
    val context = LocalContext.current
    val previewCues = remember {
        listOf(
            StartLightsCue.ONE_LIGHT,
            StartLightsCue.TWO_LIGHTS,
            StartLightsCue.THREE_LIGHTS,
            StartLightsCue.FOUR_LIGHTS,
            StartLightsCue.FIVE_LIGHTS,
        )
    }
    val bitmaps = remember(context) {
        previewCues.associateWith { cue ->
            context.assets.open("start_lights/${cue.fileName}").use { stream ->
                BitmapFactory.decodeStream(stream)?.asImageBitmap()
            }
        }
    }
    var cue by remember { mutableStateOf(previewCues.first()) }
    var visible by remember { mutableStateOf(true) }
    LaunchedEffect(previewCues) {
        while (isActive) {
            visible = true
            previewCues.forEach {
                cue = it
                delay(520L)
            }
            visible = false
            delay(700L)
        }
    }
    val imageAlpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(180),
        label = "start-lights-preview-alpha",
    )
    Crossfade(targetState = cue, animationSpec = tween(140), label = "start-lights-preview") {
        bitmaps[it]?.let { bitmap ->
            Image(
                bitmap = bitmap,
                contentDescription = "Start lights preview",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(88.dp)
                    .alpha(imageAlpha),
            )
        }
    }
}

@Composable
private fun OverlaySwitch(label: String, enabled: Boolean, onChanged: (Boolean) -> Unit) {
    val strings = LocalStrings.current
    Row(
        Modifier.fillMaxWidth().clickable { onChanged(!enabled) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = HubTextPrimary, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f))
        Text(if (enabled) strings.on else strings.off, color = HubTextSecondary,
            style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.width(12.dp))
        Switch(checked = enabled, onCheckedChange = onChanged,
            colors = SwitchDefaults.colors(checkedTrackColor = HubGreen))
    }
}

/** Picks the built-in look or one of the user's own layouts for this overlay. */
@Composable
private fun CommunityStyleCard(category: HudCategory, onOpenEditor: () -> Unit) {
    val context = LocalContext.current
    var layouts by remember(category) { mutableStateOf(CustomHudStore.list(context, category)) }
    var activeId by remember(category) { mutableStateOf(CustomHudStore.activeId(context, category)) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(HubSurface)
            .border(1.dp, HubBorder, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "${category.label} style",
            color = HubTextPrimary,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            "Use the built-in look or one of your own ${category.label.lowercase()} layouts. " +
                "Layouts come from the HUD editor or the HUD Marketplace.",
            color = HubTextSecondary,
            style = MaterialTheme.typography.bodySmall,
        )
        HudChoice(
            label = "Default",
            selected = activeId == null || layouts.none { it.id == activeId },
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                CustomHudStore.clearActive(context, category)
                activeId = null
                MadPlusVpnService.instance?.requestOverlayRefresh()
            },
        )
        layouts.forEach { layout ->
            HudChoice(
                label = layout.name,
                selected = activeId == layout.id,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    CustomHudStore.setActive(context, layout)
                    activeId = layout.id
                    MadPlusVpnService.instance?.requestOverlayRefresh()
                },
            )
        }
        if (layouts.isEmpty()) {
            Text(
                "You have no saved ${category.label.lowercase()} layouts yet.",
                color = HubTextTertiary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        OutlinedButton(
            onClick = onOpenEditor,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, HubGreen),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = HubGreen),
        ) {
            Text("Open HUD editor", fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun HudChoice(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier.height(44.dp),
        shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) HubGreen else HubSurfaceAlt,
            contentColor = if (selected) HubBackground else HubTextPrimary,
        ),
        border = BorderStroke(1.dp, if (selected) HubGreen else HubBorder),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
    ) {
        Text(
            label,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    valueLabel: String,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, color = HubTextPrimary, style = MaterialTheme.typography.bodyLarge)
            Text(valueLabel, color = HubGreen, style = MaterialTheme.typography.bodyMedium)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = HubGreen,
                activeTrackColor = HubGreen,
                inactiveTrackColor = HubSurfaceAlt,
            ),
        )
    }
}

@Composable
private fun PermissionCard(
    title: String,
    description: String,
    action: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(HubPurpleDim)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.Warning,
                contentDescription = null,
                tint = HubPurple,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                title,
                color = HubTextPrimary,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(description, color = HubTextSecondary, style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(HubPurple)
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(
                action,
                color = HubTextPrimary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
