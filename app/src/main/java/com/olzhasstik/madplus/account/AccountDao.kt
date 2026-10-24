package com.olzhasstik.madplus.account

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

@Dao
interface AccountDao {
    @Insert
    suspend fun insertAccount(account: AccountEntity)

    @Query(
        """
        UPDATE Accounts
        SET name = :name, ingameName = :ingameName, nationality = :nationality,
            lastActive = :lastActive, updatedAt = :updatedAt
        WHERE id = :accountId AND isActive = 1
        """,
    )
    suspend fun updateAccount(
        accountId: String,
        name: String,
        ingameName: String,
        nationality: String,
        lastActive: Long,
        updatedAt: Long,
    )

    @Insert
    suspend fun insertAccounts(accounts: List<AccountEntity>)

    @Query("SELECT * FROM Accounts WHERE name = :name COLLATE NOCASE LIMIT 1")
    suspend fun getByName(name: String): AccountEntity?

    @Query("SELECT * FROM Accounts WHERE isActive = 1 ORDER BY lastActive DESC, createdAt ASC")
    suspend fun getAllAccounts(): List<AccountEntity>

    @Query("SELECT COUNT(*) FROM Accounts WHERE deviceFingerprint = :fingerprint AND isActive = 1")
    suspend fun countAccountsForDevice(fingerprint: String): Int

    @Query("SELECT * FROM Accounts WHERE id = :accountId AND isActive = 1 LIMIT 1")
    suspend fun findAccount(accountId: String): AccountEntity?

    @Query("SELECT * FROM Accounts WHERE id = :accountId LIMIT 1")
    suspend fun getById(accountId: String): AccountEntity?

    @Query("SELECT * FROM Accounts WHERE deviceFingerprint = :fingerprint AND isActive = 1 ORDER BY lastActive DESC, createdAt ASC")
    suspend fun findAccountsForDevice(fingerprint: String): List<AccountEntity>

    @Query("UPDATE Accounts SET lastActive = :timestamp WHERE id = :accountId AND isActive = 1")
    suspend fun markActive(accountId: String, timestamp: Long)

    @Query("DELETE FROM Accounts")
    suspend fun deleteAll()

    @Query("SELECT * FROM Accounts WHERE id = :accountId LIMIT 1")
    suspend fun findIncludingInactive(accountId: String): AccountEntity?

    @Query(
        "SELECT COUNT(*) FROM Accounts WHERE deviceFingerprint = :fingerprint " +
            "AND number = :number AND isActive = 1",
    )
    suspend fun countActiveNumber(fingerprint: String, number: Int): Int

    @Query(
        """
        UPDATE Accounts
        SET isActive = 0, deletedAt = :deletedAt, updatedAt = :deletedAt
        WHERE id = :accountId AND isActive = 1
        """,
    )
    suspend fun softDelete(accountId: String, deletedAt: Long): Int
}
