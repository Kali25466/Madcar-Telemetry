package com.olzhasstik.madplus.account

import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class FlagState { NONE, DEPLOYED, ENDING, CONTROL, GREEN, RED }

data class FlagUpdate(
    val state: FlagState,
    val timestamp: Long,
    val version: Long = 0L,
    val eventId: String? = null,
)

class FlagStateMachine(
    private val scope: CoroutineScope,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val _state = MutableStateFlow(FlagState.NONE)
    private var endingJob: Job? = null
    val state: StateFlow<FlagState> = _state.asStateFlow()

    fun deploy() = transition(FlagState.DEPLOYED)
    fun ending() {
        transition(FlagState.ENDING)
        endingJob?.cancel()
    }
    fun control() = transition(FlagState.CONTROL)
    fun green() {
        endingJob?.cancel()
        transition(FlagState.GREEN)
        scope.launch {
            delay(GREEN_CLEARANCE_MS)
            if (_state.value == FlagState.GREEN) transition(FlagState.NONE)
        }
    }
    fun red() = transition(FlagState.RED)

    private fun transition(next: FlagState): FlagUpdate {
        val current = _state.value
        FlagStateReducer.requireTransition(current, next)
        _state.value = next
        FlagStateBus.publish(next)
        return FlagUpdate(next, clock())
    }

    private companion object {
        const val GREEN_CLEARANCE_MS = 5_000L
    }
}
