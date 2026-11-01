package com.olzhasstik.madplus.hub.data

import android.content.Context
import android.content.SharedPreferences
import com.olzhasstik.madplus.MadPlusVpnService
import com.olzhasstik.madplus.hub.i18n.AppLanguage
import com.olzhasstik.madplus.radar.ProximityArrowsView
import com.olzhasstik.madplus.radar.RadarAlerts






object MadPlusPrefs {

    fun of(context: Context): SharedPreferences =
        context.getSharedPreferences(MadPlusVpnService.PREFS_NAME, Context.MODE_PRIVATE)

    

    fun language(context: Context): AppLanguage =
        AppLanguage.fromCode(of(context).getString(MadPlusVpnService.PREF_LANGUAGE, null))

    fun setLanguage(context: Context, language: AppLanguage) {
        of(context).edit().putString(MadPlusVpnService.PREF_LANGUAGE, language.code).apply()
    }

    

    fun hudId(context: Context): String =
        MadPlusVpnService.effectiveHudId(
            of(context).getString(MadPlusVpnService.PREF_HUD_ID, MadPlusVpnService.HUD_CMRT),
        )

    fun setHudId(context: Context, id: String) {
        of(context).edit().putString(MadPlusVpnService.PREF_HUD_ID, id).apply()
    }

    fun hudEnabled(context: Context): Boolean =
        of(context).getBoolean(MadPlusVpnService.PREF_HUD_ENABLED, true)

    fun setHudEnabled(context: Context, enabled: Boolean) {
        of(context).edit().putBoolean(MadPlusVpnService.PREF_HUD_ENABLED, enabled).apply()
    }

    fun radarEnabled(context: Context): Boolean =
        of(context).getBoolean(MadPlusVpnService.PREF_RADAR_ENABLED, true)

    fun radarOnlyNearby(context: Context): Boolean =
        of(context).getBoolean(MadPlusVpnService.PREF_RADAR_ONLY_NEARBY, false)

    fun radarNearbyRange(context: Context): Float {
        val value = of(context).getFloat(
            MadPlusVpnService.PREF_RADAR_NEARBY_RANGE,
            RadarAlerts.DEFAULT_NEARBY_RANGE_METERS,
        )
        return (if (value.isFinite()) value else RadarAlerts.DEFAULT_NEARBY_RANGE_METERS)
            .coerceIn(RadarAlerts.MIN_NEARBY_RANGE_METERS, RadarAlerts.MAX_NEARBY_RANGE_METERS)
    }

    fun setRadarNearbyRange(context: Context, value: Float) {
        val range = (if (value.isFinite()) value else RadarAlerts.DEFAULT_NEARBY_RANGE_METERS)
            .coerceIn(RadarAlerts.MIN_NEARBY_RANGE_METERS, RadarAlerts.MAX_NEARBY_RANGE_METERS)
        of(context).edit().putFloat(MadPlusVpnService.PREF_RADAR_NEARBY_RANGE, range).apply()
    }

    fun setRadarOnlyNearby(context: Context, enabled: Boolean) {
        of(context).edit().putBoolean(MadPlusVpnService.PREF_RADAR_ONLY_NEARBY, enabled).apply()
    }

    fun setRadarEnabled(context: Context, enabled: Boolean) {
        of(context).edit().putBoolean(MadPlusVpnService.PREF_RADAR_ENABLED, enabled).apply()
    }

    fun radarScale(context: Context): Float =
        of(context).getFloat(MadPlusVpnService.PREF_RADAR_SCALE, 1f).coerceIn(0.45f, 2f)

    fun setRadarScale(context: Context, value: Float) {
        of(context).edit().putFloat(MadPlusVpnService.PREF_RADAR_SCALE, value.coerceIn(0.45f, 2f)).apply()
    }

    fun radarOpacity(context: Context): Float =
        of(context).getFloat(MadPlusVpnService.PREF_RADAR_OPACITY, 0.85f).coerceIn(0f, 1f)

    fun setRadarOpacity(context: Context, value: Float) {
        of(context).edit().putFloat(MadPlusVpnService.PREF_RADAR_OPACITY, value.coerceIn(0f, 1f)).apply()
    }

    fun isRadarPlaced(context: Context): Boolean =
        of(context).getFloat(MadPlusVpnService.PREF_RADAR_X, -1f) >= 0f

