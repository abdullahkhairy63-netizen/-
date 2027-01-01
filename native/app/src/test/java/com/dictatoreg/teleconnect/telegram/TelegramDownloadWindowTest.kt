package com.dictatoreg.teleconnect.telegram

import org.junit.Assert.assertEquals
import org.junit.Test

class TelegramDownloadWindowTest {
    @Test
    fun boundsProgressiveDownloadInsteadOfRequestingTheWholeRemainder() {
        assertEquals(1_048_576L, TelegramDownloadWindow.limit(0L, 80_000_000L))
        assertEquals(1_048_576L, TelegramDownloadWindow.limit(5_000_000L, 80_000_000L))
    }

    @Test
    fun clampsReadAheadAtEndOfFile() {
        assertEquals(128L, TelegramDownloadWindow.limit(999_872L, 1_000_000L))
        assertEquals(0L, TelegramDownloadWindow.limit(1_000_000L, 1_000_000L))
    }
}
