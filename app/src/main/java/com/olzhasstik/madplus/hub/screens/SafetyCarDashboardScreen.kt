package com.olzhasstik.madplus.hub.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.olzhasstik.madplus.account.CurrentAccount
import com.olzhasstik.madplus.account.FlagState
import com.olzhasstik.madplus.account.FlagStateMachine
import com.olzhasstik.madplus.account.LobbyFlagController

@Composable
fun SafetyCarDashboardScreen(machine: FlagStateMachine) {
    val state by machine.state.collectAsState()
    SafetyCarControls(
        state = state,
        canControl = true,
        onDeploy = machine::deploy,
        onEnding = machine::ending,
        onControl = machine::control,
        onGreen = machine::green,
        onRed = machine::red,
    )
}

@Composable
fun SafetyCarDashboardScreen(account: CurrentAccount, machine: FlagStateMachine) {
    SafetyCarDashboardScreen(machine)
}

@Composable
fun RealtimeSafetyCarDashboardScreen(controller: LobbyFlagController) {
    val state by controller.state.collectAsState()
    DisposableEffect(controller) {
        controller.connect()
        onDispose { controller.close() }
    }
    SafetyCarControls(
        state = state,
        canControl = controller.canControlSafetyCar,
        onDeploy = controller::deploy,
        onEnding = controller::ending,
        onControl = controller::control,
        onGreen = controller::green,
        onRed = controller::red,
    )
}

@Composable
private fun SafetyCarControls(
    state: FlagState,
    canControl: Boolean,
    onDeploy: () -> Unit,
    onEnding: () -> Unit,
    onControl: () -> Unit,
    onGreen: () -> Unit,
    onRed: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("SAFETY CAR CONTROL", style = MaterialTheme.typography.headlineSmall)
        Text("Status: ${state.name}", style = MaterialTheme.typography.titleMedium)
        if (!canControl) {
            Text("Assigned Safety Car permissions are required", color = Color.Red)
        }
        Button(
            enabled = canControl && state == FlagState.NONE,
            onClick = onDeploy,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB71C1C)),
        ) { Text("DEPLOY") }
        Button(
            enabled = canControl && state == FlagState.DEPLOYED,
            onClick = onEnding,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE65100)),
        ) { Text("ENDING") }
        Button(
            enabled = canControl && state == FlagState.ENDING,
            onClick = onControl,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFC107)),
        ) { Text("CONTROL") }
        Button(
            enabled = canControl && state == FlagState.CONTROL,
            onClick = onGreen,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
        ) { Text("GREEN") }
        Button(
            enabled = canControl && state != FlagState.RED,
            onClick = onRed,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7F0000)),
        ) { Text("RED FLAG") }
    }
}
