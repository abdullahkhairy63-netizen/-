package com.dictatoreg.teleconnect.catalog

import android.content.Context

data class ConanNewsMediaAsset(
    val id: String,
    val mediaKind: String,
    val telegramChatId: Long,
    val telegramMessageId: Long,
    val mediaGroupId: String? = null,
    val mediaOrder: Long = 0L,
    val mimeType: String? = null,
    val fileName: String? = null,
    val caption: String? = null
)

data class ConanCatalogItem(
    val id: String,
    val title: String,
    val description: String = "",
    val imageUrl: String = "",
    val subtitle: String = "",
    val status: String = "published",
    val kind: String = "",
    val remoteSlug: String = "",
    val entryNumber: Int? = null,
    val quizOptions: List<String> = emptyList(),
    val correctOption: Int? = null,
    val newsMedia: List<ConanNewsMediaAsset> = emptyList()
)

data class ConanCatalogData(
    val episodes: List<ConanCatalogItem>,
    val movies: List<ConanCatalogItem>,
    val specials: List<ConanCatalogItem>,
    val characters: List<ConanCatalogItem>,
    val manga: List<ConanCatalogItem>,
    val trivia: List<ConanCatalogItem>,
    val news: List<ConanCatalogItem>,
    val posts: List<ConanCatalogItem> = emptyList(),
    val ova: List<ConanCatalogItem> = emptyList(),
    val events: List<ConanCatalogItem> = emptyList(),
    val designs: List<ConanCatalogItem> = emptyList()
)

/**
 * No bundled/demo catalog is shipped in the viewer.
 * Content is populated only from the Supabase catalog after in-app review,
 * verification and publication of the corresponding Telegram media references.
 */
object ConanCatalogRepository {
    @Suppress("UNUSED_PARAMETER")
    fun load(context: Context): ConanCatalogData = ConanCatalogData(
        episodes = emptyList(),
        movies = emptyList(),
        specials = emptyList(),
        characters = emptyList(),
        manga = emptyList(),
        trivia = emptyList(),
        news = emptyList(),
        posts = emptyList(),
        ova = emptyList()
    )
}
