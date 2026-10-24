package com.olzhasstik.madplus.leagues

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.olzhasstik.madplus.BuildConfig
import com.olzhasstik.madplus.account.LobbyRealtimeConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit







data class RatingPointDto(
    @SerializedName("at") val at: Long? = null,
    @SerializedName("rating") val rating: Double? = null,
    @SerializedName("delta") val delta: Double? = null,
    @SerializedName("place") val place: Int? = null,
    @SerializedName("field") val field: Int? = null,
    @SerializedName("raceId") val raceId: String? = null,
    @SerializedName("track") val track: String? = null,
)

data class MyRatingDto(
    @SerializedName("discordId") val discordId: String? = null,
    @SerializedName("name") val name: String? = null,
    @SerializedName("rating") val rating: Double? = null,
    @SerializedName("level") val level: Int? = null,
    @SerializedName("races") val races: Int? = null,
    @SerializedName("wins") val wins: Int? = null,
    @SerializedName("podiums") val podiums: Int? = null,
    @SerializedName("peak") val peak: Double? = null,
    @SerializedName("placement") val placement: Boolean? = null,
    @SerializedName("placementRaces") val placementRaces: Int? = null,
    /** Yerlesmis suruculer arasindaki sira (Chamy hesaplar). */
    @SerializedName("rank") val rank: Int? = null,
    /** Level 10 + ilk 10. */
    @SerializedName("challenger") val challenger: Boolean? = null,
    @SerializedName("history") val history: List<RatingPointDto>? = null,
    /** "online" | "race" | "offline" (sunucu anlik hesaplar). */
    @SerializedName("presence") val presence: String? = null,
    @SerializedName("avatarUrl") val avatarUrl: String? = null,
)

data class RaceResultRowDto(
    @SerializedName("id") val id: String? = null,
    @SerializedName("name") val name: String? = null,
    @SerializedName("place") val place: Int? = null,
    @SerializedName("dnf") val dnf: Boolean? = null,
    @SerializedName("presence") val presence: String? = null,
    @SerializedName("avatarUrl") val avatarUrl: String? = null,
)

data class RaceDetailDto(
    @SerializedName("track") val track: String? = null,
    @SerializedName("at") val at: Long? = null,
    @SerializedName("results") val results: List<RaceResultRowDto>? = null,
)

/** /v1/ratings/top cevabi: ilk 50 surucu, history'siz. */
data class TopRatingsDto(
    @SerializedName("drivers") val drivers: List<MyRatingDto>? = null,
)

sealed interface RatingLoad {
    data object Loading : RatingLoad
    
    data object None : RatingLoad
    data class Loaded(val rating: MyRatingDto) : RatingLoad
    data class Failed(val message: String) : RatingLoad
}

object MadRating {
    
    /**
     * Chamy'deki engine.js ile ayni esikler:
     * L1 100-500, L2 501-750, L3 751-900, L4 901-1050, L5 1051-1200,
     * L6 1201-1350, L7 1351-1530, L8 1531-1750, L9 1751-2000, L10 2001+
     */
    val levelThresholds = listOf(501, 751, 901, 1051, 1201, 1351, 1531, 1751, 2001)
    const val RATING_FLOOR = 100

    fun levelOf(rating: Double): Int = 1 + levelThresholds.count { rating >= it }

    /** Bir sonraki seviyeye ilerleme (0..1) ve o seviyenin esigi; L10'da null. */
    fun levelProgress(rating: Double): Pair<Float, Int?> {
        val next = levelThresholds.firstOrNull { rating < it }
        val prev = levelThresholds.lastOrNull { rating >= it } ?: RATING_FLOOR
        if (next == null) return 1f to null
        return ((rating - prev) / (next - prev)).toFloat().coerceIn(0f, 1f) to next
    }

    @Volatile private var cache: MyRatingDto? = null

