package com.olzhasstik.madplus.hub.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olzhasstik.madplus.hub.components.TrackMapCard
import com.olzhasstik.madplus.hub.components.TrackOutline
import com.olzhasstik.madplus.hub.data.CarCatalog
import com.olzhasstik.madplus.hub.data.TrackRecordsStore
import com.olzhasstik.madplus.hub.data.findTrack
import com.olzhasstik.madplus.hub.theme.*
import com.olzhasstik.madplus.leagues.ClassRecord
import com.olzhasstik.madplus.leagues.WorldRecords
import com.olzhasstik.madplus.leagues.rememberWorldRecords
import com.olzhasstik.madplus.leagues.rememberTrackLaps
import com.olzhasstik.madplus.net.PhotonPlayerTracker












@Composable
fun TrackDetailScreen(
    trackId: String,
    onBack: () -> Unit,
    accountId: String? = null,
) {
    val context = LocalContext.current
    val track = remember(trackId) { findTrack(trackId) }

    if (track == null) {
        Box(
            modifier = Modifier.fillMaxSize().background(HubBackground),
            contentAlignment = Alignment.Center,
        ) {
            Text("Track not found", color = HubTextSecondary)
        }
        return
    }

    if (track.isPlaceholder) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(HubBackground)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = HubTextPrimary)
                }
                Text(
                    "${track.flagEmoji}  ${track.name}",
                    color = HubTextPrimary,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(HubSurface)
                    .border(1.dp, HubBorder, RoundedCornerShape(16.dp)),
            ) {
                TrackOutline(
                    variant = track.outlineVariant,
                    trackId = track.id,
                    showBothLines = true,
                    modifier = Modifier.fillMaxSize().padding(20.dp),
                )
            }
            HubCard {
                Text(
                    "Reverse layout placeholder",
                    color = HubTextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Lap timing, records, and benchmarks are not enabled for reverse layouts yet.",
                    color = HubTextSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        return
    }

    val allRecords by rememberWorldRecords()
    val classRecords = allRecords?.get(trackId).orEmpty()
    val laps by rememberTrackLaps(trackId)

    
    var selectedClass by remember {
        mutableStateOf(CarCatalog.find(PhotonPlayerTracker.shared.localCarId)?.carClass)
    }
    val record: ClassRecord? =
        if (selectedClass != null) classRecords.firstOrNull { it.carClass == selectedClass }
        else WorldRecords.headline(classRecords)

    val personalBestMs = remember(accountId, trackId) {
        accountId?.let { id ->
            TrackRecordsStore(context).personalBests(id)
                .firstOrNull { it.trackId == trackId }?.timeMillis
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(HubBackground)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = HubTextPrimary)
            }
            Spacer(Modifier.width(4.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(track.flagEmoji, style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        track.name,
                        color = HubTextPrimary,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(track.country, color = HubTextTertiary, style = MaterialTheme.typography.bodyMedium)
            }
            ClassSelector(selected = selectedClass, onSelect = { selectedClass = it })
        }

        Spacer(Modifier.height(16.dp))

        // Dokununca 2D cizgi -> asfalt + kerb'li 3D seride donusur (3D verisi olan pistlerde)
        TrackMapCard(trackId = track.id, outlineVariant = track.outlineVariant)

        Spacer(Modifier.height(18.dp))

        
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text("World Record", color = HubTextSecondary, style = MaterialTheme.typography.bodyMedium)
                Text(
                    record?.time ?: "—",
                    color = HubTextPrimary,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    record?.holder ?: when {
                        allRecords == null -> "Loading…"
                        selectedClass != null -> "No record in ${selectedClass?.label}"
                        else -> "No record yet"
                    },
                    color = if (record != null) HubGreen else HubTextTertiary,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("Class", color = HubTextTertiary, style = MaterialTheme.typography.labelSmall)
                Text(
                    record?.carClass?.label ?: selectedClass?.label ?: "All",
                    color = HubTextPrimary,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                record?.note?.let {
                    Text(it, color = HubAmber, style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        val classLaps = selectedClass?.let { c -> laps?.filter { it.carClass == c } }
        var expanded by remember(selectedClass) { mutableStateOf(false) }

        Text(
            selectedClass?.let { "${it.label} leaderboard" } ?: "World records by class",
            color = HubTextPrimary,
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(10.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(HubSurface)
                .border(1.dp, HubBorder, RoundedCornerShape(16.dp))
                .animateContentSize(),
        ) {
          key(selectedClass) { Column(Modifier.fillMaxWidth().appearIn(0)) {
            if (selectedClass == null) {
                if (classRecords.isEmpty()) {
                    Text(
                        if (allRecords == null) "Loading world records…" else "No world records for this track yet.",
                        color = HubTextTertiary,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp),
                    )
                } else {
                    classRecords.forEachIndexed { i, r ->
                        Box(Modifier.appearIn(i)) {
                            ClassRecordRow(
                                record = r,
                                selected = r.carClass == record?.carClass,
                                onClick = { selectedClass = r.carClass },
                            )
                        }
                    }
                }
            } else {
                // 1) Resmi dunya rekoru (M25) en ustte.
                record?.let { wr ->
                    LapRow(rankLabel = "WR", name = wr.holder, time = wr.time, highlight = true, note = wr.note)
                }
                // 2) Mad+ ile kaydedilmis turlar.
                when {
                    classLaps == null -> Text(
                        "Loading laps…",
                        color = HubTextTertiary,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp),
                    )
                    classLaps.isEmpty() -> Text(
                        "No ${selectedClass?.label} laps recorded with Mad+ here yet.",
                        color = HubTextTertiary,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp),
                    )
                    else -> {
                        val shown = if (expanded) classLaps.take(50) else classLaps.take(10)
                        shown.forEachIndexed { i, lap ->
                            Box(Modifier.appearIn(if (i < 10) i + 1 else i - 9)) {
                                LapRow(rankLabel = "${i + 1}", name = lap.nick, time = formatLapShort(lap.timeMs))
                            }
                        }
                        if (!expanded && classLaps.size > 10) {
                            TextButton(
                                onClick = { expanded = true },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("View more (${minOf(classLaps.size, 50) - 10})", color = HubGreen)
                            }
                        }
                    }
                }
            }
          } }
        }

        Spacer(Modifier.height(16.dp))

        YourLapCard(personalBestMs = personalBestMs, record = record)

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ClassSelector(
    selected: CarCatalog.CarClass?,
    onSelect: (CarCatalog.CarClass?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(HubSurface)
                .border(1.dp, HubBorder, RoundedCornerShape(20.dp))
                .clickable { open = true }
                .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                selected?.label ?: "All",
                color = HubTextPrimary,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = "Car class", tint = HubTextSecondary)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("All classes") },
                onClick = { onSelect(null); open = false },
            )
            WorldRecords.displayOrder.forEach { carClass ->
                DropdownMenuItem(
                    text = { Text(carClass.label) },
                    onClick = { onSelect(carClass); open = false },
                )
            }
        }
    }
}

