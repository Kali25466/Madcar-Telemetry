package com.madplus.lobby

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicReference













class LeagueDirectory(private val syncKey: String?) {

    private data class Snapshot(val leagues: List<JsonObject>, val syncedAt: Long)

    private val current = AtomicReference(Snapshot(emptyList(), 0L))

    val configured: Boolean get() = !syncKey.isNullOrBlank()

    fun sync(providedKey: String?, rawBody: String): Int {
        val key = syncKey?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("League sync is not configured on this server")
        if (providedKey == null || !MessageDigest.isEqual(key.toByteArray(), providedKey.toByteArray())) {
            throw SecurityException("Invalid league sync key")
        }
        require(rawBody.length <= MAX_BODY_CHARS) { "League payload too large" }

        val root = JsonParser.parseString(rawBody)
        require(root.isJsonObject) { "Expected a JSON object" }
        val array = root.asJsonObject.get("leagues")?.takeIf { it.isJsonArray }?.asJsonArray
            ?: throw IllegalArgumentException("leagues array is required")

        val leagues = array
            .filter { it.isJsonObject }
            .map { it.asJsonObject }
            .filter { guildIdOf(it)?.matches(GUILD_ID) == true }
            .distinctBy { guildIdOf(it) }
            .take(MAX_LEAGUES)

        current.set(Snapshot(leagues, System.currentTimeMillis()))
        return leagues.size
    }

    
    fun list(): JsonObject {
        val snapshot = current.get()
        val out = JsonArray()
        for (league in snapshot.leagues) {
            val summary = publicCopy(league)
            summary.remove("standings")
            summary.get("calendar")?.takeIf { it.isJsonArray }?.asJsonArray?.let { calendar ->
                val trimmed = JsonArray()
                calendar.take(3).forEach { trimmed.add(it) }
                summary.add("calendar", trimmed)
            }
            out.add(summary)
        }
        return JsonObject().apply {
            add("leagues", out)
            addProperty("syncedAt", snapshot.syncedAt)
        }
    }

    fun get(guildId: String?): JsonObject? {
        if (guildId.isNullOrBlank()) return null
        return current.get().leagues.firstOrNull { guildIdOf(it) == guildId }
    }

    



    private fun publicCopy(league: JsonObject): JsonObject {
        val copy = league.deepCopy()
        copy.get("driverRoles")?.takeIf { it.isJsonArray }?.asJsonArray?.let { roles ->
            val slim = JsonArray()
            for (r in roles) {
                if (!r.isJsonObject) continue
                val o = r.asJsonObject
                slim.add(JsonObject().apply {
                    add("name", o.get("name"))
                    add("series", o.get("series"))
                    addProperty("drivers", o.get("members")?.takeIf { it.isJsonArray }?.asJsonArray?.size() ?: 0)
                })
            }
            copy.add("driverRoles", slim)
        }
        copy.get("calendar")?.takeIf { it.isJsonArray }?.asJsonArray?.forEach { e ->
            if (e.isJsonObject) e.asJsonObject.remove("driverRoleIds")
        }
        return copy
    }

    fun getPublic(guildId: String?): JsonObject? = get(guildId)?.let { publicCopy(it) }

    




    fun sessionsFor(discordId: String): JsonObject {
        val now = System.currentTimeMillis()
        val found = ArrayList<Pair<Long, JsonObject>>()
        for (league in current.get().leagues) {
            val roles = league.get("driverRoles")?.takeIf { it.isJsonArray }?.asJsonArray ?: continue
            val myRoles = HashMap<String, String>() 
            for (r in roles) {
                if (!r.isJsonObject) continue
                val o = r.asJsonObject
                val members = o.get("members")?.takeIf { it.isJsonArray }?.asJsonArray ?: continue
                if (members.none { it.isJsonPrimitive && it.asString == discordId }) continue
                val id = o.get("id")?.takeIf { it.isJsonPrimitive }?.asString ?: continue
                myRoles[id] = o.get("name")?.takeIf { it.isJsonPrimitive }?.asString ?: ""
            }
            if (myRoles.isEmpty()) continue

            val calendar = league.get("calendar")?.takeIf { it.isJsonArray }?.asJsonArray ?: continue
            for (e in calendar) {
                if (!e.isJsonObject) continue
                val ev = e.asJsonObject
                val startsAt = ev.get("startsAt")?.takeIf { it.isJsonPrimitive }?.asLong
                if (startsAt != null && startsAt < now - 2L * 60L * 60L * 1000L) continue
                val ids = ev.get("driverRoleIds")?.takeIf { it.isJsonArray }?.asJsonArray ?: continue
                val roleName = ids.firstNotNullOfOrNull { id ->
                    id.takeIf { it.isJsonPrimitive }?.asString?.let { myRoles[it] }
                } ?: continue

                found += (startsAt ?: Long.MAX_VALUE) to JsonObject().apply {
                    add("guildId", league.get("guildId"))
                    add("leagueName", league.get("name"))
                    addProperty("hasIcon", league.get("iconUrl")?.isJsonPrimitive == true)
                    add("title", ev.get("title"))
                    add("series", ev.get("series"))
                    add("track", ev.get("track"))
                    add("host", ev.get("host"))
                    if (startsAt != null) addProperty("startsAt", startsAt) else add("startsAt", com.google.gson.JsonNull.INSTANCE)
                    add("timeText", ev.get("timeText"))
                    addProperty("roleName", roleName)
                }
            }
        }
        val sessions = JsonArray()
        found.sortedBy { it.first }.take(20).forEach { sessions.add(it.second) }
        return JsonObject().apply { add("sessions", sessions) }
    }

    
    
    
    

