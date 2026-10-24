package com.olzhasstik.madplus.hub.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olzhasstik.madplus.hub.data.CarCatalog
import com.olzhasstik.madplus.hub.data.CommunityLapSummary
import com.olzhasstik.madplus.hub.data.DrivingSession
import com.olzhasstik.madplus.hub.data.LapTrace
import com.olzhasstik.madplus.hub.data.LapTraceSharing
import com.olzhasstik.madplus.hub.data.LapTraceStore
import com.olzhasstik.madplus.hub.data.SessionHistory
import com.olzhasstik.madplus.hub.data.Track
import com.olzhasstik.madplus.hub.data.TrackFavorites
import com.olzhasstik.madplus.hub.data.findTrack
import com.olzhasstik.madplus.hub.data.madcarTracks
import com.olzhasstik.madplus.hub.components.TrackOutline
import com.olzhasstik.madplus.hub.state.MadPlusState
import com.olzhasstik.madplus.hub.theme.HubAmber
import com.olzhasstik.madplus.hub.theme.HubBackground
import com.olzhasstik.madplus.hub.theme.HubBorder
import com.olzhasstik.madplus.hub.theme.HubCard
import com.olzhasstik.madplus.hub.theme.HubCyan
import com.olzhasstik.madplus.hub.theme.HubEyebrow
import com.olzhasstik.madplus.hub.theme.HubGreen
import com.olzhasstik.madplus.hub.theme.HubPurple
import com.olzhasstik.madplus.hub.theme.HubRed
import com.olzhasstik.madplus.hub.theme.HubSurface
import com.olzhasstik.madplus.hub.theme.HubSurfaceAlt
import com.olzhasstik.madplus.hub.theme.HubTextPrimary
import com.olzhasstik.madplus.hub.theme.HubTextOnAccent
import com.olzhasstik.madplus.hub.theme.HubTextSecondary
import com.olzhasstik.madplus.hub.theme.HubTextTertiary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive

