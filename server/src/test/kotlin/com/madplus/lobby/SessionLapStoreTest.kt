package com.madplus.lobby

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SessionLapStoreTest {
    @Test
    fun acceptsAppRecordedLapForTheSupportedCarClass() {
        val lap = SessionLapValidator.parse(payload().toString())

        assertEquals("monza", lap.trackId)
        assertEquals("F1_2004", lap.carClass)
        assertEquals(60_000L, lap.lapTimeMs)
    }

    @Test
    fun acceptsCapturedF1_2004CarVariants() {
        listOf(41, 46, 49).forEach { carId ->
            val lap = SessionLapValidator.parse(
                payload().apply { addProperty("carId", carId) }.toString(),
            )
            assertEquals("F1_2004", lap.carClass)
        }
    }

    @Test
    fun rejectsInvalidClassAndUnreasonableLapTime() {
        val classMismatch = payload().apply { addProperty("carClass", "GT3") }
        assertFailsWith<IllegalArgumentException> {
            SessionLapValidator.parse(classMismatch.toString())
        }

        val invalidTime = payload().apply { addProperty("lapTimeMs", 1_000L) }
        assertFailsWith<IllegalArgumentException> {
            SessionLapValidator.parse(invalidTime.toString())
        }
    }

    @Test
    fun rejectsReverseLayoutBenchmarks() {
        val reverse = payload().apply { addProperty("trackId", "monza-reverse") }

        assertFailsWith<IllegalArgumentException> {
            SessionLapValidator.parse(reverse.toString())
        }
    }

    @Test
    fun rejectsUnknownTrackIds() {
        val unknown = payload().apply { addProperty("trackId", "unlisted-layout") }

        assertFailsWith<IllegalArgumentException> {
            SessionLapValidator.parse(unknown.toString())
        }
    }

    @Test
    fun mergesFastestSessionLapAndPrefersTraceWhenTimesTie() {
        val session = JsonArray().apply {
            add(summary("spa", "F1_2004", 62_000, "Session driver", "app_session", false))
            add(summary("monza", "GT3", 70_000, "Fast driver", "app_session", false))
            add(summary("spa-reverse", "GT3", 50_000, "Reverse driver", "app_session", false))
            add(summary("road-atlanta", "GT3", 69_000, "Session leader", "app_session", false))
            add(summary("unlisted-layout", "GT3", 48_000, "Unlisted driver", "app_session", false))
        }
        val traces = JsonArray().apply {
            add(summary("spa", "F1_2004", 61_000, "Trace driver", "shared_trace", true))
            add(summary("monza", "GT3", 70_000, "Trace driver", "shared_trace", true))
            add(summary("spa-reverse", "GT3", 49_000, "Reverse trace driver", "shared_trace", true))
            add(summary("road-atlanta", "GT3", 71_000, "Slower trace", "shared_trace", true))
        }

        val merged = JsonParser.parseString(
            mergeSessionLapSummaries(session.toString(), traces.toString()),
        ).asJsonArray

        assertEquals(3, merged.size())
        assertEquals(61_000L, merged[0].asJsonObject.get("lapTimeMs").asLong)
        assertEquals("shared_trace", merged[0].asJsonObject.get("source").asString)
        assertEquals("Trace driver", merged[1].asJsonObject.get("driverName").asString)
        assertEquals("Session leader", merged[2].asJsonObject.get("driverName").asString)
    }

    private fun payload() = JsonObject().apply {
        addProperty("trackId", "monza")
        addProperty("carId", 41)
        addProperty("carClass", "F1_2004")
        addProperty("driverName", "  Racer  ")
        addProperty("lapTimeMs", 60_000L)
    }

    private fun summary(
        trackId: String,
        carClass: String,
        lapTimeMs: Long,
        driverName: String,
        source: String,
        traceAvailable: Boolean,
    ) = JsonObject().apply {
        addProperty("trackId", trackId)
        addProperty("carClass", carClass)
        addProperty("lapTimeMs", lapTimeMs)
        addProperty("driverName", driverName)
        addProperty("source", source)
        addProperty("traceAvailable", traceAvailable)
    }
}
