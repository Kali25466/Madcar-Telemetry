package com.olzhasstik.madplus.net

import com.olzhasstik.madplus.account.FlagHudAsset
import com.olzhasstik.madplus.account.StartLightsCue
import java.nio.charset.Charset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ChatRelayParserTest {
    private val utf32Le = Charset.forName("UTF-32LE")

    @Test
    fun decodesExactUtf32RaceControlPhraseAtArbitraryOffset() {
        val payload = ByteArray(17) { 0x55 }
        val text = "Safety   Car".toByteArray(utf32Le)
        val field = ByteArray(8 + text.size + 4)
        field[0] = 0xE0.toByte()
        field[1] = 0x2E
        field[4] = text.size.toByte()
        text.copyInto(field, 8)
        field.copyInto(payload, 5)

        assertEquals(
            ChatRelayParser.Relay.SAFETY_CAR,
            ChatRelayParser.find(payload, 0, payload.size),
        )
    }

    @Test
    fun rejectsNearMatchesAndWrongLength() {
        val phrase = "green flags".toByteArray(utf32Le)
        val payload = ByteArray(8 + phrase.size + 4)
        payload[0] = 0xE0.toByte()
        payload[1] = 0x2E
        payload[4] = phrase.size.toByte()
        phrase.copyInto(payload, 8)

        assertNull(ChatRelayParser.find(payload, 0, payload.size))
    }

    @Test
    fun recognizesGreenFlagButNotGreenAlone() {
        fun payloadFor(value: String): ByteArray {
            val text = value.toByteArray(utf32Le)
            return ByteArray(8 + text.size + 4).also { payload ->
                payload[0] = 0xE0.toByte()
                payload[1] = 0x2E
                payload[4] = text.size.toByte()
                text.copyInto(payload, 8)
            }
        }

        assertEquals(
            ChatRelayParser.Relay.GREEN_FLAG,
            ChatRelayParser.find(payloadFor("GREEN FLAG"), 0, payloadFor("GREEN FLAG").size),
        )
        assertNull(ChatRelayParser.find(payloadFor("green"), 0, payloadFor("green").size))
    }

    @Test
    fun continuesPastOrdinaryChatToFindLaterTrigger() {
        fun field(value: String): ByteArray {
            val text = value.toByteArray(utf32Le)
            return ByteArray(8 + text.size + 4).also { payload ->
                payload[0] = 0xE0.toByte()
                payload[1] = 0x2E
                payload[4] = text.size.toByte()
                text.copyInto(payload, 8)
            }
        }

        val ordinary = field("brake t1 pls")
        val trigger = field("red flag")
        val payload = ordinary + trigger

        assertEquals(
            ChatRelayParser.Relay.RED_FLAG,
            ChatRelayParser.find(payload, 0, payload.size),
        )
    }

    @Test
    fun decodesLiveTerminatedUtf32FieldWithoutLengthWord() {
        val text = "red flag".toByteArray(utf32Le)
        val payload = ByteArray(4 + text.size + 4).also {
            it[0] = 0xE0.toByte()
            it[1] = 0x2E
            text.copyInto(it, 4)
        }

        assertEquals(
            ChatRelayParser.Relay.RED_FLAG,
            ChatRelayParser.find(payload, 0, payload.size),
        )
    }

    @Test
    fun decodesCapturedPacketStyleChatFieldWithLeadingBinaryData() {
        val text = "safety car".toByteArray(utf32Le)
        val payload = ByteArray(65 + 4 + text.size + 4 + 12) { 0x41 }
        payload[65] = 0xE0.toByte()
        payload[66] = 0x2E
        text.copyInto(payload, 69)
        payload.fill(0.toByte(), 69 + text.size, 69 + text.size + 4)
        payload.fill(0x41.toByte(), 69 + text.size + 4, payload.size)

        assertEquals(
            ChatRelayParser.Relay.SAFETY_CAR,
            ChatRelayParser.find(payload, 0, payload.size),
        )
    }

    @Test
    fun recognizesEveryTriggerRegardlessOfLetterCase() {
        val cases = listOf(
            "SaFeTy CaR" to ChatRelayParser.Relay.SAFETY_CAR,
            "rEd FlAg" to ChatRelayParser.Relay.RED_FLAG,
            "Sc EnDiNg" to ChatRelayParser.Relay.SC_ENDING,
            "CtRl" to ChatRelayParser.Relay.CONTROL,
            "GrEeN fLaG" to ChatRelayParser.Relay.GREEN_FLAG,
        )

        cases.forEach { (value, expected) ->
            val text = value.toByteArray(utf32Le)
            val payload = ByteArray(4 + text.size + 4).also {
                it[0] = 0xE0.toByte()
                it[1] = 0x2E
                text.copyInto(it, 4)
            }
            assertEquals(expected, ChatRelayParser.find(payload, 0, payload.size), value)
        }
    }

    @Test
    fun ignoresOrdinaryChatAndNonAsciiPayloads() {
        fun payloadFor(value: String): ByteArray {
            val text = value.toByteArray(utf32Le)
            return ByteArray(4 + text.size + 4).also {
                it[0] = 0xE0.toByte()
                it[1] = 0x2E
                text.copyInto(it, 4)
            }
        }

        assertNull(ChatRelayParser.find(payloadFor("someone typed safety car here"), 0, payloadFor("someone typed safety car here").size))
        assertNull(ChatRelayParser.find(payloadFor("安全 car"), 0, payloadFor("安全 car").size))
    }

    @Test
    fun findsExactTriggerInCapturedStyleUtf32Bytes() {
        val trigger = "GREEN FLAG".toByteArray(utf32Le)
        val payload = ByteArray(40 + trigger.size + 4) { 0x55 }
        payload[36] = 0xE0.toByte()
        payload[37] = 0x2E
        payload[38] = 0x00
        payload[39] = 0x00
        trigger.copyInto(payload, 40)
        payload.fill(0.toByte(), 40 + trigger.size, 40 + trigger.size + 4)

        assertEquals(
            ChatRelayParser.Relay.GREEN_FLAG,
            ChatRelayParser.find(payload, 0, payload.size),
        )
    }

    @Test
    fun fastPathRecognizesEveryLiveTriggerInAnyCase() {
        val cases = listOf(
            "SaFeTy CaR" to ChatRelayParser.Relay.SAFETY_CAR,
            "rEd FlAg" to ChatRelayParser.Relay.RED_FLAG,
            "Sc EnDiNg" to ChatRelayParser.Relay.SC_ENDING,
            "CtRl" to ChatRelayParser.Relay.CONTROL,
            "GrEeN fLaG" to ChatRelayParser.Relay.GREEN_FLAG,
        )
        cases.forEach { (value, expected) ->
            val text = value.toByteArray(utf32Le)
            val payload = ByteArray(4 + text.size + 4).also {
                it[0] = 0xE0.toByte()
                it[1] = 0x2E
                text.copyInto(it, 4)
            }
            assertEquals(expected, ChatRelayParser.find(payload, 0, payload.size), value)
        }
    }

    @Test
    fun recognizesNewHazardMessagesAndMapsTheirArtwork() {
        val cases = listOf(
            Triple("formation lap", ChatRelayParser.Relay.FORMATION_LAP, FlagHudAsset.FORMATION_LAP),
            Triple("vsc deployed", ChatRelayParser.Relay.VSC_DEPLOYED, FlagHudAsset.VSC_DEPLOYED),
            Triple("virtual safety car ending", ChatRelayParser.Relay.VSC_ENDING, FlagHudAsset.VSC_ENDING),
            Triple(
                "return to racing speed",
                ChatRelayParser.Relay.RETURN_TO_RACING_SPEED,
                FlagHudAsset.RETURN_TO_RACING_SPEED,
            ),
            Triple("vsc on", ChatRelayParser.Relay.VSC_DEPLOYED, FlagHudAsset.VSC_DEPLOYED),
            Triple(
                "vsc off",
                ChatRelayParser.Relay.RETURN_TO_RACING_SPEED,
                FlagHudAsset.RETURN_TO_RACING_SPEED,
            ),
            Triple("prepare to resume racing", ChatRelayParser.Relay.CONTROL, FlagHudAsset.CONTROL),
            Triple("formation lap", ChatRelayParser.Relay.FORMATION_LAP, FlagHudAsset.FORMATION_LAP),
        )

        cases.forEach { (value, expected, expectedAsset) ->
            val text = value.toByteArray(utf32Le)
            val payload = ByteArray(4 + text.size + 4).also {
                it[0] = 0xE0.toByte()
                it[1] = 0x2E
                text.copyInto(it, 4)
            }
            assertEquals(expected, ChatRelayParser.find(payload, 0, payload.size), value)
            assertEquals(expectedAsset, expected.asset, value)
        }
    }

    @Test
    fun recognizesCaseInsensitiveStartLightCountdownAndGo() {
        val cases = listOf(
            Triple("5L", ChatRelayParser.Relay.START_LIGHTS_5, StartLightsCue.ONE_LIGHT),
            Triple("4l", ChatRelayParser.Relay.START_LIGHTS_4, StartLightsCue.TWO_LIGHTS),
            Triple("3L", ChatRelayParser.Relay.START_LIGHTS_3, StartLightsCue.THREE_LIGHTS),
            Triple("2l", ChatRelayParser.Relay.START_LIGHTS_2, StartLightsCue.FOUR_LIGHTS),
            Triple("1L", ChatRelayParser.Relay.START_LIGHTS_1, StartLightsCue.FIVE_LIGHTS),
            Triple("GO", ChatRelayParser.Relay.START_LIGHTS_GO, StartLightsCue.GO),
        )

        cases.forEach { (value, expectedRelay, expectedCue) ->
            val text = value.toByteArray(utf32Le)
            val payload = ByteArray(4 + text.size + 4).also {
                it[0] = 0xE0.toByte()
                it[1] = 0x2E
                text.copyInto(it, 4)
            }
            val relay = ChatRelayParser.find(payload, 0, payload.size)
            assertEquals(expectedRelay, relay, value)
            assertEquals(expectedCue, relay?.startLightsCue, value)
        }
    }

    @Test
    fun acceptsNormalizedWhitespaceAroundTrigger() {
        val text = "  Safety   Car  ".toByteArray(utf32Le)
        val payload = ByteArray(4 + text.size + 4).also {
            it[0] = 0xE0.toByte()
            it[1] = 0x2E
            text.copyInto(it, 4)
        }
        assertEquals(
            ChatRelayParser.Relay.SAFETY_CAR,
            ChatRelayParser.find(payload, 0, payload.size),
        )
    }

    @Test
    fun acceptsCapturedLengthBeforeKeyFormat() {
        val text = "red flag".toByteArray(utf32Le)
        val payload = ByteArray(5 + 4 + text.size).also {
            it[0] = 0xFF.toByte()
            it[1] = text.size.toByte()
            it[5] = 0xE0.toByte()
            it[6] = 0x2E
            text.copyInto(it, 9)
        }
        assertEquals(
            ChatRelayParser.Relay.RED_FLAG,
            ChatRelayParser.find(payload, 0, payload.size),
        )
    }
}
