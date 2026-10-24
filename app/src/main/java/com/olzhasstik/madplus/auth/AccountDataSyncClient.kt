package com.olzhasstik.madplus.auth

import android.content.Context
import android.util.Log
import com.olzhasstik.madplus.BuildConfig
import com.olzhasstik.madplus.account.LobbyRealtimeConfig
import com.olzhasstik.madplus.hub.data.DrivingSession
import com.olzhasstik.madplus.hub.data.SessionHistory
import com.olzhasstik.madplus.hub.data.TrackRecord
import com.olzhasstik.madplus.hub.data.TrackRecordsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AccountDataSyncResult(
    val session: MadPlusSession,
    val personalBests: List<TrackRecord>,
    val sessions: List<DrivingSession>,
)

class AccountDataSyncClient(
    private val baseUrl: String,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
) {
    private val json = "application/json; charset=utf-8".toMediaType()

    suspend fun sync(
        session: MadPlusSession,
        personalBests: List<TrackRecord>,
        sessions: List<DrivingSession>,
    ): AccountDataSyncResult = withContext(Dispatchers.IO) {
        val profile = session.inGameName?.takeIf { it.isNotBlank() }?.let { name ->
            JSONObject()
                .put("inGameName", name)
                .put("racingNumber", session.racingNumber)
                .put("nationality", session.nationality)
        }
        val requestData = JSONObject()
            .put("profile", profile ?: JSONObject.NULL)
            .put("personalBests", JSONArray().apply {
                personalBests.take(MAX_PERSONAL_BESTS).forEach { record ->
                    put(
                        JSONObject()
                            .put("trackId", record.trackId)
                            .put("driverName", record.driverName)
                            .put("driverNumber", record.driverNumber)
                            .put("timeMillis", record.timeMillis)
                            .put("isWorldRecord", false),
                    )
                }
            })
            .put("sessions", JSONArray().apply {
                sessions.take(MAX_SESSIONS).forEach { put(it.toJson()) }
            })
            .toString()
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/v1/me/sync")
            .header("Authorization", "Bearer ${session.accessToken}")
            .post(requestData.toRequestBody(json))
            .build()

        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = runCatching { JSONObject(text).optString("error") }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?: "Account sync failed (${response.code})"
                throw AuthException(message)
            }
            val result = JSONObject(text)
            val remoteProfile = result.optJSONObject("profile")
            val mergedSession = if (remoteProfile == null) session else session.copy(
                inGameName = remoteProfile.getString("inGameName"),
                racingNumber = remoteProfile.getInt("racingNumber"),
                nationality = remoteProfile.optString("nationality")
                    .takeIf { it.isNotBlank() && it != "null" },
            )
            val recordsJson = result.optJSONArray("personalBests") ?: JSONArray()
            val records = List(recordsJson.length()) { index ->
                val item = recordsJson.getJSONObject(index)
                TrackRecord(
                    trackId = item.getString("trackId"),
                    driverName = item.getString("driverName"),
                    driverNumber = if (item.isNull("driverNumber")) null else item.getInt("driverNumber"),
                    timeMillis = item.getLong("timeMillis"),
                    isWorldRecord = false,
                )
            }
            val sessionsJson = result.optJSONArray("sessions") ?: JSONArray()
            val mergedSessions = List(sessionsJson.length()) { index ->
                DrivingSession.fromJson(sessionsJson.getJSONObject(index))
            }
            AccountDataSyncResult(mergedSession, records, mergedSessions)
        }
    }

    private companion object {
        const val MAX_PERSONAL_BESTS = 200
        const val MAX_SESSIONS = 20
    }
}

object AccountDataSync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var pendingUpload: Job? = null

    suspend fun sync(context: Context, session: MadPlusSession): MadPlusSession {
        val appContext = context.applicationContext
        val baseUrl = lobbyBaseUrl(appContext)
            ?: throw AuthException("Lobby server URL is not set")
        val records = TrackRecordsStore(appContext)
        val history = SessionHistory(appContext)
        val result = AccountDataSyncClient(baseUrl).sync(
            session,
            records.personalBests(session.accountId),
            history.forAccount(session.accountId),
        )
        records.replacePersonalBests(session.accountId, result.personalBests)
        history.merge(session.accountId, result.sessions)
        return result.session
    }

    fun schedule(context: Context) {
        val appContext = context.applicationContext
        synchronized(lock) {
            pendingUpload?.cancel()
            pendingUpload = scope.launch {
                delay(1_500)
                val store = SessionStore(appContext)
                val session = store.load()?.takeUnless { it.isExpired } ?: return@launch
                try {
                    val updated = sync(appContext, session)
                    if (store.load()?.accessToken == session.accessToken) store.save(updated)
                } catch (error: Exception) {
                    Log.w(TAG, "Background account sync failed", error)
                }
            }
        }
    }

    private fun lobbyBaseUrl(context: Context): String? =
        (LobbyRealtimeConfig.load(context).websocketBaseUrl
            .trim()
            .takeIf { it.isNotEmpty() }
            ?: BuildConfig.DEFAULT_LOBBY_URL)
            .takeIf { it.isNotBlank() }
            ?.replaceFirst("wss://", "https://", ignoreCase = true)
            ?.replaceFirst("ws://", "http://", ignoreCase = true)

    private const val TAG = "AccountDataSync"
}
