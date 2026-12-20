package com.dictatoreg.teleconnect.telegram

import android.content.Context
import com.dictatoreg.teleconnect.player.stream.MediaByteSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Indexes only bot-approved Telegram channel messages.
 * It verifies message metadata and a small byte range through TDLib; it never
 * downloads a complete video or creates a second local media library.
 */
class ApprovedMediaIndexCoordinator(
    context: Context,
    private val session: TelegramOwnerSession,
    private val queueClient: ApprovedTelegramQueueClient = ApprovedTelegramQueueClient()
) {
    data class IndexedMedia(
        val requestId: String,
        val mediaAssetId: String,
        val quality: String,
        val fileSizeBytes: Long,
        val mimeType: String?
    )

    suspend fun indexApproved(
        workerBaseUrl: String,
        ownerBearerToken: String,
        onProgress: (String, Int, Int) -> Unit = { _, _, _ -> }
    ): List<IndexedMedia> = withContext(Dispatchers.IO) {
        check(session.status.state == TelegramOwnerSession.AuthState.READY) {
            "Connect the owner's Telegram account before indexing approved media"
        }
        val approved = queueClient.fetch(workerBaseUrl, ownerBearerToken)
        val indexed = mutableListOf<IndexedMedia>()
        approved.forEachIndexed { index, asset ->
            val remote = session.resolveApprovedMessage(asset.chatId, asset.messageId)
            val source: MediaByteSource = session.openApprovedMediaByteSource(remote)
            val actualSize = try {
                source.size().also { size ->
                    check(size > 0L) { "Telegram returned an empty media file" }
                    if (asset.expectedSizeBytes > 0L) {
                        check(asset.expectedSizeBytes == size) {
                            "Telegram file size mismatch for approved asset " + asset.mediaAssetId
                        }
                    }
                    val probeLength = minOf(64L * 1024L, size).toInt()
                    val probe = source.read(0L, probeLength)
                    check(probe.size == probeLength) {
                        "Telegram byte-range verification failed for " + asset.mediaAssetId
                    }
                }
            } finally {
                source.close()
            }

            val fileName = remote.fileName ?: asset.fileName
            val mimeType = remote.mimeType ?: asset.mimeType
            queueClient.markIndexed(
                workerBaseUrl,
                ownerBearerToken,
                asset.mediaAssetId,
                actualSize,
                fileName,
                mimeType
            )
            indexed += IndexedMedia(
                requestId = asset.requestId,
                mediaAssetId = asset.mediaAssetId,
                quality = asset.quality,
                fileSizeBytes = actualSize,
                mimeType = mimeType
            )
            onProgress(asset.mediaAssetId, index + 1, approved.size)
        }
        indexed
    }
}
