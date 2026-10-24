package com.olzhasstik.madplus.net

data class TcpSegment(
    val srcPort: Int,
    val dstPort: Int,
    val seq: Long,
    val ack: Long,
    val flags: Int,
    val window: Int,
    val raw: ByteArray,
    val payloadOffset: Int,
    val payloadLength: Int,
) {
    val hasPayload: Boolean get() = payloadLength > 0

    companion object {
        const val FIN = 0x01
        const val SYN = 0x02
        const val RST = 0x04
        const val PSH = 0x08
        const val ACK = 0x10
        private val EMPTY_PAYLOAD = ByteArray(0)

        fun parse(packet: IPv4Packet): TcpSegment? {
            val raw = packet.raw
            val offset = packet.payloadOffset
            if (packet.length < offset + 20) return null
            val headerLength = ((raw[offset + 12].toInt() and 0xFF) ushr 4) * 4
            if (headerLength < 20 || packet.length < offset + headerLength) return null
            return TcpSegment(
                srcPort = readUInt16(raw, offset),
                dstPort = readUInt16(raw, offset + 2),
                seq = readUInt32(raw, offset + 4),
                ack = readUInt32(raw, offset + 8),
                flags = raw[offset + 13].toInt() and 0x3F,
                window = readUInt16(raw, offset + 14),
                raw = raw,
                payloadOffset = offset + headerLength,
                payloadLength = packet.length - offset - headerLength,
            )
        }

        fun writePacket(
            destination: ByteArray,
            srcIp: Int,
            srcPort: Int,
            dstIp: Int,
            dstPort: Int,
            seq: Long,
            ack: Long,
            flags: Int,
            window: Int = 65_535,
            payload: ByteArray = EMPTY_PAYLOAD,
            payloadOffset: Int = 0,
            payloadLength: Int = payload.size,
        ): Int {
            require(payloadOffset >= 0 && payloadLength >= 0)
            require(payloadOffset + payloadLength <= payload.size)
            val tcpLength = 20 + payloadLength
            val totalLength = 20 + tcpLength
            require(totalLength <= IPv4Packet.MAX_PACKET_SIZE)
            require(destination.size >= totalLength)

            destination.fill(0, 0, 40)
            destination[0] = 0x45
            destination[2] = (totalLength ushr 8).toByte()
            destination[3] = totalLength.toByte()
            destination[6] = 0x40.toByte()
            destination[8] = 64
            destination[9] = IPv4Packet.PROTO_TCP.toByte()
            writeIp(destination, 12, srcIp)
            writeIp(destination, 16, dstIp)
            val ipChecksum = checksum16(destination, 0, 20)
            destination[10] = (ipChecksum ushr 8).toByte()
            destination[11] = ipChecksum.toByte()

            val tcpOffset = 20
            destination[tcpOffset] = (srcPort ushr 8).toByte()
            destination[tcpOffset + 1] = srcPort.toByte()
            destination[tcpOffset + 2] = (dstPort ushr 8).toByte()
            destination[tcpOffset + 3] = dstPort.toByte()
            writeUInt32(destination, tcpOffset + 4, seq)
            writeUInt32(destination, tcpOffset + 8, ack)
            destination[tcpOffset + 12] = (5 shl 4).toByte()
            destination[tcpOffset + 13] = (flags and 0x3F).toByte()
            destination[tcpOffset + 14] = (window ushr 8).toByte()
            destination[tcpOffset + 15] = window.toByte()

            if (payloadLength > 0) {
                System.arraycopy(
                    payload,
                    payloadOffset,
                    destination,
                    tcpOffset + 20,
                    payloadLength,
                )
            }
            val tcpChecksum = tcpChecksum(
                packet = destination,
                tcpOffset = tcpOffset,
                tcpLength = tcpLength,
                srcIp = srcIp,
                dstIp = dstIp,
            )
            destination[tcpOffset + 16] = (tcpChecksum ushr 8).toByte()
            destination[tcpOffset + 17] = tcpChecksum.toByte()
            return totalLength
        }

        fun buildPacket(
            srcIp: String,
            srcPort: Int,
            dstIp: String,
            dstPort: Int,
            seq: Long,
            ack: Long,
            flags: Int,
            window: Int = 65_535,
            payload: ByteArray = EMPTY_PAYLOAD,
        ): ByteArray {
            val result = ByteArray(40 + payload.size)
            writePacket(
                destination = result,
                srcIp = IPv4Packet.parseAddress(srcIp),
                srcPort = srcPort,
                dstIp = IPv4Packet.parseAddress(dstIp),
                dstPort = dstPort,
                seq = seq,
                ack = ack,
                flags = flags,
                window = window,
                payload = payload,
            )
            return result
        }

        private fun readUInt16(buf: ByteArray, offset: Int): Int =
            ((buf[offset].toInt() and 0xFF) shl 8) or
                (buf[offset + 1].toInt() and 0xFF)

        private fun readUInt32(buf: ByteArray, offset: Int): Long =
            ((buf[offset].toLong() and 0xFF) shl 24) or
                ((buf[offset + 1].toLong() and 0xFF) shl 16) or
                ((buf[offset + 2].toLong() and 0xFF) shl 8) or
                (buf[offset + 3].toLong() and 0xFF)

        private fun writeUInt32(buf: ByteArray, offset: Int, value: Long) {
            buf[offset] = (value ushr 24).toByte()
            buf[offset + 1] = (value ushr 16).toByte()
            buf[offset + 2] = (value ushr 8).toByte()
            buf[offset + 3] = value.toByte()
        }

        private fun writeIp(buf: ByteArray, offset: Int, ip: Int) {
            buf[offset] = (ip ushr 24).toByte()
            buf[offset + 1] = (ip ushr 16).toByte()
            buf[offset + 2] = (ip ushr 8).toByte()
            buf[offset + 3] = ip.toByte()
        }

        private fun checksum16(buf: ByteArray, offset: Int, length: Int): Int {
            var sum = sumWords(buf, offset, length, 0L)
            while (sum ushr 16 != 0L) sum = (sum and 0xFFFF) + (sum ushr 16)
            return sum.inv().toInt() and 0xFFFF
        }

        private fun tcpChecksum(
            packet: ByteArray,
            tcpOffset: Int,
            tcpLength: Int,
            srcIp: Int,
            dstIp: Int,
        ): Int {
            var sum = 0L
            sum += (srcIp ushr 16) and 0xFFFF
            sum += srcIp and 0xFFFF
            sum += (dstIp ushr 16) and 0xFFFF
            sum += dstIp and 0xFFFF
            sum += IPv4Packet.PROTO_TCP
            sum += tcpLength
            sum = sumWords(packet, tcpOffset, tcpLength, sum)
            while (sum ushr 16 != 0L) sum = (sum and 0xFFFF) + (sum ushr 16)
            return sum.inv().toInt() and 0xFFFF
        }

        private fun sumWords(
            buf: ByteArray,
            offset: Int,
            length: Int,
            initial: Long,
        ): Long {
            var sum = initial
            var index = offset
            val end = offset + length
            while (index + 1 < end) {
                sum += ((buf[index].toInt() and 0xFF) shl 8) or
                    (buf[index + 1].toInt() and 0xFF)
                index += 2
            }
            if (index < end) sum += (buf[index].toInt() and 0xFF) shl 8
            return sum
        }
    }
}
