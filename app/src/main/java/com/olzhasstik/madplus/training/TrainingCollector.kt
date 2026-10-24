package com.olzhasstik.madplus.training

import android.content.Context
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import com.olzhasstik.madplus.BuildConfig
import com.olzhasstik.madplus.account.LobbyRealtimeConfig
import com.olzhasstik.madplus.auth.SessionStore
import com.olzhasstik.madplus.hub.legal.LegalConsent
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPOutputStream
import kotlin.math.sqrt

/**
 * Chamy egitim verisi toplayici.
 *
 * - SADECE yerel oyuncunun (bu telefondaki surucunun) kendi paketleri. Odadaki diger
 *   oyuncularin telemetrisi toplanmaz: onlar Mad+ sartlarini kabul etmemis olabilir.
 * - Sadece Terms/Privacy kabul edilmisse ve Discord ile giris yapilmissa calisir.
 * - Pist taninmamissa, oyun saati geri sardiysa veya arac uzun sure duruyorsa (AFK)
 *   o ornekler atlanir.
 * - ~30 sn'lik parcalar halinde gzip CSV olarak sunucuya gider. Sunucu Discord ID'sini
 *   saklamaz; sadece ondan turetilen gizli anahtarli bir takma kimlik (HMAC) saklar.
 *
 * Sunucu toplamayi kapattiysa (503) veya gunluk sinir dolduysa (429) bir sure bekler.
 */
class TrainingCollector(private val context: Context) {

    private val lock = Any()
    private val rows = StringBuilder(CHUNK_SAMPLES * 150)
    private var count = 0
    private var track: String? = null
    private var firstClock = 0f
    private var lastClock = -1f
    private var idleRun = 0

    @Volatile private var enabled = false
    @Volatile private var pausedUntilMs = 0L
    @Volatile private var activeUpload: okhttp3.Call? = null
    private val discardGeneration = AtomicLong(0L)

    private val uploader = ThreadPoolExecutor(
        1, 1, 30, TimeUnit.SECONDS,
        ArrayBlockingQueue(MAX_PENDING_CHUNKS),
        { r -> Thread(r, "MadPlus-Training").apply { isDaemon = true } },
        ThreadPoolExecutor.DiscardOldestPolicy(),
    )

    /** VPN oturumu basladiginda. Rizayi ve girisi burada bir kez kontrol eder. */
    fun startSession() {
        synchronized(lock) {
            resetChunk()
            track = null
            lastClock = -1f
        }
        enabled = runCatching {
            LegalConsent.isAccepted(context) && SessionStore(context).load() != null
        }.getOrDefault(false)
        Log.i(TAG, if (enabled) "training collection on" else "training collection off (no consent or not signed in)")
    }

    /** VPN oturumu bittiginde: eldeki yarim parcayi (yeterince uzunsa) gonderir. */
    fun endSession() {
        synchronized(lock) {
            takeChunk()?.let(::enqueue)
            track = null
            lastClock = -1f
        }
        enabled = false
    }

    fun discardSession() {
        enabled = false
        discardGeneration.incrementAndGet()
        synchronized(lock) {
            resetChunk()
            track = null
            lastClock = -1f
        }
        uploader.queue.clear()
        activeUpload?.cancel()
    }

    /** Yerel oyuncunun gecerli (controlsValid) her paketi icin cagrilir. Ag thread'inde calisir. */
    fun onSample(
        clock: Float,
        x: Float, y: Float, z: Float,
        qx: Float, qy: Float, qz: Float, qw: Float,
        vx: Float, vy: Float, vz: Float,
        yawRate: Float,
        gear: Int,
        steering: Float,
        throttle: Float,
        brake: Float,
        handbrake: Float,
        trackId: String?,
    ) {
        if (!enabled) return
        if (SystemClock.elapsedRealtime() < pausedUntilMs) return
        if (!clock.isFinite() || clock <= 0f) return

        synchronized(lock) {
            if (lastClock >= 0f && clock < lastClock - 1f) {
                // Oyun saati geri sardi: yeni yaris/oturum. Yarim parcayi at, bastan basla.
                resetChunk()
            } else if (clock <= lastClock) {
                return // ayni ya da eski paket
            }
            lastClock = clock

            if (trackId == null) return // pist taninmadi: konum verisi anlamsiz
            if (trackId != track) {
                takeChunk()?.let(::enqueue)
                track = trackId
            }

            val speed = sqrt(vx * vx + vy * vy + vz * vz)
            if (speed < IDLE_SPEED_MS) {
                idleRun++
                if (idleRun > IDLE_SAMPLES_KEPT) return // uzun sure duruyor: AFK / menude
            } else {
                idleRun = 0
            }

            if (count == 0) firstClock = clock
            rows.append(
                String.format(
                    Locale.US, ROW_FORMAT,
                    clock, x, y, z, qx, qy, qz, qw, vx, vy, vz, yawRate,
                    gear, steering, throttle, brake, handbrake,
                )
            )
            count++
            if (count >= CHUNK_SAMPLES) takeChunk()?.let(::enqueue)
        }
    }

