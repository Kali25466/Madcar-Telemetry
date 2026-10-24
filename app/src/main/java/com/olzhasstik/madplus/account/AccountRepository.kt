package com.olzhasstik.madplus.account

import androidx.room.withTransaction
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class AccountRepository(
    private val database: AccountDatabase,
    private val cipher: AccountCipher = AccountCipher(),
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val dao = database.accountDao()
    private val roleDao = database.roleDao()
    private val sessionDao = database.sessionDao()
    private val syncQueueDao = database.syncQueueDao()
    private val auditDao = database.accountAuditDao()
    private val accountPreferencesDao = database.accountPreferencesDao()
    private val creationMutex = Mutex()
    private val accountCache = ConcurrentHashMap<String, Account>()

    suspend fun createAccount(
        request: CreateAccountRequest,
        deviceFingerprint: String,
    ): Account = creationMutex.withLock {
        AccountValidation.validate(request)
        require(deviceFingerprint.isNotBlank()) { "Device fingerprint is required" }
        database.withTransaction {
            val existing = dao.findAccountsForDevice(deviceFingerprint)
            require(existing.size < 2) { "A device may own at most two accounts" }
            require(dao.countActiveNumber(deviceFingerprint, request.number) == 0) {
                "Driver number #${request.number} is already assigned on this device"
            }
            val existingRoles = existing.flatMap { roleDao.getRoleByAccountId(it.id) }
                .map { AccountRole.fromValue(it.role) }
            require(existingRoles.none { conflicts(it, request.role) }) {
                "The device already has an account with this role"
            }
            val accountId = UUID.randomUUID().toString()
            val now = clock()
            dao.insertAccount(
                AccountEntity(
                    id = accountId,
                    name = request.name.trim(),
                    ingameName = request.ingameName.trim(),
                    nationality = cipher.hash(request.nationality.trim().uppercase()),
                    number = request.number,
                    createdAt = now,
                    lastActive = now,
                    updatedAt = now,
                    deviceFingerprint = deviceFingerprint,
                )
            )
            roleDao.insertRole(AccountRoleEntity(accountId, request.role.value, now))
            enqueue(
                accountId,
                "CREATE",
                AccountPayloadJson.encode(
                    AccountSyncPayload(
                        accountId,
                        request.name.trim(),
                        request.ingameName.trim(),
                        cipher.hash(request.nationality.trim().uppercase()),
                        request.number,
                        now,
                        request.role.value,
                    )
                ),
                now,
            )
            accountFor(accountId)!!
        }
    }

    suspend fun listAccounts(deviceFingerprint: String): List<Account> {
        val entities = dao.findAccountsForDevice(deviceFingerprint)
        val roles = roleDao.getRoleByAccountId(entities.firstOrNull()?.id ?: "")
        val allRoles = if (entities.size > 1) {
            entities.flatMap { roleDao.getRoleByAccountId(it.id) }.groupBy { it.accountId }
        } else {
            mapOf(entities.firstOrNull()?.id.orEmpty() to roles)
        }
        return entities.map { entity ->
            accountFrom(entity, allRoles[entity.id].orEmpty())
        }.also { accounts -> accounts.forEach { accountCache[it.id] = it } }
    }

    suspend fun login(accountId: String, deviceFingerprint: String, clientId: String): LoginSession {
        val account = listAccounts(deviceFingerprint).firstOrNull { it.id == accountId }
            ?: error("Account is not owned by this device")
        val now = clock()
        val session = SessionEntity(UUID.randomUUID().toString(), accountId, now, null, clientId)
        database.withTransaction {
            dao.markActive(accountId, now)
            sessionDao.logSession(session)
        }
        return LoginSession(session.sessionId, account.copy(lastActive = now), now, clientId)
    }

    suspend fun openSession(accountId: String, clientId: String): LoginSession {
        val account = accountCache[accountId] ?: accountFor(accountId)
            ?: error("Account is not owned by this device")
        val now = clock()
        val session = SessionEntity(UUID.randomUUID().toString(), accountId, now, null, clientId)
        database.withTransaction {
            dao.markActive(accountId, now)
            sessionDao.logSession(session)
        }
        return LoginSession(session.sessionId, account.copy(lastActive = now), now, clientId)
    }

    suspend fun logout(sessionId: String) {
        sessionDao.logout(sessionId, clock())
    }

    suspend fun hasRole(accountId: String, role: AccountRole): Boolean =
        roleDao.getRoleByAccountId(accountId).any {
            it.role == role.value || it.role == AccountRole.BOTH.value
        }

    suspend fun requireFiaRole(accountId: String) {
        if (!hasRole(accountId, AccountRole.FIA)) {
            throw PermissionException("FIA role is required")
        }
    }

    suspend fun requireDriverRole(accountId: String) {
        if (!hasRole(accountId, AccountRole.DRIVER)) {
            throw PermissionException("DRIVER role is required")
        }
    }

    suspend fun clearStaleSessions(now: Long = clock()): Int =
        sessionDao.clearOldSessions(now - STALE_SESSION_MS)

    suspend fun updateAccount(account: AccountEntity) {
        val now = clock()
        val updated = account.copy(updatedAt = now)
        database.withTransaction {
            dao.updateAccount(
                accountId = updated.id,
                name = updated.name,
                ingameName = updated.ingameName,
                nationality = updated.nationality,
                lastActive = updated.lastActive,
                updatedAt = now,
            )
            enqueue(
                updated.id,
                "UPDATE",
                AccountPayloadJson.encode(
                    AccountSyncPayload(
                        updated.id,
                        updated.name,
                        updated.ingameName,
                        updated.nationality,
                        updated.number,
                        now,
                        roleDao.getRoleByAccountId(updated.id).firstOrNull()?.role
                            ?: AccountRole.DRIVER.value,
                    )
                ),
                now,
            )
        }
        accountCache.remove(account.id)
    }

    suspend fun deleteAccount(account: AccountEntity) {
        require(account.isActive) { "Account is already inactive" }
        val deletedAt = clock()
        database.withTransaction {
            check(dao.softDelete(account.id, deletedAt) == 1) { "Account is already inactive" }
            sessionDao.getActiveSessions()
                .filter { it.accountId == account.id }
                .forEach { sessionDao.logout(it.sessionId, deletedAt) }
            auditDao.insertDeletion(
                AccountDeletionAuditEntity(
                    auditId = UUID.randomUUID().toString(),
                    accountId = account.id,
                    deviceFingerprint = account.deviceFingerprint,
                    number = account.number,
                    deletedAt = deletedAt,
                )
            )
            accountPreferencesDao.deleteForAccount(account.id)
            enqueue(account.id, "DELETE", account.id, deletedAt)
        }
        accountCache.remove(account.id)
    }

    suspend fun queuedSyncOperations(limit: Int = 50): List<SyncQueueEntity> = syncQueueDao.next(limit)

    suspend fun markSyncFailed(operationId: String, error: String) {
        syncQueueDao.recordFailure(operationId, error.take(500))
    }

    suspend fun markSyncComplete(operationId: String) {
        syncQueueDao.remove(operationId)
    }

    suspend fun applyRemoteAccount(payload: AccountSyncPayload, deviceFingerprint: String): Boolean =
        database.withTransaction {
            val local = dao.findAccount(payload.id)
            if (local != null && local.updatedAt > payload.updatedAt) return@withTransaction false
            val now = clock()
            val entity = AccountEntity(
                id = payload.id,
                name = payload.name,
                ingameName = payload.ingameName,
                nationality = payload.nationalityHash,
                number = payload.number,
                createdAt = local?.createdAt ?: payload.updatedAt,
                lastActive = local?.lastActive ?: payload.updatedAt,
                updatedAt = payload.updatedAt,
                deviceFingerprint = deviceFingerprint,
            )
            if (local == null) dao.insertAccount(entity) else dao.updateAccount(
                accountId = entity.id,
                name = entity.name,
                ingameName = entity.ingameName,
                nationality = entity.nationality,
                lastActive = entity.lastActive,
                updatedAt = entity.updatedAt,
            )
            roleDao.deleteRoles(payload.id)
            roleDao.insertRole(AccountRoleEntity(payload.id, payload.role, now))
            accountCache[payload.id] = accountFrom(entity, roleDao.getRoleByAccountId(payload.id))
            true
        }

    suspend fun applyRemoteAccounts(
        payloads: List<AccountSyncPayload>,
        deviceFingerprint: String,
    ): Int = database.withTransaction {
        payloads.count { payload ->
            val local = dao.findAccount(payload.id)
            if (local != null && local.updatedAt > payload.updatedAt) {
                false
            } else {
                val now = clock()
                val entity = AccountEntity(
                    id = payload.id,
                    name = payload.name,
                    ingameName = payload.ingameName,
                    nationality = payload.nationalityHash,
                    number = payload.number,
                    createdAt = local?.createdAt ?: payload.updatedAt,
                    lastActive = local?.lastActive ?: payload.updatedAt,
                    updatedAt = payload.updatedAt,
                    deviceFingerprint = deviceFingerprint,
                )
                if (local == null) dao.insertAccount(entity) else dao.updateAccount(
                    accountId = entity.id,
                    name = entity.name,
                    ingameName = entity.ingameName,
                    nationality = entity.nationality,
                    lastActive = entity.lastActive,
                    updatedAt = entity.updatedAt,
                )
                roleDao.deleteRoles(payload.id)
                roleDao.insertRole(AccountRoleEntity(payload.id, payload.role, now))
                accountCache[payload.id] = accountFrom(entity, roleDao.getRoleByAccountId(payload.id))
                true
            }
        }
    }

    


    fun switchCached(accountId: String): Account =
        accountCache[accountId] ?: error("Account is not loaded")

    suspend fun getAccountEntity(accountId: String): AccountEntity? =
        dao.findIncludingInactive(accountId)

    suspend fun deletedNumberAudit(deviceFingerprint: String): List<AccountDeletionAuditEntity> =
        auditDao.getDeletedNumbers(deviceFingerprint)

    suspend fun getAccountPreferences(accountId: String): Map<String, String> =
        accountPreferencesDao.getForAccount(accountId)
            .associate { it.preferenceKey to it.preferenceValue }

    suspend fun setAccountPreference(
        accountId: String,
        key: String,
        value: String,
        modifiedAt: Long = clock(),
    ) {
        accountPreferencesDao.upsert(
            AccountPreferenceEntity(accountId, key, value, modifiedAt)
        )
    }

    private suspend fun accountFor(accountId: String): Account? {
        val entity = dao.findAccount(accountId) ?: return null
        val roles = roleDao.getRoleByAccountId(accountId)
        return accountFrom(entity, roles).also { accountCache[accountId] = it }
    }

    private fun accountFrom(entity: AccountEntity, roles: List<AccountRoleEntity>) = Account(
        id = entity.id,
        name = entity.name,
        ingameName = entity.ingameName,
        nationality = entity.nationality,
        number = entity.number,
        createdAt = entity.createdAt,
        lastActive = entity.lastActive,
        roles = roles.map { AccountRole.fromValue(it.role) }.toSet(),
    )

    private fun conflicts(existing: AccountRole, requested: AccountRole): Boolean =
        existing == AccountRole.BOTH ||
            requested == AccountRole.BOTH ||
            existing == requested

    private suspend fun enqueue(accountId: String, operation: String, payload: String, now: Long) {
        syncQueueDao.enqueue(
            SyncQueueEntity(
                operationId = UUID.randomUUID().toString(),
                accountId = accountId,
                operation = operation,
                payload = payload,
                createdAt = now,
                attempts = 0,
                lastError = null,
            )
        )
    }

    companion object {
        private const val STALE_SESSION_MS = 7L * 24L * 60L * 60L * 1000L
    }
}
