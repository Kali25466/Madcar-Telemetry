package com.olzhasstik.madplus.account

import androidx.room.withTransaction
import java.util.UUID
import java.security.SecureRandom

data class CreateLobbyRequest(
    val trackName: String,
    val maxDrivers: Int = 30,
    val vehicleClass: String = "generic",
    val sessionType: String = "PRACTICE",
    val durationMinutes: Int? = null,
)

data class PrivateLobbySnapshot(
    val lobby: LobbyEntity,
    val participants: List<LobbyParticipantEntity>,
)

class PrivateLobbyRepository(
    private val database: AccountDatabase,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val random: SecureRandom = SecureRandom(),
) {
    private val dao = database.lobbyDao()
    private val events = database.accountEventDao()

    suspend fun create(fiaAccountId: String, request: CreateLobbyRequest): PrivateLobbySnapshot =
        database.withTransaction {
            require(request.trackName.isNotBlank()) { "Track is required" }
            require(request.maxDrivers in 2..30) { "Max drivers must be between 2 and 30" }
            require(request.durationMinutes == null || request.durationMinutes >= 0) {
                "Duration cannot be negative"
            }
            val role = database.roleDao().getRoleByAccountId(fiaAccountId)
                .map { AccountRole.fromValue(it.role) }
            require(role.any { it == AccountRole.FIA || it == AccountRole.BOTH }) {
                "FIA role is required"
            }
            val now = clock()
            val lobby = LobbyEntity(
                lobbyId = UUID.randomUUID().toString(),
                createdByFiaId = fiaAccountId,
                lobbyCode = allocateCode(),
                trackName = request.trackName.trim(),
                status = LobbyStatus.WAITING.name,
                maxDrivers = request.maxDrivers,
                vehicleClass = request.vehicleClass,
                sessionType = request.sessionType,
                durationMinutes = request.durationMinutes,
                createdAt = now,
                updatedAt = now,
                startedAt = null,
                endedAt = null,
            )
            dao.insertLobby(lobby)
            events.insert(
                AccountEventEntity(
                    UUID.randomUUID().toString(),
                    fiaAccountId,
                    "CREATE_LOBBY",
                    """{"lobbyId":"${lobby.lobbyId}","code":"${lobby.lobbyCode}"}""",
                    now,
                )
            )
            PrivateLobbySnapshot(lobby, emptyList())
        }

    suspend fun join(driverAccountId: String, code: String): PrivateLobbySnapshot =
        database.withTransaction {
            val role = database.roleDao().getRoleByAccountId(driverAccountId)
                .map { AccountRole.fromValue(it.role) }
            require(role.any { it == AccountRole.DRIVER || it == AccountRole.BOTH }) {
                "DRIVER role is required"
            }
            val lobby = dao.findByCode(normalizeCode(code))
                ?: error("Lobby code is invalid or expired")
            require(lobby.status == LobbyStatus.WAITING.name || lobby.status == LobbyStatus.ACTIVE.name) {
                "Lobby is not accepting drivers"
            }
            require(dao.activeMembershipCount(lobby.lobbyId, driverAccountId) == 0) {
                "Driver is already in this lobby"
            }
            require(dao.activeParticipantCount(lobby.lobbyId) < lobby.maxDrivers) {
                "Lobby is full"
            }
            val now = clock()
            dao.insertParticipant(
                LobbyParticipantEntity(
                    UUID.randomUUID().toString(),
                    lobby.lobbyId,
                    driverAccountId,
                    LobbyParticipantRole.DRIVER.name,
                    now,
                    "{}",
                    true,
                )
            )
            dao.touch(lobby.lobbyId, now)
            events.insert(
                AccountEventEntity(
                    UUID.randomUUID().toString(),
                    driverAccountId,
                    "JOIN_LOBBY",
                    """{"lobbyId":"${lobby.lobbyId}"}""",
                    now,
                )
            )
            snapshot(lobby.lobbyId)
        }

    suspend fun snapshot(lobbyId: String): PrivateLobbySnapshot = PrivateLobbySnapshot(
        dao.findById(lobbyId) ?: error("Lobby does not exist"),
        dao.activeParticipants(lobbyId),
    )

    suspend fun transition(lobbyId: String, status: LobbyStatus, now: Long = clock()): PrivateLobbySnapshot {
        val lobby = dao.findById(lobbyId) ?: error("Lobby does not exist")
        require(validTransition(LobbyStatus.valueOf(lobby.status), status)) {
            "Invalid lobby transition ${lobby.status} -> $status"
        }
        dao.updateStatus(
            lobbyId,
            status.name,
            now,
            if (status == LobbyStatus.ACTIVE) now else lobby.startedAt,
            if (status == LobbyStatus.FINISHED || status == LobbyStatus.CANCELLED) now else lobby.endedAt,
        )
        return snapshot(lobbyId)
    }

    private suspend fun allocateCode(): String {
        val letters = "ABCDEFGHJKLMNPQRSTUVWXYZ"
        repeat(5) {
            val code = buildString {
                append(letters[random.nextInt(letters.length)])
                append(letters[random.nextInt(letters.length)])
                repeat(4) { append(random.nextInt(10)) }
            }
            if (dao.findByCode(code) == null) return code
        }
        error("Unable to allocate lobby code")
    }

    private fun normalizeCode(code: String): String =
        code.replace("-", "").trim().uppercase().also {
            require(LOBBY_CODE.matches(it)) { "Lobby code must match AB1234" }
        }

    private fun validTransition(from: LobbyStatus, to: LobbyStatus): Boolean =
        when (from) {
            LobbyStatus.WAITING -> to == LobbyStatus.ACTIVE || to == LobbyStatus.CANCELLED
            LobbyStatus.ACTIVE -> to == LobbyStatus.FINISHED || to == LobbyStatus.CANCELLED
            LobbyStatus.FINISHED, LobbyStatus.CANCELLED -> false
        }

    companion object {
        private val LOBBY_CODE = Regex("^[A-Z]{2}[0-9]{4}$")
    }
}
