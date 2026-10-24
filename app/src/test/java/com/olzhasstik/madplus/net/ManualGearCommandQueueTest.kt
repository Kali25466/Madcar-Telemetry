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
        assertNull(queue.nextGear(6, 1, true, false, 0f, true, 6, 1_350))
        assertEquals(5, queue.nextGear(6, 1, true, false, 0f, true, 6, 1_600))
    }

    @Test
    fun requestsWaitForDrivingAndRespectGearLimits() {
        val queue = ManualGearCommandQueue()
        queue.request(-1)
        assertNull(queue.nextGear(0, 1, true, false, 0f, true, 6, 1_000))
        queue.request(1)
        assertEquals(1, queue.nextGear(0, 1, true, false, 0f, true, 6, 1_100))

        val waiting = ManualGearCommandQueue()
        waiting.request(1)
        assertNull(waiting.nextGear(4, 1, true, true, 0f, true, 6, 1_000))
        assertNull(waiting.nextGear(4, 1, true, false, 0.8f, true, 6, 1_100))
        assertEquals(5, waiting.nextGear(4, 1, true, false, 0f, true, 6, 1_200))
    }

    @Test
    fun disablingManualControlDoesNotApplyQueuedRequests() {
        val queue = ManualGearCommandQueue()
        queue.request(1)
        assertNull(queue.nextGear(4, 1, true, false, 0f, false, 6, 1_000))
        assertEquals(5, queue.nextGear(4, 1, true, false, 0f, true, 6, 1_100))
    }
}