    fun resetRadarLayout(context: Context) {
        of(context).edit()
            .remove(MadPlusVpnService.PREF_RADAR_X)
            .remove(MadPlusVpnService.PREF_RADAR_Y)
            .remove(MadPlusVpnService.PREF_RADAR_SCALE)
            .remove(MadPlusVpnService.PREF_RADAR_OPACITY)
            .apply()
    }

    fun proximityEnabled(context: Context): Boolean =
        of(context).getBoolean(MadPlusVpnService.PREF_PROXIMITY_ENABLED, false)

    fun proximityRedDistance(context: Context): Float {
        val value = of(context).getFloat(
            MadPlusVpnService.PREF_PROXIMITY_RED_DISTANCE,
            ProximityArrowsView.DEFAULT_RED_DISTANCE_METERS,
        )
        return (if (value.isFinite()) value else ProximityArrowsView.DEFAULT_RED_DISTANCE_METERS)
            .coerceIn(
                ProximityArrowsView.MIN_RED_DISTANCE_METERS,
                ProximityArrowsView.MAX_RED_DISTANCE_METERS,
            )
    }

    fun setProximityRedDistance(context: Context, value: Float) {
        val distance = (if (value.isFinite()) value else ProximityArrowsView.DEFAULT_RED_DISTANCE_METERS)
            .coerceIn(
                ProximityArrowsView.MIN_RED_DISTANCE_METERS,
                ProximityArrowsView.MAX_RED_DISTANCE_METERS,
            )
        of(context).edit().putFloat(MadPlusVpnService.PREF_PROXIMITY_RED_DISTANCE, distance).apply()
    }

    fun setProximityEnabled(context: Context, enabled: Boolean) {
        of(context).edit().putBoolean(MadPlusVpnService.PREF_PROXIMITY_ENABLED, enabled).apply()
    }

    fun proximityScale(context: Context): Float =
        of(context).getFloat(MadPlusVpnService.PREF_PROXIMITY_SCALE, 1f).coerceIn(0.45f, 2f)

    fun setProximityScale(context: Context, value: Float) {
        of(context).edit().putFloat(MadPlusVpnService.PREF_PROXIMITY_SCALE, value.coerceIn(0.45f, 2f)).apply()
    }

    fun proximityOpacity(context: Context): Float =
        of(context).getFloat(MadPlusVpnService.PREF_PROXIMITY_OPACITY, 1f).coerceIn(0f, 1f)

    fun setProximityOpacity(context: Context, value: Float) {
        of(context).edit().putFloat(MadPlusVpnService.PREF_PROXIMITY_OPACITY, value.coerceIn(0f, 1f)).apply()
    }

    fun isProximityPlaced(context: Context): Boolean =
        of(context).getFloat(MadPlusVpnService.PREF_PROXIMITY_X, -1f) >= 0f

    fun resetProximityLayout(context: Context) {
        of(context).edit()
            .remove(MadPlusVpnService.PREF_PROXIMITY_X)
            .remove(MadPlusVpnService.PREF_PROXIMITY_Y)
            .remove(MadPlusVpnService.PREF_PROXIMITY_SCALE)
            .remove(MadPlusVpnService.PREF_PROXIMITY_OPACITY)
            .apply()
    }

    fun lapTimerEnabled(context: Context): Boolean =
        of(context).getBoolean(MadPlusVpnService.PREF_LAP_TIMER_ENABLED, true)

    fun setLapTimerEnabled(context: Context, enabled: Boolean) {
        of(context).edit().putBoolean(MadPlusVpnService.PREF_LAP_TIMER_ENABLED, enabled).apply()
    }

    fun deltaEnabled(context: Context): Boolean =
        of(context).getBoolean(MadPlusVpnService.PREF_DELTA_ENABLED, false)

    fun setDeltaEnabled(context: Context, enabled: Boolean) {
        of(context).edit().putBoolean(MadPlusVpnService.PREF_DELTA_ENABLED, enabled).apply()
    }

    fun pedalTraceEnabled(context: Context): Boolean =
        of(context).getBoolean(MadPlusVpnService.PREF_PEDAL_TRACE_ENABLED, false)

    fun setPedalTraceEnabled(context: Context, enabled: Boolean) {
        of(context).edit().putBoolean(MadPlusVpnService.PREF_PEDAL_TRACE_ENABLED, enabled).apply()
    }