    private val records = AtomicReference("{\"tracks\":[],\"syncedAt\":0}")

    fun syncRecords(providedKey: String?, rawBody: String): Int {
        val key = syncKey?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("League sync is not configured on this server")
        if (providedKey == null || !MessageDigest.isEqual(key.toByteArray(), providedKey.toByteArray())) {
            throw SecurityException("Invalid league sync key")
        }
        require(rawBody.length <= MAX_BODY_CHARS) { "Records payload too large" }
        val root = JsonParser.parseString(rawBody)
        require(root.isJsonObject) { "Expected a JSON object" }
        val tracks = root.asJsonObject.get("tracks")?.takeIf { it.isJsonArray }?.asJsonArray
            ?: throw IllegalArgumentException("tracks array is required")
        val out = JsonObject().apply {
            add("tracks", tracks)
            addProperty("syncedAt", System.currentTimeMillis())
        }
        records.set(out.toString())
        return tracks.size()
    }

    fun records(): String = records.get()

    
    
    
    

    private val bootId: String = java.util.UUID.randomUUID().toString()
    private val raceReports = java.util.concurrent.ConcurrentLinkedDeque<JsonObject>()
    private val reportSeq = java.util.concurrent.atomic.AtomicLong(0)

    /** MONGO_URI varsa raporlar kalici tutulur; yoksa eski bellek-ici davranis. */
    var reportStore: RaceReportStore? = null

    fun addRaceReport(discordId: String, rawBody: String): Long {
        require(rawBody.length <= 64_000) { "Report too large" }
        val root = JsonParser.parseString(rawBody)
        require(root.isJsonObject) { "Expected a JSON object" }
        val report = root.asJsonObject
        val entries = report.get("entries")?.takeIf { it.isJsonArray }?.asJsonArray
            ?: throw IllegalArgumentException("entries array is required")
        require(entries.size() in 2..40) { "A race needs 2 to 40 entries" }
        report.addProperty("reporterDiscordId", discordId)
        report.addProperty("receivedAt", System.currentTimeMillis())

        reportStore?.takeIf { it.available }?.let { return it.add(report) }

        val seq = reportSeq.incrementAndGet()
        report.addProperty("seq", seq)
        raceReports.addLast(report)
        while (raceReports.size > 3000) raceReports.pollFirst()
        return seq
    }

    fun raceReportsSince(providedKey: String?, since: Long, boot: String?): String {
        requireSyncKey(providedKey)

        reportStore?.takeIf { it.available }?.let { store ->
            val from = if (boot == RaceReportStore.BOOT_ID) since else 0L
            val (list, last) = store.since(from, 500)
            val arr = JsonArray()
            list.forEach { arr.add(it) }
            return JsonObject().apply {
                addProperty("bootId", RaceReportStore.BOOT_ID)
                addProperty("lastSeq", last)
                add("reports", arr)
            }.toString()
        }

        val from = if (boot == bootId) since else 0L
        val out = JsonArray()
        for (r in raceReports) {
            if ((r.get("seq")?.asLong ?: 0L) > from) out.add(r)
            if (out.size() >= 500) break
        }
        return JsonObject().apply {
            addProperty("bootId", bootId)
            addProperty("lastSeq", reportSeq.get())
            add("reports", out)
        }.toString()
    }

    

    private val ratings = AtomicReference<Map<String, JsonObject>>(emptyMap())
    private val topDrivers = AtomicReference<List<JsonObject>>(emptyList())

    /** raceId -> { track, at, results:[{id,name,place,dnf}] } (Chamy tarafindan rating ile birlikte gonderilir). */
    private val raceDetails = AtomicReference(JsonObject())

