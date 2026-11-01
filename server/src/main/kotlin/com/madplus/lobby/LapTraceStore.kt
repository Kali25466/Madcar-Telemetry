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
import java.util.Date
import kotlin.math.hypot

internal data class ValidatedLapTrace(
    val trackId: String,
    val carId: Int,
    val carClass: String,
    val driverName: String,
    val lapTimeMs: Long,
    val traceJson: String,
    val modded: Boolean? = null,
    val sessionId: Long? = null,
)

private const val CUT_THRESHOLD_M = 15.0
private const val CUT_MIN_REFERENCES = 5
private const val CUT_REFERENCE_LAPS = 15
/** Bu kadar veya daha fazla referanstan sapan ardisik orneklerin hepsi "kesilen bolge" sayilir. */
private const val CUT_SEGMENT_DEV_M = 8.0

internal object LapTraceValidator {
    private const val SAMPLE_COUNT = 512
    private val carClasses = mapOf(
        29 to "F1_1975",
        5 to "F1_1991",
        41 to "F1_2004",
        46 to "F1_2004",
        49 to "F1_2004",
        129 to "F1_2021",
        73 to "GT3",
        80 to "GT3",
        87 to "GT3",
        100 to "GT3",
        113 to "GT3",
        82 to "HYPERCAR",
        105 to "PORSCHE",
        137 to "PORSCHE",
        2 to "F1_1991",
        7 to "F1_1991",
        9 to "F1_1991",
        10 to "F1_1991",
        11 to "F1_1991",
        12 to "F1_1991",
        13 to "F1_1991",
        14 to "F1_1991",
        15 to "F1_1991",
        16 to "F1_1991",
        17 to "F1_1991",
        18 to "F1_1991",
        19 to "F1_1991",
        20 to "F1_1991",
        21 to "F1_1991",
        22 to "F1_1991",
        23 to "F1_1991",
        24 to "F1_1991",
        39 to "F1_2004",
        40 to "F1_2004",
        42 to "F1_2004",
        43 to "F1_2004",
        44 to "F1_2004",
        45 to "F1_2004",
        47 to "F1_2004",
        48 to "F1_2004",
        26 to "F1_1975",
        28 to "F1_1975",
        30 to "F1_1975",
        31 to "F1_1975",
        32 to "F1_1975",
        33 to "F1_1975",
        34 to "F1_1975",
        35 to "F1_1975",
        36 to "F1_1975",
        37 to "F1_1975",
        122 to "F1_2021",
        69 to "GT3",
        70 to "GT3",
        71 to "GT3",
        74 to "GT3",
        75 to "GT3",
        76 to "GT3",
        88 to "GT3",
        91 to "GT3",
        94 to "GT3",
        95 to "GT3",
        96 to "GT3",
        97 to "GT3",
        98 to "GT3",
        110 to "GT3",
        115 to "GT3",
        84 to "HYPERCAR",
        142 to "HYPERCAR",
    )

    /** Safety car ids: known (so nobody is asked to submit them) but never raced, no lap traces. */
    private val nonRacingCars = setOf(3, 25)

    fun isKnownCar(carId: Int): Boolean = carId in carClasses || carId in nonRacingCars

    fun carClassFor(carId: Int): String? = carClasses[carId]

    fun parse(raw: String): ValidatedLapTrace = try {
        parseValidated(raw)
    } catch (error: IllegalArgumentException) {
        throw error
    } catch (error: com.google.gson.JsonParseException) {
        throw IllegalArgumentException("Invalid lap trace JSON", error)
    } catch (error: IllegalStateException) {
        throw IllegalArgumentException("Invalid lap trace structure", error)
    } catch (error: IndexOutOfBoundsException) {
        throw IllegalArgumentException("Incomplete lap trace", error)
    }

