package com.dictatoreg.teleconnect.player.stream

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BufferedMediaByteSourceTest {
    private class TrackingSource(private val bytes: ByteArray) : MediaByteSource {
        val requests = mutableListOf<Pair<Long, Int>>()
        override suspend fun size(): Long = bytes.size.toLong()
        override suspend fun read(position: Long, count: Int): ByteArray {
            requests += position to count
            val start = position.toInt()
            val end = minOf(bytes.size, start + count)
            return if (start >= end) ByteArray(0) else bytes.copyOfRange(start, end)
        }
        override fun close() = Unit
    }

    @Test
    fun readsAheadOneMegabyteAndReusesTheWindow() = runBlocking {
        val source = TrackingSource(ByteArray(2 * 1024 * 1024))
        val buffered = BufferedMediaByteSource(source)
        try {
            assertEquals(32 * 1024, buffered.read(0L, 32 * 1024).size)
            assertEquals(1, source.requests.size)
            assertEquals(1024 * 1024, source.requests.single().second)

            assertEquals(32 * 1024, buffered.read(32L * 1024, 32 * 1024).size)
            assertEquals(1, source.requests.size)

            assertEquals(32 * 1024, buffered.read(1024L * 1024, 32 * 1024).size)
            assertEquals(2, source.requests.size)
        } finally {
            buffered.close()
        }
    }

    @Test
    fun capsLargeRequestsToTheBoundedWindow() = runBlocking {
        val source = TrackingSource(ByteArray(2 * 1024 * 1024))
        val buffered = BufferedMediaByteSource(source)
        try {
            val result = buffered.read(0L, 2 * 1024 * 1024)
            assertEquals(1024 * 1024, result.size)
            assertEquals(1024 * 1024, source.requests.single().second)
            assertTrue(result.all { it == 0.toByte() })
        } finally {
            buffered.close()
        }
    }
}
