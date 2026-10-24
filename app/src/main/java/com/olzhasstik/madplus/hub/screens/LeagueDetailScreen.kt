package com.olzhasstik.madplus.hub.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olzhasstik.madplus.hub.theme.*
import com.olzhasstik.madplus.leagues.LeagueEvent
import com.olzhasstik.madplus.leagues.LeagueInfo
import com.olzhasstik.madplus.leagues.LeagueRepository
import com.olzhasstik.madplus.leagues.LeagueStanding
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private sealed interface LeagueDetailUi {
    data object Loading : LeagueDetailUi
    data class Ready(val league: LeagueInfo) : LeagueDetailUi
    data class Failed(val message: String) : LeagueDetailUi
}

@Composable
fun LeagueDetailScreen(accessToken: String, guildId: String) {
    val context = LocalContext.current
    val repository = remember { LeagueRepository(context.applicationContext) }
    var reload by remember { mutableStateOf(0) }
    var state by remember { mutableStateOf<LeagueDetailUi>(LeagueDetailUi.Loading) }

    LaunchedEffect(accessToken, guildId, reload) {
        state = LeagueDetailUi.Loading
        state = try {
            LeagueDetailUi.Ready(repository.detail(accessToken, guildId))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LeagueDetailUi.Failed(e.message ?: "Could not load this league")
        }
    }

    HubPage {
        when (val current = state) {
            LeagueDetailUi.Loading -> Box(
                modifier = Modifier.fillMaxWidth().padding(top = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = HubCyan)
            }

            is LeagueDetailUi.Failed -> HubStatusBanner(
                title = "Couldn't load this league",
                message = current.message,
                status = HubBannerStatus.ERROR,
                actionLabel = "Retry",
                onAction = { reload++ },
            )

            is LeagueDetailUi.Ready -> LeagueDetailContent(current.league)
        }
    }
}

