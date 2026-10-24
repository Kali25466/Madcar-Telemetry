package com.olzhasstik.madplus.account

import com.google.gson.Gson
import com.google.gson.JsonParseException
import java.util.UUID

enum class LobbyRealtimeMessageType {
    JOIN, SNAPSHOT, FLAG_COMMAND, ASSIGN_SAFETY_CAR, FLAG_STATE,
    AUTHORITY_EVENT, TELEMETRY, SIGNAL, PING, PONG, ERROR
}

data class LobbyRealtimeEnvelope(
    val type: LobbyRealtimeMessageType,
    val lobbyId: String,
    val eventId: String = UUID.randomUUID().toString(),
    val version: Long = 0L,
    val issuedAt: Long = System.currentTimeMillis(),
    val accountId: String? = null,
    val role: String? = null,
    val payload: String? = null,
)

data class LobbyJoinPayload(
    val lobbyCode: String,
    val accountId: String,
    val accessToken: String,
)

data class FlagCommandPayload(val command: FlagCommand)
data class AssignSafetyCarPayload(val accountId: String)
data class SignalPayload(
    val fromAccountId: String,
    val toAccountId: String,
    val kind: String,
    val sdp: String? = null,
    val candidate: String? = null,
    val sdpMid: String? = null,
    val sdpMLineIndex: Int? = null,
)
data class FlagStatePayload(val state: FlagState, val serverTime: Long, val issuedBy: String)

enum class FlagCommand { DEPLOY, ENDING, CONTROL, GREEN, RED }

data class LobbySnapshotPayload(
    val lobbyId: String,
    val state: FlagState,
    val version: Long,
    val serverTime: Long,
    val assignedSafetyCarAccountId: String?,
)

object LobbyRealtimeJson {
    @PublishedApi
    internal val gson = Gson()
    fun encode(envelope: LobbyRealtimeEnvelope): String = gson.toJson(envelope)
    fun decode(raw: String): LobbyRealtimeEnvelope =
        try {
            gson.fromJson(raw, LobbyRealtimeEnvelope::class.java)
                ?: error("Empty realtime message")
        } catch (error: JsonParseException) {
            throw IllegalArgumentException("Invalid lobby realtime message", error)
        }

    inline fun <reified T> decodePayload(envelope: LobbyRealtimeEnvelope): T =
        envelope.payload?.let { gson.fromJson(it, T::class.java) }
            ?: error("Missing payload for ${envelope.type}")

    fun encodePayload(value: Any): String = gson.toJson(value)
}
