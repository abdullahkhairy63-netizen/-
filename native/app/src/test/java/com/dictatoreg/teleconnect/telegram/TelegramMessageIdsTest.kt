package com.dictatoreg.teleconnect.telegram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TelegramMessageIdsTest {
    @Test
    fun convertsBotApiChannelMessageIdsToTdlibIds() {
        assertEquals(65_011_712L, TelegramMessageIds.botApiToTdlib(62L))
        assertEquals(66_060_288L, TelegramMessageIds.botApiToTdlib(63L))
    }

    @Test
    fun rejectsNonPositiveBotApiIds() {
        assertThrows(IllegalArgumentException::class.java) {
            TelegramMessageIds.botApiToTdlib(0L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TelegramMessageIds.botApiToTdlib(-1L)
        }
    }

    @Test
    fun rejectsIdsOutsideTdlibSafeIntegerRange() {
        val tooLarge = 9_007_199_254_740_991L / TelegramMessageIds.BOT_API_TO_TDLIB_MULTIPLIER + 1L
        assertThrows(IllegalArgumentException::class.java) {
            TelegramMessageIds.botApiToTdlib(tooLarge)
        }
    }
}
