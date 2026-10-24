package com.olzhasstik.madplus.account

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class HazardConnectionPolicy {
    HOLD_LAST_STATE,
}

data class HazardPresentation(
    val state: FlagState,
    val connectionState: LobbyConnectionState,
    val staleSince: Long?,
)

class LobbySafetyState(
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val _presentation = MutableStateFlow(
        HazardPresentation(FlagState.NONE, LobbyConnectionState.DISCONNECTED, null),
    )
    val presentation: StateFlow<HazardPresentation> = _presentation.asStateFlow()

    fun applyRemoteState(state: FlagState) {
        _presentation.value = _presentation.value.copy(state = state, staleSince = null)
    }

    fun applyConnectionState(state: LobbyConnectionState) {
        val previous = _presentation.value
        _presentation.value = previous.copy(
            connectionState = state,
            staleSince = if (state == LobbyConnectionState.CONNECTED) null
            else previous.staleSince ?: clock(),
        )
    }
}
