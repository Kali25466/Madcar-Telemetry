package com.olzhasstik.madplus.net








object PhotonRaceEventParser {
    private const val UDP_HEADER_SIZE = 12
    private const val COMMAND_HEADER_SIZE = 12
    private const val EVENT_BODY_MIN_SIZE = 26
    private const val EVENT_SIGNATURE_SIZE = 17
    private const val EVENT_SIGNATURE_FIRST = 0xF3
    private const val EVENT_CODE_OFFSET = 22
    private const val EVENT_VALUE_OFFSET = 24

    data class RaceEvent(
        val eventCode: Int,
        val value: Int,
        val commandSequence: Int?,
    ) {
        val name: String
            get() = when (eventCode) {
                37 -> "Racing_ShowLapsSolo_master"
                38 -> "Racing_AddLapSolo"
                39 -> "Racing_StartRedLights"
                40 -> "Racing_GoGreenLightSC"
                else -> "unknown"
            }
    }

    fun parse(
        payload: ByteArray,
        payloadOffset: Int = 0,
        payloadLength: Int = payload.size - payloadOffset,
    ): List<RaceEvent> {
        if (payloadOffset < 0 || payloadLength < 0 ||
            payloadOffset > payload.size ||
            payloadLength > payload.size - payloadOffset ||
            payloadLength < UDP_HEADER_SIZE + COMMAND_HEADER_SIZE + EVENT_BODY_MIN_SIZE
        ) return emptyList()

        val end = payloadOffset + payloadLength
        val events = ArrayList<RaceEvent>(2)
        var commandOffset = payloadOffset + UDP_HEADER_SIZE
        while (commandOffset + COMMAND_HEADER_SIZE <= end) {
            val bodyLength = readInt32BE(payload, commandOffset + 4, end) ?: break
            if (bodyLength < EVENT_BODY_MIN_SIZE ||
                commandOffset + COMMAND_HEADER_SIZE + bodyLength > end
            ) break

            val bodyOffset = commandOffset + COMMAND_HEADER_SIZE
            if (payload[bodyOffset].toInt() and 0xFF == EVENT_SIGNATURE_FIRST &&
                hasObservedSignature(payload, bodyOffset, end)
            ) {
                val eventCode = readUInt16LE(payload, bodyOffset + EVENT_CODE_OFFSET, end)
                val value = readUInt16LE(payload, bodyOffset + EVENT_VALUE_OFFSET, end)
                if (eventCode != null && value != null && eventCode in 37..40) {
                    val sequence = readInt32BE(payload, commandOffset + 8, end)
                    events += RaceEvent(eventCode, value, sequence)
                }
            }
            commandOffset += COMMAND_HEADER_SIZE + bodyLength
        }
        return events
    }

    private fun hasObservedSignature(
        data: ByteArray,
        offset: Int,
        endExclusive: Int,
    ): Boolean {
        if (offset + EVENT_SIGNATURE_SIZE > endExclusive) return false
        val signature = intArrayOf(
            0xF3, 0x02, 0xFD, 0x03, 0xF6, 0x03, 0x01, 0xF4, 0x03,
            0x1D, 0xF5, 0x43, 0x0D, 0x1D, 0x3B, 0xFB, 0x65,
        )
        for (index in signature.indices) {
            if ((data[offset + index].toInt() and 0xFF) != signature[index]) {
                return false
            }
        }
        return true
    }

    private fun readUInt16LE(data: ByteArray, offset: Int, endExclusive: Int): Int? {
        if (offset < 0 || offset + 2 > endExclusive) return null
        return (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8)
    }

    private fun readInt32BE(data: ByteArray, offset: Int, endExclusive: Int): Int? {
        if (offset < 0 || offset + 4 > endExclusive) return null
        return ((data[offset].toInt() and 0xFF) shl 24) or
            ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or
            (data[offset + 3].toInt() and 0xFF)
    }
}
