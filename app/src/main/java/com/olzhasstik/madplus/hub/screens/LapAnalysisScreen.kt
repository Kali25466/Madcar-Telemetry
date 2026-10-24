package com.olzhasstik.madplus.hub.screens

import android.graphics.Paint as NativePaint
import android.graphics.Typeface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olzhasstik.madplus.hub.data.CarCatalog
import com.olzhasstik.madplus.hub.data.DrivingSession
import com.olzhasstik.madplus.hub.data.LapGearShift
import com.olzhasstik.madplus.hub.data.LapTrace
import com.olzhasstik.madplus.hub.data.LapAnalysisPngExporter
import com.olzhasstik.madplus.hub.data.LapAnalysisExport
import com.olzhasstik.madplus.hub.data.lapTimeDeltaByDistance
import com.olzhasstik.madplus.hub.data.LapTraceSample
import com.olzhasstik.madplus.hub.data.LapTraceSharing
import com.olzhasstik.madplus.hub.data.LapTraceStore
import com.olzhasstik.madplus.hub.data.CommunityLapSummary
import com.olzhasstik.madplus.hub.data.SessionHistory
import com.olzhasstik.madplus.hub.data.TrackRecordsStore
import com.olzhasstik.madplus.hub.data.findTrack
import com.olzhasstik.madplus.auth.SessionStore
import com.olzhasstik.madplus.hub.theme.HubBackground
import com.olzhasstik.madplus.hub.theme.HubBorder
import com.olzhasstik.madplus.hub.theme.HubCard
import com.olzhasstik.madplus.hub.theme.HubGreen
import com.olzhasstik.madplus.hub.theme.HubAmber
import com.olzhasstik.madplus.hub.theme.HubTextPrimary
import com.olzhasstik.madplus.hub.theme.HubTextSecondary
import com.olzhasstik.madplus.hub.theme.HubTextTertiary
import com.olzhasstik.madplus.hub.data.SharedLapTrace
import com.olzhasstik.madplus.hub.telemetry.trackTimingRefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

private sealed interface BenchmarkState {
    data object Loading : BenchmarkState
    data object Missing : BenchmarkState
    data class Ready(val value: SharedLapTrace) : BenchmarkState
    data class Failed(val message: String, val lastKnown: SharedLapTrace? = null) : BenchmarkState
}

private val SessionLine = Color(0xFFEB5964)
private val BenchmarkLine = Color(0xFFFF982D)

