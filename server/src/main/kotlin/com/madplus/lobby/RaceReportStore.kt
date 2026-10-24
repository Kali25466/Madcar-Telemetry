package com.madplus.lobby

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.mongodb.client.MongoClients
import com.mongodb.client.model.Filters
import com.mongodb.client.model.FindOneAndUpdateOptions
import com.mongodb.client.model.IndexOptions
import com.mongodb.client.model.Indexes
import com.mongodb.client.model.ReturnDocument
import com.mongodb.client.model.Updates
import org.bson.Document
import java.util.Date

/**
 * Mad+ yaris raporlarini kalici tutar. Eskiden raporlar sadece bellekteydi (son
 * 3000) ve lobi her yeniden basladiginda siliniyordu; rating kapaliyken gelen
 * raporlar boylece kayboluyordu. Artik Mongo'da, sira numarasi (seq) de kalici,
 * yani Chamy'nin imleci restart'lardan etkilenmez.
 *
 * Rapor JSON'u oldugu gibi "json" alaninda saklanir (tip donusumu yok).
 */
class RaceReportStore private constructor(mongoUri: String?, dbName: String) {

    private val db = mongoUri?.let { MongoClients.create(it).getDatabase(dbName) }
    private val col = db?.getCollection("race_reports")
    private val counters = db?.getCollection("counters")

    val available: Boolean = col != null

    init {
        col?.createIndex(Indexes.ascending("seq"), IndexOptions().unique(true))
    }

    /** Raporu kaydeder, kalici sira numarasini doner. */
    fun add(report: JsonObject): Long {
        val c = col ?: error("Race report store is not configured")
        val counter = counters!!.findOneAndUpdate(
            Filters.eq("_id", "race_reports"),
            Updates.inc("seq", 1L),
            FindOneAndUpdateOptions().upsert(true).returnDocument(ReturnDocument.AFTER),
        )
        val seq = (counter?.get("seq") as Number).toLong()
        report.addProperty("seq", seq)
        c.insertOne(
            Document("seq", seq)
                .append("json", report.toString())
                .append("receivedAt", Date()),
        )
        return seq
    }

    /** seq > since olan raporlar (en fazla limit) ve donen son seq. */
    fun since(since: Long, limit: Int): Pair<List<JsonObject>, Long> {
        val c = col ?: return emptyList<JsonObject>() to since
        val out = ArrayList<JsonObject>()
        var last = since
        c.find(Filters.gt("seq", since))
            .sort(Document("seq", 1))
            .limit(limit)
            .forEach { d ->
                val obj = runCatching { JsonParser.parseString(d.getString("json")).asJsonObject }.getOrNull()
                    ?: return@forEach
                out += obj
                last = (d.get("seq") as Number).toLong()
            }
        return out to last
    }

    companion object {
        const val BOOT_ID = "mongo"

        fun fromEnvironment() = RaceReportStore(
            mongoUri = System.getenv("MONGO_URI")?.takeIf { it.isNotBlank() },
            dbName = System.getenv("MONGO_DB_NAME")?.takeIf { it.isNotBlank() } ?: "madplus",
        )
    }
}