    fun pedalTraceScale(context: Context): Float =
        of(context).getFloat(MadPlusVpnService.PREF_PEDAL_TRACE_SCALE, 1f).coerceIn(0.45f, 2f)

    fun setPedalTraceScale(context: Context, value: Float) {
        of(context).edit().putFloat(MadPlusVpnService.PREF_PEDAL_TRACE_SCALE, value.coerceIn(0.45f, 2f)).apply()
    }

    fun pedalTraceOpacity(context: Context): Float =
        of(context).getFloat(MadPlusVpnService.PREF_PEDAL_TRACE_OPACITY, 0.9f).coerceIn(0f, 1f)

    fun setPedalTraceOpacity(context: Context, value: Float) {
        of(context).edit().putFloat(MadPlusVpnService.PREF_PEDAL_TRACE_OPACITY, value.coerceIn(0f, 1f)).apply()
    }

    fun isPedalTracePlaced(context: Context): Boolean =
        of(context).getFloat(MadPlusVpnService.PREF_PEDAL_TRACE_X, -1f) >= 0f

    fun resetPedalTraceLayout(context: Context) {
        of(context).edit()
            .remove(MadPlusVpnService.PREF_PEDAL_TRACE_X)
            .remove(MadPlusVpnService.PREF_PEDAL_TRACE_Y)
            .remove(MadPlusVpnService.PREF_PEDAL_TRACE_SCALE)
            .remove(MadPlusVpnService.PREF_PEDAL_TRACE_OPACITY)
            .apply()
    }

    fun hazardEnabled(context: Context): Boolean =
        of(context).getBoolean(MadPlusVpnService.PREF_HAZARD_ENABLED, true)

    fun leaderboardEnabled(context: Context): Boolean =
        of(context).getBoolean(MadPlusVpnService.PREF_LEADERBOARD_ENABLED, false)

    fun setLeaderboardEnabled(context: Context, enabled: Boolean) {
        of(context).edit().putBoolean(MadPlusVpnService.PREF_LEADERBOARD_ENABLED, enabled).apply()
    }

    fun leaderboardScale(context: Context): Float =
        of(context).getFloat(MadPlusVpnService.PREF_LEADERBOARD_SCALE, 1f).coerceIn(0.45f, 2f)

    fun setLeaderboardScale(context: Context, value: Float) {
        of(context).edit().putFloat(MadPlusVpnService.PREF_LEADERBOARD_SCALE, value.coerceIn(0.45f, 2f)).apply()
    }

    fun leaderboardOpacity(context: Context): Float =
        of(context).getFloat(MadPlusVpnService.PREF_LEADERBOARD_OPACITY, 0.85f).coerceIn(0f, 1f)

    fun setLeaderboardOpacity(context: Context, value: Float) {
        of(context).edit().putFloat(MadPlusVpnService.PREF_LEADERBOARD_OPACITY, value.coerceIn(0f, 1f)).apply()
    }

    fun isLeaderboardPlaced(context: Context): Boolean =
        of(context).getFloat(MadPlusVpnService.PREF_LEADERBOARD_X, -1f) >= 0f

    fun resetLeaderboardLayout(context: Context) {
        of(context).edit()
            .remove(MadPlusVpnService.PREF_LEADERBOARD_X)
            .remove(MadPlusVpnService.PREF_LEADERBOARD_Y)
            .remove(MadPlusVpnService.PREF_LEADERBOARD_SCALE)
            .remove(MadPlusVpnService.PREF_LEADERBOARD_OPACITY)
            .apply()
    }

    fun setHazardEnabled(context: Context, enabled: Boolean) {
        of(context).edit().putBoolean(MadPlusVpnService.PREF_HAZARD_ENABLED, enabled).apply()
    }

    fun hazardScale(context: Context): Float =
        of(context).getFloat(MadPlusVpnService.PREF_HAZARD_SCALE, 1f).coerceIn(0.45f, 2f)

    fun setHazardScale(context: Context, value: Float) {
        of(context).edit()
            .putFloat(MadPlusVpnService.PREF_HAZARD_SCALE, value.coerceIn(0.45f, 2f))
            .apply()
    }

    fun hazardOpacity(context: Context): Float =
        of(context).getFloat(MadPlusVpnService.PREF_HAZARD_OPACITY, 0.85f).coerceIn(0f, 1f)

