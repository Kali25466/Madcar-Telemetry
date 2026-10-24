package com.olzhasstik.madplus.customhud

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The page of one community HUD: live preview, description, stats and the Get button.
 * The HUD is fetched with preview=1, so looking at it never counts as a download.
 */
@Composable
fun CustomHudDetailScreen(
    session: MadPlusSession,
    code: String,
    onUse: (HudLayout) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var detail by remember { mutableStateOf<HudMarketClient.Detail?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var downloaded by remember { mutableStateOf<HudLayout?>(null) }

    LaunchedEffect(code) {
        detail = null
        error = null
        withContext(Dispatchers.IO) { HudMarketClient.preview(context, session, code) }
            .onSuccess { detail = it }
            .onFailure { error = it.message ?: "Could not load this HUD" }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(HubBackground)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        val current = detail
        if (current == null) {
            Text(
                error ?: "Loading…",
                color = if (error != null) HubTextSecondary else HubTextTertiary,
                fontSize = 14.sp,
            )
        } else {
            val layout = current.layout

            HudPreviewCard(layout, previewHeight = 210.dp)

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    layout.name,
                    color = HubTextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Black,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "by ${layout.author.ifBlank { "unknown" }}",
                        color = HubTextSecondary,
                        fontSize = 13.sp,
                    )
                    CategoryChip(layout.category)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard("Downloads", current.downloads.toString(), Modifier.weight(1f))
                StatCard("Elements", layout.blocks.size.toString(), Modifier.weight(1f))
                StatCard(
                    "Canvas",
                    "${layout.canvasW.toInt()}×${layout.canvasH.toInt()}",
                    Modifier.weight(1f),
                )
            }

            InfoCard("About") {
                Text(
                    layout.description.ifBlank { "The author did not add a description." },
                    color = if (layout.description.isBlank()) HubTextTertiary else HubTextPrimary,
                    fontSize = 14.sp,
                )
            }

            InfoCard("Share code") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        HudMarketClient.formatCode(current.code),
                        color = HubGreen,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "Copy",
                        color = HubTextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                val clipboard =
                                    context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("HUD share code", current.code))
                                Toast.makeText(context, "Code copied", Toast.LENGTH_SHORT).show()
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            Button(
                onClick = {
                    busy = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            HudMarketClient.download(context, session, current.code)
                        }
                        busy = false
                        result.onSuccess { downloaded = it }
                            .onFailure {
                                Toast.makeText(context, it.message ?: "Download failed", Toast.LENGTH_LONG).show()
                            }
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = HubGreen, contentColor = HubTextOnAccent),
            ) {
                Text(if (busy) "Downloading…" else "Get this HUD", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
            Spacer(Modifier.height(16.dp))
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
internal fun CategoryChip(category: HudCategory) {
    Box(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(HubSurfaceAlt)
            .padding(horizontal = 10.dp, vertical = 3.dp),
    ) {
        Text(category.label, color = HubGreen, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(HubSurface)
            .border(1.dp, HubBorder, RoundedCornerShape(14.dp))
            .padding(12.dp),
    ) {
        Text(label, color = HubTextTertiary, fontSize = 11.sp)
        Text(value, color = HubTextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun InfoCard(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(HubSurface)
            .border(1.dp, HubBorder, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, color = HubTextTertiary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        content()
    }
}
