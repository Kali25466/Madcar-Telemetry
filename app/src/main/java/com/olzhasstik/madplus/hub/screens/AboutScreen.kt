package com.olzhasstik.madplus.hub.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olzhasstik.madplus.BuildConfig
import com.olzhasstik.madplus.auth.MadPlusSession
import com.olzhasstik.madplus.supporter.SupporterClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.olzhasstik.madplus.hub.theme.HubBackground
import com.olzhasstik.madplus.hub.theme.HubBorder
import com.olzhasstik.madplus.hub.theme.HubCard
import com.olzhasstik.madplus.hub.theme.HubGreen
import com.olzhasstik.madplus.hub.theme.HubTextPrimary
import com.olzhasstik.madplus.hub.theme.HubTextSecondary
import com.olzhasstik.madplus.hub.theme.HubTextTertiary

private const val DISCORD_URL = "https://discord.gg/Rnk45eE5mb"
private const val SUPPORTER_URL = "https://madplus1.gumroad.com/l/fcxtez"
private const val UICONS_URL = "https://www.figma.com/design/TME3CFBhCg9lmpj7whXnN2"

@Composable
fun AboutScreen(session: MadPlusSession?, onBack: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    var openDoc by remember { mutableStateOf<LegalDoc?>(null) }
    openDoc?.let { doc -> LegalDocumentDialog(doc = doc, onDismiss = { openDoc = null }) }

    Column(
        Modifier.fillMaxSize().background(HubBackground).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(18.dp)).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = HubTextPrimary)
            }
            Spacer(Modifier.width(8.dp))
            Column {
                Text("About Mad+", color = HubTextPrimary, fontWeight = FontWeight.Black, fontSize = 18.sp)
                Text("Version ${BuildConfig.VERSION_NAME}", color = HubTextTertiary, fontSize = 12.sp)
            }
        }

        HubCard {
            Text(
                "Mad+ is a free community project: a telemetry companion app for Madcar Racing. It reads the data the " +
                    "game sends and shows it as HUDs, lap times, live race views, race reviews and driving analysis.",
                color = HubTextPrimary, fontSize = 14.sp,
            )
            Text(
                "Mad+ was started by Gofret and afhaam, and is built with its contributors and the community who test " +
                    "it and report bugs.",
                color = HubTextSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp),
            )
            Text(
                "Thanks to the Madcar Racing developers for their support. Mad+ is an independent project and is not " +
                    "endorsed by them.",
                color = HubTextSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp),
            )
        }

        if (session != null) SupporterCard(session) { uriHandler.openUri(SUPPORTER_URL) }

        HubCard {
            Text("CREDITS", color = HubTextTertiary, fontWeight = FontWeight.Bold, fontSize = 11.sp)
            Text(
                "Icons: Hicon by Hadi Sharifani",
                color = HubGreen, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 6.dp).clickable { uriHandler.openUri(UICONS_URL) },
            )
            Text("Hicon free icon pack on Figma Community", color = HubTextTertiary, fontSize = 12.sp)
        }

        HubCard {
            Text("LINKS", color = HubTextTertiary, fontWeight = FontWeight.Bold, fontSize = 11.sp)
            AboutLink("Discord community") { uriHandler.openUri(DISCORD_URL) }
            AboutDivider()
            AboutLink("Privacy Policy") { openDoc = LegalDoc.PRIVACY }
            AboutDivider()
            AboutLink("Terms of Use") { openDoc = LegalDoc.TERMS }
        }
    }
}

@Composable
private fun AboutLink(label: String, onClick: () -> Unit) {
    Text(
        label,
        color = HubTextPrimary, fontSize = 14.sp,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
    )
}

@Composable
private fun AboutDivider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(HubBorder))
}

@Composable
private fun SupporterCard(session: MadPlusSession, onGetKey: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var supporter by remember { mutableStateOf(SupporterClient.cached(context, session)) }
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(session.accountId) {
        supporter = withContext(Dispatchers.IO) { SupporterClient.refresh(context, session) }
    }
    HubCard {
        Text("SUPPORT MAD+", color = HubTextTertiary, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        if (supporter) {
            Text("Supporter", color = HubGreen, fontWeight = FontWeight.Black, fontSize = 18.sp, modifier = Modifier.padding(top = 6.dp))
            Text(
                "Thank you for supporting Mad+. Your support helps pay for the servers.",
                color = HubTextSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp),
            )
        } else {
            Text(
                "Mad+ is free. If you want to help with the server costs, you can become a supporter and get a license key. " +
                    "Paste the key here to unlock your supporter status.",
                color = HubTextSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp),
            )
            OutlinedTextField(
                value = key,
                onValueChange = { key = it; message = null },
                label = { Text("License key") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            )
            message?.let { Text(it, color = HubTextSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.clip(RoundedCornerShape(12.dp)).background(HubGreen)
                        .clickable(enabled = !busy && key.isNotBlank()) {
                            busy = true
                            message = null
                            scope.launch {
                                val result = withContext(Dispatchers.IO) { SupporterClient.redeem(context, session, key) }
                                busy = false
                                result.onSuccess { ok ->
                                    supporter = ok
                                    if (!ok) message = "That key could not be used"
                                }.onFailure { message = it.message ?: "Could not check the key" }
                            }
                        }
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                ) {
                    Text(if (busy) "Checking..." else "Redeem", color = HubBackground, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                Box(
                    Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onGetKey)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text("Get a key", color = HubGreen, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            }
        }
    }
}
