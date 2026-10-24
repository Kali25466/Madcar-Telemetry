package com.madplus.lobby

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.mongodb.MongoWriteException
import com.mongodb.client.MongoClients
import com.mongodb.client.model.Accumulators
import com.mongodb.client.model.Aggregates
import com.mongodb.client.model.Filters
import com.mongodb.client.model.IndexOptions
import com.mongodb.client.model.Indexes
import com.mongodb.client.model.Projections
import com.mongodb.client.model.Sorts
import com.mongodb.client.model.UpdateOptions
import com.mongodb.client.model.Updates
import org.bson.Document
import org.bson.conversions.Bson
import java.util.Date

internal data class ValidatedSessionLap(
    val trackId: String,
    val carId: Int,
    val carClass: String,
    val driverName: String,
    val lapTimeMs: Long,
    val modded: Boolean? = null,
)

data class RecoverableSessionLap(
    val trackId: String,
    val driverName: String,
    val lapTimeMs: Long,
)

internal object SupportedBenchmarkTracks {
    val ids = setOf(
        "istanbul-park", "monza", "spa", "suzuka", "red-bull-ring", "castellet",
        "nurburgring", "nuremberg", "portimao", "sarthe", "daytona", "imola",
        "sebring", "road-atlanta", "laguna-seca", "plymouth", "bathurst", "oval",
        "silverstone", "interlagos", "florence", "kingsdown", "barcelona", "budapest",
        "shanghai", "mexico", "melbourne", "hockenheim", "zandvoort", "montreal", "qatar",
    )

    fun contains(trackId: String): Boolean = trackId in ids
}

internal object SessionLapValidator {
    fun parse(raw: String): ValidatedSessionLap = try {
        require(raw.length <= 16_384) { "Session lap request is too large" }
        val payload = JsonParser.parseString(raw).asJsonObject
        val trackId = payload.string("trackId")
        require(trackId.matches(Regex("[a-z0-9-]{1,64}"))) { "Invalid track id" }
        require(SupportedBenchmarkTracks.contains(trackId)) {
            "Unsupported track layout"
        }
        val carId = payload.integer("carId")
        val carClass = LapTraceValidator.carClassFor(carId)
            ?: throw IllegalArgumentException("Unsupported car")
        require(payload.string("carClass") == carClass) { "Car class does not match car id" }
        val driverName = payload.string("driverName").trim().take(40)
        require(driverName.isNotEmpty()) { "Driver name is required" }
        val lapTimeMs = payload.long("lapTimeMs")
        require(lapTimeMs in 10_000L..(30 * 60 * 1_000L)) { "Invalid lap time" }
        val modded = payload.get("modded")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean
        ValidatedSessionLap(trackId, carId, carClass, driverName, lapTimeMs, modded)
    } catch (error: IllegalArgumentException) {
        throw error
    } catch (error: com.google.gson.JsonParseException) {
        throw IllegalArgumentException("Invalid session lap JSON", error)
    } catch (error: IllegalStateException) {
        throw IllegalArgumentException("Invalid session lap structure", error)
    }

    private fun JsonObject.string(name: String): String =
        get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
            ?: throw IllegalArgumentException("$name is required")

    private fun JsonObject.integer(name: String): Int {
        val value = number(name)
        require(value % 1.0 == 0.0 && value in Int.MIN_VALUE.toDouble()..Int.MAX_VALUE.toDouble()) {
            "Invalid $name"
        }
        return value.toInt()
    }

    private fun JsonObject.long(name: String): Long {
        val value = number(name)
        require(value % 1.0 == 0.0 && value in Long.MIN_VALUE.toDouble()..Long.MAX_VALUE.toDouble()) {
            "Invalid $name"
        }
        return value.toLong()
    }

    private fun JsonObject.number(name: String): Double =
        get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble
            ?.also { require(it.isFinite()) { "Invalid $name" } }
            ?: throw IllegalArgumentException("$name is required")
}

class SessionLapStore private constructor(mongoUri: String?, dbName: String) {
    private val collection = mongoUri?.let {
        MongoClients.create(it).getDatabase(dbName).getCollection("app_session_laps")
    }

    val available: Boolean = collection != null

    init {
        collection?.createIndex(
            Indexes.ascending("accountId", "trackId", "carClass"),
            IndexOptions().unique(true),
        )
        collection?.createIndex(Indexes.ascending("trackId", "carClass", "lapTimeMs"))
    }

