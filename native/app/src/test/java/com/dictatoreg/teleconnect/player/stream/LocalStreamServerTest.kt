package com.dictatoreg.teleconnect.player.stream

import java.net.HttpURLConnection
import java.net.URL
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalStreamServerTest {
    private class ByteArraySource(private val bytes: ByteArray) : MediaByteSource {
        var bytesRead: Int = 0
            private set

        override suspend fun size(): Long = bytes.size.toLong()

        override suspend fun read(position: Long, count: Int): ByteArray {
            if (position >= bytes.size) return ByteArray(0)
            val start = position.toInt()
            val end = minOf(bytes.size, start + count)
            return bytes.copyOfRange(start, end).also { bytesRead += it.size }
        }

        override fun close() = Unit
    }

    @Test
    fun servesPartialContentForValidRangeAndReadsOnlyRequestedBytes() {
        val payload = ByteArray(64) { it.toByte() }
        val source = ByteArraySource(payload)
        val server = LocalStreamServer()
        try {
            val connection = URL(server.serve("test.bin", "application/octet-stream", source))
                .openConnection() as HttpURLConnection
            connection.connectTimeout = 5_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("Range", "bytes=7-15")
            assertEquals(206, connection.responseCode)
            assertEquals("bytes 7-15/64", connection.getHeaderField("Content-Range"))
            assertEquals("9", connection.getHeaderField("Content-Length"))
            assertArrayEquals(payload.copyOfRange(7, 16), connection.inputStream.use { it.readBytes() })
            connection.disconnect()
            assertEquals(9, source.bytesRead)
        } finally {
            server.close()
        }
    }

    @Test
    fun returns416ForUnsatisfiableRangeWithoutReadingTheSource() {
        val source = ByteArraySource(ByteArray(64) { it.toByte() })
        val server = LocalStreamServer()
        try {
            val connection = URL(server.serve("test.bin", "application/octet-stream", source))
                .openConnection() as HttpURLConnection
            connection.connectTimeout = 5_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("Range", "bytes=64-80")
            assertEquals(416, connection.responseCode)
            assertEquals("bytes */64", connection.getHeaderField("Content-Range"))
            val errorStream = connection.errorStream
            if (errorStream != null) {
                assertTrue(errorStream.use { it.readBytes().isEmpty() })
            }
            connection.disconnect()
            assertEquals(0, source.bytesRead)
        } finally {
            server.close()
        }
    }
}
