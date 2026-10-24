package com.olzhasstik.madplus.account

import android.content.Context
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        AccountEntity::class,
        AccountRoleEntity::class,
        SessionEntity::class,
        SyncQueueEntity::class,
        AccountDeletionAuditEntity::class,
        AccountPreferenceEntity::class,
        LobbyEntity::class,
        LobbyParticipantEntity::class,
        AccountEventEntity::class,
    ],
    version = 6,
    exportSchema = true,
)
@TypeConverters(AccountConverters::class)
abstract class AccountDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun roleDao(): RoleDao
    abstract fun sessionDao(): SessionDao
    abstract fun syncQueueDao(): SyncQueueDao
    abstract fun accountAuditDao(): AccountAuditDao
    abstract fun accountPreferencesDao(): AccountPreferencesDao
    abstract fun lobbyDao(): LobbyDao
    abstract fun accountEventDao(): AccountEventDao

    companion object {
        @Volatile private var instance: AccountDatabase? = null

        fun get(context: Context): AccountDatabase =
            instance ?: synchronized(this) {
                instance ?: androidx.room.Room.databaseBuilder(
                    context.applicationContext,
                    AccountDatabase::class.java,
                    "madcar_accounts.db",
                    ).addCallback(object : RoomDatabase.Callback() {
                        override fun onCreate(database: androidx.sqlite.db.SupportSQLiteDatabase) {
                            AccountNumberSchema.install(database)
                        }
                    }).addMigrations(
                        MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6
                    )
                        .build().also { instance = it }
            }
    }
}
