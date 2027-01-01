package com.dictatoreg.teleconnect.catalog

import org.junit.Assert.assertEquals
import org.junit.Test

class MangaPageOrderingTest {
    private data class Page(val messageId: Long, val storedPageNumber: Int)

    @Test
    fun ordersPagesByTheirOriginalTelegramChannelSequence() {
        val input = listOf(
            Page(messageId = 63L, storedPageNumber = 1),
            Page(messageId = 61L, storedPageNumber = 3),
            Page(messageId = 62L, storedPageNumber = 2)
        )
        val ordered = MangaPageOrdering.sortByTelegramMessageId(input) { it.messageId }
        assertEquals(listOf(61L, 62L, 63L), ordered.map { it.messageId })
    }
}
