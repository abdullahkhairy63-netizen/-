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

    fun fetchApprovedEpisodes(baseUrl: String): List<ConanCatalogItem> {
        require(baseUrl.startsWith("https://")) { "Catalog API must use HTTPS" }
        val collected = ArrayList<ConanCatalogItem>()
        var cursor: String? = null
        var pageCount = 0
        do {
            val query = buildString {
                append("?limit=100")
                cursor?.let { append("&cursor=").append(it) }
            }
            val connection = (URL(baseUrl.trimEnd('/') + "/v1/catalog/episodes" + query).openConnection() as HttpURLConnection).apply {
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
                for (index in 0 until rows.length()) {
                    val row = rows.optJSONObject(index) ?: continue
                    val id = row.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val parentSlug = row.optString("parent_slug").takeIf { it.isNotBlank() } ?: continue
                    val number = row.optInt("entry_number", 0).takeIf { it > 0 }
                    val season = row.optInt("season_number", 0).takeIf { it > 0 }
                    val title = row.optString("title").takeIf { it.isNotBlank() }
                        ?: number?.let { "الحلقة $it" } ?: "حلقة"
                    val media = row.optJSONArray("media")
                    val playbackRoute = row.optString("playback_route", "in_app")
                    val legacyBotLink = row.optString("legacy_bot_link")
                        .takeIf { it.startsWith("https://t.me/") || it.startsWith("https://telegram.me/") }
                    val externalPlaybackUrl = row.optString("external_playback_url")
                        .takeIf { it.startsWith("https://") }
                    if ((media == null || media.length() == 0) && playbackRoute != "legacy_bot" && externalPlaybackUrl == null) continue
                    collected += ConanCatalogItem(
                        id = id,
                        title = title,
                        description = row.optString("synopsis").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
                        subtitle = listOfNotNull(number?.let { "الحلقة $it" }, season?.let { "الموسم $it" }).joinToString(" • "),
                        status = "published",
                        kind = "episode",
                        remoteSlug = parentSlug,
                        entryNumber = number,
                        playbackRoute = playbackRoute,
                        legacyBotLink = legacyBotLink,
                        externalPlaybackUrl = externalPlaybackUrl
                    )
                }
                cursor = root.optString("next_cursor").takeIf { it.isNotBlank() && it != "null" }
            } finally {
                connection.disconnect()
            }
            pageCount++
            check(pageCount <= 200 || cursor == null) { "Catalog pagination exceeded the safe page limit" }
        } while (cursor != null)
        return collected
    }

    fun fetchPublishedMovies(baseUrl: String): List<ConanCatalogItem> =
        fetchPublishedItems(baseUrl, "movie").map { row ->
            ConanCatalogItem(
                id = row.optString("id"),
                title = row.optString("title"),
                description = row.optString("synopsis"),
                imageUrl = row.optString("poster_url").takeIf { it.startsWith("https://") }.orEmpty(),
                subtitle = row.optInt("release_year").takeIf { it > 0 }?.toString().orEmpty(),
                kind = "movie",
                remoteSlug = row.optString("slug")
            )
        }

    fun fetchPublishedManga(baseUrl: String): List<ConanCatalogItem> {
        val mangaItems = fetchPublishedItems(baseUrl, "manga")
        val chapters = ArrayList<ConanCatalogItem>()
        for (item in mangaItems) {
            val slug = item.optString("slug")
            if (slug.isBlank()) continue
            val detail = getJson(baseUrl.trimEnd('/') + "/v1/catalog/" + slug)
            val entries = detail.optJSONArray("entries") ?: continue
            for (i in 0 until entries.length()) {
                val entry = entries.optJSONObject(i) ?: continue
                val number = entry.optInt("entry_number", 0).takeIf { it > 0 } ?: continue
                chapters += ConanCatalogItem(
                    id = entry.optString("id"),
                    title = entry.optString("title").ifBlank { "الفصل $number" },
                    description = entry.optString("synopsis"),
                    imageUrl = item.optString("poster_url").takeIf { it.startsWith("https://") }.orEmpty(),
                    subtitle = item.optString("title") + " • الفصل " + number,
                    kind = "manga_chapter",
                    remoteSlug = slug,
                    entryNumber = number
                )
            }
        }
        return chapters
    }

    private fun fetchPublishedItems(baseUrl: String, type: String): List<JSONObject> {
        require(baseUrl.startsWith("https://")) { "Catalog API must use HTTPS" }
        val items = ArrayList<JSONObject>()
        var cursor: String? = null
        var pageCount = 0
        do {
            val url = baseUrl.trimEnd('/') + "/v1/catalog?type=" + type +
                (cursor?.let { "&cursor=" + java.net.URLEncoder.encode(it, "UTF-8") } ?: "")
            val root = getJson(url)
            val rows = root.optJSONArray("items") ?: org.json.JSONArray()
            for (i in 0 until rows.length()) rows.optJSONObject(i)?.let(items::add)
            cursor = root.optString("next_cursor").takeIf { it.isNotBlank() && it != "null" }
            pageCount++
            check(pageCount <= 100 || cursor == null) { "Catalog pagination exceeded the safe page limit" }
        } while (cursor != null)
        return items
    }

    private fun getJson(url: String): JSONObject {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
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
            return JSONObject(body)
        } finally { connection.disconnect() }
    }

    fun fetchNews(baseUrl: String): List<ConanCatalogItem> {
        require(baseUrl.startsWith("https://")) { "News API must use HTTPS" }
        val connection = (URL(baseUrl.trimEnd('/') + "/v1/news").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/json")
        }
        try {
            val status = connection.responseCode
            val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            check(status in 200..299) { "News API returned HTTP $status" }
            val rows = JSONObject(body).optJSONArray("items") ?: return emptyList()
            return buildList {
                for (index in 0 until rows.length()) {
                    val row = rows.optJSONObject(index) ?: continue
                    val id = row.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val title = row.optString("title").takeIf { it.isNotBlank() } ?: continue
                    val isNew = row.optBoolean("is_new", false)
                    val publishedAt = row.optString("published_at").takeIf { it.isNotBlank() && it != "null" }
                    add(
                        ConanCatalogItem(
                            id = id,
                            title = title,
                            description = row.optString("synopsis").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
                            imageUrl = row.optString("poster_url").takeIf { it.startsWith("https://") }.orEmpty(),
                            subtitle = if (isNew) "خبر جديد" else publishedAt.orEmpty(),
                            status = "published",
                            kind = "news",
                            remoteSlug = row.optString("slug")
                        )
                    )
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    fun fetchQualities(
        baseUrl: String,
        parentSlug: String,
        entryNumber: Int?,
        standalone: Boolean
    ): EpisodeMedia {
        require(baseUrl.startsWith("https://")) { "Catalog API must use HTTPS" }
        require(parentSlug.matches(Regex("[a-z0-9]+(?:-[a-z0-9]+)*"))) { "Invalid catalog slug" }
        val endpoint = baseUrl.trimEnd('/') + "/v1/catalog/" + parentSlug +
            (if (!standalone && entryNumber != null && entryNumber > 0) "?entry_number=$entryNumber" else "")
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
