package com.olzhasstik.madplus.hub.telemetry

import androidx.compose.ui.geometry.Offset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrackTimingRefTest {
    @Test
    fun reverseLayoutsKeepTheForwardFinishGateAndOpposeDirection() {
        val forward = TrackTimingRef(
            ringLength = 40f,
            centerline = listOf(
                CenterlinePoint(0f, 0f, 0f),
                CenterlinePoint(10f, 0f, 10f),
                CenterlinePoint(10f, 10f, 20f),
                CenterlinePoint(0f, 10f, 30f),
            ),
            finish = TrackCheckpoint(Offset(1f, 0f), Offset(1f, 10f)),
            sector1 = TrackCheckpoint(Offset(0f, 0f), Offset(0f, 1f)),
            sector2 = TrackCheckpoint(Offset(0f, 0f), Offset(0f, 1f)),
        )

        val reverse = forward.reversedFromFinish()
        val forwardProjection = assertNotNull(forward.project(10f, 5f))
        val reverseProjection = assertNotNull(reverse.project(10f, 5f))

        assertEquals(forward.finish, reverse.finish)
        assertEquals(forward.ringLength, reverse.ringLength)
        assertTrue(
            forwardProjection.tangentX * reverseProjection.tangentX +
                forwardProjection.tangentZ * reverseProjection.tangentZ < -0.99f,
        )
    }

    @Test
    fun reverseLayoutsAreNotRegisteredForLapTiming() {
        assertTrue(trackTimingRefs.isNotEmpty())
        assertTrue(trackTimingRefs.keys.none { it.endsWith("-reverse") })
        assertNull(trackTimingRefs["nuremberg-reverse"])
    }
}
