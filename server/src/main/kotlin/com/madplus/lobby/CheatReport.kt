package com.madplus.lobby

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import org.bson.Document

/**
 * Haftalik hile raporu: yalnizca fiziksel olarak imkansiz turlar.
 *
 * - Modlu kayitlar (modded == true) dahil edilmez (zaten ayrica isaretli), sadece sayilir.
 * - Kesme supheli (cutSuspect) turlar dahil edilmez: bu, hile degil pist siniri meselesi.
 * - Bir tur, ayni pist+siniftaki tum kayitlarin medyaninin IMPLAUSIBLE_RATIO'sundan hizliysa isaretlenir.
 *   Referans icin en az MIN_REFERENCE_ROWS kayit gerekir.
 */
internal object CheatReport {
    private const val MIN_REFERENCE_ROWS = 4

    private data class Row(
        val accountId: String,
        val driverName: String,
        val trackId: String,
        val carClass: String,
        val lapTimeMs: Long,
        val modded: Boolean,
        val cutSuspect: Boolean,
        val updatedAt: Long,
        val fromTrace: Boolean,
    )

    private fun toRow(d: Document, fromTrace: Boolean): Row? {
        return Row(
            accountId = d.getString("accountId") ?: return null,
            driverName = d.getString("driverName") ?: return null,
            trackId = d.getString("trackId") ?: return null,
            carClass = d.getString("carClass") ?: return null,
            lapTimeMs = (d.get("lapTimeMs") as? Number)?.toLong() ?: return null,
            modded = d.getBoolean("modded", false),
            cutSuspect = d.getBoolean("cutSuspect", false),
            updatedAt = d.getDate("updatedAt")?.time ?: 0L,
            fromTrace = fromTrace,
        )
    }

    fun build(
        traces: LapTraceStore,
        sessions: SessionLapStore,
        sinceMs: Long,
        peers: PeerFlagStore? = null,
    ): String {
        val rows = traces.reportRows().mapNotNull { toRow(it, true) } +
            sessions.reportRows().mapNotNull { toRow(it, false) }
        val medians = rows.filter { !it.modded }
            .groupBy { it.trackId to it.carClass }
            .filterValues { it.size >= MIN_REFERENCE_ROWS }
            .mapValues { (_, group) ->
                val times = group.map { it.lapTimeMs }.sorted()
                times[times.size / 2]
            }

        var moddedSkipped = 0
        var cutSkipped = 0
        val flagged = LinkedHashMap<Triple<String, String, String>, Row>()
        for (row in rows.sortedBy { it.lapTimeMs }) {
            val median = medians[row.trackId to row.carClass] ?: continue
            if (row.lapTimeMs >= median * IMPLAUSIBLE_RATIO) continue
            if (row.updatedAt < sinceMs) continue
            if (row.modded) { moddedSkipped++; continue }
            if (row.cutSuspect) { cutSkipped++; continue }
            val key = Triple(row.accountId, row.trackId, row.carClass)
            val current = flagged[key]
            // Ayni hesap/pist/sinif icin cizgili kayit varsa onu tercih et.
            if (current == null || (row.fromTrace && !current.fromTrace)) flagged[key] = row
        }

        val entries = JsonArray()
        for (row in flagged.values) {
            entries.add(
                JsonObject().apply {
                    addProperty("accountId", row.accountId)
                    addProperty("driverName", row.driverName)
                    addProperty("trackId", row.trackId)
                    addProperty("carClass", row.carClass)
                    addProperty("lapTimeMs", row.lapTimeMs)
                    addProperty("referenceMedianMs", medians[row.trackId to row.carClass])
                    addProperty("source", if (row.fromTrace) "shared_trace" else "app_session")
                    addProperty("updatedAt", row.updatedAt)
                    if (row.fromTrace) {
                        traces.traceFor(row.accountId, row.trackId, row.carClass)?.let { add("trace", it) }
                    }
                },
            )
        }
        return JsonObject().apply {
            addProperty("generatedAt", System.currentTimeMillis())
            addProperty("since", sinceMs)
            addProperty("moddedSkipped", moddedSkipped)
            addProperty("cutSkipped", cutSkipped)
            add("entries", entries)
            // Mad+ kullanicilarinin oyunlarinda gozlenen (Mad+ kullanmayan dahil) anormal hiz/isinlanma.
            add("peerEntries", peers?.reportEntries(sinceMs) ?: JsonArray())
        }.toString()
    }
}
