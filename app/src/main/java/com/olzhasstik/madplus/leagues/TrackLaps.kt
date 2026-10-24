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
import com.olzhasstik.madplus.hub.data.CarCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/*
 * Tracks > class siralamasi. Mad+ yaris sonu raporlarindan lobi sunucusunda
 * biriken (pist, surucu, arac) basina en iyi turlar. Arac -> class eslemesi
 * burada CarCatalog ile yapilir; ayni surucunun ayni class'taki farkli
 * araclarindan sadece en hizlisi kalir.
 */

data class TrackLapDto(
    @SerializedName("nick") val nick: String? = null,
    @SerializedName("carId") val carId: Int? = null,
    @SerializedName("timeMs") val timeMs: Long? = null,
)

data class TrackLapsDto(
    @SerializedName("trackId") val trackId: String? = null,
    @SerializedName("laps") val laps: List<TrackLapDto>? = null,
)

data class ClassLap(
    val carClass: CarCatalog.CarClass,
    val nick: String,
    val timeMs: Long,
)

object TrackLaps {
    private val cache = mutableMapOf<String, List<ClassLap>>()

    fun cached(trackId: String): List<ClassLap>? = synchronized(cache) { cache[trackId] }

    suspend fun load(context: Context, trackId: String): List<ClassLap> = withContext(Dispatchers.IO) {
        require(!trackId.endsWith("-reverse")) { "Reverse layouts are not supported in track records" }
        val base = baseUrl(context) ?: throw IllegalStateException("Lobby server URL is not set")
        val url = "${base.trimEnd('/')}/v1/records/laps?track=${URLEncoder.encode(trackId, "UTF-8")}"
        val text = http.newCall(Request.Builder().url(url).get().build()).execute().use { res ->
            if (!res.isSuccessful) throw IllegalStateException("Laps request failed (${res.code})")
            res.body?.string().orEmpty()
        }
        val dto = gson.fromJson(text, TrackLapsDto::class.java)
        val best = mutableMapOf<Pair<CarCatalog.CarClass, String>, ClassLap>()
        for (l in dto?.laps.orEmpty()) {
            val carClass = CarCatalog.find(l.carId ?: continue)?.carClass ?: continue
            val nick = l.nick?.takeIf { it.isNotBlank() } ?: continue
            val ms = l.timeMs?.takeIf { it > 0 } ?: continue
            val key = carClass to nick.lowercase()
            val prev = best[key]
            if (prev == null || ms < prev.timeMs) best[key] = ClassLap(carClass, nick, ms)
        }
        val list = best.values.sortedBy { it.timeMs }
        synchronized(cache) { cache[trackId] = list }
        list
    }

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

/** null = yukleniyor (ilk kez), bos liste = kayit yok. */
@Composable
fun rememberTrackLaps(trackId: String): State<List<ClassLap>?> {
    val context = LocalContext.current
    return produceState(initialValue = TrackLaps.cached(trackId), trackId) {
        value = try {
            TrackLaps.load(context.applicationContext, trackId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            value ?: emptyList()
        }
    }
}
