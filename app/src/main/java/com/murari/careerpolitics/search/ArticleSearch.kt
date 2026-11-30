package com.murari.careerpolitics.search

import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.util.network.ApiClient
import com.murari.careerpolitics.util.optStringOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject

data class ArticleResult(
    val title: String,
    val url: String,
    val author: String?,
    val readingTimeMinutes: Int?,
    val tags: List<String>
)

/**
 * Live article search for the native search screen, via the platform's
 * `GET /search/feed_content?search_fields=…` (Postgres search, `{"result": [...]}`).
 * Returns an empty list when the site uses Algolia (that endpoint is then blank) — the search
 * screen always offers the full web results page as well.
 */
object ArticleSearch {

    private const val PAGE_SIZE = 20

    suspend fun search(query: String): List<ArticleResult> = withContext(Dispatchers.IO) {
        val url = AppConfig.url("search/feed_content").toHttpUrl().newBuilder()
            .addQueryParameter("search_fields", query)
            .addQueryParameter("per_page", PAGE_SIZE.toString())
            .addQueryParameter("page", "0")
            .build()

        val response = ApiClient.get(url.toString())
        if (response.isSuccess) parse(response.body) else emptyList()
    }

    /** Parses a `feed_content` response; skips items without a title or path. */
    fun parse(json: String): List<ArticleResult> {
        val items = JSONObject(json).optJSONArray("result") ?: return emptyList()
        return (0 until items.length()).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            val title = item.optStringOrNull("title")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val path = item.optStringOrNull("path")?.takeIf { it.startsWith("/") } ?: return@mapNotNull null

            val tags = item.optJSONArray("tag_list")
                ?.let { list -> (0 until list.length()).mapNotNull { list.optString(it).takeIf(String::isNotBlank) } }
                ?: item.optStringOrNull("cached_tag_list")
                    ?.split(',')
                    ?.map(String::trim)
                    ?.filter(String::isNotEmpty)
                    .orEmpty()

            ArticleResult(
                title = title,
                url = AppConfig.url(path),
                author = item.optJSONObject("user")?.optStringOrNull("name"),
                readingTimeMinutes = item.optInt("reading_time", 0).takeIf { it > 0 },
                tags = tags
            )
        }
    }

    /** The site's full search results page for [query]. */
    fun webResultsUrl(query: String): String =
        AppConfig.url("search").toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .build()
            .toString()
}