@Composable
fun LapAnalysisScreen(
    sessionId: Long,
    onBack: () -> Unit,
    embedded: Boolean = false,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingExport by remember { mutableStateOf<LapAnalysisExport?>(null) }
    var exportMessage by remember { mutableStateOf<String?>(null) }
    var exporting by remember { mutableStateOf(false) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/png"),
    ) { uri: Uri? ->
        val report = pendingExport
        if (uri != null && report != null) {
            exporting = true
            exportMessage = null
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val output = context.contentResolver.openOutputStream(uri)
                            ?: error("Unable to open the selected file")
                        output.use { LapAnalysisPngExporter.write(context, it, report) }
                    }
                }
                exporting = false
                exportMessage = result.fold(
                    onSuccess = { "Detailed analysis PNG saved." },
                    onFailure = { "Could not save the analysis: ${it.message ?: "unknown error"}" },
                )
            }
        }
    }
    val sessionLoad by produceState<Result<Pair<DrivingSession?, LapTrace?>>?>(null, sessionId) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val session = SessionHistory(context).all().firstOrNull { it.id == sessionId }
                session to LapTraceStore.load(context, sessionId)
            }
        }
    }
    val session = sessionLoad?.getOrNull()?.first
    val trace = sessionLoad?.getOrNull()?.second
    val carClass = trace?.carId?.let { CarCatalog.find(it)?.carClass }
    var personalBestMs by remember(session?.accountId, trace?.trackId) {
        mutableStateOf<Long?>(null)
    }
    LaunchedEffect(session?.accountId, trace?.trackId) {
        personalBestMs = withContext(Dispatchers.IO) {
            val accountId = session?.accountId
                ?: SessionStore(context).load()?.accountId
                ?: return@withContext null
            TrackRecordsStore(context).personalBests(accountId)
                .firstOrNull { it.trackId == trace?.trackId }
                ?.timeMillis
        }
    }
    var benchmarkRefresh by remember(sessionId) { mutableIntStateOf(0) }
    var benchmarkState by remember(sessionId) { mutableStateOf<BenchmarkState>(BenchmarkState.Loading) }
    var refreshingBenchmark by remember(sessionId) { mutableStateOf(false) }
    var sessionBenchmarkSummary by remember(sessionId) {
        mutableStateOf<CommunityLapSummary?>(null)
    }
    var sessionBenchmarkError by remember(sessionId) { mutableStateOf<String?>(null) }
    var sessionBenchmarkLoaded by remember(sessionId) { mutableStateOf(false) }
    LaunchedEffect(sessionId, trace?.trackId, carClass, benchmarkRefresh) {
        refreshingBenchmark = true
        if (trace == null || carClass == null) {
            benchmarkState = BenchmarkState.Missing
            sessionBenchmarkSummary = null
            sessionBenchmarkError = null
            sessionBenchmarkLoaded = true
        } else {
            benchmarkState = try {
                LapTraceSharing.bestBenchmark(context, trace.trackId, carClass)
                    ?.let(BenchmarkState::Ready)
                    ?: BenchmarkState.Missing
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val lastKnown = when (val previous = benchmarkState) {
                    is BenchmarkState.Ready -> previous.value
                    is BenchmarkState.Failed -> previous.lastKnown
                    else -> null
                }
                BenchmarkState.Failed(
                    error.message ?: "Unable to load the community benchmark",
                    lastKnown,
                )
            }
            try {
                sessionBenchmarkSummary =
                    LapTraceSharing.bestSessionLapBenchmark(context, trace.trackId, carClass)
                sessionBenchmarkError = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                sessionBenchmarkError =
                    error.message ?: "Unable to load the fastest Mad+ session lap"
            }
            sessionBenchmarkLoaded = true
        }
        refreshingBenchmark = false
    }
    LaunchedEffect(sessionId, trace?.trackId, carClass) {
        while (isActive && trace != null && carClass != null) {
            delay(60_000)
            benchmarkRefresh++
        }
    }
    var localTraceHistory by remember(sessionId) {
        mutableStateOf<Result<List<LapTrace>>?>(null)
    }
    LaunchedEffect(sessionId, session?.accountId, benchmarkRefresh) {
        try {
            localTraceHistory = Result.success(withContext(Dispatchers.IO) {
                val accountId = session?.accountId ?: SessionStore(context).load()?.accountId
                val accountSessionIds = accountId?.let { id ->
                    SessionHistory(context).forAccount(id).mapTo(mutableSetOf()) { it.id }
                }
                LapTraceStore.all(context).filter { savedTrace ->
                    accountSessionIds == null || savedTrace.sessionId in accountSessionIds
                }
            })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            localTraceHistory = Result.failure(error)
        }
    }
    Column(
        if (embedded) {
            Modifier.fillMaxWidth()
        } else {
            Modifier.fillMaxSize()
                .background(HubBackground)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!embedded) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = HubTextPrimary)
                }
                Column {
                    Text(
                        "Telemetry head-to-head",
                        color = HubTextPrimary,
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        buildString {
                            append(findTrack(trace?.trackId ?: session?.trackId.orEmpty())?.name
                                ?: session?.trackId ?: "Session")
                            trace?.carId?.let { CarCatalog.find(it)?.carClass?.label }?.let {
                                append(" · ").append(it)
                            }
                        },
                        color = HubTextTertiary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        when {
            sessionLoad == null -> AnalysisMessage("Loading the saved lap trace…")
            sessionLoad?.isFailure == true -> AnalysisMessage(
                sessionLoad?.exceptionOrNull()?.message ?: "Could not read this session",
            )
            trace == null -> AnalysisMessage(
                "This session has no captured lap trace. Keep telemetry active through a complete lap " +
                    "on a supported track, then open the session analysis again.",
            )
            else -> {
                val personalBestTime = personalBestMs
                val benchmark = (benchmarkState as? BenchmarkState.Ready)?.value
                    ?: (benchmarkState as? BenchmarkState.Failed)?.lastKnown
                val localCandidates = (localTraceHistory?.getOrNull().orEmpty() + trace)
                    .distinctBy { it.sessionId }
                    .filter { it.trackId == trace.trackId }
                    .filter { CarCatalog.find(it.carId)?.carClass == carClass }
                val personalBestTrace = personalBestTime?.let { bestMs ->
                    localCandidates.firstOrNull { it.lapTimeMs == bestMs }
                }
                val plotTrace = personalBestTrace
                    ?: localCandidates.minByOrNull { it.lapTimeMs }
                    ?: trace
                val plotIsPersonalBest = personalBestTime != null &&
                    personalBestTrace?.lapTimeMs == personalBestTime
                val comparisonLap = benchmark
                val comparisonLabel = benchmark?.let {
                    val globalBest = sessionBenchmarkSummary
                    if (globalBest?.traceAvailable == true &&
                        globalBest.lapTimeMs == it.lapTimeMs &&
                        globalBest.driverName == it.driverName
                    ) "Fastest benchmark · ${it.driverName}"
                    else "Fastest shared trace · ${it.driverName}"
                }
                val comparisonTrace = comparisonLap?.trace
                val comparisonSamples = comparisonTrace?.samples.orEmpty()
                val comparisonShifts = comparisonTrace?.gearShifts.orEmpty()
                SummaryCard(
                    session = session,
                    trace = plotTrace,
                    personalBestMs = personalBestTime,
                    plotIsPersonalBest = plotIsPersonalBest,
                    benchmark = benchmark,
                    benchmarkState = benchmarkState,
                    sessionBenchmark = sessionBenchmarkSummary,
                    sessionBenchmarkError = sessionBenchmarkError,
                    sessionBenchmarkLoaded = sessionBenchmarkLoaded,
                )
                (benchmarkState as? BenchmarkState.Failed)?.let { failure ->
                    Text(
                        "Benchmark refresh failed; showing the last loaded result when available. " +
                            failure.message,
                        color = HubAmber,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (localTraceHistory?.isFailure == true) {
                    AnalysisMessage(
                        "Your saved lap comparisons could not be loaded: " +
                            (localTraceHistory?.exceptionOrNull()?.message ?: "storage error"),
                    )
                } else if (localTraceHistory == null) {
                    AnalysisMessage("Loading your other saved laps…")
                }
                if (!plotIsPersonalBest && personalBestTime != null) {
                    Text(
                        "Your personal best is ${formatLap(personalBestTime)}, but no matching trace " +
                            "is saved for this car class. The graphs show your fastest saved trace " +
                            "(${formatLap(plotTrace.lapTimeMs)}) instead.",
                        color = HubTextTertiary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (benchmark == null) {
                    Text(
                        if (sessionBenchmarkSummary != null &&
                            !sessionBenchmarkSummary!!.traceAvailable
                        ) {
                            "The fastest Mad+ benchmark is ${formatLap(sessionBenchmarkSummary!!.lapTimeMs)} " +
                                "but has no shared trace, so it cannot be plotted against your PB yet."
                        } else {
                            "No shared benchmark trace is available for this track and car class yet. " +
                                "Your personal-best telemetry is shown below."
                        },
                        color = HubTextTertiary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    Text(
                        "Your personal best vs $comparisonLabel · " +
                            (comparisonLap?.let { formatLap(it.lapTimeMs) } ?: "Unavailable"),
                        color = HubTextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Button(
                    enabled = !refreshingBenchmark,
                    onClick = { benchmarkRefresh++ },
                ) {
                    Text(if (refreshingBenchmark) "Refreshing benchmark…" else "Refresh community benchmark")
                }
                Button(
                    enabled = !exporting && !refreshingBenchmark,
                    onClick = {
                        val trackName = findTrack(trace.trackId)?.name ?: trace.trackId
                        val date = session?.takeIf { plotTrace.sessionId == it.id }
                            ?.endedAt?.let {
                                SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                                    .format(Date(it))
                            } ?: "Personal best"
                        pendingExport = LapAnalysisExport(
                            trackName = trackName,
                            trackId = trace.trackId,
                            carLabel = CarCatalog.find(trace.carId)?.name ?: CarCatalog.label(trace.carId),
                            sessionDate = date,
                            benchmarkStatus = when {
                                benchmark != null -> "Personal best vs fastest shared telemetry trace"
                                sessionBenchmarkSummary != null ->
                                    "Global session record is time-only; no trace overlay is available"
                                sessionBenchmarkError != null ->
                                    "Session benchmark unavailable: $sessionBenchmarkError"
                                benchmarkState is BenchmarkState.Failed ->
                                    "Shared telemetry unavailable: " +
                                        (benchmarkState as BenchmarkState.Failed).message
                                else -> "No comparison trace available"
                            },
                            lap = plotTrace,
                            benchmark = comparisonLap,
                            comparisonLabel = comparisonLabel ?: "No comparison trace",
                        )
                        exportLauncher.launch("MadPlus-${trace.trackId}-lap-analysis.png")
                    },
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null)
                    Text(if (exporting) "Saving analysis…" else "Download detailed PNG analysis")
                }
                exportMessage?.let {
                    Text(
                        it,
                        color = if (it.startsWith("Could not")) HubAmber else HubTextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                val coachInputs: Triple<List<LapTraceSample>, List<LapTraceSample>, String>? = when {
                    comparisonSamples.isNotEmpty() -> Triple(
                        plotTrace.samples,
                        comparisonSamples,
                        "Your ${if (plotIsPersonalBest) "personal best" else "fastest saved lap"} against $comparisonLabel",
                    )
                    trace.sessionId != plotTrace.sessionId && trace.lapTimeMs > plotTrace.lapTimeMs -> Triple(
                        trace.samples,
                        plotTrace.samples,
                        "This session's lap against your personal best",
                    )
                    else -> null
                }
                if (coachInputs != null) {
                    LapCoachSection(
                        coachInputs.first,
                        coachInputs.second,
                        trackTimingRefs[plotTrace.trackId]?.ringLength,
                        coachInputs.third,
                    )
                } else {
                    AnalysisMessage(
                        "The coach needs something to compare with: a shared benchmark trace for this track and " +
                            "car class, or a second saved lap of yours next to your personal best.",
                    )
                }
                val trackLength = trackTimingRefs[plotTrace.trackId]?.ringLength
                val localLabel = if (plotIsPersonalBest) "Your personal best" else "Fastest saved lap"
                TracePlot(
                    "Speed", plotTrace.samples, comparisonSamples, { it.speedKmh }, "km/h",
                    trackLength, comparisonLabel, plotTrace.gearShifts, comparisonShifts, true,
                    localLabel,
                )
                TracePlot(
                    "RPM · ×3", plotTrace.samples, comparisonSamples,
                    { it.rpm * CarCatalog.RPM_MULTIPLIER }, "rpm", trackLength, comparisonLabel,
                    plotTrace.gearShifts, comparisonShifts, true, localLabel,
                )
                TracePlot(
                    "Throttle", plotTrace.samples, comparisonSamples, { it.throttle * 100f }, "%",
                    trackLength, comparisonLabel, localLabel = localLabel,
                )
                TracePlot(
                    "Brake", plotTrace.samples, comparisonSamples, { it.brake * 100f }, "%",
                    trackLength, comparisonLabel, localLabel = localLabel,
                )
                TracePlot(
                    "Gear", plotTrace.samples, comparisonSamples, { it.gear.toFloat() }, "gear",
                    trackLength, comparisonLabel, localLabel = localLabel,
                )
                TracePlot(
                    "Steering", plotTrace.samples, comparisonSamples, { it.steering }, "normalized",
                    trackLength, comparisonLabel, localLabel = localLabel,
                )
                GearShiftTable(
                    plotTrace.gearShifts,
                    comparisonShifts,
                    comparisonLabel,
                    CarCatalog.RPM_MULTIPLIER,
                    trackTimingRefs[plotTrace.trackId]?.ringLength,
                    plotTrace.gearShiftsExact,
                    comparisonTrace?.gearShiftsExact ?: true,
                )
                if (comparisonTrace != null) {
                    DeltaPlot(plotTrace.samples, comparisonSamples, trackLength)
                }
                TrackMap(plotTrace.samples, comparisonSamples, comparisonLabel)
                Text(
                    "DRS is not exposed in the current game telemetry feed. Brake and steering are " +
                        "shown instead; sector markers are distance splits, not named corner locations.",
                    color = HubTextTertiary,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
private fun SummaryCard(
    session: DrivingSession?,
    trace: LapTrace,
    personalBestMs: Long?,
    plotIsPersonalBest: Boolean,
    benchmark: SharedLapTrace?,
    benchmarkState: BenchmarkState,
    sessionBenchmark: CommunityLapSummary?,
    sessionBenchmarkError: String?,
    sessionBenchmarkLoaded: Boolean,
) {
    val referenceTime = personalBestMs ?: trace.lapTimeMs
    HubCard(accent = HubGreen.copy(alpha = 0.45f)) {
        Text(
            if (personalBestMs != null) "YOUR PERSONAL BEST" else "FASTEST SAVED LAP",
            color = HubTextTertiary,
            style = MaterialTheme.typography.labelSmall,
        )
        Text(
            formatLap(referenceTime),
            color = HubTextPrimary,
            style = MaterialTheme.typography.headlineMedium,
        )
        val savedTraceDetails = if (plotIsPersonalBest) {
            "personal-best telemetry trace"
        } else {
            val lapCount = session?.takeIf { it.id == trace.sessionId }?.lapsMs?.size
            lapCount?.let { "$it laps in saved trace" } ?: "saved telemetry trace"
        }
        Text(
            "${CarCatalog.find(trace.carId)?.name ?: CarCatalog.label(trace.carId)} · " +
                "${CarCatalog.find(trace.carId)?.carClass?.label ?: "Class not supported yet"} · " +
                savedTraceDetails,
            color = HubTextSecondary,
            style = MaterialTheme.typography.bodySmall,
        )
        if (!plotIsPersonalBest && personalBestMs != null) {
            Text(
                "The personal-best time is available, but no matching telemetry trace is saved locally for this class.",
                color = HubTextTertiary,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "FASTEST MAD+ SESSION LAP",
            color = HubTextTertiary,
            style = MaterialTheme.typography.labelSmall,
        )
        when {
            sessionBenchmark != null -> {
                val deltaMs = referenceTime - sessionBenchmark.lapTimeMs
                Text(
                    "${formatLap(sessionBenchmark.lapTimeMs)} · ${sessionBenchmark.driverName} · " +
                        "${if (deltaMs > 0) "+" else ""}${formatLap(deltaMs)} vs your PB",
                    color = if (deltaMs <= 0) HubGreen else HubAmber,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    if (sessionBenchmark.source == "app_session") {
                        "App-recorded session time · exact layout and car class · no game race-report feed"
                    } else {
                        "Fastest eligible session with a shared telemetry trace"
                    },
                    color = HubTextTertiary,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            sessionBenchmarkError != null -> Text(
                "Session benchmark unavailable: $sessionBenchmarkError",
                color = HubTextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            !sessionBenchmarkLoaded -> Text(
                "Loading the fastest app-recorded lap…",
                color = HubTextTertiary,
                style = MaterialTheme.typography.bodySmall,
            )
            else -> Text(
                "No signed-in Mad+ session has recorded a lap for this class and layout yet.",
                color = HubTextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (sessionBenchmark != null && sessionBenchmarkError != null) {
            Text(
                "Refresh failed; showing the last loaded session record.",
                color = HubAmber,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "SHARED TELEMETRY TRACE",
            color = HubTextTertiary,
            style = MaterialTheme.typography.labelSmall,
        )
        when {
            benchmark != null -> {
                val deltaMs = referenceTime - benchmark.lapTimeMs
                Text(
                    "${benchmark.driverName} · ${formatLap(benchmark.lapTimeMs)} · " +
                        "${if (deltaMs > 0) "+" else ""}${formatLap(deltaMs)} vs your PB",
                    color = if (deltaMs <= 0) HubGreen else HubAmber,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Fastest shared trace for this track, direction, and car class",
                    color = HubTextTertiary,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            benchmarkState is BenchmarkState.Failed -> Text(
                benchmarkState.message,
                color = HubTextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            benchmarkState is BenchmarkState.Loading -> Text(
                "Loading the fastest shared trace…",
                color = HubTextTertiary,
                style = MaterialTheme.typography.bodySmall,
            )
            else -> Text(
                "No shared telemetry trace is available; session lap times remain available as benchmarks.",
                color = HubTextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun GearShiftTable(
    localShifts: List<LapGearShift>,
    comparisonShifts: List<LapGearShift>,
    comparisonLabel: String?,
    rpmMultiplier: Float,
    trackLength: Float?,
    localExact: Boolean,
    comparisonExact: Boolean,
) {
    HubCard {
        Text("Gear shift events", color = HubTextPrimary, fontWeight = FontWeight.SemiBold)
        Text(
            "Captured at the original telemetry distance, with speed and class-scaled RPM.",
            color = HubTextTertiary,
            style = MaterialTheme.typography.labelSmall,
        )
        Spacer(Modifier.height(8.dp))
        GearShiftList(
            "Selected lap · ${localShifts.size}",
            localShifts,
            rpmMultiplier,
            trackLength,
            localExact,
        )
        if (comparisonLabel != null) {
            Spacer(Modifier.height(8.dp))
            GearShiftList(
                "$comparisonLabel · ${comparisonShifts.size}",
                comparisonShifts,
                rpmMultiplier,
                trackLength,
                comparisonExact,
            )
        }
    }
}

@Composable
private fun GearShiftList(
    title: String,
    shifts: List<LapGearShift>,
    rpmMultiplier: Float,
    trackLength: Float?,
    exact: Boolean,
) {
    Text(
        "$title · ${if (exact) "raw event data" else "reconstructed from samples"}",
        color = HubTextSecondary,
        fontWeight = FontWeight.SemiBold,
    )
    if (shifts.isEmpty()) {
        Text("No gear changes captured", color = HubTextTertiary,
            style = MaterialTheme.typography.bodySmall)
    } else {
        shifts.forEachIndexed { index, shift ->
            Text(
                "${index + 1}. ${shift.fromGear} → ${shift.toGear} · " +
                    "${formatLapPosition(shift.distance, trackLength)} · " +
                    "${"%.2f".format(shift.elapsedSeconds)}s · " +
                    "${shift.speedKmh.toInt()} km/h · " +
                    (shift.rpm?.let { "${(it * rpmMultiplier).toInt()} rpm" } ?: "RPM unavailable"),
                color = HubTextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun formatLapPosition(distance: Float, trackLength: Float?): String =
    trackLength?.let { "${(distance * it).toInt()} m" } ?: "${(distance * 100).toFixed(1)}%"

private fun Float.toFixed(decimals: Int): String =
    java.lang.String.format(java.util.Locale.ROOT, "%.${decimals}f", this)

@Composable
private fun TracePlot(
    title: String,
    local: List<LapTraceSample>,
    benchmark: List<LapTraceSample>,
    value: (LapTraceSample) -> Float,
    unit: String,
    trackLength: Float?,
    comparisonLabel: String? = null,
    localShifts: List<LapGearShift> = emptyList(),
    comparisonShifts: List<LapGearShift> = emptyList(),
    showShiftMarkers: Boolean = false,
    localLabel: String = "Your personal best",
) {
    val context = LocalContext.current
    val graphTypeface = remember(context) {
        Typeface.createFromAsset(context.assets, "fonts/Archivo-SemiExpanded-Medium.ttf")
    }
    val values = (local + benchmark).map(value).filter(Float::isFinite)
    val minimum = when (unit) {
        "%" -> 0f
        "normalized" -> -1f
        "gear" -> floor(values.minOrNull() ?: 0f)
        else -> 0f
    }
    val maximum = when (unit) {
        "%" -> 100f
        "normalized" -> 1f
        "gear" -> ceil(values.maxOrNull() ?: 1f).let {
            if (it <= minimum) minimum + 1f else it
        }
        else -> max(1f, values.maxOrNull() ?: 1f)
    }
    HubCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, color = HubTextPrimary, fontWeight = FontWeight.SemiBold)
            Text(
                when (title) {
                    "Throttle", "Brake" -> "%"
                    else -> unit
                },
                color = HubTextTertiary,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        Spacer(Modifier.height(8.dp))
        Canvas(Modifier.fillMaxWidth().height(190.dp)) {
            val left = 42.dp.toPx()
            val right = size.width - 8.dp.toPx()
            val top = 8.dp.toPx()
            val bottom = size.height - 24.dp.toPx()
            val range = (maximum - minimum).coerceAtLeast(0.001f)
            val nativePaint = NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.LTGRAY
                textSize = 9.dp.toPx()
                textAlign = NativePaint.Align.RIGHT
                typeface = graphTypeface
            }
            repeat(4) { tick ->
                val fraction = tick / 3f
                val y = bottom - fraction * (bottom - top)
                val tickValue = minimum + fraction * range
                drawLine(HubBorder, Offset(left, y), Offset(right, y), 1.dp.toPx())
                val label = when {
                    unit == "rpm" -> "${"%.1f".format(tickValue / 1000f)}k"
                    unit == "km/h" -> tickValue.toInt().toString()
                    unit == "%" -> "${tickValue.toInt()}%"
                    unit == "gear" -> tickValue.toInt().toString()
                    else -> "%.1f".format(tickValue)
                }
                drawContext.canvas.nativeCanvas.drawText(
                    label,
                    left - 5.dp.toPx(),
                    y + 3.dp.toPx(),
                    nativePaint,
                )
            }
            listOf(0f, 1f / 3f, 2f / 3f, 1f).forEachIndexed { index, fraction ->
                val x = left + fraction * (right - left)
                drawLine(HubBorder.copy(alpha = 0.6f), Offset(x, top), Offset(x, bottom), 1.dp.toPx())
                val label = trackLength?.let { "${(it * fraction).toInt()}m" }
                    ?: "${(fraction * 100).toInt()}%"
                nativePaint.textAlign = when (index) {
                    0 -> NativePaint.Align.LEFT
                    3 -> NativePaint.Align.RIGHT
                    else -> NativePaint.Align.CENTER
                }
                drawContext.canvas.nativeCanvas.drawText(label, x, size.height - 2.dp.toPx(), nativePaint)
                if (index == 1 || index == 2) {
                    nativePaint.textAlign = NativePaint.Align.LEFT
                    drawContext.canvas.nativeCanvas.drawText(
                        "S$index",
                        x + 3.dp.toPx(),
                        top + 11.dp.toPx(),
                        nativePaint,
                    )
                }
            }
            if (showShiftMarkers) {
                listOf(localShifts to SessionLine, comparisonShifts to BenchmarkLine)
                    .forEach { (shifts, color) ->
                        shifts.forEach { shift ->
                            val x = left + shift.distance.coerceIn(0f, 1f) * (right - left)
                            drawLine(
                                color.copy(alpha = 0.34f),
                                Offset(x, top),
                                Offset(x, bottom),
                                1.dp.toPx(),
                            )
                        }
                    }
            }
            drawSeries(
                local, value, minimum, maximum, left, right, top, bottom, SessionLine,
                step = title == "Gear",
            )
            drawSeries(
                benchmark, value, minimum, maximum, left, right, top, bottom, BenchmarkLine,
                step = title == "Gear",
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Legend(SessionLine, localLabel)
            if (benchmark.isNotEmpty()) {
                Legend(BenchmarkLine, comparisonLabel ?: "Comparison")
            }
        }
    }
}

@Composable
private fun DeltaPlot(
    local: List<LapTraceSample>,
    benchmark: List<LapTraceSample>,
    trackLength: Float?,
) {
    val context = LocalContext.current
    val graphTypeface = remember(context) {
        Typeface.createFromAsset(context.assets, "fonts/Archivo-SemiExpanded-Medium.ttf")
    }
    val delta = lapTimeDeltaByDistance(local, benchmark)
    val limit = (delta.maxOfOrNull { abs(it.second) } ?: 1f).coerceAtLeast(0.05f)
    HubCard {
        Text("Time delta by distance", color = HubTextPrimary, fontWeight = FontWeight.SemiBold)
        Text("Positive = time lost · negative = time gained", color = HubTextTertiary,
            style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.height(8.dp))
        Canvas(Modifier.fillMaxWidth().height(110.dp)) {
            val left = 42.dp.toPx()
            val right = size.width - 8.dp.toPx()
            val top = 8.dp.toPx()
            val bottom = size.height - 22.dp.toPx()
            val zeroY = bottom - 0.5f * (bottom - top)
            drawLine(HubBorder, Offset(left, zeroY), Offset(right, zeroY), 1.dp.toPx())
            val nativePaint = NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.LTGRAY
                textSize = 9.dp.toPx()
                textAlign = NativePaint.Align.RIGHT
                typeface = graphTypeface
            }
            listOf(-limit, 0f, limit).forEach { value ->
                val y = bottom - (value + limit) / (2f * limit) * (bottom - top)
                drawLine(HubBorder, Offset(left, y), Offset(right, y), 1.dp.toPx())
                drawContext.canvas.nativeCanvas.drawText(
                    "%+.2f".format(value),
                    left - 5.dp.toPx(),
                    y + 3.dp.toPx(),
                    nativePaint,
                )
            }
            listOf(0f, 1f / 3f, 2f / 3f, 1f).forEachIndexed { index, fraction ->
                val x = left + fraction * (right - left)
                drawLine(HubBorder.copy(alpha = 0.6f), Offset(x, top), Offset(x, bottom), 1.dp.toPx())
                if (index == 0 || index == 3) {
                    val label = trackLength?.let { "${(it * fraction).toInt()}m" }
                        ?: "${(fraction * 100).toInt()}%"
                    val nativePaint = NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply {
                        color = android.graphics.Color.LTGRAY
                        textSize = 9.dp.toPx()
                        textAlign = if (index == 0) NativePaint.Align.LEFT else NativePaint.Align.RIGHT
                    }
                    drawContext.canvas.nativeCanvas.drawText(label, x, size.height - 2.dp.toPx(), nativePaint)
                }
            }
            val path = Path()
            delta.forEachIndexed { index, point ->
                val x = left + point.first.coerceIn(0f, 1f) * (right - left)
                val y = bottom - (point.second + limit) / (2f * limit) * (bottom - top)
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, SessionLine, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

@Composable
private fun TrackMap(
    local: List<LapTraceSample>,
    benchmark: List<LapTraceSample>,
    benchmarkLabel: String? = null,
) {
    val all = local + benchmark
    if (all.isEmpty()) return
    val minX = all.minOf { it.x }
    val maxX = all.maxOf { it.x }
    val minZ = all.minOf { it.z }
    val maxZ = all.maxOf { it.z }
    HubCard {
        Text("Track position", color = HubTextPrimary, fontWeight = FontWeight.SemiBold)
        Text(
            if (benchmark.isNotEmpty()) {
                "Your line overlaid on the validated benchmark line"
            } else {
                "Local session line · no community benchmark available"
            },
            color = HubTextTertiary,
            style = MaterialTheme.typography.labelSmall,
        )
        Spacer(Modifier.height(8.dp))
        Canvas(Modifier.fillMaxWidth().height(220.dp)) {
            val padding = 12.dp.toPx()
            val width = (size.width - padding * 2).coerceAtLeast(1f)
            val height = (size.height - padding * 2).coerceAtLeast(1f)
            val xSpan = (maxX - minX).coerceAtLeast(1f)
            val zSpan = (maxZ - minZ).coerceAtLeast(1f)
            val scale = min(width / xSpan, height / zSpan)
            fun drawMap(samples: List<LapTraceSample>, color: Color) {
                if (samples.size < 2) return
                val path = Path()
                samples.forEachIndexed { index, sample ->
                    val point = Offset(
                        padding + (sample.x - minX) * scale + (width - xSpan * scale) / 2f,
                        size.height - padding - (sample.z - minZ) * scale - (height - zSpan * scale) / 2f,
                    )
                    if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
                }
                drawPath(path, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
            }
            drawMap(benchmark, BenchmarkLine)
            drawMap(local, SessionLine)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Legend(SessionLine, "Your saved best")
            if (benchmark.isNotEmpty()) {
                Legend(BenchmarkLine, "Benchmark · ${benchmarkLabel ?: "community driver"}")
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSeries(
    samples: List<LapTraceSample>,
    value: (LapTraceSample) -> Float,
    minimum: Float,
    maximum: Float,
    left: Float,
    right: Float,
    top: Float,
    bottom: Float,
    color: Color,
    step: Boolean = false,
) {
    if (samples.size < 2) return
    val range = (maximum - minimum).coerceAtLeast(0.001f)
    val path = Path()
    var started = false
    var previousY = 0f
    samples.forEach { sample ->
        val current = value(sample)
        if (!current.isFinite() || !sample.distance.isFinite()) return@forEach
        val point = Offset(
            left + sample.distance.coerceIn(0f, 1f) * (right - left),
            bottom - (current.coerceIn(minimum, maximum) - minimum) / range * (bottom - top),
        )
        if (!started) {
            path.moveTo(point.x, point.y)
            started = true
        } else {
            if (step) path.lineTo(point.x, previousY)
            path.lineTo(point.x, point.y)
        }
        previousY = point.y
    }
    drawPath(path, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
}

@Composable
private fun Legend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(color, RoundedCornerShape(50)))
        Text(label, Modifier.padding(start = 5.dp), color = HubTextTertiary,
            style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun AnalysisMessage(message: String) {
    HubCard {
        Text(message, color = HubTextSecondary, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun formatLap(ms: Long): String {
    val absolute = abs(ms)
    val sign = if (ms < 0) "-" else ""
    return "$sign${absolute / 60_000}:${(absolute % 60_000 / 1_000).toString().padStart(2, '0')}." +
        (absolute % 1_000).toString().padStart(3, '0')
}
