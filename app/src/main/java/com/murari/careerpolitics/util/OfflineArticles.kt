
package com.murari.careerpolitics.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.core.content.edit
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.util.network.ApiClient
import com.murari.careerpolitics.work.SavedJobPdfsWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Offline reading: the latest [MAX_ARTICLES] articles of the signed-in user's Reading List are
 * saved as copies of the website pages (web archives, see [PageSaver]) while the app is open on
 * Wi-Fi, and the Reading List page itself is refreshed in the WebView cache. Offline, the Reading
 * List tab opens from the cache and an article that doesn't load opens from its saved copy.
 */
object OfflineArticles {

    const val MAX_ARTICLES = 50

    data class Article(
        /** Site path, e.g. `/the_cp_team/upsc-prelims-strategy-1a2b` (also the key). */
        val path: String,
        val title: String,
        val author: String,
        val readingTimeMinutes: Int,
        /** When the copy was saved, or `null` if it isn't saved yet. */
        val savedAt: Long? = null
    ) {
        val isSaved: Boolean get() = savedAt != null
    }

    private const val LOG_TAG = "OfflineArticles"
    private const val DIR = "offline_articles"
    private const val INDEX_FILE = "index.json"
    private const val PREFS = "offline_articles"
    private const val KEY_LAST_SYNC = "last_sync"
    private const val SYNC_INTERVAL_MS = 6 * 60 * 60 * 1000L
    private const val RESAVE_AFTER_MS = 3 * 24 * 60 * 60 * 1000L
    private const val MAX_STORAGE_BYTES = 100L * 1024 * 1024

    /** Platform searchableItemList.js / readingList.jsx: newest first, unarchived only */
    private const val READING_LIST_PATH =
        "search/reactions?page=0&per_page=$MAX_ARTICLES&status%5B%5D=valid&status%5B%5D=confirmed"

    private const val READING_LIST_PAGE_PATH = "readinglist"
    // Saved jobs that are still current, with their official PDFs (platform JobPostsController#saved)
    private const val SAVED_JOBS_PATH = "jobs/saved.json"

    private val syncLock = Mutex()


    /** `file:` URL of the saved copy of [path], or `null` if there's none. */
    fun savedCopyUrl(context: Context, path: String): String? =
        fileFor(context, path)
            .takeIf { it.isFile && it.length() > 0 }
            ?.let { Uri.fromFile(it).toString() }

    /** Whether [url] is one of the saved copies (shown with the "saved copy" offline bar). */
    fun isSavedCopy(context: Context, url: String?): Boolean =
        url != null && url.startsWith(Uri.fromFile(dir(context)).toString())

    /** Deletes every saved copy (change of user, "Clear cache" in Settings). */
    fun clear(context: Context) {
        dir(context).deleteRecursively()
        prefs(context).edit { remove(KEY_LAST_SYNC) }
    }

    /**
     * Saves new Reading List articles and removes old ones, when due: signed in, on an unmetered
     * (Wi-Fi) network, and at most every few hours unless [force]d.
     * Call from the main thread (page saving uses a WebView).
     */
    suspend fun syncIfDue(context: Context, force: Boolean = false) {
        val app = context.applicationContext
        val userId = UserSession.userId(app) ?: return
        if (!isOnWifi(app)) return

        val lastSync = prefs(app).getLong(KEY_LAST_SYNC, 0L)
        if (!force && System.currentTimeMillis() - lastSync < SYNC_INTERVAL_MS) return
        if (!syncLock.tryLock()) return

        try {
            sync(app, userId)
        } finally {
            syncLock.unlock()
        }
    }

