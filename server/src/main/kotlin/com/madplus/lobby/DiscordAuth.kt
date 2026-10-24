package com.madplus.lobby

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration








const val DISCORD_SESSION_TTL_MS = 30L * 24L * 60L * 60L * 1000L










data class DiscordConfig(
    val clientId: String,
    val clientSecret: String,
    val redirectUri: String,
) {
    companion object {
        fun fromEnvironment(): DiscordConfig? {
            val clientId = System.getenv("DISCORD_CLIENT_ID")?.trim().orEmpty()
            val clientSecret = System.getenv("DISCORD_CLIENT_SECRET")?.trim().orEmpty()
            val redirectUri = System.getenv("DISCORD_REDIRECT_URI")?.trim().orEmpty()
            if (clientId.isEmpty() || clientSecret.isEmpty() || redirectUri.isEmpty()) return null
            return DiscordConfig(clientId, clientSecret, redirectUri)
        }
    }
}


data class DiscordLoginRequest(
    val code: String? = null,
    val codeVerifier: String? = null,
    val redirectUri: String? = null,
)

data class DiscordProfile(
    val discordId: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String?,
)

data class DiscordLoginResponse(
    val accessToken: String,
    val accountId: String,
    val role: String,
    val expiresAt: Long,
    val profile: DiscordProfile,
)

internal object DiscordApi {
    const val BASE = "https://discord.com/api/v10"

    fun send(http: HttpClient, request: HttpRequest): HttpResponse<String> =
        http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))

    fun JsonObject.optString(key: String): String? =
        get(key)?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }
}

