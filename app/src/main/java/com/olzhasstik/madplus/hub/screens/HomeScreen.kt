package com.olzhasstik.madplus.hub.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olzhasstik.madplus.hub.components.LevelBadge
import com.olzhasstik.madplus.hub.components.RemoteImage
import com.olzhasstik.madplus.hub.i18n.LocalStrings
import com.olzhasstik.madplus.hub.theme.*
import com.olzhasstik.madplus.hub.data.CarCatalog
import com.olzhasstik.madplus.hub.data.DrivingSession
import com.olzhasstik.madplus.hub.data.SessionHistory
import com.olzhasstik.madplus.hub.data.TrackRecordsStore
import com.olzhasstik.madplus.hub.data.findTrack
import com.olzhasstik.madplus.leagues.LeagueRepository
import com.olzhasstik.madplus.leagues.MadRating
import com.olzhasstik.madplus.leagues.RatingLoad
import com.olzhasstik.madplus.leagues.UpcomingRace
import com.olzhasstik.madplus.leagues.rememberMyRating
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.remember
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private sealed interface UpcomingUi {
    data object Loading : UpcomingUi
    data object SignedOut : UpcomingUi
    data class Ready(val races: List<UpcomingRace>) : UpcomingUi
    data class Failed(val message: String) : UpcomingUi
}

private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

private fun trackName(id: String?): String =
    id?.let { findTrack(it)?.name ?: it } ?: "Unknown track"

private fun formatDate(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().format(DATE_FMT)

@Composable
fun HomeScreen(
    username: String,
    accountId: String,
    @Suppress("UNUSED_PARAMETER") level: Int = 0,
    @Suppress("UNUSED_PARAMETER") xpProgress: Float = 0f,
    accessToken: String? = null,
    onOpenSessionAnalysis: (Long) -> Unit = {},
    onOpenConnection: () -> Unit = {},
    onOpenTelemetry: () -> Unit = {},
) {
    val context = LocalContext.current
    val records = remember(accountId) {
        TrackRecordsStore(context).personalBests(accountId)
    }
    var sessions by remember { mutableStateOf(SessionHistory(context).all()) }
    LaunchedEffect(Unit) {
        sessions = SessionHistory(context).all()
    }
    val rating by rememberMyRating(accessToken)
    val repository = remember { LeagueRepository(context.applicationContext) }
    val upcoming by produceState<UpcomingUi>(UpcomingUi.Loading, accessToken) {
        value = if (accessToken.isNullOrBlank()) {
            UpcomingUi.SignedOut
        } else {
            try {
                UpcomingUi.Ready(repository.mySessions(accessToken))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UpcomingUi.Failed(e.message ?: "Couldn't load your races")
            }
        }
    }

    HubBackdrop {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item { Box(Modifier.appearIn(0)) { EditorialHero(username, rating) } }
            item { Box(Modifier.appearIn(1)) { PersonalBestsSection(records) } }
            item { Box(Modifier.appearIn(2)) { LastSessionCard(sessions.firstOrNull()) } }
            item { Box(Modifier.appearIn(3)) { UpcomingSessionsSection(upcoming) } }
            item {
                Box(Modifier.appearIn(4)) {
                    RecentTelemetrySection(sessions.take(3), onOpenSessionAnalysis)
                }
            }
        }
    }
}

