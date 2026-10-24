package com.olzhasstik.madplus.customhud

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olzhasstik.madplus.auth.MadPlusSession
import com.olzhasstik.madplus.hub.theme.HubBackground
import com.olzhasstik.madplus.hub.theme.HubBorder
import com.olzhasstik.madplus.hub.theme.HubGreen
import com.olzhasstik.madplus.hub.theme.HubSurface
import com.olzhasstik.madplus.hub.theme.HubSurfaceAlt
import com.olzhasstik.madplus.hub.theme.HubTextOnAccent
import com.olzhasstik.madplus.hub.theme.HubTextPrimary
import com.olzhasstik.madplus.hub.theme.HubTextSecondary
import com.olzhasstik.madplus.hub.theme.HubTextTertiary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class MarketTab(val label: String) { BROWSE("Browse"), CODE("Enter code") }

/**
 * HUD Marketplace: browse community HUDs by category, open one to see its page, or jump straight
 * to a page with a share code. Publishing lives on its own screen (the + in the top bar).
 */
@Composable
fun CustomHudMarketScreen(
    session: MadPlusSession,
    onOpenDetail: (String) -> Unit,
    onUse: (HudLayout) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(MarketTab.BROWSE) }
    var downloaded by remember { mutableStateOf<HudLayout?>(null) }

    // Previews from the detail pages import files that are never saved; sweep them up.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { CustomHudStore.collectUnusedAssets(context) }
    }

    val toast: (String) -> Unit = { message ->
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    val quickGet: (String, () -> Unit) -> Unit = { code, done ->
        scope.launch {
            val result = withContext(Dispatchers.IO) { HudMarketClient.download(context, session, code) }
            done()
            result.onSuccess { downloaded = it }
                .onFailure { toast(it.message ?: "Download failed") }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(HubBackground)
            .padding(horizontal = 16.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
                .clip(RoundedCornerShape(10.dp))
                .border(1.dp, HubBorder, RoundedCornerShape(10.dp)),
        ) {
            MarketTab.entries.forEach { entry ->
                Box(
                    Modifier
                        .weight(1f)
                        .background(if (entry == tab) HubGreen else HubSurface)
                        .clickable { tab = entry }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        entry.label,
                        color = if (entry == tab) HubTextOnAccent else HubTextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                    )
                }
            }
        }

        when (tab) {
            MarketTab.BROWSE -> BrowseTab(context, session, toast, onOpenDetail, quickGet)
            MarketTab.CODE -> CodeTab(onOpenDetail)
        }
    }

    downloaded?.let { layout ->
        HudDownloadedDialog(
            layout = layout,
            onUse = {
                CustomHudStore.setActive(context, layout)
                onUse(layout)
                downloaded = null
            },
            onDismiss = { downloaded = null },
        )
    }
}

@Composable
internal fun HudDownloadedDialog(layout: HudLayout, onUse: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HubSurface,
        title = { Text("Downloaded", color = HubTextPrimary) },
        text = {
            Text(
                "\"${layout.name}\" by ${layout.author.ifBlank { "unknown" }} was saved to My HUDs. " +
                    "Use it now as your ${layout.category.label}?",
                color = HubTextSecondary,
            )
        },
        confirmButton = {
            TextButton(onClick = onUse) { Text("Use now", color = HubGreen) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Later", color = HubTextSecondary) }
        },
    )
}

@Composable
private fun BrowseTab(
    context: Context,
    session: MadPlusSession,
    toast: (String) -> Unit,
    onOpenDetail: (String) -> Unit,
    onQuickGet: (String, () -> Unit) -> Unit,
) {
    var sort by remember { mutableStateOf("new") }
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<HudCategory?>(null) }
    var entries by remember { mutableStateOf(emptyList<HudMarketClient.Entry>()) }
    var loading by remember { mutableStateOf(true) }
    var busyCode by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(sort, query, category, reload) {
        loading = true
        // small debounce so typing does not fire a request per letter
        delay(250)
        val result = withContext(Dispatchers.IO) { HudMarketClient.list(context, session, sort, query, category) }
        result.onSuccess { entries = it }.onFailure { toast(it.message ?: "Could not load HUDs") }
        loading = false
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it.take(40) },
            singleLine = true,
            label = { Text("Search by name") },
            modifier = Modifier.fillMaxWidth(),
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { MarketChip("All", category == null) { category = null } }
            items(HudCategory.entries.toList()) { entry ->
                MarketChip(entry.label, category == entry) { category = entry }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MarketChip("Newest", sort == "new") { sort = "new" }
            MarketChip("Most downloaded", sort == "popular") { sort = "popular" }
        }
        if (loading) {
            Text("Loading…", color = HubTextSecondary, fontSize = 13.sp)
        } else if (entries.isEmpty()) {
            Text(
                "Nothing here yet. Tap + at the top to create or publish one.",
                color = HubTextSecondary,
                fontSize = 13.sp,
            )
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(entries, key = { it.code }) { entry ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(HubSurface)
                        .border(1.dp, HubBorder, RoundedCornerShape(12.dp))
                        .clickable { onOpenDetail(entry.code) }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                entry.name,
                                color = HubTextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            CategoryChip(entry.category)
                        }
                        Text(
                            "by ${entry.author} · ${entry.blocks} elements · ${entry.downloads} downloads",
                            color = HubTextSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (entry.description.isNotBlank()) {
                            Text(
                                entry.description,
                                color = HubTextTertiary,
                                fontSize = 12.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Button(
                        onClick = {
                            busyCode = entry.code
                            onQuickGet(entry.code) {
                                busyCode = null
                                reload++
                            }
                        },
                        enabled = busyCode == null,
                        colors = ButtonDefaults.buttonColors(containerColor = HubGreen, contentColor = HubTextOnAccent),
                        modifier = Modifier.padding(start = 8.dp),
                    ) {
                        Text(if (busyCode == entry.code) "…" else "Get", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun MarketChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) HubGreen else HubSurfaceAlt)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(
            label,
            color = if (selected) HubTextOnAccent else HubTextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun CodeTab(onOpenDetail: (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    val digits = code.filter { it.isDigit() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
        Text(
            "Enter the 9-digit share code a friend gave you to open their HUD's page.",
            color = HubTextSecondary,
            fontSize = 13.sp,
        )
        OutlinedTextField(
            value = code,
            onValueChange = { value -> code = value.filter { c -> c.isDigit() || c == '-' || c == ' ' }.take(13) },
            singleLine = true,
            label = { Text("123-456-789") },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = { onOpenDetail(digits) },
            enabled = digits.length == 9,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = HubGreen, contentColor = HubTextOnAccent),
        ) { Text("Open", fontWeight = FontWeight.Bold) }
    }
}
