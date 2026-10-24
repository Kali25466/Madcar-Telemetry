package com.olzhasstik.madplus.account

import androidx.sqlite.db.SupportSQLiteDatabase

object AccountNumberSchema {
    fun install(database: SupportSQLiteDatabase) {
        database.execSQL(
            """
            CREATE TRIGGER IF NOT EXISTS enforce_active_account_number_insert
            BEFORE INSERT ON Accounts
            WHEN NEW.isActive = 1 AND EXISTS (
                SELECT 1 FROM Accounts
                WHERE deviceFingerprint = NEW.deviceFingerprint
                  AND number = NEW.number
                  AND isActive = 1
            )
            BEGIN
                SELECT RAISE(ABORT, 'driver number already assigned on device');
            END
            """.trimIndent()
        )
        database.execSQL(
            """
            CREATE TRIGGER IF NOT EXISTS enforce_active_account_number_update
            BEFORE UPDATE OF deviceFingerprint, number, isActive ON Accounts
            WHEN NEW.isActive = 1 AND EXISTS (
                SELECT 1 FROM Accounts
                WHERE deviceFingerprint = NEW.deviceFingerprint
                  AND number = NEW.number
                  AND isActive = 1
                  AND id != OLD.id
            )
            BEGIN
                SELECT RAISE(ABORT, 'driver number already assigned on device');
            END
            """.trimIndent()
        )
        database.execSQL("ANALYZE Accounts")
    }
}
