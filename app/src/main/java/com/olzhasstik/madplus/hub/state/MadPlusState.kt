package com.olzhasstik.madplus.hub.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue







object MadPlusState {

    
    var sessionActive by mutableStateOf(false)

    
    var hudVisible by mutableStateOf(false)

    
    var hudEditing by mutableStateOf(false)

    var radarVisible by mutableStateOf(false)
    var radarEditing by mutableStateOf(false)
    var proximityEditing by mutableStateOf(false)
    var lapTimerVisible by mutableStateOf(false)
    var lapTimerEditing by mutableStateOf(false)
    var deltaVisible by mutableStateOf(false)
    var deltaEditing by mutableStateOf(false)
    var pedalTraceVisible by mutableStateOf(false)
    var pedalTraceEditing by mutableStateOf(false)
    var hazardVisible by mutableStateOf(false)
    var hazardEditing by mutableStateOf(false)
    var startLightsVisible by mutableStateOf(false)
    var startLightsEditing by mutableStateOf(false)
    var leaderboardVisible by mutableStateOf(false)
    var leaderboardEditing by mutableStateOf(false)

    /** Overlay penceresindeki ayar dugmesine basilinca artar; yerlesim ekrani sag karti acar. */
    var overlayTuneRequest by mutableStateOf(0)

    
    var hudPermissionMissing by mutableStateOf(false)

    
    var speedKmh by mutableStateOf(0)
    var gear by mutableStateOf("N")
    var rpm by mutableStateOf(0)
    var pingMs by mutableStateOf(-1)
    var hasTelemetry by mutableStateOf(false)
    var actorId by mutableStateOf<Int?>(null)
    var gameClock by mutableStateOf<Float?>(null)
    var positionX by mutableStateOf<Float?>(null)
    var positionY by mutableStateOf<Float?>(null)
    var positionZ by mutableStateOf<Float?>(null)
    var rotationX by mutableStateOf<Float?>(null)
    var rotationY by mutableStateOf<Float?>(null)
    var rotationZ by mutableStateOf<Float?>(null)
    var rotationW by mutableStateOf<Float?>(null)
    var velocityX by mutableStateOf<Float?>(null)
    var velocityY by mutableStateOf<Float?>(null)
    var velocityZ by mutableStateOf<Float?>(null)
    var angularVelocityX by mutableStateOf<Float?>(null)
    var angularVelocityY by mutableStateOf<Float?>(null)
    var angularVelocityZ by mutableStateOf<Float?>(null)
    var vectorSpeedKmh by mutableStateOf<Float?>(null)
    var brakeInput by mutableStateOf<Float?>(null)
    var clutchInput by mutableStateOf<Float?>(null)
    var throttleInput by mutableStateOf<Float?>(null)
    var fuel by mutableStateOf<Float?>(null)
    var handbrakeInput by mutableStateOf<Float?>(null)
    var steeringInput by mutableStateOf<Float?>(null)
    var direction by mutableStateOf<Int?>(null)
    var engineRunning by mutableStateOf<Boolean?>(null)
    var changingGear by mutableStateOf<Boolean?>(null)

    
    
    var telemetryRecording by mutableStateOf(false)

    
    var lastTelemetryExportPath by mutableStateOf<String?>(null)

    
    
    var lapTrackerTrackId by mutableStateOf<String?>(null)

    

    var lapTrackerScore by mutableStateOf<Float?>(null)

    
    var lapTrackerCheckpoints by mutableStateOf(0)

    





    var leaderboardDebug by mutableStateOf<String?>(null)

    fun resetTelemetry() {
        speedKmh = 0
        gear = "N"
        rpm = 0
        pingMs = -1
        hasTelemetry = false
        actorId = null
        gameClock = null
        positionX = null
        positionY = null
        positionZ = null
        rotationX = null
        rotationY = null
        rotationZ = null
        rotationW = null
        velocityX = null
        velocityY = null
        velocityZ = null
        angularVelocityX = null
        angularVelocityY = null
        angularVelocityZ = null
        vectorSpeedKmh = null
        brakeInput = null
        clutchInput = null
        throttleInput = null
        fuel = null
        handbrakeInput = null
        steeringInput = null
        direction = null
        engineRunning = null
        changingGear = null
        lapTrackerTrackId = null
        lapTrackerScore = null
        lapTrackerCheckpoints = 0
        leaderboardDebug = null
    }
}
