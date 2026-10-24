package com.olzhasstik.madplus.net
















































object PhotonLobbyParser {

    private val SPAWN_MARKER = byteArrayOf(0xF5.toByte(), 0x43, 0x33, 0x18)

    private const val MSG_OPERATION_REQUEST = 2
    private const val MSG_EVENT = 4
    private const val OP_JOIN_GAME = 226
    private const val OP_RAISE_EVENT = 253
    private const val EV_SPAWN = 24
    private const val EV_PROPERTIES = 253

    










    fun feed(
        data: ByteArray,
        offset: Int,
        length: Int,
        outbound: Boolean,
        tracker: PhotonPlayerTracker,
    ) {
        if (outbound) PhotonModDetector.scanOutbound(data, offset, length)
        forEachMessage(
            data, offset, length,
            wanted = { type, code -> isWanted(outbound, type, code) },
        ) { body ->
            if (body.size < 3) return@forEachMessage
            val type = body[1].toInt() and 0xFF
            val code = body[2].toInt() and 0xFF
            when {
                outbound && type == MSG_OPERATION_REQUEST && code == OP_JOIN_GAME -> {
                    PhotonModDetector.onJoin()
                    parseRoomCode(body)?.let { newCode ->
                        
                        
                        if (tracker.state.value.roomCode != newCode) tracker.reset(newCode)
                        else tracker.onRoomCode(newCode)
                    }
                }
                outbound && type == MSG_OPERATION_REQUEST && code == OP_RAISE_EVENT ->
                    parseSpawn(body)?.let { tracker.onSpawn(it, isLocal = true) }
                !outbound && type == MSG_EVENT && code == EV_SPAWN ->
                    parseSpawn(body)?.let { tracker.onSpawn(it, isLocal = false) }
                !outbound && type == MSG_EVENT && code == EV_PROPERTIES -> {
                    parsePlayerProperties(body)?.let(tracker::onPlayerProperties)
                    parseRaceResult(body)?.let(tracker::applyRaceResult)
                }
            }
        }
    }

    










    private inline fun forEachMessage(
        data: ByteArray,
        offset: Int,
        length: Int,
        wanted: (type: Int, code: Int) -> Boolean,
        block: (ByteArray) -> Unit,
    ) {
        val end = offset + length
        if (length < 12 || end > data.size) return
        val commandCount = data[offset + 3].toInt() and 0xFF
        var p = offset + 12
        repeat(commandCount) {
            if (p + 12 > end) return
            val type = data[p].toInt() and 0xFF
            val cmdLen = ((data[p + 4].toInt() and 0xFF) shl 24) or
                ((data[p + 5].toInt() and 0xFF) shl 16) or
                ((data[p + 6].toInt() and 0xFF) shl 8) or
                (data[p + 7].toInt() and 0xFF)
            if (cmdLen < 12 || p + cmdLen > end) return
            val bodyStart = when (type) {
                6 -> p + 12
                7 -> p + 16
                else -> -1
            }
            if (bodyStart >= p + 12 && bodyStart + 3 <= p + cmdLen &&
                data[bodyStart] == 0xF3.toByte() &&
                wanted(data[bodyStart + 1].toInt() and 0xFF, data[bodyStart + 2].toInt() and 0xFF)
            ) {
                block(data.copyOfRange(bodyStart, p + cmdLen))
            }
            p += cmdLen
        }
    }

    
    private fun isWanted(outbound: Boolean, type: Int, code: Int): Boolean =
        if (outbound) {
            type == MSG_OPERATION_REQUEST && (code == OP_JOIN_GAME || code == OP_RAISE_EVENT)
        } else {
            type == MSG_EVENT && (code == EV_SPAWN || code == EV_PROPERTIES)
        }

    data class Spawn(val actorNr: Int, val carId: Int)

    data class PlayerInfo(
        val actorNr: Int,
        val nick: String?,
        
        val playerId: String?,
        
        val controlMethod: String?,
    )

    data class RaceEntry(
        val actorNr: Int,
        val nick: String,
        val position: Int?,   
        val bestLap: String,
        val fastestLap: Boolean,
    )

    

