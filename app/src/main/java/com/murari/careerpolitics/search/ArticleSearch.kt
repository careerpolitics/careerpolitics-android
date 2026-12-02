package com.murari.careerpolitics.search

import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.util.network.ApiClient
import com.murari.careerpolitics.util.optStringOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject

data class ArticleResult(
    val title: String,
    val url: String,
    val author: String?,
    val readingTimeMinutes: Int?,
    val tags: List<String>,
    /** A job post or a mock test (shown above the posts); [author] is then the organisation / the test's facts. */
    val kind: Kind = Kind.POST,
    /** Jobs: the status chip's text ("Closes in 4 days", "Result out"). */
    val status: String? = null
) {
    enum class Kind { JOB, MOCK_TEST, POST }

    val isJob: Boolean get() = kind == Kind.JOB
}

/**
 * Live search for the native search screen: the top matching jobs, then posts, via the platform's
 * `GET /search/feed_content?search_fields=…` (Postgres search, `{"result": [...]}`).
 * Returns an empty list when the site uses Algolia (that endpoint is then blank) — the search
 * screen always offers the full web results page as well.
 */
object ArticleSearch {

    private const val PAGE_SIZE = 20
    private const val JOBS_SHOWN = 3
    private const val MOCK_TESTS_SHOWN = 2

    suspend fun search(query: String): List<ArticleResult> = withContext(Dispatchers.IO) {
        coroutineScope {
            // Jobs are a bonus: a failure there doesn't fail the search
            val jobs = async { runCatching { fetch(query, "JobPost", JOBS_SHOWN) }.getOrNull()?.let(::parseJobs).orEmpty() }
            val tests = async {
                runCatching { fetch(query, "MockExamTemplate", MOCK_TESTS_SHOWN) }.getOrNull()?.let(::parseMockTests).orEmpty()
            }
            val articles = async { fetch(query, null, PAGE_SIZE)?.let(::parse).orEmpty() }
            jobs.await() + tests.await() + articles.await()
        }
    }

    private fun fetch(query: String, className: String?, perPage: Int): String? {
        val url = AppConfig.url("search/feed_content").toHttpUrl().newBuilder()
            .addQueryParameter("search_fields", query)
            .addQueryParameter("per_page", perPage.toString())
            .addQueryParameter("page", "0")
            .apply { className?.let { addQueryParameter("class_name", it) } }
            .build()
        val response = ApiClient.get(url.toString())
        if (!response.isSuccess) {
            if (className == null) error("Search failed (${response.code})")
            return null
        }
        return response.body
    }

    /** Job results (Search::JobPost): title, path, organization_name. */
    fun parseJobs(json: String): List<ArticleResult> {
        val items = JSONObject(json).optJSONArray("result") ?: return emptyList()
        return (0 until items.length()).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            val title = item.optStringOrNull("title")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val path = item.optStringOrNull("path")?.takeIf { it.startsWith("/jobs/") } ?: return@mapNotNull null
            ArticleResult(
                title = title,
                url = AppConfig.url(path),
                author = item.optStringOrNull("organization_name"),
                readingTimeMinutes = null,
                tags = emptyList(),
                kind = ArticleResult.Kind.JOB,
                status = item.optStringOrNull("status_text")
            )
        }
    }

    /** Mock test results (Search::MockExam): title, path, questions, minutes, tag. */
    fun parseMockTests(json: String): List<ArticleResult> {
        val items = JSONObject(json).optJSONArray("result") ?: return emptyList()
        return (0 until items.length()).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            val title = item.optStringOrNull("title")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val path = item.optStringOrNull("path")?.takeIf { it.startsWith("/mock_exams/") } ?: return@mapNotNull null
            val questions = item.optInt("total_questions", 0)
            val minutes = item.optInt("duration_minutes", 0)
            ArticleResult(
                title = title,
                url = AppConfig.url(path),
                author = listOfNotNull(
                    questions.takeIf { it > 0 }?.let { "$it questions" },
                    minutes.takeIf { it > 0 }?.let { "$it min" }
                ).joinToString(" · ").ifEmpty { null },
                readingTimeMinutes = null,
                tags = listOfNotNull(item.optStringOrNull("tag_name")),
                kind = ArticleResult.Kind.MOCK_TEST
            )
        }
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
