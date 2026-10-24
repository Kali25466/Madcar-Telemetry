package com.madplus.lobby

import com.google.gson.Gson
import com.google.gson.JsonObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * Live race view for people who are not in the room. One phone in the race pushes what it sees
 * (positions, speeds, names) a few times a second; anyone with the share code reads the latest
 * picture. Everything lives in memory and expires on its own; nothing is written to the database.
 * Pedals, steering and other personal channels are never accepted.
 */
class LiveBroadcastService(private val clock: () -> Long = { System.currentTimeMillis() }) {

    class Session(val code: String, val owner: String, val key: String, val startedAt: Long) {
        @Volatile var title: String? = null
        @Volatile var trackId: String? = null
        @Volatile var trackJson: String? = null
        @Volatile var carsJson: String = "[]"
        @Volatile var flag: String? = null
        @Volatile var lap: Int = 0
        @Volatile var seq: Long = 0L
        @Volatile var updatedAt: Long = 0L
        @Volatile var ended: Boolean = false
    }

    data class Started(val code: String, val key: String, val expiresInSeconds: Long)

    private val sessions = ConcurrentHashMap<String, Session>()
    private val byOwner = ConcurrentHashMap<String, String>()
    private val random = SecureRandom()
    private val gson = Gson()

    fun start(owner: String, title: String?): Started {
        purge()
        require(sessions.size < MAX_SESSIONS) { "Live view is busy, try again in a minute" }
        byOwner.remove(owner)?.let { sessions[it]?.ended = true; sessions.remove(it) }
        var code: String
        do { code = newCode() } while (sessions.containsKey(code))
        val session = Session(code, owner, newKey(), clock())
        session.title = title?.trim()?.take(40)?.takeIf { it.isNotEmpty() }
        session.updatedAt = clock()
        sessions[code] = session
        byOwner[owner] = code
        return Started(code, session.key, IDLE_TTL_MS / 1000)
    }

