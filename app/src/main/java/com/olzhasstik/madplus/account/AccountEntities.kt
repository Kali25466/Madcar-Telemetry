package com.olzhasstik.madplus.account

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.ForeignKey

@Entity(
    tableName = "Accounts",
    indices = [
        Index(value = ["deviceFingerprint"]),
        Index(value = ["deviceFingerprint", "number"]),
        Index(value = ["lastActive"])
    ]
)
data class AccountEntity(
    @PrimaryKey val id: String,
    val name: String,
    val ingameName: String,
    val nationality: String,
    val number: Int,
    val createdAt: Long,
    val lastActive: Long,
    val updatedAt: Long,
    
    val deviceFingerprint: String,
    val isActive: Boolean = true,
    val deletedAt: Long? = null,
)

@Entity(
    tableName = "AccountDeletionAudit",
    indices = [
        Index(value = ["deviceFingerprint", "number"]),
        Index(value = ["deletedAt"]),
    ],
)
data class AccountDeletionAuditEntity(
    @PrimaryKey val auditId: String,
    val accountId: String,
    val deviceFingerprint: String,
    val number: Int,
    val deletedAt: Long,
)

@Entity(
    tableName = "AccountPreferences",
    primaryKeys = ["accountId", "preferenceKey"],
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["accountId"]), Index(value = ["lastModified"])],
)
data class AccountPreferenceEntity(
    val accountId: String,
    val preferenceKey: String,
    val preferenceValue: String,
    val lastModified: Long,
)

@Entity(
    tableName = "AccountRoles",
    primaryKeys = ["accountId", "role"],
    indices = [Index(value = ["role"])]
)
data class AccountRoleEntity(
    val accountId: String,
    val role: String,
    val createdAt: Long,
)

@Entity(
    tableName = "Sessions",
    indices = [
        Index(value = ["accountId"]),
        Index(value = ["clientId"]),
        Index(value = ["loginTime"])
    ]
)
data class SessionEntity(
    @PrimaryKey val sessionId: String,
    val accountId: String,
    val loginTime: Long,
    val logoutTime: Long?,
    val clientId: String,
)

@Entity(
    tableName = "SyncQueue",
    indices = [Index(value = ["createdAt"]), Index(value = ["accountId"])],
)
data class SyncQueueEntity(
    @PrimaryKey val operationId: String,
    val accountId: String,
    val operation: String,
    val payload: String,
    val createdAt: Long,
    val attempts: Int,
    val lastError: String?,
)
