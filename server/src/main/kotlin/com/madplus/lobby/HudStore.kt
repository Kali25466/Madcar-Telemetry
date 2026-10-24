package com.madplus.lobby

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.mongodb.MongoWriteException
import com.mongodb.client.MongoClients
import com.mongodb.client.model.Filters
import com.mongodb.client.model.IndexOptions
import com.mongodb.client.model.Indexes
import com.mongodb.client.model.Updates
import org.bson.Document
import org.bson.types.Binary
import java.security.SecureRandom
import java.util.Base64
import java.util.Date

/**
 * Topluluk HUD'lari (marketplace).
 *
 * Bir HUD = yerlesim JSON'u + kullandigi resim/font dosyalari. Her HUD 9 haneli bir
 * "eser kodu" alir; kod ile indirilir, ayrica listelenebilir. Ayni kullanicinin ayni
 * yerlesimi tekrar yayinlamasi yeni kod uretmez, mevcut kaydi gunceller.
 *
 * Tarama: dosyalar yayinlanirken scanStatus = "unscanned" olarak kaydedilir.
 * HUD_REQUIRE_SCAN=true yapildiginda yalnizca "clean" olanlar listelenir/indirilir;
 * gercek tarayici eklenene kadar varsayilan kapali (herkes gorur).
 */
