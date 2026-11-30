package com.murari.careerpolitics.util

import android.content.Context
import androidx.core.content.edit
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.util.network.ApiClient
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/**
 * The site's sidebar links (Home, Jobs, Tags, … and the "Other" section), as managed in the
 * site's admin. Read from the same HTML fragment the web's mobile menu loads
 * (`/async_info/navigation_links`), so the app shows exactly what the web shows and new links
 * appear without an app update. The last list is kept for offline use.
 */
object NavigationLinks {

    enum class Section { MAIN, OTHER }

    data class Link(val name: String, val url: String, val section: Section)

    private const val LOG_TAG = "NavigationLinks"
    private const val PREFS = "navigation_links"
    private const val KEY_LINKS = "links"
    private const val PATH = "async_info/navigation_links"

    // Until the site's list has been fetched once
    private val DEFAULTS = listOf(
        "Podcasts" to "pod", "Tags" to "tags", "Videos" to "videos", "Trends" to "trending"
    ).map { (name, path) -> Link(name, AppConfig.url(path), Section.MAIN) } + listOf(
        "Code of Conduct" to "code-of-conduct", "Privacy Policy" to "privacy", "Terms of Use" to "terms"
    ).map { (name, path) -> Link(name, AppConfig.url(path), Section.OTHER) }

    fun cached(context: Context): List<Link> =
        prefs(context).getString(KEY_LINKS, null)?.let(::fromJson)?.takeIf { it.isNotEmpty() } ?: DEFAULTS

    /**
     * Fetches the current list (signed-in-only links need the session cookies, which ApiClient
     * shares with the WebView). Blocking: call from a background thread.
     * @return `true` if the list changed.
     */
    fun refresh(context: Context): Boolean {
        val response = try {
            ApiClient.get(AppConfig.url(PATH), mapOf("Accept" to "text/html"))
        } catch (e: Exception) {
            Logger.w(LOG_TAG, "Couldn't load navigation links", e)
            return false
        }
        if (!response.isSuccess) return false
        val links = parse(response.body, AppConfig.baseUrl).takeIf { it.isNotEmpty() } ?: return false
        val json = toJson(links)
        if (json == prefs(context).getString(KEY_LINKS, null)) return false
        prefs(context).edit { putString(KEY_LINKS, json) }
        return true
    }

    /** URL of the link called [name] (e.g. "Jobs"), or [fallbackPath] if the site has none. */
    fun urlFor(links: List<Link>, name: String, fallbackPath: String): String =
        links.firstOrNull { it.name.equals(name, ignoreCase = true) }?.url ?: AppConfig.url(fallbackPath)

    // ------------------------------------------------------------------
    // Parsing (platform layouts/_main_nav + _sidebar_nav_link)
    // ------------------------------------------------------------------

    private val ANCHOR = Regex(
        """<a\s+href="([^"]*)"\s+class="sidebar-navigation-link\b[^"]*"[^>]*>(.*?)</a>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    private val SVG = Regex("""<svg\b.*?</svg>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val TAG = Regex("""<[^>]+>""")
    private val SPACES = Regex("""\s+""")

    /** Links in page order; the ones after the "Other" heading are [Section.OTHER]. */
    internal fun parse(html: String, baseUrl: String): List<Link> {
        val otherStart = html.indexOf("other-navigation-links").takeIf { it >= 0 } ?: html.length
        return ANCHOR.findAll(html).mapNotNull { match ->
            val url = resolve(baseUrl, decodeEntities(match.groupValues[1]).trim()) ?: return@mapNotNull null
            // The menu also has a search button; the app has its own search
            if (URI(url).path?.trimEnd('/') == "/search") return@mapNotNull null
            val name = textOf(match.groupValues[2]).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            Link(name, url, if (match.range.first > otherStart) Section.OTHER else Section.MAIN)
        }.distinctBy { it.url }.toList()
    }

    // The link's icon is an inline SVG (whose <title> is text too) or an <img>: keep only the name
    private fun textOf(innerHtml: String): String =
        decodeEntities(innerHtml.replace(SVG, " ").replace(TAG, " ")).replace(SPACES, " ").trim()

    private fun resolve(baseUrl: String, href: String): String? {
        if (href.isEmpty() || href.startsWith("#")) return null
        return try {
            val uri = URI(baseUrl).resolve(href)
            uri.toString().takeIf { uri.scheme.equals("https", true) || uri.scheme.equals("http", true) }
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun decodeEntities(text: String): String = text
        .replace("&nbsp;", " ")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&#x27;", "'")
        .replace("&amp;", "&")

    private fun toJson(links: List<Link>): String = JSONArray().apply {
        links.forEach { put(JSONObject().put("name", it.name).put("url", it.url).put("section", it.section.name)) }
    }.toString()

    private fun fromJson(json: String): List<Link>? = try {
        val array = JSONArray(json)
        (0 until array.length()).map { i ->
            val item = array.getJSONObject(i)
            Link(item.getString("name"), item.getString("url"), Section.valueOf(item.getString("section")))
        }
    } catch (e: Exception) {
        null
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}