package com.olzhasstik.madplus.account

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface AccountPreferencesDao {
    @Query("SELECT * FROM AccountPreferences WHERE accountId = :accountId")
    suspend fun getForAccount(accountId: String): List<AccountPreferenceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(preference: AccountPreferenceEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(preferences: List<AccountPreferenceEntity>)

    @Query("DELETE FROM AccountPreferences WHERE accountId = :accountId")
    suspend fun deleteForAccount(accountId: String)
}