@Composable
private fun EditorialHero(username: String, rating: RatingLoad) {
    val loaded = (rating as? RatingLoad.Loaded)?.rating
    val value = loaded?.rating
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(HubSurface, RoundedCornerShape(20.dp))
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text("Welcome back", color = HubTextSecondary, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(3.dp))
                Text(username, color = HubTextPrimary, style = MaterialTheme.typography.headlineMedium)
            }
            if (loaded != null && value != null && loaded.placement != true) {
                LevelBadge(
                    level = loaded.level ?: MadRating.levelOf(value),
                    challenger = loaded.challenger == true,
                    size = 52.dp,
                )
            }
        }
        when {
            // Rating yok (henuz yaris yok ya da rating kapali): bar gosterme.
            loaded == null || value == null -> Unit
            loaded.placement == true -> {
                Spacer(Modifier.height(10.dp))
                val done = loaded.races ?: 0
                val total = loaded.placementRaces ?: 10
                LinearProgressIndicator(
                    progress = animatedProgress((done.toFloat() / total).coerceIn(0f, 1f)),
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                    color = HubPurple,
                    trackColor = HubSurfaceAlt,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Placement: $done/$total races",
                    color = HubTextTertiary,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            else -> {
                val (progress, next) = MadRating.levelProgress(value)
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = animatedProgress(progress),
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                    color = HubGreen,
                    trackColor = HubSurfaceAlt,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (next != null) "${(progress * 100).toInt()}% to the next level" else "Max level",
                    color = HubTextTertiary,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
private fun PersonalBestsSection(records: List<com.olzhasstik.madplus.hub.data.TrackRecord>) {
    HubCard(accent = HubGreen.copy(alpha = 0.45f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.EmojiEvents, contentDescription = null, tint = HubGreen)
            Spacer(Modifier.width(8.dp))
            Text("Personal bests", color = HubTextPrimary, style = MaterialTheme.typography.titleMedium)
        }
        if (records.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text("Complete a timed lap to see your track records.", color = HubTextSecondary)
        } else {
            records.sortedBy { trackName(it.trackId) }.forEach { record ->
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(trackName(record.trackId), color = HubTextPrimary)
                    Text(formatRecordTime(record.timeMillis), color = HubGreen)
                }
            }
        }
    }
}

private fun formatRecordTime(value: Long): String =
    "%d:%02d.%03d".format(value / 60_000, (value % 60_000) / 1_000, value % 1_000)

private fun formatGap(value: Long): String =
    "%d.%03d".format(value / 1_000, value % 1_000)

@Composable
private fun LastSessionCard(s: DrivingSession?) {
    val strings = LocalStrings.current
    HubCard(accent = HubPurple.copy(alpha = 0.42f)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.DirectionsCar, contentDescription = null, tint = HubTextSecondary, modifier = Modifier.size(16.dp))
            Text(strings.lastSession, color = HubTextSecondary, style = MaterialTheme.typography.bodyMedium)
        }
        val best = s?.bestMs
        if (s == null || best == null) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Drive a few laps with Mad+ running and your session shows up here.",
                color = HubTextSecondary,
                style = MaterialTheme.typography.bodyMedium,
            )
            return@HubCard
        }

        val carClass = CarCatalog.find(s.carId)?.carClass?.label
        Spacer(Modifier.height(4.dp))
        Text(trackName(s.trackId), color = HubTextPrimary, style = MaterialTheme.typography.titleMedium)
        Text(
            listOfNotNull(formatDate(s.endedAt), carClass, "${s.lapsMs.size} laps").joinToString(" · "),
            color = HubTextTertiary,
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(formatRecordTime(best), color = HubTextPrimary, style = MaterialTheme.typography.headlineMedium)
            val pb = s.pbBeforeMs
            val (label, good) = when {
                pb == null -> "first time here" to true
                best < pb -> "-${formatGap(pb - best)} · new PB" to true
                best == pb -> "= PB" to true
                else -> "+${formatGap(abs(best - pb))} ${strings.vsPb}" to false
            }
            Text(
                label,
                color = if (good) HubGreen else HubRed,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        Spacer(Modifier.height(14.dp))
        val cons by rememberCountUp(s.consistencyPct ?: 0)
        val brk by rememberCountUp(s.brakingPct ?: 0)
        val thr by rememberCountUp(s.fullThrottlePct ?: 0)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HubMetric(strings.consistency, if (s.consistencyPct != null) "$cons%" else "—", accent = HubGreen, modifier = Modifier.weight(1f))
            HubMetric(strings.brake, if (s.brakingPct != null) "$brk%" else "—", accent = HubAmber, modifier = Modifier.weight(1f))
            HubMetric(strings.throttle, if (s.fullThrottlePct != null) "$thr%" else "—", accent = HubCyan, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Brake / throttle: share of driving time on the brake / at full throttle.",
            color = HubTextTertiary,
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun Sparkline(points: List<Float>, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        if (points.size < 2) return@Canvas
        val stepX = size.width / (points.size - 1)
        val path = Path()
        for (index in points.indices) {
            val x = index * stepX
            val y = size.height - (points[index].coerceIn(0f, 1f) * size.height)
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color = HubGreen, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** Tur sureleri -> 0..1 (hizli tur yukarda). Kaza turlari cizgiyi ezmesin diye kirpilir. */
private fun sparkOf(laps: List<Long>): List<Float> {
    if (laps.size < 2) return emptyList()
    val best = laps.min()
    val clipped = laps.map { minOf(it, best * 13 / 10) }
    val worst = clipped.max()
    val span = (worst - best).coerceAtLeast(1)
    return clipped.map { 1f - (it - best).toFloat() / span }
}

@Composable
private fun UpcomingSessionsSection(state: UpcomingUi) {
    val strings = LocalStrings.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(strings.upcomingSessions, color = HubTextPrimary, style = MaterialTheme.typography.titleMedium)
        when (state) {
            UpcomingUi.Loading -> HubCard {
                Text("Loading your races…", color = HubTextTertiary, style = MaterialTheme.typography.bodyMedium)
            }
            UpcomingUi.SignedOut -> HubCard {
                Text("Sign in with Discord to see your league races here.", color = HubTextSecondary, style = MaterialTheme.typography.bodyMedium)
            }
            is UpcomingUi.Failed -> HubCard {
                Text("Couldn't load your races: ${state.message}", color = HubTextTertiary, style = MaterialTheme.typography.bodyMedium)
            }
            is UpcomingUi.Ready -> if (state.races.isEmpty()) {
                HubCard {
                    Text(
                        "No races on your calendar. Once you have a driver role (like F1 Driver) in a league that has Chamy, its races show up here.",
                        color = HubTextSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                state.races.take(5).forEach { UpcomingRaceCard(it) }
            }
        }
    }
}

@Composable
private fun UpcomingRaceCard(item: UpcomingRace) {
    val r = item.race
    val startsAt = r.startsAt
    val isToday = startsAt != null &&
        Instant.ofEpochMilli(startsAt).atZone(ZoneId.systemDefault()).toLocalDate() == LocalDate.now()
    val whenLabel = startsAt?.let(::formatEventTime) ?: r.timeText.orEmpty()
    val detail = listOfNotNull(
        (r.title?.takeIf { it.isNotBlank() } ?: r.series?.takeIf { it.isNotBlank() }),
        r.track?.takeIf { it.isNotBlank() },
    ).joinToString(" · ").ifBlank { r.roleName.orEmpty() }

    HubCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(HubPurpleDim),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.EmojiEvents, contentDescription = null, tint = HubPurple, modifier = Modifier.size(18.dp))
                RemoteImage(
                    url = item.iconUrl,
                    contentDescription = r.leagueName,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    r.leagueName.orEmpty(),
                    color = HubTextPrimary,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    detail,
                    color = HubTextTertiary,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                whenLabel,
                color = if (isToday) HubGreen else HubTextSecondary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun RecentTelemetrySection(items: List<DrivingSession>, onOpenSessionAnalysis: (Long) -> Unit) {
    val strings = LocalStrings.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(strings.recentTelemetry, color = HubTextPrimary, style = MaterialTheme.typography.titleMedium)
        if (items.isEmpty()) {
            HubCard {
                Text(
                    "Your recent sessions show up here once you've driven with Mad+ running.",
                    color = HubTextSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        items.forEach { s ->
            HubCard(
                modifier = Modifier.clickable { onOpenSessionAnalysis(s.id) },
                accent = HubGreen.copy(alpha = 0.34f),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Speed, contentDescription = null, tint = HubTextSecondary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(trackName(s.trackId), color = HubTextPrimary, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            listOfNotNull(
                                formatDate(s.endedAt),
                                "${s.lapsMs.size} laps",
                                s.bestMs?.let { "best ${formatRecordTime(it)}" },
                            ).joinToString(" · "),
                            color = HubTextTertiary,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Sparkline(sparkOf(s.lapsMs), Modifier.width(70.dp).height(28.dp))
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Tap to compare telemetry",
                    color = HubGreen,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}
