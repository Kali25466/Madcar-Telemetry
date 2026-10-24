package com.olzhasstik.madplus.auth

import android.content.Context
import android.net.Uri
import android.util.Log
import com.olzhasstik.madplus.BuildConfig
import com.olzhasstik.madplus.account.LobbyRealtimeConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface AuthState {
    
    data object Loading : AuthState

    
    data class SignedOut(val error: String? = null) : AuthState

    
    data object Working : AuthState

    
    data class NeedsProfile(val session: MadPlusSession, val error: String? = null) : AuthState

    data class SignedIn(val session: MadPlusSession) : AuthState
}





class AuthController(private val context: Context) {

    private val store = SessionStore(context)
    private val oauth = DiscordOAuth(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
    val state: StateFlow<AuthState> = _state.asStateFlow()

    init {
        restore()
    }

    private fun restore() {
        val session = store.load()
        _state.value = when {
            session == null -> AuthState.SignedOut()
            session.isExpired -> {
                
                
                AuthState.SignedOut()
            }
            session.needsProfile -> AuthState.NeedsProfile(session)
            else -> AuthState.SignedIn(session)
        }
        if (session != null && !session.isExpired) {
            scope.launch {
                runCatching { syncAccountData(session) }
                    .onSuccess { restored ->
                        if (store.load()?.accessToken == session.accessToken) {
                            store.save(restored)
                            _state.value = if (restored.needsProfile) {
                                AuthState.NeedsProfile(restored)
                            } else {
                                AuthState.SignedIn(restored)
                            }
                        }
                    }
                    .onFailure { Log.w(TAG, "Account data restore failed", it) }
            }
        }
    }

    
    fun signIn() {
        val clientId = BuildConfig.DISCORD_CLIENT_ID
        if (clientId.isBlank()) {
            _state.value = AuthState.SignedOut("Discord sign-in is not configured in this build")
            return
        }
        if (baseUrl().isNullOrBlank()) {
            _state.value = AuthState.SignedOut(
                "Set the lobby server URL first (More -> Developer settings)"
            )
            return
        }
        _state.value = AuthState.Working
        runCatching { oauth.begin(clientId, DiscordOAuth.callbackUrl(baseUrl()!!)) }
            .onFailure {
                Log.e(TAG, "Could not open Discord", it)
                _state.value = AuthState.SignedOut("No browser available to open Discord")
            }
    }

    
    fun onDeepLink(uri: Uri?) {
        if (!DiscordOAuth.isCallback(uri)) return
        when (val pending = oauth.extractCode(uri!!)) {
            null -> _state.value = AuthState.SignedOut()
            is PendingCode.Failed -> _state.value = AuthState.SignedOut(pending.reason)
            is PendingCode.Ready -> exchange(pending)
        }
    }

    private fun exchange(pending: PendingCode.Ready) {
        val base = baseUrl()
        if (base.isNullOrBlank()) {
            _state.value = AuthState.SignedOut("Lobby server URL is not set")
            return
        }
        _state.value = AuthState.Working
        scope.launch {
            runCatching {
                DiscordAuthClient(base).exchange(pending.code, pending.codeVerifier)
            }.onSuccess { session ->
                val previous = store.load()?.takeIf { it.discordId == session.discordId }
                val candidate = session.copy(
                    inGameName = previous?.inGameName,
                    racingNumber = previous?.racingNumber,
                    nationality = previous?.nationality,
                )
                val merged = runCatching { syncAccountData(candidate) }
                    .onFailure { Log.w(TAG, "Account data restore after sign-in failed", it) }
                    .getOrDefault(candidate)
                store.save(merged)
                _state.value = if (merged.needsProfile) {
                    AuthState.NeedsProfile(merged)
                } else {
                    AuthState.SignedIn(merged)
                }
            }.onFailure { error ->
                Log.e(TAG, "Discord exchange failed", error)
                _state.value = AuthState.SignedOut(error.message ?: "Sign-in failed")
            }
        }
    }

    fun completeProfile(inGameName: String, racingNumber: Int, nationality: String?) {
        val current = store.load() ?: return
        val updated = current.copy(
            inGameName = inGameName.trim(),
            racingNumber = racingNumber,
            nationality = nationality?.trim()?.takeIf { it.isNotEmpty() },
        )
        store.save(updated)
        _state.value = AuthState.Working
        scope.launch {
            runCatching { syncAccountData(updated) }
                .onSuccess { synchronized ->
                    if (store.load()?.accessToken == updated.accessToken) {
                        store.save(synchronized)
                        _state.value = AuthState.SignedIn(synchronized)
                    }
                }
                .onFailure { error ->
                    Log.e(TAG, "Could not save account profile", error)
                    if (store.load()?.accessToken == updated.accessToken) {
                        _state.value = AuthState.NeedsProfile(
                            updated,
                            error.message ?: "Could not save your profile. Check your connection and retry.",
                        )
                    }
                }
        }
    }

    fun signOut() {
        store.clear()
        oauth.clear()
        _state.value = AuthState.SignedOut()
    }

    fun dismissError() {
        val current = _state.value
        if (current is AuthState.SignedOut && current.error != null) {
            _state.value = AuthState.SignedOut()
        }
    }

    
    suspend fun guildRole(guildId: String): GuildRole? {
        val session = (_state.value as? AuthState.SignedIn)?.session ?: return null
        val base = baseUrl() ?: return null
        return runCatching { DiscordAuthClient(base).guildRole(session, guildId) }
            .onFailure { Log.w(TAG, "Guild role lookup failed for $guildId", it) }
            .getOrNull()
    }

    private suspend fun syncAccountData(session: MadPlusSession): MadPlusSession {
        return AccountDataSync.sync(context, session)
    }

    fun close() {
        scope.cancel()
    }

    private fun baseUrl(): String? =
        (LobbyRealtimeConfig.load(context).websocketBaseUrl
            .trim()
            .takeIf { it.isNotEmpty() }
            ?: BuildConfig.DEFAULT_LOBBY_URL)
            .takeIf { it.isNotBlank() }
            ?.replaceFirst("wss://", "https://", ignoreCase = true)
            ?.replaceFirst("ws://", "http://", ignoreCase = true)

    private companion object {
        const val TAG = "AuthController"
    }
}
