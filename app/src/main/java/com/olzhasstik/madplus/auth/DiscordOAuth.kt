package com.olzhasstik.madplus.auth

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri
import java.security.MessageDigest
import java.security.SecureRandom
import android.util.Base64












class DiscordOAuth(private val context: Context) {

    private val prefs by lazy {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    
    fun begin(clientId: String, redirectUri: String) {
        val verifier = randomUrlSafe(64)
        val state = randomUrlSafe(24)
        
        
        prefs.edit()
            .putString(KEY_VERIFIER, verifier)
            .putString(KEY_STATE, state)
            .apply()

        val authorizeUrl = Uri.parse("https://discord.com/oauth2/authorize").buildUpon()
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("redirect_uri", redirectUri)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("scope", SCOPES)
            .appendQueryParameter("state", state)
            .appendQueryParameter("code_challenge", challengeFor(verifier))
            .appendQueryParameter("code_challenge_method", "S256")
            .build()

        
        
        
        runCatching {
            CustomTabsIntent.Builder()
                .setShowTitle(false)
                .setUrlBarHidingEnabled(true)
                .build()
                .launchUrl(context, authorizeUrl)
        }.recoverCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, authorizeUrl)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.getOrThrow()
    }

    



    fun extractCode(uri: Uri): PendingCode? {
        val error = uri.getQueryParameter("error")
        if (error != null) {
            clear()
            return PendingCode.Failed(uri.getQueryParameter("error_description") ?: error)
        }
        val code = uri.getQueryParameter("code") ?: return null
        val state = uri.getQueryParameter("state")
        val expectedState = prefs.getString(KEY_STATE, null)
        val verifier = prefs.getString(KEY_VERIFIER, null)
        clear()
        if (expectedState == null || state != expectedState || verifier == null) {
            return PendingCode.Failed("Sign-in session expired, please try again")
        }
        return PendingCode.Ready(code = code, codeVerifier = verifier)
    }

    fun clear() {
        prefs.edit().remove(KEY_VERIFIER).remove(KEY_STATE).apply()
    }

    private fun randomUrlSafe(bytes: Int): String {
        val buffer = ByteArray(bytes)
        SecureRandom().nextBytes(buffer)
        return Base64.encodeToString(buffer, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun challengeFor(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    companion object {
        private const val PREFS = "madplus_oauth"
        private const val KEY_VERIFIER = "pkce_verifier"
        private const val KEY_STATE = "oauth_state"
        
        
        private const val SCOPES = "identify guilds"

        



        const val APP_DEEP_LINK = "madplus://auth"

        
        fun callbackUrl(lobbyBaseUrl: String): String =
            "${lobbyBaseUrl.trimEnd('/')}/v1/auth/discord/callback"

        fun isCallback(uri: Uri?): Boolean =
            uri != null && uri.scheme == "madplus" && uri.host == "auth"
    }
}

sealed interface PendingCode {
    data class Ready(val code: String, val codeVerifier: String) : PendingCode
    data class Failed(val reason: String) : PendingCode
}
