package com.olzhasstik.madplus.account

import kotlinx.coroutines.flow.StateFlow

enum class LobbyConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    DEGRADED,
}

data class DriverTelemetrySnapshot(
    val accountId: String,
    val number: Int,
    val speedKmh: Int,
    val throttle: Int,
    val brake: Int,
    val gear: Int,
    val lap: Int,
    val sector: Int,
    val trackProgress: Float,
    val currentLapMs: Long?,
    val previousLapDeltaMs: Long?,
    val bestLapDeltaMs: Long?,
    val issuedAt: Long,
    val sectorTimes: List<Long?> = emptyList(),
)

interface LobbyTransport : AutoCloseable {
    val connectionState: StateFlow<LobbyConnectionState>
    fun connect()
    fun sendAuthorityEvent(event: SignedLobbyEvent): Boolean
    fun sendTelemetry(snapshot: DriverTelemetrySnapshot): Boolean
    fun requestSnapshot(): Boolean
}






interface LobbyTransportFactory {
    fun create(
        lobbyId: String,
        lobbyCode: String,
        account: CurrentAccount,
        signalingEndpoint: String,
        accessToken: String,
    ): LobbyTransport
}
