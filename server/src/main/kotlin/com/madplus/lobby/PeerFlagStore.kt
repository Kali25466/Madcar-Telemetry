package com.madplus.lobby

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.mongodb.client.MongoClients
import com.mongodb.client.model.Filters
import com.mongodb.client.model.IndexOptions
import com.mongodb.client.model.Indexes
import com.mongodb.client.model.UpdateOptions
import com.mongodb.client.model.Updates
import java.util.Date

/**
 * Mad+ kullanicilarinin oyunlarinda gordugu, baska oyuncularin (Mad+ kullanmayanlar dahil)
 * anormal hiz / isinlanma gozlemleri. Her gozlem bir (gozlemci hesap, hedef oyuncu, oda) uclusu icin tutulur.
 * Rapora yalnizca en az MIN_OBSERVERS farkli gozlemci hesabin ayni oyuncuyu isaretledigi kayitlar girer.
 */
internal data class ValidatedPeerFlag(
    val targetPlayerId: String,
    val targetNick: String,
    val roomCode: String,
    val trackId: String?,
    val carId: Int?,
    val teleports: Int,
    val speedEpisodes: Int,
    val maxSpeedMs: Double,
)

internal object PeerFlagValidator {
    fun parse(raw: String): ValidatedPeerFlag = try {
        require(raw.length <= 4_096) { "Peer flag request is too large" }
        val o = JsonParser.parseString(raw).asJsonObject
        fun str(name: String): String? =
            o.get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
        fun num(name: String): Double? =
            o.get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble
                ?.takeIf { it.isFinite() }
        val target = str("targetPlayerId")?.trim().orEmpty()
        require(target.length in 1..64) { "targetPlayerId is required" }
        val nick = str("targetNick")?.trim().orEmpty().take(40)
        val room = str("roomCode")?.trim().orEmpty().take(32)
        val track = str("trackId")?.takeIf { it.matches(Regex("[a-z0-9-]{1,64}")) }
        val carId = num("carId")?.toInt()
        val teleports = (num("teleports") ?: 0.0).toInt().coerceIn(0, 10_000)
        val speedEpisodes = (num("speedEpisodes") ?: 0.0).toInt().coerceIn(0, 10_000)
        val maxSpeed = (num("maxSpeedMs") ?: 0.0).coerceIn(0.0, 100_000.0)
        require(teleports >= PeerFlagStore.MIN_TELEPORTS || speedEpisodes >= PeerFlagStore.MIN_SPEED_EPISODES) {
            "Observation is below the reporting threshold"
        }
        ValidatedPeerFlag(target, nick, room, track, carId, teleports, speedEpisodes, maxSpeed)
    } catch (error: IllegalArgumentException) {
        throw error
    } catch (error: com.google.gson.JsonParseException) {
        throw IllegalArgumentException("Invalid peer flag JSON", error)
    } catch (error: IllegalStateException) {
        throw IllegalArgumentException("Invalid peer flag structure", error)
    }
}

class PeerFlagStore private constructor(mongoUri: String?, dbName: String) {
    private val collection = mongoUri?.let {
        MongoClients.create(it).getDatabase(dbName).getCollection("peer_flags")
    }

    val available: Boolean = collection != null

    init {
        collection?.createIndex(
            Indexes.ascending("observerAccountId", "targetPlayerId", "roomCode"),
            IndexOptions().unique(true),
        )
        collection?.createIndex(Indexes.ascending("targetPlayerId", "updatedAt"))
    }

    fun submit(observerAccountId: String, raw: String): Boolean {
        val c = collection ?: error("Peer flag storage is not configured")
        val flag = PeerFlagValidator.parse(raw)
        val dayAgo = Date(System.currentTimeMillis() - 24L * 60 * 60 * 1000)
        val recent = c.countDocuments(
            Filters.and(
                Filters.eq("observerAccountId", observerAccountId),
                Filters.gt("updatedAt", dayAgo),
            ),
        )
        require(recent < MAX_PER_OBSERVER_PER_DAY) { "Too many peer observations today" }
        val identity = Filters.and(
            Filters.eq("observerAccountId", observerAccountId),
            Filters.eq("targetPlayerId", flag.targetPlayerId),
            Filters.eq("roomCode", flag.roomCode),
        )
        val updates = mutableListOf(
            Updates.set("targetNick", flag.targetNick),
            Updates.set("updatedAt", Date()),
            Updates.max("teleports", flag.teleports),
            Updates.max("speedEpisodes", flag.speedEpisodes),
            Updates.max("maxSpeedMs", flag.maxSpeedMs),
            Updates.setOnInsert("firstSeenAt", Date()),
        )
        flag.trackId?.let { updates += Updates.set("trackId", it) }
        flag.carId?.let { updates += Updates.set("carId", it) }
        c.updateOne(identity, Updates.combine(updates), UpdateOptions().upsert(true))
        return true
    }

    /** Haftalik rapor: >= MIN_OBSERVERS farkli gozlemcinin isaretledigi oyuncular. */
    internal fun reportEntries(sinceMs: Long): JsonArray {
        val c = collection ?: return JsonArray()
        val rows = c.find(Filters.gte("updatedAt", Date(sinceMs))).toList()
        val out = JsonArray()
        rows.groupBy { it.getString("targetPlayerId") }.forEach { (target, group) ->
            if (target == null) return@forEach
            val observers = group.mapNotNull { it.getString("observerAccountId") }.toSet()
            if (observers.size < MIN_OBSERVERS) return@forEach
            out.add(
                JsonObject().apply {
                    addProperty("playerId", target)
                    addProperty(
                        "nick",
                        group.mapNotNull { it.getString("targetNick")?.takeIf(String::isNotBlank) }
                            .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: "",
                    )
                    addProperty("observers", observers.size)
                    addProperty("rooms", group.mapNotNull { it.getString("roomCode") }.toSet().size)
                    addProperty("teleports", group.sumOf { (it.get("teleports") as? Number)?.toInt() ?: 0 })
                    addProperty("speedEpisodes", group.sumOf { (it.get("speedEpisodes") as? Number)?.toInt() ?: 0 })
                    addProperty("maxSpeedMs", group.maxOf { (it.get("maxSpeedMs") as? Number)?.toDouble() ?: 0.0 })
                    add(
                        "tracks",
                        JsonArray().apply {
                            group.mapNotNull { it.getString("trackId") }.toSet().forEach { add(it) }
                        },
                    )
                    addProperty("lastSeenAt", group.maxOf { it.getDate("updatedAt")?.time ?: 0L })
                },
            )
        }
        return out
    }

    companion object {
        const val MIN_OBSERVERS = 2
        const val MIN_TELEPORTS = 3
        const val MIN_SPEED_EPISODES = 2
        const val MAX_PER_OBSERVER_PER_DAY = 100L

        fun fromEnvironment() = PeerFlagStore(
            mongoUri = System.getenv("MONGO_URI")?.takeIf { it.isNotBlank() },
            dbName = System.getenv("MONGO_DB_NAME")?.takeIf { it.isNotBlank() } ?: "madplus",
        )
    }
}
