package com.olzhasstik.madplus.account

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

@Dao
interface SessionDao {
    @Insert
    suspend fun logSession(session: SessionEntity)

    @Query("SELECT * FROM Sessions WHERE logoutTime IS NULL ORDER BY loginTime DESC")
    suspend fun getActiveSessions(): List<SessionEntity>

    @Query("DELETE FROM Sessions WHERE loginTime < :cutoff")
    suspend fun clearOldSessions(cutoff: Long): Int

    @Query("UPDATE Sessions SET logoutTime = :timestamp WHERE sessionId = :sessionId AND logoutTime IS NULL")
    suspend fun logout(sessionId: String, timestamp: Long)

    @Query("SELECT * FROM Sessions WHERE sessionId = :sessionId LIMIT 1")
    suspend fun findSession(sessionId: String): SessionEntity?

    @Query("SELECT * FROM Sessions ORDER BY loginTime")
    suspend fun getAllSessions(): List<SessionEntity>

    @Query("DELETE FROM Sessions")
    suspend fun deleteAll()
}
