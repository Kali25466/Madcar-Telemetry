package com.olzhasstik.madplus.account

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query

@Dao
interface RoleDao {
    @Insert
    suspend fun insertRole(role: AccountRoleEntity)

    @Insert
    suspend fun insertRoles(roles: List<AccountRoleEntity>)

    @Query("SELECT * FROM AccountRoles WHERE accountId = :accountId")
    suspend fun getRoleByAccountId(accountId: String): List<AccountRoleEntity>

    @Delete
    suspend fun deleteRole(role: AccountRoleEntity)

    @Query("DELETE FROM AccountRoles WHERE accountId = :accountId")
    suspend fun deleteRoles(accountId: String)

    @Query("SELECT * FROM AccountRoles ORDER BY accountId")
    suspend fun getAllRoles(): List<AccountRoleEntity>

    @Query("DELETE FROM AccountRoles")
    suspend fun deleteAll()
}
