package com.olzhasstik.madplus.account

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect





class HostLobbyCoordinator(
    private val lobbyId: String,
    private val hostAccount: CurrentAccount,
    private val transport: LobbyTransport,
    signingKey: ByteArray,
    private val snapshotStore: LobbySnapshotStore? = null,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val log = ReplicatedLobbyLog(lobbyId, signingKey, clock)
    private val safety = LobbySafetyState(clock)
    private val _snapshot = MutableStateFlow<LobbySnapshot>(
        snapshotStore?.load(lobbyId) ?: LobbySnapshot(
            lobbyId = lobbyId,
            epoch = 1L,
            sequence = 0L,
            authorityAccountId = hostAccount.id,
            flagState = FlagState.NONE,
            issuedAt = clock(),
            eventDigest = log.currentDigest(),
        ),
    )
    val snapshot: StateFlow<LobbySnapshot> = _snapshot.asStateFlow()
    val hazard: StateFlow<HazardPresentation> = safety.presentation

    init {
        require(hostAccount.role == AccountRole.FIA || hostAccount.role == AccountRole.BOTH) {
            "FIA account is required to host a lobby"
        }
    }

    fun start() {
        safety.applyConnectionState(LobbyConnectionState.CONNECTING)
        scope.launch {
            transport.connectionState.collect { safety.applyConnectionState(it) }
        }
        transport.connect()
    }

    fun publishFlag(next: FlagState): Boolean {
        val current = _snapshot.value.flagState
        FlagStateReducer.requireTransition(current, next)
        val event = log.append(
            epoch = _snapshot.value.epoch,
            issuedBy = hostAccount.id,
            type = "FLAG_STATE",
            payload = next.name,
        )
        if (!transport.sendAuthorityEvent(event)) return false
        val updated = _snapshot.value.copy(
            sequence = event.sequence,
            flagState = next,
            issuedAt = event.issuedAt,
            eventDigest = event.digest,
        )
        _snapshot.value = updated
        snapshotStore?.save(updated)
        safety.applyRemoteState(next)
        FlagStateBus.publish(next)
        return true
    }

    fun publishTelemetry(snapshot: DriverTelemetrySnapshot): Boolean =
        transport.sendTelemetry(snapshot)

    fun onConnectionState(state: LobbyConnectionState) {
        safety.applyConnectionState(state)
    }

    fun recoverAuthority(
        candidates: Collection<AuthorityCandidate>,
        previousAuthority: LobbyAuthority?,
    ): LobbyAuthority? =
        LobbyAuthorityElection.elect(candidates, previousAuthority, clock())

    override fun close() {
        safety.applyConnectionState(LobbyConnectionState.DISCONNECTED)
        transport.close()
        scope.cancel()
    }
}
