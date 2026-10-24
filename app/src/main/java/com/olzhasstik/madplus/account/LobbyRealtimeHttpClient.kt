package com.olzhasstik.madplus.account

import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class RemoteLobbyCreated(
    val lobbyId: String,
    val lobbyCode: String,
    val trackName: String,
    val maxDrivers: Int,
)

data class RemoteAccessToken(
    val accessToken: String,
    val accountId: String,
    val role: String,
    val expiresAt: Long,
)

class LobbyRealtimeServiceException(message: String, val statusCode: Int) : RuntimeException(message)





class LobbyRealtimeHttpClient(
    private val baseUrl: String,
    private val accessToken: String? = null,
    private val http: OkHttpClient = defaultClient(),
) {
    private val gson = Gson()

    
    suspend fun requestToken(
        accountId: String,
        role: String,
        stewardKey: String? = null,
    ): RemoteAccessToken = withContext(Dispatchers.IO) {
        val payload = gson.toJson(mapOf("accountId" to accountId, "role" to role))
        val request = Request.Builder()
            .url(httpBase() + "/v1/auth/token")
            .apply { stewardKey?.takeIf { it.isNotBlank() }?.let { header("X-MadPlus-Steward-Key", it) } }
            .post(payload.toRequestBody(JSON))
            .build()
        execute(request, "Token request", RemoteAccessToken::class.java)
    }

    suspend fun createLobby(
        accountId: String,
        trackName: String,
        maxDrivers: Int,
    ): RemoteLobbyCreated = withContext(Dispatchers.IO) {
        val token = accessToken ?: error("Access token is required to create a lobby")
        val payload = gson.toJson(
            mapOf(
                "ownerAccountId" to accountId,
                "trackName" to trackName,
                "maxDrivers" to maxDrivers,
            ),
        )
        val request = Request.Builder()
            .url(httpBase() + "/v1/lobbies")
            .header("Authorization", "Bearer $token")
            .post(payload.toRequestBody(JSON))
            .build()
        execute(request, "Lobby creation", RemoteLobbyCreated::class.java)
    }

    private fun <T> execute(request: Request, what: String, type: Class<T>): T =
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val serverMessage = runCatching { gson.fromJson(body, ErrorBody::class.java)?.error }
                    .getOrNull()
                throw LobbyRealtimeServiceException(
                    serverMessage?.takeIf { it.isNotBlank() } ?: "$what failed (${response.code})",
                    response.code,
                )
            }
            gson.fromJson(body, type) ?: error("$what returned an empty response")
        }

    
    private fun httpBase(): String =
        baseUrl.trim().removeSuffix("/")
            .replaceFirst("wss://", "https://", ignoreCase = true)
            .replaceFirst("ws://", "http://", ignoreCase = true)

    private data class ErrorBody(val error: String?)

    private companion object {
        val JSON = "application/json".toMediaType()

        fun defaultClient(): OkHttpClient =
            OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(10, TimeUnit.SECONDS)
                .build()
    }
}
