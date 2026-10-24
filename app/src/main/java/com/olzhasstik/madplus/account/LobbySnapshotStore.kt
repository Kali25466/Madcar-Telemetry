package com.olzhasstik.madplus.account

import android.content.Context
import com.google.gson.Gson

interface LobbySnapshotStore {
    fun load(lobbyId: String): LobbySnapshot?
    fun save(snapshot: LobbySnapshot)
    fun clear(lobbyId: String)
}

class SharedPreferencesLobbySnapshotStore(context: Context) : LobbySnapshotStore {
    private val preferences = context.applicationContext.getSharedPreferences(
        "madplus_lobby_authority",
        Context.MODE_PRIVATE,
    )
    private val gson = Gson()

    override fun load(lobbyId: String): LobbySnapshot? =
        preferences.getString(key(lobbyId), null)
            ?.let { runCatching { gson.fromJson(it, LobbySnapshot::class.java) }.getOrNull() }

    override fun save(snapshot: LobbySnapshot) {
        preferences.edit().putString(key(snapshot.lobbyId), gson.toJson(snapshot)).apply()
    }

    override fun clear(lobbyId: String) {
        preferences.edit().remove(key(lobbyId)).apply()
    }

    private fun key(lobbyId: String): String = "snapshot_$lobbyId"
}
