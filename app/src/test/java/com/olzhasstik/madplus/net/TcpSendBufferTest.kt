package com.olzhasstik.madplus.net

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertNull
import kotlin.test.assertFailsWith
import kotlin.test.assertContentEquals

class TcpSendBufferTest {
    @Test fun lostSynAckRetriesSameSequenceUntilAcknowledged() {
        val buffer = TcpSendBuffer(100)
        val syn = buffer.enqueue(TcpSegment.SYN or TcpSegment.ACK, byteArrayOf(), 0)
        assertNull(buffer.retryDue(999))
        assertEquals(syn, buffer.retryDue(1000))
        assertEquals(100L, syn.sequence)
        assertEquals(101L, buffer.nextSequence)
        assertEquals(TcpSendBuffer.AckResult.ADVANCED, buffer.acknowledge(101))
        assertTrue(buffer.empty)
        assertNull(buffer.retryDue(9000))
    }

    @Test fun staleAcknowledgementsAreIgnoredButFutureAcknowledgementsAreRejected() {
        val buffer = TcpSendBuffer(1000)
        buffer.enqueue(TcpSegment.ACK, ByteArray(100), 0)
        assertEquals(TcpSendBuffer.AckResult.DUPLICATE, buffer.acknowledge(1000))
        assertEquals(TcpSendBuffer.AckResult.STALE, buffer.acknowledge(999))
        assertEquals(TcpSendBuffer.AckResult.INVALID, buffer.acknowledge(1101))
        assertEquals(1000L, buffer.acknowledgedSequence)
        assertEquals(100, buffer.outstanding)
        assertEquals(TcpSendBuffer.AckResult.ADVANCED, buffer.acknowledge(1050))
        assertEquals(50, buffer.outstanding)
        assertFalse(buffer.empty)
        assertEquals(TcpSendBuffer.AckResult.STALE, buffer.acknowledge(1049))
        assertEquals(TcpSendBuffer.AckResult.ADVANCED, buffer.acknowledge(1100))
        assertTrue(buffer.empty)
    }

    @Test fun sequenceWrapAndPartialAcksPreserveUnacknowledgedData() {
        val buffer = TcpSendBuffer(0xFFFF_FFF0L)
        buffer.enqueue(TcpSegment.ACK, ByteArray(32), 0)
        assertEquals(16L, buffer.nextSequence)
        assertEquals(TcpSendBuffer.AckResult.ADVANCED, buffer.acknowledge(0))
        assertEquals(16, buffer.outstanding)
        assertEquals(
            TcpSendBuffer.AckResult.STALE,
            buffer.acknowledge(0xFFFF_FFFFL),
        )
        assertEquals(TcpSendBuffer.AckResult.ADVANCED, buffer.acknowledge(16))
        assertTrue(buffer.empty)
    }

    @Test fun lostResponseRetainsItsOwnPayloadAndFinUntilAcknowledged() {
        val buffer = TcpSendBuffer(100)
        val bytes = byteArrayOf(1, 2, 3)
        val data = buffer.enqueue(TcpSegment.ACK or TcpSegment.PSH, bytes, 0)
        bytes[0] = 99
        buffer.enqueue(TcpSegment.ACK or TcpSegment.FIN, byteArrayOf(), 0)
        assertContentEquals(byteArrayOf(1, 2, 3), buffer.retryDue(1000)!!.payload)
        assertEquals(TcpSendBuffer.AckResult.ADVANCED, buffer.acknowledge(data.endSequence))
        assertFalse(buffer.empty)
        assertEquals(TcpSegment.ACK or TcpSegment.FIN, buffer.retryDue(1000)!!.flags)
        assertEquals(TcpSendBuffer.AckResult.ADVANCED, buffer.acknowledge(104))
        assertTrue(buffer.empty)
    }

    @Test fun retriesAreBoundedAndDoNotAllocateNewSequenceSpace() {
        val buffer = TcpSendBuffer(25)
        buffer.enqueue(TcpSegment.SYN or TcpSegment.ACK, byteArrayOf(), 0)
        for (time in listOf(1000L, 3000L, 7000L, 15000L, 23000L, 31000L)) {
            assertEquals(25L, buffer.retryDue(time)!!.sequence)
        }
        assertFailsWith<IllegalStateException> { buffer.retryDue(39000) }
        assertEquals(26L, buffer.nextSequence)
    }

    @Test fun overlappingClientRetransmissionAcceptsOnlyNewBytes() {
        assertEquals(0, TcpSendBuffer.payloadOffset(100, 100, 10))
        assertEquals(5, TcpSendBuffer.payloadOffset(100, 105, 10))
        assertEquals(10, TcpSendBuffer.payloadOffset(100, 110, 10))
        assertEquals(-1, TcpSendBuffer.payloadOffset(120, 110, 10))
        assertEquals(4, TcpSendBuffer.payloadOffset(0xFFFF_FFFEL, 2, 8))
    }
}