class DiscordAuthService(
    private val config: DiscordConfig,
    private val issuer: TokenIssuer,
    private val ttlMs: Long = AuthService.DEFAULT_TTL_MS,
    private val http: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build(),
) {
    suspend fun login(request: DiscordLoginRequest): DiscordLoginResponse = withContext(Dispatchers.IO) {
        
        
        val code = request.code?.trim().orEmpty()
        require(code.isNotEmpty() && code.length <= 512) { "Authorization code is required" }

        val discordToken = exchangeCode(code, request.codeVerifier, request.redirectUri)
        val profile = fetchProfile(discordToken)

        
        
        val issued = issuer.issue("discord:${profile.discordId}", "DRIVER", ttlMs)
        DiscordLoginResponse(
            accessToken = issued.accessToken,
            accountId = issued.accountId,
            role = issued.role,
            expiresAt = issued.expiresAt,
            profile = profile,
        )
    }

    private fun exchangeCode(code: String, codeVerifier: String?, redirectOverride: String?): String {
        
        val redirect = redirectOverride?.trim()?.takeIf { it.isNotEmpty() } ?: config.redirectUri
        val form = buildMap {
            put("client_id", config.clientId)
            put("client_secret", config.clientSecret)
            put("grant_type", "authorization_code")
            put("code", code)
            put("redirect_uri", redirect)
            if (!codeVerifier.isNullOrBlank()) put("code_verifier", codeVerifier)
        }.entries.joinToString("&") { (key, value) ->
            "${encode(key)}=${encode(value)}"
        }

        val response = DiscordApi.send(
            http,
            HttpRequest.newBuilder(URI.create("${DiscordApi.BASE}/oauth2/token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .timeout(Duration.ofSeconds(15))
                .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                .build(),
        )
        if (response.statusCode() !in 200..299) {
            
            System.err.println("Discord token exchange failed: ${response.statusCode()} ${response.body()}")
            throw SecurityException("Discord sign-in could not be completed")
        }
        val json = JsonParser.parseString(response.body()).asJsonObject
        return json.get("access_token")?.asString
            ?: throw SecurityException("Discord did not return an access token")
    }

    private fun fetchProfile(discordToken: String): DiscordProfile {
        val response = DiscordApi.send(
            http,
            HttpRequest.newBuilder(URI.create("${DiscordApi.BASE}/users/@me"))
                .header("Authorization", "Bearer $discordToken")
                .timeout(Duration.ofSeconds(15))
                .GET()
                .build(),
        )
        if (response.statusCode() !in 200..299) {
            throw SecurityException("Could not read your Discord profile")
        }
        val json = JsonParser.parseString(response.body()).asJsonObject
        val id = json.get("id")?.asString
            ?: throw SecurityException("Discord profile is missing an id")
        with(DiscordApi) {
            val username = json.optString("username") ?: id
            val globalName = json.optString("global_name")
            val avatar = json.optString("avatar")
            return DiscordProfile(
                discordId = id,
                username = username,
                displayName = globalName ?: username,
                avatarUrl = avatar?.let { "https://cdn.discordapp.com/avatars/$id/$it.png" },
            )
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8)
}

data class GuildRoleResult(
    val guildId: String,
    val member: Boolean,
    val steward: Boolean,
    val roleNames: List<String>,
)









class GuildRoleResolver(
    private val botToken: String,
    private val stewardRoleNames: Set<String> = DEFAULT_STEWARD_ROLES,
    private val http: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build(),
) {
    suspend fun resolve(guildId: String, discordUserId: String): GuildRoleResult =
        withContext(Dispatchers.IO) {
            require(guildId.matches(SNOWFLAKE)) { "Invalid guild id" }
            require(discordUserId.matches(SNOWFLAKE)) { "Invalid user id" }

            val memberRoleIds = fetchMemberRoleIds(guildId, discordUserId)
                ?: return@withContext GuildRoleResult(guildId, member = false, steward = false, roleNames = emptyList())

            val roleNamesById = fetchGuildRoleNames(guildId)
            val names = memberRoleIds.mapNotNull { roleNamesById[it] }
            GuildRoleResult(
                guildId = guildId,
                member = true,
                steward = names.any { it.lowercase() in stewardRoleNames },
                roleNames = names,
            )
        }

    
    private fun fetchMemberRoleIds(guildId: String, userId: String): List<String>? {
        val response = DiscordApi.send(
            http,
            HttpRequest.newBuilder(URI.create("${DiscordApi.BASE}/guilds/$guildId/members/$userId"))
                .header("Authorization", "Bot $botToken")
                .timeout(Duration.ofSeconds(15))
                .GET()
                .build(),
        )
        if (response.statusCode() == 404) return null
        if (response.statusCode() !in 200..299) {
            System.err.println("Discord member lookup failed: ${response.statusCode()}")
            return null
        }
        val json = JsonParser.parseString(response.body()).asJsonObject
        return json.getAsJsonArray("roles")?.map { it.asString } ?: emptyList()
    }

    private fun fetchGuildRoleNames(guildId: String): Map<String, String> {
        val response = DiscordApi.send(
            http,
            HttpRequest.newBuilder(URI.create("${DiscordApi.BASE}/guilds/$guildId/roles"))
                .header("Authorization", "Bot $botToken")
                .timeout(Duration.ofSeconds(15))
                .GET()
                .build(),
        )
        if (response.statusCode() !in 200..299) return emptyMap()
        return JsonParser.parseString(response.body()).asJsonArray.associate { element ->
            val role = element.asJsonObject
            role.get("id").asString to role.get("name").asString
        }
    }

    companion object {
        private val SNOWFLAKE = Regex("^[0-9]{5,25}$")
        val DEFAULT_STEWARD_ROLES = setOf("steward", "stewards", "fia", "marshal", "race control")

        fun fromEnvironment(): GuildRoleResolver? {
            val botToken = System.getenv("DISCORD_BOT_TOKEN")?.trim()?.takeIf { it.isNotEmpty() }
                ?: return null
            val names = System.getenv("MADPLUS_STEWARD_ROLE_NAMES")
                ?.split(',')
                ?.map { it.trim().lowercase() }
                ?.filter { it.isNotEmpty() }
                ?.toSet()
                ?.takeIf { it.isNotEmpty() }
                ?: DEFAULT_STEWARD_ROLES
            return GuildRoleResolver(botToken, names)
        }
    }
}
