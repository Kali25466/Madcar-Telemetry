package com.madplus.lobby

import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.madplus.lobby.FlagState.*
import java.util.UUID

enum class MessageType {
    JOIN, SNAPSHOT, FLAG_COMMAND, ASSIGN_SAFETY_CAR, FLAG_STATE,
    AUTHORITY_EVENT, TELEMETRY, SIGNAL, PING, ERROR
}
enum class FlagCommand { DEPLOY, ENDING, CONTROL, GREEN, RED }
enum class FlagState { NONE, DEPLOYED, ENDING, CONTROL, GREEN, RED }

data class Envelope(
    val type: MessageType,
    val lobbyId: String = "",
    val eventId: String = UUID.randomUUID().toString(),
    val version: Long = 0L,
    val issuedAt: Long = System.currentTimeMillis(),
    val accountId: String? = null,
    val role: String? = null,
    val payload: String? = null,
)

data class JoinPayload(val lobbyCode: String, val accountId: String, val accessToken: String)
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
data class SnapshotPayload(
    val lobbyId: String,
    val state: FlagState,
    val version: Long,
    val serverTime: Long,
    val assignedSafetyCarAccountId: String?,
)
data class ErrorPayload(val code: String, val message: String)

object ProtocolJson {
    @PublishedApi
    internal val gson = Gson()
    fun decode(raw: String): Envelope =
        try {
            gson.fromJson(raw, Envelope::class.java) ?: error("Empty message")
        } catch (error: JsonParseException) {
            throw IllegalArgumentException("Invalid realtime message", error)
        }
    fun encode(envelope: Envelope): String = gson.toJson(envelope)
    fun encodePayload(value: Any): String = gson.toJson(value)
    inline fun <reified T> payload(envelope: Envelope): T =
        envelope.payload?.let { gson.fromJson(it, T::class.java) }
            ?: error("Missing message payload")
}
