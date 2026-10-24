package com.olzhasstik.madplus.radar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RadarTrackerTest {
    @Test
    fun snapshotUsesLatestPacketWithoutInterpolationDelay() {
        val tracker = RadarTracker()

        tracker.onTelemetry(
            playerId = 12,
            x = 100f,
            y = 1f,
            z = 100f,
            rotX = 0f,
            rotY = 0f,
            rotZ = 0f,
            rotW = 1f,
            clock = null,
            isLocalPlayer = true,
            nowMs = 1_000L,
        )
        tracker.onTelemetry(
            playerId = 7,
            x = 103f,
            y = 1f,
            z = 96f,
            rotX = 0f,
            rotY = 0f,
            rotZ = 0f,
            rotW = 1f,
            clock = null,
            isLocalPlayer = false,
            nowMs = 1_000L,
        )

        val frame = tracker.snapshot(1_000L)
        val contact = frame.contacts.single()

        assertTrue(frame.hasLocal)
        assertEquals(7, contact.playerId)
        assertEquals(3f, contact.right, 0.001f)
        assertEquals(-4f, contact.forward, 0.001f)
        assertEquals(0L, contact.ageMs)
    }
}