@Composable
fun TelemetryScreen(
    onOpenTrack: (String) -> Unit = {},
    onOpenLiveRace: () -> Unit = {},
    onOpenRaceReview: () -> Unit = {},
) {
    val context = LocalContext.current
    val tracks = remember { madcarTracks.sortedBy { it.name } }
    var query by remember { mutableStateOf("") }
    var onlyFavorites by remember { mutableStateOf(false) }
    var favorites by remember { mutableStateOf(TrackFavorites.load(context)) }
    var selectedClass by remember { mutableStateOf<CarCatalog.CarClass?>(null) }
    var summaryRefresh by remember { mutableIntStateOf(0) }
    var summaries by remember { mutableStateOf<List<CommunityLapSummary>?>(null) }
    var summaryError by remember { mutableStateOf<String?>(null) }
    var summaryRefreshing by remember { mutableStateOf(false) }
    LaunchedEffect(context) {
        LapTraceSharing.submitSavedSessionLapsOnce(context)
        LapTraceSharing.flushPendingSessionLaps(context)
    }
    LaunchedEffect(context, summaryRefresh) {
        summaryRefreshing = true
        try {
            summaries = LapTraceSharing.benchmarkSummaries(context)
            summaryError = null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            summaryError = error.message ?: "Unable to load community benchmarks"
        }
        summaryRefreshing = false
    }
    LaunchedEffect(context) {
        while (isActive) {
            delay(30_000)
            summaryRefresh++
        }
    }
    LaunchedEffect(context) {
        LapTraceSharing.benchmarkUpdates.collect {
            summaryRefresh++
        }
    }
    HubTelemetryBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            TelemetryHeader()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF132B2A), Color(0xFF11131B))))
                    .clickable(onClick = onOpenLiveRace)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("LIVE RACE VIEW", color = HubTextPrimary, fontWeight = FontWeight.Black)
                    Text(
                        "Track map with every driver, your data, lap times and flags",
                        color = HubTextSecondary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                Text("OPEN", color = HubGreen, fontWeight = FontWeight.Bold)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF2A2013), Color(0xFF11131B))))
                    .clickable(onClick = onOpenRaceReview)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("RACE REVIEW", color = HubTextPrimary, fontWeight = FontWeight.Black)
                    Text(
                        "Replay a finished session with every driver on their own line",
                        color = HubTextSecondary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                Text("OPEN", color = HubGreen, fontWeight = FontWeight.Bold)
            }
            if (!MadPlusState.hasTelemetry) {
                EmptyTelemetryState()
            } else {
                LiveTelemetryHero()
                InputTelemetryCard()
                MotionTelemetryCard()
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "TIME TRIAL COMPARISON",
                    color = HubTextPrimary,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                IconButton(
                    onClick = { summaryRefresh++ },
                    enabled = !summaryRefreshing,
                ) {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = "Refresh community benchmarks",
                        tint = if (summaryRefreshing) HubTextTertiary else HubGreen,
                    )
                }
            }
            if (summaryError != null) {
                Text(
                    if (summaries == null) summaryError.orEmpty()
                    else "Could not refresh; showing the last loaded benchmarks. $summaryError",
                    color = HubAmber,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text(
                "Find each track's fastest available community benchmark, then compare it with your saved laps.",
                color = HubTextSecondary,
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search tracks...", color = HubTextTertiary) },
                leadingIcon = {
                    Icon(Icons.Filled.Search, contentDescription = null, tint = HubTextTertiary)
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = HubSurfaceAlt,
                    unfocusedContainerColor = HubSurfaceAlt,
                    focusedBorderColor = HubBorder,
                    unfocusedBorderColor = HubBorder,
                    focusedTextColor = HubTextPrimary,
                    unfocusedTextColor = HubTextPrimary,
                    cursorColor = HubGreen,
                ),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BenchmarkFilterPill("All", !onlyFavorites) { onlyFavorites = false }
                BenchmarkFilterPill(
                    if (favorites.isEmpty()) "Favorites" else "Favorites · ${favorites.size}",
                    onlyFavorites,
                ) { onlyFavorites = true }
            }
            androidx.compose.foundation.lazy.LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    BenchmarkFilterPill("All classes", selectedClass == null) {
                        selectedClass = null
                    }
                }
                items(CarCatalog.racingClasses) { carClass ->
                    BenchmarkFilterPill(carClass.label, selectedClass == carClass) {
                        selectedClass = carClass
                    }
                }
            }
            val shownTracks = remember(query, onlyFavorites, favorites, tracks) {
                tracks.filter { !onlyFavorites || it.id in favorites }
                    .filter {
                        query.isBlank() ||
                            it.name.contains(query, ignoreCase = true) ||
                            it.country.contains(query, ignoreCase = true)
                    }
                    .sortedByDescending { it.id in favorites }
            }
            if (onlyFavorites && shownTracks.isEmpty() && query.isBlank()) {
                HubCard {
                    Text("No favorite tracks yet", color = HubTextPrimary)
                    Text(
                        "Tap the heart on any track to add it to your comparison browser.",
                        color = HubTextSecondary,
                    )
                }
            } else {
                shownTracks.forEach { track ->
                    val trackSummaries = summaries.orEmpty()
                        .filter { it.trackId == track.id }
                    val displayed = if (selectedClass == null) {
                        trackSummaries.minByOrNull { it.lapTimeMs }
                    } else {
                        trackSummaries.firstOrNull { it.carClass == selectedClass }
                    }
                    CommunityTrackCard(
                        track = track,
                        benchmark = displayed,
                        loading = summaries == null && summaryRefreshing,
                        unavailable = summaries == null && summaryError != null,
                        favorite = track.id in favorites,
                        onFavorite = {
                            favorites = if (track.id in favorites) favorites - track.id
                            else favorites + track.id
                            TrackFavorites.save(context, favorites)
                        },
                        onClick = { onOpenTrack(track.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CommunityTrackCard(
    track: Track,
    benchmark: CommunityLapSummary?,
    loading: Boolean,
    unavailable: Boolean,
    favorite: Boolean,
    onFavorite: () -> Unit,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val photo = remember(track.id, context) { trackPhotoDrawableId(context, track.id) }
    val shape = RoundedCornerShape(18.dp)
    Box(
        Modifier.fillMaxWidth()
            .height(150.dp)
            .clip(shape)
            .background(HubSurface)
            .border(1.dp, HubBorder, shape)
            .clickable(onClick = onClick),
    ) {
        if (photo != 0) {
            Image(
                painter = painterResource(photo),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Box(
                Modifier.fillMaxSize()
                    .background(Brush.linearGradient(listOf(HubSurface, HubSurfaceAlt))),
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to HubBackground.copy(alpha = 0.97f),
                    0.34f to HubBackground.copy(alpha = 0.80f),
                    0.62f to HubBackground.copy(alpha = 0.20f),
                    1f to HubBackground.copy(alpha = 0.60f),
                ),
            ),
        )
        Row(
            Modifier.fillMaxSize().padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 2.dp),
        ) {
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(track.flagEmoji, fontSize = 28.sp)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            track.name,
                            color = HubTextPrimary,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            track.country,
                            color = HubTextSecondary,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                TrackOutline(
                    variant = track.outlineVariant,
                    trackId = track.id,
                    color = HubGreen,
                    strokeWidthDp = 2f,
                    modifier = Modifier.size(width = 156.dp, height = 64.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            val badgeShape = RoundedCornerShape(14.dp)
            Column(
                Modifier.fillMaxHeight().width(112.dp).clip(badgeShape)
                    .background(Color.Black.copy(alpha = 0.58f))
                    .border(1.dp, Color.White.copy(alpha = 0.08f), badgeShape)
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    if (track.isPlaceholder) "REVERSE · PLACEHOLDER"
                    else benchmark?.let {
                        if (it.traceAvailable) "SHARED TRACE · ${it.carClass.label}"
                        else "MAD+ SESSION · ${it.carClass.label}"
                    } ?: "MAD+ SESSION",
                    color = HubTextTertiary,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    if (track.isPlaceholder) "—"
                    else benchmark?.let { formatTelemetryLap(it.lapTimeMs) } ?: "—",
                    color = HubTextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    if (track.isPlaceholder) "Coming soon"
                    else benchmark?.driverName ?: when {
                        loading -> "Loading…"
                        unavailable -> "Unavailable"
                        else -> "No benchmark"
                    },
                    color = HubTextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(Modifier.fillMaxHeight().width(44.dp)) {
                IconButton(
                    onClick = onFavorite,
                    modifier = Modifier.align(Alignment.TopCenter).size(40.dp),
                ) {
                    Icon(
                        if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = if (favorite) "Remove from favorites" else "Add to favorites",
                        tint = if (favorite) HubGreen else HubTextPrimary,
                    )
                }
                Icon(
                    Icons.Filled.ArrowForward,
                    contentDescription = "Open ${track.name} benchmark details",
                    tint = HubTextSecondary,
                    modifier = Modifier.align(Alignment.Center).size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun BenchmarkFilterPill(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        modifier = Modifier.clip(CircleShape)
            .background(if (selected) HubGreen else HubSurface)
            .border(1.dp, if (selected) HubGreen else HubBorder, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        color = if (selected) HubTextOnAccent else HubTextSecondary,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        maxLines = 1,
    )
}

@Composable
fun CommunityTrackDetailScreen(
    trackId: String,
    onOpenLapAnalysis: (Long) -> Unit,
) {
    val context = LocalContext.current
    val track = remember(trackId) { findTrack(trackId) }
    var refresh by remember(trackId) { mutableIntStateOf(0) }
    var summaries by remember(trackId) { mutableStateOf<List<CommunityLapSummary>?>(null) }
    var benchmarkError by remember(trackId) { mutableStateOf<String?>(null) }
    var localLaps by remember(trackId) {
        mutableStateOf<Result<Pair<List<LapTrace>, List<DrivingSession>>>?>(null)
    }

    LaunchedEffect(trackId, refresh) {
        if (track?.isPlaceholder == true) return@LaunchedEffect
        try {
            summaries = LapTraceSharing.benchmarkSummaries(context)
                .filter { it.trackId == trackId }
            benchmarkError = null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            benchmarkError = error.message ?: "Unable to load community benchmarks"
        }
    }
    LaunchedEffect(trackId) {
        if (track?.isPlaceholder == true) return@LaunchedEffect
        LapTraceSharing.submitSavedSessionLapsOnce(context)
        LapTraceSharing.flushPendingSessionLaps(context)
    }
    LaunchedEffect(trackId) {
        if (track?.isPlaceholder == true) return@LaunchedEffect
        LapTraceSharing.benchmarkUpdates.collect {
            refresh++
        }
    }
    LaunchedEffect(trackId) {
        if (track?.isPlaceholder == true) return@LaunchedEffect
        while (isActive) {
            delay(30_000)
            refresh++
        }
    }
    LaunchedEffect(trackId) {
        if (track?.isPlaceholder == true) return@LaunchedEffect
        try {
            localLaps = Result.success(
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    LapTraceStore.all(context) to SessionHistory(context).all()
                },
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            localLaps = Result.failure(error)
        }
    }

    if (track == null) {
        Box(
            Modifier.fillMaxSize().background(HubBackground),
            contentAlignment = Alignment.Center,
        ) {
            Text("Track not found", color = HubTextSecondary)
        }
        return
    }

    val photo = remember(track.id, context) { trackPhotoDrawableId(context, track.id) }
    if (track.isPlaceholder) {
        HubTelemetryBackdrop {
            Column(
                Modifier.fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    Modifier.fillMaxWidth()
                        .height(210.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(HubSurface),
                ) {
                    if (photo != 0) {
                        Image(
                            painter = painterResource(photo),
                            contentDescription = "${track.name} circuit",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    }
                    TrackOutline(
                        variant = track.outlineVariant,
                        trackId = track.id,
                        color = HubGreen,
                        modifier = Modifier.align(Alignment.Center).size(180.dp, 112.dp),
                    )
                    Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                        Text(
                            "${track.flagEmoji}  ${track.name}",
                            color = HubTextPrimary,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Black,
                        )
                        Text(
                            "REVERSE LAYOUT · PLACEHOLDER",
                            color = HubTextSecondary,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
                HubCard {
                    Text(
                        "Reverse timing and benchmarks are coming later.",
                        color = HubTextPrimary,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "No lap timing, records, or community benchmark data is enabled for this layout yet.",
                        color = HubTextSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        return
    }

    val traces = localLaps?.getOrNull()?.first.orEmpty()
    val sessions = localLaps?.getOrNull()?.second.orEmpty()
    HubTelemetryBackdrop {
        Column(
            Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                Modifier.fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(HubSurface),
            ) {
                if (photo != 0) {
                    Image(
                        painter = painterResource(photo),
                        contentDescription = "${track.name} circuit",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to HubBackground.copy(alpha = 0.08f),
                            0.48f to HubBackground.copy(alpha = 0.18f),
                            1f to HubBackground.copy(alpha = 0.92f),
                        ),
                    ),
                )
                TrackOutline(
                    variant = track.outlineVariant,
                    trackId = track.id,
                    color = HubGreen,
                    modifier = Modifier.align(Alignment.Center).size(180.dp, 112.dp),
                )
                Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                    Text(
                        "${track.flagEmoji}  ${track.name}",
                        color = HubTextPrimary,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Black,
                    )
                    Text(
                        "${track.country}  ·  FORWARD LAYOUT",
                        color = HubTextSecondary,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "COMMUNITY BENCHMARKS",
                        color = HubTextPrimary,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "Fastest Mad+ app-recorded lap for each car class",
                        color = HubTextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                IconButton(onClick = { refresh++ }) {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = "Refresh ${track.name} benchmarks",
                        tint = HubGreen,
                    )
                }
            }
            benchmarkError?.let {
                Text("Benchmarks could not be refreshed: $it", color = HubAmber)
            }
            val benchmarkRows = summaries.orEmpty()
            CarCatalog.racingClasses.forEach { carClass ->
                val benchmark = benchmarkRows.firstOrNull { it.carClass == carClass }
                val classTraces = traces.filter {
                    it.trackId == track.id &&
                        CarCatalog.find(it.carId)?.carClass == carClass
                }
                val bestSession = sessions.asSequence()
                    .filter { it.trackId == track.id }
                    .filter { CarCatalog.find(it.carId)?.carClass == carClass }
                    .mapNotNull { session ->
                        session.bestMs?.let { bestMs -> bestMs to session }
                    }
                    .minByOrNull { it.first }
                    ?.second
                val bestTrace = if (bestSession != null) {
                    classTraces.firstOrNull { it.sessionId == bestSession.id }
                } else {
                    classTraces.minByOrNull { it.lapTimeMs }
                }
                CommunityClassBenchmarkCard(
                    carClass = carClass,
                    benchmark = benchmark,
                    localTimeMs = bestSession?.bestMs ?: bestTrace?.lapTimeMs,
                    localTraceSessionId = bestTrace?.sessionId,
                    localLapCount = bestSession?.lapsMs?.size ?: 0,
                    loading = summaries == null,
                    localLoading = localLaps == null,
                    error = benchmarkError,
                    localError = localLaps?.exceptionOrNull()?.message,
                    onAnalyze = { bestTrace?.let { onOpenLapAnalysis(it.sessionId) } },
                )
            }
            Text(
                "After accepting the current Terms and Privacy Policy, Mad+ automatically shares " +
                    "app-recorded lap benchmarks and session-best telemetry traces while you are signed in. " +
                    "Full-trace comparisons use the fastest available shared lap for the exact track and class.",
                color = HubTextTertiary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun CommunityClassBenchmarkCard(
    carClass: CarCatalog.CarClass,
    benchmark: CommunityLapSummary?,
    localTimeMs: Long?,
    localTraceSessionId: Long?,
    localLapCount: Int,
    loading: Boolean,
    localLoading: Boolean,
    error: String?,
    localError: String?,
    onAnalyze: () -> Unit,
) {
    HubCard(accent = if (benchmark == null) HubBorder else HubGreen.copy(alpha = 0.58f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(carClass.label, color = HubTextPrimary, style = MaterialTheme.typography.titleMedium)
                Text(
                    if (benchmark == null) {
                        when {
                            error != null -> "Benchmark unavailable"
                            loading -> "Loading benchmark…"
                            else -> "No benchmark recorded yet"
                        }
                    } else {
                        benchmark.driverName
                    },
                    color = if (benchmark == null) HubTextTertiary else HubTextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text(
                benchmark?.let { formatTelemetryLap(it.lapTimeMs) } ?: "—",
                color = if (benchmark == null) HubTextTertiary else HubGreen,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black,
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("YOUR BEST", color = HubTextTertiary, style = MaterialTheme.typography.labelSmall)
                Text(
                    localTimeMs?.let(::formatTelemetryLap) ?: when {
                        localError != null -> "Unavailable"
                        localLoading -> "Loading…"
                        else -> "No saved lap"
                    },
                    color = HubTextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            if (localTimeMs != null && benchmark != null) {
                val delta = localTimeMs - benchmark.lapTimeMs
                Text(
                    if (delta == 0L) "ON BENCHMARK"
                    else "${if (delta < 0) "-" else "+"}${formatTelemetryLap(kotlin.math.abs(delta))}",
                    color = if (delta <= 0) HubGreen else HubAmber,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        if (localLapCount > 0) {
            Text(
                "$localLapCount laps in your saved session history",
                color = HubTextTertiary,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        if (localError != null) {
            Text("Saved laps unavailable: $localError", color = HubAmber, style = MaterialTheme.typography.bodySmall)
        }
        if (localTraceSessionId != null) {
            Spacer(Modifier.height(8.dp))
            androidx.compose.material3.Button(onClick = onAnalyze) {
                Text("Analyze saved lap")
            }
        } else if (localTimeMs != null) {
            Text(
                "A detailed graph is unavailable because this session has no saved telemetry trace.",
                color = HubTextTertiary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun trackPhotoDrawableId(context: android.content.Context, trackId: String): Int {
    val imageTrackId = trackId.removeSuffix("-reverse")
    @Suppress("DiscouragedApi")
    return context.resources.getIdentifier(
        "track_" + imageTrackId.replace('-', '_'),
        "drawable",
        context.packageName,
    )
}

private fun formatTelemetryLap(milliseconds: Long): String {
    val time = milliseconds.coerceAtLeast(0)
    return "${time / 60_000}:${(time % 60_000 / 1_000).toString().padStart(2, '0')}." +
        (time % 1_000).toString().padStart(3, '0')
}

@Composable
private fun TelemetryHeader() {
    Column(Modifier.fillMaxWidth()) {
        Text(
            "Telemetry lab",
            color = HubTextPrimary,
            style = MaterialTheme.typography.displaySmall,
        )
        Text(
            "Decoded directly from the live vehicle state",
            color = HubTextSecondary,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun LiveTelemetryHero() {
    HubCard(
        accent = HubGreen.copy(alpha = 0.62f),
        modifier = Modifier.background(
            Brush.linearGradient(listOf(Color(0xFF132B2A), Color(0xFF11131B))),
            RoundedCornerShape(22.dp),
        ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.Speed,
                contentDescription = null,
                tint = HubGreen,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text("LIVE VEHICLE STATE", color = HubTextPrimary, fontWeight = FontWeight.Bold)
                Text(
                    "Actor ${MadPlusState.actorId ?: "--"}  ·  clock ${formatDecimal(MadPlusState.gameClock)} s",
                    color = HubTextTertiary,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Text(
                "${MadPlusState.speedKmh}",
                color = HubTextPrimary,
                fontSize = 34.sp,
                fontWeight = FontWeight.Black,
            )
            Text(" km/h", color = HubTextSecondary, style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TelemetryMetric("GEAR", MadPlusState.gear, HubGreen, Modifier.weight(1f))
            TelemetryMetric("RPM ×3", MadPlusState.rpm.toString(), HubPurple, Modifier.weight(1f))
            TelemetryMetric("WIRE SPEED", formatDecimal(MadPlusState.vectorSpeedKmh), HubCyan, Modifier.weight(1f))
            TelemetryMetric("PING", if (MadPlusState.pingMs >= 0) "${MadPlusState.pingMs} ms" else "--", HubAmber, Modifier.weight(1f))
        }
    }
}

@Composable
private fun InputTelemetryCard() {
    HubCard(accent = HubCyan.copy(alpha = 0.48f)) {
        SectionTitle("DRIVER INPUTS", "Validated control group")
        Spacer(Modifier.height(10.dp))
        InputChannel("THROTTLE", MadPlusState.throttleInput, HubGreen)
        InputChannel("BRAKE", MadPlusState.brakeInput, HubRed)
        InputChannel("CLUTCH", MadPlusState.clutchInput, HubPurple)
        InputChannel("HANDBRAKE", MadPlusState.handbrakeInput, HubAmber)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TelemetryMetric("STEERING", formatSigned(MadPlusState.steeringInput), HubCyan, Modifier.weight(1f))
            TelemetryMetric("DIRECTION", formatDirection(MadPlusState.direction), HubTextPrimary, Modifier.weight(1f))
            TelemetryMetric("FUEL", formatPercent(MadPlusState.fuel), HubAmber, Modifier.weight(1f))
        }
    }
}

@Composable
private fun MotionTelemetryCard() {
    HubCard(accent = HubPurple.copy(alpha = 0.42f)) {
        SectionTitle("MOTION VECTOR", "Authoritative wire values")
        Spacer(Modifier.height(10.dp))
        VectorGraph(
            x = MadPlusState.velocityX,
            y = MadPlusState.velocityY,
            z = MadPlusState.velocityZ,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TelemetryMetric("X", formatDecimal(MadPlusState.velocityX), HubCyan, Modifier.weight(1f))
            TelemetryMetric("Y", formatDecimal(MadPlusState.velocityY), HubCyan, Modifier.weight(1f))
            TelemetryMetric("Z", formatDecimal(MadPlusState.velocityZ), HubCyan, Modifier.weight(1f))
            TelemetryMetric(
                "STATE",
                if (MadPlusState.changingGear == true) "SHIFT" else if (MadPlusState.engineRunning == true) "ON" else "OFF",
                if (MadPlusState.changingGear == true) HubAmber else HubGreen,
                Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Position, quaternion, linear velocity, angular velocity, and controls are shown only when the parser validation group is valid.",
            color = HubTextTertiary,
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun InputChannel(label: String, value: Float?, color: Color) {
    val normalized = value?.coerceIn(0f, 1f) ?: 0f
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = HubTextTertiary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Text(formatPercent(value), color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier.fillMaxWidth().height(7.dp)
                .background(HubSurfaceAlt, RoundedCornerShape(8.dp)),
        ) {
            Box(
                Modifier.fillMaxWidth(normalized).height(7.dp)
                    .background(color, RoundedCornerShape(8.dp)),
            )
        }
    }
}

@Composable
private fun VectorGraph(x: Float?, y: Float?, z: Float?) {
    val values = listOf(x ?: 0f, y ?: 0f, z ?: 0f)
    val max = values.maxOf { kotlin.math.abs(it) }.coerceAtLeast(1f)
    Canvas(
        Modifier.fillMaxWidth().height(76.dp)
            .background(HubBackground, RoundedCornerShape(12.dp))
            .border(1.dp, HubBorder, RoundedCornerShape(12.dp)),
    ) {
        val centerY = size.height / 2f
        drawLine(HubBorder, Offset(0f, centerY), Offset(size.width, centerY), 1.dp.toPx())
        val barWidth = size.width / 5f
        values.forEachIndexed { index, value ->
            val normalized = (value / max).coerceIn(-1f, 1f)
            val height = normalized * size.height * 0.38f
            val left = barWidth * (index * 1.55f + 0.8f)
            drawRect(
                color = if (value >= 0f) HubCyan else HubPurple,
                topLeft = Offset(left, if (height >= 0f) centerY - height else centerY),
                size = Size(barWidth, kotlin.math.abs(height)),
            )
        }
        drawRect(
            color = HubGreen.copy(alpha = 0.55f),
            topLeft = Offset(size.width - 18.dp.toPx(), centerY - 18.dp.toPx()),
            size = Size(10.dp.toPx(), 36.dp.toPx()),
            style = Stroke(2.dp.toPx()),
        )
    }
}

@Composable
private fun TelemetryMetric(label: String, value: String, color: Color, modifier: Modifier) {
    Column(
        modifier = modifier.background(HubSurfaceAlt, RoundedCornerShape(11.dp)).padding(9.dp),
    ) {
        Text(label, color = HubTextTertiary, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(3.dp))
        Text(value, color = color, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun SectionTitle(title: String, subtitle: String) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(title, color = HubTextPrimary, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Text(subtitle, color = HubTextTertiary, fontSize = 10.sp)
    }
}

@Composable
private fun EmptyTelemetryState() {
    HubCard(accent = HubAmber.copy(alpha = 0.48f)) {
        Text("Waiting for a validated vehicle state", color = HubTextPrimary, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            "Start a telemetry session and join the game. The lab will populate from the current 133-byte wire state without synthetic values.",
            color = HubTextSecondary,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun HubTelemetryBackdrop(content: @Composable () -> Unit) {
    com.olzhasstik.madplus.hub.theme.HubBackdrop {
        Column(Modifier.fillMaxSize().padding(bottom = 8.dp)) {
            content()
        }
    }
}

private fun formatDecimal(value: Float?): String =
    value?.takeIf { it.isFinite() }?.let { "%.2f".format(it) } ?: "--"

private fun formatPercent(value: Float?): String =
    value?.takeIf { it.isFinite() }?.let { "${(it.coerceIn(0f, 1f) * 100f).toInt()}%" } ?: "--"

private fun formatSigned(value: Float?): String =
    value?.takeIf { it.isFinite() }?.let { "%+.2f".format(it) } ?: "--"

private fun formatDirection(value: Int?): String = when (value) {
    -1 -> "REVERSE"
    0 -> "NEUTRAL"
    1 -> "FORWARD"
    else -> "--"
}
