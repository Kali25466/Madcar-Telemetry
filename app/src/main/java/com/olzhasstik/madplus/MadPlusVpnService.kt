package com.olzhasstik.madplus

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.res.Configuration
import android.provider.Settings
import com.olzhasstik.madplus.overlay.OverlayWindow
import com.olzhasstik.madplus.radar.RadarTracker
import com.olzhasstik.madplus.hub.state.LiveRaceBoard
import com.olzhasstik.madplus.radar.RadarView
import com.olzhasstik.madplus.radar.ProximityArrowsView
import com.olzhasstik.madplus.radar.RadarAlerts
import com.olzhasstik.madplus.laptimer.LapTimerView
import com.olzhasstik.madplus.laptimer.CmrtDeltaView
import com.olzhasstik.madplus.leaderboard.LeaderboardView
import com.olzhasstik.madplus.leaderboard.RaceGapTracker
import com.olzhasstik.madplus.training.ChamyTrainingSchema
import com.olzhasstik.madplus.hub.data.CarCatalog
import com.olzhasstik.madplus.hub.telemetry.LapTracker
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import android.graphics.Color
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.widget.FrameLayout
import android.widget.Toast
import com.olzhasstik.madplus.net.IPv4Packet
import com.olzhasstik.madplus.net.PhotonLatencyTracker
import com.olzhasstik.madplus.net.TcpRelay
import com.olzhasstik.madplus.net.TcpSegment
import com.olzhasstik.madplus.net.TelemetryParser
import com.olzhasstik.madplus.net.PhotonClassificationParser
import com.olzhasstik.madplus.net.UdpDatagram
import com.olzhasstik.madplus.radar.RadarTelemetryRing
import com.olzhasstik.madplus.hub.state.MadPlusState
import com.olzhasstik.madplus.account.FlagState
import com.olzhasstik.madplus.account.FlagStateBus
import com.olzhasstik.madplus.account.FlagHudAsset
import com.olzhasstik.madplus.account.asset
import com.olzhasstik.madplus.account.StartLightsCue
import com.olzhasstik.madplus.customhud.CustomHudStore
import com.olzhasstik.madplus.customhud.CustomHudView
import com.olzhasstik.madplus.customhud.HudCategory
import com.olzhasstik.madplus.net.ChatRelayParser
import com.olzhasstik.madplus.net.PhotonLobbyParser
import com.olzhasstik.madplus.net.PhotonPlayerTracker
import com.olzhasstik.madplus.net.RelayProtectionException
import com.olzhasstik.madplus.net.RoomRosterSync
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.SocketTimeoutException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

class MadPlusVpnService : VpnService() {

    companion object {
        private const val TAG = "MadPlusVpn"
        private const val PREF_CHAMY_DRIVER_ID = "chamy_driver_id"
        const val ACTION_START = "com.olzhasstik.madplus.START"
        const val ACTION_STOP = "com.olzhasstik.madplus.STOP"
        const val ACTION_RECORD_START = "com.olzhasstik.madplus.RECORD_START"
        const val ACTION_RECORD_STOP = "com.olzhasstik.madplus.RECORD_STOP"
        const val ACTION_OVERLAY_SHOW = "com.olzhasstik.madplus.OVERLAY_SHOW"
        const val ACTION_OVERLAY_HIDE = "com.olzhasstik.madplus.OVERLAY_HIDE"
        const val ACTION_OVERLAYS_SYNC = "com.olzhasstik.madplus.OVERLAYS_SYNC"
        const val ACTION_RADAR_EDIT = "com.olzhasstik.madplus.RADAR_EDIT"
        const val ACTION_PROXIMITY_EDIT = "com.olzhasstik.madplus.PROXIMITY_EDIT"
        const val ACTION_LAP_TIMER_EDIT = "com.olzhasstik.madplus.LAP_TIMER_EDIT"
        const val ACTION_DELTA_EDIT = "com.olzhasstik.madplus.DELTA_EDIT"
        const val ACTION_PEDAL_TRACE_EDIT = "com.olzhasstik.madplus.PEDAL_TRACE_EDIT"
        const val ACTION_HAZARD_EDIT = "com.olzhasstik.madplus.HAZARD_EDIT"
        const val ACTION_START_LIGHTS_EDIT = "com.olzhasstik.madplus.START_LIGHTS_EDIT"
        const val ACTION_LEADERBOARD_EDIT = "com.olzhasstik.madplus.LEADERBOARD_EDIT"
        const val ACTION_LAYOUT_FINISH = "com.olzhasstik.madplus.LAYOUT_FINISH"
        const val PREF_HUD_ENABLED = "hud_enabled"
        const val PREF_RADAR_ENABLED = "radar_enabled"
        const val PREF_RADAR_ONLY_NEARBY = "radar_only_nearby"
        const val PREF_RADAR_NEARBY_RANGE = "radar_nearby_range_meters"
        const val PREF_RADAR_X = "radar_pos_x"
        const val PREF_RADAR_Y = "radar_pos_y"
        const val PREF_RADAR_SCALE = "radar_scale"
        const val PREF_RADAR_OPACITY = "radar_opacity"
        const val PREF_PROXIMITY_ENABLED = "proximity_arrows_enabled"
        const val PREF_PROXIMITY_RED_DISTANCE = "proximity_red_distance_meters"
        const val PREF_PROXIMITY_X = "proximity_arrows_pos_x"
        const val PREF_PROXIMITY_Y = "proximity_arrows_pos_y"
        const val PREF_PROXIMITY_SCALE = "proximity_arrows_scale"
        const val PREF_PROXIMITY_OPACITY = "proximity_arrows_opacity"
        const val PREF_LAP_TIMER_ENABLED = "lap_timer_enabled"
        const val PREF_LAP_TIMER_X = "lap_timer_pos_x"
        const val PREF_LAP_TIMER_Y = "lap_timer_pos_y"
        const val PREF_LAP_TIMER_SCALE = "lap_timer_scale"
        const val PREF_LAP_TIMER_OPACITY = "lap_timer_opacity"
        const val PREF_DELTA_ENABLED = "cmrt_delta_enabled"
        const val PREF_PEDAL_TRACE_ENABLED = "pedal_trace_enabled"
        const val PREF_DELTA_X = "cmrt_delta_pos_x"
        const val PREF_DELTA_Y = "cmrt_delta_pos_y"
        const val PREF_DELTA_SCALE = "cmrt_delta_scale"
        const val PREF_DELTA_OPACITY = "cmrt_delta_opacity"
        const val PREF_PEDAL_TRACE_X = "pedal_trace_pos_x"
        const val PREF_PEDAL_TRACE_Y = "pedal_trace_pos_y"
        const val PREF_PEDAL_TRACE_SCALE = "pedal_trace_scale"
        const val PREF_PEDAL_TRACE_OPACITY = "pedal_trace_opacity"
        const val PREF_HAZARD_ENABLED = "hazard_hud_enabled"
        const val PREF_HAZARD_X = "hazard_hud_pos_x"
        const val PREF_HAZARD_Y = "hazard_hud_pos_y"
        const val PREF_HAZARD_SCALE = "hazard_hud_scale"
        const val PREF_HAZARD_OPACITY = "hazard_hud_opacity"
        const val PREF_START_LIGHTS_ENABLED = "start_lights_enabled"
        const val PREF_START_LIGHTS_X = "start_lights_pos_x"
        const val PREF_START_LIGHTS_Y = "start_lights_pos_y"
        const val PREF_START_LIGHTS_SCALE = "start_lights_scale"
        const val PREF_START_LIGHTS_OPACITY = "start_lights_opacity"
        const val PREF_LEADERBOARD_ENABLED = "leaderboard_enabled"
        /**
         * HUD'daki yaris leaderboard'u (tower overlay). 0.6'da kullaniciya kapali;
         * kod, view ve ayarlar duruyor. 0.7'de true yapinca geri gelir.
         */
        const val FEATURE_HUD_LEADERBOARD = false

        /**
         * WEC 2016 HUD'u. 0.6.3'te kullaniciya kapali; kod ve view duruyor.
         * 0.7'de true yapinca geri gelir. Kapaliyken secili olsa bile CMRT gosterilir.
         */
        const val FEATURE_HUD_WEC_2016 = true

        /** F1 2015-17 HUD'u. 0.6.3'te kapali, 0.7'de true yapinca geri gelir. */
        const val FEATURE_HUD_F1_2015_17 = true

        /** F1 2020 HUD using the non-ERS layout and Madcar telemetry fields. */
        const val FEATURE_HUD_F1_2020 = true

        /** Original F1 26-inspired telemetry HUD with live pedal and shift-light data. */
        const val FEATURE_HUD_F1_26 = true

        /**
         * Topluluk HUD marketplace'i (More > HUD Marketplace, detay ve publish ekranlari).
         * 0.6.3'te kapali; 0.7'de true yapinca geri gelir.
         */
        const val FEATURE_HUD_MARKETPLACE = true

        /**
         * Custom HUD + HUD editoru (Custom secenegi, editor ekrani, lap timer/delta/flags icin
         * topluluk stilleri). 0.6.3'te kapali; 0.7'de true yapinca geri gelir.
         */
        const val FEATURE_HUD_CUSTOM = true

        /**
         * Katalogda olmayan arac icin oyun ici "ekran goruntusu alalim mi?" istegi
         * (carreport paketi). false yapinca hicbir sey sormaz, servis baslatmaz.
         */
        const val FEATURE_CAR_REPORT = true

        /** Kapali bir HUD kaydedilmis olsa bile kullanilamaz; CMRT'ye duser. */
        fun effectiveHudId(id: String?): String = when {
            id == HUD_CUSTOM && !FEATURE_HUD_CUSTOM -> HUD_CMRT
            id == HUD_WEC_2016 && !FEATURE_HUD_WEC_2016 -> HUD_CMRT
            id == HUD_F1_2015_17 && !FEATURE_HUD_F1_2015_17 -> HUD_CMRT
            id == HUD_F1_2020 && !FEATURE_HUD_F1_2020 -> HUD_CMRT
            id == HUD_F1_26 && !FEATURE_HUD_F1_26 -> HUD_CMRT
            else -> id ?: HUD_CMRT
        }
        const val PREF_LEADERBOARD_X = "leaderboard_pos_x"
        const val PREF_LEADERBOARD_Y = "leaderboard_pos_y"
        const val PREF_LEADERBOARD_SCALE = "leaderboard_scale"
        const val PREF_LEADERBOARD_OPACITY = "leaderboard_opacity"

        
        const val ACTION_OVERLAY_EDIT = "com.olzhasstik.madplus.OVERLAY_EDIT"

        
        const val ACTION_OVERLAY_APPLY = "com.olzhasstik.madplus.OVERLAY_APPLY"

        const val TELEMETRY_BROADCAST = "com.olzhasstik.madplus.TELEMETRY"
        const val TELEMETRY_EXPORTED = "com.olzhasstik.madplus.TELEMETRY_EXPORTED"
        const val PREFS_NAME = "madplus_settings"
        const val PREF_HUD_ID = "hud_id"
        const val PREF_LANGUAGE = "app_language"
        const val PREF_TELEMETRY_TREE_URI = "telemetry_tree_uri"
        const val PREF_CHAMY_DATA_COLLECTION = "chamy_data_collection"
        const val HUD_CMRT = "cmrt"
        const val HUD_FH4 = "fh4"
        const val HUD_F1_2019 = "f1_2019"
        const val HUD_F1_2004 = "f1_2004"
        const val HUD_F1_2015_17 = "f1_2015_17"
        const val HUD_F1_2020 = "f1_2020"
        const val HUD_F1_26 = "f1_26"
        const val HUD_WEC_2016 = "wec_2016"
        const val HUD_CUSTOM = "custom"

        
        
        
        const val PREF_HUD_X = "hud_pos_x"
        const val PREF_HUD_Y = "hud_pos_y"
        const val PREF_HUD_SCALE = "hud_scale"
        const val PREF_HUD_OPACITY = "hud_opacity"
        const val HUD_POS_UNSET = -1f
        const val HUD_SCALE_MIN = 0.45f
        const val HUD_SCALE_MAX = 2.0f
        const val HUD_SCALE_DEFAULT = 1.0f
        const val HUD_OPACITY_DEFAULT = 0.85f

        private const val UI_STATE_INTERVAL_MS = 120L

        




        @Volatile
        internal var instance: MadPlusVpnService? = null
        private const val MADCAR_PACKAGE = "com.alexandresalou.MadcarRacing"
        private const val TUN_ADDRESS = "10.10.10.2"
        private const val NOTIF_CHANNEL = "madplus_vpn"
        private const val NOTIF_ID = 1

        private const val SPEED_WINDOW_SEC = 0.30f

        private const val UNIT_SCALE_TO_KMH = 3.6f

        private const val BRAKE_INPUT_THRESHOLD = 0.10f
        private const val UPSHIFT_THROTTLE_HOLD_MS = 140L
        private const val STEERING_ROTATION_DEGREES = 90f
        private const val LIVE_BROADCAST_INTERVAL_MS = 33L
        private const val HUD_FRAME_INTERVAL_MS = 33L
        private const val NETWORK_LATENCY_STALE_MS = 5_000L
        private const val LOCAL_GREEN_HOLD_MS = 4_000L
        private const val CHAT_RELAY_DEBOUNCE_MS = 900L
        private const val UDP_SESSION_IDLE_NANOS = 60_000_000_000L
        private const val UDP_CLEANUP_INTERVAL_NANOS = 10_000_000_000L
        private const val UDP_SOCKET_READ_TIMEOUT_MS = 5_000
        private const val UDP_BUFFER_SIZE = 32_767
        private const val UDP_OBSERVATION_QUEUE_SIZE = 256
        private const val NETWORK_THREAD_COUNT = 2
        private const val RAW_RPM_REDLINE = 7_509
        private const val SPEED_HISTORY_CAPACITY = 32
    }

    private fun hazardEnabled(): Boolean =
        hazardEnabledState

