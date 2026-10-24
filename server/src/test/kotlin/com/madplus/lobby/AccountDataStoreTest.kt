package com.madplus.lobby

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AccountDataStoreTest {
    @Test
    fun retainsServerProfileAndMergesBestLapAndRecentSessions() {
        val existing = AccountDataPayload.parse(
            payload(
                profile("Existing driver", 18),
                personalBests = listOf(record("monza", 61_000)),
                sessions = listOf(session(100, 1_000)),
            ).toString(),
        )
        val incoming = AccountDataPayload.parse(
            payload(
                profile("Changed local name", 24),
                personalBests = listOf(record("monza", 60_000)),
                sessions = listOf(session(200, 2_000)),
            ).toString(),
        )

        val merged = mergeAccountData(existing, incoming)
        val output = com.google.gson.JsonParser.parseString(merged.toJson()).asJsonObject

        assertEquals("Existing driver", output.getAsJsonObject("profile").get("inGameName").asString)
        assertEquals(18, output.getAsJsonObject("profile").get("racingNumber").asInt)
        assertEquals(60_000L, output.getAsJsonArray("personalBests")[0]
            .asJsonObject.get("timeMillis").asLong)
        assertEquals(2, output.getAsJsonArray("sessions").size())
        assertEquals(200L, output.getAsJsonArray("sessions")[0].asJsonObject.get("id").asLong)
    }

    @Test
    fun acceptsLocalProfileWhenNoCloudProfileExists() {
        val incoming = AccountDataPayload.parse(
            payload(profile("Local driver", 7)).toString(),
        )

        val merged = mergeAccountData(AccountDataSnapshot.empty(), incoming)
        val profile = com.google.gson.JsonParser.parseString(merged.toJson())
            .asJsonObject.getAsJsonObject("profile")

        assertEquals("Local driver", profile.get("inGameName").asString)
    }

    @Test
    fun rejectsInvalidDriverNumbersAndUnboundedSessionHistory() {
        val invalidProfile = payload(profile("Driver", 1000))
        assertFailsWith<IllegalArgumentException> {
            AccountDataPayload.parse(invalidProfile.toString())
        }

        val tooManySessions = payload(
            null,
            sessions = (1..21).map { session(it.toLong(), it.toLong()) },
        )
        assertFailsWith<IllegalArgumentException> {
            AccountDataPayload.parse(tooManySessions.toString())
        }
    }

    private fun payload(
        profile: JsonObject?,
        personalBests: List<JsonObject> = emptyList(),
        sessions: List<JsonObject> = emptyList(),
    ): JsonObject =
        JsonObject().apply {
            add("profile", profile)
            add("personalBests", JsonArray().apply { personalBests.forEach(::add) })
            add("sessions", JsonArray().apply { sessions.forEach(::add) })
        }

    private fun profile(name: String, number: Int) = JsonObject().apply {
        addProperty("inGameName", name)
        addProperty("racingNumber", number)
        add("nationality", null)
    }

    private fun record(track: String, time: Long) = JsonObject().apply {
        addProperty("trackId", track)
        addProperty("driverName", "Driver")
        addProperty("driverNumber", 18)
        addProperty("timeMillis", time)
        addProperty("isWorldRecord", false)
    }

    private fun session(id: Long, timestamp: Long) = JsonObject().apply {
        addProperty("id", id)
        addProperty("trackId", "monza")
        addProperty("startedAt", timestamp)
        addProperty("endedAt", timestamp)
        addProperty("carId", 41)
        add("laps", JsonArray())
        add("pbBeforeMs", null)
        add("fullThrottlePct", null)
        add("brakingPct", null)
    }
}
