package com.madplus.lobby

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.mongodb.MongoWriteException
import com.mongodb.client.MongoClients
import com.mongodb.client.MongoCollection
import com.mongodb.client.model.Filters
import com.mongodb.client.model.IndexOptions
import com.mongodb.client.model.Indexes
import com.mongodb.client.model.UpdateOptions
import com.mongodb.client.model.Updates
import org.bson.Document

class AccountDataStore private constructor(
    private val collection: MongoCollection<Document>?,
) {
    val available: Boolean get() = collection != null

    init {
        collection?.createIndex(Indexes.ascending("accountId"), IndexOptions().unique(true))
    }

    /** Hesap yedegi senkronlamis (Discord girisli) hesap sayisi. */
    fun count(): Long = collection?.countDocuments() ?: 0L

    fun sync(
        accountId: String,
        raw: String,
        legacyPersonalBests: List<RecoverableSessionLap> = emptyList(),
    ): String {
        require(raw.length <= MAX_PAYLOAD_CHARS) { "Account data payload is too large" }
        val submitted = AccountDataPayload.parse(raw)
        val incoming = AccountDataPayload.parse(
            JsonObject().apply {
                add("profile", submitted.profile)
                add("personalBests", JsonArray().apply {
                    submitted.personalBests.forEach(::add)
                    legacyPersonalBests.forEach { record ->
                        add(
                            JsonObject().apply {
                                addProperty("trackId", record.trackId)
                                addProperty("driverName", record.driverName.take(32).ifBlank { "Driver" })
                                add("driverNumber", null)
                                addProperty("timeMillis", record.lapTimeMs)
                                addProperty("isWorldRecord", false)
                            },
                        )
                    }
                })
                add("sessions", submitted.sessions)
            }.toString(),
        ).withAccount(accountId)
        val records = collection ?: error("Account recovery storage is not configured")

        repeat(MAX_RETRIES) {
            val current = records.find(Filters.eq("accountId", accountId)).first()
            val revision = (current?.get("revision") as? Number)?.toLong() ?: 0L
            val existing = current?.get("data", Document::class.java)
                ?.toJson()
                ?.let(AccountDataPayload::parse)
                ?: AccountDataSnapshot.empty()
            val merged = mergeAccountData(existing, incoming)
            val documentData = Document.parse(merged.toJson())

            if (current == null) {
                try {
                    records.insertOne(
                        Document("accountId", accountId)
                            .append("revision", 1L)
                            .append("data", documentData),
                    )
                    return merged.toJson()
                } catch (error: MongoWriteException) {
                    if (error.error.code != DUPLICATE_KEY) throw error
                }
            } else {
                val result = records.updateOne(
                    Filters.and(
                        Filters.eq("accountId", accountId),
                        Filters.eq("revision", revision),
                    ),
                    Updates.combine(
                        Updates.set("data", documentData),
                        Updates.set("revision", revision + 1),
                    ),
                    UpdateOptions(),
                )
                if (result.modifiedCount == 1L) return merged.toJson()
            }
        }
        error("Account data changed concurrently; retry the sync")
    }

    companion object {
        private const val MAX_PAYLOAD_CHARS = 1_000_000
        private const val MAX_RETRIES = 8
        private const val DUPLICATE_KEY = 11000

        fun fromEnvironment(): AccountDataStore {
            val uri = System.getenv("MONGO_URI")?.takeIf { it.isNotBlank() } ?: return AccountDataStore(null)
            val database = System.getenv("MONGO_DB_NAME")?.takeIf { it.isNotBlank() } ?: "madplus"
            val collection = MongoClients.create(uri)
                .getDatabase(database)
                .getCollection("discord_account_data")
            return AccountDataStore(collection)
        }
    }
}

internal data class AccountDataSnapshot(
    val profile: JsonObject?,
    val personalBests: JsonArray,
    val sessions: JsonArray,
) {
    fun withAccount(accountId: String) = copy(
        sessions = JsonArray().apply {
            sessions.forEach { element ->
                add(element.asJsonObject.deepCopy().apply { addProperty("accountId", accountId) })
            }
        },
    )

    fun toJson(): String = JsonObject().apply {
        add("profile", profile)
        add("personalBests", personalBests)
        add("sessions", sessions)
    }.toString()

    companion object {
        fun empty() = AccountDataSnapshot(null, JsonArray(), JsonArray())
    }
}

