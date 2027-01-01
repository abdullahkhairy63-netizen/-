package com.dictatoreg.teleconnect.player.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HttpByteRangeParserTest {
    @Test
    fun parsesClosedAndOpenEndedRanges() {
        assertEquals(10L..19L, HttpByteRangeParser.parse("bytes=10-19", 100L))
        assertEquals(10L..99L, HttpByteRangeParser.parse("bytes=10-", 100L))
    }

    @Test
    fun parsesSuffixRangesAndClampsToResourceSize() {
        assertEquals(90L..99L, HttpByteRangeParser.parse("bytes=-10", 100L))
        assertEquals(0L..99L, HttpByteRangeParser.parse("bytes=-500", 100L))
        assertEquals(90L..99L, HttpByteRangeParser.parse("bytes=90-500", 100L))
    }

    @Test
    fun rejectsUnsatisfiableAndMalformedRanges() {
        assertNull(HttpByteRangeParser.parse("bytes=100-", 100L))
        assertNull(HttpByteRangeParser.parse("bytes=20-10", 100L))
        assertNull(HttpByteRangeParser.parse("items=1-2", 100L))
        assertNull(HttpByteRangeParser.parse("bytes=-0", 100L))
        assertNull(HttpByteRangeParser.parse("bytes=1-2,4-5", 100L))
        assertNull(HttpByteRangeParser.parse("bytes=0-1", 0L))
    }
}
