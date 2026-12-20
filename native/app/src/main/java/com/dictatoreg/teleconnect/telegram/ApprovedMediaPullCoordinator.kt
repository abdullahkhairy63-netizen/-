package com.dictatoreg.teleconnect.telegram

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Pulls only rows delivered by the owner-only approved queue. No bot token is used here:
 * the bot authorizes; the owner's local TDLib session performs the actual media transfer.
 */
class ApprovedMediaPullCoordinator(
    context: Context,
    private val session: TelegramOwnerSession,
    private val queueClient: ApprovedTelegramQueueClient = ApprovedTelegramQueueClient()
) {
    private val outputRoot = File(context.applicationContext.filesDir, "teleconnect-library")

    data class ImportedMedia(
        val requestId: String,
        val mediaAssetId: String,
        val quality: String,
        val file: File,
        val mimeType: String?
    )

    suspend fun pullApproved(
        workerBaseUrl: String,
        ownerBearerToken: String,
        onProgress: (String, Long, Long) -> Unit = { _, _, _ -> }
    ): List<ImportedMedia> = withContext(Dispatchers.IO) {
        check(session.status.state == TelegramOwnerSession.AuthState.READY) {
            "Connect the owner's Telegram account before pulling approved media"
        }
        val approved = queueClient.fetch(workerBaseUrl, ownerBearerToken)
        val imported = mutableListOf<ImportedMedia>()
        for (asset in approved) {
            val remote = session.resolveApprovedMessage(asset.chatId, asset.messageId)
            if (asset.expectedSizeBytes > 0L && remote.sizeBytes > 0L &&
                asset.expectedSizeBytes != remote.sizeBytes) {
                error("File size mismatch for approved asset " + asset.mediaAssetId)
            }
            val downloaded = session.downloadApprovedMedia(remote) { current, total ->
                onProgress(asset.mediaAssetId, current, total)
            }
            val safeName = (asset.fileName ?: remote.fileName ?: "media.bin")
                .substringAfterLast('/').substringAfterLast('\\')
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .take(120)
                .ifBlank { "media.bin" }
            val targetDir = File(outputRoot, asset.requestId + "/" + asset.quality)
            check(targetDir.mkdirs() || targetDir.isDirectory) { "Cannot create app media folder" }
            val target = File(targetDir, asset.mediaAssetId + "_" + safeName)
            if (downloaded.canonicalFile != target.canonicalFile) {
                downloaded.inputStream().use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            }
            check(target.exists() && target.length() > 0L) { "Imported file is empty" }
            check(asset.expectedSizeBytes <= 0L || target.length() == asset.expectedSizeBytes) {
                "Imported file size does not match the approved Telegram metadata"
            }
            queueClient.markImported(workerBaseUrl, ownerBearerToken, asset.mediaAssetId, target)
            imported += ImportedMedia(
                requestId = asset.requestId,
                mediaAssetId = asset.mediaAssetId,
                quality = asset.quality,
                file = target,
                mimeType = asset.mimeType ?: remote.mimeType
            )
        }
        imported
    }
}