    fun push(code: String, key: String, raw: String, owner: String) {
        val session = sessions[normalize(code) ?: throw IllegalArgumentException("Unknown code")]
            ?: throw IllegalArgumentException("This live view has ended")
        require(session.owner == owner && MessageDigest.isEqual(session.key.toByteArray(), key.toByteArray())) {
            "Not allowed to publish to this live view"
        }
        require(!session.ended) { "This live view has ended" }
        require(raw.length <= MAX_PUSH_CHARS) { "Update is too large" }
        val obj = runCatching { gson.fromJson(raw, JsonObject::class.java) }.getOrNull()
            ?: throw IllegalArgumentException("Invalid JSON")

        val cars = com.google.gson.JsonArray()
        val input = obj.getAsJsonArray("cars")
        if (input != null) {
            for (element in input) {
                if (cars.size() >= MAX_CARS) break
                val c = element.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val id = c.num("id")?.toInt() ?: continue
                val x = c.num("x") ?: continue
                val z = c.num("z") ?: continue
                val out = JsonObject()
                out.addProperty("id", id.coerceIn(0, 255))
                out.addProperty("name", cleanName(c.get("name")?.takeIf { it.isJsonPrimitive }?.asString))
                out.addProperty("x", round2(x))
                out.addProperty("z", round2(z))
                out.addProperty("spd", (c.num("spd") ?: 0.0).toInt().coerceIn(0, 600))
                if (c.get("me")?.takeIf { it.isJsonPrimitive }?.asBoolean == true) out.addProperty("me", true)
                cars.add(out)
            }
        }
        session.carsJson = cars.toString()

        obj.get("trackId")?.takeIf { it.isJsonPrimitive }?.asString?.take(60)?.let { session.trackId = it }
        obj.getAsJsonObject("track")?.let { session.trackJson = sanitizeTrack(it)?.toString() ?: session.trackJson }
        session.flag = obj.get("flag")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it in FLAGS }
        session.lap = (obj.num("lap") ?: 0.0).toInt().coerceIn(0, 999)
        session.seq++
        session.updatedAt = clock()
    }

    /** The picture viewers poll; null when the code is unknown or has expired. */
    fun view(code: String): String? {
        purge()
        val session = sessions[normalize(code) ?: return null] ?: return null
        val now = clock()
        val age = now - session.updatedAt
        val sb = StringBuilder(512)
        sb.append("{\"seq\":").append(session.seq)
        sb.append(",\"live\":").append(!session.ended && age < LIVE_WINDOW_MS)
        sb.append(",\"ageMs\":").append(age)
        sb.append(",\"title\":").append(gson.toJson(session.title))
        sb.append(",\"trackId\":").append(gson.toJson(session.trackId))
        sb.append(",\"lap\":").append(session.lap)
        sb.append(",\"flag\":").append(gson.toJson(session.flag))
        sb.append(",\"track\":").append(session.trackJson ?: "null")
        sb.append(",\"cars\":").append(session.carsJson)
        sb.append('}')
        return sb.toString()
    }

    fun stop(code: String, key: String, owner: String) {
        val normalized = normalize(code) ?: return
        val session = sessions[normalized] ?: return
        require(session.owner == owner && MessageDigest.isEqual(session.key.toByteArray(), key.toByteArray())) {
            "Not allowed to stop this live view"
        }
        session.ended = true
        sessions.remove(normalized)
        byOwner.remove(owner, normalized)
    }

    private fun purge() {
        val now = clock()
        val it = sessions.entries.iterator()
        while (it.hasNext()) {
            val s = it.next().value
            if (now - s.updatedAt > IDLE_TTL_MS || now - s.startedAt > MAX_LIFETIME_MS) {
                s.ended = true
                byOwner.remove(s.owner, s.code)
                it.remove()
            }
        }
    }

    private fun sanitizeTrack(src: JsonObject): JsonObject? {
        val line = src.getAsJsonArray("line") ?: return null
        if (line.size() < 8 || line.size() > MAX_TRACK_POINTS) return null
        val outLine = com.google.gson.JsonArray()
        for (p in line) {
            val a = p.takeIf { it.isJsonArray }?.asJsonArray ?: return null
            if (a.size() < 2) return null
            val x = a[0].takeIf { it.isJsonPrimitive }?.asDouble ?: return null
            val z = a[1].takeIf { it.isJsonPrimitive }?.asDouble ?: return null
            if (!x.isFinite() || !z.isFinite() || kotlin.math.abs(x) > 1e5 || kotlin.math.abs(z) > 1e5) return null
            outLine.add(com.google.gson.JsonArray().also { it.add(round2(x)); it.add(round2(z)) })
        }
        val out = JsonObject()
        out.add("line", outLine)
        val finish = src.getAsJsonArray("finish")
        if (finish != null && finish.size() == 4) {
            val vals = finish.map { it.takeIf { e -> e.isJsonPrimitive }?.asDouble ?: return null }
            if (vals.all { it.isFinite() && kotlin.math.abs(it) < 1e5 }) {
                out.add("finish", com.google.gson.JsonArray().also { a -> vals.forEach { v -> a.add(round2(v)) } })
            }
        }
        return out
    }

    private fun JsonObject.num(key: String): Double? =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble?.takeIf { it.isFinite() }

    private fun round2(v: Double): Double = Math.round(v * 100.0) / 100.0

    private fun cleanName(raw: String?): String =
        (raw ?: "").filter { !it.isISOControl() }.trim().take(20)

    private fun newCode(): String {
        val chars = CharArray(8) { ALPHABET[random.nextInt(ALPHABET.length)] }
        return String(chars, 0, 4) + "-" + String(chars, 4, 4)
    }

    private fun newKey(): String {
        val bytes = ByteArray(18).also { random.nextBytes(it) }
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    companion object {
        private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        const val MAX_SESSIONS = 300
        const val MAX_CARS = 40
        const val MAX_TRACK_POINTS = 600
        const val MAX_PUSH_CHARS = 48 * 1024
        const val LIVE_WINDOW_MS = 10_000L
        const val IDLE_TTL_MS = 10L * 60L * 1000L
        const val MAX_LIFETIME_MS = 8L * 60L * 60L * 1000L
        private val FLAGS = setOf("GREEN", "RED", "DEPLOYED", "ENDING", "CONTROL")

        /** Accepts what a person types (lower case, no dash, O for 0) and returns the stored form. */
        fun normalize(input: String): String? = SessionCode.normalize(input)
    }
}
