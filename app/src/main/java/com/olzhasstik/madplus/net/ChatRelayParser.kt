package com.olzhasstik.madplus.net

import com.olzhasstik.madplus.account.FlagHudAsset
import com.olzhasstik.madplus.account.FlagState
import com.olzhasstik.madplus.account.StartLightsCue
import java.text.Normalizer
import java.util.Locale


internal object ChatRelayParser {
    private const val PARAMETER_KEY = 0x2EE0
    private const val UTF32_UNIT_SIZE = 4
    private const val MAX_MESSAGE_BYTES = 512

    enum class Relay(
        val phrase: String,
        val asset: FlagHudAsset,
        val flagState: FlagState?,
        vararg aliases: String,
    ) {
        SAFETY_CAR(
            "safety car", FlagHudAsset.DEPLOYED, FlagState.DEPLOYED,
            "safety car deployed",
        ),
        RED_FLAG("red flag", FlagHudAsset.RED, FlagState.RED),
        SC_ENDING(
            "sc ending", FlagHudAsset.ENDING, FlagState.ENDING,
            "safety car ending",
        ),
        CONTROL(
            "ctrl", FlagHudAsset.CONTROL, FlagState.CONTROL,
            "prepare to resume racing",
        ),
        GREEN_FLAG("green flag", FlagHudAsset.GREEN, FlagState.GREEN),
        FORMATION_LAP("formation lap", FlagHudAsset.FORMATION_LAP, null),
        VSC_DEPLOYED(
            "vsc deployed", FlagHudAsset.VSC_DEPLOYED, null,
            "vsc on",
            "virtual safety car deployed",
            "virtual safety car on",
        ),
        VSC_ENDING(
            "vsc ending", FlagHudAsset.VSC_ENDING, null,
            "virtual safety car ending",
        ),
        RETURN_TO_RACING_SPEED(
            "return to racing speed", FlagHudAsset.RETURN_TO_RACING_SPEED, null,
            "vsc off",
            "virtual safety car off",
        ),
        START_LIGHTS_5("5l", FlagHudAsset.NONE, null),
        START_LIGHTS_4("4l", FlagHudAsset.NONE, null),
        START_LIGHTS_3("3l", FlagHudAsset.NONE, null),
        START_LIGHTS_2("2l", FlagHudAsset.NONE, null),
        START_LIGHTS_1("1l", FlagHudAsset.NONE, null),
        START_LIGHTS_GO("go", FlagHudAsset.NONE, null);

        val aliases: List<String> = aliases.toList()

        val startLightsCue: StartLightsCue?
            get() = when (this) {
                START_LIGHTS_5 -> StartLightsCue.ONE_LIGHT
                START_LIGHTS_4 -> StartLightsCue.TWO_LIGHTS
                START_LIGHTS_3 -> StartLightsCue.THREE_LIGHTS
                START_LIGHTS_2 -> StartLightsCue.FOUR_LIGHTS
                START_LIGHTS_1 -> StartLightsCue.FIVE_LIGHTS
                START_LIGHTS_GO -> StartLightsCue.GO
                else -> null
            }
    }

    private val triggerSignatures = Relay.entries.flatMap { relay ->
        (listOf(relay.phrase) + relay.aliases).map { phrase ->
            relay to phrase.map { it.code }.toIntArray()
        }
    }

