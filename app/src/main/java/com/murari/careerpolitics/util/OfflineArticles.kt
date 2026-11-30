
package com.murari.careerpolitics.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.core.content.edit
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.util.network.ApiClient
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

    /** Platform searchableItemList.js / readingList.jsx: newest first, unarchived only */
    private const val READING_LIST_PATH =
        "search/reactions?page=0&per_page=$MAX_ARTICLES&status%5B%5D=valid&status%5B%5D=confirmed"

    private const val READING_LIST_PAGE_PATH = "readinglist"

    private val syncLock = Mutex()

    /** The latest Reading List articles as of the last sync (saved or not), newest first. */
    fun articles(context: Context): List<Article> = readIndex(context)

    fun savedCount(context: Context): Int = articles(context).count { it.isSaved }

    fun usageBytes(context: Context): Long =
        dir(context).listFiles()?.sumOf { it.length() } ?: 0L

    /** `file:` URL of the saved copy of [path], or `null` if there's none. */
    fun savedCopyUrl(context: Context, path: String): String? =
        fileFor(context, path)
            .takeIf { it.isFile && it.length() > 0 }
            ?.let { Uri.fromFile(it).toString() }

    /** Whether [url] is one of the saved copies (shown with the "saved copy" offline bar). */
    fun isSavedCopy(context: Context, url: String?): Boolean =
        url != null && url.startsWith(Uri.fromFile(dir(context)).toString())

    /** Deletes every saved copy (sign-out). */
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
        val latest = withContext(Dispatchers.IO) { fetchReadingList() } ?: return
        if (!stillWanted(context, userId)) return

        // Drop copies that fell out of the latest list; keep the ones still in it
        var current = withContext(Dispatchers.IO) {
            val previous = readIndex(context).associateBy { it.path }
            val keep = latest.map { it.path }.toSet()

            previous.keys.filterNot(keep::contains).forEach {
                fileFor(context, it).delete()
            }

            latest.map { article ->
                val saved = previous[article.path]?.savedAt
                    ?.takeIf { fileFor(context, article.path).isFile }
                article.copy(savedAt = saved)
            }.also {
                writeIndex(context, it)
            }
        }

        val toSave = current.filterNot { it.isSaved }
        val saver = PageSaver(context)

        try {
            // The Reading List tab opens from the WebView cache when offline
            if (stillWanted(context, userId)) {
                saver.warmUp(AppConfig.url(READING_LIST_PAGE_PATH))
            }

            for (article in toSave) {
                if (!stillWanted(context, userId) || !isOnWifi(context)) break

                if (saver.save(
                        AppConfig.url(article.path),
                        fileFor(context, article.path)
                    )
                ) {
                    val savedAt = System.currentTimeMillis()
                    current = current.map {
                        if (it.path == article.path) it.copy(savedAt = savedAt) else it
                    }

                    val snapshot = current
                    if (stillWanted(context, userId)) {
                        withContext(Dispatchers.IO) {
                            writeIndex(context, snapshot)
                        }
                    }
                }
            }
        } finally {
            saver.destroy()
        }

        if (stillWanted(context, userId)) {
            prefs(context).edit {
                putLong(KEY_LAST_SYNC, System.currentTimeMillis())
            }
        }
    }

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
