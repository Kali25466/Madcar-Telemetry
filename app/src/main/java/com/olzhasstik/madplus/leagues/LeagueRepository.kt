package com.olzhasstik.madplus.leagues

import android.content.Context
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.olzhasstik.madplus.BuildConfig
import com.olzhasstik.madplus.account.LobbyRealtimeConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit











data class LeagueRaceSchedule(
    @SerializedName("summary") val summary: String? = null,
    @SerializedName("days") val days: List<String>? = null,
    @SerializedName("times") val times: List<String>? = null,
)

data class LeagueSeries(
    @SerializedName("name") val name: String? = null,
    @SerializedName("format") val format: String? = null,
    @SerializedName("status") val status: String? = null,
)

data class LeagueHost(
    @SerializedName("name") val name: String? = null,
    @SerializedName("detail") val detail: String? = null,
)

data class LeagueEvent(
    @SerializedName("title") val title: String? = null,
    @SerializedName("series") val series: String? = null,
    @SerializedName("track") val track: String? = null,
    @SerializedName("host") val host: String? = null,
    
    @SerializedName("startsAt") val startsAt: Long? = null,
    @SerializedName("timeText") val timeText: String? = null,
)

data class LeagueStandingRow(
    @SerializedName("position") val position: Double? = null,
    @SerializedName("name") val name: String? = null,
    @SerializedName("team") val team: String? = null,
    @SerializedName("points") val points: Double? = null,
)

data class LeagueStanding(
    @SerializedName("series") val series: String? = null,
    @SerializedName("asOf") val asOf: Long? = null,
    @SerializedName("rows") val rows: List<LeagueStandingRow>? = null,
)

data class LeagueInfo(
    @SerializedName("guildId") val guildId: String? = null,
    @SerializedName("name") val name: String? = null,
    @SerializedName("iconUrl") val iconUrl: String? = null,
    @SerializedName("bannerUrl") val bannerUrl: String? = null,
    @SerializedName("description") val description: String? = null,
    @SerializedName("memberCount") val memberCount: Int? = null,
    @SerializedName("ownerName") val ownerName: String? = null,
    @SerializedName("timezone") val timezone: String? = null,
    @SerializedName("inviteUrl") val inviteUrl: String? = null,
    @SerializedName("raceSchedule") val raceSchedule: LeagueRaceSchedule? = null,
    @SerializedName("leagues") val series: List<LeagueSeries>? = null,
    @SerializedName("hosts") val hosts: List<LeagueHost>? = null,
    @SerializedName("calendar") val calendar: List<LeagueEvent>? = null,
    @SerializedName("standings") val standings: List<LeagueStanding>? = null,
    @SerializedName("busiestDays") val busiestDays: List<String>? = null,
    @SerializedName("peakHoursUtc") val peakHoursUtc: List<Int>? = null,
    @SerializedName("updatedAt") val updatedAt: Long? = null,
) {
    val displayName: String
        get() = name?.takeIf { it.isNotBlank() } ?: "Unnamed league"

    
    fun nextEvent(now: Long = System.currentTimeMillis()): LeagueEvent? =
        calendar.orEmpty()
            .filter { (it.startsAt ?: 0L) > now - TWO_HOURS_MS }
            .minByOrNull { it.startsAt ?: Long.MAX_VALUE }

    private companion object {
        const val TWO_HOURS_MS = 2L * 60L * 60L * 1000L
    }
}

private data class LeagueListDto(
    @SerializedName("leagues") val leagues: List<LeagueInfo>? = null,
    @SerializedName("syncedAt") val syncedAt: Long? = null,
)


data class UpcomingRaceDto(
    @SerializedName("guildId") val guildId: String? = null,
    @SerializedName("leagueName") val leagueName: String? = null,
    @SerializedName("hasIcon") val hasIcon: Boolean? = null,
    @SerializedName("title") val title: String? = null,
    @SerializedName("series") val series: String? = null,
    @SerializedName("track") val track: String? = null,
    @SerializedName("host") val host: String? = null,
    @SerializedName("startsAt") val startsAt: Long? = null,
    @SerializedName("timeText") val timeText: String? = null,
    @SerializedName("roleName") val roleName: String? = null,
)

private data class UpcomingRacesDto(
    @SerializedName("sessions") val sessions: List<UpcomingRaceDto>? = null,
)


data class UpcomingRace(val race: UpcomingRaceDto, val iconUrl: String?)

class LeagueException(message: String) : Exception(message)

class LeagueRepository(private val context: Context) {

    
    suspend fun list(accessToken: String): List<LeagueInfo> =
        fetch("/v1/leagues", accessToken) { text ->
            gson.fromJson(text, LeagueListDto::class.java)?.leagues.orEmpty()
                .filter { !it.guildId.isNullOrBlank() }
                .map { it.withProxiedImages() }
                .sortedWith(
                    compareBy<LeagueInfo> { it.nextEvent()?.startsAt ?: Long.MAX_VALUE }
                        .thenBy { it.displayName.lowercase() },
                )
        }

    suspend fun detail(accessToken: String, guildId: String): LeagueInfo =
        fetch("/v1/leagues/$guildId", accessToken) { text ->
            (gson.fromJson(text, LeagueInfo::class.java)
                ?: throw LeagueException("Server returned an empty response"))
                .withProxiedImages()
        }

    
    
    private fun LeagueInfo.withProxiedImages(): LeagueInfo {
        val id = guildId ?: return this
        val base = baseUrl()?.trimEnd('/') ?: return this
        return copy(
            iconUrl = iconUrl?.takeIf { it.isNotBlank() }?.let { "$base/v1/leagues/$id/image/icon" },
            bannerUrl = bannerUrl?.takeIf { it.isNotBlank() }?.let { "$base/v1/leagues/$id/image/banner" },
        )
    }

    
    suspend fun mySessions(accessToken: String): List<UpcomingRace> =
        fetch("/v1/me/sessions", accessToken) { text ->
            val base = baseUrl()?.trimEnd('/')
            gson.fromJson(text, UpcomingRacesDto::class.java)?.sessions.orEmpty().map { s ->
                UpcomingRace(
                    race = s,
                    iconUrl = if (s.hasIcon == true && !s.guildId.isNullOrBlank() && base != null) {
                        "$base/v1/leagues/${s.guildId}/image/icon"
                    } else null,
                )
            }
        }

    private suspend fun <T> fetch(path: String, accessToken: String, parse: (String) -> T): T =
        withContext(Dispatchers.IO) {
            val base = baseUrl() ?: throw LeagueException("Lobby server URL is not set")
            val request = Request.Builder()
                .url("${base.trimEnd('/')}$path")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()
            http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw LeagueException(errorMessage(text, response.code))
                parse(text)
            }
        }

    private fun errorMessage(body: String, code: Int): String {
        val serverMessage = runCatching { JSONObject(body).optString("error") }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
        return when {
            code == 401 -> "Your session expired — sign in again."
            code == 404 -> "This league isn't listed anymore."
            serverMessage != null -> serverMessage
            else -> "Request failed ($code)"
        }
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
        val gson = Gson()
        val http: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
