package com.olzhasstik.madplus.hub.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight.Companion.Medium
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import java.util.Locale







@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileSetupScreen(
    discordDisplayName: String,
    initialInGameName: String?,
    initialNumber: Int?,
    initialNationality: String?,
    error: String? = null,
    onSubmit: (inGameName: String, number: Int, nationality: String?) -> Unit,
    onSignOut: () -> Unit,
) {
    var inGameName by remember {
        mutableStateOf(initialInGameName ?: discordDisplayName)
    }
    var numberText by remember { mutableStateOf(initialNumber?.toString().orEmpty()) }
    var nationality by remember { mutableStateOf(initialNationality.orEmpty()) }
    var expanded by remember { mutableStateOf(false) }

    val countries = remember {
        Locale.getISOCountries()
            .map { code -> code to Locale("", code).displayCountry }
            .filter { it.second.isNotBlank() }
            .sortedBy { it.second }
    }

    val number = numberText.toIntOrNull()
    val nameValid = inGameName.trim().length in 2..32
    val numberValid = number != null && number in 1..999
    val canSubmit = nameValid && numberValid

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "Set up your driver profile",
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "Signed in as $discordDisplayName",
                color = Color.White.copy(alpha = 0.45f),
                fontSize = 13.sp,
            )
            error?.let {
                Text(text = it, color = Color(0xFFFF6B6B), fontSize = 13.sp)
            }

            OutlinedTextField(
                value = inGameName,
                onValueChange = { if (it.length <= 32) inGameName = it },
                label = { Text("In-game name") },
                supportingText = {
                    Text(
                        if (inGameName.isBlank() || nameValid) {
                            "Exactly as it appears in Madcar"
                        } else {
                            "Between 2 and 32 characters"
                        }
                    )
                },
                isError = inGameName.isNotBlank() && !nameValid,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = numberText,
                onValueChange = { input ->
                    if (input.length <= 3 && input.all { it.isDigit() }) numberText = input
                },
                label = { Text("Racing number") },
                supportingText = {
                    Text(
                        if (numberText.isBlank() || numberValid) "1 to 999"
                        else "Pick a number between 1 and 999"
                    )
                },
                isError = numberText.isNotBlank() && !numberValid,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )

            ExposedDropdownMenuBox(
                expanded = expanded,
                onExpandedChange = { expanded = it },
            ) {
                OutlinedTextField(
                    value = countries.firstOrNull { it.first == nationality }?.second.orEmpty(),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Nationality (optional)") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                    modifier = Modifier.fillMaxWidth().menuAnchor(),
                )
                ExposedDropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                ) {
                    countries.forEach { (code, name) ->
                        DropdownMenuItem(
                            text = { Text("$name ($code)") },
                            onClick = {
                                nationality = code
                                expanded = false
                            },
                        )
                    }
                }
            }

            Button(
                onClick = {
                    onSubmit(inGameName.trim(), number ?: return@Button, nationality.takeIf { it.isNotBlank() })
                },
                enabled = canSubmit,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF22C55E),
                    contentColor = Color.Black,
                ),
            ) {
                Text("Continue", fontSize = 15.sp, fontWeight = Medium)
            }

            TextButton(
                onClick = onSignOut,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Sign out", color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
            }
        }
    }
}