    fun submit(accountId: String, raw: String): Boolean {
        val c = collection ?: error("Session lap storage is not configured")
        val lap = SessionLapValidator.parse(raw)
        val identity = Filters.and(
            Filters.eq("accountId", accountId),
            Filters.eq("trackId", lap.trackId),
            Filters.eq("carClass", lap.carClass),
        )
        val fasterLap = Filters.and(
            identity,
            Filters.or(
                Filters.exists("lapTimeMs", false),
                Filters.gt("lapTimeMs", lap.lapTimeMs),
            ),
            // Steward cezasi alan tur, ayni ham sureyle tekrar gonderilince eski haline donmesin.
            Filters.or(
                Filters.exists("penalizedRawMs", false),
                Filters.gt("penalizedRawMs", lap.lapTimeMs),
            ),
        )
        val updates = Updates.combine(
            Updates.set("accountId", accountId),
            Updates.set("trackId", lap.trackId),
            Updates.set("carId", lap.carId),
            Updates.set("carClass", lap.carClass),
            Updates.set("driverName", lap.driverName),
            Updates.set("lapTimeMs", lap.lapTimeMs),
            Updates.set("updatedAt", Date()),
        ).let { base ->
            if (lap.modded == null) base else Updates.combine(base, Updates.set("modded", lap.modded))
        }
        return try {
            val result = c.updateOne(fasterLap, updates, UpdateOptions().upsert(true))
            result.modifiedCount > 0 || result.upsertedId != null
        } catch (error: MongoWriteException) {
            if (error.error.code != 11000) throw error
            c.updateOne(fasterLap, updates).modifiedCount > 0
        }
    }

    fun personalBests(accountId: String): List<RecoverableSessionLap> {
        val c = collection ?: return emptyList()
        val records = mutableListOf<RecoverableSessionLap>()
        c.find(Filters.eq("accountId", accountId)).forEach { row ->
            records += RecoverableSessionLap(
                trackId = row.getString("trackId"),
                driverName = row.getString("driverName"),
                lapTimeMs = (row.get("lapTimeMs") as Number).toLong(),
            )
        }
        return records
    }

    /** Steward duzeltmesi: surucunun o pist+sinifta kayitli turunu yeni sureye ceker. */
    fun adjust(driverName: String, trackId: String, carClass: String, newLapTimeMs: Long): Int {
        val c = collection ?: error("Storage is not configured")
        val filter = Filters.and(
            Filters.eq("driverName", driverName),
            Filters.eq("trackId", trackId),
            Filters.eq("carClass", carClass),
        )
        var changed = 0
        c.find(filter).forEach { row ->
            val raw = (row.get("lapTimeMs") as Number).toLong()
            val originalRaw = (row.get("penalizedRawMs") as? Number)?.toLong() ?: raw
            val result = c.updateOne(
                Filters.eq("_id", row.get("_id")),
                Updates.combine(
                    Updates.set("lapTimeMs", newLapTimeMs),
                    Updates.set("penalizedRawMs", originalRaw),
                    Updates.set("updatedAt", Date()),
                ),
            )
            changed += result.modifiedCount.toInt()
        }
        return changed
    }

    fun summaries(
        carClass: String?,
        modded: Boolean? = null,
        excludedCuts: List<LapTraceStore.FlaggedCut> = emptyList(),
    ): String {
        val c = collection ?: error("Session lap storage is not configured")
        val parts = listOfNotNull(
            carClass?.let { Filters.eq("carClass", it) },
            modded?.let { Filters.eq("modded", it) },
            // Izi kesme supheli bulunan hesabin, o izden hizli veya esit oturum turu benchmark'a girmesin.
            excludedCuts.takeIf { it.isNotEmpty() }?.let { cuts ->
                Filters.nor(
                    cuts.map {
                        Filters.and(
                            Filters.eq("accountId", it.accountId),
                            Filters.eq("trackId", it.trackId),
                            Filters.eq("carClass", it.carClass),
                            Filters.lte("lapTimeMs", it.lapTimeMs),
                        )
                    },
                )
            },
        )
        val filter: Bson = if (parts.isEmpty()) Document() else Filters.and(parts)
        val rows = c.find(filter)
            .sort(Sorts.ascending("trackId", "carClass", "lapTimeMs"))
            .toList()
        // Cizgisiz oturum turlari dogrulanamaz: ayni pist+siniftaki turlarin medyanindan cok daha hizli
        // (ornek: 1:20'lik pistte 0:13) turlar kesme/hile sayilip benchmark'a girmez.
        val winners = rows.groupBy { it.getString("trackId") to it.getString("carClass") }
            .values.mapNotNull { group ->
                val times = group.map { (it.get("lapTimeMs") as Number).toLong() }.sorted()
                val floor = if (times.size >= 3) times[times.size / 2] * IMPLAUSIBLE_RATIO else 0.0
                group.firstOrNull { (it.get("lapTimeMs") as Number).toLong() >= floor }
            }
        return JsonArray().apply {
            winners.forEach { row ->
                val trackId = row.getString("trackId")
                if (!SupportedBenchmarkTracks.contains(trackId)) return@forEach
                add(
                    JsonObject().apply {
                        addProperty("trackId", trackId)
                        addProperty("carClass", row.getString("carClass"))
                        addProperty("driverName", row.getString("driverName"))
                        addProperty("lapTimeMs", (row.get("lapTimeMs") as Number).toLong())
                        addProperty("source", "app_session")
                        addProperty("traceAvailable", false)
                    },
                )
            }
        }.toString()
    }