internal object AccountDataPayload {
    fun parse(raw: String): AccountDataSnapshot {
        val root = JsonParser.parseString(raw)
        require(root.isJsonObject) { "Account data must be a JSON object" }
        val json = root.asJsonObject
        return AccountDataSnapshot(
            profile = json.get("profile")?.takeUnless(JsonElement::isJsonNull)?.let(::parseProfile),
            personalBests = parseRecords(json.get("personalBests")),
            sessions = parseSessions(json.get("sessions")),
        )
    }

    private fun parseProfile(element: JsonElement): JsonObject {
        require(element.isJsonObject) { "Invalid driver profile" }
        val profile = element.asJsonObject
        val name = string(profile, "inGameName", 2, 32)
        val number = integer(profile, "racingNumber", 1, 999)
        val nationality = profile.get("nationality")
            ?.takeUnless(JsonElement::isJsonNull)
            ?.let { it.asString.trim().takeIf(String::isNotEmpty) }
        require(nationality == null || nationality.matches(Regex("[A-Z]{2}"))) {
            "Invalid nationality"
        }
        return JsonObject().apply {
            addProperty("inGameName", name)
            addProperty("racingNumber", number)
            if (nationality == null) add("nationality", null) else addProperty("nationality", nationality)
        }
    }

    private fun parseRecords(element: JsonElement?): JsonArray {
        if (element == null || element.isJsonNull) return JsonArray()
        require(element.isJsonArray && element.asJsonArray.size() <= MAX_PERSONAL_BESTS) {
            "Invalid personal best list"
        }
        val bestByTrack = linkedMapOf<String, JsonObject>()
        element.asJsonArray.forEach { item ->
            require(item.isJsonObject) { "Invalid personal best" }
            val record = item.asJsonObject
            val trackId = string(record, "trackId", 1, 64)
            require(trackId.matches(TRACK_ID)) { "Invalid track id" }
            val name = string(record, "driverName", 1, 32)
            val number = optionalInteger(record, "driverNumber", 1, 999)
            val time = long(record, "timeMillis", 1, MAX_LAP_MS)
            val normalized = JsonObject().apply {
                addProperty("trackId", trackId)
                addProperty("driverName", name)
                if (number == null) add("driverNumber", null) else addProperty("driverNumber", number)
                addProperty("timeMillis", time)
                addProperty("isWorldRecord", false)
            }
            val previous = bestByTrack[trackId]
            if (previous == null || time < previous.get("timeMillis").asLong) {
                bestByTrack[trackId] = normalized
            }
        }
        return JsonArray().apply { bestByTrack.values.forEach(::add) }
    }

    private fun parseSessions(element: JsonElement?): JsonArray {
        if (element == null || element.isJsonNull) return JsonArray()
        require(element.isJsonArray && element.asJsonArray.size() <= MAX_SESSIONS) {
            "Invalid session history"
        }
        val byId = linkedMapOf<Long, JsonObject>()
        element.asJsonArray.forEach { item ->
            require(item.isJsonObject) { "Invalid driving session" }
            val session = item.asJsonObject
            val id = long(session, "id", 1, Long.MAX_VALUE)
            val startedAt = long(session, "startedAt", 0, Long.MAX_VALUE)
            val endedAt = long(session, "endedAt", startedAt, Long.MAX_VALUE)
            val trackId = optionalString(session, "trackId", 1, 64)
            require(trackId == null || trackId.matches(TRACK_ID)) { "Invalid track id" }
            val accountId = optionalString(session, "accountId", 9, 96)
            require(accountId == null || accountId.matches(DISCORD_ACCOUNT_ID)) { "Invalid session account" }
            val carId = optionalInteger(session, "carId", 0, 999)
            val laps = session.get("laps")
            require(laps != null && laps.isJsonArray && laps.asJsonArray.size() <= MAX_LAPS_PER_SESSION) {
                "Invalid session laps"
            }
            val lapTimes = JsonArray()
            laps.asJsonArray.forEach { lap ->
                val time = parseLong(lap, "lap time")
                require(time in 1..MAX_LAP_MS) { "Invalid lap time" }
                lapTimes.add(time)
            }
            val pbBefore = optionalLong(session, "pbBeforeMs", 1, MAX_LAP_MS)
            val throttle = optionalInteger(session, "fullThrottlePct", 0, 100)
            val braking = optionalInteger(session, "brakingPct", 0, 100)
            val normalized = JsonObject().apply {
                addProperty("id", id)
                if (trackId == null) add("trackId", null) else addProperty("trackId", trackId)
                addProperty("startedAt", startedAt)
                addProperty("endedAt", endedAt)
                if (carId == null) add("carId", null) else addProperty("carId", carId)
                add("laps", lapTimes)
                if (pbBefore == null) add("pbBeforeMs", null) else addProperty("pbBeforeMs", pbBefore)
                if (throttle == null) add("fullThrottlePct", null) else addProperty("fullThrottlePct", throttle)
                if (braking == null) add("brakingPct", null) else addProperty("brakingPct", braking)
                if (accountId == null) add("accountId", null) else addProperty("accountId", accountId)
            }
            val previous = byId[id]
            if (previous == null || endedAt >= previous.get("endedAt").asLong) byId[id] = normalized
        }
        return JsonArray().apply {
            byId.values.sortedByDescending { it.get("endedAt").asLong }
                .take(MAX_SESSIONS)
                .forEach(::add)
        }
    }

