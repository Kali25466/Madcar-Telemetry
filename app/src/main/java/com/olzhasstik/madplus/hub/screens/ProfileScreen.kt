package com.olzhasstik.madplus.hub.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.olzhasstik.madplus.hub.components.LevelBadge
import com.olzhasstik.madplus.hub.components.LevelTier
import com.olzhasstik.madplus.hub.components.RemoteImage
import com.olzhasstik.madplus.hub.data.ProfileAppearanceStore
import com.olzhasstik.madplus.leagues.LobbyCdn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olzhasstik.madplus.hub.theme.HubBackground
import com.olzhasstik.madplus.hub.theme.HubGreen
import com.olzhasstik.madplus.hub.theme.HubSurface
import com.olzhasstik.madplus.hub.theme.HubTextPrimary
import com.olzhasstik.madplus.hub.theme.HubTextTertiary
import com.olzhasstik.madplus.leagues.MadRating
import com.olzhasstik.madplus.leagues.MyRatingDto
import com.olzhasstik.madplus.leagues.RatingLoad
import com.olzhasstik.madplus.leagues.rememberMyRating
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val Purple = Color(0xFF8B5CF6)
private val CardBorder = Color(0xFF1F2227)
private val Silver = Color(0xFF9CA3AF)











data class ProfileStat(val value: String, val label: String, val tint: Color)

data class ProfilePersonalBest(
    val trackName: String,
    val lapTime: String,
)

data class ProfileRace(
    val result: String,
    val delta: String,
    val positive: Boolean,
    val date: String,
    val raceId: String = "",
    val track: String? = null,
)

data class ProfileAchievement(
    val title: String,
    val subtitle: String,
    val tint: Color,
)

