package com.olzhasstik.madplus.net

import android.os.SystemClock
import android.util.Log
import org.json.JSONArray
import kotlin.math.min


object PhotonClassificationParser {
    data class Entry(
        val position: Int,
        val playerId: Int,
        val name: String,
        val bestLapMillis: Long?,
        val gapMillis: Long?,
        val valid: Boolean,
    )

    fun parse(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): List<Entry> {
        if (offset < 0 || length <= 0 || offset > data.size || length > data.size - offset) {
            return emptyList()
        }
        val text = String(data, offset, length, Charsets.UTF_8)
        var searchFrom = 0
        while (searchFrom < text.length) {
            val start = text.indexOf('[', searchFrom)
            if (start < 0) return emptyList()
            val end = text.indexOf(']', start)
            if (end < 0) return emptyList()
            val array = runCatching { JSONArray(text.substring(start, end + 1)) }.getOrNull()
            if (array != null) {
                val parsed = buildList(array.length()) {
                    for (index in 0 until array.length()) {
                        val item = array.optJSONObject(index) ?: continue
                        val playerId = item.optString("i").toIntOrNull() ?: continue
                        val name = item.optString("n").trim()
                        if (name.isEmpty()) continue
                        add(
                            Entry(
                                position = item.optString("f").toIntOrNull()?.plus(1) ?: index + 1,
                                playerId = playerId,
                                name = name,
                                bestLapMillis = parseTime(item.optString("b")),
                                gapMillis = parseTime(item.optString("g").ifEmpty { item.optString("gap") }),
                                valid = item.optString("ib").equals("y", ignoreCase = true),
                            ),
                        )
                    }
                }
                if (parsed.isNotEmpty()) {
                    logSample("entries " + parsed.joinToString(",") { "${it.playerId}=${it.name}" })
                    return parsed.sortedBy { it.position }
                }
                if (array.length() > 0) {
                    logSample("no usable entries in " + text.substring(start, min(end + 1, start + 400)))
                }
            }
            searchFrom = start + 1
        }
        return emptyList()
    }

    





    @Volatile private var lastLogMs = 0L

    private fun logSample(message: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastLogMs < 5_000L) return
        lastLogMs = now
        Log.i("MadPlusClassification", message)
    }

    private fun parseTime(value: String): Long? {
        val normalized = value.trim().removePrefix("+")
        if (normalized.startsWith("-")) {
            val magnitude = parseTime(normalized.removePrefix("-")) ?: return null
            return -magnitude
        }
        if (!normalized.contains(':')) {
            val seconds = normalized.toDoubleOrNull() ?: return null
            if (!seconds.isFinite() || seconds < 0.0 || seconds >= 60.0) return null
            return (seconds * 1000.0).toLong()
        }
        val parts = normalized.split(':')
        if (parts.size != 2) return null
        val minutes = parts[0].toLongOrNull() ?: return null
        val seconds = parts[1].toDoubleOrNull() ?: return null
        if (!seconds.isFinite() || seconds < 0.0 || seconds >= 60.0) return null
        return minutes * 60_000L + (seconds * 1000.0).toLong()
    }
}