    private var vpnInterface: ParcelFileDescriptor? = null
    @Volatile private var running = false
    private lateinit var executor: ExecutorService
    private lateinit var ioExecutor: ExecutorService
    private lateinit var udpObservationExecutor: ThreadPoolExecutor
    private val relayProtectionFailureReported = AtomicBoolean(false)
    private val settings by lazy { getSharedPreferences(PREFS_NAME, MODE_PRIVATE) }
    @Volatile private var hudEnabledState = true
    @Volatile private var radarEnabledState = true
    @Volatile private var proximityEnabledState = false
    @Volatile private var lapTimerEnabledState = true
    @Volatile private var deltaEnabledState = false
    @Volatile private var pedalTraceEnabledState = false
    @Volatile private var hazardEnabledState = true
    @Volatile private var startLightsEnabledState = true
    @Volatile private var leaderboardEnabledState = false
    private val featureSettingsListener =
        android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == PREF_HUD_ENABLED || key == PREF_RADAR_ENABLED ||
                key == PREF_PROXIMITY_ENABLED ||
                key == PREF_LAP_TIMER_ENABLED || key == PREF_DELTA_ENABLED ||
                key == PREF_PEDAL_TRACE_ENABLED ||
                key == PREF_HAZARD_ENABLED || key == PREF_START_LIGHTS_ENABLED ||
                key == PREF_LEADERBOARD_ENABLED
            ) {
                refreshFeatureSettings()
            }
            if (key == PREF_CHAMY_DATA_COLLECTION && running) {
                if (settings.getBoolean(PREF_CHAMY_DATA_COLLECTION, false)) {
                    trainingCollector.startSession()
                    startTelemetryLogging(chamyTraining = true)
                } else {
                    trainingCollector.discardSession()
                    stopTelemetryLogging(chamyTraining = true)
                }
            }
        }

    private data class UdpSession(
        val socket: DatagramSocket,
        val remoteIp: Int,
        val remotePort: Int,
        val clientIp: Int,
        val outboundPacket: DatagramPacket,
        val latencyTracker: PhotonLatencyTracker,
        @Volatile var lastActivityNanos: Long,
        @Volatile var isMadcarFlow: Boolean = false,
    )

    private val udpObservationFailures = AtomicLong(0)
    private val lastUdpObservationWarningMs = AtomicLong(-10_000L)
    private val udpSessions = ConcurrentHashMap<Int, UdpSession>()
    private var tcpRelay: TcpRelay? = null
    @Volatile private var telemetryRecorder: TelemetryRecorder? = null
    @Volatile private var chamyTrainingRecorder: TelemetryRecorder? = null

    @Volatile private var overlayView: FrameLayout? = null

    private var hudWindow: OverlayWindow? = null
    private var shownHudId: String? = null
    @Volatile private var overlayEditMode = false
    @Volatile private var radarWindow: OverlayWindow? = null
    private var radarView: RadarView? = null
    @Volatile private var proximityWindow: OverlayWindow? = null
    private var proximityView: ProximityArrowsView? = null
    private var lapTimerWindow: OverlayWindow? = null
    private var lapTimerView: LapTimerView? = null
    private var deltaWindow: OverlayWindow? = null
    private var deltaView: CmrtDeltaView? = null
    private var pedalTraceWindow: OverlayWindow? = null
    private var pedalTraceView: PedalTraceHudView? = null
    private var pedalTraceLookupKey: String? = null
    private var pedalTraceDelayedRefreshLapCount = -1
    @Volatile private var pedalTraceBestTrace: com.olzhasstik.madplus.hub.data.LapTrace? = null
    @Volatile private var pedalTraceWorldRecordMs: Long? = null
    private var hazardWindow: OverlayWindow? = null
    private var hazardView: HazardHudView? = null
    // Community (custom) replacements for the lap timer, delta and flag overlays.
    private var lapTimerCustomView: CustomHudView? = null
    private var lapTimerCustomStamp: String? = null
    private var deltaCustomView: CustomHudView? = null
    private var deltaCustomStamp: String? = null
    private var hazardCustomView: CustomHudView? = null
    private var hazardCustomStamp: String? = null
    private var hazardCustomState = FlagState.NONE
    private var startLightsWindow: OverlayWindow? = null
    private var startLightsView: StartLightsHudView? = null
    private var startLightsGeneration = 0L
    @Volatile private var activeStartLightsCue: StartLightsCue? = null
    private val customLiveFrame = CustomHudView.Frame()
    private val customSampleFrame = CustomHudView.Frame().apply {
        speed = 184f
        gear = 5
        rpm = 6400
        redline = 8000
        throttle = 0.8f
        lapCurrent = 41.237f
        lapLast = 92.345f
        lapBest = 91.802f
        delta = -0.312f
        flag = FlagState.DEPLOYED
        sectors = listOf(
            LapTracker.Sector(1f, 26.383f, LapTracker.SectorColor.PURPLE),
            LapTracker.Sector(0.6f, 16.003f, LapTracker.SectorColor.GREEN),
            LapTracker.Sector(),
        )
    }
    @Volatile private var leaderboardWindow: OverlayWindow? = null
    private var leaderboardView: LeaderboardView? = null
    @Volatile private var classification = emptyList<PhotonClassificationParser.Entry>()
    
    
    
    private val classificationCache = HashMap<Int, PhotonClassificationParser.Entry>()
    @Volatile private var localPlayerId: Int? = null
    
    private var leaderboardDebugMs = 0L
    private val flagStateListener: (FlagState) -> Unit = { state ->
        mainHandler.post {
            remoteHazardState = state
            renderHazardHud()
        }
    }
    @Volatile private var remoteHazardState = FlagState.NONE
    @Volatile private var localChatHazardState = FlagState.NONE
    @Volatile private var localChatHazardAsset = FlagHudAsset.NONE
    private var lastChatRelay: ChatRelayParser.Relay? = null
    private var lastChatRelayAtMs = 0L
    private var localHazardGeneration = 0L
    private val localChatHideRunnable = Runnable {
        localChatHazardState = FlagState.NONE
        localChatHazardAsset = FlagHudAsset.NONE
        renderHazardHud()
    }
    @Volatile private var lastLapTelemetryMs = -1L
    private fun timingSnapshot(): LapTracker.TimingSnapshot? =
        raceTiming.snapshot() ?: lapTracker.snapshot()

    private val lapTimerUiTicker = object : Runnable {
        override fun run() {
            val view = lapTimerView ?: return
            val now = SystemClock.elapsedRealtime()
            view.update(timingSnapshot() ?: return, lastLapTelemetryMs >= 0L && now - lastLapTelemetryMs <= 1_000L,
                lapTimerWindow?.editing == true, now)
            mainHandler.postDelayed(this, 50L)
        }
    }
    private val deltaUiTicker = object : Runnable {
        override fun run() {
            val view = deltaView ?: return
            val now = SystemClock.elapsedRealtime()
            view.update(
                timingSnapshot() ?: return,
                lastLapTelemetryMs >= 0L && now - lastLapTelemetryMs <= 1_000L,
                deltaWindow?.editing == true,
            )
            mainHandler.postDelayed(this, 50L)
        }
    }
    private val pedalTraceUiTicker = object : Runnable {
        override fun run() {
            val view = pedalTraceView ?: return
            val trackId = lapTracker.currentTrackId
            val lapCount = lapTracker.completedLapCount
            val carClass = com.olzhasstik.madplus.hub.data.CarCatalog
                .find(PhotonPlayerTracker.shared.localCarId)?.carClass
            requestBestPedalTrace(trackId, carClass, lapCount)
            val fresh = lastLapTelemetryMs >= 0L &&
                SystemClock.elapsedRealtime() - lastLapTelemetryMs <= 1_000L
            view.update(
                trackId,
                if (fresh) lapTracker.currentLapProgress else null,
                uiThrottle ?: 0f,
                uiBrake ?: 0f,
                pedalTraceBestTrace?.takeIf { it.trackId == trackId },
                carClass,
                pedalTraceWorldRecordMs,
                lapCount,
            )
            mainHandler.postDelayed(this, 33L)
        }
    }
    /** Drives every community overlay that replaces the lap timer, delta or flag HUD. */
    private val customOverlayTicker = object : Runnable {
        override fun run() {
            val lap = lapTimerCustomView
            val delta = deltaCustomView
            val flag = hazardCustomView
            if (lap == null && delta == null && flag == null) return
            hudTelemetry.readInto(hudFrame)
            val live = customLiveFrame
            fillCustomFrame(live)
            lap?.update(if (lapTimerWindow?.editing == true) customSampleFrame else live)
            delta?.update(if (deltaWindow?.editing == true) customSampleFrame else live)
            if (flag != null) {
                live.flag = hazardCustomState
                flag.update(live)
            }
            mainHandler.postDelayed(this, 50L)
        }
    }
    private val leaderboardUiTicker = object : Runnable {
        override fun run() {
            val view = leaderboardView ?: return
            
            raceGapTracker.authoritativeLocalId = PhotonPlayerTracker.shared.localActorNr
            val snapshot = leaderboardTimingSnapshot()
            val now = SystemClock.elapsedRealtime()
            
            
            view.previewMode = leaderboardWindow?.editing == true
            
            
            val raceMode = snapshot?.raceSynchronized == true
            val lapNumber = snapshot?.lapNumber ?: 0
            if (raceMode && (!leaderboardRaceMode || lapNumber < leaderboardLapNumber)) {
                raceGapTracker.rebase()
            }
            leaderboardRaceMode = raceMode
            leaderboardLapNumber = lapNumber
            view.update(
                raceGapTracker.gaps(classification, now),
                raceGapTracker.localId(now) ?: localPlayerId,
                lapNumber,
                raceMode,
                snapshot?.currentSeconds,
                snapshot?.lastSeconds,
                now,
            )
            
            
            if (now - leaderboardDebugMs >= 1_000L) {
                leaderboardDebugMs = now
                val summary = raceGapTracker.diagnostics(classification, now)
                if (MadPlusState.leaderboardDebug != summary) {
                    MadPlusState.leaderboardDebug = summary
                }
            }
            mainHandler.postDelayed(this, 66L)
        }
    }

    private fun leaderboardTimingSnapshot(): LapTracker.TimingSnapshot? {
        val primary = timingSnapshot() ?: return null
        val fallback = lapTracker.snapshot()
        return if (fallback.lapNumber > primary.lapNumber) {
            primary.copy(
                lapNumber = fallback.lapNumber,
                raceSynchronized = primary.raceSynchronized || fallback.raceSynchronized,
            )
        } else {
            primary
        }
    }
    private val radarTracker = RadarTracker()
    
    
    private val rosterSync by lazy { RoomRosterSync(applicationContext) }
    
    private val raceReporter by lazy { com.olzhasstik.madplus.net.RaceResultReporter(applicationContext) }
    // Chamy egitim verisi (sadece yerel oyuncu, sadece sartlar kabul edildiyse).
    private val trainingCollector by lazy { com.olzhasstik.madplus.training.TrainingCollector(applicationContext) }
    private val radarTelemetryRing = RadarTelemetryRing()
    @Volatile private var radarOnlyNearby = false
    private val radarTelemetryConsumer = RadarTelemetryRing.Consumer { id, x, y, z, rx, ry, rz, rw,
        clock, hasClock, local, receivedAt ->
        radarTracker.onTelemetry(
            id, x, y, z, rx, ry, rz, rw,
            clock,
            hasClock,
            local,
            receivedAt,
        )
    }
    private val radarUiTicker = object : Runnable {
        override fun run() {
            val radar = radarView
            val proximity = proximityView
            if (radar == null && proximity == null) return
            radarTelemetryRing.drain(radarTelemetryConsumer)
            val frame = radarTracker.snapshot(SystemClock.elapsedRealtime())
            val nearbyRange = settings.getFloat(
                PREF_RADAR_NEARBY_RANGE,
                RadarAlerts.DEFAULT_NEARBY_RANGE_METERS,
            ).coerceIn(
                RadarAlerts.MIN_NEARBY_RANGE_METERS,
                RadarAlerts.MAX_NEARBY_RANGE_METERS,
            )
            val redDistance = settings.getFloat(
                PREF_PROXIMITY_RED_DISTANCE,
                ProximityArrowsView.DEFAULT_RED_DISTANCE_METERS,
            ).coerceIn(
                ProximityArrowsView.MIN_RED_DISTANCE_METERS,
                ProximityArrowsView.MAX_RED_DISTANCE_METERS,
            )
            radar?.update(frame, radarWindow?.editing == true, radarOnlyNearby, nearbyRange)
            proximity?.update(frame, redDistance)
            mainHandler.postDelayed(this, 16L)
        }
    }

    private val raceGapTracker = RaceGapTracker()

    private var leaderboardRaceMode = false
    private var leaderboardLapNumber = 0
    private var fh4HudView: Fh4HudView? = null
    private var f1HudView: F1HudView? = null
    private var f1Hud2004View: F1Hud2004View? = null
    private var f12015HudView: F12015HudView? = null
    private var f12020HudView: F12020HudView? = null
    private var f126HudView: F126HudView? = null
    private var wec2016HudView: Wec2016HudView? = null
    private var cmrtHudView: CmrtHudView? = null
    private var customHudView: com.olzhasstik.madplus.customhud.CustomHudView? = null
    private val customHudFrame = com.olzhasstik.madplus.customhud.CustomHudView.Frame()
    private var shownCustomStamp: String? = null
    private val speedHistoryX = FloatArray(SPEED_HISTORY_CAPACITY)
    private val speedHistoryZ = FloatArray(SPEED_HISTORY_CAPACITY)
    private val speedHistoryClock = FloatArray(SPEED_HISTORY_CAPACITY)
    private var speedHistoryHead = 0
    private var speedHistorySize = 0
    private val ownTelemetryLock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val uiStatePostPending = AtomicBoolean(false)
    private val overlayRefreshPending = AtomicBoolean(false)
    private val overlayAppearanceRefreshPending = AtomicBoolean(false)
    
    
    
    private val lapTracker by lazy { com.olzhasstik.madplus.hub.telemetry.LapTracker(this) }
    private val peerAnomalyDetector by lazy {
        com.olzhasstik.madplus.net.PeerAnomalyDetector(this) { lapTracker.currentTrackId }
    }
    private val raceTiming by lazy { com.olzhasstik.madplus.hub.telemetry.RaceTiming(this) }
    private val hudTelemetry = HudTelemetryBuffer()
    private val hudFrame = HudTelemetryBuffer.Target()
    @Volatile private var pendingSpeed = 0
    @Volatile private var pendingRpm = 0
    @Volatile private var pendingGear = 0
    @Volatile private var uiActorId: Int? = null
    @Volatile private var uiGameClock: Float? = null
    @Volatile private var uiPositionX: Float? = null
    @Volatile private var uiPositionY: Float? = null
    @Volatile private var uiPositionZ: Float? = null
    @Volatile private var uiRotationX: Float? = null
    @Volatile private var uiRotationY: Float? = null
    @Volatile private var uiRotationZ: Float? = null
    @Volatile private var uiRotationW: Float? = null
    @Volatile private var uiVelocityX: Float? = null
    @Volatile private var uiVelocityY: Float? = null
    @Volatile private var uiVelocityZ: Float? = null
    @Volatile private var uiAngularVelocityX: Float? = null
    @Volatile private var uiAngularVelocityY: Float? = null
    @Volatile private var uiAngularVelocityZ: Float? = null
    @Volatile private var uiVectorSpeedKmh: Float? = null
    @Volatile private var uiBrake: Float? = null
    @Volatile private var uiClutch: Float? = null
    @Volatile private var uiThrottle: Float? = null
    @Volatile private var uiFuel: Float? = null
    @Volatile private var uiHandbrake: Float? = null
    @Volatile private var uiSteering: Float? = null
    @Volatile private var uiDirection: Int? = null
    @Volatile private var uiEngineRunning: Boolean? = null
    @Volatile private var uiChangingGear: Boolean? = null
    @Volatile private var uiTelemetryRevision = 0L
    private var lastPostedUiTelemetryRevision = -1L
    private val overlayUiTicker = object : Runnable {
        override fun run() {
            if (overlayView == null) return
            renderOverlayFrame()
            mainHandler.postDelayed(this, HUD_FRAME_INTERVAL_MS)
        }
    }

    @Volatile private var displayedKmh = 0f
    private var displayedThrottle = 0f
    private var lastPacketGear: Int? = null
    private var upshiftThrottleHoldUntilMs = 0L
    private var brakePressedPackets = 0
    private var brakeReleasedPackets = 0
    private var acceptedBrake = false
    private var effectiveGear = 0
    private var reverseActive = false
    private var previousSpeedKmh = 0f
    private var reverseBrakePackets = 0
    private var stoppedWithBrake = false
    private val lastLiveBroadcastMs = AtomicLong(0L)
    private val lastUiStateMs = AtomicLong(0L)
    @Volatile private var networkLatencyMs = -1
    @Volatile private var networkLatencyUpdatedMs = 0L
    private var lastUdpCleanupNanos = 0L
    private var lastPostedUiSpeed = Int.MIN_VALUE
    private var lastPostedUiRpm = Int.MIN_VALUE
    private var lastPostedUiPing = Int.MIN_VALUE
    private var lastPostedUiGear: String? = null

    private val networkThreadFactory = ThreadFactory { runnable ->
    Thread(runnable, "MadPlus-Network").apply {
        isDaemon = true
    }
    }
    private val lapPersistenceExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "MadPlus-LapPersistence").apply { isDaemon = true }
    }
    private val pedalTraceLookupExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "MadPlus-PedalTraceLookup").apply { isDaemon = true }
    }

    private val carReport by lazy { com.olzhasstik.madplus.carreport.CarReportController(applicationContext) }

    private val modWarning by lazy { com.olzhasstik.madplus.overlay.ModWarningPopup(applicationContext) }

    override fun onCreate() {
        super.onCreate()
        instance = this
        refreshFeatureSettings()
        settings.registerOnSharedPreferenceChangeListener(featureSettingsListener)
        FlagStateBus.subscribe(flagStateListener)
        if (FEATURE_CAR_REPORT) carReport.start()
        com.olzhasstik.madplus.net.PresenceReporter.acquire(this)
        com.olzhasstik.madplus.net.PhotonModDetector.onDetected = {
            val code = com.olzhasstik.madplus.hub.data.SessionRecorder.currentSessionId()
                ?.let { com.olzhasstik.madplus.hub.data.SessionCode.forSession(it) }
            modWarning.show(message = com.olzhasstik.madplus.overlay.ModWarningPopup.modMessage(code))
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val editingOtherOverlay = when (intent?.action) {
            ACTION_OVERLAY_EDIT,
            ACTION_RADAR_EDIT,
            ACTION_PROXIMITY_EDIT,
            ACTION_LAP_TIMER_EDIT,
            ACTION_DELTA_EDIT,
            ACTION_PEDAL_TRACE_EDIT,
            ACTION_HAZARD_EDIT,
            ACTION_LEADERBOARD_EDIT -> true
            else -> false
        }
        if (editingOtherOverlay) {
            leaveStartLightsEditor()
        }
        when (intent?.action) {
            ACTION_STOP -> {
                stopVpn()
                return START_NOT_STICKY
            }
            ACTION_RECORD_START -> {
                
                
                
                startTelemetryLogging()
                return START_STICKY
            }
            ACTION_RECORD_STOP -> {
                stopTelemetryLogging()
                return START_STICKY
            }
            ACTION_OVERLAY_SHOW -> {
                if (hudEnabled()) showOverlay(editMode = false) else hideOverlay()
                return START_STICKY
            }
            ACTION_OVERLAY_EDIT -> {
                if (running) setRadarEditing(false) else hideRadar()
                if (running) setProximityEditing(false) else hideProximity()
                if (running) setLapTimerEditing(false) else hideLapTimer()
                if (running) setDeltaEditing(false) else hideDelta()
                if (running) setPedalTraceEditing(false) else hidePedalTrace()
                if (running) setHazardEditing(false) else hideHazardHud()
                if (running) setLeaderboardEditing(false) else hideLeaderboard()
                if (hudEnabled()) showOverlay(editMode = true)
                return START_STICKY
            }
            ACTION_RADAR_EDIT -> {
                if (running) setHudEditing(false) else hideOverlay()
                if (running) setProximityEditing(false) else hideProximity()
                if (running) setLapTimerEditing(false) else hideLapTimer()
                if (running) setDeltaEditing(false) else hideDelta()
                if (running) setPedalTraceEditing(false) else hidePedalTrace()
                if (running) setHazardEditing(false) else hideHazardHud()
                if (running) setLeaderboardEditing(false) else hideLeaderboard()
                if (radarEnabled()) showRadar(editMode = true)
                return START_STICKY
            }
            ACTION_PROXIMITY_EDIT -> {
                if (running) {
                    setHudEditing(false)
                    setRadarEditing(false)
                    setProximityEditing(false)
                    setLapTimerEditing(false)
                    setDeltaEditing(false)
                    setPedalTraceEditing(false)
                    setHazardEditing(false)
                    setLeaderboardEditing(false)
                } else {
                    hideOverlay()
                    hideRadar()
                    hideProximity()
                    hideLapTimer()
                    hideDelta()
                    hidePedalTrace()
                    hideHazardHud()
                    hideLeaderboard()
                }
                if (proximityEnabled()) showProximity(editMode = true)
                return START_STICKY
            }
            ACTION_LAP_TIMER_EDIT -> {
                if (running) {
                    setHudEditing(false)
                    setRadarEditing(false)
                    setProximityEditing(false)
                    setDeltaEditing(false)
                    setPedalTraceEditing(false)
                    setHazardEditing(false)
                    setLeaderboardEditing(false)
                } else {
                    hideOverlay()
                    hideRadar()
                    hideProximity()
                    hideDelta()
                    hidePedalTrace()
                    hideHazardHud()
                    hideLeaderboard()
                }
                if (lapTimerEnabled()) showLapTimer(editMode = true)
                return START_STICKY
            }
            ACTION_DELTA_EDIT -> {
                if (running) {
                    setHudEditing(false)
                    setRadarEditing(false)
                    setProximityEditing(false)
                    setLapTimerEditing(false)
                    setPedalTraceEditing(false)
                    setHazardEditing(false)
                    setLeaderboardEditing(false)
                } else {
                    hideOverlay()
                    hideRadar()
                    hideProximity()
                    hideLapTimer()
                    hidePedalTrace()
                    hideHazardHud()
                    hideLeaderboard()
                }
                if (deltaEnabled()) showDelta(editMode = true)
                return START_STICKY
            }
            ACTION_PEDAL_TRACE_EDIT -> {
                if (running) {
                    setHudEditing(false)
                    setRadarEditing(false)
                    setProximityEditing(false)
                    setLapTimerEditing(false)
                    setDeltaEditing(false)
                    setPedalTraceEditing(false)
                    setHazardEditing(false)
                    setLeaderboardEditing(false)
                } else {
                    hideOverlay()
                    hideRadar()
                    hideProximity()
                    hideLapTimer()
                    hideDelta()
                    hidePedalTrace()
                    hideHazardHud()
                    hideLeaderboard()
                }
                if (pedalTraceEnabled()) showPedalTrace(editMode = true)
                return START_STICKY
            }
            ACTION_HAZARD_EDIT -> {
                if (running) {
                    setHudEditing(false)
                    setRadarEditing(false)
                    setProximityEditing(false)
                    setLapTimerEditing(false)
                    setDeltaEditing(false)
                    setPedalTraceEditing(false)
                    setLeaderboardEditing(false)
                } else {
                    hideOverlay()
                    hideRadar()
                    hideProximity()
                    hideLapTimer()
                    hideDelta()
                    hidePedalTrace()
                    hideHazardHud()
                    hideLeaderboard()
                }
                val state = FlagStateBus.current()
                    .takeUnless { it == FlagState.NONE } ?: FlagState.DEPLOYED
                showHazardHud(state.asset(), state)
                hazardWindow?.setEditing(true)
                MadPlusState.hazardEditing = hazardWindow != null
                return START_STICKY
            }
            ACTION_START_LIGHTS_EDIT -> {
                if (running) {
                    setHudEditing(false)
                    setRadarEditing(false)
                    setProximityEditing(false)
                    setLapTimerEditing(false)
                    setDeltaEditing(false)
                    setPedalTraceEditing(false)
                    setHazardEditing(false)
                    setLeaderboardEditing(false)
                } else {
                    hideOverlay()
                    hideRadar()
                    hideProximity()
                    hideLapTimer()
                    hideDelta()
                    hidePedalTrace()
                    hideHazardHud()
                    hideLeaderboard()
                    hideStartLightsHud()
                }
                showStartLightsHud(StartLightsCue.FIVE_LIGHTS, editMode = true)
                startLightsWindow?.setEditing(true)
                MadPlusState.startLightsEditing = startLightsWindow != null
                return START_STICKY
            }
            ACTION_LEADERBOARD_EDIT -> {
                if (running) {
                    setHudEditing(false)
                    setRadarEditing(false)
                    setProximityEditing(false)
                    setLapTimerEditing(false)
                    setDeltaEditing(false)
                    setPedalTraceEditing(false)
                    setHazardEditing(false)
                } else {
                    hideOverlay()
                    hideRadar()
                    hideProximity()
                    hideLapTimer()
                    hideDelta()
                    hidePedalTrace()
                    hideHazardHud()
                    hideStartLightsHud()
                    hideLeaderboard()
                }
                if (!leaderboardEnabled()) {
                    getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                        .putBoolean(PREF_LEADERBOARD_ENABLED, true)
                        .apply()
                }
                showLeaderboard(editMode = true)
                return START_STICKY
            }
            ACTION_OVERLAY_APPLY, ACTION_OVERLAYS_SYNC -> {
                syncOverlays()
                return START_STICKY
            }
            ACTION_LAYOUT_FINISH -> {
                finishOverlayEditing()
                stopIfIdle()
                return START_NOT_STICKY
            }
            ACTION_OVERLAY_HIDE -> {
                hideOverlay()
                stopIfIdle()
                return START_NOT_STICKY
            }
            else -> startVpn()
        }
        return START_STICKY
    }

    private fun startVpn() {
        if (running) return

        val builder = Builder()
            .setSession("Mad+ Telemetry")
            .addAddress(TUN_ADDRESS, 32)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("8.8.8.8")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setBlocking(true)
        }

        try {
            builder.addAllowedApplication(MADCAR_PACKAGE)
        } catch (e: PackageManager.NameNotFoundException) {
            Log.e(TAG, "Madcar is not installed; refusing to tunnel device-wide traffic", e)
            stopSelf()
            return
        }

        vpnInterface = builder.establish()
        if (vpnInterface == null) {
            Log.e(TAG, "VPN interface kurulamadi")
            stopSelf()
            return
        }

        relayProtectionFailureReported.set(false)
        startForeground(NOTIF_ID, buildNotification())

        lapTracker.resetSession()
        raceTiming.resetSession()
        raceGapTracker.reset()
        radarTracker.clear()
        PhotonPlayerTracker.shared.reset()
        com.olzhasstik.madplus.hub.state.RaceRecorder.begin(SystemClock.elapsedRealtime())
        PhotonPlayerTracker.shared.onRaceResult = { state ->
            if (running) {
                raceReporter.submit(
                    state,
                    PhotonPlayerTracker.shared.localActorNr,
                    lapTracker.currentTrackId,
                )
            }
        }
        rosterSync.start()
        val collectChamyData = settings.getBoolean(PREF_CHAMY_DATA_COLLECTION, false)
        com.olzhasstik.madplus.hub.data.SessionRecorder.start(applicationContext)
        if (collectChamyData) trainingCollector.startSession()
        else trainingCollector.discardSession()
        resetHudTelemetry()
        lastLapTelemetryMs = -1L
        running = true
        lastUdpCleanupNanos = System.nanoTime()
        lastLiveBroadcastMs.set(0L)
        networkLatencyMs = -1
        networkLatencyUpdatedMs = 0L
        lastPostedUiSpeed = Int.MIN_VALUE
        lastPostedUiRpm = Int.MIN_VALUE
        lastPostedUiPing = Int.MIN_VALUE
        lastPostedUiGear = null
        if (collectChamyData) {
            startTelemetryLogging(chamyTraining = true)
        }
        
        
        
        executor = Executors.newFixedThreadPool(NETWORK_THREAD_COUNT, networkThreadFactory)
        ioExecutor = Executors.newCachedThreadPool(networkThreadFactory)
        udpObservationExecutor = ThreadPoolExecutor(
            1,
            1,
            0L,
            TimeUnit.MILLISECONDS,
            ArrayBlockingQueue(UDP_OBSERVATION_QUEUE_SIZE),
            { runnable ->
                Thread(runnable, "MadPlus-UDPObserver").apply { isDaemon = true }
            },
            ThreadPoolExecutor.AbortPolicy(),
        )
        executor.execute { runPacketLoop() }

        MadPlusState.sessionActive = true
        MadPlusState.resetTelemetry()
        finishOverlayEditing()
        
        
        
    }

    private fun stopVpn() {
        stopTelemetryLogging(
            chamyTraining = true,
        )
        stopTelemetryLogging()
        running = false
        if (::udpObservationExecutor.isInitialized) udpObservationExecutor.shutdownNow()
        mainHandler.removeCallbacks(localChatHideRunnable)
        localChatHazardState = FlagState.NONE
        localChatHazardAsset = FlagHudAsset.NONE
        remoteHazardState = FlagState.NONE
        localHazardGeneration++
        lastChatRelay = null
        lastChatRelayAtMs = 0L
        lapTracker.resetSession()
        raceTiming.resetSession()
        lastLapTelemetryMs = -1L
        MadPlusState.sessionActive = false
        MadPlusState.resetTelemetry()
        udpSessions.values.forEach { runCatching { it.socket.close() } }
        udpSessions.clear()
        lastUdpCleanupNanos = 0L
        tcpRelay?.closeAll()
        tcpRelay = null
        lastLiveBroadcastMs.set(0L)
        lastPostedUiSpeed = Int.MIN_VALUE
        lastPostedUiRpm = Int.MIN_VALUE
        lastPostedUiPing = Int.MIN_VALUE
        lastPostedUiGear = null
        hideOverlay()
        hideRadar()
        hideProximity()
        hideLapTimer()
        hideDelta()
        hidePedalTrace()
        hideLeaderboard()
        hideHazardHud()
        activeStartLightsCue = null
        hideStartLightsHud()
        raceGapTracker.reset()
        leaderboardRaceMode = false
        leaderboardLapNumber = 0
        radarTracker.clear()
        com.olzhasstik.madplus.net.LiveBroadcaster.stop()
        run {
            val names = PhotonPlayerTracker.shared.state.value.drivers
            com.olzhasstik.madplus.hub.state.RaceRecorder.end(
                applicationContext, lapTracker.currentTrackId,
            ) { id -> names[id]?.label ?: "Driver $id" }
        }
        rosterSync.stop(); com.olzhasstik.madplus.hub.data.SessionRecorder.end(applicationContext)
        if (settings.getBoolean(PREF_CHAMY_DATA_COLLECTION, false)) {
            trainingCollector.endSession()
        } else {
            trainingCollector.discardSession()
        }
        runCatching { raceReporter.flush() }
        PhotonPlayerTracker.shared.onRaceResult = null
        PhotonPlayerTracker.shared.reset()
        resetHudTelemetry()
        runCatching { vpnInterface?.close() }
        vpnInterface = null
        if (::ioExecutor.isInitialized) ioExecutor.shutdownNow()
        if (::executor.isInitialized) executor.shutdownNow()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun failOpenVpn(reason: String) {
        if (!relayProtectionFailureReported.compareAndSet(false, true)) return
        Log.e(TAG, "Protected relay socket failed; stopping VPN to restore direct game traffic: $reason")
        mainHandler.post {
            if (running) stopVpn()
        }
    }

    private fun runPacketLoop() {
        val fd = vpnInterface ?: return
        val input = FileInputStream(fd.fileDescriptor)
        val output = FileOutputStream(fd.fileDescriptor)
        val buffer = ByteArray(IPv4Packet.MAX_PACKET_SIZE)
        val packetView = IPv4Packet.View()
        val udpView = UdpDatagram.View()
        tcpRelay = TcpRelay(this, output, ioExecutor, ::failOpenVpn)

        try {
            while (running) {
                val length = try {
                    input.read(buffer)
                } catch (e: Exception) {
                    if (running) Log.w(TAG, "tun okuma hatasi: ${e.message}")
                    break
                }
                if (length < 0) break
                if (length == 0) continue

                if (!IPv4Packet.parseInto(buffer, length, packetView)) continue

                if (packetView.protocol == IPv4Packet.PROTO_TCP) {
                    val packet = IPv4Packet.parse(buffer, length) ?: continue
                    val tcp = TcpSegment.parse(packet) ?: continue
                    tcpRelay?.handle(packet, tcp)
                    continue
                }
                if (packetView.protocol != IPv4Packet.PROTO_UDP) continue

                if (!UdpDatagram.parseInto(packetView, udpView)) continue
                val udp = udpView

                relayUdpOut(packetView, udp, output)
                
                
                enqueueUdpObservation(
                    data = udp.raw,
                    offset = udp.payloadOffset,
                    length = udp.payloadLength,
                    srcPort = udp.srcPort,
                    dstPort = udp.dstPort,
                    localOutbound = true,
                )
                cleanupIdleUdpSessions(System.nanoTime())
            }
        } catch (error: Exception) {
            if (running) Log.e(TAG, "VPN packet loop failed", error)
        } finally {
            runCatching { input.close() }
            runCatching { output.close() }
            // A dead reader must not leave an active VPN swallowing game traffic.
            mainHandler.post {
                if (running && vpnInterface === fd) stopVpn()
            }
        }
    }

    private inline fun observeUdpTelemetry(direction: String, block: () -> Unit) {
        try {
            block()
        } catch (error: Exception) {
            reportUdpObservationFailure(direction, error)
        }
    }

    private fun reportUdpObservationFailure(direction: String, error: Exception? = null) {
        val failures = udpObservationFailures.incrementAndGet()
        val now = SystemClock.elapsedRealtime()
        val lastWarning = lastUdpObservationWarningMs.get()
        if (now - lastWarning < 10_000L ||
            !lastUdpObservationWarningMs.compareAndSet(lastWarning, now)
        ) return
        val message = "UDP observation failed or was dropped ($direction, total=$failures); relay continues"
        if (error == null) Log.w(TAG, message) else Log.w(TAG, message, error)
    }

    private fun enqueueUdpObservation(
        data: ByteArray,
        offset: Int,
        length: Int,
        srcPort: Int,
        dstPort: Int,
        localOutbound: Boolean,
        isMadcarFlow: Boolean = false,
    ) {
        if (!running || length <= 0) return
        val inspectChat = hazardEnabled() || startLightsEnabled()
        val inspectLobby = if (localOutbound) {
            TelemetryParser.isMadcarPort(dstPort)
        } else {
            TelemetryParser.isMadcarPort(srcPort)
        }
        val inspectTelemetry = isMadcarFlow || isTelemetryCandidate(
            srcPort = srcPort,
            dstPort = dstPort,
            payloadLength = length,
            localOutbound = localOutbound,
        )
        if (!inspectChat && !inspectLobby && !inspectTelemetry) return
        if (!::udpObservationExecutor.isInitialized) return
        if (udpObservationExecutor.queue.remainingCapacity() == 0) {
            if (running) reportUdpObservationFailure("observer queue full")
            return
        }

        val payload = data.copyOfRange(offset, offset + length)
        try {
            udpObservationExecutor.execute {
                observeUdpTelemetry(if (localOutbound) "outbound" else "inbound") {
                    if (inspectChat) onChatRelay(payload, 0, payload.size)
                    if (inspectLobby) {
                        PhotonLobbyParser.feed(
                            payload,
                            0,
                            payload.size,
                            outbound = localOutbound,
                            tracker = PhotonPlayerTracker.shared,
                        )
                    }
                    if (!localOutbound && inspectLobby && leaderboardWindow != null) {
                        PhotonClassificationParser.parse(payload, 0, payload.size)
                            .takeIf { it.isNotEmpty() }
                            ?.let { standings ->
                                synchronized(classificationCache) {
                                    for (entry in standings) {
                                        classificationCache[entry.playerId] = entry
                                    }
                                    classification = classificationCache.values
                                        .sortedBy { it.position }
                                }
                            }
                    }
                    if (inspectTelemetry) {
                        TelemetryParser.forEachPrimitiveTelemetry(
                            payload = payload,
                            payloadOffset = 0,
                            payloadLength = payload.size,
                            dstPort = dstPort,
                            srcPort = srcPort,
                            localOutbound = localOutbound,
                            isMadcarFlow = isMadcarFlow,
                            onRaceLap = {
                                if (running) {
                                    raceTiming.onLapEvent(it)
                                    if (it.lapNumber == 1) raceGapTracker.onRaceStart()
                                }
                            },
                            onTelemetry = ::handlePrimitiveTelemetry,
                        )
                    }
                }
            }
        } catch (error: RejectedExecutionException) {
            if (running) reportUdpObservationFailure("observer queue full", error)
        }
    }

    private fun relayUdpOut(packet: IPv4Packet.View, udp: UdpDatagram.View, output: FileOutputStream) {
        val session = getOrCreateUdpSession(packet, udp, output) ?: return
        if (isTelemetryCandidate(
                srcPort = udp.srcPort,
                dstPort = udp.dstPort,
                payloadLength = udp.payloadLength,
                localOutbound = true,
            )
        ) {
            session.isMadcarFlow = true
        }
        try {
            val nowNanos = System.nanoTime()
            session.lastActivityNanos = nowNanos
            observeUdpTelemetry("outbound latency") {
                session.latencyTracker.onOutbound(
                    data = udp.raw,
                    offset = udp.payloadOffset,
                    length = udp.payloadLength,
                    nowNanos = nowNanos,
                )
            }
            session.outboundPacket.setData(udp.raw, udp.payloadOffset, udp.payloadLength)
            session.socket.send(session.outboundPacket)

        } catch (e: Exception) {
            Log.w(TAG, "udp gonderim hatasi (${IPv4Packet.addressToString(packet.dstIp)}:${udp.dstPort}): ${e.message}")
        }
    }

    private fun getOrCreateUdpSession(
        packet: IPv4Packet.View,
        udp: UdpDatagram.View,
        output: FileOutputStream,
    ): UdpSession? {
        // udp is reused by the TUN reader; never dereference it in the async receiver.
        val localPort = udp.srcPort
        val existing = udpSessions[localPort]
        if (existing != null && existing.remoteIp == packet.dstIp &&
            existing.remotePort == udp.dstPort && existing.clientIp == packet.srcIp &&
            !existing.socket.isClosed
        ) return existing

        if (existing != null && udpSessions.remove(localPort, existing)) {
            runCatching { existing.socket.close() }
        }
        return try {
            val address = IPv4Packet.toInetAddress(packet.dstIp)
            val socket = DatagramSocket()
            try {
                socket.soTimeout = UDP_SOCKET_READ_TIMEOUT_MS
                if (!protect(socket)) {
                    throw RelayProtectionException(
                        "Unable to protect UDP relay socket for " +
                            "${IPv4Packet.addressToString(packet.dstIp)}:${udp.dstPort}",
                    )
                }
                socket.connect(address, udp.dstPort)
                val session = UdpSession(
                    socket = socket,
                    remoteIp = packet.dstIp,
                    remotePort = udp.dstPort,
                    clientIp = packet.srcIp,
                    outboundPacket = DatagramPacket(ByteArray(1), 0, address, udp.dstPort),
                    latencyTracker = PhotonLatencyTracker(),
                    lastActivityNanos = System.nanoTime(),
                )
                udpSessions[localPort] = session
                ioExecutor.execute { listenForReplies(localPort, session, output) }
                session
            } catch (error: Exception) {
                runCatching { socket.close() }
                throw error
            }
        } catch (e: Exception) {
            Log.w(TAG, "UDP session acilamadi: ${e.message}")
            if (e is RelayProtectionException) {
                failOpenVpn(e.message ?: "Unable to protect UDP relay socket")
            }
            null
        }
    }

    private fun listenForReplies(localPort: Int, session: UdpSession, output: FileOutputStream) {
        val receiveBuffer = ByteArray(UDP_BUFFER_SIZE)
        val receivePacket = DatagramPacket(receiveBuffer, receiveBuffer.size)
        val replyBuffer = ByteArray(UDP_BUFFER_SIZE + 28)
        try {
            while (running && !session.socket.isClosed) {
                receivePacket.setData(receiveBuffer, 0, receiveBuffer.size)
                try {
                    session.socket.receive(receivePacket)
                } catch (_: SocketTimeoutException) {
                    if (System.nanoTime() - session.lastActivityNanos >= UDP_SESSION_IDLE_NANOS) {
                        break
                    }
                    continue
                }
                val nowNanos = System.nanoTime()
                session.lastActivityNanos = nowNanos
                val replyLength = IPv4Packet.writeUdpReply(
                    destination = replyBuffer,
                    srcIp = session.remoteIp,
                    srcPort = session.remotePort,
                    dstIp = session.clientIp,
                    dstPort = localPort,
                    payload = receiveBuffer,
                    payloadOffset = receivePacket.offset,
                    payloadLength = receivePacket.length,
                )
                synchronized(output) { output.write(replyBuffer, 0, replyLength) }

                observeUdpTelemetry("inbound latency") {
                    session.latencyTracker.onInbound(
                        data = receiveBuffer,
                        offset = receivePacket.offset,
                        length = receivePacket.length,
                        nowNanos = nowNanos,
                    )?.let(::onNetworkLatencySample)
                }
                enqueueUdpObservation(
                    data = receiveBuffer,
                    offset = receivePacket.offset,
                    length = receivePacket.length,
                    srcPort = session.remotePort,
                    dstPort = localPort,
                    localOutbound = false,
                    isMadcarFlow = session.isMadcarFlow,
                )
            }
        } catch (e: Exception) {
            if (running && !session.socket.isClosed) {
                Log.d(TAG, "reply dinleyici kapandi (port $localPort): ${e.message}")
            }
        } finally {
            udpSessions.remove(localPort, session)
            runCatching { session.socket.close() }
        }
    }

    private fun cleanupIdleUdpSessions(nowNanos: Long) {
        if (nowNanos - lastUdpCleanupNanos < UDP_CLEANUP_INTERVAL_NANOS) return
        lastUdpCleanupNanos = nowNanos
        udpSessions.forEach { (localPort, session) ->
            if (nowNanos - session.lastActivityNanos >= UDP_SESSION_IDLE_NANOS &&
                udpSessions.remove(localPort, session)
            ) {
                runCatching { session.socket.close() }
            }
        }
    }

    private fun handlePrimitiveTelemetry(
        t: Long,
        playerId: Int,
        x: Float,
        y: Float,
        z: Float,
        rotX: Float,
        rotY: Float,
        rotZ: Float,
        rotW: Float,
        velocityX: Float,
        velocityY: Float,
        velocityZ: Float,
        angularVelocityX: Float,
        angularVelocityY: Float,
        angularVelocityZ: Float,
        gear: Int,
        rpm: Int,
        rpmValid: Boolean,
        gameClock: Float,
        brake: Float,
        clutch: Float,
        direction: Int,
        fuel: Float,
        throttle: Float,
        handbrake: Float,
        steering: Float,
        engineRunning: Boolean,
        changingGear: Boolean,
        controlsValid: Boolean,
        isLocalPlayer: Boolean,
        senderTimeMs: Long,
        senderSessionId: Long,
    ) {
        if (!running) return
        val nowMs = SystemClock.elapsedRealtime()
        com.olzhasstik.madplus.hub.state.RaceRecorder.onPose(
            playerId, x, z, vectorSpeedKmh(velocityX, velocityY, velocityZ) ?: 0f, isLocalPlayer, nowMs,
        )
        if (LiveRaceBoard.watching) {
            LiveRaceBoard.onPose(playerId, x, z, vectorSpeedKmh(velocityX, velocityY, velocityZ) ?: 0f, isLocalPlayer, nowMs)
        }
        if (isLocalPlayer) {
            localPlayerId = playerId
            raceGapTracker.setLocalPlayerId(playerId)
        }
        if (!isLocalPlayer) {
            peerAnomalyDetector.onRemote(playerId, nowMs, x, y, z, velocityX, velocityY, velocityZ)
        }
        val broadcast = shouldBroadcastLive()
        val recorder = telemetryRecorder
        val chamyRecorder = chamyTrainingRecorder
        if (recorder != null || chamyRecorder != null || broadcast) {
            val telemetry = TelemetryParser.Telemetry(
                t = t,
                playerId = playerId,
                x = x, y = y, z = z,
                rotX = rotX, rotY = rotY, rotZ = rotZ, rotW = rotW,
                velocityX = velocityX, velocityY = velocityY, velocityZ = velocityZ,
                angularVelocityX = angularVelocityX,
                angularVelocityY = angularVelocityY,
                angularVelocityZ = angularVelocityZ,
                gear = gear.takeIf { controlsValid },
                rpm = rpm.takeIf { rpmValid },
                gameClock = gameClock.takeIf { controlsValid },
                brake = brake.takeIf { controlsValid },
                clutch = clutch.takeIf { controlsValid },
                direction = direction.takeIf { controlsValid },
                fuel = fuel.takeIf { controlsValid },
                throttle = throttle.takeIf { controlsValid },
                handbrake = handbrake.takeIf { controlsValid },
                steering = steering.takeIf { controlsValid },
                engineRunning = engineRunning.takeIf { controlsValid },
                changingGear = changingGear.takeIf { controlsValid },
                isLocalPlayer = isLocalPlayer,
                senderTimeMs = senderTimeMs.takeIf { isLocalPlayer },
                senderSessionId = senderSessionId.takeIf { isLocalPlayer },
            )
            recorder?.enqueue(telemetry)
            if (isLocalPlayer) chamyRecorder?.enqueue(telemetry)
            if (broadcast) broadcastLive(telemetry)
        }
        if (radarWindow != null || proximityWindow != null) {
            radarTelemetryRing.offer(
                id = playerId,
                px = x, py = y, pz = z,
                rx = rotX, ry = rotY, rz = rotZ, rw = rotW,
                clock = gameClock,
                hasClock = controlsValid,
                isLocal = isLocalPlayer,
                nowMs = nowMs,
            )
        }
        if (isLocalPlayer) {
            uiActorId = playerId
            uiGameClock = gameClock.takeIf { controlsValid }
            uiPositionX = x
            uiPositionY = y
            uiPositionZ = z
            uiRotationX = rotX
            uiRotationY = rotY
            uiRotationZ = rotZ
            uiRotationW = rotW
            uiVelocityX = velocityX
            uiVelocityY = velocityY
            uiVelocityZ = velocityZ
            uiAngularVelocityX = angularVelocityX
            uiAngularVelocityY = angularVelocityY
            uiAngularVelocityZ = angularVelocityZ
            uiVectorSpeedKmh = vectorSpeedKmh(velocityX, velocityY, velocityZ)
            uiBrake = brake.takeIf { controlsValid }
            uiClutch = clutch.takeIf { controlsValid }
            uiThrottle = throttle.takeIf { controlsValid }
            uiFuel = fuel.takeIf { controlsValid }
            uiHandbrake = handbrake.takeIf { controlsValid }
            uiSteering = steering.takeIf { controlsValid }
            uiDirection = direction.takeIf { controlsValid }
            uiEngineRunning = engineRunning.takeIf { controlsValid }
            uiChangingGear = changingGear.takeIf { controlsValid }
            uiTelemetryRevision++
            updateLapTiming(
                isLocalPlayer,
                gameClock.takeIf { controlsValid },
                x, y, z,
                senderTimeMs.takeIf { isLocalPlayer },
                senderSessionId.takeIf { isLocalPlayer },
            )
            if (controlsValid) {
                val trackPosition = lapTracker.currentTrackPosition(x, z, y)
                com.olzhasstik.madplus.hub.data.SessionRecorder.onSample(
                    applicationContext,
                    lapTracker.currentTrackId,
                    PhotonPlayerTracker.shared.localCarId,
                    trackPosition?.let { it.distanceFromFinish / it.ringLength },
                    gameClock,
                    x,
                    y,
                    z,
                    kotlin.math.sqrt(velocityX * velocityX + velocityY * velocityY + velocityZ * velocityZ),
                    rpm.takeIf { rpmValid },
                    gear,
                    throttle,
                    brake,
                    steering,
                )
                trainingCollector.onSample(
                    gameClock, x, y, z, rotX, rotY, rotZ, rotW,
                    velocityX, velocityY, velocityZ, angularVelocityY,
                    gear, steering, throttle, brake, handbrake,
                    lapTracker.currentTrackId,
                )
            }
            timingSnapshot()?.let { raceGapTracker.alignLocalLap(playerId, it.lapNumber) }
            synchronized(ownTelemetryLock) {
                updateOverlaySpeed(
                    x, z, gameClock.takeIf { controlsValid }, gear.takeIf { controlsValid },
                    rpm.takeIf { rpmValid }, throttle.takeIf { controlsValid },
                    brake.takeIf { controlsValid }, changingGear,
                    steering.takeIf { controlsValid }, fuel.takeIf { controlsValid },
                )
            }
            maybeUpdateUiState()
        }
        if (leaderboardEnabled()) {
            raceGapTracker.update(
                playerId = playerId,
                x = x, y = y, z = z,
                isLocalPlayer = isLocalPlayer,
                velocityX = velocityX,
                velocityY = velocityY,
                velocityZ = velocityZ,
                projected = lapTracker.projectCurrentTrack(
                    x, z, y,
                    nearDistance = raceGapTracker.lastDistance(playerId, nowMs),
                ),
                nowMs = nowMs,
            )
        }
    }

    private fun handleTelemetry(t: TelemetryParser.Telemetry) {
        if (!running) return
        val nowMs = SystemClock.elapsedRealtime()
        if (t.isLocalPlayer) {
            localPlayerId = t.playerId
            raceGapTracker.setLocalPlayerId(t.playerId)
        }
        telemetryRecorder?.enqueue(t)
        if (t.isLocalPlayer) chamyTrainingRecorder?.enqueue(t)
        maybeBroadcastLive(t)
        if (radarWindow != null || proximityWindow != null) {
            radarTelemetryRing.offer(
                id = t.playerId,
                px = t.x,
                py = t.y,
                pz = t.z,
                rx = t.rotX,
                ry = t.rotY,
                rz = t.rotZ,
                rw = t.rotW,
                clock = t.gameClock ?: 0f,
                hasClock = t.gameClock != null,
                isLocal = t.isLocalPlayer,
                nowMs = nowMs,
            )
        }
        if (t.isLocalPlayer) {
            uiActorId = t.playerId
            uiGameClock = t.gameClock
            uiPositionX = t.x
            uiPositionY = t.y
            uiPositionZ = t.z
            uiRotationX = t.rotX
            uiRotationY = t.rotY
            uiRotationZ = t.rotZ
            uiRotationW = t.rotW
            uiVelocityX = t.velocityX
            uiVelocityY = t.velocityY
            uiVelocityZ = t.velocityZ
            uiAngularVelocityX = t.angularVelocityX
            uiAngularVelocityY = t.angularVelocityY
            uiAngularVelocityZ = t.angularVelocityZ
            uiVectorSpeedKmh = vectorSpeedKmh(t.velocityX, t.velocityY, t.velocityZ)
            uiBrake = t.brake
            uiClutch = t.clutch
            uiThrottle = t.throttle
            uiFuel = t.fuel
            uiHandbrake = t.handbrake
            uiSteering = t.steering
            uiDirection = t.direction
            uiEngineRunning = t.engineRunning
            uiChangingGear = t.changingGear
            uiTelemetryRevision++
            updateLapTiming(t)
            timingSnapshot()?.let { raceGapTracker.alignLocalLap(t.playerId, it.lapNumber) }
            synchronized(ownTelemetryLock) { updateOverlaySpeed(t) }
            maybeUpdateUiState()
        }
        if (leaderboardEnabled()) {
            raceGapTracker.update(
                t,
                lapTracker.projectCurrentTrack(
                    t.x, t.z, t.y,
                    nearDistance = raceGapTracker.lastDistance(t.playerId, nowMs),
                ),
                nowMs,
            )
        }
    }

    private fun startTelemetryLogging(chamyTraining: Boolean = false) {
        if ((if (chamyTraining) chamyTrainingRecorder else telemetryRecorder) != null) return

        var openedWriter: BufferedWriter? = null
        var createdDocumentUri: Uri? = null
        try {
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val sessionId = UUID.randomUUID().toString()
            val fileName = if (chamyTraining) "chamy_${timestamp}_${sessionId.take(8)}.jsonl"
                else "madplus_$timestamp.jsonl"
            val configuredTree = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .getString(PREF_TELEMETRY_TREE_URI, null)

            val location: String
            if (configuredTree != null) {
                val treeUri = Uri.parse(configuredTree)
                val persistedWritePermission = contentResolver.persistedUriPermissions.any {
                    it.uri == treeUri && it.isWritePermission
                }
                if (!persistedWritePermission) {
                    error("Telemetry folder permission expired. Choose the destination folder again in Settings.")
                }
                val parentDocumentUri = DocumentsContract.buildDocumentUriUsingTree(
                    treeUri,
                    DocumentsContract.getTreeDocumentId(treeUri),
                )
                val fileUri = DocumentsContract.createDocument(
                    contentResolver,
                    parentDocumentUri,
                    "application/x-ndjson",
                    fileName,
                ) ?: error("The selected telemetry folder did not accept a new file")
                createdDocumentUri = fileUri
                val output = contentResolver.openOutputStream(fileUri, "w")
                    ?: error("The selected telemetry folder is not writable")
                openedWriter = BufferedWriter(OutputStreamWriter(output, Charsets.UTF_8), 65_536)
                location = fileUri.toString()
                Log.i(TAG, "Telemetry file URI: $fileUri")
            } else {
                val directory = File(
                    getExternalFilesDir(null) ?: filesDir,
                    if (chamyTraining) "chamy-training" else "telemetry",
                )
                if (!directory.exists() && !directory.mkdirs()) {
                    error("Unable to create the default telemetry folder")
                }
                val file = File(directory, fileName)
                openedWriter = BufferedWriter(FileWriter(file, false), 65_536)
                location = file.absolutePath
                Log.i(TAG, "Telemetry file: ${file.absolutePath}")
            }

            val driverId = if (chamyTraining) getOrCreateChamyDriverId() else null
            val serializer: (TelemetryParser.Telemetry, Int?) -> String? =
                if (chamyTraining) { telemetry, _ ->
                    val position = lapTracker.projectCurrentTrack(
                        telemetry.x, telemetry.z, telemetry.y,
                    )
                    ChamyTrainingSchema.encode(
                        telemetry = telemetry,
                        sessionId = sessionId,
                        driverId = driverId ?: error("Chamy driver ID was unavailable"),
                        trackId = lapTracker.currentTrackId,
                        carId = PhotonPlayerTracker.shared.localCarId,
                        lapNumber = timingSnapshot()?.lapNumber ?: 0,
                        lapPct = position?.let {
                            (it.distanceFromFinish / it.ringLength).takeIf(Float::isFinite)
                        },
                    )
                } else { telemetry, latency -> telemetry.toJson(latency) }
            val recorder = TelemetryRecorder(
                writer = openedWriter ?: error("Telemetry writer was not opened"),
                networkLatencyProvider = ::freshNetworkLatencyMs,
                onClosed = { writtenSamples, droppedSamples, failure ->
                    if (droppedSamples > 0) {
                        Log.w(TAG, "Telemetry writer dropped $droppedSamples samples")
                    }
                    val collectionStillEnabled =
                        !chamyTraining || settings.getBoolean(PREF_CHAMY_DATA_COLLECTION, false)
                    val completedSuccessfully = failure == null &&
                        writtenSamples > 0L && droppedSamples == 0L && collectionStillEnabled
                    if (!completedSuccessfully) {
                        val reason = failure?.message
                            ?: if (!collectionStillEnabled) "collection was disabled"
                            else if (writtenSamples == 0L) "no complete training samples were captured"
                            else "some samples were dropped"
                        Log.e(TAG, "Telemetry export was not accepted: $location ($reason)", failure)
                        if (failure != null || (chamyTraining && collectionStillEnabled)) {
                            mainHandler.post {
                                Toast.makeText(applicationContext, "Telemetry export incomplete: $reason",
                                    Toast.LENGTH_LONG).show()
                            }
                        }
                        if (chamyTraining) deleteTelemetryExport(location)
                    } else {
                        mainHandler.post { MadPlusState.lastTelemetryExportPath = location }
                    }
                    if (completedSuccessfully) {
                        sendBroadcast(
                            Intent(TELEMETRY_EXPORTED)
                                .setPackage(packageName)
                                .putExtra("path", location),
                        )
                    }
                },
                serialize = serializer,
            )
            openedWriter = null
            if (chamyTraining) chamyTrainingRecorder = recorder else telemetryRecorder = recorder
            mainHandler.post {
                MadPlusState.telemetryRecording = true
                val label = if (chamyTraining) "Chamy data collection started" else "Recording started"
                Toast.makeText(applicationContext, "$label: $location", Toast.LENGTH_SHORT).show()
            }
        } catch (error: Exception) {
            runCatching { openedWriter?.close() }
                .onFailure { Log.w(TAG, "Failed to close incomplete telemetry export", it) }
            createdDocumentUri?.let { uri ->
                runCatching { DocumentsContract.deleteDocument(contentResolver, uri) }
                    .onFailure { Log.w(TAG, "Could not remove incomplete telemetry export: $uri", it) }
            }
            mainHandler.post {
                MadPlusState.telemetryRecording =
                    telemetryRecorder != null || chamyTrainingRecorder != null
                Toast.makeText(applicationContext, "Recording failed: ${error.message}", Toast.LENGTH_LONG).show()
            }
            Log.e(TAG, "Unable to open telemetry file: ${error.message}")
        }
    }

    private fun stopTelemetryLogging(chamyTraining: Boolean = false) {
        val recorder = if (chamyTraining) chamyTrainingRecorder else telemetryRecorder
        if (chamyTraining) chamyTrainingRecorder = null else telemetryRecorder = null
        if (recorder != null) {
            recorder.close()
        }
        mainHandler.post {
            if (!chamyTraining) {
                hideLeaderboard()
                raceGapTracker.reset()
            }
            MadPlusState.telemetryRecording = telemetryRecorder != null || chamyTrainingRecorder != null
        }
    }

    private fun getOrCreateChamyDriverId(): String {
        settings.getString(PREF_CHAMY_DRIVER_ID, null)?.let { return it }
        val id = UUID.randomUUID().toString()
        if (!settings.edit().putString(PREF_CHAMY_DRIVER_ID, id).commit()) {
            error("Could not persist the anonymous Chamy driver ID")
        }
        return id
    }

    private fun deleteTelemetryExport(location: String?) {
        if (location == null) {
            Log.w(TAG, "Cannot discard Chamy export because its destination is unknown")
            return
        }
        try {
            val uri = Uri.parse(location)
            val deleted = if (uri.scheme == "content") {
                DocumentsContract.deleteDocument(contentResolver, uri)
            } else {
                File(location).delete()
            }
            if (!deleted) Log.e(TAG, "Could not discard disabled Chamy export: $location")
        } catch (error: Exception) {
            Log.e(TAG, "Could not discard disabled Chamy export: $location", error)
        }
    }

    



    private fun maybeUpdateUiState() {
        val now = SystemClock.uptimeMillis()
        val previous = lastUiStateMs.get()
        if (now - previous < UI_STATE_INTERVAL_MS ||
            !lastUiStateMs.compareAndSet(previous, now)
        ) return

        val speed = pendingSpeed
        val revs = pendingRpm
        val gearValue = pendingGear
        val telemetryRevision = uiTelemetryRevision
        val gearText = when {
            gearValue < 0 -> "R"
            gearValue == 0 -> "N"
            else -> gearValue.toString()
        }
        val ping = freshNetworkLatencyMs() ?: -1
        if (speed == lastPostedUiSpeed &&
            revs == lastPostedUiRpm &&
            gearText == lastPostedUiGear &&
            ping == lastPostedUiPing &&
            telemetryRevision == lastPostedUiTelemetryRevision
        ) return
        lastPostedUiSpeed = speed
        lastPostedUiRpm = revs
        lastPostedUiGear = gearText
        lastPostedUiPing = ping
        lastPostedUiTelemetryRevision = telemetryRevision
        if (!uiStatePostPending.compareAndSet(false, true)) return
        mainHandler.post {
            MadPlusState.speedKmh = speed
            MadPlusState.rpm = revs
            MadPlusState.gear = gearText
            MadPlusState.pingMs = ping
            MadPlusState.hasTelemetry = true
            MadPlusState.actorId = uiActorId
            MadPlusState.gameClock = uiGameClock
            MadPlusState.positionX = uiPositionX
            MadPlusState.positionY = uiPositionY
            MadPlusState.positionZ = uiPositionZ
            MadPlusState.rotationX = uiRotationX
            MadPlusState.rotationY = uiRotationY
            MadPlusState.rotationZ = uiRotationZ
            MadPlusState.rotationW = uiRotationW
            MadPlusState.velocityX = uiVelocityX
            MadPlusState.velocityY = uiVelocityY
            MadPlusState.velocityZ = uiVelocityZ
            MadPlusState.angularVelocityX = uiAngularVelocityX
            MadPlusState.angularVelocityY = uiAngularVelocityY
            MadPlusState.angularVelocityZ = uiAngularVelocityZ
            MadPlusState.vectorSpeedKmh = uiVectorSpeedKmh
            MadPlusState.brakeInput = uiBrake
            MadPlusState.clutchInput = uiClutch
            MadPlusState.throttleInput = uiThrottle
            MadPlusState.fuel = uiFuel
            MadPlusState.handbrakeInput = uiHandbrake
            MadPlusState.steeringInput = uiSteering
            MadPlusState.direction = uiDirection
            MadPlusState.engineRunning = uiEngineRunning
            MadPlusState.changingGear = uiChangingGear
            if (LiveRaceBoard.watching) LiveRaceBoard.timing = timingSnapshot()
            uiStatePostPending.set(false)
        }
    }

    private fun vectorSpeedKmh(x: Float?, y: Float?, z: Float?): Float? {
        if (x == null || y == null || z == null) return null
        val magnitude = sqrt(
            x.toDouble() * x.toDouble() +
                y.toDouble() * y.toDouble() +
                z.toDouble() * z.toDouble(),
        )
        return (magnitude * 3.6).toFloat().takeIf { it.isFinite() }
    }

    private fun isTelemetryCandidate(
        srcPort: Int,
        dstPort: Int,
        payloadLength: Int,
        localOutbound: Boolean,
    ): Boolean {
        if (TelemetryParser.isMadcarPort(srcPort) || TelemetryParser.isMadcarPort(dstPort)
        ) return true
        return localOutbound && payloadLength >= 159
    }

    private fun maybeBroadcastLive(t: TelemetryParser.Telemetry) {
        if (!shouldBroadcastLive()) return
        broadcastLive(t)
    }

    private fun shouldBroadcastLive(): Boolean {
        val now = SystemClock.uptimeMillis()
        val previous = lastLiveBroadcastMs.get()
        return now - previous >= LIVE_BROADCAST_INTERVAL_MS &&
            lastLiveBroadcastMs.compareAndSet(previous, now)
    }

    private fun broadcastLive(t: TelemetryParser.Telemetry) {

        sendBroadcast(
            Intent(TELEMETRY_BROADCAST)
                .setPackage(packageName)
                .putExtra("json", t.toJson(freshNetworkLatencyMs()))
        )
    }

    private fun onNetworkLatencySample(latencyMs: Int) {
        networkLatencyMs = latencyMs
        networkLatencyUpdatedMs = SystemClock.elapsedRealtime()
    }

    private fun freshNetworkLatencyMs(): Int? {
        val latency = networkLatencyMs
        if (latency < 0) return null
        return if (SystemClock.elapsedRealtime() - networkLatencyUpdatedMs <= NETWORK_LATENCY_STALE_MS) {
            latency
        } else {
            null
        }
    }

    private fun hudEnabled(): Boolean = hudEnabledState

    private fun radarEnabled(): Boolean = radarEnabledState

    private fun proximityEnabled(): Boolean = proximityEnabledState

    private fun lapTimerEnabled(): Boolean = lapTimerEnabledState

    private fun deltaEnabled(): Boolean = deltaEnabledState

    private fun pedalTraceEnabled(): Boolean = pedalTraceEnabledState

    private fun leaderboardEnabled(): Boolean = FEATURE_HUD_LEADERBOARD && leaderboardEnabledState

    private fun startLightsEnabled(): Boolean = startLightsEnabledState

    private fun refreshFeatureSettings() {
        hudEnabledState = settings.getBoolean(PREF_HUD_ENABLED, true)
        radarEnabledState = settings.getBoolean(PREF_RADAR_ENABLED, true)
        proximityEnabledState = settings.getBoolean(PREF_PROXIMITY_ENABLED, false)
        lapTimerEnabledState = settings.getBoolean(PREF_LAP_TIMER_ENABLED, true)
        deltaEnabledState = settings.getBoolean(PREF_DELTA_ENABLED, false)
        pedalTraceEnabledState = settings.getBoolean(PREF_PEDAL_TRACE_ENABLED, false)
        hazardEnabledState = settings.getBoolean(PREF_HAZARD_ENABLED, true)
        startLightsEnabledState = settings.getBoolean(PREF_START_LIGHTS_ENABLED, true)
        leaderboardEnabledState = settings.getBoolean(PREF_LEADERBOARD_ENABLED, false)
    }

    private fun showOverlay(editMode: Boolean) {
        if (!Settings.canDrawOverlays(this)) {
            MadPlusState.hudPermissionMissing = true
            return
        }
        val hudId = effectiveHudId(
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE).getString(PREF_HUD_ID, HUD_CMRT),
        )
        val customStamp = if (hudId == HUD_CUSTOM) {
            com.olzhasstik.madplus.customhud.CustomHudStore.activeStamp(this)
        } else null
        if (overlayView != null &&
            (shownHudId != hudId || (hudId == HUD_CUSTOM && shownCustomStamp != customStamp))
        ) hideOverlay()
        if (overlayView != null) {
            setHudEditing(editMode)
            hudWindow?.refresh()
            return
        }
        overlayEditMode = editMode
        shownHudId = hudId
        when (hudId) {
            HUD_FH4 -> showFh4Overlay()
            HUD_F1_2019 -> showF1Overlay()
            HUD_F1_2004 -> showF1_2004Overlay()
            HUD_F1_2015_17 -> showF12015Overlay()
            HUD_F1_2020 -> showF12020Overlay()
            HUD_F1_26 -> showF126Overlay()
            HUD_WEC_2016 -> showWec2016Overlay()
            HUD_CUSTOM -> showCustomOverlay()
            else -> showCmrtOverlay()
        }
    }

    private fun setHudEditing(editMode: Boolean) {
        hudWindow?.setEditing(editMode)
        overlayEditMode = editMode && hudWindow != null
        MadPlusState.hudEditing = overlayEditMode
    }

    private fun setHazardEditing(editMode: Boolean) {
        hazardWindow?.setEditing(editMode)
        MadPlusState.hazardEditing = editMode && hazardWindow != null
    }

    private fun setStartLightsEditing(editMode: Boolean) {
        startLightsWindow?.setEditing(editMode)
        MadPlusState.startLightsEditing = editMode && startLightsWindow != null
    }

    private fun leaveStartLightsEditor() {
        if (!running) {
            hideStartLightsHud()
            return
        }
        setStartLightsEditing(false)
        if (activeStartLightsCue == null) hideStartLightsHud()
    }

    private fun showRadar(editMode: Boolean) {
        if (!Settings.canDrawOverlays(this)) {
            MadPlusState.hudPermissionMissing = true
            return
        }
        radarOnlyNearby = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .getBoolean(PREF_RADAR_ONLY_NEARBY, false)
        if (radarWindow != null) {
            setRadarEditing(editMode)
            radarWindow?.refresh()
            return
        }
        try {
            clearIdleRadarTracking()
            val size = RadarView.DESIGN_SIZE
            val root = FrameLayout(this).apply {
                clipChildren = false
                clipToPadding = false
                isFocusable = false
            }
            val content = FrameLayout(this).apply {
                clipChildren = false
                clipToPadding = false
            }
            val view = RadarView(this)
            content.addView(view, FrameLayout.LayoutParams(size, size))
            root.addView(content, FrameLayout.LayoutParams(size, size))
            val window = OverlayWindow(this, root, content, size, size, 1f,
                OverlayWindow.Keys(PREF_RADAR_X, PREF_RADAR_Y, PREF_RADAR_SCALE, PREF_RADAR_OPACITY),
                editMode, defaultX = 0.78f, defaultY = 0.10f)
            window.show()
            radarWindow = window
            radarView = view
            MadPlusState.radarVisible = true
            MadPlusState.radarEditing = editMode
            MadPlusState.hudPermissionMissing = false
            mainHandler.removeCallbacks(radarUiTicker)
            mainHandler.post(radarUiTicker)
        } catch (e: Exception) {
            hideRadar()
            Log.e(TAG, "Radar overlay could not be shown", e)
            MadPlusState.hudPermissionMissing = true
        }
    }

    private fun setRadarEditing(editMode: Boolean) {
        radarWindow?.setEditing(editMode)
        MadPlusState.radarEditing = editMode && radarWindow != null
    }

    private fun hideRadar() {
        radarWindow?.close()
        radarWindow = null
        radarView = null
        MadPlusState.radarVisible = false
        MadPlusState.radarEditing = false
        if (proximityWindow == null) mainHandler.removeCallbacks(radarUiTicker)
    }

    private fun showProximity(editMode: Boolean) {
        if (!Settings.canDrawOverlays(this)) {
            MadPlusState.hudPermissionMissing = true
            return
        }
        if (proximityWindow != null) {
            setProximityEditing(editMode)
            proximityWindow?.refresh()
            return
        }
        try {
            clearIdleRadarTracking()
            val width = ProximityArrowsView.DESIGN_WIDTH
            val height = ProximityArrowsView.DESIGN_HEIGHT
            val root = FrameLayout(this).apply {
                clipChildren = false
                clipToPadding = false
                isFocusable = false
            }
            val content = FrameLayout(this).apply {
                clipChildren = false
                clipToPadding = false
            }
            val view = ProximityArrowsView(this)
            content.addView(view, FrameLayout.LayoutParams(width, height))
            root.addView(content, FrameLayout.LayoutParams(width, height))
            val window = OverlayWindow(
                this,
                root,
                content,
                width,
                height,
                1f,
                OverlayWindow.Keys(
                    PREF_PROXIMITY_X,
                    PREF_PROXIMITY_Y,
                    PREF_PROXIMITY_SCALE,
                    PREF_PROXIMITY_OPACITY,
                ),
                editMode,
                defaultY = 0.59f,
                defaultOpacity = 1f,
            )
            window.show()
            proximityWindow = window
            proximityView = view
            MadPlusState.proximityEditing = editMode
            MadPlusState.hudPermissionMissing = false
            mainHandler.removeCallbacks(radarUiTicker)
            mainHandler.post(radarUiTicker)
        } catch (error: Exception) {
            hideProximity()
            Log.e(TAG, "Proximity arrows could not be shown", error)
            MadPlusState.hudPermissionMissing = true
        }
    }

    private fun setProximityEditing(editMode: Boolean) {
        proximityWindow?.setEditing(editMode)
        MadPlusState.proximityEditing = editMode && proximityWindow != null
    }

    private fun hideProximity() {
        proximityWindow?.close()
        proximityWindow = null
        proximityView = null
        MadPlusState.proximityEditing = false
        if (radarWindow == null) mainHandler.removeCallbacks(radarUiTicker)
    }

    private fun clearIdleRadarTracking() {
        if (radarWindow != null || proximityWindow != null) return
        radarTelemetryRing.drain(radarTelemetryConsumer)
        radarTracker.clear()
    }

    private fun showLapTimer(editMode: Boolean) {
        if (!Settings.canDrawOverlays(this)) {
            MadPlusState.hudPermissionMissing = true
            return
        }
        val customLayout = if (FEATURE_HUD_CUSTOM) CustomHudStore.loadActive(this, HudCategory.LAP_TIMER) else null
        val customStamp = if (customLayout != null) {
            CustomHudStore.activeStamp(this, HudCategory.LAP_TIMER)
        } else null
        if (lapTimerWindow != null && lapTimerCustomStamp != customStamp) hideLapTimer()
        if (lapTimerWindow != null) {
            setLapTimerEditing(editMode)
            lapTimerWindow?.refresh()
            return
        }
        try {
            val width = customLayout?.canvasW?.roundToInt() ?: LapTimerView.DESIGN_WIDTH
            val height = customLayout?.canvasH?.roundToInt() ?: LapTimerView.DESIGN_HEIGHT
            val root = FrameLayout(this).apply { isFocusable = false }
            val content = FrameLayout(this)
            val view = if (customLayout == null) LapTimerView(this) else null
            val customView = customLayout?.let { CustomHudView(this, it) }
            content.addView(view ?: customView!!, FrameLayout.LayoutParams(width, height))
            root.addView(content, FrameLayout.LayoutParams(width, height))
            val window = OverlayWindow(this, root, content, width, height, 1f,
                OverlayWindow.Keys(PREF_LAP_TIMER_X, PREF_LAP_TIMER_Y, PREF_LAP_TIMER_SCALE, PREF_LAP_TIMER_OPACITY),
                editMode, defaultX = 0.04f, defaultY = 0.08f)
            window.show()
            lapTimerWindow = window
            lapTimerView = view
            lapTimerCustomView = customView
            lapTimerCustomStamp = customStamp
            MadPlusState.lapTimerVisible = true
            MadPlusState.lapTimerEditing = editMode
            MadPlusState.hudPermissionMissing = false
            mainHandler.removeCallbacks(lapTimerUiTicker)
            mainHandler.post(lapTimerUiTicker)
            mainHandler.removeCallbacks(customOverlayTicker)
            mainHandler.post(customOverlayTicker)
        } catch (e: Exception) {
            hideLapTimer()
            Log.e(TAG, "Lap timer overlay could not be shown", e)
            MadPlusState.hudPermissionMissing = true
        }
    }

    private fun showDelta(editMode: Boolean) {
        if (!Settings.canDrawOverlays(this)) {
            MadPlusState.hudPermissionMissing = true
            return
        }
        val customLayout = if (FEATURE_HUD_CUSTOM) CustomHudStore.loadActive(this, HudCategory.DELTA) else null
        val customStamp = if (customLayout != null) {
            CustomHudStore.activeStamp(this, HudCategory.DELTA)
        } else null
        if (deltaWindow != null && deltaCustomStamp != customStamp) hideDelta()
        if (deltaWindow != null) {
            setDeltaEditing(editMode)
            deltaWindow?.refresh()
            return
        }
        try {
            val width = customLayout?.canvasW?.roundToInt() ?: CmrtDeltaView.DESIGN_WIDTH
            val height = customLayout?.canvasH?.roundToInt() ?: CmrtDeltaView.DESIGN_HEIGHT
            val root = FrameLayout(this).apply { isFocusable = false }
            val content = FrameLayout(this)
            val view = if (customLayout == null) CmrtDeltaView(this) else null
            val customView = customLayout?.let { CustomHudView(this, it) }
            content.addView(view ?: customView!!, FrameLayout.LayoutParams(width, height))
            root.addView(content, FrameLayout.LayoutParams(width, height))
            val window = OverlayWindow(
                this, root, content, width, height, 1f,
                OverlayWindow.Keys(PREF_DELTA_X, PREF_DELTA_Y, PREF_DELTA_SCALE, PREF_DELTA_OPACITY),
                editMode, defaultX = 0.40f, defaultY = 0.08f,
                minScale = 0.25f,
            )
            window.show()
            deltaWindow = window
            deltaView = view
            deltaCustomView = customView
            deltaCustomStamp = customStamp
            MadPlusState.deltaVisible = true
            MadPlusState.deltaEditing = editMode
            mainHandler.removeCallbacks(deltaUiTicker)
            mainHandler.post(deltaUiTicker)
            mainHandler.removeCallbacks(customOverlayTicker)
            mainHandler.post(customOverlayTicker)
        } catch (e: Exception) {
            hideDelta()
            Log.e(TAG, "CMRT delta overlay could not be shown", e)
            MadPlusState.hudPermissionMissing = true
        }
    }

    private fun setDeltaEditing(editMode: Boolean) {
        deltaWindow?.setEditing(editMode)
        MadPlusState.deltaEditing = editMode && deltaWindow != null
    }

    private fun hideDelta() {
        mainHandler.removeCallbacks(deltaUiTicker)
        deltaWindow?.close()
        deltaWindow = null
        deltaView = null
        deltaCustomView = null
        deltaCustomStamp = null
        MadPlusState.deltaVisible = false
        MadPlusState.deltaEditing = false
    }

    private fun showPedalTrace(editMode: Boolean) {
        if (!Settings.canDrawOverlays(this)) {
            MadPlusState.hudPermissionMissing = true
            return
        }
        if (pedalTraceWindow != null) {
            setPedalTraceEditing(editMode)
            pedalTraceWindow?.refresh()
            return
        }
        try {
            val width = PedalTraceHudView.DESIGN_WIDTH
            val height = PedalTraceHudView.DESIGN_HEIGHT
            val root = FrameLayout(this).apply { isFocusable = false }
            val content = FrameLayout(this)
            val view = PedalTraceHudView(this)
            content.addView(view, FrameLayout.LayoutParams(width, height))
            root.addView(content, FrameLayout.LayoutParams(width, height))
            val window = OverlayWindow(
                this,
                root,
                content,
                width,
                height,
                1f,
                OverlayWindow.Keys(
                    PREF_PEDAL_TRACE_X,
                    PREF_PEDAL_TRACE_Y,
                    PREF_PEDAL_TRACE_SCALE,
                    PREF_PEDAL_TRACE_OPACITY,
                ),
                editMode,
                defaultX = 0.30f,
                defaultY = 0.76f,
                defaultOpacity = 0.9f,
            )
            window.show()
            pedalTraceWindow = window
            pedalTraceView = view
            pedalTraceLookupKey = null
            pedalTraceDelayedRefreshLapCount = -1
            pedalTraceBestTrace = null
            pedalTraceWorldRecordMs = null
            MadPlusState.pedalTraceVisible = true
            MadPlusState.pedalTraceEditing = editMode
            MadPlusState.hudPermissionMissing = false
            mainHandler.removeCallbacks(pedalTraceUiTicker)
            mainHandler.post(pedalTraceUiTicker)
        } catch (error: Exception) {
            hidePedalTrace()
            Log.e(TAG, "Pedal trace overlay could not be shown", error)
            MadPlusState.hudPermissionMissing = true
        }
    }

    private fun setPedalTraceEditing(editMode: Boolean) {
        pedalTraceWindow?.setEditing(editMode)
        MadPlusState.pedalTraceEditing = editMode && pedalTraceWindow != null
    }

    private fun hidePedalTrace() {
        mainHandler.removeCallbacks(pedalTraceUiTicker)
        pedalTraceWindow?.close()
        pedalTraceWindow = null
        pedalTraceView = null
        pedalTraceLookupKey = null
        pedalTraceDelayedRefreshLapCount = -1
        pedalTraceBestTrace = null
        pedalTraceWorldRecordMs = null
        MadPlusState.pedalTraceVisible = false
        MadPlusState.pedalTraceEditing = false
    }

    private fun requestBestPedalTrace(
        trackId: String?,
        carClass: com.olzhasstik.madplus.hub.data.CarCatalog.CarClass?,
        lapCount: Int,
    ) {
        val key = "${trackId.orEmpty()}|${carClass?.name ?: "unknown"}|$lapCount"
        if (key == pedalTraceLookupKey) return
        pedalTraceLookupKey = key
        pedalTraceBestTrace = null
        pedalTraceWorldRecordMs = null
        if (lapCount > 0 && lapCount > pedalTraceDelayedRefreshLapCount) {
            pedalTraceDelayedRefreshLapCount = lapCount
            mainHandler.postDelayed({
                if (pedalTraceView != null && pedalTraceLookupKey == key &&
                    lapTracker.currentTrackId == trackId &&
                    lapTracker.completedLapCount == lapCount
                ) {
                    pedalTraceLookupKey = null
                    requestBestPedalTrace(trackId, carClass, lapCount)
                }
            }, 2_500L)
        }
        if (trackId == null || carClass == null) return
        try {
            pedalTraceLookupExecutor.execute {
                try {
                    val records = com.olzhasstik.madplus.leagues.WorldRecords.cached()
                        ?: kotlinx.coroutines.runBlocking {
                            com.olzhasstik.madplus.leagues.WorldRecords.load(applicationContext)
                        }
                    val recordMs = records[trackId]
                        ?.firstOrNull { it.carClass == carClass }
                        ?.let(::worldRecordTimeMs)
                    val best = recordMs?.let { minimumLapTimeMs ->
                        kotlinx.coroutines.runBlocking {
                            com.olzhasstik.madplus.hub.data.LapTraceSharing.bestBenchmark(
                                applicationContext,
                                trackId,
                                carClass,
                                minimumLapTimeMs,
                            )
                        }?.takeIf { benchmark ->
                            benchmark.lapTimeMs >= minimumLapTimeMs &&
                                benchmark.trace.trackId == trackId &&
                                com.olzhasstik.madplus.hub.data.CarCatalog.find(
                                    benchmark.trace.carId,
                                )?.carClass == carClass
                        }?.trace
                    }
                    mainHandler.post {
                        if (pedalTraceLookupKey == key) {
                            pedalTraceWorldRecordMs = recordMs
                            pedalTraceBestTrace = best
                        }
                    }
                } catch (error: Exception) {
                    Log.w(TAG, "Unable to load the community pedal trace benchmark", error)
                }
            }
        } catch (error: java.util.concurrent.RejectedExecutionException) {
            Log.w(TAG, "Unable to queue class-matched pedal trace lookup", error)
        }
    }

    private fun worldRecordTimeMs(
        record: com.olzhasstik.madplus.leagues.ClassRecord,
    ): Long? {
        record.timeMs.takeIf { it > 0L }?.let { return it }
        val parts = record.time.split(':')
        if (parts.size !in 1..2) return null
        val minutes = if (parts.size == 2) parts[0].toLongOrNull() ?: return null else 0L
        val secondsPart = parts.last()
        val seconds = secondsPart.substringBefore('.').toLongOrNull() ?: return null
        val fraction = secondsPart.substringAfter('.', "")
        if (fraction.any { !it.isDigit() }) return null
        val milliseconds = fraction.take(3)
            .padEnd(3, '0')
            .toLongOrNull() ?: 0L
        if (minutes < 0L || seconds < 0L || (parts.size == 2 && seconds > 59L)) return null
        return (minutes * 60L + seconds) * 1_000L + milliseconds
    }

    private fun showLeaderboard(editMode: Boolean) {
        if (!FEATURE_HUD_LEADERBOARD) return
        if (!Settings.canDrawOverlays(this)) {
            MadPlusState.hudPermissionMissing = true
            return
        }
        if (leaderboardWindow != null) {
            leaderboardWindow?.setEditing(editMode)
            leaderboardWindow?.refresh()
            return
        }
        try {
            val width = LeaderboardView.DESIGN_WIDTH
            val height = LeaderboardView.DESIGN_HEIGHT
            val root = FrameLayout(this).apply { isFocusable = false }
            val content = FrameLayout(this)
            val view = LeaderboardView(this)
            content.addView(view, FrameLayout.LayoutParams(width, height))
            root.addView(content, FrameLayout.LayoutParams(width, height))
            val window = OverlayWindow(
                this, root, content, width, height, 1f,
                OverlayWindow.Keys(
                    PREF_LEADERBOARD_X, PREF_LEADERBOARD_Y,
                    PREF_LEADERBOARD_SCALE, PREF_LEADERBOARD_OPACITY,
                ),
                editMode, defaultX = 0.04f, defaultY = 0.08f,
            )
            window.show()
            leaderboardWindow = window
            leaderboardView = view
            MadPlusState.leaderboardVisible = true
            MadPlusState.leaderboardEditing = editMode
            mainHandler.removeCallbacks(leaderboardUiTicker)
            mainHandler.post(leaderboardUiTicker)
        } catch (e: Exception) {
            hideLeaderboard()
            raceGapTracker.reset()
            Log.e(TAG, "Leaderboard overlay could not be shown", e)
            MadPlusState.hudPermissionMissing = true
        }
    }

    private fun setLeaderboardEditing(editMode: Boolean) {
        leaderboardWindow?.setEditing(editMode)
        MadPlusState.leaderboardEditing = editMode && leaderboardWindow != null
    }

    private fun hideLeaderboard() {
        mainHandler.removeCallbacks(leaderboardUiTicker)
        leaderboardWindow?.close()
        leaderboardWindow = null
        leaderboardView = null
        MadPlusState.leaderboardVisible = false
        MadPlusState.leaderboardEditing = false
        MadPlusState.leaderboardDebug = null
        leaderboardDebugMs = 0L
        synchronized(classificationCache) { classificationCache.clear() }
        classification = emptyList()
        localPlayerId = null
    }

    private fun setLapTimerEditing(editMode: Boolean) {
        lapTimerWindow?.setEditing(editMode)
        MadPlusState.lapTimerEditing = editMode && lapTimerWindow != null
    }

    private fun hideLapTimer() {
        mainHandler.removeCallbacks(lapTimerUiTicker)
        lapTimerWindow?.close()
        lapTimerWindow = null
        lapTimerView = null
        lapTimerCustomView = null
        lapTimerCustomStamp = null
        MadPlusState.lapTimerVisible = false
        MadPlusState.lapTimerEditing = false
    }

    private fun syncOverlays() {
        if (!Settings.canDrawOverlays(this)) {
            hideOverlay()
            hideRadar()
            hideProximity()
            hideLapTimer()
            hideDelta()
            hidePedalTrace()
            hideLeaderboard()
            hideHazardHud()
            hideStartLightsHud()
            MadPlusState.hudPermissionMissing = running &&
                (hudEnabled() || radarEnabled() || proximityEnabled() || lapTimerEnabled() || deltaEnabled() ||
                    pedalTraceEnabled() ||
                    leaderboardEnabled() || hazardEnabled() || startLightsEnabled())
            return
        }
        MadPlusState.hudPermissionMissing = false
        if (!hudEnabled()) hideOverlay()
        else if (running || overlayView != null) showOverlay(overlayEditMode)
        if (!radarEnabled()) hideRadar()
        else if (running || radarWindow != null) showRadar(radarWindow?.editing == true)
        if (!proximityEnabled()) hideProximity()
        else if (running || proximityWindow != null) {
            showProximity(proximityWindow?.editing == true)
        }
        if (!lapTimerEnabled()) hideLapTimer()
        else if (running || lapTimerWindow != null) showLapTimer(lapTimerWindow?.editing == true)
        if (!deltaEnabled()) hideDelta()
        else if (running) showDelta(editMode = false)
        if (!pedalTraceEnabled()) hidePedalTrace()
        else if (running) showPedalTrace(editMode = false)
        if (!leaderboardEnabled()) hideLeaderboard()
        else if (running || leaderboardWindow != null) showLeaderboard(leaderboardWindow?.editing == true)
        remoteHazardState = FlagStateBus.current()
        if (!hazardEnabled()) {
            mainHandler.removeCallbacks(localChatHideRunnable)
            localChatHazardState = FlagState.NONE
            localChatHazardAsset = FlagHudAsset.NONE
            hideHazardHud()
        } else {
            renderHazardHud()
        }
        if (!startLightsEnabled()) {
            activeStartLightsCue = null
            hideStartLightsHud()
        } else {
            val activeCue = activeStartLightsCue
            if (activeCue != null) {
                showStartLightsHud(activeCue, editMode = null)
            } else if (startLightsWindow != null && startLightsWindow?.editing != true) {
                hideStartLightsHud()
            }
        }
    }

    
    fun finishOverlayEditing() {
        setHudEditing(false)
        setRadarEditing(false)
        setProximityEditing(false)
        setLapTimerEditing(false)
        setDeltaEditing(false)
        setPedalTraceEditing(false)
        setLeaderboardEditing(false)
        setHazardEditing(false)
        setStartLightsEditing(false)
        if (running) syncOverlays() else {
            hideOverlay()
            hideRadar()
            hideProximity()
            hideLapTimer()
            hideDelta()
            hidePedalTrace()
            hideLeaderboard()
            hideHazardHud()
            activeStartLightsCue = null
            hideStartLightsHud()
        }
        stopIfIdle()
    }

    private fun stopIfIdle() {
        if (!running && overlayView == null && radarWindow == null && proximityWindow == null &&
            lapTimerWindow == null &&
            deltaWindow == null && pedalTraceWindow == null && leaderboardWindow == null &&
            hazardWindow == null && startLightsWindow == null && telemetryRecorder == null
        ) stopSelf()
    }

    fun requestOverlayRefresh() {
        if (!overlayRefreshPending.compareAndSet(false, true)) return
        mainHandler.post {
            overlayRefreshPending.set(false)
            syncOverlays()
        }
    }

    





    fun requestOverlayAppearanceRefresh() {
        if (!overlayAppearanceRefreshPending.compareAndSet(false, true)) return
        mainHandler.post {
            overlayAppearanceRefreshPending.set(false)
            hudWindow?.refresh()
            radarWindow?.refresh()
            proximityWindow?.refresh()
            lapTimerWindow?.refresh()
            deltaWindow?.refresh()
            pedalTraceWindow?.refresh()
            hazardWindow?.refresh()
            startLightsWindow?.refresh()
            leaderboardWindow?.refresh()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        mainHandler.post {
            hudWindow?.onConfigurationChanged()
            radarWindow?.onConfigurationChanged()
            proximityWindow?.onConfigurationChanged()
            lapTimerWindow?.onConfigurationChanged()
            deltaWindow?.onConfigurationChanged()
            pedalTraceWindow?.onConfigurationChanged()
            leaderboardWindow?.onConfigurationChanged()
            hazardWindow?.onConfigurationChanged()
            startLightsWindow?.onConfigurationChanged()
        }
    }

    private fun showCmrtOverlay() {
        try {
            val root = FrameLayout(this).apply {
                setBackgroundColor(Color.TRANSPARENT)
                clipChildren = false
                clipToPadding = false
                isFocusable = false
            }
            val content = FrameLayout(this).apply {
                clipChildren = false
                clipToPadding = false
            }
            val hud = CmrtHudView(this)
            content.addView(
                hud,
                FrameLayout.LayoutParams(CmrtHudView.DESIGN_WIDTH, CmrtHudView.DESIGN_HEIGHT),
            )
            root.addView(
                content,
                FrameLayout.LayoutParams(CmrtHudView.DESIGN_WIDTH, CmrtHudView.DESIGN_HEIGHT),
            )
            cmrtHudView = hud
            attachOverlay(
                root,
                content,
                CmrtHudView.DESIGN_WIDTH,
                CmrtHudView.DESIGN_HEIGHT,
                baseScale = 1.62f,
            )
            Log.i(TAG, "HUD overlay shown (edit=$overlayEditMode)")
        } catch (e: Exception) {
            Log.e(TAG, "CMRT HUD overlay could not be shown", e)
            clearOverlayRefs()
            MadPlusState.hudPermissionMissing = true
        }
    }

    private fun showF1Overlay() {
        try {
            val root = FrameLayout(this).apply {
                setBackgroundColor(Color.TRANSPARENT)
                clipChildren = false
                clipToPadding = false
                isFocusable = false
            }

            val content = FrameLayout(this).apply {
                clipChildren = false
                clipToPadding = false
            }
            root.addView(content, FrameLayout.LayoutParams(346, 346))
            val hud = F1HudView(this)
            content.addView(hud, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ))
            f1HudView = hud
            attachOverlay(root, content, 346, 346, baseScale = 1f)
            Log.i(TAG, "F1 2019 HUD overlay shown (edit=$overlayEditMode)")
        } catch (e: Exception) {
            Log.e(TAG, "F1 2019 HUD overlay could not be shown: ${e.message}")
            clearOverlayRefs()
            MadPlusState.hudPermissionMissing = true
        }
    }

    private fun showF1_2004Overlay() {
        try {
            val root = FrameLayout(this).apply {
                setBackgroundColor(Color.TRANSPARENT)
                clipChildren = false
                clipToPadding = false
                isFocusable = false
            }
            val content = FrameLayout(this).apply {
                clipChildren = false
                clipToPadding = false
            }
            root.addView(content, FrameLayout.LayoutParams(350, 500))
            val hud = F1Hud2004View(this)
            content.addView(hud, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ))
            f1Hud2004View = hud
            attachOverlay(root, content, 350, 500, baseScale = 1f)
            Log.i(TAG, "F1 2004 HUD overlay shown (edit=$overlayEditMode)")
        } catch (e: Exception) {
            Log.e(TAG, "F1 2004 HUD overlay could not be shown: ${e.message}")
            clearOverlayRefs()
            MadPlusState.hudPermissionMissing = true
        }
    }

    private fun showFh4Overlay() {
        try {
            val designSize = 512

            val root = FrameLayout(this).apply {
                setBackgroundColor(Color.TRANSPARENT)
                clipChildren = false
                clipToPadding = false
                isFocusable = false
            }

            val content = FrameLayout(this).apply {
                clipChildren = false
                clipToPadding = false
            }
            root.addView(content, FrameLayout.LayoutParams(designSize, designSize))

            val hud = Fh4HudView(this)
            content.addView(
                hud,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            fh4HudView = hud

            attachOverlay(root, content, designSize, designSize, baseScale = 1f)
            Log.i(TAG, "FH4 HUD overlay shown (edit=$overlayEditMode)")
        } catch (e: Exception) {
            Log.e(TAG, "FH4 HUD overlay gosterilemedi: ${e.message}")
            clearOverlayRefs()
            MadPlusState.hudPermissionMissing = true
        }
    }

    private fun showWec2016Overlay() {
        try {
            val root = FrameLayout(this).apply {
                setBackgroundColor(Color.TRANSPARENT)
                clipChildren = false
                clipToPadding = false
                isFocusable = false
            }
            val content = FrameLayout(this).apply {
                clipChildren = false
                clipToPadding = false
            }
            root.addView(
                content,
                FrameLayout.LayoutParams(
                    Wec2016HudView.DESIGN_WIDTH,
                    Wec2016HudView.DESIGN_HEIGHT,
                ),
            )
            val hud = Wec2016HudView(this)
            content.addView(
                hud,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            wec2016HudView = hud
            attachOverlay(
                root,
                content,
                Wec2016HudView.DESIGN_WIDTH,
                Wec2016HudView.DESIGN_HEIGHT,
                baseScale = 1f,
            )
            Log.i(TAG, "WEC 2016 HUD overlay shown (edit=$overlayEditMode)")
        } catch (error: Exception) {
            Log.e(TAG, "WEC 2016 HUD overlay could not be shown: ${error.message}", error)
            clearOverlayRefs()
            MadPlusState.hudPermissionMissing = true
        }
    }

    private fun showCustomOverlay() {
        val layout = com.olzhasstik.madplus.customhud.CustomHudStore.loadActive(this)
        if (layout == null) {
            showCmrtOverlay()
            return
        }
        try {
            val width = layout.canvasW.roundToInt()
            val height = layout.canvasH.roundToInt()
            val root = FrameLayout(this).apply {
                setBackgroundColor(Color.TRANSPARENT)
                clipChildren = false
                clipToPadding = false
                isFocusable = false
            }
            val content = FrameLayout(this).apply {
                clipChildren = false
                clipToPadding = false
            }
            root.addView(content, FrameLayout.LayoutParams(width, height))
            val hud = com.olzhasstik.madplus.customhud.CustomHudView(this, layout)
            content.addView(
                hud,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            customHudView = hud
            shownCustomStamp = com.olzhasstik.madplus.customhud.CustomHudStore.activeStamp(this)
            attachOverlay(root, content, width, height, baseScale = 1f)
            Log.i(TAG, "Custom HUD overlay shown (edit=$overlayEditMode)")
        } catch (error: Exception) {
            Log.e(TAG, "Custom HUD overlay could not be shown: ${error.message}", error)
            clearOverlayRefs()
            MadPlusState.hudPermissionMissing = true
        }
    }

    private fun showF12015Overlay() {
        try {
            val root = FrameLayout(this).apply {
                setBackgroundColor(Color.TRANSPARENT)
                clipChildren = false
                clipToPadding = false
                isFocusable = false
            }
            val content = FrameLayout(this).apply {
                clipChildren = false
                clipToPadding = false
            }
            root.addView(
                content,
                FrameLayout.LayoutParams(
                    F12015HudView.DESIGN_WIDTH,
                    F12015HudView.DESIGN_HEIGHT,
                ),
            )
            val hud = F12015HudView(this)
            content.addView(
                hud,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            f12015HudView = hud
            attachOverlay(
                root,
                content,
                F12015HudView.DESIGN_WIDTH,
                F12015HudView.DESIGN_HEIGHT,
                baseScale = 1f,
            )
            Log.i(TAG, "F1 2015-17 HUD overlay shown (edit=$overlayEditMode)")
        } catch (error: Exception) {
            Log.e(TAG, "F1 2015-17 HUD overlay could not be shown: ${error.message}", error)
            clearOverlayRefs()
            MadPlusState.hudPermissionMissing = true
        }
    }

    private fun showF12020Overlay() {
        try {
            val root = FrameLayout(this).apply {
                setBackgroundColor(Color.TRANSPARENT)
                clipChildren = false
                clipToPadding = false
                isFocusable = false
            }
            val content = FrameLayout(this).apply {
                clipChildren = false
                clipToPadding = false
            }
            root.addView(
                content,
                FrameLayout.LayoutParams(
                    F12020HudView.DESIGN_WIDTH,
                    F12020HudView.DESIGN_HEIGHT,
                ),
            )
            val hud = F12020HudView(this)
            content.addView(
                hud,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            f12020HudView = hud
            attachOverlay(
                root,
                content,
                F12020HudView.DESIGN_WIDTH,
                F12020HudView.DESIGN_HEIGHT,
                baseScale = 1f,
            )
            Log.i(TAG, "F1 2020 HUD overlay shown (edit=$overlayEditMode)")
        } catch (error: Exception) {
            Log.e(TAG, "F1 2020 HUD overlay could not be shown: ${error.message}", error)
            clearOverlayRefs()
            MadPlusState.hudPermissionMissing = true
        }
    }

    private fun showF126Overlay() {
        try {
            val root = FrameLayout(this).apply {
                setBackgroundColor(Color.TRANSPARENT)
                clipChildren = false
                clipToPadding = false
                isFocusable = false
            }
            val content = FrameLayout(this).apply {
                clipChildren = false
                clipToPadding = false
            }
            root.addView(
                content,
                FrameLayout.LayoutParams(
                    F126HudView.DESIGN_WIDTH,
                    F126HudView.DESIGN_HEIGHT,
                ),
            )
            val hud = F126HudView(this)
            content.addView(
                hud,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            f126HudView = hud
            attachOverlay(
                root,
                content,
                F126HudView.DESIGN_WIDTH,
                F126HudView.DESIGN_HEIGHT,
                baseScale = 1f,
            )
            Log.i(TAG, "F1 26 HUD overlay shown (edit=$overlayEditMode)")
        } catch (error: Exception) {
            Log.e(TAG, "F1 26 HUD overlay could not be shown: ${error.message}", error)
            clearOverlayRefs()
            MadPlusState.hudPermissionMissing = true
        }
    }

    private fun renderHazardHud() {
        if (!hazardEnabled()) {
            hideHazardHud()
            return
        }
        val localAsset = localChatHazardAsset
        val hasLocalAsset = localAsset != FlagHudAsset.NONE
        val state = if (hasLocalAsset) {
            localChatHazardState.takeUnless { it == FlagState.NONE }
        } else {
            remoteHazardState.takeUnless { it == FlagState.NONE }
        }
        val asset = if (hasLocalAsset) localAsset else state?.asset()
        if (asset == null || asset == FlagHudAsset.NONE) hideHazardHud()
        else if (Settings.canDrawOverlays(this)) showHazardHud(asset, state)
    }

    private fun showLocalChatHazard(asset: FlagHudAsset, state: FlagState?) {
        if (!hazardEnabled()) {
            localChatHazardState = FlagState.NONE
            localChatHazardAsset = FlagHudAsset.NONE
            hideHazardHud()
            return
        }
        localHazardGeneration++
        localChatHazardState = state ?: FlagState.NONE
        localChatHazardAsset = asset
        mainHandler.removeCallbacks(localChatHideRunnable)
        renderHazardHud()
        if (asset == FlagHudAsset.GREEN) {
            
            
            
            mainHandler.postDelayed(localChatHideRunnable, LOCAL_GREEN_HOLD_MS)
        }
    }

    private fun onChatRelay(data: ByteArray, offset: Int, length: Int) {
        val relay = ChatRelayParser.find(data, offset, length) ?: return
        val startLightsCue = relay.startLightsCue
        if (startLightsCue == null && !hazardEnabled()) return
        if (startLightsCue != null && !startLightsEnabled()) return
        val now = SystemClock.elapsedRealtime()
        if (relay == lastChatRelay && now - lastChatRelayAtMs < CHAT_RELAY_DEBOUNCE_MS) return
        lastChatRelay = relay
        lastChatRelayAtMs = now
        Log.i(TAG, "Realtime chat relay detected: ${relay.phrase}")
        val render = Runnable {
            if (!running) return@Runnable
            when {
                startLightsCue == StartLightsCue.GO -> {
                    activeStartLightsCue = null
                    hideStartLightsHud()
                }
                startLightsCue != null -> {
                    activeStartLightsCue = startLightsCue
                    showStartLightsHud(startLightsCue)
                }
                else -> showLocalChatHazard(relay.asset, relay.flagState)
            }
        }
        if (Looper.myLooper() === Looper.getMainLooper()) {
            render.run()
        } else {
            mainHandler.postAtFrontOfQueue(render)
        }
    }

    private fun showCustomHazardHud(
        state: FlagState,
        layout: com.olzhasstik.madplus.customhud.HudLayout,
        stamp: String?,
    ) {
        if (hazardWindow == null) {
            try {
                val width = layout.canvasW.roundToInt()
                val height = layout.canvasH.roundToInt()
                val root = FrameLayout(this).apply {
                    setBackgroundColor(Color.TRANSPARENT)
                    clipChildren = false
                    clipToPadding = false
                    isFocusable = false
                }
                val content = FrameLayout(this).apply {
                    clipChildren = false
                    clipToPadding = false
                }
                root.addView(content, FrameLayout.LayoutParams(width, height))
                val view = CustomHudView(this, layout)
                content.addView(
                    view,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    ),
                )
                hazardCustomView = view
                hazardCustomStamp = stamp
                hazardWindow = OverlayWindow(
                    this,
                    root,
                    content,
                    width,
                    height,
                    1f,
                    OverlayWindow.Keys(
                        PREF_HAZARD_X,
                        PREF_HAZARD_Y,
                        PREF_HAZARD_SCALE,
                        PREF_HAZARD_OPACITY,
                    ),
                    editMode = false,
                    defaultX = null,
                    defaultY = 0.04f,
                ).also { it.show() }
            } catch (error: Exception) {
                Log.e(TAG, "Custom flag overlay could not be shown: ${error.message}")
                hazardWindow = null
                hazardCustomView = null
                hazardCustomStamp = null
                MadPlusState.hazardVisible = false
                MadPlusState.hazardEditing = false
                return
            }
        }
        hazardCustomState = state
        MadPlusState.hazardVisible = true
        mainHandler.removeCallbacks(customOverlayTicker)
        mainHandler.post(customOverlayTicker)
    }

    private fun showStartLightsHud(cue: StartLightsCue, editMode: Boolean? = false) {
        if (cue.fileName == null) return
        if (!Settings.canDrawOverlays(this)) {
            MadPlusState.hudPermissionMissing = true
            return
        }
        startLightsGeneration++
        if (startLightsWindow != null &&
            (startLightsView == null || !startLightsWindow!!.isAttached)
        ) {
            startLightsWindow?.close()
            startLightsWindow = null
            startLightsView = null
        }
        if (startLightsWindow == null) {
            try {
                val root = FrameLayout(this).apply {
                    setBackgroundColor(Color.TRANSPARENT)
                    clipChildren = false
                    clipToPadding = false
                    isFocusable = false
                }
                val content = FrameLayout(this).apply {
                    clipChildren = false
                    clipToPadding = false
                }
                root.addView(
                    content,
                    FrameLayout.LayoutParams(
                        StartLightsHudView.DESIGN_WIDTH,
                        StartLightsHudView.DESIGN_HEIGHT,
                    ),
                )
                val view = StartLightsHudView(this)
                content.addView(
                    view,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    ),
                )
                startLightsView = view
                startLightsWindow = OverlayWindow(
                    this,
                    root,
                    content,
                    StartLightsHudView.DESIGN_WIDTH,
                    StartLightsHudView.DESIGN_HEIGHT,
                    1f,
                    OverlayWindow.Keys(
                        PREF_START_LIGHTS_X,
                        PREF_START_LIGHTS_Y,
                        PREF_START_LIGHTS_SCALE,
                        PREF_START_LIGHTS_OPACITY,
                    ),
                    editMode = editMode ?: false,
                    defaultX = null,
                    defaultY = 0.06f,
                ).also { it.show() }
            } catch (error: Exception) {
                Log.e(TAG, "Start-lights HUD overlay could not be shown", error)
                startLightsWindow = null
                startLightsView = null
                MadPlusState.startLightsVisible = false
                MadPlusState.startLightsEditing = false
                return
            }
        }
        editMode?.let { startLightsWindow?.setEditing(it) }
        startLightsView?.showLights(cue)
        MadPlusState.startLightsVisible = true
        MadPlusState.startLightsEditing = startLightsWindow?.editing == true
    }

    private fun hideStartLightsHud() {
        val window = startLightsWindow ?: return
        val generation = ++startLightsGeneration
        val view = startLightsView
        if (view == null) {
            window.close()
            startLightsWindow = null
            MadPlusState.startLightsVisible = false
            MadPlusState.startLightsEditing = false
            return
        }
        view.animateOut {
            mainHandler.post {
                if (generation != startLightsGeneration || startLightsWindow !== window) return@post
                window.close()
                startLightsWindow = null
                startLightsView = null
                MadPlusState.startLightsVisible = false
                MadPlusState.startLightsEditing = false
            }
        }
    }

    private fun showHazardHud(asset: FlagHudAsset, state: FlagState?) {
        if (!Settings.canDrawOverlays(this)) return
        val customLayout = if (FEATURE_HUD_CUSTOM && state != null) {
            CustomHudStore.loadActive(this, HudCategory.FLAGS)
        } else {
            null
        }
        val customStamp = if (customLayout != null) {
            CustomHudStore.activeStamp(this, HudCategory.FLAGS)
        } else null
        if (hazardWindow != null &&
            ((hazardCustomView != null) != (customLayout != null) || hazardCustomStamp != customStamp)
        ) {
            hazardWindow?.close()
            hazardWindow = null
            hazardView = null
            hazardCustomView = null
            hazardCustomStamp = null
            MadPlusState.hazardVisible = false
            MadPlusState.hazardEditing = false
        }
        if (customLayout != null) {
            showCustomHazardHud(state!!, customLayout, customStamp)
            return
        }
        if (hazardWindow != null && (hazardView == null || !hazardWindow!!.isAttached)) {
            hazardWindow?.close()
            hazardWindow = null
            hazardView = null
            MadPlusState.hazardVisible = false
        }
        if (hazardWindow == null) {
            try {
                val root = FrameLayout(this).apply {
                    setBackgroundColor(Color.TRANSPARENT)
                    clipChildren = false
                    clipToPadding = false
                    isFocusable = false
                }
                val content = FrameLayout(this).apply {
                    clipChildren = false
                    clipToPadding = false
                }
                root.addView(
                    content,
                    FrameLayout.LayoutParams(
                        HazardHudView.DESIGN_WIDTH,
                        HazardHudView.DESIGN_HEIGHT,
                    ),
                )
                val view = HazardHudView(this)
                content.addView(
                    view,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    ),
                )
                hazardView = view
                hazardWindow = OverlayWindow(
                    this,
                    root,
                    content,
                    HazardHudView.DESIGN_WIDTH,
                    HazardHudView.DESIGN_HEIGHT,
                    1f,
                    OverlayWindow.Keys(
                        PREF_HAZARD_X,
                        PREF_HAZARD_Y,
                        PREF_HAZARD_SCALE,
                        PREF_HAZARD_OPACITY,
                    ),
                    editMode = false,
                    defaultX = null,
                    defaultY = 0.04f,
                ).also { it.show() }
                MadPlusState.hazardVisible = true
            } catch (error: Exception) {
                Log.e(TAG, "Hazard HUD overlay could not be shown: ${error.message}")
                hazardWindow = null
                hazardView = null
                MadPlusState.hazardVisible = false
                MadPlusState.hazardEditing = false
                return
            }
        }
        MadPlusState.hazardVisible = true
        hazardView?.let { view ->
            view.visibility = View.VISIBLE
            view.setAsset(asset)
            view.requestLayout()
            view.invalidate()
        }
    }

    private fun hideHazardHud() {
        val window = hazardWindow ?: return
        val view = hazardView
        if (view == null) {
            window.close()
            hazardWindow = null
            hazardCustomView = null
            hazardCustomStamp = null
            hazardCustomState = FlagState.NONE
            MadPlusState.hazardVisible = false
            MadPlusState.hazardEditing = false
            return
        }
        val generation = localHazardGeneration
        view.animateOut {
            mainHandler.post {
                if (generation != localHazardGeneration ||
                    localChatHazardState != FlagState.NONE ||
                    localChatHazardAsset != FlagHudAsset.NONE ||
                    remoteHazardState != FlagState.NONE
                ) {
                    return@post
                }
                if (hazardWindow === window) {
                    window.close()
                    hazardWindow = null
                    hazardView = null
                    MadPlusState.hazardVisible = false
                    MadPlusState.hazardEditing = false
                }
            }
        }
    }

    




    private fun attachOverlay(
        root: FrameLayout,
        content: FrameLayout,
        designWidth: Int,
        designHeight: Int,
        baseScale: Float,
    ) {
        val maxScale = if (shownHudId == HUD_F1_2019) 1.25f else 2f
        val window = OverlayWindow(this, root, content, designWidth, designHeight, baseScale,
            OverlayWindow.Keys(PREF_HUD_X, PREF_HUD_Y, PREF_HUD_SCALE, PREF_HUD_OPACITY),
            overlayEditMode, maxScale = maxScale)
        window.show()
        hudWindow = window
        overlayView = root
        MadPlusState.hudVisible = true
        MadPlusState.hudEditing = overlayEditMode
        MadPlusState.hudPermissionMissing = false
        mainHandler.removeCallbacks(overlayUiTicker)
        mainHandler.post(overlayUiTicker)
    }

    




    private fun clearOverlayRefs() {
        overlayView = null
        hudWindow = null
        shownHudId = null
        overlayEditMode = false
        MadPlusState.hudVisible = false
        MadPlusState.hudEditing = false
        fh4HudView = null
        f1HudView = null
        f1Hud2004View = null
        f12015HudView = null
        f12020HudView = null
        f126HudView = null
        wec2016HudView = null
        cmrtHudView = null
        customHudView = null
        shownCustomStamp = null
    }

    private fun hideOverlay() {
        mainHandler.removeCallbacks(overlayUiTicker)
        hudWindow?.close()
        clearOverlayRefs()
    }

    private fun resetHudTelemetry() {
        synchronized(ownTelemetryLock) {
            clearSpeedHistory()
            displayedKmh = 0f
            displayedThrottle = 0f
            lastPacketGear = null
            upshiftThrottleHoldUntilMs = 0L
            brakePressedPackets = 0
            brakeReleasedPackets = 0
            acceptedBrake = false
            effectiveGear = 0
            reverseActive = false
            previousSpeedKmh = 0f
            reverseBrakePackets = 0
            stoppedWithBrake = false
            hudTelemetry.publish(0f, 0, 0, 0f, 0, 0f)
            pendingSpeed = 0
            pendingRpm = 0
            pendingGear = 0
        }
    }


    private fun updateLapTiming(t: TelemetryParser.Telemetry) {
        updateLapTiming(
            t.isLocalPlayer, t.gameClock, t.x, t.y, t.z,
            t.senderTimeMs, t.senderSessionId,
        )
    }

    // Hub ekranlari (Home, Profile, TrackDetail "Your best lap" / WR kiyasi) PB'yi
    // TrackRecordsStore'dan okuyor; LapTracker ise kendi prefs'ine yaziyor. Ikisini burada bagliyoruz.
    private val sessionStore by lazy { com.olzhasstik.madplus.auth.SessionStore(applicationContext) }
    private val trackRecords by lazy { com.olzhasstik.madplus.hub.data.TrackRecordsStore(applicationContext) }
    @Volatile private var pbBackfillDone = false

    private fun savePersonalBestLap(
        trackId: String?,
        seconds: Float,
        submitCommunitySessionLap: Boolean = true,
    ) {
        if (trackId == null || !seconds.isFinite() || seconds <= 0f) return
        val carId = PhotonPlayerTracker.shared.localCarId
        if (submitCommunitySessionLap) {
            runCatching {
                com.olzhasstik.madplus.hub.data.SessionRecorder.onLap(
                    applicationContext,
                    trackId,
                    seconds,
                    carId,
                )
            }.onFailure { Log.w(TAG, "Session lap could not be recorded: ${it.message}") }
        }
        runCatching {
            lapPersistenceExecutor.execute {
                try {
                    val session = sessionStore.load() ?: return@execute
                    if (submitCommunitySessionLap) {
                        com.olzhasstik.madplus.hub.data.LapTraceSharing.submitSessionLap(
                            applicationContext,
                            trackId,
                            carId,
                            (seconds * 1000f).roundToInt().toLong(),
                        )
                    }
                    trackRecords.savePersonalBest(
                        session.accountId,
                        com.olzhasstik.madplus.hub.data.TrackRecord(
                            trackId = trackId,
                            driverName = session.inGameName?.takeIf { it.isNotBlank() }
                                ?: session.displayName,
                            driverNumber = session.racingNumber,
                            timeMillis = (seconds * 1000f).roundToInt().toLong(),
                            isWorldRecord = false,
                        ),
                    )
                    com.olzhasstik.madplus.auth.AccountDataSync.schedule(applicationContext)
                } catch (error: Exception) {
                    Log.w(TAG, "Unable to persist personal best: ${error.message}")
                }
            }
        }.onFailure { Log.w(TAG, "PB kaydedilemedi: ${it.message}") }
    }

    private fun backfillPersonalBests() {
        try {
            lapPersistenceExecutor.execute {
                try {
                    lapTracker.storedBestLaps().forEach { (trackId, seconds) ->
                        savePersonalBestLap(trackId, seconds, submitCommunitySessionLap = false)
                    }
                } catch (error: Exception) {
                    Log.w(TAG, "PB backfill basarisiz: ${error.message}")
                }
            }
        } catch (error: Exception) {
            Log.w(TAG, "PB backfill could not be queued: ${error.message}")
        }
    }

    private fun updateLapTiming(
        isLocalPlayer: Boolean,
        gameClock: Float?,
        x: Float,
        y: Float,
        z: Float,
        senderTimeMs: Long?,
        senderSessionId: Long?,
    ) {
        val clock = gameClock?.takeIf { it.isFinite() && it > 0f } ?: return
        if (!pbBackfillDone) {
            pbBackfillDone = true
            backfillPersonalBests()
        }
        val lapsBefore = lapTracker.completedLapCount
        lapTracker.onPosition(x, z, clock, y)
        if (lapTracker.completedLapCount > lapsBefore) {
            lapTracker.lastLapSeconds?.let { savePersonalBestLap(lapTracker.currentTrackId, it) }
        }
        raceTiming.onPosition(
            isLocalPlayer, gameClock, x, y, z,
            senderTimeMs, senderSessionId, lapTracker.currentTrackId,
        )
        lastLapTelemetryMs = SystemClock.elapsedRealtime()
        if (MadPlusState.lapTrackerTrackId != lapTracker.currentTrackId ||
            MadPlusState.lapTrackerCheckpoints != lapTracker.checkpointCrossCount ||
            MadPlusState.lapTrackerScore != lapTracker.lastIdentifyScore
        ) {
            mainHandler.post {
                if (!running) return@post
                MadPlusState.lapTrackerTrackId = lapTracker.currentTrackId
                MadPlusState.lapTrackerScore = lapTracker.lastIdentifyScore
                MadPlusState.lapTrackerCheckpoints = lapTracker.checkpointCrossCount
            }
        }
    }

    private fun updateOverlaySpeed(t: TelemetryParser.Telemetry) {
        updateOverlaySpeed(
            t.x, t.z, t.gameClock, t.gear, t.rpm, t.throttle, t.brake,
            t.changingGear == true, t.steering, t.fuel,
        )
    }

    private fun updateOverlaySpeed(
        x: Float,
        z: Float,
        gameClock: Float?,
        gear: Int?,
        rpm: Int?,
        throttle: Float?,
        brake: Float?,
        changingGear: Boolean,
        steering: Float?,
        fuel: Float?,
    ) {
        val rawThrottle = throttle ?: 0f
        val rawBrake = brake ?: 0f
        val rpmValue = CarCatalog.displayRpm(rpm ?: 0)
        pendingRpm = rpmValue

        if (rawBrake >= 0.5f) {
            brakePressedPackets++
            brakeReleasedPackets = 0
        } else {
            brakeReleasedPackets++
            brakePressedPackets = 0
        }
        if (!acceptedBrake && brakePressedPackets >= 2) acceptedBrake = true
        if (acceptedBrake && brakeReleasedPackets >= 2) acceptedBrake = false

        val targetThrottle = rawThrottle.coerceIn(0f, 1f)
        val targetBrake = rawBrake.coerceIn(0f, 1f)
        val packetGear = gear?.takeIf { it in 0..6 }?.plus(1)
        val upshift = packetGear != null &&
            lastPacketGear != null &&
            packetGear > lastPacketGear!! &&
            targetBrake < BRAKE_INPUT_THRESHOLD
        val flaggedShiftDrop = changingGear &&
            targetBrake < BRAKE_INPUT_THRESHOLD &&
            targetThrottle < 0.35f &&
            displayedThrottle > 0.70f
        if (upshift || flaggedShiftDrop) {
            upshiftThrottleHoldUntilMs =
                SystemClock.elapsedRealtime() + UPSHIFT_THROTTLE_HOLD_MS
        }
        val holdUpshiftThrottle = SystemClock.elapsedRealtime() < upshiftThrottleHoldUntilMs &&
            targetBrake < BRAKE_INPUT_THRESHOLD
        displayedThrottle = if (holdUpshiftThrottle) 1f else targetThrottle
        if (packetGear != null) lastPacketGear = packetGear
        val throttleProgress = displayedThrottle
        val brakeProgress = if (targetBrake >= BRAKE_INPUT_THRESHOLD) 100 else 0
        val steeringRotation = (steering ?: 0f)
            .coerceIn(-1f, 1f) * STEERING_ROTATION_DEGREES
        val speedValue = displayedKmh.coerceAtLeast(0f)
        hudTelemetry.publish(
            speedValue,
            rpmValue,
            effectiveGear,
            throttleProgress,
            brakeProgress,
            steeringRotation,
            targetBrake,
            fuel,
        )
        pendingSpeed = speedValue.roundToInt()
        pendingRpm = rpmValue
        pendingGear = effectiveGear
        val clock = gameClock?.takeIf { it.isFinite() } ?: return

        if (speedHistorySize > 0) {
            val lastIndex = (speedHistoryHead + speedHistorySize - 1) % SPEED_HISTORY_CAPACITY
            val previousClock = speedHistoryClock[lastIndex]
            if (clock <= previousClock) {
                if (clock < previousClock - 0.5f) {
                    clearSpeedHistory()
                    displayedKmh = 0f
                } else {
                    return
                }
            }
        }

        val insertIndex = (speedHistoryHead + speedHistorySize) % SPEED_HISTORY_CAPACITY
        speedHistoryX[insertIndex] = x
        speedHistoryZ[insertIndex] = z
        speedHistoryClock[insertIndex] = clock
        if (speedHistorySize < SPEED_HISTORY_CAPACITY) {
            speedHistorySize++
        } else {
            speedHistoryHead = (speedHistoryHead + 1) % SPEED_HISTORY_CAPACITY
        }
        while (speedHistorySize > 1) {
            val oldestClock = speedHistoryClock[speedHistoryHead]
            if (clock - oldestClock <= SPEED_WINDOW_SEC) break
            speedHistoryHead = (speedHistoryHead + 1) % SPEED_HISTORY_CAPACITY
            speedHistorySize--
        }
        if (speedHistorySize < 2) return

        val oldestIndex = speedHistoryHead
        val oldestClock = speedHistoryClock[oldestIndex]
        val span = clock - oldestClock
        if (span < 0.12f) return

        val dx = x - speedHistoryX[oldestIndex]
        val dz = z - speedHistoryZ[oldestIndex]
        val speedUnitsPerSec = hypot(dx.toDouble(), dz.toDouble()) / span
        if (speedUnitsPerSec > 300) {
            clearSpeedHistory()
            speedHistoryX[0] = x
            speedHistoryZ[0] = z
            speedHistoryClock[0] = clock
            speedHistorySize = 1
            return
        }

        val targetKmh = (speedUnitsPerSec * UNIT_SCALE_TO_KMH).toFloat()
        updateTransmissionState(gear, rawThrottle, acceptedBrake, targetKmh)

        displayedKmh = targetKmh
        hudTelemetry.publish(
            displayedKmh.coerceAtLeast(0f),
            rpmValue,
            effectiveGear,
            displayedThrottle,
            brakeProgress,
            steeringRotation,
            targetBrake,
            fuel,
        )
        pendingSpeed = displayedKmh.roundToInt().coerceAtLeast(0)
        pendingGear = effectiveGear
    }

    private fun clearSpeedHistory() {
        speedHistoryHead = 0
        speedHistorySize = 0
    }

    /** Copies the latest telemetry (already read into [hudFrame]) into a community HUD frame. */
    private fun fillCustomFrame(frame: CustomHudView.Frame) {
        frame.speed = hudFrame.speed
        frame.gear = hudFrame.gear
        frame.rpm = hudFrame.rpm
        frame.redline = CarCatalog.displayRedline(RAW_RPM_REDLINE)
        frame.throttle = hudFrame.throttle
        frame.brake = hudFrame.brakeInput
        frame.steeringDeg = hudFrame.steering
        val timing = timingSnapshot()
        frame.lapCurrent = timing?.currentSeconds
        frame.lapLast = timing?.lastSeconds
        frame.lapBest = timing?.bestSeconds
        frame.delta = timing?.deltaSeconds
        frame.sectors = timing?.sectors ?: emptyList()
        frame.lapFresh = lastLapTelemetryMs >= 0L &&
            SystemClock.elapsedRealtime() - lastLapTelemetryMs <= 1_000L
        frame.flag = localChatHazardState.takeUnless { state -> state == FlagState.NONE }
            ?: remoteHazardState
    }

    private fun renderOverlayFrame() {
        hudTelemetry.readInto(hudFrame)
        val speed = hudFrame.speed
        val rpm = hudFrame.rpm
        val gear = hudFrame.gear
        customHudView?.let {
            val frame = customHudFrame
            fillCustomFrame(frame)
            it.update(frame)
            return
        }
        cmrtHudView?.let {
            it.update(
                speed,
                gear,
                rpm,
                hudFrame.steering,
                CarCatalog.displayRedline(RAW_RPM_REDLINE),
                timingSnapshot(),
                lastLapTelemetryMs >= 0L &&
                    SystemClock.elapsedRealtime() - lastLapTelemetryMs <= 1_000L,
                SystemClock.elapsedRealtime(),
            )
            return
        }
        f12015HudView?.let {
            it.update(speed, gear, rpm, hudFrame.throttle, hudFrame.brake)
            return
        }
        f12020HudView?.let {
            it.update(
                speed,
                gear,
                rpm,
                hudFrame.throttle,
                hudFrame.brakeInput,
                hudFrame.fuel,
            )
            return
        }
        f126HudView?.let {
            it.update(
                speed,
                gear,
                rpm,
                hudFrame.throttle,
                hudFrame.brakeInput,
            )
            return
        }
        wec2016HudView?.let {
            it.update(speed, gear, rpm, hudFrame.throttle, hudFrame.brakeInput)
            return
        }
        fh4HudView?.let {
            val rpmRedline = CarCatalog.displayRedline(RAW_RPM_REDLINE)
            it.update(speed.roundToInt(), gear, rpm, rpmRedline)
            return
        }
        f1HudView?.let {
            it.update(
                speed, gear, rpm, hudFrame.throttle, hudFrame.brake, hudFrame.steering,
            )
            return
        }
        f1Hud2004View?.let {
            it.update(
                speed.roundToInt(), gear, rpm, (hudFrame.throttle * 100f).roundToInt(),
                hudFrame.brake, hudFrame.steering,
            )
            return
        }
    }

    private fun updateTransmissionState(
        rawGear: Int?,
        throttle: Float,
        brake: Boolean,
        speedKmh: Float,
    ) {
        val stopped = speedKmh <= 2f
        if (stopped && brake) {
            stoppedWithBrake = true
            reverseBrakePackets++
        } else if (!brake) {
            reverseBrakePackets = 0
            if (speedKmh > 2f) stoppedWithBrake = false
        }

        if (!reverseActive && stoppedWithBrake && reverseBrakePackets >= 2 &&
            previousSpeedKmh <= 2f && speedKmh > 2f && throttle <= 0.2f
        ) {
            reverseActive = true
        }
        if (reverseActive && (throttle > 0.2f || !brake)) {
            reverseActive = false
            stoppedWithBrake = false
        }

        if (reverseActive) {
            effectiveGear = -1
        } else if (stopped) {
            effectiveGear = 0
        } else if (rawGear != null && rawGear in 0..6) {
            val packetGear = rawGear + 1
            if (effectiveGear <= 0) {
                effectiveGear = packetGear
            } else {

                effectiveGear = packetGear
            }
        }
        previousSpeedKmh = speedKmh
    }

    private fun buildNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(NOTIF_CHANNEL, "Mad+ Telemetry", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        return Notification.Builder(this, NOTIF_CHANNEL)
            .setContentTitle("Mad+ Telemetry active")
            .setContentText("Capturing Madcar telemetry")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .build()
    }

    override fun onDestroy() {
        com.olzhasstik.madplus.net.PresenceReporter.release()
        com.olzhasstik.madplus.net.PhotonModDetector.onDetected = null
        modWarning.hide()
        if (FEATURE_CAR_REPORT) carReport.stop()
        settings.unregisterOnSharedPreferenceChangeListener(featureSettingsListener)
        FlagStateBus.unsubscribe(flagStateListener)
        mainHandler.removeCallbacks(localChatHideRunnable)
        hideHazardHud()
        stopVpn()
        lapPersistenceExecutor.shutdown()
        pedalTraceLookupExecutor.shutdownNow()
        if (instance === this) instance = null
        super.onDestroy()
    }
}
