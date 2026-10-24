package com.madplus.lobby

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LapTraceValidatorTest {
    @Test
    fun acceptsNormalizedPlausibleBestLapTrace() {
        val trace = LapTraceValidator.parse(payload().toString())

        assertEquals("monza", trace.trackId)
        assertEquals("F1_2004", trace.carClass)
        assertEquals(60_000L, trace.lapTimeMs)
        assertEquals("Racer", trace.driverName)
        assertEquals(
            1,
            com.google.gson.JsonParser.parseString(trace.traceJson)
                .asJsonObject.getAsJsonArray("gearShifts").size(),
        )
    }

    @Test
    fun rejectsClassMismatchAndIncompleteDistanceCoverage() {
        val mismatch = payload().apply { addProperty("carClass", "GT3") }
        assertFailsWith<IllegalArgumentException> {
            LapTraceValidator.parse(mismatch.toString())
        }

        val incomplete = payload()
        incomplete.getAsJsonArray("samples").remove(511)
        assertFailsWith<IllegalArgumentException> {
            LapTraceValidator.parse(incomplete.toString())
        }
    }

    @Test
    fun rejectsNonMonotonicSampleTimes() {
        val payload = payload()
        payload.getAsJsonArray("samples")[300].asJsonArray.set(1, com.google.gson.JsonPrimitive(1f))

        assertFailsWith<IllegalArgumentException> {
            LapTraceValidator.parse(payload.toString())
        }
    }

    @Test
    fun rejectsMalformedJsonAsClientInputError() {
        listOf("not-json", "[]").forEach { raw ->
            assertFailsWith<IllegalArgumentException> {
                LapTraceValidator.parse(raw)
            }
        }
    }

    @Test
    fun rejectsReverseLayoutBenchmarks() {
        val reverse = payload().apply { addProperty("trackId", "monza-reverse") }

        assertFailsWith<IllegalArgumentException> {
            LapTraceValidator.parse(reverse.toString())
        }
    }

    @Test
    fun rejectsUnknownTrackIds() {
        val unknown = payload().apply { addProperty("trackId", "unlisted-layout") }

        assertFailsWith<IllegalArgumentException> {
            LapTraceValidator.parse(unknown.toString())
        }
    }

    @Test
    fun rejectsInvalidGearShiftEvents() {
        val invalid = payload()
        invalid.getAsJsonArray("gearShifts")[0].asJsonObject.addProperty("toGear", 5)

        assertFailsWith<IllegalArgumentException> {
            LapTraceValidator.parse(invalid.toString())
        }
    }

    @Test
    fun acceptsLegacyTraceWithoutRawShiftEvents() {
        val legacy = payload().apply { remove("gearShifts") }

        val trace = LapTraceValidator.parse(legacy.toString())
        val normalized = com.google.gson.JsonParser.parseString(trace.traceJson).asJsonObject

        assertEquals(false, normalized.get("gearShiftsExact").asBoolean)
        assertEquals(0, normalized.getAsJsonArray("gearShifts").size())
    }

    private fun payload(): JsonObject = JsonObject().apply {
        addProperty("trackId", "monza")
        addProperty("carId", 41)
        addProperty("carClass", "F1_2004")
        addProperty("driverName", "  Racer  ")
        addProperty("lapTimeMs", 60_000L)
        add("gearShifts", JsonArray().apply {
            add(
                JsonObject().apply {
                    addProperty("distance", 0.5f)
                    addProperty("elapsedSeconds", 30f)
                    addProperty("fromGear", 5)
                    addProperty("toGear", 6)
                    addProperty("speedKmh", 180f)
                    addProperty("rpm", 12_000f)
                },
            )
        })
        add("samples", JsonArray().apply {
            repeat(512) { index ->
                val fraction = index / 511f
                add(
                    JsonArray().apply {
                        add(fraction)
                        add(fraction * 60f)
                        add(fraction * 30f)
                        add(0f)
                        add(0f)
                        add(100f)
                        add(12_000f)
                        add(0.8f)
                        add(0f)
                        add(if (fraction < 0.5f) 5 else 6)
                        add(0f)
                    },
                )
            }
        })
    }
}
