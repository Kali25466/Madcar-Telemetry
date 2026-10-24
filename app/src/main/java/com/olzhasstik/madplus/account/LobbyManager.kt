package com.olzhasstik.madplus.account

import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

data class Lobby(
    val code: String,
    val ownerAccountId: String,
    val createdAt: Long,
    val participantAccountIds: Set<String> = emptySet(),
)

class LobbyManager(
    private val accounts: AccountRepository,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val random: SecureRandom = SecureRandom(),
) {
    private val lobbies = ConcurrentHashMap<String, Lobby>()

    suspend fun createLobby(fiaAccountId: String): Lobby {
        accounts.requireFiaRole(fiaAccountId)
        check(lobbies.values.count { it.ownerAccountId == fiaAccountId } < MAX_LOBBIES_PER_FIA) {
            "An FIA account may own at most $MAX_LOBBIES_PER_FIA concurrent lobbies"
        }
        val lobby = Lobby(generateCode(), fiaAccountId, clock())
        check(lobbies.putIfAbsent(lobby.code, lobby) == null) {
            "Unable to allocate a unique lobby code"
        }
        return lobby
    }

    suspend fun joinLobby(driverAccountId: String, code: String): Lobby {
        accounts.requireDriverRole(driverAccountId)
        val normalized = code.trim().uppercase()
        val lobby = lobbies[normalized] ?: error("Lobby code is invalid or expired")
        val updated = lobby.copy(
            participantAccountIds = lobby.participantAccountIds + driverAccountId,
        )
        lobbies[normalized] = updated
        return updated
    }

    fun closeLobby(code: String) {
        lobbies.remove(code.trim().uppercase())
    }

    private fun generateCode(): String {
        repeat(8) {
            val code = buildString {
                repeat(6) { append(("ABCDEFGHJKLMNPQRSTUVWXYZ23456789")[random.nextInt(32)]) }
            }
            if (!lobbies.containsKey(code)) return code
        }
        error("Unable to allocate a unique lobby code")
    }

    fun hasActiveLobby(fiaAccountId: String): Boolean =
        lobbies.values.any { it.ownerAccountId == fiaAccountId }

    companion object {
        const val MAX_LOBBIES_PER_FIA = 10
    }
}
