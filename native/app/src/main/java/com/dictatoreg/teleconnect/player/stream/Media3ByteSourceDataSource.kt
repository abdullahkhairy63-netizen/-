package com.dictatoreg.teleconnect.player.stream

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import kotlinx.coroutines.runBlocking
import java.io.IOException

/**
 * Media3 random-access bridge for Telegram byte sources.
 *
 * Media3 may close and reopen one DataSource instance while probing the container,
 * seeking, or reading metadata at the end of a file. Each open therefore receives
 * a fresh MediaByteSource; close only disposes the source for that one open cycle.
 */
@UnstableApi
class Media3ByteSourceDataSource(
    private val newSource: () -> MediaByteSource
) : BaseDataSource(true) {
    private var source: MediaByteSource? = null
    private var uri: Uri? = null
    private var position = 0L
    private var remaining = C.LENGTH_UNSET.toLong()
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        uri = dataSpec.uri
        position = dataSpec.position

        // A new Telegram byte source is required for every Media3 open/reopen.
        val activeSource = newSource()
        source = activeSource
        try {
            val total = runSource("size") { activeSource.size() }
            if (position > total) throw IOException("Requested position is beyond end of media")
            remaining = if (dataSpec.length == C.LENGTH_UNSET.toLong()) {
                total - position
            } else {
                minOf(dataSpec.length, total - position)
            }
            opened = true
            transferStarted(dataSpec)
            return remaining
        } catch (error: Exception) {
            runCatching { activeSource.close() }
            source = null
            uri = null
            throw error
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val activeSource = source ?: throw IOException("Media byte source is not open")
        val requested = minOf(length.toLong(), remaining).toInt()
        val bytes = runSource("read") { activeSource.read(position, requested) }
        if (bytes.isEmpty()) throw IOException("Telegram byte source ended before the declared media length")
        if (bytes.size > requested) throw IOException("Byte source returned more data than requested")
        bytes.copyInto(buffer, offset)
        position += bytes.size
        remaining -= bytes.size
        bytesTransferred(bytes.size)
        return bytes.size
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        val activeSource = source
        source = null
        if (opened) {
            opened = false
            runCatching { activeSource?.close() }
            transferEnded()
        } else {
            runCatching { activeSource?.close() }
        }
        uri = null
    }

    private fun <T> runSource(stage: String, block: suspend () -> T): T = try {
        runBlocking { block() }
    } catch (error: Exception) {
        throw IOException("Media byte source $stage failed", error)
    }
}