    private fun parseValidated(raw: String): ValidatedLapTrace {
        require(raw.length <= 500_000) { "Lap trace is too large" }
        val payload = JsonParser.parseString(raw).asJsonObject
        val trackId = payload.getString("trackId")
        require(trackId.matches(Regex("[a-z0-9-]{1,64}"))) { "Invalid track id" }
        require(SupportedBenchmarkTracks.contains(trackId)) {
            "Unsupported track layout"
        }
        val carId = payload.getInt("carId")
        val carClass = carClasses[carId] ?: throw IllegalArgumentException("Unsupported car")
        require(payload.getString("carClass") == carClass) { "Car class does not match car id" }
        val driverName = payload.getString("driverName").trim().take(40)
        require(driverName.isNotEmpty()) { "Driver name is required" }
        val lapTimeMs = payload.getLong("lapTimeMs")
        require(lapTimeMs in 10_000L..(20 * 60 * 1_000L)) { "Invalid lap time" }
        val samples = payload.getAsJsonArray("samples")
        require(samples.size() == SAMPLE_COUNT) { "Lap trace must contain $SAMPLE_COUNT samples" }
        val normalized = JsonObject().apply {
            addProperty("trackId", trackId)
            addProperty("carId", carId)
            addProperty("carClass", carClass)
            addProperty("lapTimeMs", lapTimeMs)
            val exactGearShifts = payload.get("gearShiftsExact")?.let {
                require(it.isJsonPrimitive && it.asJsonPrimitive.isBoolean) {
                    "Invalid gear-shift precision"
                }
                it.asBoolean
            } ?: payload.has("gearShifts")
            addProperty("gearShiftsExact", exactGearShifts)
            add("gearShifts", JsonArray().apply {
                val shifts = payload.getAsJsonArray("gearShifts") ?: JsonArray()
                require(shifts.size() <= 512) { "Too many gear shifts" }
                var previousElapsed = -1f
                shifts.forEach { element ->
                    val shift = element.asJsonObject
                    val distance = shift.finiteNumber("distance")
                    val elapsed = shift.finiteNumber("elapsedSeconds")
                    val fromGear = shift.integer("fromGear")
                    val toGear = shift.integer("toGear")
                    val speed = shift.finiteNumber("speedKmh")
                    val rpm = shift.optionalFiniteNumber("rpm")
                    require(distance in 0f..1f) { "Invalid gear-shift distance" }
                    require(elapsed in 0f..(lapTimeMs / 1_000f + 2f)) {
                        "Invalid gear-shift time"
                    }
                    require(elapsed >= previousElapsed) { "Gear shifts must be ordered" }
                    require(fromGear in -1..15 && toGear in -1..15 && fromGear != toGear) {
                        "Invalid gear-shift gears"
                    }
                    require(speed in 0f..500f && (rpm == null || rpm in 0f..100_000f)) {
                        "Invalid gear-shift telemetry"
                    }
                    add(
                        JsonObject().apply {
                            addProperty("distance", distance)
                            addProperty("elapsedSeconds", elapsed)
                            addProperty("fromGear", fromGear)
                            addProperty("toGear", toGear)
                            addProperty("speedKmh", speed)
                            addProperty("rpm", rpm)
                        },
                    )
                    previousElapsed = elapsed
                }
            })
            add("samples", JsonArray().apply {
                samples.forEachIndexed { index, sampleElement ->
                    val sample = sampleElement.asJsonArray
                    require(sample.size() == 11) { "Invalid lap trace sample" }
                    val values = (0..8).map { sample.finiteNumber(it) }
                    val gear = sample[9].asInt
                    val steering = sample.finiteNumber(10)
                    val distance = values[0]
                    val elapsed = values[1]
                    val x = values[2]
                    val y = values[3]
                    val z = values[4]
                    val speed = values[5]
                    val rpm = values[6]
                    val throttle = values[7]
                    val brake = values[8]
                    require(kotlin.math.abs(distance - index / (SAMPLE_COUNT - 1f)) <= 0.002f) {
                        "Lap trace distance is not normalized"
                    }
                    require(elapsed in 0f..(lapTimeMs / 1_000f + 2f)) { "Invalid elapsed time" }
                    require(kotlin.math.abs(x) <= 5_000f && kotlin.math.abs(y) <= 5_000f &&
                        kotlin.math.abs(z) <= 5_000f
                    ) { "Invalid position" }
                    require(speed in 0f..500f && rpm in 0f..100_000f) { "Invalid vehicle data" }
                    require(throttle in 0f..1f && brake in 0f..1f) { "Invalid control input" }
                    require(gear in -1..15 && steering in -1f..1f) { "Invalid gear or steering" }
                    if (index > 0) {
                        val previous = get(index - 1).asJsonArray
                        val previousElapsed = previous.finiteNumber(1)
                        require(elapsed >= previousElapsed) { "Lap trace time must be monotonic" }
                        val previousX = previous.finiteNumber(2)
                        val previousZ = previous.finiteNumber(4)
                        val distanceMoved = hypot(x - previousX, z - previousZ)
                        require(distanceMoved <= 100f) { "Lap trace contains a position jump" }
                    }
                    add(sample)
                }
            })
        }
        val first = normalized.getAsJsonArray("samples").first().asJsonArray.finiteNumber(1)
        val last = normalized.getAsJsonArray("samples").last().asJsonArray.finiteNumber(1)
        require(first <= 0.5f && last >= lapTimeMs / 1_000f - 2f) {
            "Lap trace does not cover the full lap"
        }
        return ValidatedLapTrace(
            trackId = trackId,
            carId = carId,
            carClass = carClass,
            driverName = driverName,
            lapTimeMs = lapTimeMs,
            traceJson = normalized.toString(),
            modded = payload.get("modded")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean,
            sessionId = payload.get("sessionId")
                ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
                ?.asLong
                ?.takeIf { it > 0 },
        )
    }

    private fun JsonObject.getString(key: String): String =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
            ?: throw IllegalArgumentException("$key is required")

    private fun JsonObject.getInt(key: String): Int =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt
            ?: throw IllegalArgumentException("$key is required")

