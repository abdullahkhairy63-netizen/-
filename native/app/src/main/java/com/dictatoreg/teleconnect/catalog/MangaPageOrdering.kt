package com.dictatoreg.teleconnect.catalog

/** Telegram channel message IDs preserve the actual upload order of manga pages. */
internal object MangaPageOrdering {
    fun <T> sortByTelegramMessageId(pages: List<T>, messageId: (T) -> Long): List<T> =
        pages.sortedBy(messageId)
}
