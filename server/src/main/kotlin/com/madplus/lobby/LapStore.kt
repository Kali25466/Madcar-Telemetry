package com.madplus.lobby

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.mongodb.client.MongoClients
import com.mongodb.client.model.Filters
import com.mongodb.client.model.IndexOptions
import com.mongodb.client.model.Indexes
import com.mongodb.client.model.UpdateOptions
import com.mongodb.client.model.Updates
import org.bson.Document
import java.util.Date

/**
 * Pist bazinda en iyi turlar (Tracks > class siralamasi icin).
 *
 * Mad+ her yarisin sonunda odadaki herkesin en iyi turunu, arac id'sini ve takma
 * adini /v1/races/report ile yollar. Burada (pist, surucu, arac) basina EN IYI tur
 * tutulur; rapor bellekte kaybolsa bile turlar kalici. Arac -> class eslemesi
 * uygulamada (CarCatalog) yapilir, sunucu sadece carId saklar.
 */
class LapStore private constructor(mongoUri: String?, dbName: String) {

    private val col = mongoUri?.let {
        MongoClients.create(it).getDatabase(dbName).getCollection("track_laps")
    }

    val available: Boolean = col != null

    init {
        col?.createIndex(Indexes.ascending("trackId", "timeMs"))
        col?.createIndex(
            Indexes.ascending("trackId", "driverKey", "carId"),
            IndexOptions().unique(true),
        )
    }

    /** Bir yaris raporundaki gecerli en iyi turlari kaydeder (sadece iyilesirse). */
    fun record(report: JsonObject) {
        val c = col ?: return
        val track = report.str("trackId")?.take(64) ?: return
        if (track.endsWith("-reverse")) return
        val entries = report.getAsJsonArray("entries") ?: return
        val now = Date()
        for (e in entries) {
            val o = runCatching { e.asJsonObject }.getOrNull() ?: continue
            val carId = o.str("carId")?.toIntOrNull() ?: continue
            val ms = parseLap(o.str("bestLap")) ?: continue
            if (ms < 10_000 || ms > 30 * 60_000) continue // saçma degerler
            val nick = o.str("nick")?.trim()?.take(40)?.takeIf { it.isNotEmpty() } ?: continue
            val madcarId = o.str("madcarId")?.takeIf { it.isNotBlank() }
            val driverKey = madcarId ?: "nick:${nick.lowercase()}"
            runCatching {
                c.updateOne(
                    Filters.and(
                        Filters.eq("trackId", track),
                        Filters.eq("driverKey", driverKey),
                        Filters.eq("carId", carId),
                    ),
                    Updates.combine(
                        Updates.min("timeMs", ms),
                        Updates.set("nick", nick),
                        Updates.set("updatedAt", now),
                    ),
                    UpdateOptions().upsert(true),
                )
            }
        }
    }

    /** Pistin en hizli turlari (surucu+arac basina bir kayit), hizlidan yavasa. */
    fun top(trackId: String, limit: Int): String {
        val laps = JsonArray()
        col?.takeUnless { trackId.endsWith("-reverse") }
            ?.find(Filters.eq("trackId", trackId))
            ?.sort(Document("timeMs", 1))
            ?.limit(limit)
            ?.forEach { d ->
                laps.add(JsonObject().apply {
                    addProperty("nick", d.getString("nick"))
                    addProperty("carId", d.getInteger("carId"))
                    addProperty("timeMs", (d.get("timeMs") as Number).toLong())
                    addProperty("at", d.getDate("updatedAt")?.time ?: 0L)
                })
            }
        return JsonObject().apply {
            addProperty("trackId", trackId)
            add("laps", laps)
        }.toString()
    }

    private fun JsonObject.str(name: String): String? =
        get(name)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString

    companion object {
        /** "1:02.345", "62.345", "0:49.78" -> ms */
        fun parseLap(raw: String?): Long? {
            val s = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return runCatching {
                val parts = s.split(':')
                when (parts.size) {
                    1 -> (parts[0].toDouble() * 1000).toLong()
                    2 -> parts[0].toLong() * 60_000 + (parts[1].toDouble() * 1000).toLong()
                    3 -> parts[0].toLong() * 3_600_000 + parts[1].toLong() * 60_000 + (parts[2].toDouble() * 1000).toLong()
                    else -> null
                }
            }.getOrNull()
        }

        fun fromEnvironment() = LapStore(
            mongoUri = System.getenv("MONGO_URI")?.takeIf { it.isNotBlank() },
            dbName = System.getenv("MONGO_DB_NAME")?.takeIf { it.isNotBlank() } ?: "madplus",
        )
    }
}