    private fun string(json: JsonObject, key: String, min: Int, max: Int): String {
        val value = json.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
            ?.asString?.trim()
            ?: throw IllegalArgumentException("$key is required")
        require(value.length in min..max) { "Invalid $key" }
        return value
    }

    private fun optionalString(json: JsonObject, key: String, min: Int, max: Int): String? =
        json.get(key)?.takeUnless(JsonElement::isJsonNull)?.let {
            require(it.isJsonPrimitive && it.asJsonPrimitive.isString) { "Invalid $key" }
            it.asString.trim().takeIf(String::isNotEmpty)?.also {
                require(it.length in min..max) { "Invalid $key" }
            }
        }

    private fun integer(json: JsonObject, key: String, min: Int, max: Int): Int {
        val value = long(json, key, min.toLong(), max.toLong())
        return value.toInt()
    }

    private fun optionalInteger(json: JsonObject, key: String, min: Int, max: Int): Int? =
        json.get(key)?.takeUnless(JsonElement::isJsonNull)?.let {
            parseLong(it, key).also { value -> require(value in min.toLong()..max.toLong()) { "Invalid $key" } }
                .toInt()
        }

    private fun optionalLong(json: JsonObject, key: String, min: Long, max: Long): Long? =
        json.get(key)?.takeUnless(JsonElement::isJsonNull)?.let {
            parseLong(it, key).also { value -> require(value in min..max) { "Invalid $key" } }
        }

    private fun long(json: JsonObject, key: String, min: Long, max: Long): Long {
        val element = json.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
            ?: throw IllegalArgumentException("$key is required")
        val value = parseLong(element, key)
        require(value in min..max) { "Invalid $key" }
        return value
    }

    private fun parseLong(element: JsonElement, key: String): Long {
        require(element.isJsonPrimitive && element.asJsonPrimitive.isNumber) { "Invalid $key" }
        return element.asString.toLongOrNull() ?: throw IllegalArgumentException("Invalid $key")
    }

    private const val MAX_PERSONAL_BESTS = 200
    private const val MAX_SESSIONS = 20
    private const val MAX_LAPS_PER_SESSION = 500
    private const val MAX_LAP_MS = 3_600_000L
    private val TRACK_ID = Regex("[a-zA-Z0-9][a-zA-Z0-9_-]{0,63}")
    private val DISCORD_ACCOUNT_ID = Regex("discord:[0-9]{5,25}")
}

internal fun mergeAccountData(
    existing: AccountDataSnapshot,
    incoming: AccountDataSnapshot,
): AccountDataSnapshot {
    val profile = existing.profile ?: incoming.profile
    val bests = linkedMapOf<String, JsonObject>()
    (existing.personalBests + incoming.personalBests).forEach { item ->
        val record = item.asJsonObject
        val trackId = record.get("trackId").asString
        val current = bests[trackId]
        if (current == null || record.get("timeMillis").asLong < current.get("timeMillis").asLong) {
            bests[trackId] = record.deepCopy()
        }
    }
    val sessions = linkedMapOf<Long, JsonObject>()
    (existing.sessions + incoming.sessions).forEach { item ->
        val session = item.asJsonObject
        val id = session.get("id").asLong
        val current = sessions[id]
        if (current == null || session.get("endedAt").asLong >= current.get("endedAt").asLong) {
            sessions[id] = session.deepCopy()
        }
    }
    return AccountDataSnapshot(
        profile = profile?.deepCopy(),
        personalBests = JsonArray().apply {
            bests.values.sortedBy { it.get("timeMillis").asLong }
                .take(200)
                .sortedBy { it.get("trackId").asString }
                .forEach(::add)
        },
        sessions = JsonArray().apply {
            sessions.values.sortedByDescending { it.get("endedAt").asLong }
                .take(20)
                .forEach(::add)
        },
    )
}
