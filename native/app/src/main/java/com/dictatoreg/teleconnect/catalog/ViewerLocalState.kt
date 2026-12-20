package com.dictatoreg.teleconnect.catalog

import android.content.Context

/** Device-local viewing history and playback progress. No viewer identity leaves the device. */
object ViewerLocalState {
    private const val PREFS = "conan_user_data"
    private const val HISTORY = "watch_history"

    fun markWatched(context: Context, catalogItemId: String) {
        if (catalogItemId.isBlank()) return
        val preferences = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val updated = preferences.getStringSet(HISTORY, emptySet()).orEmpty().toMutableSet()
        updated.add(catalogItemId)
        preferences.edit().putStringSet(HISTORY, updated).apply()
    }

    fun saveProgress(context: Context, catalogItemId: String, positionMs: Long, durationMs: Long) {
        if (catalogItemId.isBlank() || durationMs <= 0L) return
        val preferences = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val completed = positionMs >= durationMs * 0.9f
        preferences.edit()
            .putLong("watch_progress_$catalogItemId", positionMs.coerceAtLeast(0L))
            .putLong("watch_duration_$catalogItemId", durationMs)
            .putBoolean("watch_completed_$catalogItemId", completed)
            .apply()
    }

    fun progress(context: Context, catalogItemId: String): Pair<Long, Long>? {
        val preferences = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val duration = preferences.getLong("watch_duration_$catalogItemId", 0L)
        val position = preferences.getLong("watch_progress_$catalogItemId", 0L)
        return if (duration > 0L && position > 0L) position to duration else null
    }
}
