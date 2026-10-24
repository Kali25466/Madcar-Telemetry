package com.olzhasstik.madplus.net

import android.net.VpnService
import android.util.Log
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import kotlin.random.Random

internal class RelayProtectionException(message: String) : IllegalStateException(message)

internal fun prepareTcpRelaySocket(
    socket: Socket,
    protect: (Socket) -> Boolean,
    destination: String,
) {
    socket.bind(InetSocketAddress(0))
    if (!protect(socket)) {
        throw RelayProtectionException("Unable to protect TCP relay socket for $destination")
    }
}

class TcpRelay(
    private val vpnService: VpnService,
    private val output: FileOutputStream,
    private val executor: ExecutorService,
    private val onProtectionFailure: (String) -> Unit = {},
) {
    companion object {
        private const val TAG = "MadPlusTcp"
        private const val CONNECT_TIMEOUT_MS = 8_000
        private val EMPTY_PAYLOAD = ByteArray(0)
    }

    private class Connection(
        val socket: Socket,
        val socketOutput: OutputStream,
        @Volatile var clientNextSeq: Long,
        @Volatile var ourSeq: Long,
    )

    private val connections = ConcurrentHashMap<Int, Connection>()
    private val connecting = ConcurrentHashMap.newKeySet<Int>()
    private val packetBuffer = object : ThreadLocal<ByteArray>() {
        override fun initialValue(): ByteArray = ByteArray(IPv4Packet.MAX_PACKET_SIZE)
    }

    fun handle(packet: IPv4Packet, tcp: TcpSegment) {
        val existing = connections[tcp.srcPort]
        when {
            tcp.flags and TcpSegment.RST != 0 -> {
                existing?.let { runCatching { it.socket.close() } }
                connections.remove(tcp.srcPort)
                connecting.remove(tcp.srcPort)
            }
            tcp.flags and TcpSegment.SYN != 0 && existing == null -> {
                if (connecting.add(tcp.srcPort)) startNewConnection(packet, tcp)
            }
            existing != null -> handleEstablished(packet, tcp, existing)
            connecting.contains(tcp.srcPort) -> {



            }
            else -> {



            }
        }
    }

    private fun startNewConnection(packet: IPv4Packet, tcp: TcpSegment) {

        val dstIp = packet.dstIp
        val dstPort = tcp.dstPort
        val clientIsn = tcp.seq
        val clientIp = packet.srcIp
        val clientPort = tcp.srcPort

        executor.execute {
            var socket: Socket? = null
            try {
                socket = protectAndConnect(dstIp, dstPort)
                val ourIsn = Random.nextInt().toLong() and 0xFFFFFFFFL
                val connection = Connection(
                    socket = socket,
                    socketOutput = socket.getOutputStream(),
                    clientNextSeq = (clientIsn + 1) and 0xFFFFFFFFL,
                    ourSeq = (ourIsn + 1) and 0xFFFFFFFFL,
                )
                connections[clientPort] = connection
                connecting.remove(clientPort)
                writeSegment(
                    srcIp = dstIp,
                    srcPort = dstPort,
                    dstIp = clientIp,
                    dstPort = clientPort,
                    seq = ourIsn,
                    ack = connection.clientNextSeq,
                    flags = TcpSegment.SYN or TcpSegment.ACK,
                )
                pumpSocketToTun(clientIp, clientPort, dstIp, dstPort, connection)
            } catch (e: Exception) {
                runCatching { socket?.close() }
                connecting.remove(clientPort)
                if (e is RelayProtectionException) {
                    onProtectionFailure(e.message ?: "Unable to protect TCP relay socket")
                    return@execute
                }
                Log.w(
                    TAG,
                    "TCP connect basarisiz (${IPv4Packet.addressToString(dstIp)}:" +
                        "$dstPort): ${e.message}",
                )
                sendRst(packet, tcp)
            }
        }
    }












    private fun protectAndConnect(dstIp: Int, dstPort: Int): Socket {
        val socket = Socket()
        try {
            prepareTcpRelaySocket(
                socket = socket,
                protect = vpnService::protect,
                destination = "${IPv4Packet.addressToString(dstIp)}:$dstPort",
            )
            socket.connect(
                InetSocketAddress(IPv4Packet.toInetAddress(dstIp), dstPort),
                CONNECT_TIMEOUT_MS,
            )
            return socket
        } catch (e: Exception) {
            runCatching { socket.close() }
            throw e
        }
    }

    private fun handleEstablished(
        packet: IPv4Packet,
        tcp: TcpSegment,
        connection: Connection,
    ) {
        if (tcp.flags and TcpSegment.ACK != 0 && !tcp.hasPayload &&
            (tcp.flags and (TcpSegment.SYN or TcpSegment.FIN or TcpSegment.RST)) == 0
        ) {



            return
        }

        if (tcp.hasPayload) {
            if (tcp.seq == connection.clientNextSeq) {
                try {
                    connection.socketOutput.write(
                        tcp.raw,
                        tcp.payloadOffset,
                        tcp.payloadLength,
                    )
                    connection.clientNextSeq =
                        (connection.clientNextSeq + tcp.payloadLength) and 0xFFFFFFFFL
                } catch (e: Exception) {
                    Log.w(TAG, "gercek sockete yazma hatasi: ${e.message}")
                }
            }
            writeSegment(
                srcIp = packet.dstIp,
                srcPort = tcp.dstPort,
                dstIp = packet.srcIp,
                dstPort = tcp.srcPort,
                seq = connection.ourSeq,
                ack = connection.clientNextSeq,
                flags = TcpSegment.ACK,
            )
        }

        if (tcp.flags and TcpSegment.FIN != 0) {
            connection.clientNextSeq = (connection.clientNextSeq + 1) and 0xFFFFFFFFL
            writeSegment(
                srcIp = packet.dstIp,
                srcPort = tcp.dstPort,
                dstIp = packet.srcIp,
                dstPort = tcp.srcPort,
                seq = connection.ourSeq,
                ack = connection.clientNextSeq,
                flags = TcpSegment.ACK,
            )
            runCatching { connection.socket.shutdownOutput() }
        }
    }

    private fun pumpSocketToTun(
        clientIp: Int,
        clientPort: Int,
        dstIp: Int,
        dstPort: Int,
        connection: Connection,
    ) {
        val readBuffer = ByteArray(4_096)
        try {
            val input = connection.socket.getInputStream()
            while (!connection.socket.isClosed) {
                val length = input.read(readBuffer)
                if (length < 0) break
                if (length == 0) continue
                writeSegment(
                    srcIp = dstIp,
                    srcPort = dstPort,
                    dstIp = clientIp,
                    dstPort = clientPort,
                    seq = connection.ourSeq,
                    ack = connection.clientNextSeq,
                    flags = TcpSegment.ACK or TcpSegment.PSH,
                    payload = readBuffer,
                    payloadOffset = 0,
                    payloadLength = length,
                )
                connection.ourSeq = (connection.ourSeq + length) and 0xFFFFFFFFL
            }
        } catch (e: Exception) {
            Log.d(
                TAG,
                "gercek soket okuma sonlandi (${IPv4Packet.addressToString(dstIp)}:" +
                    "$dstPort): ${e.message}",
            )
        } finally {
            writeSegment(
                srcIp = dstIp,
                srcPort = dstPort,
                dstIp = clientIp,
                dstPort = clientPort,
                seq = connection.ourSeq,
                ack = connection.clientNextSeq,
                flags = TcpSegment.FIN or TcpSegment.ACK,
            )
            runCatching { connection.socket.close() }
            connections.remove(clientPort, connection)
        }
    }

    private fun sendRst(packet: IPv4Packet, tcp: TcpSegment) {
        val consumedSequence = tcp.payloadLength +
            (if (tcp.flags and TcpSegment.SYN != 0) 1 else 0) +
            (if (tcp.flags and TcpSegment.FIN != 0) 1 else 0)
        writeSegment(
            srcIp = packet.dstIp,
            srcPort = tcp.dstPort,
            dstIp = packet.srcIp,
            dstPort = tcp.srcPort,
            seq = tcp.ack,
            ack = (tcp.seq + consumedSequence) and 0xFFFFFFFFL,
            flags = TcpSegment.RST or TcpSegment.ACK,
        )
    }

    private fun writeSegment(
        srcIp: Int,
        srcPort: Int,
        dstIp: Int,
        dstPort: Int,
        seq: Long,
        ack: Long,
        flags: Int,
        payload: ByteArray = EMPTY_PAYLOAD,
        payloadOffset: Int = 0,
        payloadLength: Int = payload.size,
    ) {
        val buffer = packetBuffer.get()
        val length = TcpSegment.writePacket(
            destination = buffer,
            srcIp = srcIp,
            srcPort = srcPort,
            dstIp = dstIp,
            dstPort = dstPort,
            seq = seq,
            ack = ack,
            flags = flags,
            payload = payload,
            payloadOffset = payloadOffset,
            payloadLength = payloadLength,
        )
        // The tunnel can be closed under us (VPN stopped, network switched) while a relay task is
        // still winding down; a failed write then is expected and must not escape the executor
        // thread (it used to surface as an uncaught EBADF in "MadPlus-Network").
        try {
            synchronized(output) { output.write(buffer, 0, length) }
        } catch (e: java.io.IOException) {
            Log.d(TAG, "tun yazma basarisiz (tunel kapali olabilir): ${e.message}")
        }
    }

    fun closeAll() {
        connections.values.forEach { runCatching { it.socket.close() } }
        connections.clear()
        connecting.clear()
    }
}
