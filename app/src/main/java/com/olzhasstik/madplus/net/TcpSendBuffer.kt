package com.olzhasstik.madplus.net

/** Local TUN-side retransmission state. Call only while holding the flow monitor. */
internal class TcpSendBuffer(initialSequence: Long) {
    enum class AckResult { ADVANCED, DUPLICATE, STALE, INVALID }

    data class Segment(val sequence: Long, val flags: Int, val payload: ByteArray,
        val endSequence: Long, var sentAtMs: Long, var retries: Int = 0)

    var nextSequence = initialSequence
        private set
    var acknowledgedSequence = initialSequence
        private set
    private val pending = ArrayDeque<Segment>()
    val outstanding: Int get() = distance(nextSequence, acknowledgedSequence).toInt()
    val empty: Boolean get() = pending.isEmpty()

    fun enqueue(flags: Int, payload: ByteArray, nowMs: Long): Segment {
        val consumed = payload.size + (if (flags and TcpSegment.SYN != 0) 1 else 0) +
            (if (flags and TcpSegment.FIN != 0) 1 else 0)
        require(consumed > 0)
        val end = (nextSequence + consumed) and MASK
        val segment = Segment(nextSequence, flags, payload.copyOf(), end, nowMs)
        pending.addLast(segment)
        nextSequence = end
        return segment
    }

    fun acknowledge(ack: Long): AckResult {
        val advance = distance(ack, acknowledgedSequence)
        if (advance == 0L) return AckResult.DUPLICATE
        if (advance > distance(nextSequence, acknowledgedSequence)) {
            return if (distance(acknowledgedSequence, ack) <= MAX_SEQUENCE_DISTANCE) {
                AckResult.STALE
            } else {
                AckResult.INVALID
            }
        }
        val oldAck = acknowledgedSequence
        acknowledgedSequence = ack
        while (pending.isNotEmpty() && distance(pending.first().endSequence, oldAck) <= advance) {
            pending.removeFirst()
        }
        return AckResult.ADVANCED
    }

    fun retryDue(nowMs: Long): Segment? {
        val first = pending.firstOrNull() ?: return null
        val delay = minOf(1_000L shl first.retries.coerceAtMost(4), 8_000L)
        if (nowMs - first.sentAtMs < delay) return null
        check(first.retries < 6) { "TCP acknowledgement timed out" }
        first.retries++
        first.sentAtMs = nowMs
        return first
    }

    companion object {
        const val MASK = 0xFFFF_FFFFL
        private const val MAX_SEQUENCE_DISTANCE = 0x7FFF_FFFFL
        fun distance(value: Long, reference: Long): Long = (value - reference) and MASK

        // Offset into a retransmitted payload: negative means a gap before it.
        fun payloadOffset(sequence: Long, expected: Long, length: Int): Int {
            val skipped = distance(expected, sequence)
            return if (skipped <= length.toLong()) skipped.toInt() else -1
        }
    }
}
