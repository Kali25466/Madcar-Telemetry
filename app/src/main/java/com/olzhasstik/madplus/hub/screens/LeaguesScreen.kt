package com.olzhasstik.madplus.hub.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.olzhasstik.madplus.hub.components.RemoteImage
import com.olzhasstik.madplus.hub.theme.*
import com.olzhasstik.madplus.leagues.LeagueInfo
import com.olzhasstik.madplus.leagues.LeagueRepository
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale








private const val CHAMY_INVITE_URL =
    "https://discord.com/oauth2/authorize?client_id=1475229308497821879" +
        "&permissions=8836764281600832&integration_type=0&scope=applications.commands+bot"

private sealed interface LeaguesUi {
    data object Loading : LeaguesUi
    data class Ready(val leagues: List<LeagueInfo>) : LeaguesUi
    data class Failed(val message: String) : LeaguesUi
}

@Composable
fun LeaguesScreen(
    accessToken: String,
    showAddDialog: Boolean,
    onDismissAddDialog: () -> Unit,
    onLeagueClick: (String) -> Unit,
) {
    val context = LocalContext.current
    val repository = remember { LeagueRepository(context.applicationContext) }
    var reload by remember { mutableStateOf(0) }
    var state by remember { mutableStateOf<LeaguesUi>(LeaguesUi.Loading) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(accessToken, reload) {
        state = LeaguesUi.Loading
        state = try {
            LeaguesUi.Ready(repository.list(accessToken))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LeaguesUi.Failed(e.message ?: "Could not load leagues")
        }
    }

    if (showAddDialog) AddLeagueDialog(onDismiss = onDismissAddDialog)

    HubPage {
        when (val current = state) {
            LeaguesUi.Loading -> Box(
                modifier = Modifier.fillMaxWidth().padding(top = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = HubCyan)
            }

            is LeaguesUi.Failed -> HubStatusBanner(
                title = "Couldn't load leagues",
                message = current.message,
                status = HubBannerStatus.ERROR,
                actionLabel = "Retry",
                onAction = { reload++ },
            )

            is LeaguesUi.Ready -> {
                if (current.leagues.isEmpty()) {
                    HubEmptyState(
                        title = "No leagues yet",
                        message = "Tap + to add your server. Once Chamy is in your Discord, your league shows up here with its calendar and standings.",
                        actionLabel = "Refresh",
                        onAction = { reload++ },
                    )
                } else {
                    if (current.leagues.size > 4) {
                        LeagueSearchField(query, onQueryChange = { query = it })
                    }
                    val filtered = remember(current.leagues, query) {
                        if (query.isBlank()) current.leagues
                        else current.leagues.filter { league ->
                            league.displayName.contains(query, ignoreCase = true) ||
                                league.series.orEmpty().any { it.name?.contains(query, ignoreCase = true) == true }
                        }
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 16.dp),
                    ) {
                        items(filtered, key = { it.guildId ?: it.displayName }) { league ->
                            LeagueCard(league, onClick = { league.guildId?.let(onLeagueClick) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddLeagueDialog(onDismiss: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HubSurface,
        titleContentColor = HubTextPrimary,
        textContentColor = HubTextSecondary,
        icon = { Icon(Icons.Filled.EmojiEvents, contentDescription = null, tint = HubGreen) },
        title = { Text("Add your league", fontWeight = FontWeight.Bold) },
        text = {
            Text(
                "To list your server here, add Chamy to your Discord. Chamy reads your " +
                    "announcement and standings channels and keeps your calendar, standings " +
                    "and race hosts up to date on its own — your league usually appears " +
                    "within a few hours.",
            )
        },
        confirmButton = {
            TextButton(onClick = {
                runCatching { uriHandler.openUri(CHAMY_INVITE_URL) }
                onDismiss()
            }) {
                Text("Add Chamy to Discord", color = HubGreen, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Not now", color = HubTextTertiary)
            }
        },
    )
}

@Composable
private fun LeagueSearchField(query: String, onQueryChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text("Search leagues...", color = HubTextTertiary) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = HubTextTertiary) },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = HubSurface,
            unfocusedContainerColor = HubSurface,
            focusedBorderColor = HubBorder,
            unfocusedBorderColor = HubBorder,
            focusedTextColor = HubTextPrimary,
            unfocusedTextColor = HubTextPrimary,
            cursorColor = HubGreen,
        ),
    )
}

@Composable
private fun LeagueCard(league: LeagueInfo, onClick: () -> Unit) {
    val accent = leagueAccent(league)
    val next = league.nextEvent()
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(HubSurface)
            .border(1.dp, HubBorder, shape)
            .clickable(onClick = onClick)
            .padding(14.dp),
    ) {
        league.bannerUrl?.takeIf { it.isNotBlank() }?.let { banner ->
            LeagueBanner(banner, accent, height = 92.dp)
            Spacer(Modifier.height(12.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            LeagueBadge(league, 46.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    league.displayName,
                    color = HubTextPrimary,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    leagueSubtitle(league),
                    color = HubTextTertiary,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = HubTextTertiary)
        }
        league.description?.takeIf { it.isNotBlank() }?.let { description ->
            Spacer(Modifier.height(10.dp))
            Text(
                description,
                color = HubTextSecondary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (next != null) "NEXT RACE" else "SCHEDULE",
                    color = HubTextTertiary,
                    style = MaterialTheme.typography.labelSmall,
                )
                val line = when {
                    next != null -> listOfNotNull(
                        next.title?.takeIf { it.isNotBlank() },
                        next.startsAt?.let(::formatEventTime),
                    ).joinToString(" · ")
                    !league.raceSchedule?.summary.isNullOrBlank() -> league.raceSchedule?.summary.orEmpty()
                    else -> "No races announced"
                }
                Text(
                    line,
                    color = if (next != null) accent else HubTextSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            league.memberCount?.takeIf { it > 0 }?.let { count ->
                Spacer(Modifier.width(10.dp))
                HubPill("$count members", HubCyan)
            }
        }
        league.inviteUrl?.takeIf { it.isNotBlank() }?.let { url ->
            Spacer(Modifier.height(12.dp))
            JoinServerButton(url)
        }
    }
}

@Composable
private fun JoinServerButton(url: String) {
    val uriHandler = LocalUriHandler.current
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(HubGreen.copy(alpha = 0.12f))
            .border(1.dp, HubGreen.copy(alpha = 0.4f), shape)
            .clickable { runCatching { uriHandler.openUri(url) } }
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.OpenInNew, contentDescription = null, tint = HubGreen, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            "Join Discord server",
            color = HubGreen,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
        )
    }
}



private val leaguePalette = listOf(HubPurple, HubCyan, HubGreen, HubAmber)

internal fun leagueAccent(league: LeagueInfo): Color {
    val seed = (league.guildId ?: league.displayName).hashCode() and Int.MAX_VALUE
    return leaguePalette[seed % leaguePalette.size]
}

internal fun leagueSubtitle(league: LeagueInfo): String {
    val series = league.series.orEmpty()
        .mapNotNull { it.name?.takeIf { name -> name.isNotBlank() } }
        .take(3)
    return when {
        series.isNotEmpty() -> series.joinToString(" · ")
        !league.ownerName.isNullOrBlank() -> "Run by ${league.ownerName}"
        else -> "Discord league"
    }
}


@Composable
internal fun LeagueBadge(league: LeagueInfo, size: Dp) {
    val accent = leagueAccent(league)
    val shape = RoundedCornerShape(size * 0.27f)
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(accent.copy(alpha = 0.18f))
            .border(1.dp, accent.copy(alpha = 0.4f), shape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            league.displayName.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#",
            color = accent,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Black,
        )
        RemoteImage(
            url = league.iconUrl,
            contentDescription = league.displayName,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
internal fun LeagueBanner(url: String, accent: Color, height: Dp) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(12.dp))
            .background(accent.copy(alpha = 0.12f)),
    ) {
        RemoteImage(url = url, contentDescription = null, modifier = Modifier.fillMaxSize())
    }
}


internal fun formatEventTime(epochMs: Long): String {
    val zoned = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault())
    val today = LocalDate.now()
    val day = when (zoned.toLocalDate()) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        else -> zoned.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH))
    }
    return "$day ${zoned.format(DateTimeFormatter.ofPattern("HH:mm"))}"
}

internal fun formatUpdatedAgo(epochMs: Long, now: Long = System.currentTimeMillis()): String {
    val minutes = ((now - epochMs) / 60_000L).coerceAtLeast(0L)
    return when {
        minutes < 2 -> "just now"
        minutes < 60 -> "${minutes}m ago"
        minutes < 48 * 60 -> "${minutes / 60}h ago"
        else -> "${minutes / (24 * 60)}d ago"
    }
}

internal fun formatPoints(value: Double): String =
    if (value % 1.0 == 0.0) value.toLong().toString()
    else String.format(Locale.US, "%.1f", value)


internal fun localHourLabels(utcHours: List<Int>): String {
    val today = LocalDate.now(ZoneOffset.UTC)
    val format = DateTimeFormatter.ofPattern("HH:mm")
    return utcHours
        .map { hour ->
            today.atTime(hour.coerceIn(0, 23), 0)
                .atOffset(ZoneOffset.UTC)
                .atZoneSameInstant(ZoneId.systemDefault())
        }
        .sortedBy { it.toLocalTime() }
        .joinToString(", ") { it.format(format) }
}