    private suspend fun sync(context: Context, userId: String) {
        val articles = withContext(Dispatchers.IO) { fetchReadingList() } ?: return
        // Saved jobs share the Reading List: their pages are saved the same way (after the posts)
        val savedJobs = withContext(Dispatchers.IO) { fetchSavedJobs() }
        val latest = (articles + savedJobs.map { it.first }).distinctBy { it.path }
        if (!stillWanted(context, userId)) return

        // Drop copies that fell out of the latest list and leftovers of interrupted saves; keep the rest
        var current = withContext(Dispatchers.IO) {
            dir(context).listFiles { file -> file.name.endsWith(".tmp") }?.forEach { it.delete() }
            val previous = readIndex(context).associateBy { it.path }
            val keep = latest.map { it.path }.toSet()
            previous.keys.filterNot(keep::contains).forEach { fileFor(context, it).delete() }
            latest.map { article ->
                val saved = previous[article.path]?.savedAt?.takeIf { fileFor(context, article.path).isFile }
                article.copy(savedAt = saved)
            }.also { writeIndex(context, it) }
        }

        // New articles first, then copies old enough to have new comments or edits
        val now = System.currentTimeMillis()
        val toSave = current.filterNot { it.isSaved } +
            current.filter { it.isSaved && now - it.savedAt!! > RESAVE_AFTER_MS }.sortedBy { it.savedAt }
        var completed = true
        val saver = PageSaver(context)
        try {
            for (article in toSave) {
                if (!stillWanted(context, userId) || !isOnWifi(context)) {
                    completed = false
                    break
                }
                // Over the storage limit: make room by dropping the copy furthest down the list, if it's
                // further down than this one; otherwise the newer ones already fill it
                val position = current.indexOfFirst { it.path == article.path }
                current = withContext(Dispatchers.IO) { makeRoom(context, current, position) } ?: break

                val file = fileFor(context, article.path)
                if (!saver.save(AppConfig.url(article.path), file)) continue
                if (!stillWanted(context, userId)) {
                    // Signed out while saving: don't keep it
                    file.delete()
                    completed = false
                    break
                }
                val savedAt = System.currentTimeMillis()
                current = current.map { if (it.path == article.path) it.copy(savedAt = savedAt) else it }
                val snapshot = current
                withContext(Dispatchers.IO) { writeIndex(context, snapshot) }
            }

            // The saved jobs' official PDFs: SavedJobPdfsWorker, which also runs while the app is closed
            if (savedJobs.any { it.second.isNotEmpty() }) SavedJobPdfsWorker.schedule(context)

            // Last, so the articles don't push them out of the small WebView cache: the Reading List page
            // and the home feed, which open from the cache when offline
            if (stillWanted(context, userId) && isOnWifi(context)) {
                saver.warmUp(AppConfig.url(READING_LIST_PAGE_PATH))
                saver.warmUp(AppConfig.baseUrl)
            }
        } finally {
            saver.destroy()
        }
        // Only a finished sync counts: an interrupted one (signed out, off Wi-Fi, app closed) runs again
        if (completed && stillWanted(context, userId)) prefs(context).edit { putLong(KEY_LAST_SYNC, System.currentTimeMillis()) }
    }

    /**
     * Frees space for the article at [position] (0 = newest) when the copies use more than
     * [MAX_STORAGE_BYTES], by deleting the copies furthest down the list (but only below [position]).
     * @return the updated list, or `null` if there's no room for this one.
     */
    private fun makeRoom(context: Context, articles: List<Article>, position: Int): List<Article>? {
        var current = articles
        while (usageBytes(context) >= MAX_STORAGE_BYTES) {
            val victim = current.withIndex().lastOrNull { (index, it) -> it.isSaved && index > position } ?: return null
            fileFor(context, victim.value.path).delete()
            current = current.map { if (it.path == victim.value.path) it.copy(savedAt = null) else it }
            writeIndex(context, current)
        }
        return current
    }

    private fun usageBytes(context: Context): Long =
        dir(context).listFiles { file -> file.name.endsWith(".mht") }?.sumOf { it.length() } ?: 0L

    // Signed out or switched account while saving: stop, keep nothing
    private fun stillWanted(context: Context, userId: String): Boolean =
        UserSession.userId(context) == userId

    private fun fetchReadingList(): List<Article>? = try {
        // Signed in through the cookies ApiClient shares with the WebView
        val response = ApiClient.get(AppConfig.url(READING_LIST_PATH))
        if (response.isSuccess) parseReadingList(response.body) else null
    } catch (e: Exception) {
        Logger.w(LOG_TAG, "Couldn't load the Reading List", e)
        null
    }

    /** The official PDF links of the saved jobs that are still current, or null if they couldn't be read. Blocking. */
    fun savedJobPdfUrls(): List<String>? = try {
        val response = ApiClient.get(AppConfig.url(SAVED_JOBS_PATH))
        if (response.isSuccess) parseSavedJobs(response.body).flatMap { it.second }.distinct() else null
    } catch (e: Exception) {
        Logger.w(LOG_TAG, "Couldn't load the saved jobs: ${e.javaClass.simpleName}")
        null
    }

