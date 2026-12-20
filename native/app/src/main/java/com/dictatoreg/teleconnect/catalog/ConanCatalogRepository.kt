package com.dictatoreg.teleconnect.catalog

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class ConanCatalogItem(
    val id: String,
    val title: String,
    val description: String = "",
    val imageUrl: String = "",
    val subtitle: String = "",
    val status: String = "published",
    val kind: String = "",
    val remoteSlug: String = "",
    val entryNumber: Int? = null
)

data class ConanCatalogData(
    val episodes: List<ConanCatalogItem>,
    val movies: List<ConanCatalogItem>,
    val specials: List<ConanCatalogItem>,
    val characters: List<ConanCatalogItem>,
    val manga: List<ConanCatalogItem>,
    val trivia: List<ConanCatalogItem>,
    val news: List<ConanCatalogItem>
)

object ConanCatalogRepository {
    fun load(context: Context): ConanCatalogData {
        val raw = context.assets.open("conan_reference_seed.json")
            .bufferedReader(Charsets.UTF_8).use { it.readText() }
        val root = JSONObject(raw)
        val allEpisodes = readItems(root.optJSONArray("episodes"), defaultKind = "episode") { item ->
            val number = item.optInt("episodeNumber", 0)
            val season = item.optInt("seasonNumber", 0)
            val arc = item.optString("arc").clean()
            listOfNotNull(
                if (number > 0) "الحلقة $number" else null,
                if (season > 0) "الموسم $season" else null,
                arc.takeIf { it.isNotBlank() }
            ).joinToString(" • ")
        }
        val publishedEpisodes = allEpisodes.filter { it.status == "published" }
        val specials = publishedEpisodes.filter { it.kind == "special" }
        val episodes = publishedEpisodes.filterNot { it in specials }

        return ConanCatalogData(
            episodes = episodes,
            movies = readItems(root.optJSONArray("movies"), defaultKind = "movie") { item ->
                val number = item.optInt("episodeNumber", 0)
                if (number > 0) "الفيلم رقم $number" else "فيلم من السلسلة"
            }.filter { it.status == "published" },
            specials = specials,
            characters = readItems(root.optJSONArray("characters")) { item ->
                listOf(item.optString("nameEn").clean(), item.optString("roleAr").clean())
                    .filter { it.isNotBlank() }.joinToString(" • ")
            },
            manga = readItems(root.optJSONArray("manga")) { item ->
                listOf(
                    item.optString("fileNumber").clean(),
                    item.optString("arcAr").clean(),
                    item.optString("year").clean()
                ).filter { it.isNotBlank() }.joinToString(" • ")
            },
            trivia = readItems(root.optJSONArray("trivia")) { item ->
                item.optString("difficulty").clean()
            }.filter { it.status != "inactive" },
            news = readItems(root.optJSONArray("news")) { item ->
                item.optString("date").clean()
            }
        )
    }

    private fun readItems(
        array: JSONArray?,
        defaultKind: String = "",
        subtitle: (JSONObject) -> String
    ): List<ConanCatalogItem> {
        if (array == null) return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("id").clean()
                val title = firstNonBlank(
                    item.optString("title"),
                    item.optString("titleAr"),
                    item.optString("nameAr"),
                    item.optString("questionAr"),
                    "بدون عنوان"
                )
                val description = firstNonBlank(
                    item.optString("description"),
                    item.optString("bioAr"),
                    item.optString("content")
                )
                val image = firstNonBlank(
                    item.optString("coverImage"),
                    item.optString("portraitImage"),
                    item.optString("image")
                )
                val status = if (item.has("isActive") && !item.optBoolean("isActive", true)) "inactive" else item.optString("status", "published").clean()
                add(
                    ConanCatalogItem(
                        id = id.ifBlank { "reference-$index" },
                        title = title,
                        description = description,
                        imageUrl = image,
                        subtitle = subtitle(item),
                        status = status,
                        kind = when {
                            defaultKind == "episode" && item.optString("type").clean() == "special" -> "special"
                            defaultKind == "episode" -> "episode"
                            else -> item.optString("type").clean().ifBlank { defaultKind }
                        },
                        remoteSlug = item.optString("showId").clean().ifBlank { id.ifBlank { "reference-$index" } },
                        entryNumber = item.optInt("episodeNumber", 0).takeIf { it > 0 }
                    )
                )
            }
        }
    }

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { it.clean().isNotBlank() }?.clean().orEmpty()

    private fun String.clean(): String =
        if (this == "null") "" else trim()
}
