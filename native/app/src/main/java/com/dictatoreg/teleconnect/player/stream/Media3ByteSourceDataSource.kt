package com.dictatoreg.teleconnect.player.stream

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import kotlinx.coroutines.runBlocking
import java.io.IOException

/**
 * Media3 random-access bridge for TeleDrive-compatible byte sources.
 * The source is read on Media3's IO thread; no Telegram credentials or TDLib types
 * cross into the player layer.
 */
@UnstableApi
class Media3ByteSourceDataSource(
    private val source: MediaByteSource
) : BaseDataSource(true) {
    private var uri: Uri? = null
    private var position = 0L
    private var remaining = C.LENGTH_UNSET.toLong()
    private var opened = false

    override fun addTransferListener(transferListener: TransferListener) {
        super.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        uri = dataSpec.uri
        position = dataSpec.position
        val total = runSource("size") { source.size() }
        if (position > total) throw IOException("Requested position is beyond end of media")
        remaining = if (dataSpec.length == C.LENGTH_UNSET.toLong()) {
            total - position
        } else {
            minOf(dataSpec.length, total - position)
        }
        opened = true
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val requested = minOf(length.toLong(), remaining).toInt()
        val bytes = runSource("read") { source.read(position, requested) }
        if (bytes.isEmpty()) return C.RESULT_END_OF_INPUT
        if (bytes.size > requested) throw IOException("Byte source returned more data than requested")
        bytes.copyInto(buffer, offset)
        position += bytes.size
        remaining -= bytes.size
        bytesTransferred(bytes.size)
        return bytes.size
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        if (opened) {
            opened = false
            runCatching { source.close() }
            transferEnded()
        }
        uri = null
    }

    private fun <T> runSource(stage: String, block: suspend () -> T): T = try {
        runBlocking { block() }
    } catch (error: Exception) {
        throw IOException("Media byte source $stage failed", error)
    }
}
