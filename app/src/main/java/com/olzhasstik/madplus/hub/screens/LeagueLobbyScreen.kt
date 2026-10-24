package com.olzhasstik.madplus.hub.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.olzhasstik.madplus.account.AccountRole
import com.olzhasstik.madplus.account.CurrentAccount
import com.olzhasstik.madplus.account.LobbyAccessTokens
import com.olzhasstik.madplus.account.LobbyFlagController
import com.olzhasstik.madplus.account.LobbyRealtimeConfig
import com.olzhasstik.madplus.account.LobbyRealtimeHttpClient
import com.olzhasstik.madplus.account.LobbyRealtimeServiceException
import kotlinx.coroutines.launch

@Composable
fun LeagueLobbyScreen(account: CurrentAccount) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var track by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var controller by remember { mutableStateOf<LobbyFlagController?>(null) }
    var realtimeConfig by remember { mutableStateOf(LobbyRealtimeConfig.load(context)) }
    var endpointInput by remember { mutableStateOf(realtimeConfig.websocketBaseUrl) }
    var stewardKeyInput by remember { mutableStateOf(realtimeConfig.stewardKey) }
    var editingConfig by remember { mutableStateOf(!realtimeConfig.isConfigured) }
    val isFia = account.role == AccountRole.FIA || account.role == AccountRole.BOTH
    val isDriver = account.role == AccountRole.DRIVER || account.role == AccountRole.BOTH

    DisposableEffect(controller) {
        controller?.connect()
        onDispose { controller?.close() }
    }

    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("League")
        if (editingConfig) {
            Text(
                if (isFia) {
                    "Enter the lobby service URL and the steward key you were given."
                } else {
                    "Enter the lobby service URL. Drivers need nothing else — just a lobby code."
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = endpointInput,
                onValueChange = { endpointInput = it },
                label = { Text("Lobby service URL") },
                placeholder = { Text("https://lobby.example.up.railway.app") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            if (isFia) {
                OutlinedTextField(
                    value = stewardKeyInput,
                    onValueChange = { stewardKeyInput = it },
                    label = { Text("Steward key (FIA)") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            }
            Button(
                enabled = LobbyRealtimeConfig(websocketBaseUrl = endpointInput.trim()).isConfigured,
                onClick = {
                    val saved = LobbyRealtimeConfig(
                        websocketBaseUrl = endpointInput.trim().removeSuffix("/"),
                        stewardKey = stewardKeyInput.trim(),
                        iceServers = realtimeConfig.iceServers,
                    )
                    LobbyRealtimeConfig.save(context, saved)
                    realtimeConfig = saved
                    editingConfig = false
                    status = "Realtime service configured"
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Save realtime configuration") }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Realtime service ready", color = MaterialTheme.colorScheme.primary)
                TextButton(onClick = { editingConfig = true }) { Text("Change") }
            }
        }
        if (isFia) {
            OutlinedTextField(
                value = track,
                onValueChange = { track = it },
                label = { Text("Track") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Button(
                enabled = !busy && track.isNotBlank() && realtimeConfig.isConfigured,
                onClick = {
                    busy = true
                    scope.launch {
                        runCatching {
                            createLobbyWithToken(context, realtimeConfig, account, track)
                        }.onSuccess { (remote, token) ->
                            status = "Lobby created. Share code: ${remote.lobbyCode}"
                            controller = LobbyFlagController(
                                account = account,
                                lobbyId = remote.lobbyId,
                                lobbyCode = remote.lobbyCode,
                                endpoint = realtimeConfig.endpoint(remote.lobbyCode),
                                accessToken = token,
                            )
                        }.onFailure {
                            status = it.message ?: "Unable to create lobby"
                        }
                        busy = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Create private lobby") }
        }
        if (isDriver) {
            OutlinedTextField(
                value = code,
                onValueChange = { code = it.uppercase().filter(Char::isLetterOrDigit).take(6) },
                label = { Text("Lobby code") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Button(
                enabled = !busy && code.length == 6 && realtimeConfig.isConfigured,
                onClick = {
                    busy = true
                    scope.launch {
                        runCatching {
                            LobbyAccessTokens.obtain(context, realtimeConfig, account)
                        }.onSuccess { token ->
                            controller = LobbyFlagController(
                                account = account,
                                lobbyId = "",
                                lobbyCode = code,
                                endpoint = realtimeConfig.endpoint(code),
                                accessToken = token,
                            )
                            status = "Joining realtime lobby $code"
                        }.onFailure {
                            status = it.message ?: "Unable to join lobby"
                        }
                        busy = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Join lobby") }
        }
        status?.let { Text(it) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(if (isFia) "FIA controls enabled" else "Driver mode")
            Text("Account #${account.number}")
        }
    }
}





private suspend fun createLobbyWithToken(
    context: android.content.Context,
    config: LobbyRealtimeConfig,
    account: CurrentAccount,
    track: String,
): Pair<com.olzhasstik.madplus.account.RemoteLobbyCreated, String> {
    var token = LobbyAccessTokens.obtain(context, config, account)
    return try {
        LobbyRealtimeHttpClient(config.websocketBaseUrl, token)
            .createLobby(account.id, track, 30) to token
    } catch (error: LobbyRealtimeServiceException) {
        if (error.statusCode != 401) throw error
        token = LobbyAccessTokens.obtain(context, config, account, forceRefresh = true)
        LobbyRealtimeHttpClient(config.websocketBaseUrl, token)
            .createLobby(account.id, track, 30) to token
    }
}
