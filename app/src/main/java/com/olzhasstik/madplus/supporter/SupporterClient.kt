package com.olzhasstik.madplus.supporter

import android.content.Context
import com.olzhasstik.madplus.BuildConfig
import com.olzhasstik.madplus.account.LobbyRealtimeConfig
import com.olzhasstik.madplus.auth.MadPlusSession
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Supporter status: a supporter bought the Gumroad "Mad+ Supporter" product and redeemed its license key.
 * The server decides; the phone only remembers the last answer so it still works offline.
 * All functions block; call them from Dispatchers.IO.
 */
object SupporterClient {
    private const val PREFS = "madplus_supporter"
    private const val KEY_PREFIX = "supporter_"
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /** Last known answer for this account, without any network call. */
    fun cached(context: Context, session: MadPlusSession): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_PREFIX + session.accountId, false)

    private fun remember(context: Context, session: MadPlusSession, value: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_PREFIX + session.accountId, value).apply()
    }

    /** Asks the server; on a network failure the cached value is returned. */
    fun refresh(context: Context, session: MadPlusSession): Boolean {
        val result = runCatching {
            JSONObject(call(context, session, "GET", "/v1/me/supporter", null)).optBoolean("supporter", false)
        }
        result.getOrNull()?.let { remember(context, session, it) }
        return result.getOrDefault(cached(context, session))
    }

    fun redeem(context: Context, session: MadPlusSession, licenseKey: String): Result<Boolean> = runCatching {
        val body = JSONObject().put("licenseKey", licenseKey.trim()).toString()
        val ok = JSONObject(call(context, session, "POST", "/v1/me/supporter/redeem", body)).optBoolean("supporter", false)
        remember(context, session, ok)
        ok
    }

    private fun call(context: Context, session: MadPlusSession, method: String, path: String, body: String?): String {
        val base = baseUrl(context) ?: error("Lobby server URL is not set")
        val builder = Request.Builder()
            .url(base.trimEnd('/') + path)
            .header("Authorization", "Bearer ${session.accessToken}")
        if (method == "POST") builder.post((body ?: "").toRequestBody(jsonType)) else builder.get()
        http.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = runCatching { JSONObject(text).optString("error") }.getOrNull()
                    ?.takeIf { it.isNotBlank() }
                error(message ?: "Request failed (${response.code})")
            }
            return text
        }
    }

    private fun baseUrl(context: Context): String? =
        (LobbyRealtimeConfig.load(context.applicationContext).websocketBaseUrl
            .trim()
            .takeIf { it.isNotEmpty() }
            ?: BuildConfig.DEFAULT_LOBBY_URL)
            .takeIf { it.isNotBlank() }
            ?.replaceFirst("wss://", "https://", ignoreCase = true)
            ?.replaceFirst("ws://", "http://", ignoreCase = true)
}
