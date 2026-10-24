package com.olzhasstik.madplus.account

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class LobbyStatus { WAITING, ACTIVE, FINISHED, CANCELLED }
enum class LobbyParticipantRole { DRIVER, SAFETY_CAR }

@Entity(
    tableName = "Lobbies",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["createdByFiaId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["lobbyCode"], unique = true),
        Index(value = ["createdByFiaId", "status"]),
        Index(value = ["status", "updatedAt"]),
    ],
)
data class LobbyEntity(
    @PrimaryKey val lobbyId: String,
    val createdByFiaId: String,
    val lobbyCode: String,
    val trackName: String,
    val status: String,
    val maxDrivers: Int,
    val vehicleClass: String,
    val sessionType: String,
    val durationMinutes: Int?,
    val createdAt: Long,
    val updatedAt: Long,
    val startedAt: Long?,
    val endedAt: Long?,
)

@Entity(
    tableName = "LobbyParticipants",
    foreignKeys = [
        ForeignKey(
            entity = LobbyEntity::class,
            parentColumns = ["lobbyId"],
            childColumns = ["lobbyId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["lobbyId", "accountId"], unique = true),
        Index(value = ["accountId"]),
        Index(value = ["lobbyId", "isActive"]),
    ],
)
data class LobbyParticipantEntity(
    @PrimaryKey val participantId: String,
    val lobbyId: String,
    val accountId: String,
    val role: String,
    val joinedAt: Long,
    val hudSettingsJson: String,
    val isActive: Boolean,
)

@Entity(
    tableName = "AccountEvents",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["accountId", "timestamp"]), Index(value = ["timestamp"])],
)
data class AccountEventEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val eventType: String,
    val eventData: String,
    val timestamp: Long,
)