    private fun JsonObject.getLong(key: String): Long =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asLong
            ?: throw IllegalArgumentException("$key is required")

    private fun JsonObject.finiteNumber(key: String): Float =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asFloat
            ?.also { require(it.isFinite()) { "Invalid $key" } }
            ?: throw IllegalArgumentException("$key is required")

    private fun JsonObject.integer(key: String): Int {
        val number = finiteNumber(key)
        require(number % 1f == 0f && number >= Int.MIN_VALUE && number <= Int.MAX_VALUE) {
            "Invalid $key"
        }
        return number.toInt()
    }

    private fun JsonObject.optionalFiniteNumber(key: String): Float? {
        val element = get(key) ?: return null
        if (element.isJsonNull) return null
        return finiteNumber(key)
    }

    private fun JsonArray.finiteNumber(index: Int): Float {
        val element = get(index)
        require(element.isJsonPrimitive && element.asJsonPrimitive.isNumber) { "Invalid numeric sample" }
        return element.asFloat.also { require(it.isFinite()) { "Non-finite telemetry value" } }
    }
}

class LapTraceStore private constructor(mongoUri: String?, dbName: String) {
    private val collection = mongoUri?.let {
        MongoClients.create(it).getDatabase(dbName).getCollection("lap_traces")
    }

    val available: Boolean = collection != null

    init {
        collection?.createIndex(
            Indexes.ascending("accountId", "trackId", "carClass"),
            IndexOptions().unique(true),
        )
        collection?.createIndex(Indexes.ascending("trackId", "carClass", "lapTimeMs"))
        collection?.createIndex(Indexes.ascending("sessionCode"))
    }

    data class SubmitResult(val stored: Boolean, val cutSuspect: Boolean)

    fun submit(accountId: String, raw: String): Boolean = submitDetailed(accountId, raw).stored

    /** Kayit sonucu + (yeni tur saklandiysa) kesme supheli mi bilgisi; istemci popup'i icin. */
    fun submitDetailed(accountId: String, raw: String): SubmitResult {
        val c = collection ?: error("Lap trace storage is not configured")
        val trace = LapTraceValidator.parse(raw)
        val identity = Filters.and(
            Filters.eq("accountId", accountId),
            Filters.eq("trackId", trace.trackId),
            Filters.eq("carClass", trace.carClass),
        )
        val fasterLap = Filters.and(
            identity,
            Filters.or(
                Filters.exists("lapTimeMs", false),
                Filters.gt("lapTimeMs", trace.lapTimeMs),
                // Kesme supheli kayit, daha yavas ama temiz bir turla degistirilebilsin.
                Filters.eq("cutSuspect", true),
            ),
            // Steward cezasi alan tur, ayni ham sureyle tekrar gonderilince eski haline donmesin.
            Filters.or(
                Filters.exists("penalizedRawMs", false),
                Filters.gt("penalizedRawMs", trace.lapTimeMs),
            ),
        )
        val updates = Updates.combine(
            Updates.set("accountId", accountId),
            Updates.set("trackId", trace.trackId),
            Updates.set("carId", trace.carId),
            Updates.set("carClass", trace.carClass),
            Updates.set("driverName", trace.driverName),
            Updates.set("lapTimeMs", trace.lapTimeMs),
            Updates.set("trace", trace.traceJson),
            Updates.set("verified", true),
            Updates.set("updatedAt", Date()),
            // Yeni tur eski kesme cezasini tasimasin; ceza flagCornerCut'ta yeniden hesaplanir.
            Updates.unset("rawLapTimeMs"),
            Updates.unset("cutPenaltyMs"),
            Updates.unset("cutSegments"),
        ).let { base ->
            if (trace.modded == null) base else Updates.combine(base, Updates.set("modded", trace.modded))
        }.let { base ->
            trace.sessionId?.let { id ->
                Updates.combine(
                    base,
                    Updates.set("sessionId", id),
                    Updates.set("sessionCode", SessionCode.forSession(id)),
                )
            } ?: base
        }
        val stored = try {
            val result = c.updateOne(fasterLap, updates, UpdateOptions().upsert(true))
            result.modifiedCount > 0 || result.upsertedId != null
        } catch (error: MongoWriteException) {
            if (error.error.code != 11000) throw error
            c.updateOne(fasterLap, updates).modifiedCount > 0
        }
        val cut = stored && runCatching {
            flagCornerCut(c, accountId, trace.trackId, trace.carClass, trace.traceJson, identity)
        }.getOrNull() == true
        return SubmitResult(stored, cut)
    }

