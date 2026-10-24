package com.madplus.lobby

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.mongodb.client.MongoClient
import com.mongodb.client.MongoClients
import com.mongodb.client.model.Filters
import com.mongodb.client.model.IndexOptions
import com.mongodb.client.model.Indexes
import org.bson.Document
import org.bson.types.Binary
import org.bson.types.ObjectId
import java.security.MessageDigest
import java.util.Base64
import java.util.Date
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

enum class TrainingSubmitResult { STORED, OPTED_OUT, QUOTA_EXCEEDED }

data class TrainingSubmitResponse(val status: String)
data class TrainingOptOutRequest(val discordId: String? = null)

/**
 * Chamy egitim verisi deposu (MongoDB -- ekosistemin geri kalaniyla ayni veritabani turu).
 *
 * Gizlilik: Discord ID'si SAKLANMAZ. Her katilimci, gizli bir tuzla (MADPLUS_TRAINING_SALT)
 * uretilen HMAC takma kimligiyle (contributor) tutulur. Tuzu bilmeyen biri veriden
 * Discord hesabina ulasamaz; ama biz "verimi silin" talebinde ayni hesabi bulup silebiliriz.
 *
 * Ortam degiskenleri:
 *  - MONGO_URI                       -> baglanti dizesi (mongodb://... veya mongodb+srv://...)
 *  - MADPLUS_TRAINING_ENABLED=true   -> toplama acik (varsayilan KAPALI; istemci 503 alir, bekler)
 *  - MADPLUS_TRAINING_SALT           -> takma kimlik tuzu. AYARLA ve bir daha DEGISTIRME:
 *                                       degisirse eski veriler silme taleplerinde bulunamaz.
 *  - MADPLUS_TRAINING_EXPORT_KEY     -> disa aktarma / opt-out uclari icin anahtar
 */
