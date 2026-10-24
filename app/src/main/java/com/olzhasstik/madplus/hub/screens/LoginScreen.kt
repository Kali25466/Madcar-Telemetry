package com.olzhasstik.madplus.hub.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val MadGreen = Color(0xFF22C55E)
private val DiscordBlurple = Color(0xFF5865F2)










@Composable
fun LoginScreen(
    isWorking: Boolean,
    error: String?,
    legalAccepted: Boolean,
    onLegalAcceptedChange: (Boolean) -> Unit,
    onSignIn: () -> Unit,
    onDismissError: () -> Unit,
) {
    var openDoc by remember { mutableStateOf<LegalDoc?>(null) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize()) {

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                CinematicBackground()
                Logo()
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black)
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp)
                    .padding(top = 16.dp, bottom = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Sartlar kabul edilmeden Discord butonu calismaz.
                LegalAcceptRow(
                    checked = legalAccepted,
                    onCheckedChange = onLegalAcceptedChange,
                    onOpen = { openDoc = it },
                    enabled = !isWorking,
                )

                Spacer(Modifier.height(12.dp))

                Button(
                    onClick = onSignIn,
                    enabled = !isWorking && legalAccepted,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DiscordBlurple,
                        contentColor = Color.White,
                        disabledContainerColor = DiscordBlurple.copy(alpha = 0.35f),
                        disabledContentColor = Color.White.copy(alpha = 0.6f),
                    ),
                ) {
                    if (isWorking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = Color.White,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text("Signing in", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    } else {
                        Text("Continue with Discord", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                }

                Spacer(Modifier.height(14.dp))

                if (error != null) {
                    Text(
                        text = error,
                        color = Color(0xFFEF4444),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = onDismissError) {
                        Text("Dismiss", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                    }
                } else {
                    Text(
                        text = "Your name, number and nationality come next",
                        color = Color.White.copy(alpha = 0.45f),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }

    openDoc?.let { doc -> LegalDocumentDialog(doc) { openDoc = null } }
}


@Composable
private fun CinematicBackground() {
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    
                    
                    colors = listOf(
                        Color(0xFF0B1F16),
                        Color(0xFF0A1410),
                        Color(0xFF07090B),
                        Color.Black,
                    ),
                ),
            ),
    )
}

@Composable
private fun Logo() {
    
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 600, delayMillis = 250),
        label = "logoAlpha",
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.alpha(alpha),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "MAD",
                color = Color.White,
                fontSize = 44.sp,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.displaySmall,
            )
            Text(
                text = "+",
                color = MadGreen,
                fontSize = 44.sp,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.displaySmall,
            )
        }
        Spacer(Modifier.height(10.dp))
        
        
        Text(
            text = "Follow the driver, not the game",
            color = Color.White.copy(alpha = 0.55f),
            fontSize = 14.sp,
            fontWeight = FontWeight.Normal,
            letterSpacing = 0.3.sp,
            textAlign = TextAlign.Center,
        )
    }
}