    fun find(data: ByteArray, offset: Int, length: Int): Relay? {
        val end = (offset + length).coerceAtMost(data.size)
        var cursor = offset.coerceAtLeast(0)
        while (cursor + 4 <= end) {
            if (readUInt32LE(data, cursor) != PARAMETER_KEY) {
                cursor++
                continue
            }

            val textStart = cursor + 4
            if (cursor >= 4) {
                val byteCount = readUInt32LE(data, cursor - 4)
                if (byteCount > 0 && byteCount <= MAX_MESSAGE_BYTES &&
                    byteCount % UTF32_UNIT_SIZE == 0 &&
                    textStart + byteCount <= end
                ) {
                    matchRelay(decodeUtf32Le(data, textStart, byteCount))?.let { return it }
                }
            }
            findDirectTrigger(data, textStart, end)?.let { return it }
            if (textStart + 4 <= end) {
                val byteCount = readUInt32LE(data, textStart)
                if (byteCount > 0 && byteCount <= MAX_MESSAGE_BYTES &&
                    byteCount % UTF32_UNIT_SIZE == 0 &&
                    textStart + 4 + byteCount <= end
                ) {
                    matchRelay(decodeUtf32Le(data, textStart + 4, byteCount))?.let { return it }
                }
            }
            decodeUtf32LeUntilTerminator(data, textStart, end)?.let {
                matchRelay(it)?.let { relay -> return relay }
            }

            cursor = textStart + UTF32_UNIT_SIZE
        }
        return null
    }

    private fun findDirectTrigger(data: ByteArray, offset: Int, end: Int): Relay? {
        for ((relay, codePoints) in triggerSignatures) {
            val byteCount = codePoints.size * UTF32_UNIT_SIZE
            if (offset + byteCount + UTF32_UNIT_SIZE > end) continue
            var cursor = offset
            var matched = true
            for (codePoint in codePoints) {
                if (readUInt32LE(data, cursor).lowerAscii() != codePoint) {
                    matched = false
                    break
                }
                cursor += UTF32_UNIT_SIZE
            }
            if (matched && readUInt32LE(data, cursor) == 0) {
                return relay
            }
        }
        return null
    }

    private fun matchRelay(text: String?): Relay? {
        val normalized = text?.let(::normalizeTrigger) ?: return null
        return Relay.entries.firstOrNull { relay ->
            normalized == relay.phrase || normalized in relay.aliases
        }
    }

    private fun decodeUtf32Le(data: ByteArray, offset: Int, byteCount: Int): String? {
        val builder = StringBuilder(byteCount / UTF32_UNIT_SIZE)
        var cursor = offset
        val end = offset + byteCount
        while (cursor < end) {
            val codePoint = (data[cursor].toInt() and 0xFF) or
                ((data[cursor + 1].toInt() and 0xFF) shl 8) or
                ((data[cursor + 2].toInt() and 0xFF) shl 16) or
                ((data[cursor + 3].toInt() and 0xFF) shl 24)
            if (codePoint == 0) break
            if (codePoint > Character.MAX_CODE_POINT ||
                codePoint in 0xD800..0xDFFF
            ) return null
            builder.appendCodePoint(codePoint)
            cursor += UTF32_UNIT_SIZE
        }
        return builder.toString()
    }

    private fun decodeUtf32LeUntilTerminator(
        data: ByteArray,
        offset: Int,
        end: Int,
    ): String? {
        val builder = StringBuilder()
        var cursor = offset
        while (cursor + UTF32_UNIT_SIZE <= end &&
            builder.length <= MAX_MESSAGE_BYTES / UTF32_UNIT_SIZE
        ) {
            val codePoint = readUInt32LE(data, cursor)
            if (codePoint == 0) return builder.toString()
            if (codePoint > Character.MAX_CODE_POINT || codePoint in 0xD800..0xDFFF) {
                return null
            }
            builder.appendCodePoint(codePoint)
            cursor += UTF32_UNIT_SIZE
        }
        return null
    }

    private fun normalizeTrigger(value: String): String? {
        val normalized = Normalizer.normalize(value, Normalizer.Form.NFC)
            .lowercase(Locale.ROOT)
            .trim()
            .split(Regex("\\s+"))
            .joinToString(" ")
        if (normalized.isEmpty() || normalized.length > MAX_MESSAGE_BYTES / UTF32_UNIT_SIZE) {
            return null
        }
        if (normalized.any {
                it != ' ' && it !in 'a'..'z' && it !in '0'..'9'
            }
        ) return null
        return normalized
    }

    private fun readUInt32LE(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)

    private fun Int.lowerAscii(): Int =
        if (this in 'A'.code..'Z'.code) this + ('a'.code - 'A'.code) else this
}