    suspend fun loadMine(context: Context, accessToken: String): MyRatingDto? = withContext(Dispatchers.IO) {
        val base = baseUrl(context) ?: throw IllegalStateException("Lobby server URL is not set")
        val request = Request.Builder()
            .url("${base.trimEnd('/')}/v1/ratings/me")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            when {
                response.code == 404 -> { cache = null; null }
                !response.isSuccessful -> throw IllegalStateException("Rating request failed (${response.code})")
                else -> gson.fromJson(response.body?.string().orEmpty(), MyRatingDto::class.java)
                    .also { cache = it }
            }
        }
    }

    /** Rating siralamasi (sunucu zaten rating'e gore sirali ve ilk 50 ile sinirli gonderiyor). */
    suspend fun loadTop(context: Context): List<MyRatingDto> = withContext(Dispatchers.IO) {
        val base = baseUrl(context) ?: throw IllegalStateException("Lobby server URL is not set")
        val request = Request.Builder()
            .url("${base.trimEnd('/')}/v1/ratings/top")
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("Leaderboard request failed (${response.code})")
            val dto = gson.fromJson(response.body?.string().orEmpty(), TopRatingsDto::class.java)
            (dto?.drivers ?: emptyList()).sortedByDescending { it.rating ?: 0.0 }
        }
    }

    /** Baska bir suruculun profili (history + anlik durum dahil). */
    suspend fun loadDriver(context: Context, accessToken: String, discordId: String): MyRatingDto? =
        withContext(Dispatchers.IO) {
            val base = baseUrl(context) ?: throw IllegalStateException("Lobby server URL is not set")
            val request = Request.Builder()
                .url("${base.trimEnd('/')}/v1/ratings/driver/$discordId")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()
            http.newCall(request).execute().use { response ->
                when {
                    response.code == 404 -> null
                    !response.isSuccessful -> throw IllegalStateException("Profile request failed (${response.code})")
                    else -> gson.fromJson(response.body?.string().orEmpty(), MyRatingDto::class.java)
                }
            }
        }

    /** Bir yarisin pisti ve tam siralamasi; sunucuda yoksa null. */
    suspend fun loadRace(context: Context, accessToken: String, raceId: String): RaceDetailDto? =
        withContext(Dispatchers.IO) {
            val base = baseUrl(context) ?: throw IllegalStateException("Lobby server URL is not set")
            val request = Request.Builder()
                .url("${base.trimEnd('/')}/v1/ratings/race?id=" + java.net.URLEncoder.encode(raceId, "UTF-8"))
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()
            http.newCall(request).execute().use { response ->
                when {
                    response.code == 404 -> null
                    !response.isSuccessful -> throw IllegalStateException("Race request failed (${response.code})")
                    else -> gson.fromJson(response.body?.string().orEmpty(), RaceDetailDto::class.java)
                }
            }
        }

    fun cached(): MyRatingDto? = cache

    private fun baseUrl(context: Context): String? =
        (LobbyRealtimeConfig.load(context).websocketBaseUrl
            .trim()
            .takeIf { it.isNotEmpty() }
            ?: BuildConfig.DEFAULT_LOBBY_URL)
            .takeIf { it.isNotBlank() }
            ?.replaceFirst("wss://", "https://", ignoreCase = true)
            ?.replaceFirst("ws://", "http://", ignoreCase = true)

    private val gson = Gson()
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
}

@Composable
fun rememberMyRating(accessToken: String?): State<RatingLoad> {
    val context = LocalContext.current
    val initial: RatingLoad = MadRating.cached()?.let { RatingLoad.Loaded(it) } ?: RatingLoad.Loading
    return produceState(initialValue = initial, accessToken) {
        if (accessToken.isNullOrBlank()) {
            value = RatingLoad.None
            return@produceState
        }
        value = try {
            MadRating.loadMine(context.applicationContext, accessToken)
                ?.let { RatingLoad.Loaded(it) } ?: RatingLoad.None
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (value is RatingLoad.Loaded) value else RatingLoad.Failed(e.message ?: "Could not load rating")
        }
    }
}
