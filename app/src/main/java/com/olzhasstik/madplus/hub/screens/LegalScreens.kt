package com.olzhasstik.madplus.hub.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.olzhasstik.madplus.hub.legal.LegalDocs

enum class LegalDoc(val title: String) {
    TERMS("Terms of Use"),
    PRIVACY("Privacy Policy"),
}

private val LegalGreen = Color(0xFF22C55E)

/** Tam ekran belge goruntuleyici (Kullanim Sartlari / Gizlilik Politikasi). */
@Composable
fun LegalDocumentDialog(doc: LegalDoc, onDismiss: () -> Unit) {
    val text = when (doc) {
        LegalDoc.TERMS -> LegalDocs.termsOfUse
        LegalDoc.PRIVACY -> LegalDocs.privacyPolicy
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .systemBarsPadding(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White)
                }
                Text(doc.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 32.dp),
            ) {
                Text(
                    "Version ${LegalDocs.VERSION} · Effective ${LegalDocs.EFFECTIVE_DATE}",
                    color = Color.White.copy(alpha = 0.45f),
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(12.dp))
                LegalBody(text)
            }
        }
    }
}

@Composable
private fun LegalBody(text: String) {
    val bodyColor = Color.White.copy(alpha = 0.78f)
    text.lines().forEach { raw ->
        val line = raw.trimEnd()
        when {
            line.isBlank() -> Spacer(Modifier.height(8.dp))
            line.startsWith("## ") -> Text(
                line.removePrefix("## "),
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
            )
            line.startsWith("- ") -> Row(Modifier.padding(start = 4.dp, bottom = 4.dp)) {
                Text("•", color = LegalGreen, fontSize = 13.sp, modifier = Modifier.width(14.dp))
                Text(line.removePrefix("- "), color = bodyColor, fontSize = 13.sp, lineHeight = 19.sp)
            }
            else -> Text(line, color = bodyColor, fontSize = 13.sp, lineHeight = 19.sp)
        }
    }
}

/**
 * "Okudum, kabul ediyorum" kutusu + iki belgeye link. Login ekrani ve
 * guncelleme kapisi (LegalConsentGate) ayni satiri kullanir.
 */
@Composable
fun LegalAcceptRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onOpen: (LegalDoc) -> Unit,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) },
        verticalAlignment = Alignment.Top,
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = CheckboxDefaults.colors(
                checkedColor = LegalGreen,
                uncheckedColor = Color.White.copy(alpha = 0.5f),
                checkmarkColor = Color.Black,
            ),
        )
        Column(Modifier.padding(top = 12.dp)) {
            Text(
                "I agree to the Terms of Use and Privacy Policy, including using my telemetry " +
                    "to train Chamy. While signed in, Mad+ automatically shares my app-recorded " +
                    "lap times and session-best telemetry traces for global benchmarks. " +
                    "I understand benchmark sharing is required.",
                color = Color.White.copy(alpha = 0.75f),
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
            Row {
                TextButton(
                    onClick = { onOpen(LegalDoc.TERMS) },
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                ) {
                    Text("Terms of Use", color = LegalGreen, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
                Spacer(Modifier.width(16.dp))
                TextButton(
                    onClick = { onOpen(LegalDoc.PRIVACY) },
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                ) {
                    Text("Privacy Policy", color = LegalGreen, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

/**
 * Zaten giris yapmis kullanicilar icin: kabul edilen surum eskiyse (ya da hic
 * yoksa) uygulamaya girmeden once bu ekran gosterilir.
 */
@Composable
fun LegalConsentGate(onAccept: () -> Unit, onSignOut: () -> Unit) {
    var accepted by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<LegalDoc?>(null) }

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .systemBarsPadding()
            .padding(horizontal = 24.dp, vertical = 32.dp),
    ) {
        Spacer(Modifier.weight(1f))
        Text("Before you continue", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        Text(
            "We've published our Terms of Use and Privacy Policy. They explain what Mad+ collects " +
                "and how race results and ratings are shared. Please review and accept them to keep " +
                "using Mad+.",
            color = Color.White.copy(alpha = 0.6f),
            fontSize = 14.sp,
            lineHeight = 20.sp,
        )
        Spacer(Modifier.height(20.dp))
        LegalAcceptRow(checked = accepted, onCheckedChange = { accepted = it }, onOpen = { open = it })
        Spacer(Modifier.weight(1f))
        Button(
            onClick = onAccept,
            enabled = accepted,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = LegalGreen,
                contentColor = Color.Black,
                disabledContainerColor = LegalGreen.copy(alpha = 0.25f),
                disabledContentColor = Color.White.copy(alpha = 0.5f),
            ),
        ) {
            Text("Continue", fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
        TextButton(onClick = onSignOut, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("Sign out", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
        }
    }

    open?.let { doc -> LegalDocumentDialog(doc) { open = null } }
}
