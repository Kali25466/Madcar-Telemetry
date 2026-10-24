package com.olzhasstik.madplus.account

import android.content.Context






object LobbyAccessTokens {
    private const val PREFS = "madplus_realtime_token"
    private const val TOKEN = "access_token"
    private const val ACCOUNT_ID = "account_id"
    private const val ROLE = "role"
    private const val EXPIRES_AT = "expires_at"

    
    private const val REFRESH_MARGIN_MS = 60L * 60L * 1000L

    suspend fun obtain(
        context: Context,
        config: LobbyRealtimeConfig,
        account: CurrentAccount,
        forceRefresh: Boolean = false,
    ): String {
        check(config.isConfigured) { "Realtime service URL is not configured" }
        if (!forceRefresh) {
            cached(context, account)?.let { return it }
        }
        val isSteward = account.role == AccountRole.FIA || account.role == AccountRole.BOTH
        val stewardKey = config.stewardKey.trim().takeIf { it.isNotEmpty() }
        if (isSteward && stewardKey == null) {
            error("Steward key is required for FIA accounts — set it in realtime configuration")
        }
        val issued = LobbyRealtimeHttpClient(config.websocketBaseUrl)
            .requestToken(account.id, account.role.value, if (isSteward) stewardKey else null)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(TOKEN, issued.accessToken)
            .putString(ACCOUNT_ID, issued.accountId)
            .putString(ROLE, issued.role)
            .putLong(EXPIRES_AT, issued.expiresAt)
            .apply()
        return issued.accessToken
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    private fun cached(context: Context, account: CurrentAccount): String? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val token = prefs.getString(TOKEN, null)?.takeIf { it.isNotBlank() } ?: return null
        if (prefs.getString(ACCOUNT_ID, null) != account.id) return null
        if (prefs.getString(ROLE, null) != account.role.value) return null
        val expiresAt = prefs.getLong(EXPIRES_AT, 0L)
        if (expiresAt - System.currentTimeMillis() < REFRESH_MARGIN_MS) return null
        return token
    }
}
