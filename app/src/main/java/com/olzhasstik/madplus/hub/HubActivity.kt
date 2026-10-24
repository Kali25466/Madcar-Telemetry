package com.olzhasstik.madplus.hub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.net.VpnService
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Cable
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.launch
import com.olzhasstik.madplus.MadPlusVpnService
import com.olzhasstik.madplus.auth.AuthController
import com.olzhasstik.madplus.auth.AuthState
import com.olzhasstik.madplus.hub.data.MadPlusPrefs
import com.olzhasstik.madplus.hub.i18n.AppStrings
import com.olzhasstik.madplus.hub.i18n.LocalStrings
import com.olzhasstik.madplus.hub.i18n.stringsFor
import com.olzhasstik.madplus.hub.screens.ConnectionScreen
import com.olzhasstik.madplus.hub.screens.DeveloperSettingsScreen
import com.olzhasstik.madplus.hub.screens.HomeScreen
import com.olzhasstik.madplus.hub.screens.HudLayoutScreen
import com.olzhasstik.madplus.hub.screens.OverlayTarget
import com.olzhasstik.madplus.hub.screens.LoginScreen
import com.olzhasstik.madplus.hub.screens.ProfileScreen
import com.olzhasstik.madplus.hub.screens.ProfileSetupScreen
import com.olzhasstik.madplus.hub.screens.ProfileUiState
import com.olzhasstik.madplus.hub.screens.MoreScreen
import com.olzhasstik.madplus.hub.screens.LeagueDetailScreen
import com.olzhasstik.madplus.hub.screens.LapAnalysisScreen
import com.olzhasstik.madplus.hub.screens.LeaguesScreen
import com.olzhasstik.madplus.hub.screens.SettingsScreen
import com.olzhasstik.madplus.hub.screens.TrackDetailScreen
import com.olzhasstik.madplus.hub.screens.TracksScreen
import com.olzhasstik.madplus.hub.screens.TelemetryScreen
import com.olzhasstik.madplus.hub.screens.CommunityTrackDetailScreen
import com.olzhasstik.madplus.hub.screens.LiveRaceScreen
import com.olzhasstik.madplus.hub.state.MadPlusState
import com.olzhasstik.madplus.hub.theme.*
import com.olzhasstik.madplus.auth.MadPlusSession
import com.olzhasstik.madplus.customhud.CustomHudEditorScreen






class HubActivity : ComponentActivity() {

    private lateinit var auth: AuthController

    override fun onStart() {
        super.onStart()
        com.olzhasstik.madplus.net.PresenceReporter.acquire(this)
    }

    override fun onStop() {
        com.olzhasstik.madplus.net.PresenceReporter.release()
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        
        com.olzhasstik.madplus.hub.debug.CrashLogger.install(this)
        auth = AuthController(applicationContext)
        
        auth.onDeepLink(intent?.data)
        setContent {
            MadPlusHubTheme {
                val state by auth.state.collectAsState()
                val activity = this@HubActivity
                var legalAccepted by remember {
                    mutableStateOf(com.olzhasstik.madplus.hub.legal.LegalConsent.isAccepted(activity))
                }
                var loginBoxChecked by remember { mutableStateOf(legalAccepted) }
                val acceptLegal = {
                    com.olzhasstik.madplus.hub.legal.LegalConsent.accept(activity)
                    legalAccepted = true
                    com.olzhasstik.madplus.hub.data.LapTraceSharing.submitSavedSessionLapsOnce(activity)
                    com.olzhasstik.madplus.hub.data.LapTraceSharing.flushPendingSessionLaps(activity)
                }
                when (val current = state) {
                    is AuthState.Loading -> SplashScreen()

                    is AuthState.SignedOut -> LoginScreen(
                        isWorking = false,
                        error = current.error,
                        legalAccepted = loginBoxChecked,
                        onLegalAcceptedChange = { loginBoxChecked = it },
                        onSignIn = {
                            acceptLegal()
                            auth.signIn()
                        },
                        onDismissError = { auth.dismissError() },
                    )

                    is AuthState.Working -> LoginScreen(
                        isWorking = true,
                        error = null,
                        legalAccepted = true,
                        onLegalAcceptedChange = {},
                        onSignIn = {},
                        onDismissError = {},
                    )

                    is AuthState.NeedsProfile -> if (!legalAccepted) {
                        com.olzhasstik.madplus.hub.screens.LegalConsentGate(
                            onAccept = { acceptLegal() },
                            onSignOut = { auth.signOut() },
                        )
                    } else ProfileSetupScreen(
                        discordDisplayName = current.session.displayName,
                        initialInGameName = current.session.inGameName,
                        initialNumber = current.session.racingNumber,
                        initialNationality = current.session.nationality,
                        error = current.error,
                        onSubmit = { name, number, nationality ->
                            auth.completeProfile(name, number, nationality)
                        },
                        onSignOut = { auth.signOut() },
                    )

                    is AuthState.SignedIn -> if (!legalAccepted) {
                        com.olzhasstik.madplus.hub.screens.LegalConsentGate(
                            onAccept = { acceptLegal() },
                            onSignOut = { auth.signOut() },
                        )
                    } else HubRoot(
                        session = current.session,
                        onSignOut = { auth.signOut() },
                    )
                }
            }
        }
    }

    



    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        auth.onDeepLink(intent.data)
    }

    override fun onDestroy() {
        auth.close()
        super.onDestroy()
    }
}


@Composable
private fun SplashScreen() {
    HubBackdrop {
        Column(
            modifier = Modifier.fillMaxSize().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(78.dp)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(24.dp))
                    .background(
                        androidx.compose.ui.graphics.Brush.linearGradient(
                            listOf(HubGreen, HubCyan),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "M+",
                    color = HubTextOnAccent,
                    fontWeight = FontWeight.Black,
                    style = MaterialTheme.typography.headlineMedium,
                )
            }
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("MAD", color = HubTextPrimary, style = MaterialTheme.typography.displaySmall)
                Text("+", color = HubGreen, style = MaterialTheme.typography.displaySmall)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "MOTORSPORTS TELEMETRY",
                color = HubTextTertiary,
                style = MaterialTheme.typography.labelSmall,
                letterSpacing = 2.sp,
            )
            Spacer(Modifier.height(28.dp))
            LinearProgressIndicator(
                modifier = Modifier.width(112.dp).height(3.dp).clip(androidx.compose.foundation.shape.CircleShape),
                color = HubGreen,
                trackColor = HubSurfaceAlt,
            )
        }
    }
}

private data class HubTab(
    val route: String,
    @androidx.annotation.DrawableRes val icon: Int,
    @androidx.annotation.DrawableRes val selectedIcon: Int,
    val label: (AppStrings) -> String,
)






