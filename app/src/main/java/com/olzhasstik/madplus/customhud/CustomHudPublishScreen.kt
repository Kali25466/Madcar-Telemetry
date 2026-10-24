package com.olzhasstik.madplus.customhud

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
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
import com.olzhasstik.madplus.hub.theme.HubRed
import com.olzhasstik.madplus.hub.theme.HubSurface
import com.olzhasstik.madplus.hub.theme.HubTextOnAccent
import com.olzhasstik.madplus.hub.theme.HubTextPrimary
import com.olzhasstik.madplus.hub.theme.HubTextSecondary
import com.olzhasstik.madplus.hub.theme.HubTextTertiary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Publish your saved HUDs. Name, description and category are chosen here, right before
 * publishing, and are saved back to the layout. Publishing the same HUD again updates its code.
 */
@Composable
fun CustomHudPublishScreen(
    session: MadPlusSession,
    onCreateNew: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var layouts by remember { mutableStateOf(emptyList<HudLayout>()) }
    var published by remember { mutableStateOf(emptyList<HudMarketClient.Published>()) }
    var busyId by remember { mutableStateOf<String?>(null) }
    var resultCode by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }

    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    fun copy(code: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("HUD share code", code))
        toast("Code copied")
    }

    LaunchedEffect(reload) {
        layouts = withContext(Dispatchers.IO) { CustomHudStore.list(context) }
        withContext(Dispatchers.IO) { HudMarketClient.mine(context, session) }
            .onSuccess { published = it }
    }

    LazyColumn(
        Modifier
            .fillMaxSize()
            .background(HubBackground)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column(
                Modifier.padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Publishing gives your HUD a 9-digit share code and a page in the marketplace. " +
                        "Publish the same HUD again to update it.",
                    color = HubTextSecondary,
                    fontSize = 13.sp,
                )
                Button(
                    onClick = onCreateNew,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = HubGreen, contentColor = HubTextOnAccent),
                ) { Text("Create a new HUD in the editor", fontWeight = FontWeight.Bold) }
            }
        }
        if (layouts.isEmpty()) {
            item {
                Text(
                    "You have no saved HUDs yet. Build one in the editor first.",
                    color = HubTextTertiary,
                    fontSize = 13.sp,
                )
            }
        }
        items(layouts, key = { it.id }) { layout ->
            val existing = published.firstOrNull { it.layoutId == layout.id }
            PublishCard(
                layout = layout,
                existing = existing,
                busy = busyId == layout.id,
                anyBusy = busyId != null,
                onPublish = { edited ->
                    busyId = layout.id
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            if (!CustomHudStore.save(context, edited)) {
                                Result.failure<String>(IllegalStateException("Could not save your changes"))
                            } else {
                                HudMarketClient.publish(context, session, edited)
                            }
                        }
                        busyId = null
                        result.onSuccess {
                            resultCode = it
                            reload++
                        }.onFailure { toast(it.message ?: "Publish failed") }
                    }
                },
                onCopy = { existing?.let { copy(it.code) } },
                onUnpublish = {
                    val code = existing?.code ?: return@PublishCard
                    scope.launch {
                        withContext(Dispatchers.IO) { HudMarketClient.unpublish(context, session, code) }
                            .onSuccess { reload++ }
                            .onFailure { toast(it.message ?: "Could not remove it") }
                    }
                },
            )
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    resultCode?.let { code ->
        AlertDialog(
            onDismissRequest = { resultCode = null },
            containerColor = HubSurface,
            title = { Text("Published", color = HubTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Your share code:", color = HubTextSecondary)
                    Text(
                        HudMarketClient.formatCode(code),
                        color = HubGreen,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Black,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    copy(code)
                    resultCode = null
                }) { Text("Copy", color = HubGreen) }
            },
            dismissButton = {
                TextButton(onClick = { resultCode = null }) { Text("Close", color = HubTextSecondary) }
            },
        )
    }
}

@Composable
private fun PublishCard(
    layout: HudLayout,
    existing: HudMarketClient.Published?,
    busy: Boolean,
    anyBusy: Boolean,
    onPublish: (HudLayout) -> Unit,
    onCopy: () -> Unit,
    onUnpublish: () -> Unit,
) {
    var name by remember(layout.id) { mutableStateOf(layout.name) }
    var description by remember(layout.id) { mutableStateOf(layout.description) }
    var category by remember(layout.id) { mutableStateOf(layout.category) }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(HubSurface)
            .border(1.dp, HubBorder, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HudPreviewCard(
            layout = layout.copy(category = category),
            previewHeight = 120.dp,
            animate = false,
        )
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(HudLimits.MAX_NAME) },
            singleLine = true,
            label = { Text("Name") },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = description,
            onValueChange = { description = it.take(HudLimits.MAX_DESCRIPTION) },
            label = { Text("Description") },
            minLines = 2,
            maxLines = 5,
            supportingText = { Text("${description.length}/${HudLimits.MAX_DESCRIPTION}") },
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Category", color = HubTextSecondary, fontSize = 11.sp)
        DropdownField(
            options = HudCategory.entries.map { it.label },
            selected = category.ordinal,
            onSelect = { category = HudCategory.entries[it] },
        )
        if (existing != null) {
            Text(
                "Published · code ${HudMarketClient.formatCode(existing.code)} · ${existing.downloads} downloads",
                color = HubGreen,
                fontSize = 12.sp,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    onPublish(
                        layout.copy(
                            name = name.trim().ifBlank { layout.name },
                            description = description.trim(),
                            category = category,
                        ),
                    )
                },
                enabled = !anyBusy,
                colors = ButtonDefaults.buttonColors(containerColor = HubGreen, contentColor = HubTextOnAccent),
            ) {
                Text(
                    when {
                        busy -> "Uploading…"
                        existing != null -> "Update"
                        else -> "Publish"
                    },
                    fontWeight = FontWeight.Bold,
                )
            }
            if (existing != null) {
                OutlinedButton(
                    onClick = onCopy,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = HubTextPrimary),
                ) { Text("Copy code") }
                TextButton(onClick = onUnpublish) { Text("Unpublish", color = HubRed) }
            }
        }
    }
}