    /**
     * Kesme suphesi: turun (x,z) cizgisini ayni pist+siniftaki diger turlarla karsilastirir.
     * Her ornek icin diger turlara en yakin mesafenin medyani alinir; en buyuk sapma
     * CUT_THRESHOLD_M ustundeyse cutSuspect=true. Sadece bilgi amaclidir, tur silinmez.
     */
    private fun flagCornerCut(
        c: com.mongodb.client.MongoCollection<Document>,
        accountId: String,
        trackId: String,
        carClass: String,
        traceJson: String,
        identity: org.bson.conversions.Bson,
    ): Boolean? {
        val mine = tracePoints(traceJson) ?: return null
        val refTimes = mutableListOf<Long>()
        val others = c.find(
            Filters.and(
                Filters.eq("trackId", trackId),
                Filters.eq("carClass", carClass),
                Filters.eq("verified", true),
                Filters.ne("accountId", accountId),
                // Kesme suphesi tasiyan (veya ceza yemis) turlar referans olmasin, yoksa kesme "normal" sayilir.
                Filters.ne("cutSuspect", true),
                Filters.not(Filters.gte("cutMaxDevM", CUT_THRESHOLD_M)),
            ),
        ).sort(Document("lapTimeMs", 1)).limit(CUT_REFERENCE_LAPS).mapNotNull { row ->
            row.getString("trace")?.let { tracePoints(it) }?.also {
                (row.get("lapTimeMs") as? Number)?.let { t -> refTimes += t.toLong() }
            }
        }.toList()
        if (others.size < CUT_MIN_REFERENCES) {
            c.updateOne(identity, Updates.unset("cutSuspect"))
            return null
        }
        var maxDev = 0.0
        val devs = DoubleArray(mine.size)
        for ((index, point) in mine.withIndex()) {
            val nearest = others.map { lap ->
                var best = Double.MAX_VALUE
                for (q in lap) {
                    val d = hypot(point.first - q.first, point.second - q.second)
                    if (d < best) best = d
                }
                best
            }.sorted()
            val median = nearest[nearest.size / 2]
            devs[index] = median
            if (median > maxDev) maxDev = median
        }
        val cut = maxDev >= CUT_THRESHOLD_M
        val row = c.find(identity).first()
        val rawMs = (row?.get("rawLapTimeMs") as? Number)?.toLong()
            ?: (row?.get("lapTimeMs") as? Number)?.toLong()
        val segmentsDebug = JsonArray()
        val penaltyMs = if (cut && rawMs != null) {
            cutPenaltyMs(mine, traceSpeeds(traceJson), devs, others, rawMs, segmentsDebug)
        } else {
            -1L
        }
        val updates = mutableListOf(
            Updates.set("cutMaxDevM", Math.round(maxDev * 10) / 10.0),
        )
        if (penaltyMs > 0 && rawMs != null) {
            // Kesmenin kazandirdigi sure tura eklenir; tur yine siralamada ama ceza yemis haliyle.
            updates += Updates.set("cutSuspect", false)
            updates += Updates.set("rawLapTimeMs", rawMs)
            updates += Updates.set("cutPenaltyMs", penaltyMs)
            updates += Updates.set("lapTimeMs", rawMs + penaltyMs)
            // Benchmark izinde ceza kesilen bolgelere dagitilsin: [{from,to,ms}, ...]
            val compact = JsonArray()
            segmentsDebug.forEach { s ->
                val o = s.asJsonObject
                if (o.get("ms").asLong > 0) {
                    compact.add(
                        JsonObject().apply {
                            add("from", o.get("fromSample"))
                            add("to", o.get("toSample"))
                            add("ms", o.get("ms"))
                        },
                    )
                }
            }
            updates += Updates.set("cutSegments", compact.toString())
        } else {
            // Ceza hesaplandi ama kesmeden kazanc yok (genis cizgi, pist disi): tur temiz sayilir.
            // Hesaplanamadiysa (-1) eskisi gibi supheli kalir.
            // Cizgi kesme gostermiyor ama sure referansin cok altindaysa (< %70) yine supheli kalir.
            val medianRef = refTimes.sorted().let { if (it.isEmpty()) null else it[it.size / 2] }
            val implausible = cut && rawMs != null && medianRef != null && rawMs < medianRef * 0.7
            updates += Updates.set("cutSuspect", cut && (penaltyMs < 0 || implausible))
            updates += Updates.unset("cutPenaltyMs")
            updates += Updates.unset("cutSegments")
            if (row?.containsKey("rawLapTimeMs") == true && rawMs != null) {
                updates += Updates.set("lapTimeMs", rawMs)
            }
            updates += Updates.unset("rawLapTimeMs")
        }
        c.updateOne(identity, Updates.combine(updates))
        return cut
    }

