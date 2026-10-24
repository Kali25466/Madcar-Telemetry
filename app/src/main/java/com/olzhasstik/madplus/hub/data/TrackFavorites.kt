package com.olzhasstik.madplus.hub.data

import android.content.Context





object TrackFavorites {
    private const val PREFS = "madplus_track_favorites"
    private const val KEY = "ids"

    fun load(context: Context): Set<String> =
        prefs(context).getStringSet(KEY, emptySet())?.toSet() ?: emptySet()

    fun save(context: Context, ids: Set<String>) {
        
        prefs(context).edit().putStringSet(KEY, HashSet(ids)).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