private val hubTabs = listOf(
    HubTab("home", com.olzhasstik.madplus.R.drawable.ui_home, com.olzhasstik.madplus.R.drawable.ui_home_solid) { it.navHome },
    HubTab("connection", com.olzhasstik.madplus.R.drawable.ui_plug, com.olzhasstik.madplus.R.drawable.ui_plug_solid) { it.navConnection },
    HubTab("telemetry", com.olzhasstik.madplus.R.drawable.ui_tachometer, com.olzhasstik.madplus.R.drawable.ui_tachometer_solid) { it.navTelemetry },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HubRoot(
    session: MadPlusSession,
    onSignOut: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context as ComponentActivity
    val coroutineScope = rememberCoroutineScope()

    var language by remember { mutableStateOf(MadPlusPrefs.language(context)) }
    var hudId by remember { mutableStateOf(MadPlusPrefs.hudId(context)) }
    var hudScale by remember { mutableStateOf(MadPlusPrefs.hudScale(context)) }
    var hudOpacity by remember { mutableStateOf(MadPlusPrefs.hudOpacity(context)) }
    var hudPlaced by remember { mutableStateOf(MadPlusPrefs.isHudPlaced(context)) }
    var hudEnabled by remember { mutableStateOf(MadPlusPrefs.hudEnabled(context)) }
    var radarEnabled by remember { mutableStateOf(MadPlusPrefs.radarEnabled(context)) }
    var proximityEnabled by remember { mutableStateOf(MadPlusPrefs.proximityEnabled(context)) }
    var radarOnlyNearby by remember { mutableStateOf(MadPlusPrefs.radarOnlyNearby(context)) }
    var radarNearbyRange by remember { mutableStateOf(MadPlusPrefs.radarNearbyRange(context)) }
    var proximityRedDistance by remember {
        mutableStateOf(MadPlusPrefs.proximityRedDistance(context))
    }
    var radarScale by remember { mutableStateOf(MadPlusPrefs.radarScale(context)) }
    var radarOpacity by remember { mutableStateOf(MadPlusPrefs.radarOpacity(context)) }
    var radarPlaced by remember { mutableStateOf(MadPlusPrefs.isRadarPlaced(context)) }
    var proximityScale by remember { mutableStateOf(MadPlusPrefs.proximityScale(context)) }
    var proximityOpacity by remember { mutableStateOf(MadPlusPrefs.proximityOpacity(context)) }
    var proximityPlaced by remember { mutableStateOf(MadPlusPrefs.isProximityPlaced(context)) }
    var lapTimerEnabled by remember { mutableStateOf(MadPlusPrefs.lapTimerEnabled(context)) }
    var deltaEnabled by remember { mutableStateOf(MadPlusPrefs.deltaEnabled(context)) }
    var lapTimerScale by remember { mutableStateOf(MadPlusPrefs.lapTimerScale(context)) }
    var lapTimerOpacity by remember { mutableStateOf(MadPlusPrefs.lapTimerOpacity(context)) }
    var lapTimerPlaced by remember { mutableStateOf(MadPlusPrefs.isLapTimerPlaced(context)) }
    var deltaScale by remember { mutableStateOf(MadPlusPrefs.deltaScale(context)) }
    var deltaOpacity by remember { mutableStateOf(MadPlusPrefs.deltaOpacity(context)) }
    var hazardEnabled by remember { mutableStateOf(MadPlusPrefs.hazardEnabled(context)) }
    var hazardScale by remember { mutableStateOf(MadPlusPrefs.hazardScale(context)) }
    var hazardOpacity by remember { mutableStateOf(MadPlusPrefs.hazardOpacity(context)) }
    var hazardPlaced by remember { mutableStateOf(MadPlusPrefs.isHazardPlaced(context)) }
    var startLightsEnabled by remember { mutableStateOf(MadPlusPrefs.startLightsEnabled(context)) }
    var startLightsScale by remember { mutableStateOf(MadPlusPrefs.startLightsScale(context)) }
    var startLightsOpacity by remember { mutableStateOf(MadPlusPrefs.startLightsOpacity(context)) }
    var startLightsPlaced by remember { mutableStateOf(MadPlusPrefs.isStartLightsPlaced(context)) }
    var leaderboardEnabled by remember { mutableStateOf(MadPlusPrefs.leaderboardEnabled(context)) }
    var manualGearEnabled by remember {
        mutableStateOf(
            context.getSharedPreferences(MadPlusVpnService.PREFS_NAME, android.content.Context.MODE_PRIVATE)
                .getBoolean(MadPlusVpnService.PREF_MANUAL_GEAR_ENABLED, false),
        )
    }
    var manualGearScale by remember {
        mutableStateOf(
            context.getSharedPreferences(MadPlusVpnService.PREFS_NAME, android.content.Context.MODE_PRIVATE)
                .getFloat(MadPlusVpnService.PREF_MANUAL_GEAR_SCALE, 1f),
        )
    }
    var manualGearOpacity by remember {
        mutableStateOf(
            context.getSharedPreferences(MadPlusVpnService.PREFS_NAME, android.content.Context.MODE_PRIVATE)
                .getFloat(MadPlusVpnService.PREF_MANUAL_GEAR_OPACITY, 0.85f),
        )
    }
    var manualGearPlaced by remember {
        mutableStateOf(
            context.getSharedPreferences(MadPlusVpnService.PREFS_NAME, android.content.Context.MODE_PRIVATE).let {
                it.contains(MadPlusVpnService.PREF_MANUAL_GEAR_UP_X) ||
                    it.contains(MadPlusVpnService.PREF_MANUAL_GEAR_DOWN_X) ||
                    it.contains(MadPlusVpnService.PREF_MANUAL_GEAR_LEGACY_X)
            },
        )
    }
    var manualGearEditing by remember { mutableStateOf(false) }
    var leaderboardScale by remember { mutableStateOf(MadPlusPrefs.leaderboardScale(context)) }
    var leaderboardOpacity by remember { mutableStateOf(MadPlusPrefs.leaderboardOpacity(context)) }
    var leaderboardPlaced by remember { mutableStateOf(MadPlusPrefs.isLeaderboardPlaced(context)) }
    var selectedTarget by remember { mutableStateOf(OverlayTarget.HUD) }
    var telemetryFolderConfigured by remember {
        mutableStateOf(MadPlusPrefs.telemetryTreeUri(context) != null)
    }
    var chamyDataCollectionEnabled by remember {
        mutableStateOf(MadPlusPrefs.chamyDataCollectionEnabled(context))
    }
    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }

    
    var pendingOverlayAction by remember { mutableStateOf<String?>(null) }

    val deleteSharedLapTraces: () -> Unit = {
        coroutineScope.launch {
            try {
                com.olzhasstik.madplus.hub.data.LapTraceSharing.deleteMyTraces(context)
                Toast.makeText(context, "Uploaded lap traces deleted", Toast.LENGTH_SHORT).show()
            } catch (error: Exception) {
                Log.e("MadPlusLapTrace", "Unable to delete shared lap traces", error)
                Toast.makeText(
                    context,
                    "Lap traces could not be deleted. Check your connection and try again.",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }
    val deleteSharedSessionLapTimes: () -> Unit = {
        coroutineScope.launch {
            try {
                com.olzhasstik.madplus.hub.data.LapTraceSharing.deleteMySessionLaps(context)
                Toast.makeText(context, "Shared session lap times deleted", Toast.LENGTH_SHORT).show()
            } catch (error: Exception) {
                Log.e("MadPlusLapTrace", "Unable to delete shared session lap times", error)
                Toast.makeText(
                    context,
                    "Session lap times could not be deleted. Check your connection and try again.",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    val overlayLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        
        
        val granted = Settings.canDrawOverlays(context)
        overlayGranted = granted
        MadPlusState.hudPermissionMissing = !granted
        val action = pendingOverlayAction
        pendingOverlayAction = null
        if (granted && action != null) context.sendServiceAction(action)
    }

    fun requestOverlayPermission(then: String?) {
        pendingOverlayAction = then
        overlayLauncher.launch(
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            )
        )
    }

    fun beginSession() {
        context.sendServiceAction(MadPlusVpnService.ACTION_START)
        if (!MadPlusPrefs.hudEnabled(context) && !MadPlusPrefs.radarEnabled(context) &&
            !MadPlusPrefs.proximityEnabled(context) &&
            !MadPlusPrefs.lapTimerEnabled(context) && !MadPlusPrefs.hazardEnabled(context) &&
            !MadPlusPrefs.startLightsEnabled(context) &&
            !MadPlusPrefs.leaderboardEnabled(context) && !context.getSharedPreferences(
                MadPlusVpnService.PREFS_NAME,
                android.content.Context.MODE_PRIVATE,
            ).getBoolean(MadPlusVpnService.PREF_MANUAL_GEAR_ENABLED, false)) {
            MadPlusState.hudPermissionMissing = false
            return
        }
        if (Settings.canDrawOverlays(context)) {
            overlayGranted = true
            MadPlusState.hudPermissionMissing = false
            context.sendServiceAction(MadPlusVpnService.ACTION_OVERLAYS_SYNC)
        } else {
            overlayGranted = false
            MadPlusState.hudPermissionMissing = true
            requestOverlayPermission(MadPlusVpnService.ACTION_OVERLAYS_SYNC)
        }
    }

    fun applyOverlayPreferences() {
        MadPlusVpnService.instance?.requestOverlayRefresh()
        if (MadPlusState.sessionActive) {
            context.sendServiceAction(MadPlusVpnService.ACTION_OVERLAYS_SYNC)
        }
        if (MadPlusState.sessionActive &&
            (hudEnabled || radarEnabled || proximityEnabled || lapTimerEnabled || hazardEnabled ||
                startLightsEnabled || leaderboardEnabled || manualGearEnabled) &&
            !Settings.canDrawOverlays(context)) {
            requestOverlayPermission(MadPlusVpnService.ACTION_OVERLAYS_SYNC)
        }
    }

    fun finishPlacement() {
        
        
        MadPlusVpnService.instance?.finishOverlayEditing()
        manualGearEditing = false
        hudPlaced = MadPlusPrefs.isHudPlaced(context)
        hudScale = MadPlusPrefs.hudScale(context)
        radarPlaced = MadPlusPrefs.isRadarPlaced(context)
        radarScale = MadPlusPrefs.radarScale(context)
        proximityPlaced = MadPlusPrefs.isProximityPlaced(context)
        proximityScale = MadPlusPrefs.proximityScale(context)
        proximityOpacity = MadPlusPrefs.proximityOpacity(context)
        lapTimerPlaced = MadPlusPrefs.isLapTimerPlaced(context)
        lapTimerScale = MadPlusPrefs.lapTimerScale(context)
        hazardPlaced = MadPlusPrefs.isHazardPlaced(context)
        hazardScale = MadPlusPrefs.hazardScale(context)
        hazardOpacity = MadPlusPrefs.hazardOpacity(context)
        startLightsPlaced = MadPlusPrefs.isStartLightsPlaced(context)
        startLightsScale = MadPlusPrefs.startLightsScale(context)
        startLightsOpacity = MadPlusPrefs.startLightsOpacity(context)
        leaderboardPlaced = MadPlusPrefs.isLeaderboardPlaced(context)
        leaderboardScale = MadPlusPrefs.leaderboardScale(context)
        leaderboardOpacity = MadPlusPrefs.leaderboardOpacity(context)
        val manualPrefs = context.getSharedPreferences(
            MadPlusVpnService.PREFS_NAME,
            android.content.Context.MODE_PRIVATE,
        )
        manualGearPlaced =
            manualPrefs.contains(MadPlusVpnService.PREF_MANUAL_GEAR_UP_X) ||
                manualPrefs.contains(MadPlusVpnService.PREF_MANUAL_GEAR_DOWN_X) ||
                manualPrefs.contains(MadPlusVpnService.PREF_MANUAL_GEAR_LEGACY_X)
        manualGearScale = manualPrefs.getFloat(MadPlusVpnService.PREF_MANUAL_GEAR_SCALE, 1f)
        manualGearOpacity = manualPrefs.getFloat(MadPlusVpnService.PREF_MANUAL_GEAR_OPACITY, 0.85f)
    }

    val vpnLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) beginSession()
    }

    val telemetryFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val treeUri = result.data?.data ?: return@rememberLauncherForActivityResult
        val resultFlags = result.data?.flags ?: 0
        val flags = resultFlags.and(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        if ((flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == 0 ||
            (resultFlags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) == 0
        ) {
            Toast.makeText(context, "The selected folder did not grant persistent write access.", Toast.LENGTH_LONG)
                .show()
            return@rememberLauncherForActivityResult
        }
        try {
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
        } catch (error: SecurityException) {
            Log.e("HubActivity", "Could not persist telemetry folder access", error)
            Toast.makeText(context, "Folder access could not be saved. Please choose the folder again.",
                Toast.LENGTH_LONG).show()
            return@rememberLauncherForActivityResult
        } catch (error: IllegalArgumentException) {
            Log.e("HubActivity", "Telemetry folder URI was rejected", error)
            Toast.makeText(context, "The selected folder is not available. Please choose another folder.",
                Toast.LENGTH_LONG).show()
            return@rememberLauncherForActivityResult
        }
        val permission = context.contentResolver.persistedUriPermissions
            .firstOrNull { it.uri == treeUri && it.isWritePermission }
        if (permission == null) {
            Log.e("HubActivity", "Telemetry folder write permission was not persisted: $treeUri")
            Toast.makeText(context, "Folder write access could not be verified. Please choose it again.",
                Toast.LENGTH_LONG).show()
            return@rememberLauncherForActivityResult
        }
        MadPlusPrefs.setTelemetryTreeUri(context, treeUri.toString())
        telemetryFolderConfigured = true
        Toast.makeText(context, "Telemetry folder selected.", Toast.LENGTH_SHORT).show()
    }

    fun chooseTelemetryFolder() {
        telemetryFolderLauncher.launch(
            Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            },
        )
    }

    fun startSession() {
        val prepare = VpnService.prepare(context)
        if (prepare == null) beginSession() else vpnLauncher.launch(prepare)
    }

    fun stopSession() {
        context.sendServiceAction(MadPlusVpnService.ACTION_STOP)
    }

    val navController = rememberNavController()
    
    var showAddLeague by remember { mutableStateOf(false) }
    var showMarketMenu by remember { mutableStateOf(false) }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val strings = stringsFor(language)
    val isRootTab = hubTabs.any { it.route == currentRoute }

    CompositionLocalProvider(LocalStrings provides strings) {
        Scaffold(
            containerColor = HubBackground,
            topBar = {
                if (currentRoute != "customHudEditor" && currentRoute != "hudBlockCode" && currentRoute != "hudLayout") Column {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(
                                androidx.compose.ui.graphics.Brush.horizontalGradient(
                                    listOf(HubGreen, HubCyan, HubPurple),
                                ),
                            ),
                    )
                    TopAppBar(
                        modifier = Modifier.padding(horizontal = 8.dp),
                        title = {
                            AnimatedContent(
                                targetState = when (currentRoute) {
                                    "more" -> strings.more
                                    "leagues", "leagueDetail/{guildId}" -> strings.navLeagues
                                    "accounts" -> "Profile"
                                    "settings" -> strings.settings
                                    "hudLayout" -> strings.hudLayoutTitle
                                    "hudMarket" -> "HUD Marketplace"
                                    "hudMarket/{code}" -> "HUD"
                                    "hudPublish" -> "Publish HUD"
                                    "telemetryTrack/{trackId}" -> "TIME TRIAL COMPARISON"
                                    "developerSettings" -> "Developer Settings"
                                    "leaderboard" -> "Leaderboard"
                                    else -> "MAD+"
                                },
                                transitionSpec = {
                                    (fadeIn() + androidx.compose.animation.slideInHorizontally { it / 4 }) togetherWith
                                        (fadeOut() + androidx.compose.animation.slideOutHorizontally { -it / 4 })
                                },
                                label = "hub-title",
                            ) { title ->
                                Text(
                                    title,
                                    color = HubTextPrimary,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Black,
                                )
                            }
                        },
                        navigationIcon = {
                            if (!isRootTab) {
                                IconButton(onClick = { navController.popBackStack() }) {
                                    Icon(
                                        Icons.Filled.ArrowBack,
                                        contentDescription = strings.back,
                                        tint = HubTextPrimary,
                                    )
                                }
                            }
                        },
                        actions = {
                            if (currentRoute == "leagues") {
                                IconButton(onClick = { showAddLeague = true }) {
                                    Icon(Icons.Filled.Add, contentDescription = "Add your league", tint = HubGreen)
                                }
                            }
                            if (currentRoute == "hudMarket") {
                                Box {
                                    IconButton(onClick = { showMarketMenu = true }) {
                                        Icon(Icons.Filled.Add, contentDescription = "Create or publish a HUD", tint = HubGreen)
                                    }
                                    DropdownMenu(
                                        expanded = showMarketMenu,
                                        onDismissRequest = { showMarketMenu = false },
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Create a HUD") },
                                            onClick = {
                                                showMarketMenu = false
                                                navController.navigate("customHudEditor")
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Publish my HUDs") },
                                            onClick = {
                                                showMarketMenu = false
                                                navController.navigate("hudPublish")
                                            },
                                        )
                                    }
                                }
                            }
                            if (isRootTab) {
                                IconButton(onClick = { navController.navigate("more") }) {
                                    Icon(
                                        Icons.Filled.MoreHoriz,
                                        contentDescription = strings.more,
                                        tint = HubCyan,
                                    )
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = HubBackground.copy(alpha = 0.94f),
                            titleContentColor = HubTextPrimary,
                        ),
                    )
                }
            },
            bottomBar = {
                
                if (isRootTab) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(26.dp))
                            .background(
                                androidx.compose.ui.graphics.Brush.verticalGradient(
                                    listOf(Color(0xFF182126), HubSurface),
                                ),
                            )
                            .border(
                                1.dp,
                                HubBorder.copy(alpha = 0.9f),
                                androidx.compose.foundation.shape.RoundedCornerShape(26.dp),
                            ),
                    ) {
                        NavigationBar(
                            containerColor = Color.Transparent,
                            tonalElevation = 0.dp,
                        ) {
                            hubTabs.forEach { tab ->
                                val label = tab.label(strings)
                                NavigationBarItem(
                                    selected = currentRoute == tab.route,
                                    onClick = {
                                        if (currentRoute != tab.route) {
                                            navController.navigate(tab.route) {
                                                popUpTo("home") { saveState = true }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        }
                                    },
                                    icon = {
                                        val selected = currentRoute == tab.route
                                        val scale by animateFloatAsState(
                                            targetValue = if (selected) 1.08f else 1f,
                                            animationSpec = spring(
                                                dampingRatio = 0.72f,
                                                stiffness = 650f,
                                            ),
                                            label = "tab-scale-${tab.route}",
                                        )
                                        val tint by animateColorAsState(
                                            targetValue = if (selected) HubGreen else HubTextSecondary,
                                            label = "tab-tint-${tab.route}",
                                        )
                                        Icon(
                                            androidx.compose.ui.res.painterResource(if (selected) tab.selectedIcon else tab.icon),
                                            contentDescription = label,
                                            tint = tint,
                                            modifier = Modifier.scale(scale),
                                        )
                                    },
                                    label = { Text(label) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = HubGreen,
                                        selectedTextColor = HubGreen,
                                        unselectedIconColor = HubTextTertiary,
                                        unselectedTextColor = HubTextTertiary,
                                        indicatorColor = HubGreenDim,
                                    ),
                                )
                            }
                        }
                    }
                }
            },
        ) { padding ->
            
            
            
            
            NavHost(
                navController = navController,
                startDestination = "home",
                modifier = Modifier.padding(if (currentRoute == "hudLayout") PaddingValues(0.dp) else padding),
                enterTransition = {
                    fadeIn(tween(260)) +
                        androidx.compose.animation.slideInHorizontally(tween(320)) { it / 10 }
                },
                exitTransition = {
                    fadeOut(tween(180)) +
                        androidx.compose.animation.slideOutHorizontally(tween(220)) { -it / 10 }
                },
                popEnterTransition = {
                    fadeIn(tween(240)) +
                        androidx.compose.animation.slideInHorizontally(tween(280)) { -it / 10 }
                },
                popExitTransition = {
                    fadeOut(tween(160)) +
                        androidx.compose.animation.slideOutHorizontally(tween(200)) { it / 10 }
                },
            ) {
                composable("home") {
                    HomeScreen(
                        username = session.inGameName ?: session.displayName,
                        accountId = session.accountId,
                        accessToken = session.accessToken,
                        onOpenSessionAnalysis = { sessionId ->
                            navController.navigate("sessionAnalysis/$sessionId")
                        },
                        onOpenConnection = { navController.navigate("connection") },
                        onOpenTelemetry = { navController.navigate("telemetry") },
                    )
                }

                composable(
                    "sessionAnalysis/{sessionId}",
                    arguments = listOf(navArgument("sessionId") { type = NavType.LongType }),
                ) { entry ->
                    LapAnalysisScreen(
                        sessionId = entry.arguments?.getLong("sessionId") ?: 0L,
                        onBack = { navController.popBackStack() },
                    )
                }

                composable("connection") {
                    ConnectionScreen(
                        hudId = hudId,
                        hudPlaced = hudPlaced,
                        onStartSession = { startSession() },
                        onStopSession = { stopSession() },
                        onOpenHudLayout = { navController.navigate("hudLayout") },
                    )
                }

                composable("telemetry") {
                    TelemetryScreen(
                        onOpenTrack = { trackId ->
                            navController.navigate("telemetryTrack/${Uri.encode(trackId)}")
                        },
                        onOpenLiveRace = { navController.navigate("liveRace") },
                        onOpenRaceReview = { navController.navigate("raceReview") },
                    )
                }
                composable("raceReview") {
                    com.olzhasstik.madplus.hub.screens.RaceReviewScreen(onBack = { navController.popBackStack() })
                }
                composable("about") {
                    com.olzhasstik.madplus.hub.screens.AboutScreen(session = session, onBack = { navController.popBackStack() })
                }
                composable("liveRace") {
                    LiveRaceScreen(onBack = { navController.popBackStack() })
                }
                composable(
                    "telemetryTrack/{trackId}",
                    arguments = listOf(navArgument("trackId") { type = NavType.StringType }),
                ) { entry ->
                    CommunityTrackDetailScreen(
                        trackId = entry.arguments?.getString("trackId").orEmpty(),
                        onOpenLapAnalysis = { sessionId ->
                            navController.navigate("sessionAnalysis/$sessionId")
                        },
                    )
                }

                composable("more") {
                    MoreScreen(onItemClick = { route -> route?.let { navController.navigate(it) } })
                }

                composable("leagues") {
                    LeaguesScreen(
                        accessToken = session.accessToken,
                        showAddDialog = showAddLeague,
                        onDismissAddDialog = { showAddLeague = false },
                        onLeagueClick = { guildId -> navController.navigate("leagueDetail/$guildId") },
                    )
                }

                composable(
                    "leagueDetail/{guildId}",
                    arguments = listOf(navArgument("guildId") { type = NavType.StringType }),
                ) { entry ->
                    LeagueDetailScreen(
                        accessToken = session.accessToken,
                        guildId = entry.arguments?.getString("guildId") ?: "",
                    )
                }

                composable("accounts") {
                    
                    
                    
                    val records = remember(session.accountId) {
                        com.olzhasstik.madplus.hub.data.TrackRecordsStore(context)
                            .personalBests(session.accountId)
                    }
                    ProfileScreen(
                        state = ProfileUiState.fromSession(session, records),
                        accessToken = session.accessToken,
                        onSignOut = onSignOut,
                    )
                }

                composable("tracks") {
                    TracksScreen(onTrackClick = { id -> navController.navigate("trackDetail/$id") })
                }

                composable("leaderboard") {
                    com.olzhasstik.madplus.hub.screens.LeaderboardScreen(accountId = session.accountId, accessToken = session.accessToken)
                }

                composable(
                    "trackDetail/{trackId}",
                    arguments = listOf(navArgument("trackId") { type = NavType.StringType }),
                ) { backStackEntry ->
                    val trackId = backStackEntry.arguments?.getString("trackId") ?: ""
                    TrackDetailScreen(
                        trackId = trackId,
                        onBack = { navController.popBackStack() },
                        accountId = session.accountId,
                    )
                }

                composable("developerSettings") {
                    DeveloperSettingsScreen(
                        recording = MadPlusState.telemetryRecording,
                        lastExportPath = MadPlusState.lastTelemetryExportPath,
                        onRecordingChange = { enabled ->
                            context.sendServiceAction(
                                if (enabled) MadPlusVpnService.ACTION_RECORD_START
                                else MadPlusVpnService.ACTION_RECORD_STOP
                            )
                        },
                        lapTrackerTrackId = MadPlusState.lapTrackerTrackId,
                        lapTrackerScore = MadPlusState.lapTrackerScore,
                        lapTrackerCheckpoints = MadPlusState.lapTrackerCheckpoints,
                        leaderboardDebug = MadPlusState.leaderboardDebug,
                    )
                }

                composable("settings") {
                    SettingsScreen(
                        language = language,
                        hudId = hudId,
                        appVersion = remember { context.appVersionName() },
                        telemetryFolderConfigured = telemetryFolderConfigured,
                        chamyDataCollectionEnabled = chamyDataCollectionEnabled,
                        onLanguageChange = {
                            language = it
                            MadPlusPrefs.setLanguage(context, it)
                        },
                        onHudIdChange = { id ->
                            hudId = id
                            MadPlusPrefs.setHudId(context, id)
                            MadPlusVpnService.instance?.requestOverlayRefresh()
                        },
                        onOpenHudLayout = { navController.navigate("hudLayout") },
                        onOpenManualGearLayout = {
                            selectedTarget = OverlayTarget.MANUAL_GEAR
                            navController.navigate("hudLayout")
                        },
                        onChooseTelemetryFolder = { chooseTelemetryFolder() },
                        onChamyDataCollectionChange = { enabled ->
                            chamyDataCollectionEnabled = enabled
                            MadPlusPrefs.setChamyDataCollectionEnabled(context, enabled)
                        },
                        onDeleteSharedLapTraces = deleteSharedLapTraces,
                        onDeleteSharedSessionLapTimes = deleteSharedSessionLapTimes,
                        manualGearEnabled = manualGearEnabled,
                        onManualGearEnabledChange = { enabled ->
                            manualGearEnabled = enabled
                            context.getSharedPreferences(
                                MadPlusVpnService.PREFS_NAME,
                                android.content.Context.MODE_PRIVATE,
                            ).edit().putBoolean(MadPlusVpnService.PREF_MANUAL_GEAR_ENABLED, enabled).apply()
                            applyOverlayPreferences()
                        },
                    )
                }

                composable("hudLayout") {
                    DisposableEffect(Unit) {
                        val previousOrientation = activity.requestedOrientation
                        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                        // Tam ekran sahne: sistem cubuklari gizli, kamera girintisinin arkasina da cizilir;
                        // boylece overlay koordinatlari oyundakiyle birebir ayni olur.
                        val window = activity.window
                        val insets = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
                        insets.systemBarsBehavior =
                            androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        insets.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                        val previousCutout = if (android.os.Build.VERSION.SDK_INT >= 28)
                            window.attributes.layoutInDisplayCutoutMode else 0
                        if (android.os.Build.VERSION.SDK_INT >= 28) {
                            window.attributes = window.attributes.also {
                                it.layoutInDisplayCutoutMode =
                                    android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                            }
                        }
                        onDispose {
                            finishPlacement()
                            insets.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                            if (android.os.Build.VERSION.SDK_INT >= 28) {
                                window.attributes = window.attributes.also { it.layoutInDisplayCutoutMode = previousCutout }
                            }
                            activity.requestedOrientation = previousOrientation
                        }
                    }

                    val hudRecords = remember(session.accountId) {
                        com.olzhasstik.madplus.hub.data.TrackRecordsStore(context)
                            .personalBests(session.accountId)
                    }
                    HudLayoutScreen(
                        onBack = { navController.popBackStack() },
                        tuneRequest = MadPlusState.overlayTuneRequest,
                        hudId = hudId,
                        personalBestRecords = hudRecords,
                        scale = when (selectedTarget) {
                            OverlayTarget.HUD -> hudScale
                            OverlayTarget.RADAR -> radarScale
                            OverlayTarget.PROXIMITY -> proximityScale
                            OverlayTarget.LAP_TIMER -> lapTimerScale
                            OverlayTarget.DELTA -> deltaScale
                            OverlayTarget.HAZARD -> hazardScale
                            OverlayTarget.START_LIGHTS -> startLightsScale
                            OverlayTarget.LEADERBOARD -> leaderboardScale
                            OverlayTarget.MANUAL_GEAR -> manualGearScale
                        },
                        opacity = when (selectedTarget) {
                            OverlayTarget.HUD -> hudOpacity
                            OverlayTarget.RADAR -> radarOpacity
                            OverlayTarget.PROXIMITY -> proximityOpacity
                            OverlayTarget.LAP_TIMER -> lapTimerOpacity
                            OverlayTarget.DELTA -> deltaOpacity
                            OverlayTarget.HAZARD -> hazardOpacity
                            OverlayTarget.START_LIGHTS -> startLightsOpacity
                            OverlayTarget.LEADERBOARD -> leaderboardOpacity
                            OverlayTarget.MANUAL_GEAR -> manualGearOpacity
                        },
                        hudPlaced = when (selectedTarget) {
                            OverlayTarget.HUD -> hudPlaced
                            OverlayTarget.RADAR -> radarPlaced
                            OverlayTarget.PROXIMITY -> proximityPlaced
                            OverlayTarget.LAP_TIMER -> lapTimerPlaced
                            OverlayTarget.DELTA -> MadPlusPrefs.isDeltaPlaced(context)
                            OverlayTarget.HAZARD -> hazardPlaced
                            OverlayTarget.START_LIGHTS -> startLightsPlaced
                            OverlayTarget.LEADERBOARD -> leaderboardPlaced
                            OverlayTarget.MANUAL_GEAR -> manualGearPlaced
                        },
                        selectedTarget = selectedTarget,
                        editing = when (selectedTarget) {
                            OverlayTarget.HUD -> MadPlusState.hudEditing
                            OverlayTarget.RADAR -> MadPlusState.radarEditing
                            OverlayTarget.PROXIMITY -> MadPlusState.proximityEditing
                            OverlayTarget.LAP_TIMER -> MadPlusState.lapTimerEditing
                            OverlayTarget.DELTA -> MadPlusState.deltaEditing
                            OverlayTarget.HAZARD -> MadPlusState.hazardEditing
                            OverlayTarget.START_LIGHTS -> MadPlusState.startLightsEditing
                            OverlayTarget.LEADERBOARD -> MadPlusState.leaderboardEditing
                            OverlayTarget.MANUAL_GEAR -> manualGearEditing
                        },
                        hudEnabled = hudEnabled,
                        radarEnabled = radarEnabled,
                        proximityEnabled = proximityEnabled,
                        radarOnlyNearby = radarOnlyNearby,
                        onRadarOnlyNearbyChange = { enabled ->
                            radarOnlyNearby = enabled
                            MadPlusPrefs.setRadarOnlyNearby(context, enabled)
                            applyOverlayPreferences()
                        },
                        radarNearbyRange = radarNearbyRange,
                        onRadarNearbyRangeChange = { range ->
                            radarNearbyRange = range
                            MadPlusPrefs.setRadarNearbyRange(context, range)
                        },
                        proximityRedDistance = proximityRedDistance,
                        onProximityRedDistanceChange = { distance ->
                            proximityRedDistance = distance
                            MadPlusPrefs.setProximityRedDistance(context, distance)
                        },
                        lapTimerEnabled = lapTimerEnabled,
                        deltaEnabled = deltaEnabled,
                        hazardEnabled = hazardEnabled,
                        startLightsEnabled = startLightsEnabled,
                        leaderboardEnabled = leaderboardEnabled,
                        manualGearEnabled = manualGearEnabled,
                        onTargetChange = { target ->
                            finishPlacement()
                            selectedTarget = target
                        },
                        onHudEnabledChange = { enabled ->
                            hudEnabled = enabled
                            MadPlusPrefs.setHudEnabled(context, enabled)
                            applyOverlayPreferences()
                        },
                        onRadarEnabledChange = { enabled ->
                            radarEnabled = enabled
                            MadPlusPrefs.setRadarEnabled(context, enabled)
                            applyOverlayPreferences()
                        },
                        onProximityEnabledChange = { enabled ->
                            proximityEnabled = enabled
                            MadPlusPrefs.setProximityEnabled(context, enabled)
                            applyOverlayPreferences()
                        },
                        onLapTimerEnabledChange = { enabled ->
                            lapTimerEnabled = enabled
                            MadPlusPrefs.setLapTimerEnabled(context, enabled)
                            applyOverlayPreferences()
                        },
                        onDeltaEnabledChange = { enabled ->
                            deltaEnabled = enabled
                            MadPlusPrefs.setDeltaEnabled(context, enabled)
                            applyOverlayPreferences()
                        },
                        onHazardEnabledChange = { enabled ->
                            hazardEnabled = enabled
                            MadPlusPrefs.setHazardEnabled(context, enabled)
                            applyOverlayPreferences()
                        },
                        onStartLightsEnabledChange = { enabled ->
                            startLightsEnabled = enabled
                            MadPlusPrefs.setStartLightsEnabled(context, enabled)
                            applyOverlayPreferences()
                        },
                        onLeaderboardEnabledChange = { enabled ->
                            leaderboardEnabled = enabled
                            MadPlusPrefs.setLeaderboardEnabled(context, enabled)
                            applyOverlayPreferences()
                        },
                        onManualGearEnabledChange = { enabled ->
                            manualGearEnabled = enabled
                            context.getSharedPreferences(
                                MadPlusVpnService.PREFS_NAME,
                                android.content.Context.MODE_PRIVATE,
                            ).edit().putBoolean(MadPlusVpnService.PREF_MANUAL_GEAR_ENABLED, enabled).apply()
                            applyOverlayPreferences()
                        },
                        overlayPermissionGranted = overlayGranted,
                        onScaleChange = { value ->
                            when (selectedTarget) {
                                OverlayTarget.RADAR -> {
                                    radarScale = value
                                    MadPlusPrefs.setRadarScale(context, value)
                                }
                                OverlayTarget.PROXIMITY -> {
                                    proximityScale = value
                                    MadPlusPrefs.setProximityScale(context, value)
                                }
                                OverlayTarget.LAP_TIMER -> {
                                    lapTimerScale = value
                                    MadPlusPrefs.setLapTimerScale(context, value)
                                }
                                OverlayTarget.DELTA -> {
                                    deltaScale = value
                                    MadPlusPrefs.setDeltaScale(context, value)
                                }
                                OverlayTarget.HUD -> {
                                    hudScale = value
                                    MadPlusPrefs.setHudScale(context, value)
                                }
                                OverlayTarget.HAZARD -> {
                                    hazardScale = value
                                    MadPlusPrefs.setHazardScale(context, value)
                                }
                                OverlayTarget.START_LIGHTS -> {
                                    startLightsScale = value
                                    MadPlusPrefs.setStartLightsScale(context, value)
                                }
                                OverlayTarget.LEADERBOARD -> {
                                    leaderboardScale = value
                                    MadPlusPrefs.setLeaderboardScale(context, value)
                                }
                                OverlayTarget.MANUAL_GEAR -> {
                                    manualGearScale = value
                                    context.getSharedPreferences(
                                        MadPlusVpnService.PREFS_NAME,
                                        android.content.Context.MODE_PRIVATE,
                                    ).edit().putFloat(MadPlusVpnService.PREF_MANUAL_GEAR_SCALE, value).apply()
                                }
                            }
                            MadPlusVpnService.instance?.requestOverlayAppearanceRefresh()
                        },
                        onOpacityChange = { value ->
                            when (selectedTarget) {
                                OverlayTarget.RADAR -> {
                                    radarOpacity = value
                                    MadPlusPrefs.setRadarOpacity(context, value)
                                }
                                OverlayTarget.PROXIMITY -> {
                                    proximityOpacity = value
                                    MadPlusPrefs.setProximityOpacity(context, value)
                                }
                                OverlayTarget.LAP_TIMER -> {
                                    lapTimerOpacity = value
                                    MadPlusPrefs.setLapTimerOpacity(context, value)
                                }
                                OverlayTarget.DELTA -> {
                                    deltaOpacity = value
                                    MadPlusPrefs.setDeltaOpacity(context, value)
                                }
                                OverlayTarget.HUD -> {
                                    hudOpacity = value
                                    MadPlusPrefs.setHudOpacity(context, value)
                                }
                                OverlayTarget.HAZARD -> {
                                    hazardOpacity = value
                                    MadPlusPrefs.setHazardOpacity(context, value)
                                }
                                OverlayTarget.START_LIGHTS -> {
                                    startLightsOpacity = value
                                    MadPlusPrefs.setStartLightsOpacity(context, value)
                                }
                                OverlayTarget.LEADERBOARD -> {
                                    leaderboardOpacity = value
                                    MadPlusPrefs.setLeaderboardOpacity(context, value)
                                }
                                OverlayTarget.MANUAL_GEAR -> {
                                    manualGearOpacity = value
                                    context.getSharedPreferences(
                                        MadPlusVpnService.PREFS_NAME,
                                        android.content.Context.MODE_PRIVATE,
                                    ).edit().putFloat(MadPlusVpnService.PREF_MANUAL_GEAR_OPACITY, value).apply()
                                }
                            }
                            MadPlusVpnService.instance?.requestOverlayAppearanceRefresh()
                        },
                        onHudIdChange = { id ->
                            hudId = id
                            MadPlusPrefs.setHudId(context, id)
                            MadPlusVpnService.instance?.requestOverlayRefresh()
                        },
                        onStartPlacing = {
                            if (selectedTarget == OverlayTarget.LEADERBOARD && !leaderboardEnabled) {
                                leaderboardEnabled = true
                                MadPlusPrefs.setLeaderboardEnabled(context, true)
                            }
                            if (selectedTarget == OverlayTarget.MANUAL_GEAR && !manualGearEnabled) {
                                manualGearEnabled = true
                                context.getSharedPreferences(
                                    MadPlusVpnService.PREFS_NAME,
                                    android.content.Context.MODE_PRIVATE,
                                ).edit().putBoolean(MadPlusVpnService.PREF_MANUAL_GEAR_ENABLED, true).apply()
                            }
                            manualGearEditing = selectedTarget == OverlayTarget.MANUAL_GEAR
                            val action = when (selectedTarget) {
                                OverlayTarget.RADAR -> MadPlusVpnService.ACTION_RADAR_EDIT
                                OverlayTarget.PROXIMITY -> MadPlusVpnService.ACTION_PROXIMITY_EDIT
                                OverlayTarget.LAP_TIMER -> MadPlusVpnService.ACTION_LAP_TIMER_EDIT
                                OverlayTarget.DELTA -> MadPlusVpnService.ACTION_DELTA_EDIT
                                OverlayTarget.HUD -> MadPlusVpnService.ACTION_OVERLAY_EDIT
                                OverlayTarget.HAZARD -> MadPlusVpnService.ACTION_HAZARD_EDIT
                                OverlayTarget.START_LIGHTS -> MadPlusVpnService.ACTION_START_LIGHTS_EDIT
                                OverlayTarget.LEADERBOARD -> MadPlusVpnService.ACTION_LEADERBOARD_EDIT
                                OverlayTarget.MANUAL_GEAR -> MadPlusVpnService.ACTION_MANUAL_GEAR_EDIT
                            }
                            if (Settings.canDrawOverlays(context)) {
                                overlayGranted = true
                                context.sendServiceAction(action)
                            } else requestOverlayPermission(action)
                        },
                        onStopPlacing = { finishPlacement() },
                        onReset = {
                            when (selectedTarget) {
                                OverlayTarget.RADAR -> {
                                    MadPlusPrefs.resetRadarLayout(context)
                                    radarScale = MadPlusPrefs.radarScale(context)
                                    radarOpacity = MadPlusPrefs.radarOpacity(context)
                                    radarPlaced = false
                                }
                                OverlayTarget.PROXIMITY -> {
                                    MadPlusPrefs.resetProximityLayout(context)
                                    proximityScale = MadPlusPrefs.proximityScale(context)
                                    proximityOpacity = MadPlusPrefs.proximityOpacity(context)
                                    proximityPlaced = false
                                }
                                OverlayTarget.LAP_TIMER -> {
                                    MadPlusPrefs.resetLapTimerLayout(context)
                                    lapTimerScale = MadPlusPrefs.lapTimerScale(context)
                                    lapTimerOpacity = MadPlusPrefs.lapTimerOpacity(context)
                                    lapTimerPlaced = false
                                }
                                OverlayTarget.DELTA -> {
                                    MadPlusPrefs.resetDeltaLayout(context)
                                    deltaScale = MadPlusPrefs.deltaScale(context)
                                    deltaOpacity = MadPlusPrefs.deltaOpacity(context)
                                }
                                OverlayTarget.HUD -> {
                                    MadPlusPrefs.resetHudLayout(context)
                                    hudScale = MadPlusPrefs.hudScale(context)
                                    hudOpacity = MadPlusPrefs.hudOpacity(context)
                                    hudPlaced = false
                                }
                                OverlayTarget.HAZARD -> {
                                    MadPlusPrefs.resetHazardLayout(context)
                                    hazardScale = MadPlusPrefs.hazardScale(context)
                                    hazardOpacity = MadPlusPrefs.hazardOpacity(context)
                                    hazardPlaced = false
                                    MadPlusVpnService.instance?.requestOverlayRefresh()
                                    hazardEnabled = true
                                    MadPlusPrefs.setHazardEnabled(context, true)
                                }
                                OverlayTarget.START_LIGHTS -> {
                                    MadPlusPrefs.resetStartLightsLayout(context)
                                    startLightsScale = MadPlusPrefs.startLightsScale(context)
                                    startLightsOpacity = MadPlusPrefs.startLightsOpacity(context)
                                    startLightsPlaced = false
                                    startLightsEnabled = true
                                    MadPlusPrefs.setStartLightsEnabled(context, true)
                                }
                                OverlayTarget.LEADERBOARD -> {
                                    MadPlusPrefs.resetLeaderboardLayout(context)
                                    leaderboardScale = MadPlusPrefs.leaderboardScale(context)
                                    leaderboardOpacity = MadPlusPrefs.leaderboardOpacity(context)
                                    leaderboardPlaced = false
                                }
                                OverlayTarget.MANUAL_GEAR -> {
                                    val prefs = context.getSharedPreferences(
                                        MadPlusVpnService.PREFS_NAME,
                                        android.content.Context.MODE_PRIVATE,
                                    )
                                    prefs.edit()
                                        .remove(MadPlusVpnService.PREF_MANUAL_GEAR_UP_X)
                                        .remove(MadPlusVpnService.PREF_MANUAL_GEAR_UP_Y)
                                        .remove(MadPlusVpnService.PREF_MANUAL_GEAR_DOWN_X)
                                        .remove(MadPlusVpnService.PREF_MANUAL_GEAR_DOWN_Y)
                                        .remove(MadPlusVpnService.PREF_MANUAL_GEAR_LEGACY_X)
                                        .remove(MadPlusVpnService.PREF_MANUAL_GEAR_LEGACY_Y)
                                        .putFloat(MadPlusVpnService.PREF_MANUAL_GEAR_SCALE, 1f)
                                        .putFloat(MadPlusVpnService.PREF_MANUAL_GEAR_OPACITY, 0.85f)
                                        .apply()
                                    manualGearScale = 1f
                                    manualGearOpacity = 0.85f
                                    manualGearPlaced = false
                                    MadPlusVpnService.instance?.requestOverlayAppearanceRefresh()
                                }
                            }
                            MadPlusVpnService.instance?.requestOverlayRefresh()
                        },
                        onRequestPermission = { requestOverlayPermission(null) },
                        onOpenCustomEditor = { navController.navigate("customHudEditor") },
                    )
                }

                if (MadPlusVpnService.FEATURE_HUD_MARKETPLACE) {
                composable("hudPublish") {
                    com.olzhasstik.madplus.customhud.CustomHudPublishScreen(
                        session = session,
                        onCreateNew = { navController.navigate("customHudEditor") },
                    )
                }

                composable(
                    "hudMarket/{code}",
                    arguments = listOf(navArgument("code") { type = NavType.StringType }),
                ) { entry ->
                    com.olzhasstik.madplus.customhud.CustomHudDetailScreen(
                        session = session,
                        code = entry.arguments?.getString("code") ?: "",
                        onUse = { layout ->
                            if (layout.category == com.olzhasstik.madplus.customhud.HudCategory.HUD) {
                                hudId = MadPlusVpnService.HUD_CUSTOM
                                MadPlusPrefs.setHudId(context, MadPlusVpnService.HUD_CUSTOM)
                            }
                            MadPlusVpnService.instance?.requestOverlayRefresh()
                            navController.popBackStack()
                        },
                    )
                }

                composable("hudMarket") {
                    com.olzhasstik.madplus.customhud.CustomHudMarketScreen(
                        session = session,
                        onOpenDetail = { code -> navController.navigate("hudMarket/$code") },
                        onUse = { layout ->
                            if (layout.category == com.olzhasstik.madplus.customhud.HudCategory.HUD) {
                                hudId = MadPlusVpnService.HUD_CUSTOM
                                MadPlusPrefs.setHudId(context, MadPlusVpnService.HUD_CUSTOM)
                            }
                            MadPlusVpnService.instance?.requestOverlayRefresh()
                            navController.popBackStack()
                        },
                    )
                }
                }

                if (MadPlusVpnService.FEATURE_HUD_CUSTOM) {
                composable("customHudEditor") {
                    DisposableEffect(Unit) {
                        val previousOrientation = activity.requestedOrientation
                        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                        onDispose {
                            activity.requestedOrientation = previousOrientation
                        }
                    }
                    CustomHudEditorScreen(
                        onExit = { navController.popBackStack() },
                        onUse = { layout ->
                            if (layout.category == com.olzhasstik.madplus.customhud.HudCategory.HUD) {
                                hudId = MadPlusVpnService.HUD_CUSTOM
                                MadPlusPrefs.setHudId(context, MadPlusVpnService.HUD_CUSTOM)
                            }
                            MadPlusVpnService.instance?.requestOverlayRefresh()
                        },
                        onSaved = { MadPlusVpnService.instance?.requestOverlayRefresh() },
                        onOpenCode = { navController.navigate("hudBlockCode") },
                    )
                }
                composable("hudBlockCode") {
                    DisposableEffect(Unit) {
                        val previousOrientation = activity.requestedOrientation
                        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                        onDispose { activity.requestedOrientation = previousOrientation }
                    }
                    com.olzhasstik.madplus.customhud.BlockCodeEditorScreen(
                        onExit = { navController.popBackStack() },
                        onSaved = { MadPlusVpnService.instance?.requestOverlayRefresh() },
                    )
                }
                }
            }
        }
    }
}

private fun Context.sendServiceAction(action: String) {
    
    
    
    runCatching {
        startService(Intent(this, MadPlusVpnService::class.java).setAction(action))
    }.onFailure { error ->
        Log.e("HubActivity", "sendServiceAction($action) failed: $error", error)
        Toast.makeText(this, "Service action failed: ${error.message}", Toast.LENGTH_LONG).show()
    }
}

private fun Context.appVersionName(): String =
    runCatching { packageManager.getPackageInfo(packageName, 0).versionName }
        .getOrNull() ?: "-"

@Composable
private fun PlaceholderScreen(title: String, subtitle: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(HubBackground),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = HubTextPrimary, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(6.dp))
            Text(subtitle, color = HubTextTertiary, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
