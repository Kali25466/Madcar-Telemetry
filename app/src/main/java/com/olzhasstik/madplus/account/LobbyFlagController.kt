package com.olzhasstik.madplus.account

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Collections
import java.util.LinkedHashSet
import java.util.concurrent.atomic.AtomicLong





class LobbyFlagController(
    private val account: CurrentAccount,
    private val lobbyId: String,
    private val lobbyCode: String,
    private val endpoint: String,
    private val accessToken: String,
) : AutoCloseable {
    private val lastVersion = AtomicLong(0L)
    private val seenEvents = Collections.synchronizedSet(LinkedHashSet<String>())
    private val _state = MutableStateFlow(FlagState.NONE)
    val state: StateFlow<FlagState> = _state.asStateFlow()
    private val _telemetry = MutableStateFlow<List<DriverTelemetrySnapshot>>(emptyList())
    val telemetry: StateFlow<List<DriverTelemetrySnapshot>> = _telemetry.asStateFlow()
    private var client: LobbyRealtimeClient? = null
    private var assignedSafetyCarAccountId: String? = null
    @Volatile private var remoteLobbyId: String? = null

    val canControl: Boolean
        get() = account.role == AccountRole.FIA ||
            account.role == AccountRole.BOTH ||
            assignedSafetyCarAccountId == account.id

    
    val canControlSafetyCar: Boolean
        get() = assignedSafetyCarAccountId == account.id

    val canControlRace: Boolean
        get() = account.role == AccountRole.FIA || account.role == AccountRole.BOTH

    fun connect() {
        if (client != null) return
        client = LobbyRealtimeClient(endpoint, accessToken, object : LobbyRealtimeListener {
            override fun onConnected() {
                val sent = client?.send(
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

            override fun onDisconnected(cause: Throwable?) = Unit

            override fun onMessage(envelope: LobbyRealtimeEnvelope) {
                when (envelope.type) {
                    LobbyRealtimeMessageType.FLAG_STATE -> applyFlag(envelope)
                    LobbyRealtimeMessageType.SNAPSHOT -> applySnapshot(envelope)
                    LobbyRealtimeMessageType.TELEMETRY -> applyTelemetry(envelope)
                    else -> Unit
                }
            }
        }).also { it.connect() }
    }

    fun deploy() = sendCommand(FlagCommand.DEPLOY)
    fun ending() = sendCommand(FlagCommand.ENDING)
    fun control() = sendCommand(FlagCommand.CONTROL)
    fun green() = sendCommand(FlagCommand.GREEN)
    fun red() = sendCommand(FlagCommand.RED)

    fun assignSafetyCar(accountId: String) {
        check(account.role == AccountRole.FIA || account.role == AccountRole.BOTH) {
            "FIA role is required"
        }
        val sent = client?.send(
            LobbyRealtimeEnvelope(
                type = LobbyRealtimeMessageType.ASSIGN_SAFETY_CAR,
                lobbyId = remoteLobbyId ?: lobbyId,
                accountId = account.id,
                role = account.role.value,
                payload = LobbyRealtimeJson.encodePayload(AssignSafetyCarPayload(accountId)),
            ),
        ) ?: error("Lobby is not connected")
        check(sent) { "Lobby connection is unavailable; command was not sent" }
    }

    private fun sendCommand(command: FlagCommand) {
        check(canControl) { "Safety Car permission is required" }
        val sent = client?.send(
            LobbyRealtimeEnvelope(
                type = LobbyRealtimeMessageType.FLAG_COMMAND,
                lobbyId = remoteLobbyId ?: lobbyId,
                accountId = account.id,
                role = account.role.value,
                payload = LobbyRealtimeJson.encodePayload(FlagCommandPayload(command)),
            ),
        ) ?: error("Lobby is not connected")
        check(sent) { "Lobby connection is unavailable; assignment was not sent" }
    }

    private fun applyFlag(envelope: LobbyRealtimeEnvelope) {
        if (!accept(envelope)) return
        val payload = LobbyRealtimeJson.decodePayload<FlagStatePayload>(envelope)
        _state.value = payload.state
        FlagStateBus.publish(payload.state)
    }

    private fun applySnapshot(envelope: LobbyRealtimeEnvelope) {
        if (!accept(envelope)) return
        val payload = LobbyRealtimeJson.decodePayload<LobbySnapshotPayload>(envelope)
        assignedSafetyCarAccountId = payload.assignedSafetyCarAccountId
        _state.value = payload.state
        FlagStateBus.publish(payload.state)
    }

    private fun applyTelemetry(envelope: LobbyRealtimeEnvelope) {
        if (!canControlRace || envelope.lobbyId != remoteLobbyId) return
        val snapshot = LobbyRealtimeJson.decodePayload<DriverTelemetrySnapshot>(envelope)
        _telemetry.update { current ->
            val next = current.filterNot { it.accountId == snapshot.accountId } + snapshot
            next.sortedWith(compareByDescending<DriverTelemetrySnapshot> { it.lap }
                .thenByDescending { it.trackProgress }
                .thenBy { it.number })
                .take(MAX_TELEMETRY_DRIVERS)
        }
    }

    private fun accept(envelope: LobbyRealtimeEnvelope): Boolean {
        if (envelope.version < 0L) return false
        val knownLobbyId = remoteLobbyId
        if (knownLobbyId != null && envelope.lobbyId != knownLobbyId) return false
        if (knownLobbyId == null) remoteLobbyId = envelope.lobbyId
        synchronized(seenEvents) {
            if (seenEvents.contains(envelope.eventId)) return false
            if (seenEvents.size >= 128) seenEvents.iterator().next().let(seenEvents::remove)
            seenEvents.add(envelope.eventId)
        }
        while (true) {
            val current = lastVersion.get()
            if (envelope.version < current) return false
            if (envelope.version == current && envelope.type != LobbyRealtimeMessageType.SNAPSHOT) {
                return false
            }
            if (lastVersion.compareAndSet(current, envelope.version)) return true
        }
    }

    override fun close() {
        client?.close()
        client = null
        _state.value = FlagState.NONE
        _telemetry.value = emptyList()
        FlagStateBus.publish(FlagState.NONE)
    }

    private companion object {
        const val MAX_TELEMETRY_DRIVERS = 64
    }
}
