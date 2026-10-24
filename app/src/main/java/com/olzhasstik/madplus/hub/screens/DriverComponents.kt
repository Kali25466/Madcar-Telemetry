package com.olzhasstik.madplus.hub.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olzhasstik.madplus.hub.components.LevelBadge
import com.olzhasstik.madplus.hub.components.LevelTier
import com.olzhasstik.madplus.hub.components.RemoteImage
import com.olzhasstik.madplus.hub.data.findTrack
import com.olzhasstik.madplus.hub.theme.HubBorder
import com.olzhasstik.madplus.hub.theme.HubGreen
import com.olzhasstik.madplus.hub.theme.HubPurple
import com.olzhasstik.madplus.hub.theme.HubSurface
import com.olzhasstik.madplus.hub.theme.HubTextPrimary
import com.olzhasstik.madplus.hub.theme.HubTextSecondary
import com.olzhasstik.madplus.hub.theme.HubTextTertiary
import com.olzhasstik.madplus.leagues.LobbyCdn
import com.olzhasstik.madplus.leagues.MadRating
import com.olzhasstik.madplus.leagues.MyRatingDto
import com.olzhasstik.madplus.leagues.RaceDetailDto
import com.olzhasstik.madplus.leagues.RatingPointDto
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val DotOnline = Color(0xFF22C55E)
private val DotRace = Color(0xFFF59E0B)
private val DotOffline = Color(0xFF6B7280)
private val Loss = Color(0xFFEF5350)

/** Pist: bilinen Mad+ pist kimligiyse adi, degilse (lig sonucundaki) yazi oldugu gibi. */
internal fun trackLabel(raw: String?): String {
    val value = raw?.trim().orEmpty()
    if (value.isEmpty()) return "Unknown track"
    return findTrack(value)?.name ?: value
}

private fun presenceColor(presence: String?) = when (presence) {
    "race" -> DotRace
    "online" -> DotOnline
    else -> DotOffline
}

private fun presenceLabel(presence: String?) = when (presence) {
    "race" -> "In race"
    "online" -> "Online"
    else -> "Offline"
}

/** Profil fotosu + sag altinda kucuk durum topu (yesil online, turuncu yarista, gri offline). */
@Composable
internal fun DriverAvatar(
    name: String,
    avatarUrl: String?,
    presence: String?,
    size: Dp = 40.dp,
    showDot: Boolean = true,
) {
    val context = LocalContext.current
    val url = remember(avatarUrl) { LobbyCdn.proxied(context, avatarUrl) }
    val dot = (size.value * 0.34f).coerceAtLeast(10f).dp
    Box(Modifier.size(size)) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(Color(0xFF23262B)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                name.trim().take(1).uppercase(),
                color = HubTextPrimary,
                fontSize = (size.value * 0.42f).sp,
                fontWeight = FontWeight.SemiBold,
            )
            RemoteImage(url = url, contentDescription = null, modifier = Modifier.fillMaxSize())
        }
        if (showDot) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(dot)
                    .background(HubSurface, CircleShape)
                    .padding(2.dp)
                    .background(presenceColor(presence), CircleShape),
            )
        }
    }
}

private val shortDate: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

private fun dateOf(millis: Long?): String =
    millis?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(shortDate) }.orEmpty()

private fun signed(v: Double): String {
    val rounded = (v * 10).roundToInt() / 10.0
    return if (rounded > 0) "+$rounded" else rounded.toString()
}