    /**
     * Kesilen yerlerin kazandirdigi sure: referans cizgi ile surucunun cizgisi arasindaki yol farki
     * (referans daha uzunsa) o bolgedeki ortalama hizla sureye cevrilir. Bolgeler, referanslardan
     * CUT_SEGMENT_DEV_M ve daha fazla sapan ardisik orneklerdir (iki yandan birkac ornek genisletilir).
     */
    private fun cutPenaltyMs(
        mine: List<Pair<Double, Double>>,
        speedsKmh: List<Double>?,
        devs: DoubleArray,
        others: List<List<Pair<Double, Double>>>,
        rawMs: Long,
        debug: JsonArray? = null,
    ): Long {
        if (speedsKmh == null || speedsKmh.size != mine.size) return 0L
        val segments = mutableListOf<IntRange>()
        var i = 0
        while (i < devs.size) {
            if (devs[i] >= CUT_SEGMENT_DEV_M) {
                var j = i
                while (j + 1 < devs.size && devs[j + 1] >= CUT_SEGMENT_DEV_M) j++
                segments += i..j
                i = j + 1
            } else {
                i++
            }
        }
        val expanded = segments.map { (maxOf(0, it.first - 3))..(minOf(devs.size - 1, it.last + 3)) }
        val merged = mutableListOf<IntRange>()
        for (range in expanded) {
            val last = merged.lastOrNull()
            if (last != null && range.first <= last.last + 1) {
                merged[merged.size - 1] = last.first..maxOf(last.last, range.last)
            } else {
                merged += range
            }
        }
        var seconds = 0.0
        var evaluated = false
        for (range in merged) {
            val a = range.first
            val b = range.last
            if (b <= a) continue
            var myLen = 0.0
            for (k in a until b) {
                myLen += hypot(mine[k + 1].first - mine[k].first, mine[k + 1].second - mine[k].second)
            }
            val refLengths = others.mapNotNull { lap ->
                val ia = nearestIndex(lap, mine[a])
                val ib = nearestIndex(lap, mine[b])
                if (ib <= ia) return@mapNotNull null
                var len = 0.0
                for (k in ia until ib) {
                    len += hypot(lap[k + 1].first - lap[k].first, lap[k + 1].second - lap[k].second)
                }
                len
            }.sorted()
            if (refLengths.size < CUT_MIN_REFERENCES) continue
            evaluated = true
            val extra = refLengths[refLengths.size / 2] - myLen
            debug?.add(
                JsonObject().apply {
                    addProperty("fromSample", a)
                    addProperty("toSample", b)
                    addProperty("fromFrac", Math.round(a / 511.0 * 1000) / 1000.0)
                    addProperty("toFrac", Math.round(b / 511.0 * 1000) / 1000.0)
                    addProperty("maxDevM", Math.round((a..b).maxOf { devs[it] } * 10) / 10.0)
                    addProperty("myLenM", Math.round(myLen * 10) / 10.0)
                    addProperty("refMedianLenM", Math.round(refLengths[refLengths.size / 2] * 10) / 10.0)
                    addProperty("extraM", Math.round(extra * 10) / 10.0)
                    addProperty("avgSpeedMs", Math.round((a..b).map { speedsKmh[it] }.average() / 3.6 * 10) / 10.0)
                    addProperty("refs", refLengths.size)
                    addProperty(
                        "ms",
                        Math.round(
                            maxOf(extra, 0.0) /
                                maxOf((a..b).map { speedsKmh[it] }.average() / 3.6, 5.0) * 1000.0,
                        ),
                    )
                },
            )
            if (extra <= 0.0) continue
            val avgMs = (a..b).map { speedsKmh[it] }.average() / 3.6
            seconds += extra / maxOf(avgMs, 5.0)
        }
        // -1: sure hesaplanamadi (yetersiz referans / hiz verisi yok). 0: hesaplandi, kesmeden kazanc yok.
        if (!evaluated) return -1L
        val ms = Math.round(seconds * 1000.0)
        return ms.coerceIn(0L, rawMs / 4)
    }

    private fun nearestIndex(lap: List<Pair<Double, Double>>, p: Pair<Double, Double>): Int {
        var best = Double.MAX_VALUE
        var index = 0
        for ((k, q) in lap.withIndex()) {
            val d = hypot(p.first - q.first, p.second - q.second)
            if (d < best) { best = d; index = k }
        }
        return index
    }

    private fun traceSpeeds(traceJson: String): List<Double>? = try {
        JsonParser.parseString(traceJson).asJsonObject.getAsJsonArray("samples")
            .map { it.asJsonArray[5].asDouble }
    } catch (_: Exception) {
        null
    }

    data class FlaggedCut(val accountId: String, val trackId: String, val carClass: String, val lapTimeMs: Long)

    /** Kesme supheli izler. Ayni hesabin izsiz oturum turlari da benchmark'tan cikarilsin diye kullanilir. */
    fun flaggedCuts(): List<FlaggedCut> {
        val c = collection ?: return emptyList()
        return c.find(Filters.or(Filters.eq("cutSuspect", true), Filters.gt("cutPenaltyMs", 0)))
            .projection(Projections.include("accountId", "trackId", "carClass", "lapTimeMs"))
            .mapNotNull { row ->
                FlaggedCut(
                    accountId = row.getString("accountId") ?: return@mapNotNull null,
                    trackId = row.getString("trackId") ?: return@mapNotNull null,
                    carClass = row.getString("carClass") ?: return@mapNotNull null,
                    lapTimeMs = (row.get("lapTimeMs") as? Number)?.toLong() ?: return@mapNotNull null,
                )
            }.toList()
    }

