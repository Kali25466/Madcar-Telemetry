package com.madplus.lobby

import com.google.gson.JsonArray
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
import org.bson.types.Binary
import java.security.MessageDigest
import java.util.Base64
import java.util.Date

/**
 * Katalogda olmayan arabalar icin kullanicilarin gonderdigi ekran goruntuleri.
 *
 * Kotuye kullanima karsi:
 *  - sadece Discord ile giris yapmis hesaplar (Application.kt)
 *  - katalogda zaten bilinen araba kabul edilmez
 *  - (gunluk hesap limiti kaldirildi)
 *  - ayni hesap ayni araba icin bir kez gonderebilir
 *  - araba basina toplam [MAX_PER_CAR] gonderim (sonrasi yeterli sayilir)
 *  - sadece JPEG, [MAX_IMAGE_BYTES] ustu reddedilir, ayni resim (sha256) iki kez girmez
 *
 * Chamy gonderimleri seq ile ceker ve yetkililerin kanalina atar.
 */
class CarSubmissionStore private constructor(mongoUri: String?, dbName: String) {

    private val db = mongoUri?.let { MongoClients.create(it).getDatabase(dbName) }
    private val col = db?.getCollection("car_submissions")
    private val counters = db?.getCollection("counters")

    val available: Boolean = col != null

    init {
        col?.createIndex(Indexes.ascending("seq"), IndexOptions().unique(true))
        col?.createIndex(Indexes.ascending("sha256"), IndexOptions().unique(true))
        col?.createIndex(Indexes.ascending("accountId", "createdAt"))
        col?.createIndex(Indexes.ascending("carId"))
    }

    /** Gonderimi kaydeder, kalici sira numarasini doner. */
    fun submit(accountId: String, raw: String): Long {
        val c = col ?: error("Car submission storage is not configured")
        require(raw.length <= MAX_REQUEST_CHARS) { "Screenshot is too large" }
        val payload = try {
            JsonParser.parseString(raw).asJsonObject
        } catch (e: Exception) {
            throw IllegalArgumentException("Invalid submission")
        }
        val carId = payload.get("carId")?.takeIf { it.isJsonPrimitive }?.asInt
            ?: throw IllegalArgumentException("Missing car id")
        require(carId in 0..100_000) { "Invalid car id" }
        require(!LapTraceValidator.isKnownCar(carId)) { "This car is already supported" }
        val encoded = payload.get("image")?.takeIf { it.isJsonPrimitive }?.asString
            ?: throw IllegalArgumentException("Missing screenshot")
        val bytes = try {
            Base64.getDecoder().decode(encoded)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid screenshot")
        }
        require(bytes.size in 1_000..MAX_IMAGE_BYTES) { "Screenshot size is not accepted" }
        require(
            bytes.size > 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte(),
        ) { "Screenshot must be a JPEG" }

        // Gunluk hesap limiti kaldirildi (test); ayni araba / araba basina limit duruyor.
        check(c.countDocuments(Filters.and(Filters.eq("accountId", accountId), Filters.eq("carId", carId))) == 0L) {
            "You already sent a screenshot for this car."
        }
        check(c.countDocuments(Filters.eq("carId", carId)) < MAX_PER_CAR) {
            "We already have enough screenshots for this car. Thanks!"
        }

        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sha = digest.joinToString("") { "%02x".format(it) }
        check(c.countDocuments(Filters.eq("sha256", sha)) == 0L) { "This screenshot was already sent." }

        val counter = counters!!.findOneAndUpdate(
            Filters.eq("_id", "car_submissions"),
            Updates.inc("seq", 1L),
            FindOneAndUpdateOptions().upsert(true).returnDocument(ReturnDocument.AFTER),
        )
        val seq = (counter?.get("seq") as Number).toLong()
        c.insertOne(
            Document("seq", seq)
                .append("accountId", accountId)
                .append("carId", carId)
                .append("sha256", sha)
                .append("image", Binary(bytes))
                .append("createdAt", Date()),
        )
        return seq
    }

    /** seq > since olan gonderimler (en fazla limit) ve donen son seq. */
    fun since(since: Long, limit: Int): Pair<JsonArray, Long> {
        val out = JsonArray()
        val c = col ?: return out to since
        var last = since
        c.find(Filters.gt("seq", since))
            .sort(Document("seq", 1))
            .limit(limit)
            .forEach { d ->
                val image = d.get("image", Binary::class.java)?.data ?: return@forEach
                val seq = (d.get("seq") as Number).toLong()
                out.add(
                    JsonObject().apply {
                        addProperty("seq", seq)
                        addProperty("carId", (d.get("carId") as Number).toInt())
                        addProperty("accountId", d.getString("accountId"))
                        addProperty("createdAt", d.getDate("createdAt")?.time ?: 0L)
                        addProperty("image", Base64.getEncoder().encodeToString(image))
                    },
                )
                last = seq
            }
        return out to last
    }

    companion object {
        const val MAX_IMAGE_BYTES = 700_000
        const val MAX_REQUEST_CHARS = 1_000_000
        const val MAX_PER_CAR = 4

        fun fromEnvironment() = CarSubmissionStore(
            mongoUri = System.getenv("MONGO_URI")?.takeIf { it.isNotBlank() },
            dbName = System.getenv("MONGO_DB_NAME")?.takeIf { it.isNotBlank() } ?: "madplus",
        )
    }
}
