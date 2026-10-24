package com.olzhasstik.madplus.hub.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class TrackRecord(
    val trackId: String,
    val driverName: String,
    val driverNumber: Int?,
    val timeMillis: Long,
    val isWorldRecord: Boolean,
)

class TrackRecordsStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        "madcar_track_records",
        Context.MODE_PRIVATE,
    )

    fun personalBests(accountId: String): List<TrackRecord> =
        read("pb:$accountId")

    fun worldRecords(): List<TrackRecord> =
        read("world")

    fun topFive(trackId: String): List<TrackRecord> =
        (worldRecords() + allSynced(trackId))
            .filter { it.trackId == trackId }
            .sortedBy { it.timeMillis }
            .take(5)

    fun savePersonalBest(accountId: String, record: TrackRecord) {
        val records = (personalBests(accountId) + record)
            .filter { it.trackId != record.trackId || it.timeMillis <= record.timeMillis }
            .groupBy { it.trackId }
            .values
            .map { it.minBy { candidate -> candidate.timeMillis } }
        write("pb:$accountId", records)
    }

    fun replacePersonalBests(accountId: String, records: List<TrackRecord>) {
        val normalized = (personalBests(accountId) + records)
            .groupBy { it.trackId }
            .values
            .map { candidates -> candidates.minBy { it.timeMillis }.copy(isWorldRecord = false) }
            .take(200)
        write("pb:$accountId", normalized)
    }

    fun applySyncedWorldRecords(records: List<TrackRecord>) {
        val normalized = records.map { it.copy(isWorldRecord = true) }
        write("world", normalized)
        write("synced", normalized)
    }

    private fun allSynced(trackId: String): List<TrackRecord> =
        read("synced").filter { it.trackId == trackId }

    private fun read(key: String): List<TrackRecord> {
        val raw = preferences.getString(key, null) ?: return emptyList()
        return runCatching {
            val json = JSONArray(raw)
            List(json.length()) { index ->
                val item = json.getJSONObject(index)
                TrackRecord(
                    item.getString("trackId"),
                    item.getString("driverName"),
                    if (item.isNull("driverNumber")) null else item.getInt("driverNumber"),
                    item.getLong("timeMillis"),
                    item.optBoolean("isWorldRecord", false),
                )
            }
        }.getOrElse { emptyList() }
    }

    private fun write(key: String, records: List<TrackRecord>) {
        val json = JSONArray()
        records.forEach { record ->
            json.put(
                JSONObject()
                    .put("trackId", record.trackId)
                    .put("driverName", record.driverName)
                    .put("driverNumber", record.driverNumber)
                    .put("timeMillis", record.timeMillis)
                    .put("isWorldRecord", record.isWorldRecord),
            )
        }
        preferences.edit().putString(key, json.toString()).apply()
    }
}
