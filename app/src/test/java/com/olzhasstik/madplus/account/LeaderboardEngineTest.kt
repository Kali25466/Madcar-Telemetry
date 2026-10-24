package com.olzhasstik.madplus.account

import kotlin.test.Test
import kotlin.test.assertEquals

class LeaderboardEngineTest {
    @Test
    fun sortsByLapThenProgressThenNumber() {
        val rows = LeaderboardEngine.calculate(
            listOf(
                DriverTelemetryFrame("b", 44, "B", 4, .50f, 200f, null, 2),
                DriverTelemetryFrame("a", 23, "A", 5, .10f, 200f, null, 1),
                DriverTelemetryFrame("c", 7, "C", 5, .10f, 200f, null, 3),
            )
        )
        assertEquals(listOf(7, 23, 44), rows.map { it.driverNumber })
        assertEquals(listOf(1, 2, 3), rows.map { it.position })
    }
}