    fun setHazardOpacity(context: Context, value: Float) {
        of(context).edit()
            .putFloat(MadPlusVpnService.PREF_HAZARD_OPACITY, value.coerceIn(0f, 1f))
            .apply()
    }

    fun isHazardPlaced(context: Context): Boolean =
        of(context).getFloat(MadPlusVpnService.PREF_HAZARD_X, -1f) >= 0f

    fun resetHazardLayout(context: Context) {
        of(context).edit()
            .remove(MadPlusVpnService.PREF_HAZARD_X)
            .remove(MadPlusVpnService.PREF_HAZARD_Y)
            .putFloat(MadPlusVpnService.PREF_HAZARD_SCALE, 1f)
            .putFloat(MadPlusVpnService.PREF_HAZARD_OPACITY, 0.85f)
            .apply()
    }

    fun startLightsEnabled(context: Context): Boolean =
        of(context).getBoolean(MadPlusVpnService.PREF_START_LIGHTS_ENABLED, true)

    fun setStartLightsEnabled(context: Context, enabled: Boolean) {
        of(context).edit().putBoolean(MadPlusVpnService.PREF_START_LIGHTS_ENABLED, enabled).apply()
    }

    fun startLightsScale(context: Context): Float =
        of(context).getFloat(MadPlusVpnService.PREF_START_LIGHTS_SCALE, 1f).coerceIn(0.45f, 2f)

    fun setStartLightsScale(context: Context, value: Float) {
        of(context).edit()
            .putFloat(MadPlusVpnService.PREF_START_LIGHTS_SCALE, value.coerceIn(0.45f, 2f))
            .apply()
    }

    fun startLightsOpacity(context: Context): Float =
        of(context).getFloat(MadPlusVpnService.PREF_START_LIGHTS_OPACITY, 0.85f).coerceIn(0f, 1f)

    fun setStartLightsOpacity(context: Context, value: Float) {
        of(context).edit()
            .putFloat(MadPlusVpnService.PREF_START_LIGHTS_OPACITY, value.coerceIn(0f, 1f))
            .apply()
    }

    fun isStartLightsPlaced(context: Context): Boolean =
        of(context).getFloat(MadPlusVpnService.PREF_START_LIGHTS_X, -1f) >= 0f

    fun resetStartLightsLayout(context: Context) {
        of(context).edit()
            .remove(MadPlusVpnService.PREF_START_LIGHTS_X)
            .remove(MadPlusVpnService.PREF_START_LIGHTS_Y)
            .putFloat(MadPlusVpnService.PREF_START_LIGHTS_SCALE, 1f)
            .putFloat(MadPlusVpnService.PREF_START_LIGHTS_OPACITY, 0.85f)
            .apply()
    }

    fun lapTimerScale(context: Context): Float =
        of(context).getFloat(MadPlusVpnService.PREF_LAP_TIMER_SCALE, 1f).coerceIn(0.45f, 2f)

    fun setLapTimerScale(context: Context, value: Float) {
        of(context).edit().putFloat(MadPlusVpnService.PREF_LAP_TIMER_SCALE, value.coerceIn(0.45f, 2f)).apply()
    }

    fun lapTimerOpacity(context: Context): Float =
        of(context).getFloat(MadPlusVpnService.PREF_LAP_TIMER_OPACITY, 0.85f).coerceIn(0f, 1f)

    fun setLapTimerOpacity(context: Context, value: Float) {
        of(context).edit().putFloat(MadPlusVpnService.PREF_LAP_TIMER_OPACITY, value.coerceIn(0f, 1f)).apply()
    }

    fun isLapTimerPlaced(context: Context): Boolean =
        of(context).getFloat(MadPlusVpnService.PREF_LAP_TIMER_X, -1f) >= 0f

    fun resetLapTimerLayout(context: Context) {
        of(context).edit()
            .remove(MadPlusVpnService.PREF_LAP_TIMER_X)
            .remove(MadPlusVpnService.PREF_LAP_TIMER_Y)
            .remove(MadPlusVpnService.PREF_LAP_TIMER_SCALE)
            .remove(MadPlusVpnService.PREF_LAP_TIMER_OPACITY)
            .apply()
    }