@Composable
private fun LeagueDetailContent(league: LeagueInfo) {
    val accent = leagueAccent(league)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        LeagueHeader(league, accent)
        ScheduleCard(league)
        UpcomingCard(league, accent)
        league.standings.orEmpty()
            .filter { !it.rows.isNullOrEmpty() }
            .forEach { StandingsCard(it, accent) }
        HostsCard(league)
        SeriesCard(league)
        ActivityCard(league)
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun LeagueHeader(league: LeagueInfo, accent: Color) {
    val uriHandler = LocalUriHandler.current
    HubCard(accent = accent) {
        league.bannerUrl?.takeIf { it.isNotBlank() }?.let { banner ->
            LeagueBanner(banner, accent, height = 128.dp)
            Spacer(Modifier.height(14.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            LeagueBadge(league, 58.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    league.displayName,
                    color = HubTextPrimary,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Black,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val facts = listOfNotNull(
                    league.memberCount?.takeIf { it > 0 }?.let { "$it members" },
                    league.ownerName?.takeIf { it.isNotBlank() }?.let { "owner $it" },
                )
                if (facts.isNotEmpty()) {
                    Text(facts.joinToString(" · "), color = HubTextSecondary, style = MaterialTheme.typography.bodyMedium)
                }
                league.updatedAt?.let {
                    Text("Updated ${formatUpdatedAgo(it)}", color = HubTextTertiary, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        league.description?.takeIf { it.isNotBlank() }?.let { description ->
            Spacer(Modifier.height(12.dp))
            Text(description, color = HubTextSecondary, style = MaterialTheme.typography.bodyMedium)
        }
        league.inviteUrl?.takeIf { it.isNotBlank() }?.let { url ->
            Spacer(Modifier.height(14.dp))
            HubAccentButton(
                text = "Open Discord",
                icon = Icons.Filled.OpenInNew,
                onClick = { runCatching { uriHandler.openUri(url) } },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ScheduleCard(league: LeagueInfo) {
    val schedule = league.raceSchedule
    val summary = schedule?.summary?.takeIf { it.isNotBlank() }
    val days = schedule?.days.orEmpty().filter { it.isNotBlank() }
    val times = schedule?.times.orEmpty().filter { it.isNotBlank() }
    if (summary == null && days.isEmpty() && times.isEmpty()) return

    HubCard {
        HubSectionHeader("Race schedule", accent = HubGreen)
        Spacer(Modifier.height(10.dp))
        if (summary != null) {
            Text(summary, color = HubTextPrimary, style = MaterialTheme.typography.bodyMedium)
        }
        if (days.isNotEmpty() || times.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                (days + times).joinToString("  ·  "),
                color = HubGreen,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun UpcomingCard(league: LeagueInfo, accent: Color) {
    val now = System.currentTimeMillis()
    val dated = league.calendar.orEmpty()
        .filter { (it.startsAt ?: 0L) > now - 2L * 60L * 60L * 1000L }
        .sortedBy { it.startsAt }
    val undated = league.calendar.orEmpty().filter { it.startsAt == null && !it.timeText.isNullOrBlank() }
    val events = dated + undated

    HubCard {
        HubSectionHeader("Upcoming races", detail = if (events.isEmpty()) null else "${events.size}", accent = accent)
        Spacer(Modifier.height(10.dp))
        if (events.isEmpty()) {
            Text("No races announced yet.", color = HubTextSecondary, style = MaterialTheme.typography.bodyMedium)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                events.forEach { EventRow(it, accent) }
            }
            Spacer(Modifier.height(8.dp))
            Text("Times are in your phone's time zone.", color = HubTextTertiary, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun EventRow(event: LeagueEvent, accent: Color) {
    val zoned = event.startsAt?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(
            modifier = Modifier
                .width(52.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(accent.copy(alpha = 0.14f))
                .padding(vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                zoned?.dayOfMonth?.toString() ?: "?",
                color = accent,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Black,
            )
            Text(
                zoned?.format(DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH))?.uppercase() ?: "TBA",
                color = HubTextSecondary,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            val title = event.title?.takeIf { it.isNotBlank() }
                ?: event.series?.takeIf { it.isNotBlank() }
                ?: "Race"
            Text(title, color = HubTextPrimary, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val details = listOfNotNull(
                event.series?.takeIf { it.isNotBlank() && it != title },
                event.track?.takeIf { it.isNotBlank() },
                event.host?.takeIf { it.isNotBlank() }?.let { "host $it" },
            )
            if (details.isNotEmpty()) {
                Text(details.joinToString(" · "), color = HubTextTertiary, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            event.startsAt?.let(::formatEventTime) ?: event.timeText.orEmpty(),
            color = accent,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
        )
    }
}

@Composable
private fun StandingsCard(standing: LeagueStanding, accent: Color) {
    val rows = standing.rows.orEmpty().filter { !it.name.isNullOrBlank() }
    if (rows.isEmpty()) return
    val asOf = standing.asOf?.let {
        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))
    }

    HubCard {
        HubSectionHeader(
            standing.series?.takeIf { it.isNotBlank() } ?: "Standings",
            detail = asOf?.let { "as of $it" },
            accent = HubAmber,
        )
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            Text("POS", color = HubTextTertiary, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(40.dp))
            Text("DRIVER", color = HubTextTertiary, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
            Text("PTS", color = HubTextTertiary, style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.height(6.dp))
        rows.forEachIndexed { index, row ->
            val position = row.position?.toInt() ?: (index + 1)
            val podium = when (position) {
                1 -> HubAmber
                2 -> Color(0xFFC9CED6)
                3 -> Color(0xFFD08B4F)
                else -> null
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (index % 2 == 0) HubSurfaceAlt.copy(alpha = 0.55f) else Color.Transparent)
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "P$position",
                    color = podium ?: HubTextSecondary,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.width(40.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(row.name.orEmpty(), color = HubTextPrimary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    row.team?.takeIf { it.isNotBlank() }?.let {
                        Text(it, color = HubTextTertiary, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Text(
                    row.points?.let(::formatPoints) ?: "—",
                    color = if (position == 1) accent else HubTextPrimary,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun HostsCard(league: LeagueInfo) {
    val hosts = league.hosts.orEmpty().filter { !it.name.isNullOrBlank() }
    if (hosts.isEmpty()) return
    HubCard {
        HubSectionHeader("Race hosts", accent = HubPurple)
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            hosts.forEach { host ->
                Column {
                    Text(host.name.orEmpty(), color = HubTextPrimary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    host.detail?.takeIf { it.isNotBlank() }?.let {
                        Text(it, color = HubTextTertiary, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun SeriesCard(league: LeagueInfo) {
    val series = league.series.orEmpty().filter { !it.name.isNullOrBlank() }
    if (series.isEmpty()) return
    HubCard {
        HubSectionHeader("Championships", accent = HubCyan)
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            series.forEach { item ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(item.name.orEmpty(), color = HubTextPrimary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        item.format?.takeIf { it.isNotBlank() }?.let {
                            Text(it, color = HubTextTertiary, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    item.status?.takeIf { it.isNotBlank() }?.let { status ->
                        val color = when (status.lowercase()) {
                            "active" -> HubGreen
                            "upcoming" -> HubCyan
                            else -> HubTextTertiary
                        }
                        HubPill(status.replaceFirstChar { it.uppercase() }, color)
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivityCard(league: LeagueInfo) {
    val days = league.busiestDays.orEmpty().filter { it.isNotBlank() }
    val hours = league.peakHoursUtc.orEmpty()
    if (days.isEmpty() && hours.isEmpty()) return
    HubCard {
        HubSectionHeader("When it's busy", accent = HubGreen)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (days.isNotEmpty()) {
                HubMetric(label = "Busiest days", value = days.joinToString(", "), modifier = Modifier.weight(1f))
            }
            if (hours.isNotEmpty()) {
                HubMetric(label = "Peak hours", value = localHourLabels(hours), modifier = Modifier.weight(1f))
            }
        }
    }
}
