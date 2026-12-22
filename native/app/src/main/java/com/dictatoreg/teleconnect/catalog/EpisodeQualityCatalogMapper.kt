package com.dictatoreg.teleconnect.catalog

import android.net.Uri
import org.json.JSONArray
import java.io.File

/**
 * Converts the public catalog media metadata plus locally imported approved files
 * into selectable qualities. A catalog row alone is not playable until its matching
 * file has been pulled by the owner's TDLib session.
 */
object EpisodeQualityCatalogMapper {
    fun fromCatalog(
        mediaRows: JSONArray,
        importedFilesByAssetId: Map<String, File>
    ): List<EpisodeQuality> {
        val result = ArrayList<EpisodeQuality>(mediaRows.length())
        for (index in 0 until mediaRows.length()) {
            val row = mediaRows.optJSONObject(index) ?: continue
            val id = row.optString("id").takeIf { it.isNotBlank() } ?: continue
            val quality = row.optString("quality_label").takeIf { it.isNotBlank() } ?: continue
            val file = importedFilesByAssetId[id]?.takeIf { it.isFile && it.length() > 0L }
            val size = if (row.has("file_size_bytes") && !row.isNull("file_size_bytes")) {
                row.optLong("file_size_bytes").takeIf { it > 0L }
            } else null
            val height = Regex("(360|480|540|720|1080|1440|2160)")
                .find(quality)?.value?.toIntOrNull() ?: 0
            result += EpisodeQuality(
                id = id,
                label = quality,
                height = height,
                fileSizeBytes = size ?: file?.length(),
                playbackUri = file?.let { Uri.fromFile(it).toString() },
                isApproved = true,
                isReady = file != null
            )
        }
        return result.sortedBy { it.height }
    }
    /** Maps imported/ready public metadata without inventing a playback URI. */
    fun fromPublicCatalog(mediaRows: JSONArray): List<EpisodeQuality> {
        val result = ArrayList<EpisodeQuality>(mediaRows.length())
        for (index in 0 until mediaRows.length()) {
            val row = mediaRows.optJSONObject(index) ?: continue
            val id = row.optString("id").takeIf { it.isNotBlank() } ?: continue
            val label = row.optString("quality_label").takeIf { it.isNotBlank() } ?: continue
            val size = row.optLong("file_size_bytes", 0L).takeIf { it > 0L }
            val height = Regex("(2160|1440|1080|720|540|480|360)")
                .find(label)?.value?.toIntOrNull() ?: 0
            val chatId = row.optString("telegram_chat_id").toLongOrNull()
            val messageId = row.optString("telegram_message_id").toLongOrNull()
            val playbackUrl = row.optString("playback_url").takeIf { it.startsWith("https://") }
            val directTelegramReady = row.optString("status") == "ready" &&
                row.optString("ingestion_status") == "imported" &&
                chatId != null && chatId != 0L && messageId != null && messageId > 0L
            val legacyReady = row.optString("status") == "ready" &&
                row.optString("ingestion_status") == "imported" && playbackUrl != null
            result += EpisodeQuality(
                id = id,
                label = label,
                height = height,
                fileSizeBytes = size,
                playbackUri = if (legacyReady) playbackUrl else null,
                isApproved = true,
                isReady = directTelegramReady || legacyReady,
                telegramChatId = chatId,
                telegramMessageId = messageId
            )
        }
        return result.sortedWith(compareBy<EpisodeQuality> { it.height }.thenBy { it.label })
    }

}
