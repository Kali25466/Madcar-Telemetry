package com.olzhasstik.madplus.account

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DriverNumberSystemTest {
    @Test
    fun validatesF1RangeAndFormatsBadge() {
        DriverNumberSystem.validate(1)
        DriverNumberSystem.validate(99)
        assertEquals("#23", DriverNumberSystem.badge(23))
    }

    @Test
    fun rejectsNumbersOutsideRange() {
        assertFailsWith<IllegalArgumentException> { DriverNumberSystem.validate(0) }
        assertFailsWith<IllegalArgumentException> { DriverNumberSystem.validate(100) }
    }

    @Test
    fun sortsByPositionThenNumberAndFormatsLeaderboard() {
        val entries = listOf(
            LeaderboardDriver(2, 44, "B", 83_456, 234),
            LeaderboardDriver(1, 23, "A", 83_456, 0),
            LeaderboardDriver(2, 7, "C", 84_000, 544),
        )
        assertEquals(listOf(23, 7, 44), DriverNumberSystem.sortLeaderboard(entries).map { it.driverNumber })
        assertEquals("#23 | A | 1:23.456 | +0.000", DriverNumberSystem.format(entries[1]))
    }
}
