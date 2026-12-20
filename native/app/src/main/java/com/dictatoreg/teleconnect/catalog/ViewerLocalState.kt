package com.dictatoreg.teleconnect.catalog

import android.content.Context
import org.json.JSONArray

/** Device-local viewing history and playback progress. No viewer identity leaves the device. */
object ViewerLocalState {
    private const val PREFS = "conan_user_data"
    private const val HISTORY = "watch_history"
    private const val MAX_HISTORY_ITEMS = 100

    @Synchronized
    fun markWatched(context: Context, catalogItemId: String) {
        if (catalogItemId.isBlank()) return
        val preferences = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ordered = readHistory(preferences).toMutableList()
        ordered.remove(catalogItemId)
        ordered.add(0, catalogItemId)
        val bounded = ordered.take(MAX_HISTORY_ITEMS)
        preferences.edit()
            .putString(HISTORY, JSONArray(bounded).toString())
            .apply()
    }

    fun history(context: Context): List<String> {
        val preferences = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return readHistory(preferences)
    }

    fun clearHistory(context: Context) {
        val preferences = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        preferences.edit().remove(HISTORY).apply()
    }

    fun saveProgress(context: Context, catalogItemId: String, positionMs: Long, durationMs: Long) {
        if (catalogItemId.isBlank() || durationMs <= 0L) return
        val safePosition = positionMs.coerceIn(0L, durationMs)
        val completed = safePosition >= durationMs * 0.9f
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong("watch_progress_$catalogItemId", safePosition)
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

    private fun readHistory(preferences: android.content.SharedPreferences): List<String> {
        val raw = runCatching { preferences.getString(HISTORY, null) }.getOrNull()
        if (!raw.isNullOrBlank()) {
            return runCatching {
                val array = JSONArray(raw)
                buildList {
                    for (index in 0 until array.length()) {
                        val id = array.optString(index).takeIf { it.isNotBlank() } ?: continue
                        if (id !in this) add(id)
                    }
                }.take(MAX_HISTORY_ITEMS)
            }.getOrDefault(emptyList())
        }
        // Migrate the previous SharedPreferences StringSet representation.
        val legacy = runCatching { preferences.getStringSet(HISTORY, emptySet()) }.getOrNull().orEmpty()
        return legacy.take(MAX_HISTORY_ITEMS).toList()
    }
}
