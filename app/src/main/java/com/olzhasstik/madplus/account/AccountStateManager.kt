package com.olzhasstik.madplus.account

import android.content.Context
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray

data class CurrentAccount(
    val id: String,
    val name: String,
    val ingameName: String,
    val role: AccountRole,
    val nationality: String,
    val number: Int,
    val profilePicture: String? = null,
)

data class AccountSwitchRecord(
    val accountId: String,
    val timestamp: Long,
)

data class AccountPreferences(
    val accountId: String,
    val values: Map<String, String>,
)

fun interface AccountPreferencesProvider {
    suspend fun load(accountId: String): AccountPreferences
}

sealed class AccountStateEvent {
    data class Switched(val account: CurrentAccount, val timestamp: Long) : AccountStateEvent()
    data class Failed(val accountId: String, val error: Throwable) : AccountStateEvent()
    data object LoggedOut : AccountStateEvent()
}

interface AccountSwitchHooks {
    suspend fun beforeSwitch(from: CurrentAccount?, to: CurrentAccount)
    suspend fun afterSwitch(account: CurrentAccount)
    suspend fun onDeleted(accountId: String)
}

object NoOpAccountSwitchHooks : AccountSwitchHooks {
    override suspend fun beforeSwitch(from: CurrentAccount?, to: CurrentAccount) = Unit
    override suspend fun afterSwitch(account: CurrentAccount) = Unit
    override suspend fun onDeleted(accountId: String) = Unit
}

