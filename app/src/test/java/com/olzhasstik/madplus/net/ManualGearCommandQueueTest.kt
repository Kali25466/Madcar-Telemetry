package com.olzhasstik.madplus.net

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ManualGearCommandQueueTest {
    @Test
    fun upAndDownButtonsRequestSingleSequentialGearChanges() {
        val queue = ManualGearCommandQueue()
        queue.request(1)
        queue.request(1)
        assertEquals(5, queue.nextGear(4, 1, true, false, 0f, true, 6, 1_000))
        assertEquals(5, queue.nextGear(4, 1, true, false, 0f, true, 6, 1_050))
        assertEquals(6, queue.nextGear(5, 1, true, false, 0f, true, 6, 1_300))

        queue.request(-1)
        assertEquals(6, queue.nextGear(6, 1, true, false, 0f, true, 6, 1_350))
        assertEquals(5, queue.nextGear(6, 1, true, false, 0f, true, 6, 1_600))
    }

    @Test
    fun requestsWaitForDrivingAndRespectGearLimits() {
        val queue = ManualGearCommandQueue()
        queue.request(-1)
        assertEquals(0, queue.nextGear(0, 1, true, false, 0f, true, 6, 1_000))
        queue.request(1)
        assertEquals(1, queue.nextGear(0, 1, true, false, 0f, true, 6, 1_100))

        val waiting = ManualGearCommandQueue()
        waiting.request(1)
        assertEquals(4, waiting.nextGear(4, 1, true, true, 0f, true, 6, 1_000))
        assertEquals(4, waiting.nextGear(4, 1, true, false, 0.8f, true, 6, 1_100))
        assertEquals(5, waiting.nextGear(4, 1, true, false, 0f, true, 6, 1_200))
    }

    @Test
    fun disablingManualControlDoesNotApplyQueuedRequests() {
        val queue = ManualGearCommandQueue()
        queue.request(1)
        assertNull(queue.nextGear(4, 1, true, false, 0f, false, 6, 1_000))
        assertEquals(5, queue.nextGear(4, 1, true, false, 0f, true, 6, 1_100))
    }

    @Test
    fun heldGearOverridesGameShiftsUntilAnotherManualRequest() {
        val queue = ManualGearCommandQueue()
        assertEquals(5, queue.nextGear(5, 1, true, false, 0f, true, 6, 1_000))

        queue.request(-1)
        assertEquals(4, queue.nextGear(5, 1, true, false, 0f, true, 6, 1_100))
        assertEquals(4, queue.nextGear(6, 1, true, false, 0f, true, 6, 1_200))

        queue.request(1)
        assertEquals(4, queue.nextGear(6, 1, true, false, 0f, true, 6, 1_250))
        assertEquals(5, queue.nextGear(6, 1, true, false, 0f, true, 6, 1_400))
        assertEquals(5, queue.nextGear(3, 1, true, false, 0f, true, 6, 1_500))
    }

    @Test
    fun heldGearRemainsAtGearLimitUntilUserRequestsAnAllowedShift() {
        val queue = ManualGearCommandQueue()
        assertEquals(5, queue.nextGear(5, 1, true, false, 0f, true, 5, 1_000))
        queue.request(1)
        assertEquals(5, queue.nextGear(6, 1, true, false, 0f, true, 5, 1_300))
        queue.request(-1)
        assertEquals(4, queue.nextGear(6, 1, true, false, 0f, true, 5, 1_600))
    }

    @Test
    fun gameAutoUpshiftBeyondCarLimitIsForcedBackToHeldGear() {
        val queue = ManualGearCommandQueue()
        assertEquals(5, queue.nextGear(5, 1, true, false, 0f, true, 5, 1_000))
        assertEquals(5, queue.nextGear(6, 1, true, false, 0f, true, 5, 1_100))
    }
}
