package com.olzhasstik.madplus.net

import kotlin.math.abs
import kotlin.math.sqrt

object TelemetryParser {
    private val NOOP_TELEMETRY: (Telemetry) -> Unit = {}

    fun interface PrimitiveTelemetrySink {
        fun onTelemetry(
            t: Long, playerId: Int, x: Float, y: Float, z: Float,
            rotX: Float, rotY: Float, rotZ: Float, rotW: Float,
            velocityX: Float, velocityY: Float, velocityZ: Float,
            angularVelocityX: Float, angularVelocityY: Float, angularVelocityZ: Float,
            gear: Int, rpm: Int, rpmValid: Boolean, gameClock: Float, brake: Float, clutch: Float,
            direction: Int, fuel: Float, throttle: Float, handbrake: Float,
            steering: Float, engineRunning: Boolean, changingGear: Boolean,
            controlsValid: Boolean, isLocalPlayer: Boolean,
            senderTimeMs: Long, senderSessionId: Long,
            boostModeActive: Boolean?,
            boostGearRewriteApplied: Boolean?,
            originalGear: Int?,
        )
    }
    private const val INCLUDE_RAW_HEX = false
    private const val ENET_HEADER_SIZE = 12
    private const val COMMAND_HEADER_SIZE = 12
    private const val COMMAND_SEND_RELIABLE = 6
    private const val COMMAND_SEND_UNRELIABLE = 7
    private const val MAX_COMMANDS = 64

    
    
    
    private const val VEHICLE_STATE_SIZE = 133
    private const val OPPONENT_STATE_SIZE = 129
    private const val VEHICLE_MESSAGE_TYPE = 0x19
    private const val PLAYER_ID = 1
    private const val GAME_CLOCK = 11
    private const val POS_X = 36
    private const val POS_Y = 40
    private const val POS_Z = 44
    private const val ROT_X = 48
    private const val ROT_Y = 52
    private const val ROT_Z = 56
    private const val ROT_W = 60
    
    
    private const val VELOCITY_X = 64
    private const val VELOCITY_Y = 68
    private const val VELOCITY_Z = 72
    private const val TEST_SPEED_MPS = 150f / 3.6f
    private const val TEST_SPEED_THROTTLE = 0.999f
    private const val MIN_DIRECTION_MAGNITUDE = 0.001f
    private const val ANGULAR_VELOCITY_X = 76
    private const val ANGULAR_VELOCITY_Y = 80
    private const val ANGULAR_VELOCITY_Z = 84
    private const val BRAKE = 88
    private const val CLUTCH = 92
    private const val RPM = 96
    private const val MAX_WIRE_RPM = 20_000f
    private const val DIRECTION = 100
    private const val FUEL = 104
    private const val THROTTLE = 108
    private const val GEAR = 112
    private const val HANDBRAKE = 116
    private const val STEERING = 120
    private const val ENGINE_RUNNING = 124
    private const val CHANGING_GEAR = 125
    
    

    
    
    
    private val TX_STATE_PREFIX = intArrayOf(0xF3, 0x02, 0xFD, 0x02, 0xF4, 0x03, 0x19, 0xF5, 0x43)
    private val RX_STATE_PREFIX = intArrayOf(0xF3, 0x04, 0x19, 0x02, 0xF5, 0x43)
    private val TX_RPC_PREFIX = intArrayOf(0xF3, 0x02, 0xFD, 0x03, 0xF6, 0x03)

    
    
    data class RaceLapEvent(val lapNumber: Int, val senderTimeMs: Long,
        val senderSessionId: Long, val reliableSequence: Int)

    val MADCAR_PORTS = setOf(5055, 5056, 5058)

    fun isMadcarPort(port: Int): Boolean =
        port == 5055 || port == 5056 || port == 5058

