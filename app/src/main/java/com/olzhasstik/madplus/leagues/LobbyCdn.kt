package com.olzhasstik.madplus.leagues

import android.content.Context
import com.olzhasstik.madplus.BuildConfig
import com.olzhasstik.madplus.account.LobbyRealtimeConfig
import java.net.URLEncoder






object LobbyCdn {
    fun proxied(context: Context, url: String?): String? {
        if (url.isNullOrBlank() || !url.startsWith("https://cdn.discordapp.com/")) return url
        val base = (LobbyRealtimeConfig.load(context).websocketBaseUrl
            .trim()
            .takeIf { it.isNotEmpty() }
            ?: BuildConfig.DEFAULT_LOBBY_URL)
            .takeIf { it.isNotBlank() }
            ?.replaceFirst("wss://", "https://", ignoreCase = true)
            ?.replaceFirst("ws://", "http://", ignoreCase = true)
            ?.trimEnd('/')
            ?: return url
        return "$base/v1/cdn?u=" + URLEncoder.encode(url, "UTF-8")
    }
}
