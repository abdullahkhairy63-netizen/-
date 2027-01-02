package com.dictatoreg.teleconnect.catalog

import com.dictatoreg.teleconnect.BuildConfig
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Public viewer catalog backed by Supabase PostgREST.
 * The publishable key is public by design; access is restricted by database RLS.
 * Never place a Supabase secret/service-role key in this app.
 */
class PublicCatalogClient(
    private val publishableKey: String = BuildConfig.SUPABASE_PUBLISHABLE_KEY
) {
    data class EpisodeMedia(val qualities: List<EpisodeQuality>, val message: String?)
    data class MangaMediaAsset(val id: String, val mediaKind: String, val telegramChatId: Long, val telegramMessageId: Long, val pageNumber: Int?)
    data class MangaMediaResult(val media: List<MangaMediaAsset>, val message: String?)
    data class CatalogPage(val items: List<ConanCatalogItem>, val nextCursor: String?)

    private val pageSize = 20

    fun fetchNumberedSlotsPage(baseUrl: String, type: String, start: Int): org.json.JSONObject {
        require(type == "episodes" || type == "manga") { "Unsupported numbered catalog type" }
        require(start > 0) { "Invalid slot start" }
        val entryType = if (type == "episodes") "episode" else "chapter"
        val parentType = if (type == "episodes") "series" else "manga"
        val slug = if (type == "episodes") "conan-episodes" else "conan-manga"
        val latest = getArray(baseUrl, "catalog_entries", listOf(
            "select" to "entry_number,catalog_items!inner(id),catalog_media!inner(id)",
            "entry_type" to "eq.$entryType", "status" to "eq.published",
            "catalog_items.slug" to "eq.$slug", "catalog_items.content_type" to "eq.$parentType",
            "catalog_items.status" to "eq.published", "catalog_media.status" to "eq.approved",
            "order" to "entry_number.desc", "limit" to "1"
        ))
        val highest = latest.optJSONObject(0)?.optInt("entry_number", 0) ?: 0
        val minimum = if (type == "episodes") 1225 else 1000
        val total = maxOf(minimum, highest)
        val rows = getArray(baseUrl, "catalog_entries", listOf(
            "select" to "id,entry_number,title,synopsis,catalog_items!inner(slug,content_type,status),catalog_media!inner(id)",
            "entry_type" to "eq.$entryType", "status" to "eq.published",
            "entry_number" to "gte.$start",
            "catalog_items.slug" to "eq.$slug", "catalog_items.content_type" to "eq.$parentType",
            "catalog_items.status" to "eq.published", "catalog_media.status" to "eq.approved",
            "order" to "entry_number.asc", "limit" to "20"
        ))
        val items = org.json.JSONArray()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val parent = row.optJSONObject("catalog_items") ?: continue
            val entry = org.json.JSONObject()
                .put("id", row.optString("id"))
                .put("title", row.optString("title"))
                .put("synopsis", row.optString("synopsis"))
                .put("parent_slug", parent.optString("slug"))
            items.put(org.json.JSONObject().put("number", row.optInt("entry_number")).put("state", "published").put("entry", entry))
        }
        val next = if (start + 20 <= total) start + 20 else org.json.JSONObject.NULL
        return org.json.JSONObject().put("items", items).put("total", total).put("next_start", next)
    }

    fun fetchApprovedEpisodes(baseUrl: String): List<ConanCatalogItem> =
        fetchApprovedEpisodesPage(baseUrl).items

    fun fetchApprovedEpisodesPage(baseUrl: String, cursor: String? = null): CatalogPage {
        val offset = cursor?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val rows = getArray(baseUrl, "catalog_entries", listOf(
            "select" to "id,catalog_item_id,entry_number,season_number,title,synopsis,catalog_items!inner(id,slug,title,synopsis,poster_url,release_year,status,content_type)",
            "entry_type" to "eq.episode",
            "status" to "eq.published",
            "catalog_items.status" to "eq.published",
            "catalog_items.content_type" to "eq.series",
            "order" to "entry_number.asc",
            "limit" to pageSize.toString(),
            "offset" to offset.toString()
        ))
        val items = buildList {
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                val parent = row.optJSONObject("catalog_items") ?: continue
                val id = row.optString("id").takeIf { it.isNotBlank() } ?: continue
                val number = row.optInt("entry_number", 0).takeIf { it > 0 }
                val season = row.optInt("season_number", 0).takeIf { it > 0 }
                val title = row.optString("title").takeIf { it.isNotBlank() }
                    ?: number?.let { "الحلقة $it" } ?: "حلقة"
                add(ConanCatalogItem(
                    id = id,
                    title = title,
                    description = row.optString("synopsis").takeUnless { it.isBlank() || it == "null" }
                        ?: parent.optString("synopsis").takeUnless { it.isBlank() || it == "null" }.orEmpty(),
                    imageUrl = parent.optString("poster_url").takeIf { it.startsWith("https://") }.orEmpty(),
                    subtitle = listOfNotNull(number?.let { "الحلقة $it" }, season?.let { "الموسم $it" }).joinToString(" • "),
                    status = "published",
                    kind = "episode",
                    remoteSlug = parent.optString("slug"),
                    entryNumber = number
                ))
            }
        }
        return CatalogPage(items, if (items.size == pageSize) (offset + items.size).toString() else null)
    }

    fun fetchPublishedItems(baseUrl: String, contentType: String): List<ConanCatalogItem> =
        fetchPublishedItemsPage(baseUrl, contentType).items

    fun fetchPublishedItemsPage(baseUrl: String, contentType: String, cursor: String? = null): CatalogPage {
        require(contentType in setOf("movie", "special", "ova", "ona", "manga", "news", "post", "event", "design")) {
            "Unsupported public catalog type"
        }
        val offset = cursor?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val mediaRequired = contentType in setOf("movie", "special", "ova", "ona", "event")
        val select = when {
            mediaRequired -> "id,slug,title,synopsis,poster_url,release_year,content_type,catalog_media!inner(id)"
            contentType == "news" -> "id,slug,title,synopsis,poster_url,release_year,content_type,catalog_media(id,media_kind,telegram_chat_id,telegram_message_id,media_group_id,media_order,media_metadata)"
            else -> "id,slug,title,synopsis,poster_url,release_year,content_type"
        }
        val filters = mutableListOf(
            "select" to select,
            "content_type" to "eq.$contentType",
            "status" to "eq.published",
            "order" to "created_at.desc",
            "limit" to pageSize.toString(),
            "offset" to offset.toString()
        )
        if (mediaRequired) filters += "catalog_media.status" to "eq.approved"

        val rows = getArray(baseUrl, "catalog_items", filters)
        val items = buildList {
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                val id = row.optString("id").takeIf { it.isNotBlank() } ?: continue
                val title = row.optString("title").takeIf { it.isNotBlank() } ?: continue
                val year = row.optInt("release_year", 0).takeIf { it > 0 }
                val newsMedia = if (contentType == "news") {
                    val mediaRows = row.optJSONArray("catalog_media") ?: JSONArray()
                    (0 until mediaRows.length()).mapNotNull { mediaIndex ->
                        val media = mediaRows.optJSONObject(mediaIndex) ?: return@mapNotNull null
                        val chatId = media.optString("telegram_chat_id").toLongOrNull() ?: return@mapNotNull null
                        val messageId = media.optLong("telegram_message_id", 0L).takeIf { it > 0L } ?: return@mapNotNull null
                        val metadata = media.optJSONObject("media_metadata")
                        ConanNewsMediaAsset(
                            id = media.optString("id"),
                            mediaKind = media.optString("media_kind"),
                            telegramChatId = chatId,
                            telegramMessageId = messageId,
                            mediaGroupId = media.optString("media_group_id").takeUnless { it.isBlank() || it == "null" },
                            mediaOrder = media.optLong("media_order", messageId),
                            mimeType = metadata?.optString("mime_type")?.takeUnless { it.isNullOrBlank() || it == "null" },
                            fileName = metadata?.optString("file_name")?.takeUnless { it.isNullOrBlank() || it == "null" },
                            caption = metadata?.optString("caption")?.takeUnless { it.isNullOrBlank() || it == "null" }
                        )
                    }.sortedBy { it.mediaOrder }
                } else emptyList()
                add(ConanCatalogItem(
                    id = id,
                    title = title,
                    description = row.optString("synopsis").takeUnless { it.isBlank() || it == "null" }.orEmpty(),
                    imageUrl = row.optString("poster_url").takeIf { it.startsWith("https://") }.orEmpty(),
                    subtitle = year?.toString().orEmpty(),
                    status = "published",
                    kind = contentType,
                    remoteSlug = row.optString("slug"),
                    newsMedia = newsMedia
                ))
            }
        }
        return CatalogPage(items, if (items.size == pageSize) (offset + items.size).toString() else null)
    }

    fun fetchPublishedCharactersPage(baseUrl: String, cursor: String? = null): CatalogPage {
        val offset = cursor?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val rows = getArray(baseUrl, "character_profiles", listOf(
            "select" to "id,slug,name,aliases,biography,image_url,status",
            "status" to "eq.published", "order" to "name.asc",
            "limit" to pageSize.toString(), "offset" to offset.toString()
        ))
        val items = buildList {
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                val id = row.optString("id").takeIf { it.isNotBlank() } ?: continue
                val name = row.optString("name").takeIf { it.isNotBlank() } ?: continue
                val aliases = row.optJSONArray("aliases")
                val aliasText = aliases?.let { array -> (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }.takeIf { it.isNotEmpty() }?.joinToString("، ", prefix = " • ") }.orEmpty()
                add(ConanCatalogItem(id = id, title = name, description = row.optString("biography").takeUnless { it.isBlank() || it == "null" }.orEmpty(), imageUrl = row.optString("image_url").takeIf { it.startsWith("https://") }.orEmpty(), subtitle = "شخصية" + aliasText, status = "published", kind = "character", remoteSlug = row.optString("slug")))
            }
        }
        return CatalogPage(items, if (items.size == pageSize) (offset + items.size).toString() else null)
    }

    fun fetchPublishedTriviaPage(baseUrl: String, cursor: String? = null): CatalogPage {
        val offset = cursor?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val rows = getArray(baseUrl, "quiz_questions", listOf(
            "select" to "id,question,options,correct_option,explanation,category,difficulty,status",
            "status" to "eq.published", "order" to "created_at.asc",
            "limit" to pageSize.toString(), "offset" to offset.toString()
        ))
        val items = buildList {
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                val id = row.optString("id").takeIf { it.isNotBlank() } ?: continue
                val question = row.optString("question").takeIf { it.isNotBlank() } ?: continue
                val jsonOptions = row.optJSONArray("options") ?: continue
                if (jsonOptions.length() != 4) continue
                val options = (0 until jsonOptions.length()).map { jsonOptions.optString(it) }
                if (options.any(String::isBlank)) continue
                val correct = row.optInt("correct_option", -1).takeIf { it in 0..3 } ?: continue
                val category = row.optString("category").takeUnless { it.isBlank() || it == "null" }.orEmpty()
                val difficulty = row.optString("difficulty").takeUnless { it.isBlank() || it == "null" }.orEmpty()
                add(ConanCatalogItem(id = id, title = question, description = row.optString("explanation").takeUnless { it.isBlank() || it == "null" }.orEmpty(), subtitle = listOf(category, difficulty).filter(String::isNotBlank).joinToString(" • "), status = "published", kind = "trivia", quizOptions = options, correctOption = correct))
            }
        }
        return CatalogPage(items, if (items.size == pageSize) (offset + items.size).toString() else null)
    }

    fun fetchNews(baseUrl: String): List<ConanCatalogItem> = fetchPublishedItems(baseUrl, "news")

    fun fetchQualities(
        baseUrl: String,
        parentSlug: String,
        entryNumber: Int?,
        standalone: Boolean
    ): EpisodeMedia {
        require(parentSlug.matches(Regex("[a-z0-9]+(?:-[a-z0-9]+)*"))) { "Invalid catalog slug" }
        val itemRows = getArray(baseUrl, "catalog_items", listOf(
            "select" to "id",
            "slug" to "eq.$parentSlug",
            "status" to "eq.published",
            "limit" to "1"
        ))
        val itemId = itemRows.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() }
            ?: return EpisodeMedia(emptyList(), "هذا المحتوى غير منشور في المكتبة المركزية.")

        val mediaFilters = mutableListOf(
            "select" to "id,media_kind,quality_label,telegram_chat_id,telegram_message_id,status",
            "status" to "eq.approved",
            "media_kind" to "eq.video",
            "order" to "quality_label.asc"
        )
        if (standalone) {
            mediaFilters += "catalog_item_id" to "eq.$itemId"
            mediaFilters += "catalog_entry_id" to "is.null"
        } else {
            val number = entryNumber ?: return EpisodeMedia(emptyList(), "رقم الحلقة غير محدد.")
            val entryRows = getArray(baseUrl, "catalog_entries", listOf(
                "select" to "id",
                "catalog_item_id" to "eq.$itemId",
                "entry_type" to "eq.episode",
                "entry_number" to "eq.$number",
                "status" to "eq.published",
                "limit" to "1"
            ))
            val entryId = entryRows.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() }
                ?: return EpisodeMedia(emptyList(), "الحلقة غير منشورة في المكتبة المركزية.")
            mediaFilters += "catalog_entry_id" to "eq.$entryId"
        }

        val rows = getArray(baseUrl, "catalog_media", mediaFilters)
        val qualities = buildList {
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                if (row.optString("status") != "approved" || row.optString("media_kind") != "video") continue
                val chatId = row.optString("telegram_chat_id").toLongOrNull()
                val messageId = row.optString("telegram_message_id").toLongOrNull()
                if (chatId == null || chatId == 0L || messageId == null || messageId <= 0L) continue
                add(EpisodeQuality(
                    id = row.optString("id"),
                    label = row.optString("quality_label").takeIf { it.isNotBlank() && it != "null" } ?: "الجودة الأصلية",
                    height = 0,
                    fileSizeBytes = null,
                    playbackUri = null,
                    isApproved = true,
                    isReady = true,
                    telegramChatId = chatId,
                    telegramMessageId = messageId
                ))
            }
        }
        return EpisodeMedia(qualities, if (qualities.isEmpty()) "لا توجد جودات معتمدة لهذا المحتوى حتى الآن." else null)
    }


    /** Resolve the published Telegram-backed media for one Conan manga chapter. */
    fun fetchMangaMedia(baseUrl: String, parentSlug: String, entryNumber: Int?): MangaMediaResult {
        require(parentSlug.matches(Regex("[a-z0-9]+(?:-[a-z0-9]+)*"))) { "Invalid catalog slug" }
        val number = entryNumber ?: return MangaMediaResult(emptyList(), "رقم الفصل غير محدد.")
        val itemRows = getArray(baseUrl, "catalog_items", listOf(
            "select" to "id",
            "slug" to "eq.$parentSlug",
            "content_type" to "eq.manga",
            "status" to "eq.published",
            "limit" to "1"
        ))
        val itemId = itemRows.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() }
            ?: return MangaMediaResult(emptyList(), "المانجا غير منشورة في المكتبة المركزية.")
        val entryRows = getArray(baseUrl, "catalog_entries", listOf(
            "select" to "id",
            "catalog_item_id" to "eq.$itemId",
            "entry_type" to "eq.chapter",
            "entry_number" to "eq.$number",
            "status" to "eq.published",
            "limit" to "1"
        ))
        val entryId = entryRows.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() }
            ?: return MangaMediaResult(emptyList(), "الفصل غير منشور في المكتبة المركزية.")
        val rows = getArray(baseUrl, "catalog_media", listOf(
            "select" to "id,media_kind,telegram_chat_id,telegram_message_id,page_number,status",
            "catalog_entry_id" to "eq.$entryId",
            "status" to "eq.approved",
            "media_kind" to "in.(manga_pdf,manga_page)",
            "order" to "page_number.asc"
        ))
        val media = buildList {
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                val id = row.optString("id").takeIf { it.isNotBlank() } ?: continue
                val kind = row.optString("media_kind")
                if (kind !in setOf("manga_pdf", "manga_page")) continue
                val chatId = row.optString("telegram_chat_id").toLongOrNull() ?: continue
                val messageId = row.optString("telegram_message_id").toLongOrNull() ?: continue
                if (chatId == 0L || messageId <= 0L) continue
                add(MangaMediaAsset(id, kind, chatId, messageId, row.optInt("page_number", 0).takeIf { it > 0 }))
            }
        }.let { media ->
            media.filter { it.mediaKind == "manga_pdf" } +
                MangaPageOrdering.sortByTelegramMessageId(media.filter { it.mediaKind == "manga_page" }) {
                    it.telegramMessageId
                }
        }
        val hasPdf = media.any { it.mediaKind == "manga_pdf" }
        return MangaMediaResult(media, when {
            hasPdf -> null
            media.any { it.mediaKind == "manga_page" } -> "هذا الفصل منشور كصفحات صور، ولا يوجد ملف PDF له حتى الآن."
            else -> "لا يوجد ملف PDF منشور لهذا الفصل حتى الآن."
        })
    }

    private fun getArray(baseUrl: String, table: String, parameters: List<Pair<String, String>>): JSONArray {
        require(baseUrl.startsWith("https://")) { "Supabase URL must use HTTPS" }
        require(publishableKey.isNotBlank()) { "Supabase publishable key is not configured" }
        require(table in setOf("catalog_items", "catalog_entries", "catalog_media", "character_profiles", "quiz_questions")) { "Unsupported catalog table" }
        val query = parameters.joinToString("&") { (key, value) ->
            "${encode(key)}=${encode(value)}"
        }
        val connection = (URL(baseUrl.trimEnd('/') + "/rest/v1/$table?$query").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 20_000
            setRequestProperty("apikey", publishableKey)
            setRequestProperty("Accept", "application/json")
        }
        try {
            val status = connection.responseCode
            val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            check(status in 200..299) { "Supabase catalog returned HTTP $status: ${body.take(240)}" }
            return JSONArray(body)
        } finally {
            connection.disconnect()
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())
}
