package com.olzhasstik.madplus.net

import java.net.InetAddress

data class IPv4Packet(
    val protocol: Int,
    val srcIp: Int,
    val dstIp: Int,
    val payloadOffset: Int,
    val length: Int,
    val raw: ByteArray,
) {
    class View {
        var protocol: Int = 0
        var srcIp: Int = 0
        var dstIp: Int = 0
        var payloadOffset: Int = 0
        var length: Int = 0
        lateinit var raw: ByteArray
    }

    companion object {
        const val PROTO_TCP = 6
        const val PROTO_UDP = 17
        const val MAX_PACKET_SIZE = 65_535

        fun parseInto(raw: ByteArray, length: Int, result: View): Boolean {
            if (length < 20 || length > raw.size) return false
            val verIhl = raw[0].toInt() and 0xFF
            if (verIhl ushr 4 != 4) return false
            val ihl = (verIhl and 0x0F) * 4
            if (ihl < 20 || length < ihl) return false
            val declaredLength = readUInt16(raw, 2)
            val packetLength = if (declaredLength == 0) length else declaredLength
            if (packetLength < ihl || packetLength > length) return false
            result.protocol = raw[9].toInt() and 0xFF
            result.srcIp = readIp(raw, 12)
            result.dstIp = readIp(raw, 16)
            result.payloadOffset = ihl
            result.length = packetLength
            result.raw = raw
            return true
        }

        fun parse(raw: ByteArray, length: Int): IPv4Packet? {
            if (length < 20 || length > raw.size) return null
            val verIhl = raw[0].toInt() and 0xFF
            if (verIhl ushr 4 != 4) return null
            val ihl = (verIhl and 0x0F) * 4
            if (ihl < 20 || length < ihl) return null

            val declaredLength = readUInt16(raw, 2)
            val packetLength = if (declaredLength == 0) length else declaredLength
            if (packetLength < ihl || packetLength > length) return null

            return IPv4Packet(
                protocol = raw[9].toInt() and 0xFF,
                srcIp = readIp(raw, 12),
                dstIp = readIp(raw, 16),
                payloadOffset = ihl,
                length = packetLength,
                raw = raw,
            )
        }

        fun writeUdpReply(
            destination: ByteArray,
            srcIp: Int,
            srcPort: Int,
            dstIp: Int,
            dstPort: Int,
            payload: ByteArray,
            payloadOffset: Int,
            payloadLength: Int,
        ): Int {
            require(payloadOffset >= 0 && payloadLength >= 0)
            require(payloadOffset + payloadLength <= payload.size)
            val udpLength = 8 + payloadLength
            val totalLength = 20 + udpLength
            require(totalLength <= MAX_PACKET_SIZE)
            require(destination.size >= totalLength)

            destination.fill(0, 0, 28)
            destination[0] = 0x45
            destination[2] = ((totalLength ushr 8) and 0xFF).toByte()
            destination[3] = (totalLength and 0xFF).toByte()
            destination[6] = 0x40.toByte()
            destination[8] = 64
            destination[9] = PROTO_UDP.toByte()
            writeIp(destination, 12, srcIp)
            writeIp(destination, 16, dstIp)
            val ipChecksum = checksum16(destination, 0, 20)
            destination[10] = (ipChecksum ushr 8).toByte()
            destination[11] = ipChecksum.toByte()

            destination[20] = (srcPort ushr 8).toByte()
            destination[21] = srcPort.toByte()
            destination[22] = (dstPort ushr 8).toByte()
            destination[23] = dstPort.toByte()
            destination[24] = (udpLength ushr 8).toByte()
            destination[25] = udpLength.toByte()
            destination[26] = 0
            destination[27] = 0
            System.arraycopy(payload, payloadOffset, destination, 28, payloadLength)
            return totalLength
        }

        fun buildUdpReply(
            srcIp: String,
            srcPort: Int,
            dstIp: String,
            dstPort: Int,
            payload: ByteArray,
        ): ByteArray {
            val result = ByteArray(28 + payload.size)
            writeUdpReply(
                destination = result,
                srcIp = parseAddress(srcIp),
                srcPort = srcPort,
                dstIp = parseAddress(dstIp),
                dstPort = dstPort,
                payload = payload,
                payloadOffset = 0,
                payloadLength = payload.size,
            )
            return result
        }

        fun toInetAddress(ip: Int): InetAddress = InetAddress.getByAddress(
            byteArrayOf(
                (ip ushr 24).toByte(),
                (ip ushr 16).toByte(),
                (ip ushr 8).toByte(),
                ip.toByte(),
            )
        )

        fun addressToString(ip: Int): String =
            "${(ip ushr 24) and 0xFF}.${(ip ushr 16) and 0xFF}." +
                "${(ip ushr 8) and 0xFF}.${ip and 0xFF}"

        fun parseAddress(address: String): Int {
            val parts = address.split('.')
            require(parts.size == 4) { "Not an IPv4 address: $address" }
            var result = 0
            for (part in parts) {
                val value = part.toInt()
                require(value in 0..255) { "Not an IPv4 address: $address" }
                result = (result shl 8) or value
            }
            return result
        }

        private fun readUInt16(buf: ByteArray, offset: Int): Int =
            ((buf[offset].toInt() and 0xFF) shl 8) or
                (buf[offset + 1].toInt() and 0xFF)

        private fun readIp(buf: ByteArray, offset: Int): Int =
            ((buf[offset].toInt() and 0xFF) shl 24) or
                ((buf[offset + 1].toInt() and 0xFF) shl 16) or
                ((buf[offset + 2].toInt() and 0xFF) shl 8) or
                (buf[offset + 3].toInt() and 0xFF)

        private fun writeIp(buf: ByteArray, offset: Int, ip: Int) {
            buf[offset] = (ip ushr 24).toByte()
            buf[offset + 1] = (ip ushr 16).toByte()
            buf[offset + 2] = (ip ushr 8).toByte()
            buf[offset + 3] = ip.toByte()
        }

        private fun checksum16(buf: ByteArray, offset: Int, length: Int): Int {
            var sum = 0L
            var index = offset
            val end = offset + length
            while (index + 1 < end) {
                sum += ((buf[index].toInt() and 0xFF) shl 8) or
                    (buf[index + 1].toInt() and 0xFF)
                index += 2
            }
            if (index < end) sum += (buf[index].toInt() and 0xFF) shl 8
            while (sum ushr 16 != 0L) sum = (sum and 0xFFFF) + (sum ushr 16)
            return sum.inv().toInt() and 0xFFFF
        }
    }
}

