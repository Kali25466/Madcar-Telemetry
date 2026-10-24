package com.madplus.lobby

import io.ktor.server.websocket.*
import io.ktor.websocket.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.UUID
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

class LobbyService(
    private val tokenVerifier: TokenVerifier,
    private val clock: () -> Long,
    private val store: LobbyStore = InMemoryLobbyStore(),
    private val eventBus: LobbyEventBus = LocalLobbyEventBus(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private data class Participant(
        val principal: LobbyPrincipal,
        val session: DefaultWebSocketServerSession,
    )

    private data class Lobby(
        val id: String = UUID.randomUUID().toString(),
        val code: String,
        val ownerAccountId: String,
        val trackName: String,
        val maxDrivers: Int,
        var state: FlagState = FlagState.NONE,
        var version: Long = 0L,
        var assignedSafetyCar: String? = null,
        val participants: MutableMap<String, Participant> = ConcurrentHashMap(),
        val mutex: Mutex = Mutex(),
    )

    private val lobbies = ConcurrentHashMap<String, Lobby>()
    private val random = SecureRandom()
    private val locallyPublishedEvents = ConcurrentHashMap.newKeySet<String>()

    init {
        eventBus.subscribe { code, envelope ->
            if (!locallyPublishedEvents.remove(envelope.eventId)) {
                val lobby = lobbies[code] ?: return@subscribe
                if (envelope.type == MessageType.FLAG_STATE) {
                    val payload = ProtocolJson.payload<FlagStatePayload>(envelope)
                    lobby.state = payload.state
                    lobby.version = envelope.version
                } else if (envelope.type == MessageType.SNAPSHOT) {
                    val payload = ProtocolJson.payload<SnapshotPayload>(envelope)
                    lobby.state = payload.state
                    lobby.version = payload.version
                    lobby.assignedSafetyCar = payload.assignedSafetyCarAccountId
                }
                scope.launch {
                    when (envelope.type) {
                        MessageType.TELEMETRY -> broadcastToRoles(lobby, envelope) {
                            it == "FIA" || it == "BOTH"
                        }
                        MessageType.SIGNAL -> broadcastSignal(lobby, envelope)
                        else -> broadcast(lobby, envelope)
                    }
                }
            }
        }
    }

    fun authenticate(header: String?): LobbyPrincipal {
        val token = header?.removePrefix("Bearer ")?.trim()
        if (token.isNullOrBlank()) throw SecurityException("Bearer token is required")
        return try {
            tokenVerifier.verify(token)
        } catch (error: IllegalArgumentException) {
            throw SecurityException(error.message ?: "Invalid access token")
        }
    }

    fun createLobby(principal: LobbyPrincipal, request: CreateLobbyRequest): LobbyCreated {
        require(principal.role == "FIA" || principal.role == "BOTH") {
            "FIA role is required"
        }
        require(principal.accountId == request.ownerAccountId) { "Owner account mismatch" }
        require(request.trackName.isNotBlank()) { "Track name is required" }
        require(request.maxDrivers in 2..30) { "Max drivers must be between 2 and 30" }
        val code = allocateCode()
        val lobby = Lobby(
            code = code,
            ownerAccountId = principal.accountId,
            trackName = request.trackName,
            maxDrivers = request.maxDrivers,
        )
        store.create(
            LobbyRecord(lobby.id, code, lobby.ownerAccountId, lobby.trackName, lobby.maxDrivers,
                lobby.state, lobby.version, lobby.assignedSafetyCar),
        )
        require(lobbies.putIfAbsent(code, lobby) == null) { "Lobby code is already in use" }
        return LobbyCreated(lobby.id, lobby.code, request.trackName, request.maxDrivers)
    }

    suspend fun handle(session: DefaultWebSocketServerSession, code: String) {
        val normalizedCode = normalize(code)
        val lobby = lobbies.computeIfAbsent(normalizedCode) {
            val record = store.find(normalizedCode) ?: error("Lobby does not exist")
            Lobby(record.id, record.code, record.ownerAccountId, record.trackName, record.maxDrivers,
                record.state, record.version, record.assignedSafetyCar)
        }
        val first = session.incoming.receive()
        require(first is Frame.Text) { "JOIN must be the first message" }
        val joinEnvelope = ProtocolJson.decode(first.readText())
        require(joinEnvelope.type == MessageType.JOIN) { "JOIN must be the first message" }
        val join = ProtocolJson.payload<JoinPayload>(joinEnvelope)
        require(normalize(join.lobbyCode) == lobby.code) { "Lobby code mismatch" }
        val principal = tokenVerifier.verify(join.accessToken)
        require(principal.accountId == join.accountId) { "Token account mismatch" }
        require(principal.role == "DRIVER" || principal.role == "BOTH" ||
            principal.accountId == lobby.ownerAccountId) {
            "Driver role is required to join this lobby"
        }
        require(!lobby.participants.containsKey(principal.accountId)) {
            "Account is already connected"
        }
        val connectedDrivers = lobby.participants.values.count {
            it.principal.role == "DRIVER" || it.principal.role == "BOTH"
        }
        require(principal.accountId == lobby.ownerAccountId || connectedDrivers < lobby.maxDrivers) {
            "Lobby is full"
        }
        require(lobby.participants.putIfAbsent(principal.accountId, Participant(principal, session)) == null) {
            "Account is already connected"
        }
        try {
            sendSnapshot(session, lobby)
            broadcastRosterChange(lobby)
            broadcastPeerHello(lobby, principal.accountId)
            for (frame in session.incoming) {
                if (frame is Frame.Text) handleMessage(lobby, principal, ProtocolJson.decode(frame.readText()))
            }
        } finally {
            lobby.participants.remove(principal.accountId)
            broadcastRosterChange(lobby)
        }
    }

    private suspend fun handleMessage(lobby: Lobby, principal: LobbyPrincipal, envelope: Envelope) {
        require(envelope.lobbyId.isBlank() || envelope.lobbyId == lobby.id) { "Lobby mismatch" }
        when (envelope.type) {
            MessageType.FLAG_COMMAND -> {
                lobby.mutex.withLock {
                    val command = ProtocolJson.payload<FlagCommandPayload>(envelope).command
                    require(principal.role == "FIA" || principal.role == "BOTH" ||
                        lobby.assignedSafetyCar == principal.accountId) {
                        "Safety Car permission is required"
                    }
                    val next = command.toState()
                    require(canTransition(lobby.state, next)) {
                        "Invalid flag transition ${lobby.state} -> $next"
                    }
                    val updated = store.updateState(lobby.code, lobby.version, next)
                    lobby.state = updated.state
                    lobby.version = updated.version
                    val envelope = Envelope(
                            type = MessageType.FLAG_STATE,
                            lobbyId = lobby.id,
                            version = lobby.version,
                            accountId = principal.accountId,
                            role = principal.role,
                            payload = ProtocolJson.encodePayload(
                                FlagStatePayload(next, clock(), principal.accountId),
                            ),
                        )
                    broadcast(lobby, envelope)
                    locallyPublishedEvents.add(envelope.eventId)
                    eventBus.publish(lobby.code, envelope)
                    if (next == FlagState.GREEN) scheduleClearAfterGreen(lobby)
                }
            }
            MessageType.ASSIGN_SAFETY_CAR -> {
                lobby.mutex.withLock {
                    require(principal.role == "FIA" || principal.role == "BOTH") {
                        "FIA role is required"
                    }
                    val assignment = ProtocolJson.payload<AssignSafetyCarPayload>(envelope)
                    require(lobby.participants.containsKey(assignment.accountId)) {
                        "Assigned account is not in the lobby"
                    }
                    val assigned = lobby.participants.getValue(assignment.accountId).principal
                    require(assigned.role == "DRIVER" || assigned.role == "BOTH") {
                        "Safety Car must be assigned to a driver account"
                    }
                    val updated = store.assignSafetyCar(lobby.code, assignment.accountId, lobby.version)
                    lobby.assignedSafetyCar = updated.assignedSafetyCar
                    lobby.version = updated.version
                    broadcastRosterChange(lobby)
                    val snapshot = snapshotEnvelope(lobby)
                    locallyPublishedEvents.add(snapshot.eventId)
                    eventBus.publish(lobby.code, snapshot)
                }
            }
            MessageType.AUTHORITY_EVENT -> {
                require(principal.accountId == envelope.accountId) {
                    "Event account mismatch"
                }
                require(envelope.lobbyId == lobby.id) { "Lobby mismatch" }
                val outbound = envelope.copy(accountId = principal.accountId, role = principal.role)
                broadcast(lobby, outbound)
                locallyPublishedEvents.add(outbound.eventId)
                eventBus.publish(lobby.code, outbound)
            }
            MessageType.TELEMETRY -> {
                require(principal.accountId == envelope.accountId) {
                    "Telemetry account mismatch"
                }
                require(envelope.lobbyId == lobby.id) { "Lobby mismatch" }
                val outbound = envelope.copy(accountId = principal.accountId, role = principal.role)
                broadcastToRoles(
                    lobby,
                    outbound,
                ) { it == "FIA" || it == "BOTH" }
                locallyPublishedEvents.add(outbound.eventId)
                eventBus.publish(lobby.code, outbound)
            }
            MessageType.SIGNAL -> {
                val signal = ProtocolJson.payload<SignalPayload>(envelope)
                require(signal.fromAccountId == principal.accountId) { "Signal account mismatch" }
                val outbound = Frame.Text(
                    ProtocolJson.encode(
                        envelope.copy(
                            accountId = principal.accountId,
                            role = principal.role,
                        ),
                    ),
                )
                if (signal.toAccountId == "*") {
                    for ((accountId, participant) in lobby.participants) {
                        if (accountId != principal.accountId) participant.session.send(outbound)
                    }
                } else {
                    require(lobby.participants.containsKey(signal.toAccountId)) {
                        "Signal destination is not in the lobby"
                    }
                    lobby.participants[signal.toAccountId]?.session?.send(outbound)
                }
            }
            MessageType.PING -> sendSnapshot(principalSession(lobby, principal), lobby)
            else -> Unit
        }
    }

    private fun principalSession(lobby: Lobby, principal: LobbyPrincipal) =
        lobby.participants[principal.accountId]?.session ?: error("Participant disconnected")

    private suspend fun sendSnapshot(session: DefaultWebSocketServerSession, lobby: Lobby) {
        session.send(
            Frame.Text(
                ProtocolJson.encode(snapshotEnvelope(lobby)),
            ),
        )
    }

    private fun snapshotEnvelope(lobby: Lobby) = Envelope(
        type = MessageType.SNAPSHOT,
        lobbyId = lobby.id,
        version = lobby.version,
        payload = ProtocolJson.encodePayload(
            SnapshotPayload(lobby.id, lobby.state, lobby.version, clock(), lobby.assignedSafetyCar),
        ),
    )

    private suspend fun broadcastRosterChange(lobby: Lobby) {
        for (participant in lobby.participants.values.toList()) {
            sendSnapshot(participant.session, lobby)
        }
    }

    private suspend fun broadcastPeerHello(lobby: Lobby, joinedAccountId: String) {
        for ((accountId, participant) in lobby.participants) {
            if (accountId == joinedAccountId) continue
            participant.session.send(
                Frame.Text(
                    ProtocolJson.encode(
                        Envelope(
                            type = MessageType.SIGNAL,
                            lobbyId = lobby.id,
                            accountId = joinedAccountId,
                            role = lobby.participants.getValue(joinedAccountId).principal.role,
                            payload = ProtocolJson.encodePayload(
                                SignalPayload(
                                    fromAccountId = joinedAccountId,
                                    toAccountId = accountId,
                                    kind = "HELLO",
                                ),
                            ),
                        ),
                    ),
                ),
            )
            lobby.participants[joinedAccountId]?.session?.send(
                Frame.Text(
                    ProtocolJson.encode(
                        Envelope(
                            type = MessageType.SIGNAL,
                            lobbyId = lobby.id,
                            accountId = accountId,
                            role = participant.principal.role,
                            payload = ProtocolJson.encodePayload(
                                SignalPayload(
                                    fromAccountId = accountId,
                                    toAccountId = joinedAccountId,
                                    kind = "HELLO",
                                ),
                            ),
                        ),
                    ),
                ),
            )
        }
    }

    private suspend fun broadcast(lobby: Lobby, envelope: Envelope) {
        val text = ProtocolJson.encode(envelope)
        for (participant in lobby.participants.values.toList()) {
            try {
                participant.session.send(Frame.Text(text))
            } catch (error: IOException) {
                participant.session.close(CloseReason(CloseReason.Codes.GOING_AWAY, error.message ?: "write failed"))
            }
        }
    }

    private suspend fun broadcastToRoles(
        lobby: Lobby,
        envelope: Envelope,
        predicate: (String) -> Boolean,
    ) {
        val text = ProtocolJson.encode(envelope)
        for (participant in lobby.participants.values.toList()) {
            if (!predicate(participant.principal.role)) continue
            try {
                participant.session.send(Frame.Text(text))
            } catch (error: IOException) {
                participant.session.close(CloseReason(CloseReason.Codes.GOING_AWAY, error.message ?: "write failed"))
            }

        }
    }

    
    private suspend fun broadcastSignal(lobby: Lobby, envelope: Envelope) {
        val signal = envelope.payload?.let { ProtocolJson.payload<SignalPayload>(envelope) }
            ?: return
        val text = ProtocolJson.encode(envelope)
        for ((accountId, participant) in lobby.participants.toMap()) {
            if (signal.toAccountId != "*" && signal.toAccountId != accountId) continue
            if (accountId == envelope.accountId) continue
            try {
                participant.session.send(Frame.Text(text))
            } catch (error: IOException) {
                participant.session.close(CloseReason(CloseReason.Codes.GOING_AWAY, error.message ?: "write failed"))
            }
        }
    }

    private fun scheduleClearAfterGreen(lobby: Lobby) {
        scope.launch {
            delay(GREEN_CLEARANCE_MS)
            lobby.mutex.withLock {
                if (lobby.state != FlagState.GREEN) return@withLock
            val updated = store.updateState(lobby.code, lobby.version, FlagState.NONE)
            lobby.state = updated.state
            lobby.version = updated.version
            val envelope = Envelope(
                    type = MessageType.FLAG_STATE,
                        lobbyId = lobby.id,
                        version = lobby.version,
                        accountId = lobby.ownerAccountId,
                        role = "FIA",
                        payload = ProtocolJson.encodePayload(
                            FlagStatePayload(FlagState.NONE, clock(), lobby.ownerAccountId),
                        ),
                    )
                broadcast(lobby, envelope)
                eventBus.publish(lobby.code, envelope)
            }
        }
    }

    private fun FlagCommand.toState(): FlagState = when (this) {
        FlagCommand.DEPLOY -> FlagState.DEPLOYED
        FlagCommand.ENDING -> FlagState.ENDING
        FlagCommand.CONTROL -> FlagState.CONTROL
        FlagCommand.GREEN -> FlagState.GREEN
        FlagCommand.RED -> FlagState.RED
    }

    private fun canTransition(from: FlagState, to: FlagState): Boolean =
        to == FlagState.RED ||
            (from == FlagState.NONE && to == FlagState.DEPLOYED) ||
            (from == FlagState.DEPLOYED && to == FlagState.ENDING) ||
            (from == FlagState.ENDING && to == FlagState.CONTROL) ||
            (from == FlagState.CONTROL && to == FlagState.GREEN) ||
            (from == FlagState.DEPLOYED && to == FlagState.CONTROL)

    private fun normalize(code: String): String =
        code.trim().uppercase().also {
            require(Regex("^[A-Z]{2}[0-9]{4}$").matches(it)) { "Invalid lobby code" }
        }

    private fun allocateCode(): String {
        val letters = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
        val digits = "0123456789"
        repeat(16) {
            val code = buildString {
                repeat(2) { append(letters[random.nextInt(letters.length)]) }
                repeat(4) { append(digits[random.nextInt(digits.length)]) }
            }
            if (!lobbies.containsKey(code)) return code
        }
        error("Unable to allocate a unique lobby code")
    }

    companion object {
        private const val GREEN_CLEARANCE_MS = 5_000L
    }
}

data class LobbyCreated(
        val lobbyId: String,
        val lobbyCode: String,
        val trackName: String,
        val maxDrivers: Int,
)
