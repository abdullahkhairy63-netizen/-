package com.dictatoreg.teleconnect.telegram

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Reads only the owner-protected Telegram-approved queue from the Cloudflare Worker. */
class ApprovedTelegramQueueClient {
    data class ApprovedAsset(
        val requestId: String,
        val mediaAssetId: String,
        val chatId: Long,
        val messageId: Long,
        val quality: String,
        val fileName: String?,
        val mimeType: String?,
        val expectedSizeBytes: Long
    )

    fun fetch(baseUrl: String, ownerBearerToken: String): List<ApprovedAsset> {
        require(baseUrl.startsWith("https://")) { "Cloudflare API URL must use HTTPS" }
        require(ownerBearerToken.isNotBlank()) { "Owner session token is required" }
        val endpoint = baseUrl.trimEnd('/') + "/v1/admin/telegram/approved-requests"
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Authorization", "Bearer " + ownerBearerToken)
            setRequestProperty("Accept", "application/json")
        }
        try {
            val status = connection.responseCode
            val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            check(status in 200..299) { "Cloudflare approved queue returned HTTP " + status }
            val items = JSONObject(body).optJSONArray("items") ?: return emptyList()
            return buildList {
                for (index in 0 until items.length()) {
                    val row = items.getJSONObject(index)
                    val requestId = row.optString("upload_request_id")
                    val assetId = row.optString("media_asset_id")
                    val chatId = row.optString("telegram_chat_id").toLongOrNull()
                    val messageId = row.optString("telegram_message_id").toLongOrNull()
                    if (requestId.isBlank() || assetId.isBlank() || chatId == null || messageId == null) continue
                    add(
                        ApprovedAsset(
                            requestId = requestId,
                            mediaAssetId = assetId,
                            chatId = chatId,
                            messageId = messageId,
                            quality = row.optString("quality_label", "غير محدد"),
                            fileName = row.optString("file_name").takeIf(String::isNotBlank),
                            mimeType = row.optString("mime_type").takeIf(String::isNotBlank),
                            expectedSizeBytes = row.optLong("file_size_bytes", 0L)
                        )
                    )
                }
            }
        } finally {
            connection.disconnect()
        }
    }
}