    fun parseSpawn(body: ByteArray): Spawn? {
        val i = indexOf(body, SPAWN_MARKER)
        if (i < 0 || i + 10 > body.size) return null
        val actor = u16le(body, i + 4)
        val car = u16le(body, i + 8)
        
        if (car == 0) return null
        return Spawn(actor, car)
    }

    

    fun parsePlayerProperties(body: ByteArray): PlayerInfo? {
        val actor = actorNrOf(body) ?: return null
        val props = readStringProperties(body)
        val nick = props["8"]
        val id = props["3"]
        if (nick == null && id == null) return null
        return PlayerInfo(actor, nick, id, props["m"])
    }

    
    
    
    
    
    

    

    fun parseRaceResult(body: ByteArray): List<RaceEntry>? {
        val start = indexOf(body, "[{".toByteArray())
        if (start < 0) return null
        val end = lastIndexOf(body, "}]".toByteArray())
        if (end < start) return null
        val json = String(body, start, end - start + 2, Charsets.UTF_8)
        return runCatching {
            val arr = org.json.JSONArray(json)
            (0 until arr.length()).mapNotNull { idx ->
                val o = arr.getJSONObject(idx)
                val pos = o.optString("f").toIntOrNull()
                RaceEntry(
                    actorNr = o.optString("i").toIntOrNull() ?: return@mapNotNull null,
                    nick = o.optString("n"),
                    
                    position = pos?.takeIf { it != Int.MAX_VALUE },
                    bestLap = o.optString("b"),
                    fastestLap = o.optString("ib") == "y",
                )
            }
        }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    

    
    fun parseRoomCode(body: ByteArray): String? {
        
        var i = 0
        while (i + 2 < body.size) {
            if (body[i] == 0xFF.toByte()) {
                readStringAt(body, i + 1)?.let { (s, _) ->
                    if (s.isNotBlank() && s.length <= 32) return s
                }
            }
            i++
        }
        return null
    }

    

    private fun actorNrOf(body: ByteArray): Int? {
        val i = lastIndexOf(body, byteArrayOf(0xFE.toByte(), 0x0B))
        if (i < 0 || i + 3 > body.size) return null
        return body[i + 2].toInt() and 0xFF
    }

    



    private fun readStringProperties(body: ByteArray): Map<String, String> {
        val out = HashMap<String, String>(8)
        var i = 0
        while (i < body.size - 2) {
            val key = readStringAt(body, i)
            if (key != null && key.first.length in 1..4) {
                val value = readStringAt(body, key.second)
                if (value != null && value.first.isNotEmpty()) {
                    out[key.first] = value.first
                }
            }
            i++
        }
        return out
    }

    
    private fun readStringAt(data: ByteArray, offset: Int): Pair<String, Int>? {
        if (offset < 0 || offset + 2 > data.size) return null
        return when (data[offset]) {
            0x07.toByte() -> {
                val len = data[offset + 1].toInt() and 0xFF
                if (len == 0 || offset + 2 + len > data.size) return null
                decode(data, offset + 2, len)?.let { it to offset + 2 + len }
            }
            0x73.toByte() -> {
                if (offset + 3 > data.size) return null
                val len = ((data[offset + 1].toInt() and 0xFF) shl 8) or
                    (data[offset + 2].toInt() and 0xFF)
                if (len == 0 || len > 512 || offset + 3 + len > data.size) return null
                decode(data, offset + 3, len)?.let { it to offset + 3 + len }
            }
            else -> null
        }
    }

    private fun decode(data: ByteArray, offset: Int, len: Int): String? {
        val s = runCatching { String(data, offset, len, Charsets.UTF_8) }.getOrNull() ?: return null
        
        return if (s.any { it.code in 0..8 || it.code == 0xFFFD }) null else s
    }

    private fun u16le(d: ByteArray, o: Int): Int =
        (d[o].toInt() and 0xFF) or ((d[o + 1].toInt() and 0xFF) shl 8)

    private fun u32le(d: ByteArray, o: Int): Int =
        (d[o].toInt() and 0xFF) or
            ((d[o + 1].toInt() and 0xFF) shl 8) or
            ((d[o + 2].toInt() and 0xFF) shl 16) or
            ((d[o + 3].toInt() and 0xFF) shl 24)

    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) if (haystack[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }

    private fun lastIndexOf(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (i in haystack.size - needle.size downTo 0) {
            for (j in needle.indices) if (haystack[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }
}
