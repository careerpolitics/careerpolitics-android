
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
 * appear without an app update. For signed-out visitors the fragment also has the site's sign-up
 * prompt ([AuthPrompt]), whose texts are set in the site's admin too. The last ones are kept for
 * offline use.
 */
object NavigationLinks {

    enum class Section { MAIN, OTHER }

    data class Link(val name: String, val url: String, val section: Section)

    /** The site's sign-up prompt (platform shared/_auth_widget): community title, tagline, buttons. */
    data class AuthPrompt(
        val title: String,
        val tagline: String?,
        val createAccountLabel: String,
        val createAccountUrl: String,
        val logInLabel: String,
        val logInUrl: String
    )

    private const val LOG_TAG = "NavigationLinks"
    private const val PREFS = "navigation_links"
    private const val KEY_LINKS = "links"
    private const val KEY_AUTH_PROMPT = "auth_prompt"
    private const val PATH = "async_info/navigation_links"

    // Until the site's list has been fetched once
    private val DEFAULTS = listOf(
        "Podcasts" to "pod", "Tags" to "tags", "Videos" to "videos", "Trends" to "trending"
    ).map { (name, path) -> Link(name, AppConfig.url(path), Section.MAIN) } + listOf(
        "Code of Conduct" to "code-of-conduct", "Privacy Policy" to "privacy", "Terms of Use" to "terms"
    ).map { (name, path) -> Link(name, AppConfig.url(path), Section.OTHER) }

    fun cached(context: Context): List<Link> =
        prefs(context).getString(KEY_LINKS, null)?.let(::fromJson)?.takeIf { it.isNotEmpty() } ?: DEFAULTS

    /** The last sign-up prompt the site showed, or `null` until it has been fetched signed out. */
    fun cachedAuthPrompt(context: Context): AuthPrompt? =
        prefs(context).getString(KEY_AUTH_PROMPT, null)?.let(::authPromptFromJson)

    /**
     * Fetches the current list (signed-in-only links need the session cookies, which ApiClient
     * shares with the WebView) and, when signed out, the sign-up prompt. Blocking: call from a
     * background thread.
     * @return `true` if the list or the prompt changed.
     */
    fun refresh(context: Context): Boolean {
        val response = try {
            ApiClient.get(AppConfig.url(PATH), mapOf("Accept" to "text/html"))
        } catch (e: Exception) {
            Logger.w(LOG_TAG, "Couldn't load navigation links", e)
            return false
        }

        if (!response.isSuccess) return false

        // Signed in, the fragment has no prompt: keep the last one for after signing out
        val promptChanged = parseAuthPrompt(response.body, AppConfig.baseUrl)
            ?.let { saveIfChanged(context, KEY_AUTH_PROMPT, authPromptToJson(it)) } ?: false

        val links = parse(response.body, AppConfig.baseUrl)
            .takeIf { it.isNotEmpty() } ?: return promptChanged

        return saveIfChanged(context, KEY_LINKS, toJson(links)) || promptChanged
    }

    private fun saveIfChanged(context: Context, key: String, json: String): Boolean {
        if (json == prefs(context).getString(key, null)) return false
        prefs(context).edit { putString(key, json) }
        return true
    }

    /** URL of the link called [name] (e.g. "Jobs"), or [fallbackPath] if the site has none. */
    fun urlFor(links: List<Link>, name: String, fallbackPath: String): String =
        links.firstOrNull { it.name.equals(name, ignoreCase = true) }?.url
            ?: AppConfig.url(fallbackPath)

    // ------------------------------------------------------------------
    // Parsing (platform layouts/_main_nav + _sidebar_nav_link)
    // ------------------------------------------------------------------

    private val ANCHOR = Regex(
        """<a\s+href="([^"]*)"\s+class="sidebar-navigation-link\b[^"]*"[^>]*>(.*?)</a>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )

    private val AUTH_TITLE = Regex(
        """<h2\s+class="crayons-subtitle-2\b[^"]*"[^>]*>(.*?)</h2>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )

