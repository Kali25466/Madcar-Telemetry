package com.olzhasstik.madplus.account

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

@Dao
interface AccountAuditDao {
    @Insert
    suspend fun insertDeletion(record: AccountDeletionAuditEntity)

    @Query(
        "SELECT * FROM AccountDeletionAudit WHERE deviceFingerprint = :fingerprint " +
            "ORDER BY deletedAt DESC",
    )
    suspend fun getDeletedNumbers(fingerprint: String): List<AccountDeletionAuditEntity>
}
