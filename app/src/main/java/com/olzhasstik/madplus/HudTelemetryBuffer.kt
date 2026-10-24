package com.olzhasstik.madplus

internal class HudTelemetryBuffer {
    private class Slot {
        var speed = 0f
        var rpm = 0
        var gear = 0
        var throttle = 0f
        var brake = 0
        var brakeInput = 0f
        var steering = 0f
        var fuel = Float.NaN
    }

    private val slot = Slot()
    @Volatile private var sequence = 0

    fun publish(
        speed: Float,
        rpm: Int,
        gear: Int,
        throttle: Float,
        brake: Int,
        steering: Float,
        brakeInput: Float = brake / 100f,
        fuel: Float? = null,
    ) {
        sequence++
        slot.speed = speed
        slot.rpm = rpm
        slot.gear = gear
        slot.throttle = throttle
        slot.brake = brake
        slot.brakeInput = brakeInput
        slot.steering = steering
        slot.fuel = fuel?.takeIf { it.isFinite() && it in 0f..1f } ?: Float.NaN
        sequence++
    }

    fun readInto(target: Target) {
        do {
            val start = sequence
            if ((start and 1) != 0) continue
            target.speed = slot.speed
            target.rpm = slot.rpm
            target.gear = slot.gear
            target.throttle = slot.throttle
            target.brake = slot.brake
            target.brakeInput = slot.brakeInput
            target.steering = slot.steering
            target.fuel = slot.fuel.takeIf { it.isFinite() }
            if (start == sequence) return
        } while (true)
    }

    class Target {
        var speed = 0f
        var rpm = 0
        var gear = 0
        var throttle = 0f
        var brake = 0
        var brakeInput = 0f
        var steering = 0f
        var fuel: Float? = null
    }
}