    fun applyAutoGear(
        payload: ByteArray,
        payloadOffset: Int,
        payloadLength: Int,
        controller: AutoGearboxController,
        nowMs: Long,
        profileKey: String? = null,
        maximumGearLimit: Int? = null,
        ratioLearningKey: String? = profileKey,
        boostTestSpeedEnabled: Boolean = false,
    ): Boolean {
        if (payloadOffset < 0 || payloadLength < ENET_HEADER_SIZE ||
            payloadOffset > payload.size || payloadLength > payload.size - payloadOffset
        ) return false

        val end = payloadOffset + payloadLength
        val commandCount = payload[payloadOffset + 3].toInt() and 0xFF
        if (commandCount !in 1..MAX_COMMANDS) return false

        var cursor = payloadOffset + ENET_HEADER_SIZE
        repeat(commandCount) {
            if (end - cursor < COMMAND_HEADER_SIZE) return false
            val length = readInt32BE(payload, cursor + 4)
            if (length < COMMAND_HEADER_SIZE || length > end - cursor) return false
            cursor += length
        }
        if (cursor != end) return false

        var changed = false
        cursor = payloadOffset + ENET_HEADER_SIZE
        repeat(commandCount) {
            val commandStart = cursor
            val commandLength = readInt32BE(payload, commandStart + 4)
            val commandEnd = commandStart + commandLength
            cursor = commandEnd
            val commandType = payload[commandStart].toInt() and 0xFF
            val headerSize = when (commandType) {
                COMMAND_SEND_RELIABLE -> COMMAND_HEADER_SIZE
                COMMAND_SEND_UNRELIABLE -> COMMAND_HEADER_SIZE + 4
                else -> return@repeat
            }
            if (commandLength < headerSize) return@repeat
            val stateStart = vehicleStateStart(
                payload,
                commandStart + headerSize,
                commandEnd,
                TX_STATE_PREFIX,
                VEHICLE_STATE_SIZE,
            ) ?: return@repeat
            val stateEnd = stateStart + VEHICLE_STATE_SIZE
            val gear = readUInt32LE(payload, stateStart + GEAR, stateEnd) ?: return@repeat
            val rpm = readFloatLE(payload, stateStart + RPM, stateEnd) ?: return@repeat
            val brake = readFloatLE(payload, stateStart + BRAKE, stateEnd) ?: return@repeat
            val clutch = readFloatLE(payload, stateStart + CLUTCH, stateEnd) ?: return@repeat
            val direction = readUInt32LE(payload, stateStart + DIRECTION, stateEnd) ?: return@repeat
            val throttle = readFloatLE(payload, stateStart + THROTTLE, stateEnd) ?: return@repeat
            val steering = readFloatLE(payload, stateStart + STEERING, stateEnd) ?: return@repeat
            val velocityX = readFloatLE(payload, stateStart + VELOCITY_X, stateEnd) ?: Float.NaN
            val velocityY = readFloatLE(payload, stateStart + VELOCITY_Y, stateEnd) ?: Float.NaN
            val velocityZ = readFloatLE(payload, stateStart + VELOCITY_Z, stateEnd) ?: Float.NaN
            val speedMps = if (velocityX.isFinite() && velocityY.isFinite() &&
                velocityZ.isFinite()
            ) {
                sqrt(velocityX * velocityX + velocityY * velocityY + velocityZ * velocityZ)
                    .takeIf { it.isFinite() }
            } else {
                null
            }
            val changingGear = payload[stateStart + CHANGING_GEAR].toInt() != 0
            val engineRunning = payload[stateStart + ENGINE_RUNNING].toInt() != 0
            if (gear !in 0..6 || !rpm.isFinite() || rpm !in 0f..MAX_WIRE_RPM ||
                !throttle.isFinite() || throttle !in 0f..1f ||
                !brake.isFinite() || brake !in 0f..1f ||
                !clutch.isFinite() || clutch !in 0f..1f ||
                !steering.isFinite() || steering !in -1f..1f || direction !in -1..1
            ) return@repeat

            val targetGear = controller.nextGear(
                gear = gear,
                rpm = rpm,
                throttle = throttle,
                brake = brake,
                clutch = clutch,
                steering = steering,
                direction = direction,
                engineRunning = engineRunning,
                changingGear = changingGear,
                nowMs = nowMs,
                profileKey = profileKey,
                maximumGearLimit = maximumGearLimit,
                speedMps = speedMps,
                ratioLearningKey = ratioLearningKey,
            ) ?: return@repeat
            if (targetGear != gear) {
                writeUInt32LE(payload, stateStart + GEAR, targetGear)
                changed = true
            }
            if (boostTestSpeedEnabled && engineRunning && direction == 1 &&
                throttle >= TEST_SPEED_THROTTLE &&
                setVelocityMagnitude(payload, stateStart, stateEnd, TEST_SPEED_MPS)
            ) {
                changed = true
            }
        }
        return changed
    }

