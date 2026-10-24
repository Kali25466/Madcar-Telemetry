package com.olzhasstik.madplus.account

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL("ALTER TABLE Accounts ADD COLUMN deviceFingerprint TEXT NOT NULL DEFAULT ''")
        database.execSQL(
            "CREATE INDEX IF NOT EXISTS index_Accounts_deviceFingerprint " +
                "ON Accounts(deviceFingerprint)"
        )
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL("ALTER TABLE Accounts ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0")
        database.execSQL("UPDATE Accounts SET updatedAt = createdAt")
        database.execSQL(
            """
            CREATE TABLE IF NOT EXISTS SyncQueue (
                operationId TEXT NOT NULL PRIMARY KEY,
                accountId TEXT NOT NULL,
                operation TEXT NOT NULL,
                payload TEXT NOT NULL,
                createdAt INTEGER NOT NULL,
                attempts INTEGER NOT NULL,
                lastError TEXT
            )
            """.trimIndent()
        )
        database.execSQL("CREATE INDEX IF NOT EXISTS index_SyncQueue_createdAt ON SyncQueue(createdAt)")
        database.execSQL("CREATE INDEX IF NOT EXISTS index_SyncQueue_accountId ON SyncQueue(accountId)")
    }
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL("ALTER TABLE Accounts ADD COLUMN isActive INTEGER NOT NULL DEFAULT 1")
        database.execSQL("ALTER TABLE Accounts ADD COLUMN deletedAt INTEGER")
        database.execSQL(
            "CREATE INDEX IF NOT EXISTS index_Accounts_deviceFingerprint_number " +
                "ON Accounts(deviceFingerprint, number)"
        )
        database.execSQL(
            """
            CREATE TABLE IF NOT EXISTS AccountDeletionAudit (
                auditId TEXT NOT NULL PRIMARY KEY,
                accountId TEXT NOT NULL,
                deviceFingerprint TEXT NOT NULL,
                number INTEGER NOT NULL,
                deletedAt INTEGER NOT NULL
            )
            """.trimIndent()
        )
        database.execSQL(
            "CREATE INDEX IF NOT EXISTS index_AccountDeletionAudit_deviceFingerprint_number " +
                "ON AccountDeletionAudit(deviceFingerprint, number)"
        )
        database.execSQL(
            "CREATE INDEX IF NOT EXISTS index_AccountDeletionAudit_deletedAt " +
                "ON AccountDeletionAudit(deletedAt)"
        )
        AccountNumberSchema.install(database)
    }
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL(
            """
            CREATE TABLE IF NOT EXISTS AccountPreferences (
                accountId TEXT NOT NULL,
                preferenceKey TEXT NOT NULL,
                preferenceValue TEXT NOT NULL,
                lastModified INTEGER NOT NULL,
                PRIMARY KEY(accountId, preferenceKey),
                FOREIGN KEY(accountId) REFERENCES Accounts(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        database.execSQL(
            "CREATE INDEX IF NOT EXISTS index_AccountPreferences_accountId " +
                "ON AccountPreferences(accountId)"
        )
        database.execSQL(
            "CREATE INDEX IF NOT EXISTS index_AccountPreferences_lastModified " +
                "ON AccountPreferences(lastModified)"
        )
    }
}

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL(
            """
            CREATE TABLE IF NOT EXISTS Lobbies (
                lobbyId TEXT NOT NULL PRIMARY KEY,
                createdByFiaId TEXT NOT NULL,
                lobbyCode TEXT NOT NULL,
                trackName TEXT NOT NULL,
                status TEXT NOT NULL,
                maxDrivers INTEGER NOT NULL,
                vehicleClass TEXT NOT NULL,
                sessionType TEXT NOT NULL,
                durationMinutes INTEGER,
                createdAt INTEGER NOT NULL,
                updatedAt INTEGER NOT NULL,
                startedAt INTEGER,
                endedAt INTEGER,
                FOREIGN KEY(createdByFiaId) REFERENCES Accounts(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_Lobbies_lobbyCode ON Lobbies(lobbyCode)")
        database.execSQL("CREATE INDEX IF NOT EXISTS index_Lobbies_createdByFiaId_status ON Lobbies(createdByFiaId, status)")
        database.execSQL("CREATE INDEX IF NOT EXISTS index_Lobbies_status_updatedAt ON Lobbies(status, updatedAt)")
        database.execSQL(
            """
            CREATE TABLE IF NOT EXISTS LobbyParticipants (
                participantId TEXT NOT NULL PRIMARY KEY,
                lobbyId TEXT NOT NULL,
                accountId TEXT NOT NULL,
                role TEXT NOT NULL,
                joinedAt INTEGER NOT NULL,
                hudSettingsJson TEXT NOT NULL,
                isActive INTEGER NOT NULL,
                FOREIGN KEY(lobbyId) REFERENCES Lobbies(lobbyId) ON DELETE CASCADE,
                FOREIGN KEY(accountId) REFERENCES Accounts(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_LobbyParticipants_lobbyId_accountId ON LobbyParticipants(lobbyId, accountId)")
        database.execSQL("CREATE INDEX IF NOT EXISTS index_LobbyParticipants_lobbyId_isActive ON LobbyParticipants(lobbyId, isActive)")
        database.execSQL(
            """
            CREATE TABLE IF NOT EXISTS AccountEvents (
                id TEXT NOT NULL PRIMARY KEY,
                accountId TEXT NOT NULL,
                eventType TEXT NOT NULL,
                eventData TEXT NOT NULL,
                timestamp INTEGER NOT NULL,
                FOREIGN KEY(accountId) REFERENCES Accounts(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        database.execSQL("CREATE INDEX IF NOT EXISTS index_AccountEvents_accountId_timestamp ON AccountEvents(accountId, timestamp)")
        database.execSQL("CREATE INDEX IF NOT EXISTS index_AccountEvents_timestamp ON AccountEvents(timestamp)")
    }
}
