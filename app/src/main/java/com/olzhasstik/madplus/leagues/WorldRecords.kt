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
import java.util.concurrent.TimeUnit










data class ClassRecordDto(
    @SerializedName("carClass") val carClass: String? = null,
    @SerializedName("holderName") val holderName: String? = null,
    @SerializedName("time") val time: String? = null,
    @SerializedName("timeMs") val timeMs: Long? = null,
    @SerializedName("note") val note: String? = null,
)

data class TrackRecordsDto(
    @SerializedName("trackId") val trackId: String? = null,
    @SerializedName("trackName") val trackName: String? = null,
    @SerializedName("classes") val classes: List<ClassRecordDto>? = null,
    @SerializedName("updatedAt") val updatedAt: Long? = null,
)

data class WorldRecordsDto(
    @SerializedName("tracks") val tracks: List<TrackRecordsDto>? = null,
    @SerializedName("syncedAt") val syncedAt: Long? = null,
)


data class ClassRecord(
    val carClass: CarCatalog.CarClass,
    val holder: String,
    val time: String,
    val timeMs: Long,
    val note: String?,
)

object WorldRecords {

    
    val displayOrder: List<CarCatalog.CarClass> = listOf(
        CarCatalog.CarClass.F1_2004,
        CarCatalog.CarClass.F1_2021,
        CarCatalog.CarClass.HYPERCAR,
        CarCatalog.CarClass.F1_1991,
        CarCatalog.CarClass.GT3,
        CarCatalog.CarClass.F1_1975,
        CarCatalog.CarClass.PORSCHE,
    )

    
    fun classOf(label: String?): CarCatalog.CarClass? = when (label?.trim()?.lowercase()) {
        "2004" -> CarCatalog.CarClass.F1_2004
        "2021" -> CarCatalog.CarClass.F1_2021
        "1991" -> CarCatalog.CarClass.F1_1991
        "1975" -> CarCatalog.CarClass.F1_1975
        "gt3" -> CarCatalog.CarClass.GT3
        "hypercar" -> CarCatalog.CarClass.HYPERCAR
        "992", "porsche" -> CarCatalog.CarClass.PORSCHE
        else -> null
    }

    @Volatile
    private var cache: Map<String, List<ClassRecord>>? = null

    fun cached(): Map<String, List<ClassRecord>>? = cache

    
    fun headline(records: List<ClassRecord>?): ClassRecord? = records?.firstOrNull()

    suspend fun load(context: Context): Map<String, List<ClassRecord>> = withContext(Dispatchers.IO) {
        val base = baseUrl(context) ?: throw IllegalStateException("Lobby server URL is not set")
        val request = Request.Builder().url("${base.trimEnd('/')}/v1/records").get().build()
        val text = http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("Records request failed (${response.code})")
            response.body?.string().orEmpty()
        }
        val dto = gson.fromJson(text, WorldRecordsDto::class.java)
        val map = dto?.tracks.orEmpty().mapNotNull { track ->
            val id = track.trackId?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (id.endsWith("-reverse")) return@mapNotNull null
            val classes = track.classes.orEmpty()
                .mapNotNull { c ->
                    val carClass = classOf(c.carClass) ?: return@mapNotNull null
                    val time = c.time?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    ClassRecord(
                        carClass = carClass,
                        holder = c.holderName?.takeIf { it.isNotBlank() } ?: "Unknown",
                        time = time,
                        timeMs = c.timeMs ?: 0L,
                        note = c.note?.takeIf { it.isNotBlank() },
                    )
                }
                .distinctBy { it.carClass }
                .sortedBy { displayOrder.indexOf(it.carClass) }
            if (classes.isEmpty()) null else id to classes
        }.toMap()
        cache = map
        map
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
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
}





@Composable
fun rememberWorldRecords(): State<Map<String, List<ClassRecord>>?> {
    val context = LocalContext.current
    return produceState(initialValue = WorldRecords.cached(), Unit) {
        try {
            value = WorldRecords.load(context.applicationContext)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            
        }
    }
}