    private fun setVelocityMagnitude(
        payload: ByteArray,
        stateStart: Int,
        stateEnd: Int,
        targetSpeedMps: Float,
    ): Boolean {
        val velocityX = readFloatLE(payload, stateStart + VELOCITY_X, stateEnd) ?: return false
        val velocityY = readFloatLE(payload, stateStart + VELOCITY_Y, stateEnd) ?: return false
        val velocityZ = readFloatLE(payload, stateStart + VELOCITY_Z, stateEnd) ?: return false
        if (!velocityX.isFinite() || !velocityY.isFinite() || !velocityZ.isFinite()) return false

        var directionX = velocityX
        var directionY = velocityY
        var directionZ = velocityZ
        var magnitude = sqrt(directionX * directionX + directionY * directionY + directionZ * directionZ)
        if (!magnitude.isFinite() || magnitude < MIN_DIRECTION_MAGNITUDE) {
            val rotationX = readFloatLE(payload, stateStart + ROT_X, stateEnd) ?: return false
            val rotationY = readFloatLE(payload, stateStart + ROT_Y, stateEnd) ?: return false
            val rotationZ = readFloatLE(payload, stateStart + ROT_Z, stateEnd) ?: return false
            val rotationW = readFloatLE(payload, stateStart + ROT_W, stateEnd) ?: return false
            if (!rotationX.isFinite() || !rotationY.isFinite() ||
                !rotationZ.isFinite() || !rotationW.isFinite()
            ) return false
            directionX = 2f * (rotationX * rotationZ + rotationW * rotationY)
            directionY = 2f * (rotationY * rotationZ - rotationW * rotationX)
            directionZ = 1f - 2f * (rotationX * rotationX + rotationY * rotationY)
            magnitude = sqrt(
                directionX * directionX + directionY * directionY + directionZ * directionZ,
            )
            if (!magnitude.isFinite() || magnitude < MIN_DIRECTION_MAGNITUDE) return false
        }

        val scale = targetSpeedMps / magnitude
        val targetX = directionX * scale
        val targetY = directionY * scale
        val targetZ = directionZ * scale
        if (!targetX.isFinite() || !targetY.isFinite() || !targetZ.isFinite()) return false
        writeFloatLE(payload, stateStart + VELOCITY_X, targetX)
        writeFloatLE(payload, stateStart + VELOCITY_Y, targetY)
        writeFloatLE(payload, stateStart + VELOCITY_Z, targetZ)
        return true
    }

    private fun writeFloatLE(data: ByteArray, offset: Int, value: Float) {
        writeUInt32LE(data, offset, value.toBits())
    }