    /** Steward: mevcut tum izler icin kesme bayragini yeniden hesaplar (2 gecis). Doner: (taranan, bayrakli). */
    fun rescanCuts(): Pair<Int, Int> {
        val c = collection ?: error("Lap trace storage is not configured")
        var scanned = 0
        repeat(2) {
            scanned = 0
            val rows = c.find(Filters.eq("verified", true))
                .projection(Projections.include("accountId", "trackId", "carClass", "trace"))
                .toList()
            for (row in rows) {
                val trace = row.getString("trace") ?: continue
                val accountId = row.getString("accountId") ?: continue
                val trackId = row.getString("trackId") ?: continue
                val carClass = row.getString("carClass") ?: continue
                val identity = Filters.and(
                    Filters.eq("accountId", accountId),
                    Filters.eq("trackId", trackId),
                    Filters.eq("carClass", carClass),
                )
                runCatching { flagCornerCut(c, accountId, trackId, carClass, trace, identity) }
                scanned++
            }
        }
        val flagged = c.countDocuments(Filters.eq("cutSuspect", true)).toInt()
        return scanned to flagged
    }

    /** Steward: bir turun kesme hesabini (bolgeler, yol farki, sure) yazmadan, salt okunur gosterir. */
    fun cutDetail(accountId: String, trackId: String, carClass: String): String {
        val c = collection ?: error("Lap trace storage is not configured")
        val row = c.find(
            Filters.and(
                Filters.eq("accountId", accountId),
                Filters.eq("trackId", trackId),
                Filters.eq("carClass", carClass),
            ),
        ).first() ?: return JsonObject().apply { addProperty("error", "not found") }.toString()
        val traceJson = row.getString("trace") ?: return JsonObject().apply { addProperty("error", "no trace") }.toString()
        val mine = tracePoints(traceJson) ?: return JsonObject().apply { addProperty("error", "bad trace") }.toString()
        val others = c.find(
            Filters.and(
                Filters.eq("trackId", trackId),
                Filters.eq("carClass", carClass),
                Filters.eq("verified", true),
                Filters.ne("accountId", accountId),
                Filters.ne("cutSuspect", true),
                Filters.not(Filters.gte("cutMaxDevM", CUT_THRESHOLD_M)),
            ),
        ).sort(Document("lapTimeMs", 1)).limit(CUT_REFERENCE_LAPS).mapNotNull { r ->
            r.getString("trace")?.let { tracePoints(it) }
        }.toList()
        val devs = DoubleArray(mine.size)
        for ((index, point) in mine.withIndex()) {
            val nearest = others.map { lap ->
                var best = Double.MAX_VALUE
                for (q in lap) {
                    val d = hypot(point.first - q.first, point.second - q.second)
                    if (d < best) best = d
                }
                best
            }.sorted()
            devs[index] = if (nearest.isEmpty()) 0.0 else nearest[nearest.size / 2]
        }
        val rawMs = (row.get("rawLapTimeMs") as? Number)?.toLong() ?: (row.get("lapTimeMs") as Number).toLong()
        val segments = JsonArray()
        val penalty = if (others.size >= CUT_MIN_REFERENCES) {
            cutPenaltyMs(mine, traceSpeeds(traceJson), devs, others, rawMs, segments)
        } else -1L
        return JsonObject().apply {
            addProperty("driverName", row.getString("driverName"))
            addProperty("rawLapTimeMs", rawMs)
            addProperty("references", others.size)
            addProperty("maxDevM", Math.round((devs.maxOrNull() ?: 0.0) * 10) / 10.0)
            addProperty("computedPenaltyMs", penalty)
            add("segments", segments)
        }.toString()
    }

    /** Haftalik hile raporu icin: iz verisi olmadan tum dogrulanmis kayitlar. */
    internal fun reportRows(): List<Document> {
        val c = collection ?: return emptyList()
        return c.find(Filters.eq("verified", true))
            .projection(Projections.exclude("trace"))
            .toList()
    }

    /** Raporda yer alan tek bir kaydin cizgisi. */
    internal fun traceFor(accountId: String, trackId: String, carClass: String): com.google.gson.JsonElement? {
        val c = collection ?: return null
        val row = c.find(
            Filters.and(
                Filters.eq("accountId", accountId),
                Filters.eq("trackId", trackId),
                Filters.eq("carClass", carClass),
            ),
        ).first() ?: return null
        return row.getString("trace")?.let { runCatching { JsonParser.parseString(it) }.getOrNull() }
    }

    private fun tracePoints(traceJson: String): List<Pair<Double, Double>>? = try {
        val samples = JsonParser.parseString(traceJson).asJsonObject.getAsJsonArray("samples")
        samples.map { sample ->
            val row = sample.asJsonArray
            row[2].asDouble to row[4].asDouble
        }
    } catch (_: Exception) {
        null
    }