    /** Saved jobs as Reading List entries, each with its PDF links; empty on any failure (older site, offline). */
    private fun fetchSavedJobs(): List<Pair<Article, List<String>>> = try {
        val response = ApiClient.get(AppConfig.url(SAVED_JOBS_PATH))
        if (response.isSuccess) parseSavedJobs(response.body) else emptyList()
    } catch (e: Exception) {
        Logger.w(LOG_TAG, "Couldn't load the saved jobs: ${e.javaClass.simpleName}")
        emptyList()
    }

    /** `[{"path": "/jobs/…", "title", "organization", "pdf_urls": ["https://…pdf"]}]` */
    internal fun parseSavedJobs(json: String): List<Pair<Article, List<String>>> {
        val items = org.json.JSONArray(json)
        return (0 until items.length()).mapNotNull { i ->
            val job = items.optJSONObject(i) ?: return@mapNotNull null
            val path = job.optString("path").takeIf { it.startsWith("/jobs/") } ?: return@mapNotNull null
            val pdfs = job.optJSONArray("pdf_urls")?.let { array ->
                (0 until array.length()).map(array::optString).filter { it.startsWith("https://") }
            }.orEmpty()
            Article(path = path, title = job.optString("title").ifBlank { path },
                    author = job.optString("organization"), readingTimeMinutes = 1) to pdfs
        }
    }

    /**
     * `{"result": [{"reactable": {"path", "title", "reading_time", "user": {"name"}}}], "total"}`
     */
    internal fun parseReadingList(json: String): List<Article> {
        val items = JSONObject(json).optJSONArray("result") ?: return emptyList()

        return (0 until items.length()).mapNotNull { i ->
            val article = items.optJSONObject(i)?.optJSONObject("reactable")
                ?: return@mapNotNull null

            val path = article.optString("path")
                .takeIf { it.startsWith("/") }
                ?: return@mapNotNull null

            Article(
                path = path,
                title = article.optString("title").ifBlank { path },
                author = article.optJSONObject("user")?.optString("name").orEmpty(),
                readingTimeMinutes = article.optInt("reading_time", 1).coerceAtLeast(1)
            )
        }.distinctBy { it.path }.take(MAX_ARTICLES)
    }

    private fun isOnWifi(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false

        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false)
            ?: return false

        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    // ------------------------------------------------------------------
    // Storage: <files>/offline_articles/<sha1(path)>.mht + index.json
    // ------------------------------------------------------------------

    private fun dir(context: Context) = File(context.filesDir, DIR)

    private fun fileFor(context: Context, path: String): File {
        val hash = MessageDigest.getInstance("SHA-1")
            .digest(path.toByteArray())
            .joinToString("") { "%02x".format(it) }

        return File(dir(context), "$hash.mht")
    }

    private fun readIndex(context: Context): List<Article> = try {
        val file = File(dir(context), INDEX_FILE)

        if (!file.isFile) {
            emptyList()
        } else {
            val array = JSONArray(file.readText())

            (0 until array.length()).map { i ->
                val item = array.getJSONObject(i)

                Article(
                    path = item.getString("path"),
                    title = item.getString("title"),
                    author = item.optString("author"),
                    readingTimeMinutes = item.optInt("readingTime", 1),
                    savedAt = item.optLong("savedAt", 0L).takeIf { it > 0L }
                )
            }
        }
    } catch (e: Exception) {
        Logger.w(LOG_TAG, "Unreadable offline index", e)
        emptyList()
    }

    private fun writeIndex(context: Context, articles: List<Article>) {
        val array = JSONArray()

        articles.forEach {
            array.put(
                JSONObject()
                    .put("path", it.path)
                    .put("title", it.title)
                    .put("author", it.author)
                    .put("readingTime", it.readingTimeMinutes)
                    .put("savedAt", it.savedAt ?: 0L)
            )
        }

        val dir = dir(context).apply { mkdirs() }
        val tmp = File(dir, "$INDEX_FILE.tmp")

        tmp.writeText(array.toString())
        tmp.renameTo(File(dir, INDEX_FILE))
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