data class ProfileUiState(
    val displayName: String,
    val location: String?,
    val badge: String?,
    val levelLabel: String,
    val levelNote: String?,
    val levelProgress: Float,
    val stats: List<ProfileStat>,
    val ratingSeries: List<Float>,
    val ratingNow: String,
    val ratingDelta: String?,
    val ratingDeltaPositive: Boolean,
    val personalBests: List<ProfilePersonalBest>,
    val recentRaces: List<ProfileRace>,
    val achievements: List<ProfileAchievement>,
    val ratingMessage: String?,
    val avatarUrl: String? = null,
    val inGameName: String? = null,
    /** Rozet icin; yerlesme bitmediyse null. */
    val levelNumber: Int? = null,
    val challenger: Boolean = false,
) {
    
    fun withRating(load: RatingLoad): ProfileUiState = when (load) {
        is RatingLoad.Loaded -> applyRating(load.rating)
        RatingLoad.Loading -> copy(ratingMessage = "Loading your rating…")
        RatingLoad.None -> copy(
            ratingMessage = "No rated races yet. Race in a league that has Chamy, or finish a race with Mad+ running.",
        )
        is RatingLoad.Failed -> copy(ratingMessage = "Couldn't load your rating: ${load.message}")
    }

    private fun applyRating(r: MyRatingDto): ProfileUiState {
        val rating = r.rating ?: 1000.0
        val races = r.races ?: 0
        val placementRaces = r.placementRaces ?: 10
        val placement = r.placement ?: (races < placementRaces)
        val level = r.level ?: MadRating.levelOf(rating)
        val (progress, next) = MadRating.levelProgress(rating)
        val history = r.history.orEmpty()
        val series = history.mapNotNull { it.rating?.toFloat() }
        val recentDelta = history.takeLast(5).sumOf { it.delta ?: 0.0 }
        val dateFormat = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

        val challenger = !placement && r.challenger == true
        return copy(
            levelNumber = if (placement) null else level,
            challenger = challenger,
            badge = if (placement) "Placement $races/$placementRaces" else null,
            levelLabel = when {
                placement -> "Placement"
                challenger -> r.rank?.let { "Challenger #$it" } ?: "Challenger"
                else -> "Level $level"
            },
            levelNote = when {
                placement -> "${placementRaces - races} races to your rank"
                next != null -> "${rating.roundToInt()} / $next"
                else -> "Max level"
            },
            levelProgress = if (placement) races.toFloat() / placementRaces else progress,
            stats = listOf(
                ProfileStat(if (placement) "—" else rating.roundToInt().toString(), "Rating", Purple),
                ProfileStat((r.wins ?: 0).toString(), "Wins", HubGreen),
                ProfileStat((r.podiums ?: 0).toString(), "Podiums", Silver),
                ProfileStat(races.toString(), "Races", HubGreen),
            ),
            ratingSeries = series,
            ratingNow = rating.roundToInt().toString(),
            ratingDelta = if (history.isEmpty()) null else signed(recentDelta) + " last 5",
            ratingDeltaPositive = recentDelta >= 0,
            recentRaces = history.reversed().take(15).map { h ->
                ProfileRace(
                    result = if ((h.place ?: 0) > 0) "P${h.place} of ${h.field ?: "?"}" else "DNF",
                    delta = signed(h.delta ?: 0.0),
                    positive = (h.delta ?: 0.0) >= 0,
                    date = h.at?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(dateFormat) } ?: "",
                    raceId = h.raceId.orEmpty(),
                    track = h.track,
                )
            },
            achievements = buildList {
                if ((r.wins ?: 0) > 0) add(ProfileAchievement("Race Winner", "${r.wins} wins", Color(0xFFEAB308)))
                if ((r.podiums ?: 0) > 0) add(ProfileAchievement("Podium", "${r.podiums} podiums", Silver))
                if (!placement) add(ProfileAchievement("Ranked", "Level $level", Purple))
                r.peak?.let { add(ProfileAchievement("Peak rating", it.roundToInt().toString(), HubGreen)) }
            },
            ratingMessage = if (placement && races > 0) {
                "Placement: your rating moves twice as fast in your first $placementRaces races."
            } else null,
        )
    }

    companion object {
        fun fromSession(
            session: com.olzhasstik.madplus.auth.MadPlusSession,
            records: List<com.olzhasstik.madplus.hub.data.TrackRecord>,
        ): ProfileUiState {
            val location = session.nationality
                ?.takeIf { it.isNotBlank() }
                ?.let { code -> Locale("", code).displayCountry }
            val bests = records
                .sortedBy { it.trackId }
                .map { record ->
                    ProfilePersonalBest(
                        trackName = com.olzhasstik.madplus.hub.data.findTrack(record.trackId)?.name
                            ?: record.trackId,
                        lapTime = formatLap(record.timeMillis),
                    )
                }
            return ProfileUiState(
                displayName = session.displayName,
                location = location,
                badge = null,
                levelLabel = "Unranked",
                levelNote = null,
                levelProgress = 0f,
                stats = listOf(
                    ProfileStat("—", "Rating", Purple),
                    ProfileStat("0", "Wins", HubGreen),
                    ProfileStat("0", "Podiums", Silver),
                    ProfileStat("0", "Races", HubGreen),
                ),
                ratingSeries = emptyList(),
                ratingNow = "—",
                ratingDelta = null,
                ratingDeltaPositive = true,
                personalBests = bests,
                recentRaces = emptyList(),
                achievements = emptyList(),
                ratingMessage = null,
                avatarUrl = session.avatarUrl,
                inGameName = session.inGameName,
            )
        }

        private fun signed(v: Double): String {
            val rounded = (v * 10).roundToInt() / 10.0
            return if (rounded > 0) "+$rounded" else rounded.toString()
        }

        private fun formatLap(value: Long): String =
            "%d:%02d.%03d".format(value / 60_000, (value % 60_000) / 1_000, value % 1_000)
    }
}

private enum class ProfileTab(val label: String, val icon: ImageVector? = null) {
    OVERVIEW("Overview"),
    RACES("Race Log"),
    ACHIEVEMENTS("Achievements"),
    DNA("Driver DNA", Icons.Filled.Fingerprint),
}

@Composable
fun ProfileScreen(
    state: ProfileUiState,
    onSignOut: () -> Unit = {},
    accessToken: String? = null,
) {
    var tab by remember { mutableStateOf(ProfileTab.OVERVIEW) }
    val ratingLoad by rememberMyRating(accessToken)
    val shown = remember(state, ratingLoad) { state.withRating(ratingLoad) }

    
    val context = LocalContext.current
    val appearance = remember { ProfileAppearanceStore(context) }
    var customName by remember { mutableStateOf(appearance.customName()) }
    var avatarVersion by remember { mutableStateOf(appearance.avatarVersion()) }
    var editing by remember { mutableStateOf(false) }
    val customAvatar = remember(avatarVersion) {
        appearance.customAvatar()?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() }
    }
    val discordAvatarUrl = remember(state.avatarUrl) { LobbyCdn.proxied(context, state.avatarUrl) }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && appearance.saveAvatar(uri)) avatarVersion = appearance.avatarVersion()
    }

    if (editing) {
        EditProfileDialog(
            discordName = state.displayName,
            currentCustomName = customName,
            onDismiss = { editing = false },
            onSave = { name ->
                appearance.setCustomName(name)
                customName = appearance.customName()
                editing = false
            },
            onPickPhoto = { photoPicker.launch("image/*") },
            onReset = {
                appearance.resetToDiscord()
                customName = null
                avatarVersion = appearance.avatarVersion()
                editing = false
            },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(HubBackground)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HeaderCard(
            state = shown,
            name = customName ?: shown.displayName,
            customAvatar = customAvatar,
            discordAvatarUrl = discordAvatarUrl,
            onEdit = { editing = true },
        )
        StatStrip(shown.stats)
        TabStrip(selected = tab, onSelect = { tab = it })

        when (tab) {
            ProfileTab.OVERVIEW -> {
                RatingCard(shown)
                PersonalBestsCard(shown.personalBests)
            }
            ProfileTab.RACES -> RecentRacesCard(shown.recentRaces, accessToken)
            ProfileTab.ACHIEVEMENTS -> AchievementsCard(shown.achievements)
            ProfileTab.DNA -> DriverDnaContent()
        }

        Spacer(Modifier.height(8.dp))

        androidx.compose.material3.TextButton(
            onClick = onSignOut,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Sign out", color = HubTextTertiary, fontSize = 13.sp)
        }
    }
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(HubSurface)
            .border(1.dp, CardBorder, RoundedCornerShape(14.dp))
            .padding(14.dp),
        content = content,
    )
}