    fun best(
        trackId: String,
        carClass: String,
        modded: Boolean? = null,
        atOrSlowerThanMs: Long? = null,
    ): String? {
        require(atOrSlowerThanMs == null || atOrSlowerThanMs > 0L) {
            "Minimum lap time must be positive"
        }
        if (!SupportedBenchmarkTracks.contains(trackId)) return null
        val best = collection?.find(
            Filters.and(
                listOfNotNull(
                    Filters.eq("trackId", trackId),
                    Filters.eq("carClass", carClass),
                    Filters.eq("verified", true),
                    // Kesme supheli turlar topluluk benchmark'ina girmez.
                    Filters.ne("cutSuspect", true),
                    atOrSlowerThanMs?.let { Filters.gte("lapTimeMs", it) },
                    modded?.let { Filters.eq("modded", it) },
                ),
            ),
        )?.sort(Document("lapTimeMs", 1))?.first() ?: return null
        return JsonObject().apply {
            addProperty("trackId", best.getString("trackId"))
            addProperty("carId", best.getInteger("carId"))
            addProperty("carClass", best.getString("carClass"))
            addProperty("driverName", best.getString("driverName"))
            addProperty("lapTimeMs", (best.get("lapTimeMs") as Number).toLong())
            addProperty("verified", best.getBoolean("verified", false))
            add("trace", benchmarkTrace(best))
        }.toString()
    }

    /**
     * Kesme cezasi almis turun izinde gecen sureler, cezayi kesilen bolgelere dagitarak uzatilir; boylece
     * uygulamadaki "time delta" cezali sureyle tutarli olur (sadece benchmark yanitinda, kayit degismez).
     */
    private fun benchmarkTrace(row: Document): com.google.gson.JsonElement {
        val trace = JsonParser.parseString(row.getString("trace")).asJsonObject
        val penalty = (row.get("cutPenaltyMs") as? Number)?.toLong() ?: 0L
        val segments = row.getString("cutSegments")
            ?.let { runCatching { JsonParser.parseString(it).asJsonArray }.getOrNull() }
        if (penalty <= 0L || segments == null || segments.size() == 0) return trace
        val items = segments.map {
            val o = it.asJsonObject
            Triple(o.get("from").asDouble, o.get("to").asDouble, o.get("ms").asDouble)
        }
        val total = items.sumOf { it.third }
        if (total <= 0.0) return trace
        fun addedSeconds(index: Double): Double = items.sumOf { (from, to, ms) ->
            val ramp = if (to > from) ((index - from) / (to - from)).coerceIn(0.0, 1.0) else 1.0
            ms * penalty / total / 1000.0 * ramp
        }
        trace.getAsJsonArray("samples")?.forEachIndexed { i, element ->
            val sample = element.asJsonArray
            sample.set(1, com.google.gson.JsonPrimitive(sample[1].asDouble + addedSeconds(i.toDouble())))
        }
        trace.getAsJsonArray("gearShifts")?.forEach { element ->
            val shift = element.asJsonObject
            val at = shift.get("distance").asDouble * 511.0
            shift.addProperty("elapsedSeconds", shift.get("elapsedSeconds").asDouble + addedSeconds(at))
        }
        (row.get("lapTimeMs") as? Number)?.let { trace.addProperty("lapTimeMs", it.toLong()) }
        return trace
    }

    /** Steward: bir pist+sinifta izi kayitli suruculer (iz verisi olmadan). */
    fun listDrivers(trackId: String, carClass: String): String {
        val c = collection ?: error("Lap trace storage is not configured")
        val out = JsonArray()
        c.find(Filters.and(Filters.eq("trackId", trackId), Filters.eq("carClass", carClass)))
            .sort(Document("lapTimeMs", 1))
            .limit(200)
            .forEach { row ->
                out.add(
                    JsonObject().apply {
                        addProperty("driverName", row.getString("driverName"))
                        // Moderator icin: hesap kimligi (discord:<id>) ve oturum kodu.
                        row.getString("accountId")?.let { addProperty("accountId", it) }
                        row.getString("sessionCode")?.let { addProperty("sessionCode", it) }
                        addProperty("lapTimeMs", (row.get("lapTimeMs") as Number).toLong())
                        addProperty("verified", row.getBoolean("verified", false))
                        row.getBoolean("cutSuspect")?.let { addProperty("cutSuspect", it) }
                        (row.get("cutMaxDevM") as? Number)?.let { addProperty("cutMaxDevM", it.toDouble()) }
                        (row.get("cutPenaltyMs") as? Number)?.let { addProperty("cutPenaltyMs", it.toLong()) }
                        (row.get("rawLapTimeMs") as? Number)?.let { addProperty("rawLapTimeMs", it.toLong()) }
                        row.getBoolean("modded")?.let { addProperty("modded", it) }
                    },
                )
            }
        return out.toString()
    }

