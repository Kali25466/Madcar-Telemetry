package com.olzhasstik.madplus.net

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TelemetryParserTest {
    @Test
    fun decodes133ByteStateAndUpdatedOffsets() {
        val telemetry = TelemetryParser.tryParse(
            packet(),
            dstPort = 5056,
            srcPort = 40000,
            localOutbound = true,
        ).single()

        assertEquals(4, telemetry.gear)
        assertEquals(4500, telemetry.rpm)
        assertEquals(-1, telemetry.direction)
        assertEquals(0.75f, telemetry.fuel)
        assertEquals(0.8f, telemetry.throttle)
        assertEquals(0.1f, telemetry.handbrake)
        assertEquals(-0.5f, telemetry.steering)
        assertEquals(0.25f, telemetry.brake)
        assertTrue(telemetry.toJson().contains("\"rpm\":4500"))
        assertTrue(telemetry.engineRunning == true)
        assertFalse(telemetry.changingGear == true)
    }

    @Test
    fun decodesLegacy129ByteLocalPositionWithoutControls() {
        val telemetry = TelemetryParser.tryParse(
            packet(stateSize = 129),
            dstPort = 5056,
            srcPort = 40000,
            localOutbound = true,
        ).single()

        assertEquals(3, telemetry.playerId)
        assertEquals(10f, telemetry.x)
        assertEquals(1f, telemetry.y)
        assertEquals(20f, telemetry.z)
        assertTrue(telemetry.isLocalPlayer)
        assertNull(telemetry.gear)
        assertNull(telemetry.rpm)
        assertNull(telemetry.brake)
        assertNull(telemetry.gameClock)
        assertNull(telemetry.throttle)
        assertNull(telemetry.steering)
    }

    @Test
    fun decodesCaptured129ByteOpponentPositionOffsets() {
        val telemetry = TelemetryParser.tryParse(
            packet(
                stateSize = 129,
                prefix = byteArrayOf(
                    0xF3.toByte(), 0x04, 0x19, 0x02, 0xF5.toByte(), 0x43,
                ),
            ),
            dstPort = 59558,
            srcPort = 5056,
        ).single()

        assertEquals(3, telemetry.playerId)
        assertEquals(10f, telemetry.x)
        assertEquals(1f, telemetry.y)
        assertEquals(20f, telemetry.z)
        assertNull(telemetry.gear)
        assertNull(telemetry.rpm)
        assertFalse(telemetry.isLocalPlayer)
    }

    @Test
    fun decodesInboundTelemetryOnLearnedDynamicPort() {
        val payload = packet(
            prefix = byteArrayOf(
                0xF3.toByte(), 0x04, 0x19, 0x02, 0xF5.toByte(), 0x43,
            ),
        )

        assertTrue(
            TelemetryParser.tryParse(
                payload,
                dstPort = 43000,
                srcPort = 47000,
                localOutbound = false,
            ).isEmpty(),
        )

        val telemetry = TelemetryParser.tryParse(
            payload,
            dstPort = 43000,
            srcPort = 47000,
            localOutbound = false,
            isMadcarFlow = true,
        ).single()
        assertFalse(telemetry.isLocalPlayer)
    }

    @Test
    fun autoGearShiftsOneStepAndWaitsForAcknowledgement() {
        val controller = AutoGearboxController()
        val payload = packet().apply {
            putFloat(this, 39 + 96, 6_600f)
            putInt(this, 39 + 100, 1)
            putFloat(this, 39 + 88, 0f)
            putFloat(this, 39 + 92, 0f)
            putFloat(this, 39 + 108, 1f)
        }

        assertTrue(
            TelemetryParser.applyAutoGear(
                payload,
                payloadOffset = 0,
                payloadLength = payload.size,
                controller = controller,
                nowMs = 1_000,
            ),
        )
        assertEquals(5, readInt(payload, 39 + 112))
        assertEquals(1f, readFloat(payload, 39 + 108))

        val unacknowledged = packet().apply {
            putFloat(this, 39 + 96, 7_400f)
            putInt(this, 39 + 100, 1)
            putFloat(this, 39 + 88, 0f)
            putFloat(this, 39 + 92, 0f)
            putFloat(this, 39 + 108, 1f)
        }
        assertTrue(
            TelemetryParser.applyAutoGear(
                unacknowledged,
                payloadOffset = 0,
                payloadLength = unacknowledged.size,
                controller = controller,
                nowMs = 1_100,
            ),
        )
        assertEquals(5, readInt(unacknowledged, 39 + 112))

        val acknowledged = packet().apply {
            putFloat(this, 39 + 96, 5_200f)
            putInt(this, 39 + 100, 1)
            putFloat(this, 39 + 92, 0f)
            putFloat(this, 39 + 108, 1f)
            putInt(this, 39 + 112, 5)
        }
        assertFalse(
            TelemetryParser.applyAutoGear(
                acknowledged,
                payloadOffset = 0,
                payloadLength = acknowledged.size,
                controller = controller,
                nowMs = 1_200,
            ),
        )
        assertEquals(5, readInt(acknowledged, 39 + 112))

        val stableAtHighRpm = packet().apply {
            putFloat(this, 39 + 96, 7_400f)
            putInt(this, 39 + 100, 1)
            putFloat(this, 39 + 88, 0f)
            putFloat(this, 39 + 92, 0f)
            putFloat(this, 39 + 108, 1f)
            putInt(this, 39 + 112, 5)
        }
        assertFalse(
            TelemetryParser.applyAutoGear(
                stableAtHighRpm,
                payloadOffset = 0,
                payloadLength = stableAtHighRpm.size,
                controller = controller,
                nowMs = 1_300,
            ),
        )
        assertEquals(5, readInt(stableAtHighRpm, 39 + 112))
    }

    @Test
    fun autoGearPreservesRpmAndGearBelowUpshiftThreshold() {
        val payload = packet().apply {
            putFloat(this, 39 + 96, 5_500f)
            putInt(this, 39 + 100, 1)
            putFloat(this, 39 + 88, 0f)
            putFloat(this, 39 + 92, 0f)
            putFloat(this, 39 + 108, 0.8f)
        }

        assertFalse(
            TelemetryParser.applyAutoGear(
                payload,
                payloadOffset = 0,
                payloadLength = payload.size,
                controller = AutoGearboxController(),
                nowMs = 1_000,
            ),
        )
        assertEquals(5_500f, readFloat(payload, 39 + 96))
        assertEquals(4, readInt(payload, 39 + 112))
        assertEquals(0.8f, readFloat(payload, 39 + 108))
    }

    @Test
    fun autoGearRetriesUnacknowledgedUpshiftWithoutPermanentlyCappingGearbox() {
        val controller = AutoGearboxController()
        val rawGearSixRequest = packet().apply {
            putFloat(this, 39 + 96, 6_600f)
            putInt(this, 39 + 100, 1)
            putFloat(this, 39 + 88, 0f)
            putFloat(this, 39 + 92, 0f)
            putFloat(this, 39 + 108, 1f)
            putInt(this, 39 + 112, 5)
        }

        assertTrue(
            TelemetryParser.applyAutoGear(
                rawGearSixRequest,
                payloadOffset = 0,
                payloadLength = rawGearSixRequest.size,
                controller = controller,
                nowMs = 1_000,
            ),
        )
        assertEquals(6, readInt(rawGearSixRequest, 39 + 112))

        val rejectedRawGearSix = packet().apply {
            putFloat(this, 39 + 96, 7_400f)
            putInt(this, 39 + 100, 1)
            putFloat(this, 39 + 88, 0f)
            putFloat(this, 39 + 92, 0f)
            putFloat(this, 39 + 108, 1f)
            putInt(this, 39 + 112, 5)
        }
        assertFalse(
            TelemetryParser.applyAutoGear(
                rejectedRawGearSix,
                payloadOffset = 0,
                payloadLength = rejectedRawGearSix.size,
                controller = controller,
                nowMs = 2_600,
            ),
        )
        assertEquals(5, readInt(rejectedRawGearSix, 39 + 112))

        val retriesRawGearSix = packet().apply {
            putFloat(this, 39 + 96, 7_400f)
            putInt(this, 39 + 100, 1)
            putFloat(this, 39 + 88, 0f)
            putFloat(this, 39 + 92, 0f)
            putFloat(this, 39 + 108, 1f)
            putInt(this, 39 + 112, 5)
        }
        assertTrue(
            TelemetryParser.applyAutoGear(
                retriesRawGearSix,
                payloadOffset = 0,
                payloadLength = retriesRawGearSix.size,
                controller = controller,
                nowMs = 3_000,
            ),
        )
        assertEquals(6, readInt(retriesRawGearSix, 39 + 112))
    }

    @Test
    fun rpmGearboxShiftsOneAcknowledgedStepAtATimeWithoutTrackTargets() {
        val controller = AutoGearboxController()
        val request = packet().apply {
            putFloat(this, 39 + 96, 6_600f)
            putInt(this, 39 + 100, 1)
            putFloat(this, 39 + 88, 0f)
            putFloat(this, 39 + 92, 0f)
            putFloat(this, 39 + 108, 1f)
            putInt(this, 39 + 112, 1)
        }
        assertTrue(
            TelemetryParser.applyAutoGear(
                request,
                payloadOffset = 0,
                payloadLength = request.size,
                controller = controller,
                nowMs = 1_000,
                profileKey = "F1_2004",
                maximumGearLimit = 6,
            ),
        )
        assertEquals(2, readInt(request, 39 + 112))

        val acknowledged = packet().apply {
            putFloat(this, 39 + 96, 6_200f)
            putInt(this, 39 + 100, 1)
            putFloat(this, 39 + 88, 0f)
            putFloat(this, 39 + 92, 0f)
            putFloat(this, 39 + 108, 1f)
            putInt(this, 39 + 112, 2)
        }
        assertFalse(
            TelemetryParser.applyAutoGear(
                acknowledged,
                payloadOffset = 0,
                payloadLength = acknowledged.size,
                controller = controller,
                nowMs = 1_100,
                profileKey = "F1_2004",
                maximumGearLimit = 6,
            ),
        )
        assertEquals(2, readInt(acknowledged, 39 + 112))

        val nextStep = packet().apply {
            putFloat(this, 39 + 96, 5_000f)
            putInt(this, 39 + 100, 1)
            putFloat(this, 39 + 88, 0f)
            putFloat(this, 39 + 92, 0f)
            putFloat(this, 39 + 108, 1f)
            putInt(this, 39 + 112, 2)
        }
        assertFalse(
            TelemetryParser.applyAutoGear(
                nextStep,
                payloadOffset = 0,
                payloadLength = nextStep.size,
                controller = controller,
                nowMs = 1_500,
                profileKey = "F1_2004",
                maximumGearLimit = 6,
            ),
        )
        assertFalse(
            TelemetryParser.applyAutoGear(
                nextStep,
                payloadOffset = 0,
                payloadLength = nextStep.size,
                controller = controller,
                nowMs = 1_600,
                profileKey = "F1_2004",
                maximumGearLimit = 6,
            ),
        )
        putFloat(nextStep, 39 + 96, 6_600f)
        assertTrue(
            TelemetryParser.applyAutoGear(
                nextStep,
                payloadOffset = 0,
                payloadLength = nextStep.size,
                controller = controller,
                nowMs = 1_700,
                profileKey = "F1_2004",
                maximumGearLimit = 6,
            ),
        )
        assertEquals(3, readInt(nextStep, 39 + 112))
    }

    @Test
    fun rpmGearboxHonorsFiveGearCarLimit() {
        val target = AutoGearboxController().nextGear(
            gear = 5,
            rpm = 7_400f,
            throttle = 1f,
            brake = 0f,
            clutch = 0f,
            steering = 0f,
            direction = 1,
            engineRunning = true,
            changingGear = false,
            nowMs = 1_000,
            profileKey = "F1_1991",
            maximumGearLimit = 5,
        )
        assertEquals(5, target)
    }

    @Test
    fun brakingDownshiftsStepwiseAfterEachAcknowledgedShift() {
        val controller = AutoGearboxController()
        fun brakingPacket(gear: Int, rpm: Float): ByteArray = packet().apply {
            putFloat(this, 39 + 96, rpm)
            putInt(this, 39 + 100, 1)
            putFloat(this, 39 + 88, 0.5f)
            putFloat(this, 39 + 92, 0f)
            putFloat(this, 39 + 108, 0f)
            putInt(this, 39 + 112, gear)
        }

        val firstDownshift = brakingPacket(5, 5_000f)
        assertTrue(
            TelemetryParser.applyAutoGear(
                firstDownshift, 0, firstDownshift.size, controller, nowMs = 1_000,
            ),
        )
        assertEquals(4, readInt(firstDownshift, 39 + 112))

        val acknowledged = brakingPacket(4, 6_400f)
        assertFalse(
            TelemetryParser.applyAutoGear(
                acknowledged, 0, acknowledged.size, controller, nowMs = 1_200,
            ),
        )

        val secondDownshift = brakingPacket(4, 5_000f)
        assertTrue(
            TelemetryParser.applyAutoGear(
                secondDownshift, 0, secondDownshift.size, controller, nowMs = 1_600,
            ),
        )
        assertEquals(3, readInt(secondDownshift, 39 + 112))
    }

    @Test
    fun autoGearBranchesForBrakingCornerExitAndCoasting() {
        fun chooseGear(rpm: Float, throttle: Float, brake: Float, steering: Float): Int {
            val payload = packet().apply {
                putFloat(this, 39 + 96, rpm)
                putFloat(this, 39 + 88, brake)
                putFloat(this, 39 + 92, 0f)
                putFloat(this, 39 + 108, throttle)
                putFloat(this, 39 + 120, steering)
                putInt(this, 39 + 100, 1)
                putInt(this, 39 + 112, 5)
            }
            TelemetryParser.applyAutoGear(
                payload,
                payloadOffset = 0,
                payloadLength = payload.size,
                controller = AutoGearboxController(),
                nowMs = 1_000,
            )
            return readInt(payload, 39 + 112)
        }

        assertEquals(4, chooseGear(5_000f, 0f, 0.5f, 0f))
        assertEquals(4, chooseGear(5_300f, 1f, 0f, 0.5f))
        assertEquals(5, chooseGear(5_300f, 1f, 0f, 0f))
        assertEquals(4, chooseGear(4_000f, 0f, 0f, 0f))
    }

    @Test
    fun autoGearUsesHighBandThresholdsAndDistinctShiftDelays() {
        val controller = AutoGearboxController()
        fun next(
            gear: Int,
            rpm: Float,
            throttle: Float,
            brake: Float,
            nowMs: Long,
        ) = controller.nextGear(
            gear = gear,
            rpm = rpm,
            throttle = throttle,
            brake = brake,
            clutch = 0f,
            steering = 0f,
            direction = 1,
            engineRunning = true,
            changingGear = false,
            nowMs = nowMs,
        )

        assertEquals(4, next(4, 6_400f, 1f, 0f, 1_000))
        assertEquals(5, next(4, 6_500f, 1f, 0f, 1_010))
        assertEquals(5, next(5, 5_200f, 0f, 0f, 1_020))
        assertEquals(5, next(5, 6_500f, 1f, 0f, 1_300))
        assertEquals(6, next(5, 6_500f, 1f, 0f, 1_370))

        val rpmLimitGear = AutoGearboxController().nextGear(
            gear = 2,
            rpm = 7_000f,
            throttle = 0.2f,
            brake = 0f,
            clutch = 0f,
            steering = 0f,
            direction = 1,
            engineRunning = true,
            changingGear = false,
            nowMs = 1_000,
        )
        assertEquals(3, rpmLimitGear)

        val downshiftController = AutoGearboxController()
        fun downshift(gear: Int, rpm: Float, nowMs: Long) = downshiftController.nextGear(
            gear = gear,
            rpm = rpm,
            throttle = 0f,
            brake = 0.5f,
            clutch = 0f,
            steering = 0f,
            direction = 1,
            engineRunning = true,
            changingGear = false,
            nowMs = nowMs,
        )

        assertEquals(3, downshift(4, 5_000f, 2_000))
        assertEquals(3, downshift(3, 6_400f, 2_010))
        assertEquals(3, downshift(3, 5_000f, 2_200))
        assertEquals(2, downshift(3, 5_000f, 2_260))
    }

    @Test
    fun boostRampsExponentiallyToTenTimesStartingSpeed() {
        val controller = BoostController()
        fun applyAt(nowMs: Long): Float = controller.apply(
            velocityX = 80f / 3.6f,
            velocityY = 0f,
            velocityZ = 0f,
            throttle = 1f,
            brake = 0f,
            direction = 1,
            engineRunning = true,
            active = true,
            nowMs = nowMs,
        )!!.x

        assertEquals(80f / 3.6f, applyAt(1_000), 0.01f)
        assertEquals(kotlin.math.sqrt((80f / 3.6f) * (800f / 3.6f)), applyAt(1_750), 0.01f)
        assertEquals(800f / 3.6f, applyAt(2_500), 0.01f)
        assertEquals(800f / 3.6f, applyAt(4_000), 0.01f)
    }

    @Test
    fun boostRequiresThrottleAndStopsOnBrakeOrRelease() {
        val controller = BoostController()
        fun apply(active: Boolean, throttle: Float, brake: Float, nowMs: Long) =
            controller.apply(
                velocityX = 20f,
                velocityY = 0f,
                velocityZ = 0f,
                throttle = throttle,
                brake = brake,
                direction = 1,
                engineRunning = true,
                active = active,
                nowMs = nowMs,
            )

        assertNull(apply(active = true, throttle = 0.5f, brake = 0f, nowMs = 0))
        assertEquals(20f, apply(active = true, throttle = 1f, brake = 0f, nowMs = 100)!!.x)
        assertNull(apply(active = true, throttle = 1f, brake = 0.2f, nowMs = 200))
        assertNull(apply(active = false, throttle = 1f, brake = 0f, nowMs = 300))
    }

    @Test
    fun boostRewritesOnlyOutgoingVehicleVelocity() {
        val controller = BoostController()
        fun boostPacket(): ByteArray = packet().apply {
            putFloat(this, 39 + 64, 5f)
            putFloat(this, 39 + 68, 0f)
            putFloat(this, 39 + 72, 0f)
            putFloat(this, 39 + 88, 0f)
            putInt(this, 39 + 100, 1)
            putFloat(this, 39 + 108, 1f)
        }

        val firstPacket = boostPacket()
        assertFalse(
            TelemetryParser.applyBoost(firstPacket, 0, firstPacket.size, controller, true, 1_000),
        )
        val boostedPacket = boostPacket()
        assertTrue(
            TelemetryParser.applyBoost(boostedPacket, 0, boostedPacket.size, controller, true, 2_500),
        )
        assertEquals(50f, readFloat(boostedPacket, 39 + 64), 0.01f)
        assertEquals(0f, readFloat(boostedPacket, 39 + 68))
        assertEquals(0f, readFloat(boostedPacket, 39 + 72))
        assertEquals(4, readInt(boostedPacket, 39 + 112))
    }

    @Test
    fun telemetryJsonIncludesBoostStateAndReadableSpeed() {
        val json = TelemetryParser.Telemetry(
            t = 1_000L,
            playerId = 1,
            x = 0f,
            y = 0f,
            z = 0f,
            rotX = 0f,
            rotY = 0f,
            rotZ = 0f,
            rotW = 1f,
            velocityX = 20f,
            velocityY = 0f,
            velocityZ = 0f,
            isLocalPlayer = true,
            boostArmed = true,
            boostRewriteApplied = true,
            unboostedSpeedKmh = 65f,
        ).toJson()

        assertTrue(json.contains("\"wireSpeedKmh\":72.0"))
        assertTrue(json.contains("\"boostArmed\":true"))
        assertTrue(json.contains("\"boostRewriteApplied\":true"))
        assertTrue(json.contains("\"unboostedSpeedKmh\":65.0"))
    }

    private fun packet(
        stateSize: Int = 133,
        prefix: ByteArray = byteArrayOf(
            0xF3.toByte(), 0x02, 0xFD.toByte(), 0x02, 0xF4.toByte(),
            0x03, 0x19, 0xF5.toByte(), 0x43,
        ),
    ): ByteArray {
        val state = ByteArray(stateSize)
        state[0] = 0x19
        state[1] = 3
        putFloat(state, 11, 42f)
        putFloat(state, 36, 10f)
        putFloat(state, 40, 1f)
        putFloat(state, 44, 20f)
        putFloat(state, 60, 1f)
        putFloat(state, 64, 5f)
        putFloat(state, 88, 0.25f)
        putFloat(state, 92, 0.1f)
        putFloat(state, 96, 4500f)
        putInt(state, 100, -1)
        putFloat(state, 104, 0.75f)
        putFloat(state, 108, 0.8f)
        putInt(state, 112, 4)
        putFloat(state, 116, 0.1f)
        putFloat(state, 120, -0.5f)
        state[124] = 1

        val sizeBytes = if (stateSize == 133) {
            byteArrayOf(0x85.toByte(), 0x01)
        } else {
            byteArrayOf(0x81.toByte(), 0x01)
        }
        val message = prefix + sizeBytes + state
        val commandLength = 16 + message.size
        return ByteArray(12 + commandLength).apply {
            this[3] = 1
            this[12] = 7
            putIntBigEndian(this, 16, commandLength)
            message.copyInto(this, 28)
        }
    }

    private fun putFloat(bytes: ByteArray, offset: Int, value: Float) =
        putInt(bytes, offset, value.toBits())

    private fun readFloat(bytes: ByteArray, offset: Int): Float =
        Float.fromBits(readInt(bytes, offset))

    private fun readInt(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    private fun putInt(bytes: ByteArray, offset: Int, value: Int) {
        repeat(4) { index -> bytes[offset + index] = (value ushr (index * 8)).toByte() }
    }

    private fun putIntBigEndian(bytes: ByteArray, offset: Int, value: Int) {
        repeat(4) { index ->
            bytes[offset + index] = (value ushr ((3 - index) * 8)).toByte()
        }
    }
}
