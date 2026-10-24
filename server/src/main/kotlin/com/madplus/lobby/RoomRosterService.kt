package com.madplus.lobby

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

















class RoomRosterService(
    private val hashSalt: String = System.getenv("MADPLUS_ROSTER_SALT")
        ?: System.getenv("MADPLUS_TOKEN_SECRET")
        ?: "madplus-roster",
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val now: () -> Long = System::currentTimeMillis,
) {
    data class RosterEntry(
        val actorNr: Int,
        val nick: String,
        
        val playerKey: String? = null,
        val carId: Int? = null,
        val controlMethod: String? = null,
    )

    data class RosterSubmission(
        val roomCode: String? = null,
        val entries: List<SubmittedEntry> = emptyList(),
    )

    data class SubmittedEntry(
        val actorNr: Int? = null,
        val nick: String? = null,
        
        val playerId: String? = null,
        val carId: Int? = null,
        val controlMethod: String? = null,
    )

    data class RosterResponse(
        val roomCode: String,
        val entries: List<RosterEntry>,
        val updatedAt: Long,
    )

    private class Room {
        val mutex = Mutex()
        val entries = LinkedHashMap<Int, RosterEntry>()
        var updatedAt = 0L
    }

    private val rooms = ConcurrentHashMap<String, Room>()

    suspend fun submit(accountId: String, submission: RosterSubmission): RosterResponse {
        val code = normalizeCode(submission.roomCode)
        val incoming = submission.entries
            .asSequence()
            .mapNotNull { it.toEntry() }
            .take(MAX_ENTRIES)
            .toList()
        require(incoming.isNotEmpty()) { "At least one roster entry is required" }

        val room = rooms.getOrPut(code) { Room() }
        return room.mutex.withLock {
            expireStale()
            
            
            
            incoming.forEach { entry ->
                val existing = room.entries[entry.actorNr]
                room.entries[entry.actorNr] = existing?.copy(
                    carId = entry.carId ?: existing.carId,
                    controlMethod = entry.controlMethod ?: existing.controlMethod,
                ) ?: entry
            }
            room.updatedAt = now()
            RosterResponse(code, room.entries.values.toList(), room.updatedAt)
        }
    }

    suspend fun fetch(roomCode: String?): RosterResponse {
        val code = normalizeCode(roomCode)
        val room = rooms[code] ?: return RosterResponse(code, emptyList(), 0L)
        return room.mutex.withLock {
            expireStale()
            RosterResponse(code, room.entries.values.toList(), room.updatedAt)
        }
    }

    



    suspend fun reset(roomCode: String?) {
        val code = normalizeCode(roomCode)
        rooms.remove(code)
    }

    private fun SubmittedEntry.toEntry(): RosterEntry? {
        val actor = actorNr?.takeIf { it in 1..255 } ?: return null
        val cleanNick = nick?.trim()?.takeIf { it.isNotEmpty() && it.length <= 32 } ?: return null
        return RosterEntry(
            actorNr = actor,
            nick = cleanNick,
            playerKey = playerId?.trim()?.takeIf { it.isNotEmpty() }?.let { hash(it) },
            carId = carId?.takeIf { it in 1..65535 },
            controlMethod = controlMethod?.trim()?.takeIf { it.isNotEmpty() && it.length <= 8 },
        )
    }

    private fun hash(playerId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$hashSalt:$playerId".toByteArray(Charsets.UTF_8))
        return digest.take(16).joinToString("") { "%02x".format(it) }
    }

    private fun expireStale() {
        val cutoff = now() - ttlMs
        rooms.entries.removeIf { it.value.updatedAt in 1 until cutoff }
    }

    private fun normalizeCode(raw: String?): String {
        
        
        
        
        val code = raw?.trim().orEmpty()
        require(code.isNotEmpty() && code.length <= 64 && code.none { it.isISOControl() }) {
            "Invalid room code"
        }
        return code
    }

    companion object {
        
        const val DEFAULT_TTL_MS = 3 * 60 * 60 * 1000L
        const val MAX_ENTRIES = 64
    }
}
