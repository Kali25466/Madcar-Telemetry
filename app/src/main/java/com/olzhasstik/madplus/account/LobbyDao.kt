package com.olzhasstik.madplus.account

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface LobbyDao {
    @Insert
    suspend fun insertLobby(lobby: LobbyEntity)

    @Insert
    suspend fun insertParticipant(participant: LobbyParticipantEntity)

    @Query("SELECT * FROM Lobbies WHERE lobbyCode = :code LIMIT 1")
    suspend fun findByCode(code: String): LobbyEntity?

    @Query("SELECT * FROM Lobbies WHERE lobbyId = :lobbyId LIMIT 1")
    suspend fun findById(lobbyId: String): LobbyEntity?

    @Query("SELECT * FROM LobbyParticipants WHERE lobbyId = :lobbyId AND isActive = 1 ORDER BY joinedAt")
    suspend fun activeParticipants(lobbyId: String): List<LobbyParticipantEntity>

    @Query("SELECT COUNT(*) FROM LobbyParticipants WHERE lobbyId = :lobbyId AND isActive = 1")
    suspend fun activeParticipantCount(lobbyId: String): Int

    @Query("SELECT COUNT(*) FROM LobbyParticipants WHERE lobbyId = :lobbyId AND accountId = :accountId AND isActive = 1")
    suspend fun activeMembershipCount(lobbyId: String, accountId: String): Int

    @Query("UPDATE Lobbies SET status = :status, updatedAt = :updatedAt, startedAt = :startedAt, endedAt = :endedAt WHERE lobbyId = :lobbyId")
    suspend fun updateStatus(lobbyId: String, status: String, updatedAt: Long, startedAt: Long?, endedAt: Long?)

    @Query("UPDATE Lobbies SET updatedAt = :updatedAt WHERE lobbyId = :lobbyId")
    suspend fun touch(lobbyId: String, updatedAt: Long)

    @Query("UPDATE LobbyParticipants SET isActive = 0 WHERE lobbyId = :lobbyId AND accountId = :accountId")
    suspend fun leave(lobbyId: String, accountId: String)

    @Query("DELETE FROM Lobbies WHERE status = :status AND updatedAt < :cutoff")
    suspend fun deleteStale(status: String, cutoff: Long): Int
}
