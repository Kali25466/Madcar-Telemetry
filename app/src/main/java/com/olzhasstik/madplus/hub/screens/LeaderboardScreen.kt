package com.olzhasstik.madplus.hub.screens

import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olzhasstik.madplus.hub.components.LevelBadge
import com.olzhasstik.madplus.hub.components.LevelLegend
import com.olzhasstik.madplus.hub.theme.*
import com.olzhasstik.madplus.leagues.MadRating
import com.olzhasstik.madplus.leagues.MyRatingDto
import com.olzhasstik.madplus.leagues.RatingLoad
import com.olzhasstik.madplus.leagues.rememberMyRating
import kotlinx.coroutines.CancellationException
import kotlin.math.roundToInt

private sealed interface TopLoad {
    data object Loading : TopLoad
    data class Loaded(val drivers: List<MyRatingDto>) : TopLoad
    data class Failed(val message: String) : TopLoad
}

private val Bronze = Color(0xFFCD7F32)

/**
 * Mad+ Rating siralamasi: sunucudaki /v1/ratings/top (ilk 15).
 * Kendi siran ekranin altinda sabit durur; satirlara tiklayinca surucu profili acilir.
 */
@Composable
fun LeaderboardScreen(accountId: String, accessToken: String? = null) {
    val context = LocalContext.current
    val myId = remember(accountId) { accountId.removePrefix("discord:") }
    var reload by remember { mutableStateOf(0) }
    var selected by remember { mutableStateOf<MyRatingDto?>(null) }
    val myRating by rememberMyRating(accessToken)

    val load by produceState<TopLoad>(initialValue = TopLoad.Loading, reload) {
        value = TopLoad.Loading
        value = try {
            TopLoad.Loaded(MadRating.loadTop(context.applicationContext))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TopLoad.Failed(e.message ?: "Could not load the leaderboard")
        }
    }

    BackHandler(enabled = selected != null) { selected = null }

    HubPage {
        val profile = selected
        if (profile != null) {
            DriverProfileView(
                initial = profile,
                accessToken = accessToken,
                myId = myId,
                onBack = { selected = null },
                onOpenDriver = { id ->
                    val known = (load as? TopLoad.Loaded)?.drivers?.firstOrNull { it.discordId == id }
                    selected = known ?: MyRatingDto(discordId = id)
                },
            )
            return@HubPage
        }

        Column(
            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            HubPageHeader(
                title = "Leaderboard",
                subtitle = "Top 15 drivers by Mad+ Rating across every league.",
            )

            when (val l = load) {
                TopLoad.Loading -> Box(
                    Modifier.fillMaxWidth().padding(vertical = 40.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = HubGreen, strokeWidth = 2.dp)
                }

                is TopLoad.Failed -> Column(
                    Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "Couldn't load the leaderboard: ${l.message}",
                        color = HubTextSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = { reload++ }) {
                        Text("Retry", color = HubGreen)
                    }
                }

                is TopLoad.Loaded -> {
                    if (l.drivers.isEmpty()) {
                        Text(
                            "No rated drivers yet. Finish a race with Mad+ running to get on the board.",
                            color = HubTextSecondary,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = 24.dp),
                        )
                    } else {
                        LeaderboardCard(l.drivers.take(15), myId, onOpen = { selected = it })
                    }
                }
            }

            // Seviye rozetleri: rating kapaliyken de gorulebilsin.
            var showLevels by remember { mutableStateOf(false) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(HubSurface)
                    .border(1.dp, HubBorder, RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                TextButton(onClick = { showLevels = !showLevels }) {
                    Text(
                        if (showLevels) "Hide rating levels" else "Rating levels",
                        color = HubGreen,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (showLevels) {
                    LevelLegend(Modifier.padding(start = 8.dp, bottom = 12.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        // Ekrana sabit: kaydirma ne olursa olsun kendi siran burada.
        (myRating as? RatingLoad.Loaded)?.rating?.let { me ->
            MyRankCard(me.copy(discordId = me.discordId ?: myId), onClick = { selected = me.copy(discordId = me.discordId ?: myId) })
        }
    }
}

@Composable
private fun MyRankCard(me: MyRatingDto, onClick: () -> Unit) {
    val placement = me.placement == true
    val rating = me.rating ?: 0.0
    val level = me.level ?: MadRating.levelOf(rating)
    val challenger = me.challenger == true
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(HubGreenDim.copy(alpha = 0.85f))
            .border(1.dp, HubGreen.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (placement) "—" else (me.rank?.let { "#$it" } ?: "—"),
            color = HubGreen,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Black,
            modifier = Modifier.width(44.dp),
        )
        if (!placement) {
            LevelBadge(level = level, challenger = challenger, size = 34.dp)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                (me.name ?: "You") + "  (you)",
                color = HubGreen,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (placement) "Placement ${me.races ?: 0}/${me.placementRaces ?: 10}"
                else if (challenger) "Challenger" else "Level $level",
                color = HubTextTertiary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Text(
            if (placement) "—" else rating.roundToInt().toString(),
            color = HubPurple,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Black,
        )
    }
}

@Composable
private fun LeaderboardCard(drivers: List<MyRatingDto>, myId: String, onOpen: (MyRatingDto) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(HubSurface)
            .border(1.dp, HubBorder, RoundedCornerShape(16.dp)),
    ) {
        drivers.forEachIndexed { index, d ->
            LeaderboardRow(rank = index + 1, driver = d, isMe = d.discordId != null && d.discordId == myId, modifier = Modifier.appearIn(index), onClick = { onOpen(d) })
            if (index != drivers.lastIndex) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 52.dp)
                        .height(1.dp)
                        .background(HubBorder),
                )
            }
        }
    }
}

@Composable
private fun LeaderboardRow(rank: Int, driver: MyRatingDto, isMe: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit = {}) {
    val rating = driver.rating ?: 1000.0
    val level = driver.level ?: MadRating.levelOf(rating)
    val rankColor = when (rank) {
        1 -> HubAmber
        2 -> HubTextPrimary
        3 -> Bronze
        else -> HubTextTertiary
    }
    val challenger = driver.challenger == true
    val details = buildList {
        add(if (challenger) "Challenger" else "Level $level")
        driver.races?.let { add("$it races") }
        driver.wins?.takeIf { it > 0 }?.let { add("$it wins") }
        if (driver.placement == true) add("placement")
    }.joinToString(" · ")

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(if (isMe) HubGreenDim.copy(alpha = 0.45f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            rank.toString(),
            color = rankColor,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = if (rank <= 3) FontWeight.Black else FontWeight.Bold,
            modifier = Modifier.width(30.dp),
        )
        Spacer(Modifier.width(6.dp))
        DriverAvatar(
            name = driver.name ?: "Driver",
            avatarUrl = driver.avatarUrl,
            presence = if (isMe) "online" else driver.presence,
            size = 38.dp,
        )
        Spacer(Modifier.width(10.dp))
        LevelBadge(level = level, challenger = challenger, size = 30.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                (driver.name ?: "Driver") + if (isMe) "  (you)" else "",
                color = if (isMe) HubGreen else HubTextPrimary,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                details,
                color = HubTextTertiary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            rating.roundToInt().toString(),
            color = HubPurple,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Black,
        )
    }
}
