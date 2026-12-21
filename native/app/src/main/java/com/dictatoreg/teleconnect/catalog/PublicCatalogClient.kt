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

    data class CatalogPage(
        val items: List<ConanCatalogItem>,
        val nextCursor: String?
    )

    fun fetchApprovedEpisodes(baseUrl: String): List<ConanCatalogItem> =
        fetchApprovedEpisodesPage(baseUrl).items

    fun fetchApprovedEpisodesPage(baseUrl: String, cursor: String? = null): CatalogPage {
        require(baseUrl.startsWith("https://")) { "Catalog API must use HTTPS" }
        val cursorQuery = cursor?.let { "?cursor=" + java.net.URLEncoder.encode(it, "UTF-8") }.orEmpty()
        val connection = (URL(baseUrl.trimEnd('/') + "/v1/catalog/episodes" + cursorQuery).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/json")
        }
        try {
            val status = connection.responseCode
            val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            check(status in 200..299) { "Catalog API returned HTTP $status" }
            val root = JSONObject(body)
            val rows = root.optJSONArray("items") ?: org.json.JSONArray()
            val items = buildList {
                for (index in 0 until rows.length()) {
                    val row = rows.optJSONObject(index) ?: continue
                    val id = row.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val parentSlug = row.optString("parent_slug").takeIf { it.isNotBlank() } ?: continue
                    val number = row.optInt("entry_number", 0).takeIf { it > 0 }
                    val season = row.optInt("season_number", 0).takeIf { it > 0 }
                    val title = row.optString("title").takeIf { it.isNotBlank() }
                        ?: number?.let { "الحلقة $it" } ?: "حلقة"
                    val media = row.optJSONArray("media")
                    if (media == null || media.length() == 0) continue
                    add(
                        ConanCatalogItem(
                            id = id,
                            title = title,
                            description = row.optString("synopsis").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
                            subtitle = listOfNotNull(number?.let { "الحلقة $it" }, season?.let { "الموسم $it" }).joinToString(" • "),
                            status = "published",
                            kind = "episode",
                            remoteSlug = parentSlug,
                            entryNumber = number
                        )
                    )
                }
            }
            return CatalogPage(items, root.optString("next_cursor").takeIf { it.isNotBlank() && it != "null" })
        } finally {
            connection.disconnect()
        }
    }

    fun fetchPublishedItems(baseUrl: String, contentType: String): List<ConanCatalogItem> =
        fetchPublishedItemsPage(baseUrl, contentType).items

    fun fetchPublishedItemsPage(baseUrl: String, contentType: String, cursor: String? = null): CatalogPage {
        require(baseUrl.startsWith("https://")) { "Catalog API must use HTTPS" }
        require(contentType in setOf("movie", "special", "ova", "ona", "manga", "news", "post")) {
            "Unsupported public catalog type"
        }
        val cursorQuery = cursor?.let { "&cursor=" + java.net.URLEncoder.encode(it, "UTF-8") }.orEmpty()
        val connection = (URL(baseUrl.trimEnd('/') + "/v1/catalog?type=" + contentType + cursorQuery).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/json")
        }
        try {
            val status = connection.responseCode
            val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            check(status in 200..299) { "Catalog API returned HTTP $status" }
            val root = JSONObject(body)
            val rows = root.optJSONArray("items") ?: org.json.JSONArray()
            val items = buildList {
                for (index in 0 until rows.length()) {
                    val row = rows.optJSONObject(index) ?: continue
                    val id = row.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val title = row.optString("title").takeIf { it.isNotBlank() } ?: continue
                    val slug = row.optString("slug").takeIf { it.isNotBlank() }.orEmpty()
                    val year = row.optInt("release_year", 0).takeIf { it > 0 }
                    add(
                        ConanCatalogItem(
                            id = id,
                            title = title,
                            description = row.optString("synopsis").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
                            imageUrl = row.optString("poster_url").takeIf { it.startsWith("https://") }.orEmpty(),
                            subtitle = year?.toString().orEmpty(),
                            status = "published",
                            kind = contentType,
                            remoteSlug = slug
                        )
                    )
                }
            }
            return CatalogPage(items, root.optString("next_cursor").takeIf { it.isNotBlank() && it != "null" })
        } finally {
            connection.disconnect()
        }
    }

    fun fetchNews(baseUrl: String): List<ConanCatalogItem> = fetchPublishedItems(baseUrl, "news")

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