data class UdpDatagram(
    val srcPort: Int,
    val dstPort: Int,
    val raw: ByteArray,
    val payloadOffset: Int,
    val payloadLength: Int,
) {
    class View {
        var srcPort: Int = 0
        var dstPort: Int = 0
        var raw: ByteArray = ByteArray(0)
        var payloadOffset: Int = 0
        var payloadLength: Int = 0
        val hasPayload: Boolean get() = payloadLength > 0
    }

    val hasPayload: Boolean get() = payloadLength > 0

    companion object {
        fun parseInto(packet: IPv4Packet.View, result: UdpDatagram.View): Boolean {
            val raw = packet.raw
            val offset = packet.payloadOffset
            if (packet.length < offset + 8) return false
            val udpLength = ((raw[offset + 4].toInt() and 0xFF) shl 8) or
                (raw[offset + 5].toInt() and 0xFF)
            if (udpLength < 8 || offset + udpLength > packet.length) return false
            result.srcPort = ((raw[offset].toInt() and 0xFF) shl 8) or
                (raw[offset + 1].toInt() and 0xFF)
            result.dstPort = ((raw[offset + 2].toInt() and 0xFF) shl 8) or
                (raw[offset + 3].toInt() and 0xFF)
            result.raw = raw
            result.payloadOffset = offset + 8
            result.payloadLength = udpLength - 8
            return true
        }

        fun parse(packet: IPv4Packet): UdpDatagram? {
            val raw = packet.raw
            val offset = packet.payloadOffset
            if (packet.length < offset + 8) return null
            val srcPort = ((raw[offset].toInt() and 0xFF) shl 8) or
                (raw[offset + 1].toInt() and 0xFF)
            val dstPort = ((raw[offset + 2].toInt() and 0xFF) shl 8) or
                (raw[offset + 3].toInt() and 0xFF)
            val udpLength = ((raw[offset + 4].toInt() and 0xFF) shl 8) or
                (raw[offset + 5].toInt() and 0xFF)
            if (udpLength < 8 || offset + udpLength > packet.length) return null
            return UdpDatagram(
                srcPort = srcPort,
                dstPort = dstPort,
                raw = raw,
                payloadOffset = offset + 8,
                payloadLength = udpLength - 8,
            )
        }
    }
}
