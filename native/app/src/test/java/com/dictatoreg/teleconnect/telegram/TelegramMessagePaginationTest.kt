package com.dictatoreg.teleconnect.telegram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramMessagePaginationTest {
    @Test
    fun followsServerCursorAndStopsAtZeroOrRepeatedCursor() {
        val pagination = TelegramMessagePagination()
        assertEquals(0L, pagination.fromMessageId)
        assertTrue(pagination.advance(1_000L))
        assertEquals(1_000L, pagination.fromMessageId)
        assertTrue(pagination.advance(850L))
        assertEquals(850L, pagination.fromMessageId)
        assertFalse(pagination.advance(850L))
        assertFalse(pagination.advance(1_000L))
        assertFalse(pagination.advance(0L))
        assertEquals(850L, pagination.fromMessageId)
    }
}