    /** Steward/moderator: oturum koduyla o oturumdaki turlari ve cizgileri (iz) surucu surucu verir. */
    fun bySessionCode(code: String): String {
        val c = collection ?: error("Lap trace storage is not configured")
        val laps = JsonArray()
        c.find(Filters.eq("sessionCode", code)).sort(Document("lapTimeMs", 1)).limit(100).forEach { row ->
            laps.add(
                JsonObject().apply {
                    addProperty("driverName", row.getString("driverName"))
                    addProperty("accountId", row.getString("accountId"))
                    addProperty("trackId", row.getString("trackId"))
                    addProperty("carClass", row.getString("carClass"))
                    addProperty("lapTimeMs", (row.get("lapTimeMs") as Number).toLong())
                    addProperty("verified", row.getBoolean("verified", false))
                    row.getBoolean("cutSuspect")?.let { addProperty("cutSuspect", it) }
                    (row.get("cutMaxDevM") as? Number)?.let { addProperty("cutMaxDevM", it.toDouble()) }
                    row.getBoolean("modded")?.let { addProperty("modded", it) }
                    row.getString("trace")?.let { add("trace", JsonParser.parseString(it)) }
                },
            )
        }
        return JsonObject().apply {
            addProperty("sessionCode", code)
            add("laps", laps)
        }.toString()
    }

    /** Steward: surucu adiyla (buyuk/kucuk harf fark etmez) o pist+sinifin izini verir. */
    fun byDriver(driverName: String, trackId: String, carClass: String): String? {
        val c = collection ?: error("Lap trace storage is not configured")
        val row = c.find(
            Filters.and(
                Filters.eq("trackId", trackId),
                Filters.eq("carClass", carClass),
                Filters.regex("driverName", "^" + java.util.regex.Pattern.quote(driverName) + "$", "i"),
            ),
        ).sort(Document("lapTimeMs", 1)).first() ?: return null
        return JsonObject().apply {
            addProperty("trackId", row.getString("trackId"))
            addProperty("carId", row.getInteger("carId"))
            addProperty("carClass", row.getString("carClass"))
            addProperty("driverName", row.getString("driverName"))
            addProperty("lapTimeMs", (row.get("lapTimeMs") as Number).toLong())
            addProperty("verified", row.getBoolean("verified", false))
            add("trace", JsonParser.parseString(row.getString("trace")))
        }.toString()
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

    fun summaries(carClass: String?, modded: Boolean? = null): String {
        val c = collection ?: error("Lap trace storage is not configured")
        val filter = Filters.and(
            listOfNotNull(
                carClass?.let { Filters.eq("carClass", it) },
                Filters.eq("verified", true),
                Filters.ne("cutSuspect", true),
                modded?.let { Filters.eq("modded", it) },
            ),
        )
        val bestByKey = c.aggregate(
            listOf(
                Aggregates.match(filter),
                Aggregates.sort(Sorts.ascending("trackId", "carClass", "lapTimeMs")),
                Aggregates.group(
                    Document("trackId", "\$trackId").append("carClass", "\$carClass"),
                    Accumulators.first("trackId", "\$trackId"),
                    Accumulators.first("carClass", "\$carClass"),
                    Accumulators.first("driverName", "\$driverName"),
                    Accumulators.first("lapTimeMs", "\$lapTimeMs"),
                ),
                Aggregates.project(Projections.excludeId()),
            ),
        )
        return JsonArray().apply {
            bestByKey.forEach { document ->
                val trackId = document.getString("trackId")
                if (!SupportedBenchmarkTracks.contains(trackId)) return@forEach
                add(
                    JsonObject().apply {
                        addProperty("trackId", trackId)
                        addProperty("carClass", document.getString("carClass"))
                        addProperty("driverName", document.getString("driverName"))
                        addProperty("lapTimeMs", (document.get("lapTimeMs") as Number).toLong())
                        addProperty("source", "shared_trace")
                        addProperty("traceAvailable", true)
                    },
                )
            }
        }.toString()
    }

    /** Steward: ada gore (parca, buyuk/kucuk harf fark etmez) tum pist/sinif kayitlari. */
    fun findByName(name: String): JsonArray {
        val c = collection ?: return JsonArray()
        val out = JsonArray()
        c.find(Filters.regex("driverName", java.util.regex.Pattern.quote(name), "i"))
            .projection(Projections.exclude("trace"))
            .limit(500)
            .forEach { row ->
                out.add(
                    JsonObject().apply {
                        addProperty("source", "trace")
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

    /** Steward: hesap kimligiyle (ad yazimi/emoji sorunlarini atlar) o pist+sinifin turunu siler. */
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

    /** Steward: surucunun o pist+sinifta kayitli turunu siler. */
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
        val c = collection ?: error("Lap trace storage is not configured")
        return c.deleteMany(Filters.eq("accountId", accountId)).deletedCount
    }

    companion object {
        fun fromEnvironment() = LapTraceStore(
            mongoUri = System.getenv("MONGO_URI")?.takeIf { it.isNotBlank() },
            dbName = System.getenv("MONGO_DB_NAME")?.takeIf { it.isNotBlank() } ?: "madplus",
        )
    }
}
