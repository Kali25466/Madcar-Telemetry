package com.olzhasstik.madplus.carreport

import android.content.Context
import android.util.Base64
import com.olzhasstik.madplus.BuildConfig
import com.olzhasstik.madplus.account.LobbyRealtimeConfig
import com.olzhasstik.madplus.auth.SessionStore
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Sends the user-approved screenshot of a car that is missing from the catalog.
 * Called only after the user pressed Submit; blocking, so run it off the main thread.
 */
object CarReportClient {
    private val http = OkHttpClient.Builder()
        .callTimeout(30, TimeUnit.SECONDS)
        .build()
    private val JSON = "application/json; charset=utf-8".toMediaType()

    fun submit(context: Context, carId: Int, jpeg: ByteArray): Result<Unit> = runCatching {
        val appContext = context.applicationContext
        val session = SessionStore(appContext).load()
            ?: throw IllegalStateException("Sign in with Discord in Mad+ first")
        val body = JSONObject()
            .put("carId", carId)
            .put("image", Base64.encodeToString(jpeg, Base64.NO_WRAP))
            .toString()
        val request = Request.Builder()
            .url("${baseUrl(appContext)}/v1/cars/submissions")
            .header("Authorization", "Bearer ${session.accessToken}")
            .post(body.toRequestBody(JSON))
            .build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = runCatching { JSONObject(text).optString("error") }.getOrNull().orEmpty()
                throw IllegalStateException(message.ifBlank { "Upload failed (${response.code})" })
            }
        }
    }

    private fun baseUrl(context: Context): String =
        (
            LobbyRealtimeConfig.load(context).websocketBaseUrl
                .trim()
                .takeIf { it.isNotEmpty() }
                ?: BuildConfig.DEFAULT_LOBBY_URL
            )
            .replaceFirst("wss://", "https://", ignoreCase = true)
            .replaceFirst("ws://", "http://", ignoreCase = true)
            .trimEnd('/')
}
