package com.olzhasstik.madplus.net

import kotlin.math.roundToInt

internal class PhotonLatencyTracker {
    companion object {
        private const val ENET_HEADER_SIZE = 12
        private const val COMMAND_HEADER_SIZE = 12
        private const val ACK_COMMAND_SIZE = 20
        private const val COMMAND_ACK = 1
        private const val RELIABLE_FLAG = 1
        private const val HISTORY_SIZE = 128
        private const val MAX_COMMANDS = 64
        private const val MAX_REASONABLE_RTT_MS = 5_000.0
        private const val EMA_ALPHA = 0.20
    }

    private val packetTimes = IntArray(HISTORY_SIZE)
    private val sentAtNanos = LongArray(HISTORY_SIZE)
    private val occupied = BooleanArray(HISTORY_SIZE)
    private var writeIndex = 0
    private var smoothedRttMs = -1.0

    @Synchronized
    fun onOutbound(
        data: ByteArray,
        offset: Int,
        length: Int,
        nowNanos: Long,
    ) {
        val parsed = parseCommands(data, offset, length) ?: return
        if (!parsed.hasReliableCommand) return

        val packetTime = readInt32(data, offset + 4)
        for (index in packetTimes.indices) {
            if (occupied[index] && packetTimes[index] == packetTime) {
                sentAtNanos[index] = nowNanos
                return
            }
        }
        packetTimes[writeIndex] = packetTime
        sentAtNanos[writeIndex] = nowNanos
        occupied[writeIndex] = true
        writeIndex = (writeIndex + 1) % HISTORY_SIZE
    }

    @Synchronized
    fun onInbound(
        data: ByteArray,
        offset: Int,
        length: Int,
        nowNanos: Long,
    ): Int? {
        val parsed = parseCommands(data, offset, length) ?: return null
        var updated: Int? = null
        var commandOffset = parsed.commandsOffset

        repeat(parsed.commandCount) {
            val commandType = data[commandOffset].toInt() and 0xFF
            val commandLength = readInt32(data, commandOffset + 4)
            if (commandType == COMMAND_ACK && commandLength >= ACK_COMMAND_SIZE) {
                val acknowledgedPacketTime = readInt32(data, commandOffset + 16)
                val historyIndex = findPacketTime(acknowledgedPacketTime)
                if (historyIndex >= 0) {
                    val elapsedNanos = nowNanos - sentAtNanos[historyIndex]
                    occupied[historyIndex] = false
                    val sampleMs = elapsedNanos / 1_000_000.0
                    if (sampleMs in 0.0..MAX_REASONABLE_RTT_MS) {
                        smoothedRttMs = if (smoothedRttMs < 0.0) {
                            sampleMs
                        } else {
                            smoothedRttMs + EMA_ALPHA * (sampleMs - smoothedRttMs)
                        }
                        updated = smoothedRttMs.roundToInt().coerceAtLeast(0)
                    }
                }
            }
            commandOffset += commandLength
        }
        return updated
    }

    private fun findPacketTime(packetTime: Int): Int {
        for (index in packetTimes.indices) {
            if (occupied[index] && packetTimes[index] == packetTime) return index
        }
        return -1
    }

    private data class ParsedCommands(
        val commandsOffset: Int,
        val commandCount: Int,
        val hasReliableCommand: Boolean,
    )

    private fun parseCommands(
        data: ByteArray,
        offset: Int,
        length: Int,
    ): ParsedCommands? {
        if (offset < 0 || length < ENET_HEADER_SIZE) return null
        if (offset > data.size || length > data.size - offset) return null

        val commandCount = data[offset + 3].toInt() and 0xFF
        if (commandCount !in 1..MAX_COMMANDS) return null

        val end = offset + length
        var commandOffset = offset + ENET_HEADER_SIZE
        var hasReliable = false
        repeat(commandCount) {
            if (commandOffset + COMMAND_HEADER_SIZE > end) return null
            val commandLength = readInt32(data, commandOffset + 4)
            if (commandLength < COMMAND_HEADER_SIZE ||
                commandLength > end - commandOffset
            ) {
                return null
            }
            val flags = data[commandOffset + 2].toInt() and 0xFF
            if (flags and RELIABLE_FLAG != 0) hasReliable = true
            commandOffset += commandLength
        }

        return ParsedCommands(
            commandsOffset = offset + ENET_HEADER_SIZE,
            commandCount = commandCount,
            hasReliableCommand = hasReliable,
        )
    }

    private fun readInt32(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 24) or
            ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or
            (data[offset + 3].toInt() and 0xFF)
}