@Composable
private fun ClassRecordRow(record: ClassRecord, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) HubGreen.copy(alpha = 0.08f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            record.carClass.label,
            modifier = Modifier
                .width(78.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (selected) HubGreen.copy(alpha = 0.18f) else HubSurfaceAlt)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            color = if (selected) HubGreen else HubTextSecondary,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                record.holder,
                color = HubTextPrimary,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            record.note?.let {
                Text(it, color = HubAmber, style = MaterialTheme.typography.labelSmall)
            }
        }
        Text(
            record.time,
            color = if (selected) HubGreen else HubTextPrimary,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun YourLapCard(personalBestMs: Long?, record: ClassRecord?) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(HubSurface)
            .border(1.dp, HubGreen.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            .padding(16.dp),
    ) {
        Text("Your best lap", color = HubTextSecondary, style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(8.dp))

        if (personalBestMs == null) {
            Text(
                "Set a timed lap here to compare it with the world record.",
                color = HubTextTertiary,
                style = MaterialTheme.typography.bodyMedium,
            )
            return
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    formatLap(personalBestMs),
                    color = HubTextPrimary,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                val wrMs = record?.timeMs?.takeIf { it > 0 }
                val wrClass = record?.carClass?.label.orEmpty()
                Text(
                    when {
                        wrMs == null -> "Personal best"
                        personalBestMs <= wrMs -> "Faster than the $wrClass world record!"
                        else -> "+${formatGap(personalBestMs - wrMs)} to the $wrClass WR"
                    },
                    color = HubTextTertiary,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            
            Text("All cars", color = HubTextTertiary, style = MaterialTheme.typography.labelSmall)
        }

        
        
        val wr = record?.timeMs?.takeIf { it > 0 }
        if (record != null && wr != null && personalBestMs <= wr) {
            val noticeShape = RoundedCornerShape(12.dp)
            Spacer(Modifier.height(12.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(noticeShape)
                    .background(HubAmber.copy(alpha = 0.12f))
                    .border(1.dp, HubAmber.copy(alpha = 0.4f), noticeShape)
                    .padding(12.dp),
            ) {
                Text(
                    "🏆 Faster than the ${record.carClass.label} world record",
                    color = HubAmber,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "The Mad+ team is still working on the lap proof system, so records " +
                        "can't be submitted from the app yet. If you set this lap in the " +
                        "${record.carClass.label} class and have a screen recording, post it " +
                        "in M25's submission channel to get it on the official list.",
                    color = HubTextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

private fun formatLap(value: Long): String =
    "%d:%02d.%03d".format(value / 60_000, (value % 60_000) / 1_000, value % 1_000)

/** WR listesindeki gibi: 60 sn alti "49.78", ustu "1:02.34". */
private fun formatLapShort(value: Long): String {
    val cs = (value % 1_000) / 10
    val totalSec = value / 1_000
    return if (totalSec < 60) "%d.%02d".format(totalSec, cs)
    else "%d:%02d.%02d".format(totalSec / 60, totalSec % 60, cs)
}

@Composable
private fun LapRow(
    rankLabel: String,
    name: String,
    time: String,
    highlight: Boolean = false,
    note: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (highlight) HubGreen.copy(alpha = 0.08f) else Color.Transparent)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            rankLabel,
            modifier = Modifier.width(40.dp),
            color = if (highlight) HubGreen else HubTextTertiary,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
        )
        Column(Modifier.weight(1f)) {
            Text(
                name,
                color = HubTextPrimary,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (highlight) {
                Text(note ?: "World record", color = if (note != null) HubAmber else HubTextTertiary, style = MaterialTheme.typography.labelSmall)
            }
        }
        Text(
            time,
            color = if (highlight) HubGreen else HubTextPrimary,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Bold,
        )
    }
}

private fun formatGap(value: Long): String =
    "%d.%03d".format(value / 1_000, value % 1_000)
