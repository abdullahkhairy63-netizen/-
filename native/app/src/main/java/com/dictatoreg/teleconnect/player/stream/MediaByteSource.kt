package com.dictatoreg.teleconnect.player.stream

/**
 * Random-access media source used by the player transport.
 *
 * Adapted from the MediaByteSource contract in Mahmud0808/TeleDrive (Apache-2.0).
 * This app keeps its own interface so the Conan player is not coupled to TeleDrive UI or DI.
 */
interface MediaByteSource : AutoCloseable {
    suspend fun size(): Long
    suspend fun read(position: Long, count: Int): ByteArray
}