class HudStore private constructor(
    mongoUri: String?,
    dbName: String,
    private val requireScan: Boolean,
) {
    private val col = mongoUri?.let {
        MongoClients.create(it).getDatabase(dbName).getCollection("community_huds")
    }

    val available: Boolean = col != null

    init {
        col?.createIndex(Indexes.descending("createdAt"))
        col?.createIndex(Indexes.descending("downloads"))
        col?.createIndex(
            Indexes.ascending("ownerId", "layoutId"),
            IndexOptions().unique(true),
        )
    }

    private val random = SecureRandom()

    /** Yayinla (veya ayni yerlesimi guncelle). Doner: eser kodu. */
    fun publish(ownerId: String, body: String): String {
        val c = col ?: error("Marketplace storage is not configured")
        if (body.length > MAX_BODY_CHARS) throw IllegalArgumentException("HUD is too large")
        val root = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
            ?: throw IllegalArgumentException("Invalid HUD package")

        val name = root.str("name")?.trim()?.take(MAX_NAME)?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("HUD name is required")
        val author = root.str("author")?.trim()?.take(MAX_NAME)?.takeIf { it.isNotEmpty() } ?: "Unknown"

        val layout = runCatching { root.getAsJsonObject("layout") }.getOrNull()
            ?: throw IllegalArgumentException("Layout is missing")
        val description = (root.str("description") ?: layout.str("description") ?: "")
            .trim().take(MAX_DESCRIPTION)
        val category = (root.str("category") ?: layout.str("category"))
            ?.takeIf { it in CATEGORIES } ?: "hud"
        val layoutText = layout.toString()
        if (layoutText.toByteArray().size > MAX_LAYOUT_BYTES) throw IllegalArgumentException("Layout is too large")
        val blocks = runCatching { layout.getAsJsonArray("blocks") }.getOrNull() ?: JsonArray()
        if (blocks.size() > MAX_BLOCKS) throw IllegalArgumentException("Too many elements")
        val layoutId = layout.str("id")?.takeIf { ID.matches(it) }
            ?: throw IllegalArgumentException("Layout id is invalid")

        val assetsJson = runCatching { root.getAsJsonObject("assets") }.getOrNull() ?: JsonObject()
        if (assetsJson.size() > MAX_ASSETS) throw IllegalArgumentException("Too many custom files")
        val assetDocs = ArrayList<Document>()
        var total = 0
        for ((ref, value) in assetsJson.entrySet()) {
            if (!ASSET_REF.matches(ref)) throw IllegalArgumentException("Invalid file name")
            val bytes = runCatching { Base64.getDecoder().decode(value.asString) }.getOrNull()
                ?: throw IllegalArgumentException("Invalid file data")
            if (bytes.size > MAX_ASSET_BYTES) throw IllegalArgumentException("A file is too large")
            total += bytes.size
            if (total > MAX_TOTAL_ASSET_BYTES) throw IllegalArgumentException("HUD files are too large")
            if (!magicMatches(ref, bytes)) throw IllegalArgumentException("File content does not match its type")
            assetDocs.add(Document("ref", ref).append("data", Binary(bytes)))
        }
        // Yerlesimin bekledigi her ozel dosya pakette olmali.
        val present = assetsJson.keySet()
        for (needed in referencedAssets(layoutText)) {
            if (needed !in present) throw IllegalArgumentException("Missing file: $needed")
        }

        val now = Date()
        val ownerLayout = Filters.and(Filters.eq("ownerId", ownerId), Filters.eq("layoutId", layoutId))
        val canvasW = layout.num("canvasW", 800)
        val canvasH = layout.num("canvasH", 450)

        val existing = c.find(ownerLayout).first()
        if (existing != null) {
            c.updateOne(
                Filters.eq("_id", existing.getString("_id")),
                Updates.combine(
                    Updates.set("name", name),
                    Updates.set("author", author),
                    Updates.set("description", description),
                    Updates.set("category", category),
                    Updates.set("layout", layoutText),
                    Updates.set("assets", assetDocs),
                    Updates.set("blockCount", blocks.size()),
                    Updates.set("canvasW", canvasW),
                    Updates.set("canvasH", canvasH),
                    Updates.set("updatedAt", now),
                    Updates.set("scanStatus", "unscanned"),
                ),
            )
            return existing.getString("_id")
        }

        if (c.countDocuments(Filters.eq("ownerId", ownerId)) >= MAX_PER_OWNER) {
            throw IllegalArgumentException("You have reached the limit of $MAX_PER_OWNER published HUDs")
        }
        repeat(8) {
            val code = newCode()
            val doc = Document("_id", code)
                .append("ownerId", ownerId)
                .append("layoutId", layoutId)
                .append("name", name)
                .append("author", author)
                .append("description", description)
                .append("category", category)
                .append("layout", layoutText)
                .append("assets", assetDocs)
                .append("blockCount", blocks.size())
                .append("canvasW", canvasW)
                .append("canvasH", canvasH)
                .append("downloads", 0)
                .append("scanStatus", "unscanned")
                .append("createdAt", now)
                .append("updatedAt", now)
            try {
                c.insertOne(doc)
                return code
            } catch (e: MongoWriteException) {
                // kod cakismasi veya eszamanli yayin -> mevcut kaydi don ya da yeni kod dene
                val raced = c.find(ownerLayout).first()
                if (raced != null) return raced.getString("_id")
            }
        }
        error("Could not allocate a share code")
    }

    /** Kodla tam paket (yerlesim + dosyalar). Indirme sayacini arttirir. */
    fun fetchByCode(rawCode: String, countDownload: Boolean = true): String? {
        val c = col ?: return null
        val code = normalizeCode(rawCode) ?: return null
        val doc = c.find(visible(Filters.eq("_id", code))).first() ?: return null
        // The counter is best effort: a blocked or full database must not stop the download itself.
        if (countDownload) runCatching { c.updateOne(Filters.eq("_id", code), Updates.inc("downloads", 1)) }
        val assets = JsonObject()
        (doc.getList("assets", Document::class.java) ?: emptyList()).forEach { a ->
            val data = a.get("data", Binary::class.java)?.data ?: return@forEach
            assets.addProperty(a.getString("ref"), Base64.getEncoder().encodeToString(data))
        }
        return JsonObject().apply {
            addProperty("code", code)
            addProperty("name", doc.getString("name"))
            addProperty("author", doc.getString("author"))
            addProperty("description", doc.getString("description") ?: "")
            addProperty("category", doc.getString("category") ?: "hud")
            addProperty("downloads", (doc.get("downloads") as? Number)?.toInt() ?: 0)
            add("layout", JsonParser.parseString(doc.getString("layout")))
            add("assets", assets)
        }.toString()
    }

    /** Dosyasiz liste: sort = "new" | "popular". */
    fun list(sort: String, limit: Int, skip: Int, query: String?, category: String? = null): String {
        val out = JsonArray()
        val c = col
        if (c != null) {
            val byName = query?.trim()?.take(40)?.takeIf { it.isNotEmpty() }
                ?.let { Filters.regex("name", java.util.regex.Pattern.quote(it), "i") }
                ?: Filters.exists("_id")
            val search = category?.takeIf { it in CATEGORIES }?.let { wanted ->
                // HUDs published before categories existed have no field and count as "hud".
                val match = if (wanted == "hud") {
                    Filters.or(Filters.eq("category", "hud"), Filters.exists("category", false))
                } else Filters.eq("category", wanted)
                Filters.and(byName, match)
            } ?: byName
            val order = if (sort == "popular") Document("downloads", -1).append("createdAt", -1)
            else Document("createdAt", -1)
            c.find(visible(search))
                .projection(Document("assets", 0).append("layout", 0).append("ownerId", 0))
                .sort(order)
                .skip(skip)
                .limit(limit)
                .forEach { d ->
                    out.add(JsonObject().apply {
                        addProperty("code", d.getString("_id"))
                        addProperty("name", d.getString("name"))
                        addProperty("author", d.getString("author"))
                        addProperty("description", d.getString("description") ?: "")
                        addProperty("category", d.getString("category") ?: "hud")
                        addProperty("downloads", (d.get("downloads") as? Number)?.toInt() ?: 0)
                        addProperty("blocks", (d.get("blockCount") as? Number)?.toInt() ?: 0)
                        addProperty("canvasW", (d.get("canvasW") as? Number)?.toInt() ?: 800)
                        addProperty("canvasH", (d.get("canvasH") as? Number)?.toInt() ?: 450)
                        addProperty("createdAt", d.getDate("createdAt")?.time ?: 0L)
                    })
                }
        }
        return JsonObject().apply { add("huds", out) }.toString()
    }

    /** Sahibin yayinladiklari (taramadan bagimsiz, kendi listesi). */
    fun listMine(ownerId: String): String {
        val out = JsonArray()
        col?.find(Filters.eq("ownerId", ownerId))
            ?.projection(Document("assets", 0).append("layout", 0))
            ?.sort(Document("createdAt", -1))
            ?.limit(MAX_PER_OWNER)
            ?.forEach { d ->
                out.add(JsonObject().apply {
                    addProperty("code", d.getString("_id"))
                    addProperty("name", d.getString("name"))
                    addProperty("layoutId", d.getString("layoutId"))
                    addProperty("category", d.getString("category") ?: "hud")
                    addProperty("downloads", (d.get("downloads") as? Number)?.toInt() ?: 0)
                    addProperty("scanStatus", d.getString("scanStatus"))
                })
            }
        return JsonObject().apply { add("huds", out) }.toString()
    }

    fun delete(ownerId: String, rawCode: String): Boolean {
        val c = col ?: return false
        val code = normalizeCode(rawCode) ?: return false
        return c.deleteOne(Filters.and(Filters.eq("_id", code), Filters.eq("ownerId", ownerId))).deletedCount > 0
    }

    private fun visible(filter: org.bson.conversions.Bson): org.bson.conversions.Bson =
        if (requireScan) Filters.and(filter, Filters.eq("scanStatus", "clean")) else filter

    private fun newCode(): String {
        val sb = StringBuilder(9)
        sb.append(1 + random.nextInt(9))
        repeat(8) { sb.append(random.nextInt(10)) }
        return sb.toString()
    }

    private fun JsonObject.str(name: String): String? =
        get(name)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString

    private fun JsonObject.num(name: String, def: Int): Int =
        get(name)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }
            ?.let { runCatching { it.asDouble.toInt() }.getOrNull() }
            ?.coerceIn(1, 4000) ?: def

    companion object {
        const val MAX_NAME = 40
        const val MAX_BLOCKS = 60
        const val MAX_ASSETS = 12
        const val MAX_LAYOUT_BYTES = 128 * 1024
        const val MAX_DESCRIPTION = 300
        val CATEGORIES = setOf("hud", "lap_timer", "delta", "flags")
        const val MAX_ASSET_BYTES = 2 * 1024 * 1024
        const val MAX_TOTAL_ASSET_BYTES = 6 * 1024 * 1024
        const val MAX_BODY_CHARS = 9 * 1024 * 1024
        const val MAX_PER_OWNER = 25

        private val ID = Regex("^[A-Za-z0-9_-]{1,40}$")
        private val ASSET_REF = Regex("^[a-f0-9]{16}\\.(png|ttf|otf)$")
        private val ASSET_IN_TEXT = Regex("[a-f0-9]{16}\\.(?:png|ttf|otf)")

        /** Eser kodu 9 haneli; "123-456-789" / bosluklu yazimlari da kabul edilir. */
        fun normalizeCode(raw: String?): String? {
            val digits = raw?.filter { it.isDigit() } ?: return null
            return digits.takeIf { it.length == 9 }
        }

        fun referencedAssets(layoutText: String): Set<String> =
            ASSET_IN_TEXT.findAll(layoutText).map { it.value }.toSet()

        fun magicMatches(ref: String, b: ByteArray): Boolean {
            if (b.size < 8) return false
            val head = String(b, 0, 4, Charsets.ISO_8859_1)
            val sfnt = b[0] == 0.toByte() && b[1] == 1.toByte() && b[2] == 0.toByte() && b[3] == 0.toByte()
            return when (ref.substringAfterLast('.')) {
                "png" -> b[0] == 0x89.toByte() && head.substring(1) == "PNG"
                "ttf" -> sfnt || head == "true"
                "otf" -> head == "OTTO" || sfnt
                else -> false
            }
        }

        fun fromEnvironment() = HudStore(
            mongoUri = System.getenv("MONGO_URI")?.takeIf { it.isNotBlank() },
            dbName = System.getenv("MONGO_DB_NAME")?.takeIf { it.isNotBlank() } ?: "madplus",
            requireScan = System.getenv("HUD_REQUIRE_SCAN")?.equals("true", ignoreCase = true) == true,
        )
    }
}
