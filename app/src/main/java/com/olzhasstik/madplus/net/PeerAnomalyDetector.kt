package com.olzhasstik.madplus.net

import android.content.Context
import android.util.Log
import com.olzhasstik.madplus.auth.SessionStore
import com.olzhasstik.madplus.hub.data.CarCatalog
import com.olzhasstik.madplus.hub.data.LapTraceSharing
import com.olzhasstik.madplus.hub.legal.LegalConsent
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/**
 * Baska oyuncularin (Mad+ kullanmayanlar dahil) belirgin sekilde imkansiz hareketini,
 * yani isinlanma ve surekli asiri hizi, gozlemler. Esikler bilerek yuksek tutulur:
 * yalnizca tek seferlik sicramalar degil, tekrarlayan olaylar raporlanir. Sunucu ayrica
 * ayni oyuncuyu en az iki farkli Mad+ hesabi gormedikce rapora koymaz.
 */
class PeerAnomalyDetector(context: Context, private val trackId: () -> String?) {
    private val appContext = context.applicationContext
    private val states = HashMap<Int, State>()
    private var room: String? = null
    private val uploader = Executors.newSingleThreadExecutor()

    private class State {
        var firstMs = 0L
        var lastMs = 0L
        var x = 0f
        var y = 0f
        var z = 0f
        var lastTeleportMs = 0L
        var fastSinceMs = 0L
        var inEpisode = false
        var teleports = 0
        var episodes = 0
        var maxSpeed = 0f
        var reportedTeleports = 0
        var reportedEpisodes = 0
        var lastReportMs = 0L
    }

    @Synchronized
    fun reset() {
        states.clear()
    }

    @Synchronized
    fun onRemote(
        playerId: Int,
        nowMs: Long,
        x: Float, y: Float, z: Float,
        vx: Float, vy: Float, vz: Float,
    ) {
        if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return
        val code = PhotonPlayerTracker.shared.state.value.roomCode
        if (code != room) {
            room = code
            states.clear()
        }
        val s = states.getOrPut(playerId) { State().also { it.firstMs = nowMs; it.lastMs = nowMs; it.x = x; it.y = y; it.z = z } }
        val dt = nowMs - s.lastMs
        val dx = x - s.x
        val dy = y - s.y
        val dz = z - s.z
        val dist = sqrt(dx * dx + dy * dy + dz * dz)
        s.lastMs = nowMs
        s.x = x; s.y = y; s.z = z
        // Ilk saniyelerde (yarisa giris, yeniden dogma) ve uzun sessizliklerden sonra degerlendirme yapma.
        if (nowMs - s.firstMs < WARMUP_MS || dt <= 0 || dt > MAX_GAP_MS) {
            s.fastSinceMs = 0L
            s.inEpisode = false
            return
        }
        if (dist > TELEPORT_BASE_M + MAX_PLAUSIBLE_SPEED * dt / 1000f &&
            nowMs - s.lastTeleportMs > TELEPORT_COOLDOWN_MS
        ) {
            s.teleports++
            s.lastTeleportMs = nowMs
        }
        val speed = sqrt(vx * vx + vy * vy + vz * vz)
        if (speed.isFinite() && speed > s.maxSpeed && speed < 100_000f) s.maxSpeed = speed
        if (speed > HACK_SPEED) {
            if (s.fastSinceMs == 0L) s.fastSinceMs = nowMs
            if (!s.inEpisode && nowMs - s.fastSinceMs >= HACK_SUSTAIN_MS) {
                s.inEpisode = true
                s.episodes++
            }
        } else if (speed < HACK_SPEED * 0.8f) {
            s.fastSinceMs = 0L
            s.inEpisode = false
        }
        maybeReport(playerId, s, nowMs)
    }

    private fun maybeReport(playerId: Int, s: State, nowMs: Long) {
        if (s.teleports < MIN_TELEPORTS && s.episodes < MIN_EPISODES) return
        if (s.teleports == s.reportedTeleports && s.episodes == s.reportedEpisodes) return
        if (s.lastReportMs != 0L && nowMs - s.lastReportMs < REPORT_INTERVAL_MS) return
        if (!LegalConsent.isAccepted(appContext)) return
        val room = PhotonPlayerTracker.shared.state.value
        val driver = room.drivers[playerId] ?: return
        val targetId = driver.playerId?.takeIf { it.isNotBlank() } ?: return
        val body = JSONObject()
            .put("targetPlayerId", targetId)
            .put("targetNick", driver.nick ?: "")
            .put("roomCode", room.roomCode ?: "")
            .put("teleports", s.teleports)
            .put("speedEpisodes", s.episodes)
            .put("maxSpeedMs", s.maxSpeed.toDouble())
            .apply {
                trackId()?.let { put("trackId", it) }
                driver.carId?.takeIf { CarCatalog.find(it) != null }?.let { put("carId", it) }
            }
            .toString()
        s.reportedTeleports = s.teleports
        s.reportedEpisodes = s.episodes
        s.lastReportMs = nowMs
        uploader.execute {
            try {
                val account = SessionStore(appContext).load() ?: return@execute
                http.newCall(
                    Request.Builder()
                        .url("${LapTraceSharing.baseUrl(appContext)}/v1/telemetry/peer-flags")
                        .header("Authorization", "Bearer ${account.accessToken}")
                        .post(body.toRequestBody(JSON))
                        .build(),
                ).execute().use { response ->
                    if (!response.isSuccessful) Log.w(TAG, "Peer flag upload failed (${response.code})")
                }
            } catch (error: Exception) {
                Log.w(TAG, "Unable to upload peer flag: ${error.message}")
            }
        }
    }

    private companion object {
        const val TAG = "MadPlusPeerFlag"
        const val WARMUP_MS = 10_000L
        const val MAX_GAP_MS = 3_000L
        const val TELEPORT_BASE_M = 150f
        const val MAX_PLAUSIBLE_SPEED = 130f
        const val TELEPORT_COOLDOWN_MS = 3_000L
        const val HACK_SPEED = 130f
        const val HACK_SUSTAIN_MS = 1_500L
        const val MIN_TELEPORTS = 3
        const val MIN_EPISODES = 2
        const val REPORT_INTERVAL_MS = 30_000L
        val JSON = "application/json".toMediaType()
        val http = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
