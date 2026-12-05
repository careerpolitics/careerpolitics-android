package com.murari.careerpolitics.lists

import android.content.Context
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.util.Logger
import com.murari.careerpolitics.util.network.ApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import java.io.File

/**
 * The site's native-list endpoints (`/api/app/…`: app requests only, signed in with the WebView's cookies through
 * [ApiClient]), and the site's own POSTs for saving and alerts (with the list's CSRF token).
 *
 * Each list's last first page is kept on disk ([Cached]): the list opens on it at once, offline too, and asks the
 * server with its ETag (304 when nothing changed).
 */
object AppListsApi {

    /** The server can't give the native list (an older server, a version this app doesn't know): use the web list. */
    class NotAvailable(message: String) : Exception(message)

    /** A page as the server sent it, and whether it's the copy kept on disk (unchanged, or offline). */
    data class Response<T>(val page: T, val fromCache: Boolean)

    /** The last first page of a list, for [filters]. */
    data class Cached(val filters: ListFilters, val etag: String?, val json: String)

    enum class Kind(val path: String, val file: String) {
        JOBS("api/app/jobs", "jobs.json"),
        MOCK_TESTS("api/app/mock_exams", "mock_exams.json")
    }

    private const val LOG_TAG = "AppListsApi"
    private const val CACHE_DIR = "native_lists"
    private const val APP_HEADER = "X-CareerPolitics-App"

    suspend fun jobs(context: Context, filters: ListFilters, cursor: String?): Response<JobsPage> =
        fetch(context, Kind.JOBS, filters, cursor, ListJson::jobsPage)

    suspend fun mockTests(context: Context, filters: ListFilters, cursor: String?): Response<MockTestsPage> =
        fetch(context, Kind.MOCK_TESTS, filters, cursor, ListJson::mockTestsPage)

    suspend fun jobFilterOptions(): JobFilterOptions = withContext(Dispatchers.IO) {
        val response = ApiClient.get(AppConfig.url("api/app/jobs/filters"), appHeaders())
        if (!response.isSuccess) throw failure(response.code)
        ListJson.jobFilterOptions(response.body)
    }

    /** The cached first page of [kind] for [filters], if there is one (no network). */
    fun cached(context: Context, kind: Kind): Cached? = runCatching {
        val file = cacheFile(context, kind).takeIf(File::exists) ?: return null
        val root = JSONObject(file.readText())
        val filters = root.getJSONObject("filters").let { f -> f.keys().asSequence().associateWith { f.getString(it) } }
        Cached(filters, root.optString("etag").ifEmpty { null }, root.getString("json"))
    }.getOrNull()

    /** Signed out or another account: nothing cached may show to the next person (saved, "For you", attempts). */
    fun clearCache(context: Context) {
        File(context.filesDir, CACHE_DIR).deleteRecursively()
    }

    /**
     * Saves or unsaves (a toggle) the job or test at [path] (`/jobs/…`, `/mock_exams/…`).
     * @return the new state, or null if it failed.
     */
    suspend fun toggleSaved(path: String, csrfToken: String): Boolean? = withContext(Dispatchers.IO) {
        if (!ListJson.isSitePath(path)) return@withContext null
        val response = runCatching {
            ApiClient.post(AppConfig.url("$path/save"), JSONObject(), headers = mapOf("X-CSRF-Token" to csrfToken))
        }.getOrNull() ?: return@withContext null
        if (!response.isSuccess) return@withContext null
        ListJson.saved(response.body)
    }

    /** "Get alerts for #tag": follows the tag and turns that kind of push on ([kind]: "jobs" or "mock_tests"). */
    suspend fun turnOnAlerts(tag: String, kind: String, csrfToken: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            ApiClient.post(
                AppConfig.url("tag_alerts"),
                JSONObject().put("tag", tag).put("kind", kind),
                headers = mapOf("X-CSRF-Token" to csrfToken)
            ).isSuccess
        }.getOrDefault(false)
    }

    /**
     * A page of [kind]. The first page goes out with the cached copy's ETag and is cached again; later pages
     * ([cursor]) aren't kept. Offline (or the server failing), the first page comes from the cache when its filters
     * match; otherwise the error is thrown.
     */
    private suspend fun <T> fetch(
        context: Context,
        kind: Kind,
        filters: ListFilters,
        cursor: String?,
        parse: (String) -> T
    ): Response<T> = withContext(Dispatchers.IO) {
        val firstPage = cursor == null
        val cached = if (firstPage) cached(context, kind)?.takeIf { it.filters == filters } else null
        val url = AppConfig.url(kind.path).toHttpUrl().newBuilder().apply {
            filters.forEach { (key, value) -> addQueryParameter(key, value) }
            cursor?.let { addQueryParameter("cursor", it) }
        }.build().toString()
        val headers = appHeaders() + (cached?.etag?.let { mapOf("If-None-Match" to it) } ?: emptyMap())

        val response = try {
            ApiClient.get(url, headers)
        } catch (e: Exception) {
            if (cached != null) return@withContext Response(parse(cached.json), fromCache = true)
            throw e
        }
        when {
            response.isNotModified && cached != null -> Response(parse(cached.json), fromCache = true)
            response.isSuccess -> {
                val page = parse(response.body) // throws UnsupportedVersion before anything is cached
                if (firstPage) save(context, kind, Cached(filters, response.etag, response.body))
                Response(page, fromCache = false)
            }
            // Down or busy for a moment: the last copy, when there is one
            response.code >= 500 || response.code == 429 ->
                cached?.let { Response(parse(it.json), fromCache = true) } ?: throw failure(response.code)
            else -> throw failure(response.code)
        }
    }

    private fun save(context: Context, kind: Kind, cached: Cached) {
        runCatching {
            val file = cacheFile(context, kind)
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(
                JSONObject()
                    .put("filters", JSONObject(cached.filters))
                    .put("etag", cached.etag ?: "")
                    .put("json", cached.json)
                    .toString()
            )
            tmp.renameTo(file)
        }.onFailure { Logger.w(LOG_TAG, "Couldn't keep the list for offline", it) }
    }

    // 404: a server without the endpoint yet; 403: the app check refused it. Either way the web list works.
    private fun failure(code: Int): Exception =
        if (code == 404 || code == 403) NotAvailable("List endpoint answered $code") else Exception("List failed ($code)")

    private fun appHeaders() = mapOf(APP_HEADER to "1")

    private fun cacheFile(context: Context, kind: Kind) = File(File(context.filesDir, CACHE_DIR), kind.file)
}
