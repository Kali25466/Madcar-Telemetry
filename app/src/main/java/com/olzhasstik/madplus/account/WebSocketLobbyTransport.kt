package com.olzhasstik.madplus.account

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class WebSocketLobbyTransport(
    private val lobbyId: String,
    private val lobbyCode: String,
    private val account: CurrentAccount,
    private val endpoint: String,
    private val accessToken: String,
) : LobbyTransport {
    private val _connectionState = MutableStateFlow(LobbyConnectionState.DISCONNECTED)
    override val connectionState: StateFlow<LobbyConnectionState> = _connectionState.asStateFlow()
    private var client: LobbyRealtimeClient? = null

    override fun connect() {
        if (client != null) return
        client = LobbyRealtimeClient(
            endpoint = endpoint,
            accessToken = accessToken,
            listener = object : LobbyRealtimeListener {
                override fun onConnected() {
                    _connectionState.value = LobbyConnectionState.CONNECTED
                    client?.send(
                        LobbyRealtimeEnvelope(
                            type = LobbyRealtimeMessageType.JOIN,
                            lobbyId = "",
                            accountId = account.id,
                            role = account.role.value,
                            payload = LobbyRealtimeJson.encodePayload(
                                LobbyJoinPayload(lobbyCode, account.id, accessToken),
                            ),
                        ),
                    )
                }

                override fun onDisconnected(cause: Throwable?) {
                    _connectionState.value = LobbyConnectionState.DEGRADED
                }

                override fun onMessage(envelope: LobbyRealtimeEnvelope) = Unit
            },
        ).also { it.connect() }
        _connectionState.value = LobbyConnectionState.CONNECTING
    }

    override fun sendAuthorityEvent(event: SignedLobbyEvent): Boolean =
        client?.send(
            LobbyRealtimeEnvelope(
                type = LobbyRealtimeMessageType.AUTHORITY_EVENT,
                lobbyId = lobbyId,
                accountId = account.id,
                role = account.role.value,
                version = event.sequence,
                eventId = event.eventId,
                issuedAt = event.issuedAt,
                payload = LobbyRealtimeJson.encodePayload(event),
            ),
        ) == true

    override fun sendTelemetry(snapshot: DriverTelemetrySnapshot): Boolean =
        client?.send(
            LobbyRealtimeEnvelope(
                type = LobbyRealtimeMessageType.TELEMETRY,
                lobbyId = lobbyId,
                accountId = account.id,
                role = account.role.value,
                issuedAt = snapshot.issuedAt,
                payload = LobbyRealtimeJson.encodePayload(snapshot),
            ),
        ) == true

    override fun requestSnapshot(): Boolean =
        client?.send(
            LobbyRealtimeEnvelope(
                type = LobbyRealtimeMessageType.PING,
                lobbyId = lobbyId,
                accountId = account.id,
                role = account.role.value,
            ),
        ) == true

    override fun close() {
        client?.close()
        client = null
        _connectionState.value = LobbyConnectionState.DISCONNECTED
    }
}

class WebSocketLobbyTransportFactory : LobbyTransportFactory {
    override fun create(
        lobbyId: String,
        lobbyCode: String,
        account: CurrentAccount,
        signalingEndpoint: String,
        accessToken: String,
    ): LobbyTransport = WebSocketLobbyTransport(
        lobbyId = lobbyId,
        lobbyCode = lobbyCode,
        account = account,
        endpoint = signalingEndpoint,
        accessToken = accessToken,
    )
}
