package com.olzhasstik.madplus.hub.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olzhasstik.madplus.hub.components.TrackOutline
import com.olzhasstik.madplus.hub.data.Track
import com.olzhasstik.madplus.hub.data.TrackFavorites
import com.olzhasstik.madplus.hub.data.madcarTracks
import com.olzhasstik.madplus.hub.theme.*
import com.olzhasstik.madplus.leagues.ClassRecord
import com.olzhasstik.madplus.leagues.WorldRecords
import com.olzhasstik.madplus.leagues.rememberWorldRecords











@Composable
fun TracksScreen(onTrackClick: (String) -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var onlyFavorites by remember { mutableStateOf(false) }
    var favorites by remember { mutableStateOf(TrackFavorites.load(context)) }
    val records by rememberWorldRecords()

    val shown = remember(query, onlyFavorites, favorites) {
        madcarTracks
            .filter { !onlyFavorites || it.id in favorites }
            .filter {
                query.isBlank() ||
                    it.name.contains(query, ignoreCase = true) ||
                    it.country.contains(query, ignoreCase = true)
            }
            .sortedByDescending { it.id in favorites } 
    }

    fun toggleFavorite(id: String) {
        favorites = if (id in favorites) favorites - id else favorites + id
        TrackFavorites.save(context, favorites)
    }

    HubPage {
        SearchField(query, onQueryChange = { query = it })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterPill("All", selected = !onlyFavorites) { onlyFavorites = false }
            FilterPill(
                if (favorites.isEmpty()) "Favorites" else "Favorites · ${favorites.size}",
                selected = onlyFavorites,
            ) { onlyFavorites = true }
        }

        if (onlyFavorites && shown.isEmpty() && query.isBlank()) {
            HubEmptyState(
                title = "No favorites yet",
                message = "Tap the heart on a track to pin it here and to the top of All.",
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                items(shown, key = { it.id }) { track ->
                    TrackCard(
                        track = track,
                        record = if (track.isPlaceholder) null
                        else WorldRecords.headline(records?.get(track.id)),
                        loaded = records != null || track.isPlaceholder,
                        favorite = track.id in favorites,
                        onToggleFavorite = { toggleFavorite(track.id) },
                        onClick = { onTrackClick(track.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text("Search tracks...", color = HubTextTertiary) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = HubTextTertiary) },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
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
private fun FilterPill(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) HubGreen else HubSurface)
            .border(1.dp, if (selected) HubGreen else HubBorder, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 9.dp),
        color = if (selected) HubTextOnAccent else HubTextSecondary,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
    )
}


@Composable
private fun rememberTrackPhoto(trackId: String): Int {
    val context = LocalContext.current
    return remember(trackId) {
        @Suppress("DiscouragedApi")
        context.resources.getIdentifier(
            "track_" + trackId.replace('-', '_'),
            "drawable",
            context.packageName,
        )
    }
}

@Composable
private fun TrackCard(
    track: Track,
    record: ClassRecord?,
    loaded: Boolean,
    favorite: Boolean,
    onToggleFavorite: () -> Unit,
    onClick: () -> Unit,
) {
    val photo = rememberTrackPhoto(track.id)
    val shape = RoundedCornerShape(18.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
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
                Modifier
                    .fillMaxSize()
                    .background(Brush.linearGradient(listOf(HubSurface, HubSurfaceAlt))),
            )
        }

        
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0f to HubBackground.copy(alpha = 0.97f),
                        0.34f to HubBackground.copy(alpha = 0.80f),
                        0.62f to HubBackground.copy(alpha = 0.20f),
                        1f to HubBackground.copy(alpha = 0.60f),
                    ),
                ),
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 2.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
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

            val boxShape = RoundedCornerShape(14.dp)
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(100.dp)
                    .clip(boxShape)
                    .background(Color.Black.copy(alpha = 0.58f))
                    .border(1.dp, Color.White.copy(alpha = 0.08f), boxShape)
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    when {
                        track.isPlaceholder -> "PLACEHOLDER"
                        record != null -> "WR · ${record.carClass.label}"
                        else -> "WR"
                    },
                    color = HubTextTertiary,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    if (track.isPlaceholder) "—" else record?.time ?: "—",
                    color = HubTextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    if (track.isPlaceholder) "Coming soon"
                    else record?.holder ?: if (loaded) "No record" else "Loading…",
                    color = HubTextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(44.dp),
            ) {
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.align(Alignment.TopCenter).size(40.dp),
                ) {
                    Icon(
                        if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = if (favorite) "Remove from favorites" else "Add to favorites",
                        tint = if (favorite) HubGreen else HubTextPrimary,
                    )
                }
                Icon(
                    Icons.Filled.ChevronRight,
                    contentDescription = null,
                    tint = HubTextSecondary,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }
    }
}
