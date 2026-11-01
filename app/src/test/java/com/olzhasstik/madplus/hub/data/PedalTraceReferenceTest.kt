package com.olzhasstik.madplus.hub.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PedalTraceReferenceTest {
    @Test
    fun selectsFastestTraceNotFasterThanTheClassRecordForExactTrackAndClass() {
        val selected = bestPedalTraceAtOrSlowerThanRecord(
            traces = listOf(
                trace(sessionId = 1, trackId = "spa", carId = 73, lapTimeMs = 89_000),
                trace(sessionId = 2, trackId = "spa", carId = 80, lapTimeMs = 90_000),
                trace(sessionId = 3, trackId = "spa", carId = 80, lapTimeMs = 92_000),
                trace(sessionId = 4, trackId = "monza", carId = 73, lapTimeMs = 93_000),
            ),
            trackId = "spa",
            carClass = CarCatalog.CarClass.GT3,
            worldRecordMs = 90_000,
        )

        assertEquals(2L, selected?.sessionId)
    }

    @Test
    fun returnsNoReferenceWithoutAValidRecordOrAnExactClassMatch() {
        val trace = trace(sessionId = 1, trackId = "spa", carId = 73, lapTimeMs = 91_000)

        assertNull(bestPedalTraceAtOrSlowerThanRecord(
            listOf(trace), "spa", CarCatalog.CarClass.GT3, 0,
        ))
        assertNull(bestPedalTraceAtOrSlowerThanRecord(
            listOf(trace), "spa", CarCatalog.CarClass.F1_2004, 90_000,
        ))
    }

    private fun trace(sessionId: Long, trackId: String, carId: Int, lapTimeMs: Long) =
        LapTrace(
            sessionId = sessionId,
            trackId = trackId,
            carId = carId,
            lapTimeMs = lapTimeMs,
            samples = emptyList(),
        )
}