    private val AUTH_TAGLINE = Regex(
        """<p\s+class="color-base-70\b[^"]*"[^>]*>(.*?)</p>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )

    private val AUTH_CREATE = Regex(
        """<a\s+href="([^"]*)"[^>]*\sclass="c-cta c-cta--branded\b[^"]*"[^>]*>(.*?)</a>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )

    private val AUTH_LOG_IN = Regex(
        """<a\s+href="([^"]*)"\s+class="c-link c-link--block\b[^"]*"[^>]*>(.*?)</a>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )

    private val SVG = Regex(
        """<svg\b.*?</svg>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )

    private val TAG = Regex("""<[^>]+>""")
    private val SPACES = Regex("""\s+""")

    /** Links in page order; the ones after the "Other" heading are [Section.OTHER]. */
    internal fun parse(html: String, baseUrl: String): List<Link> {
        val otherStart = html.indexOf("other-navigation-links").takeIf { it >= 0 }
            ?: html.length

        return ANCHOR.findAll(html).mapNotNull { match ->
            val url = resolve(
                baseUrl,
                decodeEntities(match.groupValues[1]).trim()
            ) ?: return@mapNotNull null

            // The menu also has a search button; the app has its own search
            if (URI(url).path?.trimEnd('/') == "/search") return@mapNotNull null

            val name = textOf(match.groupValues[2])
                .takeIf { it.isNotEmpty() } ?: return@mapNotNull null

            Link(
                name,
                url,
                if (match.range.first > otherStart) Section.OTHER else Section.MAIN
            )
        }.distinctBy { it.url }.toList()
    }

    /** The sign-up prompt, if the fragment has one (signed out) with both buttons. */
    internal fun parseAuthPrompt(html: String, baseUrl: String): AuthPrompt? {
        val create = AUTH_CREATE.find(html) ?: return null
        val widget = html.substring(0, create.range.first)

        // The Log in link follows the Create account button (the menu's links have other classes)
        val logIn = AUTH_LOG_IN.find(html, create.range.last + 1) ?: return null

        val title = AUTH_TITLE.findAll(widget).lastOrNull()
            ?.let { textOf(it.groupValues[1]) }
            ?.takeIf { it.isNotEmpty() } ?: return null

        val tagline = AUTH_TAGLINE.findAll(widget).lastOrNull()
            ?.let { textOf(it.groupValues[1]) }
            ?.takeIf { it.isNotEmpty() }

        return AuthPrompt(
            title = title,
            tagline = tagline,
            createAccountLabel = textOf(create.groupValues[2])
                .takeIf { it.isNotEmpty() } ?: return null,
            createAccountUrl = resolve(
                baseUrl,
                decodeEntities(create.groupValues[1]).trim()
            ) ?: return null,
            logInLabel = textOf(logIn.groupValues[2])
                .takeIf { it.isNotEmpty() } ?: return null,
            logInUrl = resolve(
                baseUrl,
                decodeEntities(logIn.groupValues[1]).trim()
            ) ?: return null
        )
    }

    // The link's icon is an inline SVG (whose <title> is text too) or an <img>: keep only the name
    private fun textOf(innerHtml: String): String =
        decodeEntities(innerHtml.replace(SVG, " ").replace(TAG, " "))
            .replace(SPACES, " ")
            .trim()

    private fun resolve(baseUrl: String, href: String): String? {
        if (href.isEmpty() || href.startsWith("#")) return null

        return try {
            val uri = URI(baseUrl).resolve(href)
            uri.toString().takeIf {
                uri.scheme.equals("https", true) || uri.scheme.equals("http", true)
            }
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
        links.forEach {
            put(
                JSONObject()
                    .put("name", it.name)
                    .put("url", it.url)
                    .put("section", it.section.name)
            )
        }
    }.toString()

    private fun fromJson(json: String): List<Link>? = try {
        val array = JSONArray(json)
        (0 until array.length()).map { i ->
            val item = array.getJSONObject(i)
            Link(
                item.getString("name"),
                item.getString("url"),
                Section.valueOf(item.getString("section"))
            )
        }
    } catch (e: Exception) {
        null
    }

    private fun authPromptToJson(prompt: AuthPrompt): String = JSONObject()
        .put("title", prompt.title)
        .put("tagline", prompt.tagline ?: "")
        .put("createLabel", prompt.createAccountLabel)
        .put("createUrl", prompt.createAccountUrl)
        .put("logInLabel", prompt.logInLabel)
        .put("logInUrl", prompt.logInUrl)
        .toString()

    private fun authPromptFromJson(json: String): AuthPrompt? = try {
        val item = JSONObject(json)
        AuthPrompt(
            title = item.getString("title"),
            tagline = item.optString("tagline").takeIf { it.isNotEmpty() },
            createAccountLabel = item.getString("createLabel"),
            createAccountUrl = item.getString("createUrl"),
            logInLabel = item.getString("logInLabel"),
            logInUrl = item.getString("logInUrl")
        )
    } catch (e: Exception) {
        null
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