@Composable
private fun HeaderCard(
    state: ProfileUiState,
    name: String,
    customAvatar: ImageBitmap?,
    discordAvatarUrl: String?,
    onEdit: () -> Unit,
) {
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF23262B)),
                contentAlignment = Alignment.Center,
            ) {
                
                Text(
                    text = name.take(1).uppercase(),
                    color = HubTextPrimary,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (customAvatar != null) {
                    Image(
                        bitmap = customAvatar,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    RemoteImage(
                        url = discordAvatarUrl,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    name,
                    color = HubTextPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                )
                state.inGameName?.takeIf { it.isNotBlank() && !it.equals(name, ignoreCase = true) }?.let {
                    Text("In-game: $it", color = HubTextTertiary, fontSize = 13.sp)
                }
                state.location?.let {
                    Text(it, color = HubTextTertiary, fontSize = 14.sp)
                }
                state.badge?.let {
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .border(1.dp, Purple, RoundedCornerShape(20.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(it, color = Purple, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
            IconButton(onClick = onEdit) {
                Icon(Icons.Filled.Edit, contentDescription = "Edit profile", tint = HubTextTertiary)
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                state.levelNumber?.let {
                    LevelBadge(level = it, challenger = state.challenger, size = 40.dp)
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    state.levelLabel,
                    color = when {
                        state.challenger -> LevelTier.Red
                        state.levelNumber != null -> LevelTier.color(state.levelNumber)
                        else -> HubGreen
                    },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            state.levelNote?.let { Text(it, color = HubTextTertiary, fontSize = 11.sp) }
        }
        Spacer(Modifier.height(6.dp))
        ProgressBar(progress = state.levelProgress)
    }
}

@Composable
private fun EditProfileDialog(
    discordName: String,
    currentCustomName: String?,
    onDismiss: () -> Unit,
    onSave: (String?) -> Unit,
    onPickPhoto: () -> Unit,
    onReset: () -> Unit,
) {
    var draft by remember { mutableStateOf(currentCustomName.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HubSurface,
        title = { Text("Edit profile", color = HubTextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it.take(32) },
                    singleLine = true,
                    label = { Text("Display name") },
                    placeholder = { Text(discordName, color = HubTextTertiary) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = HubTextPrimary,
                        unfocusedTextColor = HubTextPrimary,
                        focusedBorderColor = HubGreen,
                        unfocusedBorderColor = CardBorder,
                        focusedLabelColor = HubGreen,
                        unfocusedLabelColor = HubTextTertiary,
                        cursorColor = HubGreen,
                    ),
                )
                Spacer(Modifier.height(4.dp))
                Text("Leave empty to use your Discord name.", color = HubTextTertiary, fontSize = 12.sp)
                Spacer(Modifier.height(14.dp))
                OutlinedButton(onClick = onPickPhoto, modifier = Modifier.fillMaxWidth()) {
                    Text("Change photo", color = HubTextPrimary)
                }
                TextButton(onClick = onReset, modifier = Modifier.fillMaxWidth()) {
                    Text("Use Discord profile", color = HubTextTertiary)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(draft.takeIf { it.isNotBlank() }) }) {
                Text("Save", color = HubGreen, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = HubTextTertiary) }
        },
    )
}

@Composable
private fun ProgressBar(progress: Float) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(Color(0xFF23262B)),
    ) {
        Box(
            Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(HubGreen),
        )
    }
}

@Composable
private fun StatStrip(stats: List<ProfileStat>) {
    Card {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            stats.forEach { stat ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        stat.value,
                        color = HubTextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(stat.label, color = HubTextTertiary, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun TabStrip(selected: ProfileTab, onSelect: (ProfileTab) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ProfileTab.values().forEach { entry ->
            val active = entry == selected
            Box(
                Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (active) HubGreen else HubSurface)
                    .clickable { onSelect(entry) }
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    entry.icon?.let { icon ->
                        Icon(
                            icon,
                            contentDescription = null,
                            tint = if (active) Color.Black else HubTextTertiary,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        entry.label,
                        color = if (active) Color.Black else HubTextTertiary,
                        fontSize = 13.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

@Composable
private fun RatingCard(state: ProfileUiState) {
    Card {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                "Mad+ Rating",
                color = HubTextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    state.ratingNow,
                    color = HubTextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
                state.ratingDelta?.let {
                    Text(
                        it,
                        color = if (state.ratingDeltaPositive) HubGreen else Color(0xFFEF5350),
                        fontSize = 12.sp,
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        if (state.ratingSeries.size >= 2) {
            RatingChart(state.ratingSeries)
        }
        state.ratingMessage?.let {
            if (state.ratingSeries.size >= 2) Spacer(Modifier.height(10.dp))
            Text(it, color = HubTextTertiary, fontSize = 13.sp)
        }
    }
}

@Composable
private fun RatingChart(series: List<Float>) {
    if (series.size < 2) return
    val min = series.min()
    val max = series.max()
    val span = (max - min).takeIf { it > 0f } ?: 1f

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(150.dp),
    ) {
        val stepX = size.width / (series.size - 1)
        val points = series.mapIndexed { index, value ->
            Offset(
                x = index * stepX,
                y = size.height - ((value - min) / span) * size.height,
            )
        }

        
        val fill = Path().apply {
            moveTo(points.first().x, size.height)
            points.forEach { lineTo(it.x, it.y) }
            lineTo(points.last().x, size.height)
            close()
        }
        drawPath(
            path = fill,
            brush = Brush.verticalGradient(
                listOf(Purple.copy(alpha = 0.35f), Color.Transparent),
            ),
        )

        val line = Path().apply {
            moveTo(points.first().x, points.first().y)
            points.drop(1).forEach { lineTo(it.x, it.y) }
        }
        drawPath(
            path = line,
            color = Purple,
            style = Stroke(width = 2.5f.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

@Composable
private fun PersonalBestsCard(bests: List<ProfilePersonalBest>) {
    Card {
        Text(
            "Personal Bests",
            color = HubTextPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(10.dp))
        if (bests.isEmpty()) {
            Text(
                "Complete a timed lap to see your track records here.",
                color = HubTextTertiary,
                fontSize = 13.sp,
            )
        }
        bests.forEach { best ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    best.trackName,
                    color = HubTextPrimary,
                    fontSize = 14.sp,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    best.lapTime,
                    color = HubTextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun RecentRacesCard(races: List<ProfileRace>, accessToken: String?) {
    var open by remember { mutableStateOf<ProfileRace?>(null) }
    open?.let { race ->
        RaceDetailDialog(
            raceId = race.raceId,
            fallbackTrack = race.track,
            accessToken = accessToken,
            myId = null,
            onOpenDriver = {},
            onDismiss = { open = null },
        )
    }
    Card {
        Text(
            "Race log",
            color = HubTextPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(10.dp))
        if (races.isEmpty()) {
            Text("Your rated races will show up here.", color = HubTextTertiary, fontSize = 13.sp)
        }
        races.forEach { race ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = race.raceId.isNotBlank()) { open = race }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        trackLabel(race.track),
                        color = HubTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text("${race.result} · ${race.date}", color = HubTextTertiary, fontSize = 12.sp)
                }
                Text(
                    race.delta,
                    color = if (race.positive) HubGreen else Color(0xFFEF5350),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun AchievementsCard(achievements: List<ProfileAchievement>) {
    Card {
        Text(
            "Achievements",
            color = HubTextPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(12.dp))
        if (achievements.isEmpty()) {
            Text("Win races and climb levels to unlock achievements.", color = HubTextTertiary, fontSize = 13.sp)
        }
        achievements.chunked(2).forEach { row ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                row.forEach { achievement ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF16181C))
                            .padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(achievement.tint.copy(alpha = 0.18f))
                                .border(1.dp, achievement.tint, CircleShape),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            achievement.title,
                            color = HubTextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(achievement.subtitle, color = HubTextTertiary, fontSize = 10.sp)
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}
