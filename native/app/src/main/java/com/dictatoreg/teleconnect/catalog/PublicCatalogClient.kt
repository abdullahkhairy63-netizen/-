package com.dictatoreg.teleconnect.catalog

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Anonymous viewer access to published catalog metadata.
 * Playback URLs are supplied only by the Worker for media that is imported and
 * publicly ready. The app never derives Telegram file paths or session credentials.
 */
class PublicCatalogClient {
    data class EpisodeMedia(
        val qualities: List<EpisodeQuality>,
        val message: String?
    )

    fun fetchQualities(
        baseUrl: String,
        parentSlug: String,
        entryNumber: Int?,
        standalone: Boolean
    ): EpisodeMedia {
        require(baseUrl.startsWith("https://")) { "Catalog API must use HTTPS" }
        require(parentSlug.matches(Regex("[a-z0-9]+(?:-[a-z0-9]+)*"))) { "Invalid catalog slug" }
        val endpoint = baseUrl.trimEnd('/') + "/v1/catalog/" + parentSlug
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/json")
        }
        try {
            val status = connection.responseCode
            val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status == 404) return EpisodeMedia(emptyList(), "لم يُربط هذا العنصر بالمكتبة المركزية بعد.")
            check(status in 200..299) { "Catalog API returned HTTP $status" }
            val root = JSONObject(body)
            val entries = root.optJSONArray("entries")
            val media = root.optJSONArray("media")
            var selectedEntryId: String? = null
            if (!standalone) {
                for (i in 0 until (entries?.length() ?: 0)) {
                    val entry = entries!!.optJSONObject(i) ?: continue
                    if (entryNumber != null && entry.optInt("entry_number", -1) == entryNumber) {
                        selectedEntryId = entry.optString("id").takeIf { it.isNotBlank() }
                        break
                    }
                }
                if (selectedEntryId == null) {
                    return EpisodeMedia(emptyList(), "الحلقة غير مضافة إلى فهرس المكتبة المركزية بعد.")
                }
            }
            val rows = org.json.JSONArray()
            for (i in 0 until (media?.length() ?: 0)) {
                val row = media!!.optJSONObject(i) ?: continue
                val rowEntryId = row.optString("catalog_entry_id").takeIf { it.isNotBlank() && it != "null" }
                if ((standalone && rowEntryId == null) || (!standalone && rowEntryId == selectedEntryId)) {
                    rows.put(row)
                }
            }
            val qualities = EpisodeQualityCatalogMapper.fromPublicCatalog(rows)
            return EpisodeMedia(
                qualities,
                if (qualities.isEmpty()) "لا توجد جودات معتمدة ومفهرسة لهذا المحتوى حتى الآن." else null
            )
        } finally {
            connection.disconnect()
        }
    }
}