    /** Haftalik hile raporu icin tum oturum turlari. */
    internal fun reportRows(): List<Document> = collection?.find()?.toList() ?: emptyList()

    fun findByName(name: String): JsonArray {
        val c = collection ?: return JsonArray()
        val out = JsonArray()
        c.find(Filters.regex("driverName", java.util.regex.Pattern.quote(name), "i")).limit(500).forEach { row ->
            out.add(
                JsonObject().apply {
                    addProperty("source", "session")
                    addProperty("driverName", row.getString("driverName"))
                    addProperty("accountId", row.getString("accountId"))
                    addProperty("trackId", row.getString("trackId"))
                    addProperty("carClass", row.getString("carClass"))
                    addProperty("lapTimeMs", (row.get("lapTimeMs") as? Number)?.toLong() ?: 0L)
                },
            )
        }
        return out
    }

    fun deleteLapByAccount(accountId: String, trackId: String, carClass: String): Long {
        val c = collection ?: error("Storage is not configured")
        return c.deleteMany(
            Filters.and(
                Filters.eq("accountId", accountId),
                Filters.eq("trackId", trackId),
                Filters.eq("carClass", carClass),
            ),
        ).deletedCount
    }

    fun deleteLap(driverName: String, trackId: String, carClass: String): Long {
        val c = collection ?: error("Storage is not configured")
        return c.deleteMany(
            Filters.and(
                Filters.eq("driverName", driverName),
                Filters.eq("trackId", trackId),
                Filters.eq("carClass", carClass),
            ),
        ).deletedCount
    }

    fun delete(accountId: String): Long {
        val c = collection ?: error("Session lap storage is not configured")
        return c.deleteMany(Filters.eq("accountId", accountId)).deletedCount
    }

    companion object {
        fun fromEnvironment() = SessionLapStore(
            mongoUri = System.getenv("MONGO_URI")?.takeIf { it.isNotBlank() },
            dbName = System.getenv("MONGO_DB_NAME")?.takeIf { it.isNotBlank() } ?: "madplus",
        )
    }
}

/** Medyan/referans tur suresinin bu oranindan hizli, cizgisiz turlar gercekci sayilmaz. */
internal const val IMPLAUSIBLE_RATIO = 0.7

internal fun mergeSessionLapSummaries(sessionLaps: String, traces: String): String {
    val winners = linkedMapOf<Pair<String, String>, JsonObject>()
    // Dogrulanmis (cizgili) en iyi tur varsa, ondan cok daha hizli cizgisiz oturum turu elenir.
    val traceTimes = JsonParser.parseString(traces).asJsonArray.associate {
        val o = it.asJsonObject
        (o.get("trackId").asString to o.get("carClass").asString) to o.get("lapTimeMs").asLong
    }
    listOf(sessionLaps, traces).forEach { source ->
        JsonParser.parseString(source).asJsonArray.forEach { element ->
            val candidate = element.asJsonObject
            val trackId = candidate.get("trackId").asString
            if (!SupportedBenchmarkTracks.contains(trackId)) return@forEach
            val key = trackId to candidate.get("carClass").asString
            if (!candidate.get("traceAvailable").asBoolean) {
                val reference = traceTimes[key]
                if (reference != null && candidate.get("lapTimeMs").asLong < reference * IMPLAUSIBLE_RATIO) {
                    return@forEach
                }
            }
            val current = winners[key]
            val candidateTime = candidate.get("lapTimeMs").asLong
            val currentTime = current?.get("lapTimeMs")?.asLong
            if (currentTime == null || candidateTime < currentTime ||
                (candidateTime == currentTime &&
                    candidate.get("traceAvailable").asBoolean &&
                    !current.get("traceAvailable").asBoolean)
            ) {
                winners[key] = candidate
            }
        }
    }
    return JsonArray().apply { winners.values.forEach { add(it) } }.toString()
}
