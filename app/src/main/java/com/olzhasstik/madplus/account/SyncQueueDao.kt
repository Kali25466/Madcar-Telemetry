package com.olzhasstik.madplus.account

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

@Dao
interface SyncQueueDao {
    @Insert
    suspend fun enqueue(operation: SyncQueueEntity)

    @Insert
    suspend fun enqueueAll(operations: List<SyncQueueEntity>)

    @Query("SELECT * FROM SyncQueue ORDER BY createdAt ASC LIMIT :limit")
    suspend fun next(limit: Int): List<SyncQueueEntity>

    @Query("UPDATE SyncQueue SET attempts = attempts + 1, lastError = :error WHERE operationId = :operationId")
    suspend fun recordFailure(operationId: String, error: String)

    @Query("DELETE FROM SyncQueue WHERE operationId = :operationId")
    suspend fun remove(operationId: String)

    @Query("DELETE FROM SyncQueue")
    suspend fun deleteAll()
}