    private data class Presence(val state: String, val at: Long)

    private val presence = java.util.concurrent.ConcurrentHashMap<String, Presence>()

    /** Uygulamanin yolladigi Discord avatar adresi (Chamy'ninkinden once gelir). */
    private val appAvatars = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Uygulamadan gelen kalp atisi: "online" (uygulama/servis acik), "race" (yarista) ya da "offline". */
    fun beat(discordId: String, state: String?, avatarUrl: String?) {
        val s = when (state) {
            "race", "offline" -> state
            else -> "online"
        }
        if (presence.size > MAX_PRESENCE && !presence.containsKey(discordId)) {
            val cutoff = System.currentTimeMillis() - PRESENCE_TTL_MS
            presence.entries.removeIf { it.value.at < cutoff }
        }
        presence[discordId] = Presence(s, System.currentTimeMillis())
        avatarUrl?.takeIf { it.startsWith("https://cdn.discordapp.com/") && it.length <= 300 }
            ?.let { appAvatars[discordId] = it }
    }

    private fun presenceOf(discordId: String): String {
        val p = presence[discordId] ?: return "offline"
        return if (System.currentTimeMillis() - p.at > PRESENCE_TTL_MS) "offline" else p.state
    }

    /** Su an acik olan Discord girisli kullanicilar: toplam, yarista olanlar, son 15 dk ve 1 saat icinde gorulenler. */
    fun presenceStats(): JsonObject {
        val now = System.currentTimeMillis()
        var online = 0; var race = 0; var last15 = 0; var lastHour = 0
        for (p in presence.values) {
            val age = now - p.at
            if (age <= PRESENCE_TTL_MS && p.state != "offline") {
                online++
                if (p.state == "race") race++
            }
            if (age <= 15L * 60_000L) last15++
            if (age <= 60L * 60_000L) lastHour++
        }
        return JsonObject().apply {
            addProperty("onlineNow", online)
            addProperty("inRace", race)
            addProperty("seenLast15Min", last15)
            addProperty("seenLastHour", lastHour)
        }
    }

    /** Anlik durum + avatar eklenmis kopya; [history] false ise gecmis cikarilir. */
    private fun decorate(d: JsonObject, history: Boolean): JsonObject {
        val copy = d.deepCopy()
        if (!history) copy.remove("history")
        val id = copy.get("discordId")?.takeIf { it.isJsonPrimitive }?.asString
        if (id != null) {
            copy.addProperty("presence", presenceOf(id))
            appAvatars[id]?.let { copy.addProperty("avatarUrl", it) }
        }
        return copy
    }

    fun syncRatings(providedKey: String?, rawBody: String): Int {
        requireSyncKey(providedKey)
        require(rawBody.length <= MAX_BODY_CHARS) { "Ratings payload too large" }
        val root = JsonParser.parseString(rawBody)
        require(root.isJsonObject) { "Expected a JSON object" }
        val drivers = root.asJsonObject.get("drivers")?.takeIf { it.isJsonArray }?.asJsonArray
            ?: throw IllegalArgumentException("drivers array is required")
        val byId = HashMap<String, JsonObject>()
        for (d in drivers) {
            if (!d.isJsonObject) continue
            val id = d.asJsonObject.get("discordId")?.takeIf { it.isJsonPrimitive }?.asString ?: continue
            byId[id] = d.asJsonObject
        }
        ratings.set(byId)
        val top = byId.values
            .filter { it.get("placement")?.asBoolean == false }
            .sortedByDescending { it.get("rating")?.asDouble ?: 0.0 }
            .take(TOP_SIZE)
        topDrivers.set(top)
        // Yaris sonuc tablolari yalnizca doluysa degisir (bot yeni acildiginda bos gelebilir).
        root.asJsonObject.get("races")?.takeIf { it.isJsonObject && it.asJsonObject.size() > 0 }
            ?.let { raceDetails.set(it.asJsonObject) }
        return byId.size
    }

    fun ratingFor(discordId: String): JsonObject? = ratings.get()[discordId]

    /** Ilk [TOP_SIZE] yerlesmis surucu, anlik durumlariyla (history'siz). */
    fun ratingTop(): String {
        val arr = JsonArray()
        for (d in topDrivers.get()) arr.add(decorate(d, history = false))
        return JsonObject().apply { add("drivers", arr) }.toString()
    }

    /** Baska bir suruculun profili (history dahil) + durum. */
    fun driverProfile(discordId: String): JsonObject? =
        ratings.get()[discordId]?.let { decorate(it, history = true) }

