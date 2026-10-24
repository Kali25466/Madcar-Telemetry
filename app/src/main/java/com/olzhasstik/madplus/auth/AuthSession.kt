package com.olzhasstik.madplus.auth

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit






data class MadPlusSession(
    @SerializedName("accessToken") val accessToken: String,
    @SerializedName("accountId") val accountId: String,
    @SerializedName("expiresAt") val expiresAt: Long,
    @SerializedName("discordId") val discordId: String,
    @SerializedName("username") val username: String,
    @SerializedName("displayName") val displayName: String,
    @SerializedName("avatarUrl") val avatarUrl: String?,
    
    @SerializedName("inGameName") val inGameName: String? = null,
    @SerializedName("racingNumber") val racingNumber: Int? = null,
    @SerializedName("nationality") val nationality: String? = null,
) {
    val isExpired: Boolean get() = System.currentTimeMillis() >= expiresAt
    val needsProfile: Boolean get() = inGameName.isNullOrBlank() || racingNumber == null
}


class SessionStore(context: Context) {

    private val prefs: SharedPreferences = runCatching {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "madplus_session",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        ) as SharedPreferences
    }.getOrElse {
        
        
        context.getSharedPreferences("madplus_session_plain", Context.MODE_PRIVATE)
    }

    private val gson = Gson()

    fun load(): MadPlusSession? {
        val raw = prefs.getString(KEY_SESSION, null) ?: return null
        val session = runCatching { gson.fromJson(raw, MadPlusSession::class.java) }.getOrNull()
        
        
        
        
        
        
        @Suppress("SENSELESS_COMPARISON")
        if (session == null ||
            session.accessToken == null ||
            session.accountId == null ||
            session.discordId == null ||
            session.displayName == null
        ) {
            prefs.edit().remove(KEY_SESSION).apply()
            return null
        }
        return session
    }

    fun save(session: MadPlusSession) {
        prefs.edit().putString(KEY_SESSION, gson.toJson(session)).apply()
    }

    fun clear() {
        prefs.edit().remove(KEY_SESSION).apply()
    }

    private companion object {
        const val KEY_SESSION = "session_json"
    }
}




private data class DiscordLoginBody(
    @SerializedName("code") val code: String,
    @SerializedName("codeVerifier") val codeVerifier: String,
    @SerializedName("redirectUri") val redirectUri: String,
)

private data class DiscordProfileDto(
    @SerializedName("discordId") val discordId: String,
    @SerializedName("username") val username: String,
    @SerializedName("displayName") val displayName: String,
    @SerializedName("avatarUrl") val avatarUrl: String?,
)

private data class DiscordLoginDto(
    @SerializedName("accessToken") val accessToken: String,
    @SerializedName("accountId") val accountId: String,
    @SerializedName("role") val role: String,
    @SerializedName("expiresAt") val expiresAt: Long,
    @SerializedName("profile") val profile: DiscordProfileDto,
)

private data class ErrorDto(@SerializedName("error") val error: String?)

data class GuildRole(
    @SerializedName("guildId") val guildId: String,
    @SerializedName("member") val member: Boolean,
    @SerializedName("steward") val steward: Boolean,
    @SerializedName("roleNames") val roleNames: List<String> = emptyList(),
)


class DiscordAuthClient(
    private val baseUrl: String,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
) {
    private val gson = Gson()
    private val json = "application/json; charset=utf-8".toMediaType()

    suspend fun exchange(code: String, codeVerifier: String): MadPlusSession =
        withContext(Dispatchers.IO) {
            
            
            
            
            
            
            val payload = JSONObject()
                .put("code", code)
                .put("codeVerifier", codeVerifier)
                .put("redirectUri", DiscordOAuth.callbackUrl(baseUrl))
                .toString()
            val body = payload.toRequestBody(json)

            val request = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/v1/auth/discord")
                .post(body)
                .build()

            http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw AuthException(errorMessage(text, response.code))
                val dto = gson.fromJson(text, DiscordLoginDto::class.java)
                    ?: throw AuthException("Server returned an empty response")
                MadPlusSession(
                    accessToken = dto.accessToken,
                    accountId = dto.accountId,
                    expiresAt = dto.expiresAt,
                    discordId = dto.profile.discordId,
                    username = dto.profile.username,
                    displayName = dto.profile.displayName,
                    avatarUrl = dto.profile.avatarUrl,
                )
            }
        }

    suspend fun guildRole(session: MadPlusSession, guildId: String): GuildRole =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/v1/guilds/$guildId/role")
                .header("Authorization", "Bearer ${session.accessToken}")
                .get()
                .build()

            http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw AuthException(errorMessage(text, response.code))
                gson.fromJson(text, GuildRole::class.java)
                    ?: throw AuthException("Server returned an empty response")
            }
        }

    private fun errorMessage(body: String, code: Int): String =
        runCatching { gson.fromJson(body, ErrorDto::class.java)?.error }.getOrNull()
            ?: "Request failed ($code)"
}

class AuthException(message: String) : Exception(message)