    data class Telemetry(
        val t: Long,
        val playerId: Int,
        val x: Float,
        val y: Float,
        val z: Float,
        
        
        
        val rotX: Float,
        val rotY: Float,
        val rotZ: Float,
        val rotW: Float,
        
        
        val velocityX: Float? = null,
        val velocityY: Float? = null,
        val velocityZ: Float? = null,
        val angularVelocityX: Float? = null,
        val angularVelocityY: Float? = null,
        val angularVelocityZ: Float? = null,
        val gear: Int? = null,
        val rpm: Int? = null,
        val gameClock: Float? = null,
        val brake: Float? = null,
        val clutch: Float? = null,
        val direction: Int? = null,
        val fuel: Float? = null,
        val throttle: Float? = null,
        val handbrake: Float? = null,
        val steering: Float? = null,
        val engineRunning: Boolean? = null,
        val changingGear: Boolean? = null,
        val rawHex: String? = null,
        val isLocalPlayer: Boolean = false,
        val senderTimeMs: Long? = null,
        val senderSessionId: Long? = null,
        val boostModeActive: Boolean? = null,
        val boostGearRewriteApplied: Boolean? = null,
        val originalGear: Int? = null,
    ) {
        fun toJson(networkLatencyMs: Int? = null): String = buildString(272) {
            append("{\"t\":").append(t)
            append(",\"playerId\":").append(playerId)
            append(",\"isLocalPlayer\":").append(isLocalPlayer)
            append(",\"x\":").append(x)
            append(",\"y\":").append(y)
            append(",\"z\":").append(z)
            append(",\"rotX\":").append(rotX)
            append(",\"rotY\":").append(rotY)
            append(",\"rotZ\":").append(rotZ)
            append(",\"rotW\":").append(rotW)
            append(",\"yawDeg\":").append(yawDeg)
            append(",\"pitchDeg\":").append(pitchDeg)
            append(",\"rollDeg\":").append(rollDeg)
            velocityX?.let { append(",\"velocityX\":").append(it) }
            velocityY?.let { append(",\"velocityY\":").append(it) }
            velocityZ?.let { append(",\"velocityZ\":").append(it) }
            wireSpeed?.let { append(",\"wireSpeedKmh\":").append(it * 3.6f) }
            originalGear?.let { append(",\"originalGear\":").append(it) }
            angularVelocityX?.let { append(",\"angularVelocityX\":").append(it) }
            angularVelocityY?.let { append(",\"angularVelocityY\":").append(it) }
            angularVelocityZ?.let { append(",\"angularVelocityZ\":").append(it) }
            gear?.let { append(",\"gear\":").append(it) }
            rpm?.let { append(",\"rpm\":").append(it) }
            gameClock?.let { append(",\"gameClock\":").append(it) }
            brake?.let { append(",\"brake\":").append(it) }
            clutch?.let { append(",\"clutch\":").append(it) }
            direction?.let { append(",\"direction\":").append(it) }
            fuel?.let { append(",\"fuel\":").append(it) }
            throttle?.let { append(",\"throttle\":").append(it) }
            handbrake?.let { append(",\"handbrake\":").append(it) }
            steering?.let { append(",\"steering\":").append(it) }
            engineRunning?.let { append(",\"engineRunning\":").append(it) }
            changingGear?.let { append(",\"changingGear\":").append(it) }
            boostModeActive?.let { append(",\"boostModeActive\":").append(it) }
            boostGearRewriteApplied?.let {
                append(",\"boostGearRewriteApplied\":").append(it)
            }
            networkLatencyMs?.takeIf { it >= 0 }?.let {
                append(",\"networkLatencyMs\":").append(it)
            }
            rawHex?.let { append(",\"raw\":\"").append(it).append('"') }
            append('}')
        }

        
        
        
        
        
        
        
        
        val wireSpeed: Float?
            get() {
                val vx = velocityX ?: return null
                val vy = velocityY ?: return null
                val vz = velocityZ ?: return null
                return kotlin.math.sqrt(vx * vx + vy * vy + vz * vz)
            }

        val yawDeg: Float
            get() {
                val sinYawCosPitch = 2f * (rotW * rotY + rotZ * rotX)
                val cosYawCosPitch = 1f - 2f * (rotX * rotX + rotY * rotY)
                return Math.toDegrees(
                    kotlin.math.atan2(sinYawCosPitch.toDouble(), cosYawCosPitch.toDouble())
                ).toFloat()
            }

        val pitchDeg: Float
            get() {
                val sinPitch = 2f * (rotW * rotX - rotZ * rotY)
                val clamped = sinPitch.coerceIn(-1f, 1f)
                return Math.toDegrees(kotlin.math.asin(clamped.toDouble())).toFloat()
            }

        val rollDeg: Float
            get() {
                val sinRollCosPitch = 2f * (rotW * rotZ + rotX * rotY)
                val cosRollCosPitch = 1f - 2f * (rotY * rotY + rotZ * rotZ)
                return Math.toDegrees(
                    kotlin.math.atan2(sinRollCosPitch.toDouble(), cosRollCosPitch.toDouble())
                ).toFloat()
            }
    }

