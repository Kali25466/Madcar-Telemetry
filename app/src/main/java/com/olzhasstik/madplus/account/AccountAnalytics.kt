package com.olzhasstik.madplus.account

import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class AccountAnalytics(
    database: AccountDatabase,
    private val scope: CoroutineScope,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val dao = database.accountEventDao()

    fun log(accountId: String, eventType: String, data: Map<String, Any?> = emptyMap()) {
        scope.launch(Dispatchers.IO) {
            dao.insert(
                AccountEventEntity(
                    id = UUID.randomUUID().toString(),
                    accountId = accountId,
                    eventType = eventType,
                    eventData = JSONObject(data).toString(),
                    timestamp = clock(),
                )
            )
            dao.trimToLimit(MAX_EVENTS)
        }
    }

    suspend fun cleanup(retainDays: Long = 30): Int = withContext(Dispatchers.IO) {
        dao.deleteBefore(clock() - retainDays * DAY_MS)
    }

    suspend fun mostUsedAccount(): AccountUsage? = withContext(Dispatchers.IO) {
        dao.mostUsedAccount()
    }

    companion object {
        private const val MAX_EVENTS = 1_000
        private const val DAY_MS = 24L * 60L * 60L * 1_000L
    }
}