class TrainingStore private constructor(
    mongoUri: String?,
    dbName: String,
    salt: String,
    private val exportKey: String?,
    switchOn: Boolean,
) {
    private val client: MongoClient? = mongoUri?.let { MongoClients.create(it) }
    private val chunks = client?.getDatabase(dbName)?.getCollection("training_chunks")
    private val optouts = client?.getDatabase(dbName)?.getCollection("training_optout")

    /** Veritabani var mi (disa aktarma / opt-out icin yeterli). */
    val available: Boolean = client != null

    /** Istemcilerden yeni veri kabul ediliyor mu. */
    val collecting: Boolean = switchOn && available

    private val hmacKey = SecretKeySpec(salt.toByteArray(Charsets.UTF_8), "HmacSHA256")

    init {
        chunks?.createIndex(Indexes.ascending("contributor", "createdAt"))
        optouts?.createIndex(Indexes.ascending("contributor"), IndexOptions().unique(true))
    }

    fun contributorOf(discordId: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(hmacKey)
        val digest = mac.doFinal("training:$discordId".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    fun submit(discordId: String, raw: String): TrainingSubmitResult {
        check(collecting) { "Training data collection is disabled" }
        val col = chunks ?: error("Training store is not configured")
        val body = runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull()
            ?: throw IllegalArgumentException("Invalid training chunk")

        val schema = body.intOrNull("schema") ?: throw IllegalArgumentException("schema is required")
        require(schema == 1) { "Unsupported training schema $schema" }
        val samples = body.intOrNull("samples") ?: 0
        require(samples in 1..MAX_SAMPLES) { "Invalid sample count" }
        val track = body.stringOrNull("track")?.take(64)
        val app = body.stringOrNull("app")?.take(32)
        val encoded = body.stringOrNull("csvGz") ?: throw IllegalArgumentException("csvGz is required")
        val payload = Base64.getDecoder().decode(encoded) // gecersizse IllegalArgumentException -> 400
        require(payload.size in 20..MAX_PAYLOAD_BYTES) { "Invalid payload size" }
        require(payload[0] == 0x1f.toByte() && payload[1] == 0x8b.toByte()) { "Payload must be gzip" }

        val contributor = contributorOf(discordId)
        if (optouts?.find(Filters.eq("contributor", contributor))?.first() != null) {
            return TrainingSubmitResult.OPTED_OUT
        }

        val since = Date(System.currentTimeMillis() - 24 * 60 * 60 * 1000L)
        val today = col.countDocuments(
            Filters.and(Filters.eq("contributor", contributor), Filters.gt("createdAt", since)),
        )
        if (today >= DAILY_CHUNK_CAP) return TrainingSubmitResult.QUOTA_EXCEEDED

        col.insertOne(
            Document()
                .append("contributor", contributor)
                .append("track", track)
                .append("schemaVersion", schema)
                .append("samples", samples)
                .append("appVersion", app)
                .append("payload", Binary(payload))
                .append("createdAt", Date()),
        )
        return TrainingSubmitResult.STORED
    }

    /** Kaggle icin disa aktarma: verilen ObjectId'den sonraki parcalar, csvGz base64. */
    fun export(key: String?, after: String?, limit: Int): String {
        requireKey(key)
        val col = chunks ?: error("Training store is not configured")
        val filter = after?.takeIf { it.isNotBlank() }
            ?.let { Filters.gt("_id", ObjectId(it)) }
            ?: Filters.empty()

        val chunksArray = JsonArray()
        var last = after.orEmpty()
        col.find(filter).sort(Document("_id", 1)).limit(limit).forEach { doc ->
            val id = doc.getObjectId("_id")
            last = id.toHexString()
            chunksArray.add(JsonObject().apply {
                addProperty("id", last)
                addProperty("contributor", doc.getString("contributor"))
                addProperty("track", doc.getString("track"))
                addProperty("schema", doc.getInteger("schemaVersion"))
                addProperty("samples", doc.getInteger("samples"))
                addProperty("app", doc.getString("appVersion"))
                addProperty("createdAt", (doc.getDate("createdAt"))?.time ?: 0L)
                addProperty("csvGz", Base64.getEncoder().encodeToString((doc.get("payload") as Binary).data))
            })
        }
        return JsonObject().apply {
            add("chunks", chunksArray)
            addProperty("next", last)
        }.toString()
    }

    /** Yalnizca sayilar: toplam parca, katilimci, pist basina parca / ornek / katilimci. Veri doner YOK. */
    fun stats(key: String?): String {
        requireKey(key)
        val col = chunks ?: error("Training store is not configured")
        val perTrack = JsonArray()
        val all = HashSet<String>()
        var totalChunks = 0L
        var totalSamples = 0L
        col.aggregate(
            listOf(
                com.mongodb.client.model.Aggregates.group(
                    "\$track",
                    com.mongodb.client.model.Accumulators.sum("chunks", 1),
                    com.mongodb.client.model.Accumulators.sum("samples", "\$samples"),
                    com.mongodb.client.model.Accumulators.addToSet("contributors", "\$contributor"),
                ),
            ),
        ).forEach { doc ->
            val contributors = (doc.get("contributors") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
            all.addAll(contributors)
            val c = (doc.get("chunks") as? Number)?.toLong() ?: 0L
            val s = (doc.get("samples") as? Number)?.toLong() ?: 0L
            totalChunks += c
            totalSamples += s
            perTrack.add(JsonObject().apply {
                addProperty("track", doc.getString("_id"))
                addProperty("chunks", c)
                addProperty("samples", s)
                addProperty("contributors", contributors.size)
            })
        }
        return JsonObject().apply {
            addProperty("chunks", totalChunks)
            addProperty("samples", totalSamples)
            addProperty("contributors", all.size)
            addProperty("optedOut", optouts?.countDocuments() ?: 0L)
            add("perTrack", perTrack)
        }.toString()
    }

    /**
     * "Verimi Chamy icin kullanmayin" talebi: kisiyi opt-out listesine ekler ve
     * mevcut tum parcalarini siler. Silinen parca sayisini doner.
     */
    fun optOut(key: String?, discordId: String?): Int {
        requireKey(key)
        val col = chunks ?: error("Training store is not configured")
        val id = discordId?.trim()?.removePrefix("discord:")?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("discordId is required")
        val contributor = contributorOf(id)
        optouts?.updateOne(
            Filters.eq("contributor", contributor),
            Document("\$setOnInsert", Document("contributor", contributor).append("createdAt", Date())),
            com.mongodb.client.model.UpdateOptions().upsert(true),
        )
        return col.deleteMany(Filters.eq("contributor", contributor)).deletedCount.toInt()
    }

    private fun requireKey(key: String?) {
        check(available) { "Training store is not configured" }
        val expected = exportKey ?: throw SecurityException("Training export is not configured")
        val given = key?.trim().orEmpty()
        if (!MessageDigest.isEqual(expected.toByteArray(), given.toByteArray())) {
            throw SecurityException("Invalid training key")
        }
    }

    private fun JsonObject.intOrNull(name: String): Int? =
        get(name)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asInt }.getOrNull() }

    private fun JsonObject.stringOrNull(name: String): String? =
        get(name)?.takeIf { it.isJsonPrimitive }?.asString

    companion object {
        const val MAX_BODY_CHARS = 400_000
        private const val MAX_SAMPLES = 2_000
        private const val MAX_PAYLOAD_BYTES = 256 * 1024
        /** Kisi basi gunluk ~1 saatlik surus (30 sn'lik parcalar). */
        private const val DAILY_CHUNK_CAP = 120

        fun fromEnvironment(): TrainingStore {
            val salt = System.getenv("MADPLUS_TRAINING_SALT")?.takeIf { it.isNotBlank() }
                ?: System.getenv("MADPLUS_TOKEN_SECRET")?.takeIf { it.isNotBlank() }
                ?: "madplus-training-unsalted"
            return TrainingStore(
                mongoUri = System.getenv("MONGO_URI")?.takeIf { it.isNotBlank() },
                dbName = System.getenv("MONGO_DB_NAME")?.takeIf { it.isNotBlank() } ?: "madplus",
                salt = salt,
                exportKey = System.getenv("MADPLUS_TRAINING_EXPORT_KEY")?.trim()?.takeIf { it.isNotEmpty() },
                switchOn = System.getenv("MADPLUS_TRAINING_ENABLED")?.trim()?.lowercase() == "true",
            )
        }
    }
}