    private fun isValidPos(x: Float, y: Float, z: Float): Boolean {
        if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return false
        if (abs(x) > 2000f || abs(y) > 500f || abs(z) > 2000f) return false
        var zeroish = 0
        if (abs(x) < 1e-2f) zeroish++
        if (abs(y) < 1e-2f) zeroish++
        if (abs(z) < 1e-2f) zeroish++
        return zeroish < 2
    }

    private fun readFloatLE(data: ByteArray, offset: Int, endExclusive: Int): Float? {
        if (offset < 0 || offset + 4 > endExclusive) return null
        val bits = (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)
        return Float.fromBits(bits)
    }

    private fun readUInt32LE(data: ByteArray, offset: Int, endExclusive: Int): Int? {
        if (offset < 0 || offset + 4 > endExclusive) return null
        return (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)
    }

    private fun readInt32BE(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 24) or
            ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or
            (data[offset + 3].toInt() and 0xFF)

    private fun writeUInt32LE(data: ByteArray, offset: Int, value: Int) {
        data[offset] = value.toByte()
        data[offset + 1] = (value ushr 8).toByte()
        data[offset + 2] = (value ushr 16).toByte()
        data[offset + 3] = (value ushr 24).toByte()
    }

    private fun vehicleStateStart(
        data: ByteArray,
        messageStart: Int,
        end: Int,
        prefix: IntArray,
        expectedStateSize: Int,
    ): Int? {
        if (end - messageStart < prefix.size + 1) return null
        for (i in prefix.indices) {
            if ((data[messageStart + i].toInt() and 0xFF) != prefix[i]) return null
        }
        var cursor = messageStart + prefix.size
        var size = 0L
        var shift = 0
        while (cursor < end && shift <= 28) {
            val byte = data[cursor++].toInt() and 0xFF
            size = size or ((byte and 0x7F).toLong() shl shift)
            if (byte and 0x80 == 0) {
                if (size != expectedStateSize.toLong()) return null
                if (size > end - cursor) return null
                if ((data[cursor].toInt() and 0xFF) != VEHICLE_MESSAGE_TYPE) return null
                return cursor
            }
            shift += 7
        }
        return null
    }

    
    fun forEachTelemetry(
        payload: ByteArray, payloadOffset: Int, payloadLength: Int,
        dstPort: Int, srcPort: Int, localOutbound: Boolean,
        onTelemetry: (Telemetry) -> Unit,
    ) = forEachTelemetry(payload, payloadOffset, payloadLength, dstPort, srcPort,
        localOutbound, null, onTelemetry, null)

    fun forEachPrimitiveTelemetry(
        payload: ByteArray,
        payloadOffset: Int,
        payloadLength: Int,
        dstPort: Int,
        srcPort: Int,
        localOutbound: Boolean = false,
        onRaceLap: ((RaceLapEvent) -> Unit)? = null,
        onTelemetry: PrimitiveTelemetrySink,
        isMadcarFlow: Boolean = false,
        boostModeActive: Boolean? = null,
        boostGearRewriteApplied: Boolean? = null,
        originalGear: Int? = null,
    ) {
        forEachTelemetry(
            payload = payload,
            payloadOffset = payloadOffset,
            payloadLength = payloadLength,
            dstPort = dstPort,
            srcPort = srcPort,
            localOutbound = localOutbound,
            onRaceLap = onRaceLap,
            onTelemetry = NOOP_TELEMETRY,
            onPrimitiveTelemetry = onTelemetry,
            isMadcarFlow = isMadcarFlow,
            boostModeActive = boostModeActive,
            boostGearRewriteApplied = boostGearRewriteApplied,
            originalGear = originalGear,
        )
    }

