package com.dictatoreg.teleconnect.telegram

/** Bounded progressive read-ahead window for Telegram media streaming. */
internal object TelegramDownloadWindow {
    const val MAX_WINDOW_BYTES = 1_048_576L

    fun limit(position: Long, totalSize: Long): Long {
        require(position >= 0L) { "Download position must not be negative" }
        require(totalSize >= 0L) { "Media size must not be negative" }
        if (position >= totalSize) return 0L
        return minOf(MAX_WINDOW_BYTES, totalSize - position)
    }
}