    fun deltaScale(context: Context): Float =
        of(context).getFloat(MadPlusVpnService.PREF_DELTA_SCALE, 1f).coerceIn(0.25f, 2f)

    fun setDeltaScale(context: Context, value: Float) {
        of(context).edit().putFloat(MadPlusVpnService.PREF_DELTA_SCALE, value.coerceIn(0.25f, 2f)).apply()
    }

    fun deltaOpacity(context: Context): Float =
        of(context).getFloat(MadPlusVpnService.PREF_DELTA_OPACITY, 0.85f).coerceIn(0f, 1f)

    fun setDeltaOpacity(context: Context, value: Float) {
        of(context).edit().putFloat(MadPlusVpnService.PREF_DELTA_OPACITY, value.coerceIn(0f, 1f)).apply()
    }

    fun isDeltaPlaced(context: Context): Boolean =
        of(context).getFloat(MadPlusVpnService.PREF_DELTA_X, -1f) >= 0f

    fun resetDeltaLayout(context: Context) {
        of(context).edit()
            .remove(MadPlusVpnService.PREF_DELTA_X)
            .remove(MadPlusVpnService.PREF_DELTA_Y)
            .remove(MadPlusVpnService.PREF_DELTA_SCALE)
            .remove(MadPlusVpnService.PREF_DELTA_OPACITY)
            .apply()
    }

    

    fun hudScale(context: Context): Float =
        of(context).getFloat(MadPlusVpnService.PREF_HUD_SCALE, MadPlusVpnService.HUD_SCALE_DEFAULT)
            .coerceIn(MadPlusVpnService.HUD_SCALE_MIN, MadPlusVpnService.HUD_SCALE_MAX)

    fun setHudScale(context: Context, value: Float) {
        of(context).edit()
            .putFloat(
                MadPlusVpnService.PREF_HUD_SCALE,
                value.coerceIn(MadPlusVpnService.HUD_SCALE_MIN, MadPlusVpnService.HUD_SCALE_MAX),
            )
            .apply()
    }

    fun hudOpacity(context: Context): Float =
        of(context).getFloat(MadPlusVpnService.PREF_HUD_OPACITY, MadPlusVpnService.HUD_OPACITY_DEFAULT)
            .coerceIn(0f, 1f)

    fun setHudOpacity(context: Context, value: Float) {
        of(context).edit()
            .putFloat(
                MadPlusVpnService.PREF_HUD_OPACITY,
                value.coerceIn(0f, 1f),
            )
            .apply()
    }

    
    fun hudPositionX(context: Context): Float =
        of(context).getFloat(MadPlusVpnService.PREF_HUD_X, MadPlusVpnService.HUD_POS_UNSET)

    fun hudPositionY(context: Context): Float =
        of(context).getFloat(MadPlusVpnService.PREF_HUD_Y, MadPlusVpnService.HUD_POS_UNSET)

    fun isHudPlaced(context: Context): Boolean = hudPositionX(context) >= 0f

    fun resetHudLayout(context: Context) {
        of(context).edit()
            .remove(MadPlusVpnService.PREF_HUD_X)
            .remove(MadPlusVpnService.PREF_HUD_Y)
            .putFloat(MadPlusVpnService.PREF_HUD_SCALE, MadPlusVpnService.HUD_SCALE_DEFAULT)
            .putFloat(MadPlusVpnService.PREF_HUD_OPACITY, MadPlusVpnService.HUD_OPACITY_DEFAULT)
            .apply()
    }

    fun telemetryTreeUri(context: Context): String? =
        of(context).getString(MadPlusVpnService.PREF_TELEMETRY_TREE_URI, null)

    fun setTelemetryTreeUri(context: Context, uri: String?) {
        of(context).edit().apply {
            if (uri == null) remove(MadPlusVpnService.PREF_TELEMETRY_TREE_URI)
            else putString(MadPlusVpnService.PREF_TELEMETRY_TREE_URI, uri)
        }.apply()
    }

    fun chamyDataCollectionEnabled(context: Context): Boolean =
        of(context).getBoolean(MadPlusVpnService.PREF_CHAMY_DATA_COLLECTION, false)

    fun setChamyDataCollectionEnabled(context: Context, enabled: Boolean) {
        of(context).edit().putBoolean(MadPlusVpnService.PREF_CHAMY_DATA_COLLECTION, enabled).apply()
    }

}
