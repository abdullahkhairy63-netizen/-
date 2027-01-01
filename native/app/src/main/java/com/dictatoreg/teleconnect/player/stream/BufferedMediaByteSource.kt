package com.dictatoreg.teleconnect.player.stream

/**
 * Small bounded read-ahead cache based on TeleDrive's buffered byte-source approach.
 * It caches one window only, avoiding whole-file buffering on low-memory devices.
 */
class BufferedMediaByteSource(
    private val source: MediaByteSource,
    private val chunkSize: Int = DEFAULT_CHUNK_SIZE
) : MediaByteSource {
    init { require(chunkSize in 16 * 1024..MAX_READ_AHEAD_BYTES) }

    private var buffer = ByteArray(0)
    private var bufferStart = -1L

    override suspend fun size(): Long = source.size()

    override suspend fun read(position: Long, count: Int): ByteArray {
        require(position >= 0L && count >= 0)
        if (count == 0) return ByteArray(0)
        if (!holds(position)) {
            // Keep the cache window aligned with the bounded TDLib download window.
            // Returning a partial read is valid; the caller will request the next window.
            val requested = minOf(maxOf(count, chunkSize), MAX_READ_AHEAD_BYTES)
            val chunk = source.read(position, requested)
            if (chunk.isEmpty()) return chunk
            buffer = chunk
            bufferStart = position
        }
        val from = (position - bufferStart).toInt()
        val to = minOf(from + count, buffer.size)
        return if (from >= to) ByteArray(0) else buffer.copyOfRange(from, to)
    }

    private fun holds(position: Long): Boolean =
        bufferStart >= 0 && position >= bufferStart && position < bufferStart + buffer.size

    override fun close() {
        buffer.fill(0)
        buffer = ByteArray(0)
        bufferStart = -1L
        source.close()
    }

    private companion object {
        const val DEFAULT_CHUNK_SIZE = 1024 * 1024
        const val MAX_READ_AHEAD_BYTES = 1024 * 1024
    }
}