    /** Tek bir yarisin pist adi ve siralamasi; sonuc satirlarina tiklanabilirlik icin durum eklenir. */
    fun raceDetail(raceId: String): JsonObject? {
        val race = raceDetails.get().get(raceId)?.takeIf { it.isJsonObject }?.asJsonObject?.deepCopy() ?: return null
        race.get("results")?.takeIf { it.isJsonArray }?.asJsonArray?.forEach { row ->
            val o = row.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
            val id = o.get("id")?.takeIf { it.isJsonPrimitive }?.asString ?: return@forEach
            o.addProperty("presence", presenceOf(id))
            appAvatars[id]?.let { o.addProperty("avatarUrl", it) }
        }
        return race
    }

    /** Oda kodundan (SessionCode.forRace) yarisi bulur; yoksa null. */
    fun raceByCode(code: String): JsonObject? {
        val races = raceDetails.get()
        for (id in races.keySet()) {
            if (SessionCode.forRace(id) == code) {
                return raceDetail(id)?.also { it.addProperty("raceId", id) }
            }
        }
        return null
    }

    /** Chamy'ye ozel uclar (ornegin arac ekran goruntuleri) icin ayni anahtar kontrolu. */
    fun verifyKey(providedKey: String?) = requireSyncKey(providedKey)

    private fun requireSyncKey(providedKey: String?) {
        val key = syncKey?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("League sync is not configured on this server")
        if (providedKey == null || !MessageDigest.isEqual(key.toByteArray(), providedKey.toByteArray())) {
            throw SecurityException("Invalid league sync key")
        }
    }

    private fun guildIdOf(league: JsonObject): String? =
        league.get("guildId")?.takeIf { it.isJsonPrimitive }?.asString

    
    
    
    

    private data class CachedImage(val bytes: ByteArray, val contentType: String, val fetchedAt: Long)

    private val images = java.util.concurrent.ConcurrentHashMap<String, CachedImage>()

    private val http: java.net.http.HttpClient = java.net.http.HttpClient.newBuilder()
        .connectTimeout(java.time.Duration.ofSeconds(10))
        .followRedirects(java.net.http.HttpClient.Redirect.NORMAL)
        .build()

    
    fun image(guildId: String?, kind: String?): Pair<ByteArray, String>? {
        val league = get(guildId) ?: return null
        val field = when (kind) {
            "icon" -> "iconUrl"
            "banner" -> "bannerUrl"
            else -> return null
        }
        val url = league.get(field)
            ?.takeIf { it.isJsonPrimitive }
            ?.asString
            ?.takeIf { it.startsWith("https://cdn.discordapp.com/") }
            ?: return null

        return fetchCdn(url)
    }

    



    fun fetchCdn(rawUrl: String?): Pair<ByteArray, String>? {
        val url = rawUrl?.takeIf { it.startsWith("https://cdn.discordapp.com/") } ?: return null
        val now = System.currentTimeMillis()
        images[url]?.takeIf { now - it.fetchedAt < IMAGE_TTL_MS }?.let { return it.bytes to it.contentType }

        val request = java.net.http.HttpRequest.newBuilder(java.net.URI.create(url))
            .timeout(java.time.Duration.ofSeconds(15))
            .header("User-Agent", "MadPlusLobby/1.0 (+https://github.com/Madplus-Telemetry)")
            .GET()
            .build()
        val response = runCatching {
            http.send(request, java.net.http.HttpResponse.BodyHandlers.ofByteArray())
        }.getOrNull() ?: return null
        if (response.statusCode() != 200) return null
        val bytes = response.body()
        if (bytes.isEmpty() || bytes.size > MAX_IMAGE_BYTES) return null
        val type = response.headers().firstValue("content-type").orElse("image/png")

        if (images.size > MAX_CACHED_IMAGES) images.clear()
        images[url] = CachedImage(bytes, type, now)
        return bytes to type
    }

    companion object {
        private const val MAX_BODY_CHARS = 4_000_000
        private const val MAX_LEAGUES = 200
        private const val TOP_SIZE = 15
        private const val PRESENCE_TTL_MS = 100_000L
        private const val MAX_PRESENCE = 20_000
        private const val IMAGE_TTL_MS = 6L * 60L * 60L * 1000L
        private const val MAX_IMAGE_BYTES = 5 * 1024 * 1024
        private const val MAX_CACHED_IMAGES = 400
        private val GUILD_ID = Regex("\\d{15,21}")

        fun fromEnvironment(): LeagueDirectory =
            LeagueDirectory(System.getenv("MADPLUS_LEAGUE_SYNC_KEY")?.trim()?.takeIf { it.isNotEmpty() })
    }
}

data class LeagueSyncResponse(val leagues: Int)