/** Bir yarisin pisti ve tam siralamasi. Satira tiklayinca o suruculun profili acilir. */
@Composable
internal fun RaceDetailDialog(
    raceId: String,
    fallbackTrack: String?,
    accessToken: String?,
    myId: String?,
    onOpenDriver: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val load by produceState<Result<RaceDetailDto?>?>(initialValue = null, raceId, accessToken) {
        value = if (accessToken.isNullOrBlank()) Result.success(null) else try {
            Result.success(MadRating.loadRace(context.applicationContext, accessToken, raceId))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    val detail = load?.getOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HubSurface,
        title = {
            Column {
                Text(
                    trackLabel(detail?.track ?: fallbackTrack),
                    color = HubTextPrimary,
                    fontWeight = FontWeight.Bold,
                )
                val date = dateOf(detail?.at)
                if (date.isNotEmpty()) Text(date, color = HubTextTertiary, fontSize = 12.sp)
                if (raceId.isNotBlank()) {
                    Text(
                        "Session code: " + com.olzhasstik.madplus.hub.data.SessionCode.forRace(raceId),
                        color = HubGreen,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                when {
                    load == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = HubGreen, strokeWidth = 2.dp)
                    }
                    load?.isFailure == true -> Text(
                        "Couldn't load the results.",
                        color = HubTextSecondary,
                        fontSize = 14.sp,
                    )
                    detail?.results.isNullOrEmpty() -> Text(
                        "The full standings for this race aren't available.",
                        color = HubTextSecondary,
                        fontSize = 14.sp,
                    )
                    else -> Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    ) {
                        detail!!.results!!.forEachIndexed { index, row ->
                            val id = row.id
                            val me = id != null && id == myId
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (me) HubGreen.copy(alpha = 0.12f) else Color.Transparent)
                                    .then(if (id != null) Modifier.clickable { onOpenDriver(id) } else Modifier)
                                    .padding(horizontal = 6.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    if (row.dnf == true) "DNF" else (row.place ?: (index + 1)).toString(),
                                    color = HubTextTertiary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.width(34.dp),
                                )
                                DriverAvatar(
                                    name = row.name ?: "?",
                                    avatarUrl = row.avatarUrl,
                                    presence = row.presence,
                                    size = 28.dp,
                                    showDot = id != null,
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    row.name ?: "Driver",
                                    color = if (me) HubGreen else HubTextPrimary,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = HubGreen, fontWeight = FontWeight.Bold) }
        },
    )
}

/** Baska bir suruculun profili: ust bilgi, istatistikler ve tiklanabilir yaris gunlugu. */
@Composable
internal fun DriverProfileView(
    initial: MyRatingDto,
    accessToken: String?,
    myId: String?,
    onBack: () -> Unit,
    onOpenDriver: (String) -> Unit,
) {
    val context = LocalContext.current
    val id = initial.discordId
    // Tam profil (history + anlik durum) sunucudan; gelene kadar liste verisi gosterilir.
    val loaded by produceState<MyRatingDto?>(initialValue = null, id, accessToken) {
        value = if (id == null || accessToken.isNullOrBlank()) null else try {
            MadRating.loadDriver(context.applicationContext, accessToken, id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
    val d = loaded ?: initial
    val rating = d.rating ?: 0.0
    val level = d.level ?: MadRating.levelOf(rating)
    val challenger = d.challenger == true
    val placement = d.placement == true
    var openRace by remember { mutableStateOf<RatingPointDto?>(null) }

    openRace?.let { point ->
        RaceDetailDialog(
            raceId = point.raceId.orEmpty(),
            fallbackTrack = point.track,
            accessToken = accessToken,
            myId = myId,
            onOpenDriver = { driver ->
                openRace = null
                onOpenDriver(driver)
            },
            onDismiss = { openRace = null },
        )
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        TextButton(onClick = onBack) { Text("← Leaderboard", color = HubGreen, fontWeight = FontWeight.SemiBold) }

        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(HubSurface)
                .border(1.dp, HubBorder, RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DriverAvatar(d.name ?: "Driver", d.avatarUrl ?: initial.avatarUrl, d.presence ?: initial.presence, size = 64.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    d.name ?: "Driver",
                    color = HubTextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(8.dp).background(presenceColor(d.presence ?: initial.presence), CircleShape),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(presenceLabel(d.presence ?: initial.presence), color = HubTextTertiary, fontSize = 13.sp)
                }
            }
            if (!placement) {
                LevelBadge(level = level, challenger = challenger, size = 44.dp)
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(HubSurface)
                .border(1.dp, HubBorder, RoundedCornerShape(16.dp))
                .padding(vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            ProfileFigure(
                value = if (placement) "—" else rating.roundToInt().toString(),
                label = if (placement) "Placement" else if (challenger) "Challenger" else "Level $level",
                color = if (challenger) LevelTier.Red else HubPurple,
            )
            ProfileFigure((d.wins ?: 0).toString(), "Wins", HubGreen)
            ProfileFigure((d.podiums ?: 0).toString(), "Podiums", HubTextPrimary)
            ProfileFigure((d.races ?: 0).toString(), "Races", HubTextPrimary)
        }

        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(HubSurface)
                .border(1.dp, HubBorder, RoundedCornerShape(16.dp))
                .padding(16.dp),
        ) {
            Text("Race log", color = HubTextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            val history = d.history.orEmpty().reversed().take(20)
            if (history.isEmpty()) {
                Text(
                    if (loaded == null) "Loading races…" else "No rated races yet.",
                    color = HubTextTertiary,
                    fontSize = 13.sp,
                )
            }
            history.forEach { RaceLogRow(it, onClick = { openRace = it }) }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun ProfileFigure(value: String, label: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = color, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(label, color = HubTextTertiary, fontSize = 11.sp)
    }
}

/** Yaris gunlugu satiri: pist adi, sonuc, puan degisimi, tarih. Tiklayinca siralama acilir. */
@Composable
internal fun RaceLogRow(point: RatingPointDto, onClick: () -> Unit) {
    val delta = point.delta ?: 0.0
    val result = if ((point.place ?: 0) > 0) "P${point.place} of ${point.field ?: "?"}" else "DNF"
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = !point.raceId.isNullOrBlank(), onClick = onClick)
            .padding(vertical = 9.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                trackLabel(point.track),
                color = HubTextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text("$result · ${dateOf(point.at)}", color = HubTextTertiary, fontSize = 12.sp)
        }
        Text(
            signed(delta),
            color = if (delta >= 0) HubGreen else Loss,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
