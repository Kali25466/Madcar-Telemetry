package com.olzhasstik.madplus.account

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

@Dao
interface AccountEventDao {
    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun insert(event: AccountEventEntity)

    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun insertAll(events: List<AccountEventEntity>)

    @Query("DELETE FROM AccountEvents WHERE timestamp < :cutoff")
    suspend fun deleteBefore(cutoff: Long): Int

    @Query("DELETE FROM AccountEvents WHERE id NOT IN (SELECT id FROM AccountEvents ORDER BY timestamp DESC LIMIT :limit)")
    suspend fun trimToLimit(limit: Int): Int

    @Query("SELECT accountId, COUNT(*) AS eventCount FROM AccountEvents GROUP BY accountId ORDER BY eventCount DESC LIMIT 1")
    suspend fun mostUsedAccount(): AccountUsage?
}

data class AccountUsage(val accountId: String, val eventCount: Int)
