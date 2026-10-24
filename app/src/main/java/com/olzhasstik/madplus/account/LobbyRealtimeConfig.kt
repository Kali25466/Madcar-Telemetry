package com.olzhasstik.madplus.account

import android.content.Context
import com.google.gson.Gson


data class IceServerConfig(
    val urls: List<String>,
    val username: String? = null,
    val credential: String? = null,
)

data class LobbyRealtimeConfig(
    val websocketBaseUrl: String,
    
    val stewardKey: String = "",
    val iceServers: List<IceServerConfig> = defaultIceServers(),
) {
    val isConfigured: Boolean
        get() = websocketBaseUrl.isValidWebSocketBaseUrl()

    fun endpoint(lobbyCode: String): String {
        val base = websocketBaseUrl.trim().removeSuffix("/")
            .replaceFirst("https://", "wss://", ignoreCase = true)
            .replaceFirst("http://", "ws://", ignoreCase = true)
        return "$base/v1/lobbies/${lobbyCode.trim().uppercase()}/ws"
    }

    companion object {
        private const val PREFS = "madplus_realtime"
        private const val ENDPOINT = "websocket_base_url"
        private const val STEWARD_KEY = "steward_key"
        private const val ICE_SERVERS = "ice_servers"

        fun load(context: Context): LobbyRealtimeConfig {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return LobbyRealtimeConfig(
                websocketBaseUrl = prefs.getString(ENDPOINT, "").orEmpty(),
                stewardKey = prefs.getString(STEWARD_KEY, "").orEmpty(),
                iceServers = prefs.getString(ICE_SERVERS, null)?.let {
                    runCatching { Gson().fromJson(it, Array<IceServerConfig>::class.java).toList() }.getOrNull()
                } ?: defaultIceServers(),
            )
        }

        fun save(context: Context, config: LobbyRealtimeConfig) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(ENDPOINT, config.websocketBaseUrl)
                .putString(STEWARD_KEY, config.stewardKey)
                .putString(ICE_SERVERS, Gson().toJson(config.iceServers))
                .apply()
            
            LobbyAccessTokens.clear(context)
        }

        private fun defaultIceServers(): List<IceServerConfig> = listOf(
            IceServerConfig(listOf("stun:stun.l.google.com:19302")),
        )
    }
}

private fun String.isValidWebSocketBaseUrl(): Boolean =
    startsWith("ws://", ignoreCase = true) ||
        startsWith("wss://", ignoreCase = true) ||
        startsWith("http://", ignoreCase = true) ||
        startsWith("https://", ignoreCase = true)
