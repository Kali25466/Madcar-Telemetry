package com.olzhasstik.madplus.account

enum class ScHudSize { SMALL, MEDIUM, LARGE }
enum class LeaderboardPosition { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }
enum class DeltaTimeFormat { ABSOLUTE, RELATIVE }
enum class AlertSetting { ON, OFF }
enum class ColorTheme { LIGHT, DARK, AUTO }
enum class TelemetryRefreshRate(val value: String) { MS_30("30ms"), MS_60("60ms"), MS_100("100ms") }
enum class LeaderboardUpdateRate(val value: String) { MS_100("100ms"), MS_200("200ms"), MS_500("500ms") }
enum class FiaSortBy { TIME, GAP, POSITION }

object AccountPreferenceKeys {
    const val HUD_OPACITY = "hudOpacity"
    const val SC_HUD_SIZE = "scHudSize"
    const val LEADERBOARD_POSITION = "leaderboardPosition"
    const val DELTA_TIME_FORMAT = "deltaTimeFormat"
    const val SOUND_ALERTS = "soundAlerts"
    const val VIBRATION_ALERTS = "vibrationAlerts"
    const val COLOR_THEME = "colorTheme"
    const val TELEMETRY_REFRESH_RATE = "telemetryRefreshRate"
    const val LEADERBOARD_UPDATE_RATE = "leaderboardUpdateRate"
    const val SHOW_GAP_METRIC = "showGapMetric"
    const val SORT_BY = "sortBy"
}

object AccountPreferenceDefaults {
    fun forRole(role: AccountRole): Map<String, String> {
        val driver = mapOf(
            AccountPreferenceKeys.HUD_OPACITY to "85",
            AccountPreferenceKeys.SC_HUD_SIZE to "medium",
            AccountPreferenceKeys.LEADERBOARD_POSITION to "topLeft",
            AccountPreferenceKeys.DELTA_TIME_FORMAT to "relative",
            AccountPreferenceKeys.SOUND_ALERTS to "on",
            AccountPreferenceKeys.VIBRATION_ALERTS to "on",
            AccountPreferenceKeys.COLOR_THEME to "auto",
        )
        val fia = mapOf(
            AccountPreferenceKeys.TELEMETRY_REFRESH_RATE to "60ms",
            AccountPreferenceKeys.LEADERBOARD_UPDATE_RATE to "100ms",
            AccountPreferenceKeys.SC_HUD_SIZE to "large",
            AccountPreferenceKeys.SHOW_GAP_METRIC to "true",
            AccountPreferenceKeys.SORT_BY to "position",
        )
        return when (role) {
            AccountRole.FIA -> fia
            AccountRole.DRIVER -> driver
            AccountRole.BOTH -> driver + fia
        }
    }
}

object AccountPreferenceValidation {
    fun validate(key: String, value: String) {
        when (key) {
            AccountPreferenceKeys.HUD_OPACITY -> require(value.toIntOrNull()?.let { it in 0..100 } == true) {
                "hudOpacity must be between 0 and 100"
            }
            AccountPreferenceKeys.SC_HUD_SIZE -> require(value in setOf("small", "medium", "large"))
            AccountPreferenceKeys.LEADERBOARD_POSITION ->
                require(value in setOf("topLeft", "topRight", "bottomLeft", "bottomRight"))
            AccountPreferenceKeys.DELTA_TIME_FORMAT ->
                require(value in setOf("absolute", "relative"))
            AccountPreferenceKeys.SOUND_ALERTS,
            AccountPreferenceKeys.VIBRATION_ALERTS -> require(value in setOf("on", "off"))
            AccountPreferenceKeys.COLOR_THEME -> require(value in setOf("light", "dark", "auto"))
            AccountPreferenceKeys.TELEMETRY_REFRESH_RATE ->
                require(value in TelemetryRefreshRate.entries.map { it.value })
            AccountPreferenceKeys.LEADERBOARD_UPDATE_RATE ->
                require(value in LeaderboardUpdateRate.entries.map { it.value })
            AccountPreferenceKeys.SHOW_GAP_METRIC -> require(value == "true" || value == "false")
            AccountPreferenceKeys.SORT_BY -> require(value in setOf("time", "gap", "position"))
            else -> throw IllegalArgumentException("Unknown account preference: $key")
        }
    }
}