    fun forEachTelemetry(
        payload: ByteArray,
        payloadOffset: Int = 0,
        payloadLength: Int = payload.size - payloadOffset,
        dstPort: Int,
        srcPort: Int,
        localOutbound: Boolean = false,
        onRaceLap: ((RaceLapEvent) -> Unit)? = null,
        onTelemetry: (Telemetry) -> Unit,
        onPrimitiveTelemetry: PrimitiveTelemetrySink? = null,
        isMadcarFlow: Boolean = false,
        boostModeActive: Boolean? = null,
        boostGearRewriteApplied: Boolean? = null,
        originalGear: Int? = null,
    ) {
        if (payloadOffset < 0 || payloadLength < ENET_HEADER_SIZE) return
        if (payloadOffset > payload.size || payloadLength > payload.size - payloadOffset) return
        val outgoing = localOutbound || isMadcarPort(dstPort)
        if (!outgoing && !isMadcarPort(srcPort) && !isMadcarFlow) return
        val end = payloadOffset + payloadLength
        val commandCount = payload[payloadOffset + 3].toInt() and 0xFF
        if (commandCount !in 1..MAX_COMMANDS) return

        
        
        var cursor = payloadOffset + ENET_HEADER_SIZE
        repeat(commandCount) {
            if (end - cursor < COMMAND_HEADER_SIZE) return
            val length = readInt32BE(payload, cursor + 4)
            if (length < COMMAND_HEADER_SIZE || length > end - cursor) return
            cursor += length
        }
        if (cursor != end) return

        
        
        val senderTime = readInt32BE(payload, payloadOffset + 4).toLong() and 0xFFFFFFFFL
        val senderSession = readInt32BE(payload, payloadOffset + 8).toLong() and 0xFFFFFFFFL

        val now = System.currentTimeMillis()
        val prefix = if (outgoing) TX_STATE_PREFIX else RX_STATE_PREFIX
        cursor = payloadOffset + ENET_HEADER_SIZE
        repeat(commandCount) {
            val commandStart = cursor
            val commandLength = readInt32BE(payload, commandStart + 4)
            val commandEnd = commandStart + commandLength
            cursor = commandEnd
            val type = payload[commandStart].toInt() and 0xFF
            val headerSize = when (type) {
                COMMAND_SEND_RELIABLE -> COMMAND_HEADER_SIZE
                COMMAND_SEND_UNRELIABLE -> COMMAND_HEADER_SIZE + 4
                else -> return@repeat
            }
            if (commandLength < headerSize) return@repeat
            if (localOutbound && isMadcarPort(dstPort) &&
                type == COMMAND_SEND_RELIABLE && onRaceLap != null
            ) {
                val start = commandStart + headerSize
                
                
                if (commandEnd - start == 26 && TX_RPC_PREFIX.indices.all {
                        (payload[start + it].toInt() and 0xFF) == TX_RPC_PREFIX[it]
                    } && (payload[start + 6].toInt() and 0xFF) in 0..2 &&
                    payload[start + 7] == 0xF4.toByte() && payload[start + 8] == 0x03.toByte() &&
                    payload[start + 9] == 0x1D.toByte() && payload[start + 10] == 0xF5.toByte() &&
                    payload[start + 11] == 0x43.toByte() && payload[start + 12] == 13.toByte() &&
                    payload[start + 13] == 0x1D.toByte() && payload[start + 22] == 38.toByte() &&
                    payload[start + 23] == 0.toByte()
                ) {
                    val lap = (payload[start + 24].toInt() and 0xFF) or
                        ((payload[start + 25].toInt() and 0xFF) shl 8)
                    if (lap in 1..1000) onRaceLap(RaceLapEvent(lap, senderTime, senderSession,
                        readInt32BE(payload, commandStart + 8)))
                    return@repeat
                }
            }
            var stateSize = VEHICLE_STATE_SIZE
            var state = vehicleStateStart(
                payload,
                commandStart + headerSize,
                commandEnd,
                prefix,
                stateSize,
            )
            if (state == null) {
                stateSize = OPPONENT_STATE_SIZE
                state = vehicleStateStart(
                    payload,
                    commandStart + headerSize,
                    commandEnd,
                    prefix,
                    stateSize,
                ) ?: return@repeat
            }
            val stateStart = state ?: return@repeat
            val stateEnd = stateStart + stateSize
            val x = readFloatLE(payload, stateStart + POS_X, stateEnd) ?: return@repeat
            val y = readFloatLE(payload, stateStart + POS_Y, stateEnd) ?: return@repeat
            val z = readFloatLE(payload, stateStart + POS_Z, stateEnd) ?: return@repeat
            if (!isValidPos(x, y, z)) return@repeat
            val rotX = readFloatLE(payload, stateStart + ROT_X, stateEnd) ?: return@repeat
            val rotY = readFloatLE(payload, stateStart + ROT_Y, stateEnd) ?: return@repeat
            val rotZ = readFloatLE(payload, stateStart + ROT_Z, stateEnd) ?: return@repeat
            val rotW = readFloatLE(payload, stateStart + ROT_W, stateEnd) ?: return@repeat
            val rotationNorm = rotX * rotX + rotY * rotY + rotZ * rotZ + rotW * rotW
            if (!rotationNorm.isFinite() || rotationNorm !in 0.5f..1.5f) return@repeat
            
            
            val velocityX = readFloatLE(payload, stateStart + VELOCITY_X, stateEnd) ?: return@repeat
            val velocityY = readFloatLE(payload, stateStart + VELOCITY_Y, stateEnd) ?: return@repeat
            val velocityZ = readFloatLE(payload, stateStart + VELOCITY_Z, stateEnd) ?: return@repeat
            if (!velocityX.isFinite() || !velocityY.isFinite() || !velocityZ.isFinite()) return@repeat
            val angularVelocityX = readFloatLE(payload, stateStart + ANGULAR_VELOCITY_X, stateEnd) ?: return@repeat
            val angularVelocityY = readFloatLE(payload, stateStart + ANGULAR_VELOCITY_Y, stateEnd) ?: return@repeat
            val angularVelocityZ = readFloatLE(payload, stateStart + ANGULAR_VELOCITY_Z, stateEnd) ?: return@repeat
            if (!angularVelocityX.isFinite() || !angularVelocityY.isFinite() || !angularVelocityZ.isFinite()) {
                return@repeat
            }

            val localControls = localOutbound && stateSize == VEHICLE_STATE_SIZE
            val gear = if (localControls) readUInt32LE(payload, stateStart + GEAR, stateEnd) else null
            val rpm = if (localControls) readFloatLE(payload, stateStart + RPM, stateEnd) else null
            val clock = if (localControls) readFloatLE(payload, stateStart + GAME_CLOCK, stateEnd) else null
            val brake = if (localControls) readFloatLE(payload, stateStart + BRAKE, stateEnd) else null
            val clutch = if (localControls) readFloatLE(payload, stateStart + CLUTCH, stateEnd) else null
            val direction = if (localControls) readUInt32LE(payload, stateStart + DIRECTION, stateEnd) else null
            val fuel = if (localControls) readFloatLE(payload, stateStart + FUEL, stateEnd) else null
            val throttle = if (localControls) readFloatLE(payload, stateStart + THROTTLE, stateEnd) else null
            val handbrake = if (localControls) readFloatLE(payload, stateStart + HANDBRAKE, stateEnd) else null
            val steering = if (localControls) readFloatLE(payload, stateStart + STEERING, stateEnd) else null
            val engineRunning = if (localControls) payload[stateStart + ENGINE_RUNNING].toInt() != 0 else null
            val changingGear = if (localControls) payload[stateStart + CHANGING_GEAR].toInt() != 0 else null
            val rpmValid = rpm != null && rpm.isFinite() && rpm in 0f..MAX_WIRE_RPM
            val controlsValid = localControls && gear != null && gear in 0..6 &&
                clock != null && clock.isFinite() && clock >= 0f &&
                brake != null && brake in 0f..1f && clutch != null && clutch in 0f..1f &&
                direction != null && direction in -1..1 &&
                fuel != null && fuel in 0f..1f &&
                throttle != null && throttle in 0f..1f &&
                handbrake != null && handbrake in 0f..1f && steering != null && steering in -1f..1f
            
            
            
            val playerId = payload[stateStart + PLAYER_ID].toInt() and 0xFF
            val gameClock = if (controlsValid) clock else null
            val brakeValue = if (controlsValid) brake else null
            val clutchValue = if (controlsValid) clutch else null
            val directionValue = if (controlsValid) direction else null
            val fuelValue = if (controlsValid) fuel else null
            val throttleValue = if (controlsValid) throttle else null
            val handbrakeValue = if (controlsValid) handbrake else null
            val steeringValue = if (controlsValid) steering else null
            val engineRunningValue = if (controlsValid) engineRunning else null
            val changingGearValue = if (controlsValid) changingGear else null
            val senderTimeValue = if (localOutbound) senderTime else 0L
            val senderSessionValue = if (localOutbound) senderSession else 0L
            if (onPrimitiveTelemetry != null) {
                onPrimitiveTelemetry.onTelemetry(
                    now, playerId, x, y, z, rotX, rotY, rotZ, rotW,
                    velocityX, velocityY, velocityZ,
                    angularVelocityX, angularVelocityY, angularVelocityZ,
                    gear ?: 0, rpm?.takeIf { rpmValid }?.toInt() ?: 0, rpmValid,
                    clock ?: 0f, brake ?: 0f, clutch ?: 0f,
                    direction ?: 0, fuel ?: 0f, throttle ?: 0f, handbrake ?: 0f,
                    steering ?: 0f, engineRunning ?: false, changingGear ?: false,
                    controlsValid, localOutbound,
                    senderTimeValue, senderSessionValue,
                    boostModeActive,
                    boostGearRewriteApplied,
                    originalGear,
                )
            } else {
                onTelemetry(Telemetry(
                    t = now, playerId = playerId, isLocalPlayer = localOutbound,
                    senderTimeMs = senderTimeValue, senderSessionId = senderSessionValue,
                    x = x, y = y, z = z, rotX = rotX, rotY = rotY, rotZ = rotZ, rotW = rotW,
                    velocityX = velocityX, velocityY = velocityY, velocityZ = velocityZ,
                    angularVelocityX = angularVelocityX, angularVelocityY = angularVelocityY,
                    angularVelocityZ = angularVelocityZ, gear = gear,
                    rpm = rpm?.takeIf { rpmValid }?.toInt(),
                    gameClock = gameClock, brake = brakeValue, clutch = clutchValue,
                    direction = directionValue, fuel = fuelValue, throttle = throttleValue,
                    handbrake = handbrakeValue, steering = steeringValue,
                    engineRunning = engineRunningValue, changingGear = changingGearValue,
                    rawHex = if (INCLUDE_RAW_HEX) payload.toHex(commandStart, commandEnd) else null,
                    boostModeActive = boostModeActive,
                    boostGearRewriteApplied = boostGearRewriteApplied,
                    originalGear = originalGear,
                ))
            }
        }
    }

    fun tryParse(
        payload: ByteArray,
        dstPort: Int,
        srcPort: Int,
        localOutbound: Boolean = false,
        isMadcarFlow: Boolean = false,
    ): List<Telemetry> {
        val results = ArrayList<Telemetry>(4)
        forEachTelemetry(
            payload = payload,
            dstPort = dstPort,
            srcPort = srcPort,
            localOutbound = localOutbound,
            isMadcarFlow = isMadcarFlow,
            onTelemetry = results::add,
        )
        return results
    }

    private fun ByteArray.toHex(start: Int, endExclusive: Int): String {
        val digits = "0123456789abcdef"
        return buildString((endExclusive - start) * 2) {
            for (index in start until endExclusive) {
                val value = this@toHex[index].toInt() and 0xFF
                append(digits[value ushr 4])
                append(digits[value and 0x0F])
            }
        }
    }
}