    private fun resetChunk() {
        rows.setLength(0)
        count = 0
        idleRun = 0
    }

    /** Kilit altinda cagrilir. Parca cok kisaysa atar ve null doner. */
    private fun takeChunk(): String? {
        val samples = count
        val trackId = track
        if (samples < MIN_CHUNK_SAMPLES || trackId == null) {
            resetChunk()
            return null
        }
        val csv = HEADER + rows.toString()
        val startClock = firstClock
        val endClock = lastClock
        resetChunk()

        val gz = ByteArrayOutputStream(csv.length / 3)
        GZIPOutputStream(gz).use { it.write(csv.toByteArray(Charsets.UTF_8)) }
        return JSONObject().apply {
            put("schema", SCHEMA)
            put("track", trackId)
            put("samples", samples)
            put("startClock", startClock.toDouble())
            put("endClock", endClock.toDouble())
            put("app", BuildConfig.VERSION_NAME)
            put("csvGz", Base64.encodeToString(gz.toByteArray(), Base64.NO_WRAP))
        }.toString()
    }

    private fun enqueue(body: String) {
        val generation = discardGeneration.get()
        uploader.execute {
            if (generation == discardGeneration.get()) upload(body, generation)
        }
    }

    private fun upload(body: String, generation: Long) {
        if (SystemClock.elapsedRealtime() < pausedUntilMs) return
        val session = runCatching { SessionStore(context).load() }.getOrNull() ?: return
        val base = baseUrl() ?: return
        repeat(2) { attempt ->
            if (generation != discardGeneration.get()) return
            val done = runCatching {
                val request = Request.Builder()
                    .url("${base.trimEnd('/')}/v1/training/chunks")
                    .header("Authorization", "Bearer ${session.accessToken}")
                    .post(body.toRequestBody(JSON))
                    .build()
                val call = http.newCall(request)
                activeUpload = call
                try {
                    if (generation != discardGeneration.get()) {
                        call.cancel()
                        return@runCatching true
                    }
                    call.execute().use { response ->
                        when {
                            response.isSuccessful -> true
                            response.code == 503 -> { pause(PAUSE_DISABLED_MS); true }
                            response.code == 429 -> { pause(PAUSE_QUOTA_MS); true }
                            response.code == 401 || response.code == 403 -> { enabled = false; true }
                            response.code in 400..499 -> {
                                Log.w(TAG, "training chunk rejected: ${response.code}")
                                true
                            }
                            else -> false
                        }
                    }
                } finally {
                    if (activeUpload === call) activeUpload = null
                }
            }.getOrElse {
                Log.w(TAG, "training upload failed: ${it.message}")
                false
            }
            if (done) return
            if (attempt == 0) Thread.sleep(10_000L)
        }
    }

    private fun pause(ms: Long) {
        pausedUntilMs = SystemClock.elapsedRealtime() + ms
        uploader.queue.clear()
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
        const val TAG = "MadPlusTraining"
        const val SCHEMA = 1
        const val CHUNK_SAMPLES = 600          // ~30 sn (paketler ~20 Hz)
        const val MIN_CHUNK_SAMPLES = 100      // 5 sn'den kisa parcalar atilir
        const val IDLE_SPEED_MS = 1f           // m/s
        const val IDLE_SAMPLES_KEPT = 40       // ~2 sn durma tutulur (kalkis/viraj), sonrasi atilir
        const val MAX_PENDING_CHUNKS = 20
        const val PAUSE_DISABLED_MS = 30 * 60 * 1000L
        const val PAUSE_QUOTA_MS = 60 * 60 * 1000L
        const val HEADER =
            "t,x,y,z,qx,qy,qz,qw,vx,vy,vz,yaw_rate,gear,steering,throttle,brake,handbrake\n"
        const val ROW_FORMAT =
            "%.3f,%.3f,%.3f,%.3f,%.4f,%.4f,%.4f,%.4f,%.3f,%.3f,%.3f,%.4f,%d,%.3f,%.3f,%.3f,%.3f\n"
        val JSON = "application/json".toMediaType()
        val http: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