class AccountStateManager(
    context: Context,
    private val repository: AccountRepository = AccountRepository(
        AccountDatabase.get(context),
    ),
    private val deviceFingerprint: String = DeviceFingerprint(context).value(),
    private val hooks: AccountSwitchHooks = NoOpAccountSwitchHooks,
    private val clientId: String = "android",
    private val preferencesProvider: AccountPreferencesProvider? = null,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE,
    )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val switchMutex = Mutex()
    private val cache = ConcurrentHashMap<String, CurrentAccount>()
    private val preloadJobs = ConcurrentHashMap<String, Job>()
    private val preferencesCache = ConcurrentHashMap<String, ConcurrentHashMap<String, String>>()
    private val _current = MutableStateFlow<CurrentAccount?>(null)
    private val _events = MutableSharedFlow<AccountStateEvent>(extraBufferCapacity = 16)

    val currentAccount: StateFlow<CurrentAccount?> = _current.asStateFlow()
    val events: SharedFlow<AccountStateEvent> = _events.asSharedFlow()

    init {
        scope.launch {
            try {
                val accounts = repository.listAccounts(deviceFingerprint)
                mapToCache(accounts)
                val lastId = preferences.getString(LAST_ACTIVE_KEY, null)
                val account = lastId?.let { cache[it] } ?: accounts.firstOrNull()?.toCurrent()
                if (account != null) {
                    switchAccount(account.id)
                    preload(accounts, account.id)
                }
            } catch (error: Throwable) {
                _events.tryEmit(AccountStateEvent.Failed("", error))
            }
        }
    }

    suspend fun switchAccount(accountId: String): Result<CurrentAccount> =
        switchMutex.withLock {
            runCatching {
                val next = cache[accountId] ?: withContext(Dispatchers.IO) {
                    repository.listAccounts(deviceFingerprint)
                        .firstOrNull { it.id == accountId }
                        ?.toCurrent()
                        ?: error("Account is not owned by this device")
                }
                val previous = _current.value
                if (previous?.id == next.id) return@runCatching next
                hooks.beforeSwitch(previous, next)
                repository.openSession(next.id, clientId)
                cache[accountId] = next
                _current.value = next
                val timestamp = clock()
                preferences.edit()
                    .putString(LAST_ACTIVE_KEY, next.id)
                    .putString(HISTORY_KEY, encodeHistory(next.id, timestamp))
                    .apply()
                hooks.afterSwitch(next)
                _events.emit(AccountStateEvent.Switched(next, timestamp))
                loadPreferences(next)
                scope.launch {
                    runCatching { repository.listAccounts(deviceFingerprint) }
                        .onSuccess { preload(it, next.id) }
                }
                next
            }.onFailure {
                _events.tryEmit(AccountStateEvent.Failed(accountId, it))
            }
        }

    suspend fun autoLogin(): Result<CurrentAccount?> = withContext(Dispatchers.IO) {
        val id = preferences.getString(LAST_ACTIVE_KEY, null)
        if (id == null) return@withContext Result.success(null)
        switchAccount(id)
    }

    suspend fun accountCreated(account: Account): Result<CurrentAccount> {
        cache[account.id] = account.toCurrent()
        return switchAccount(account.id)
    }

    suspend fun preferencesFor(accountId: String): Result<AccountPreferences?> =
        runCatching {
            val account = cache[accountId] ?: error("Account is not loaded")
            val values = preferencesCache[accountId]
                ?: loadPreferences(account).also { }
            AccountPreferences(accountId, values.toMap())
        }

    fun setPreference(accountId: String, key: String, value: String): Result<Unit> =
        runCatching {
            require(cache.containsKey(accountId)) { "Account is not loaded" }
            AccountPreferenceValidation.validate(key, value)
            val values = preferencesCache.computeIfAbsent(accountId) {
                ConcurrentHashMap(AccountPreferenceDefaults.forRole(
                    cache[accountId]?.role ?: AccountRole.DRIVER
                ))
            }
            values[key] = value
            scope.launch {
                repository.setAccountPreference(accountId, key, value, clock())
            }
            Unit
        }

    suspend fun deleteAccount(accountId: String): Result<Unit> = switchMutex.withLock {
        runCatching {
            val wasCurrent = _current.value?.id == accountId
            repository.deleteAccount(
                repository.getAccountEntity(accountId)
                    ?: error("Account does not exist"),
            )
            cache.remove(accountId)
            preferencesCache.remove(accountId)
            if (wasCurrent) {
                hooks.onDeleted(accountId)
                _current.value = null
                preferences.edit().remove(LAST_ACTIVE_KEY).apply()
                _events.emit(AccountStateEvent.LoggedOut)
            }
        }
    }

    fun recentSwitches(): List<AccountSwitchRecord> =
        decodeHistory(preferences.getString(HISTORY_KEY, null))

    fun preloadCandidates(accounts: List<Account>) {
        preload(accounts, _current.value?.id)
    }

    fun close() {
        scope.coroutineContext.cancel()
    }

    private fun preload(accounts: List<Account>, currentId: String?) {
        accounts.asSequence()
            .filter { it.id != currentId }
            .take(2)
            .forEach { account ->
                if (cache.containsKey(account.id)) return@forEach
                preloadJobs[account.id] = scope.launch {
                    cache[account.id] = account.toCurrent()
                }
            }
    }

    private suspend fun loadPreferences(account: CurrentAccount): ConcurrentHashMap<String, String> {
        preferencesCache[account.id]?.let { return it }
        val stored = runCatching {
            repository.getAccountPreferences(account.id)
        }.getOrElse {
            emptyMap()
        }
        val providerValues = if (stored.isEmpty()) {
            preferencesProvider?.load(account.id)?.values.orEmpty()
        } else {
            emptyMap()
        }
        return ConcurrentHashMap(
            AccountPreferenceDefaults.forRole(account.role) + providerValues + stored
        ).also { preferencesCache[account.id] = it }
    }

    private fun mapToCache(accounts: List<Account>) {
        accounts.take(MAX_CACHE_SIZE).forEach { cache[it.id] = it.toCurrent() }
    }

    private fun encodeHistory(accountId: String, timestamp: Long): String {
        val records = recentSwitches().toMutableList()
        records.add(0, AccountSwitchRecord(accountId, timestamp))
        return JSONArray().apply {
            records.distinctBy { it.accountId to it.timestamp }
                .take(MAX_HISTORY)
                .forEach {
                    put(org.json.JSONObject().put("accountId", it.accountId).put("timestamp", it.timestamp))
                }
        }.toString()
    }

    private fun decodeHistory(value: String?): List<AccountSwitchRecord> {
        if (value.isNullOrBlank()) return emptyList()
        return runCatching {
            val json = JSONArray(value)
            List(json.length()) { index ->
                val item = json.getJSONObject(index)
                AccountSwitchRecord(item.getString("accountId"), item.getLong("timestamp"))
            }
        }.getOrElse { emptyList() }
    }

    private fun Account.toCurrent() = CurrentAccount(
        id = id,
        name = name,
        ingameName = ingameName,
        role = roles.firstOrNull { it == AccountRole.BOTH }
            ?: roles.firstOrNull { it == AccountRole.FIA }
            ?: roles.firstOrNull { it == AccountRole.DRIVER }
            ?: AccountRole.DRIVER,
        nationality = nationality,
        number = number,
    )

    companion object {
        private const val PREFS_NAME = "madcar_account_state"
        private const val LAST_ACTIVE_KEY = "last_active_account"
        private const val HISTORY_KEY = "switch_history"
        private const val MAX_HISTORY = 10
        private const val MAX_CACHE_SIZE = 3
    }
}
