package com.olzhasstik.madplus.account

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AccountPreferencesTest {
    @Test
    fun driverDefaultsAreApplied() {
        val defaults = AccountPreferenceDefaults.forRole(AccountRole.DRIVER)
        assertEquals("85", defaults[AccountPreferenceKeys.HUD_OPACITY])
        assertEquals("medium", defaults[AccountPreferenceKeys.SC_HUD_SIZE])
        assertEquals("relative", defaults[AccountPreferenceKeys.DELTA_TIME_FORMAT])
    }

    @Test
    fun fiaDefaultsAreApplied() {
        val defaults = AccountPreferenceDefaults.forRole(AccountRole.FIA)
        assertEquals("60ms", defaults[AccountPreferenceKeys.TELEMETRY_REFRESH_RATE])
        assertEquals("100ms", defaults[AccountPreferenceKeys.LEADERBOARD_UPDATE_RATE])
        assertEquals("position", defaults[AccountPreferenceKeys.SORT_BY])
    }

    @Test
    fun validatesKnownPreferenceValues() {
        AccountPreferenceValidation.validate(AccountPreferenceKeys.HUD_OPACITY, "0")
        AccountPreferenceValidation.validate(AccountPreferenceKeys.HUD_OPACITY, "100")
        AccountPreferenceValidation.validate(AccountPreferenceKeys.LEADERBOARD_POSITION, "bottomRight")
        assertFailsWith<IllegalArgumentException> {
            AccountPreferenceValidation.validate(AccountPreferenceKeys.HUD_OPACITY, "101")
        }
        assertFailsWith<IllegalArgumentException> {
            AccountPreferenceValidation.validate(AccountPreferenceKeys.DELTA_TIME_FORMAT, "clock")
        }
    }
}
