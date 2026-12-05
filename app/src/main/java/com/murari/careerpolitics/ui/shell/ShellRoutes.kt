package com.murari.careerpolitics.ui.shell

import com.murari.careerpolitics.config.AppConfig
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Which part of the app frame a site page belongs to: its tab, whether it's a focused page (back arrow and title, no
 * tabs), a mock test in progress or a sign-in page. Plain URL rules (no Android), so they're unit-tested.
 *
 * The Mock tests and Jobs tabs follow the site's own links ([mockExamsPath], [jobsPath]: an admin can move them).
 */
object ShellRoutes {

    enum class Tab { HOME, READING_LIST, MOCK_EXAMS, JOBS }

    /** Focused pages, each with its own title in the app's bar. */
    enum class FocusedPage { CREATE_POST, SUGGEST_JOB, EDIT_JOB, EDIT_POST, SIGN_OUT, MOCK_TEST, CREATE_ACCOUNT, LOG_IN }

    const val READING_LIST_PATH = "/readinglist"
    const val SIGN_OUT_CONFIRM_PATH = "/signout_confirm"

    // The page of a test being taken: /mock_exams/<slug>/attempts/<id> (not its results)
    private val MOCK_TEST_PATH = Regex("^/mock_exams/[^/]+/attempts/[0-9]+$")

    // Sign-in / sign-up pages (platform devise routes): never returned to after signing in
    private val AUTH_PATH_PREFIXES = listOf(
        "/enter",
        "/users/sign_in",
        "/users/sign_up",
        "/users/auth",
        "/users/password",
        "/confirm-email",
        "/sign_out",
        // After signing out, the next person signing in must not end up on the sign-out page
        SIGN_OUT_CONFIRM_PATH,
        "/magic_links"
    )

    /** The URL's path without a trailing slash ("" for the home page, and for anything that isn't http(s)). */
    fun pathOf(url: String?): String = url?.toHttpUrlOrNull()?.encodedPath.orEmpty().trimEnd('/')

    fun isMockTestUrl(url: String?): Boolean =
        url != null && AppConfig.isValidAppUrl(url) && MOCK_TEST_PATH.matches(pathOf(url))

    fun isAuthPath(path: String): Boolean = AUTH_PATH_PREFIXES.any { path.startsWith(it) }

    /** The editor and other forms: no pull-to-refresh there (it would throw away what's typed). Not "/news-…". */
    fun isEditorPath(path: String): Boolean =
        path == "/new" || path.startsWith("/new/") || path.endsWith("/new") || path.endsWith("/edit")

    /** A test's result page (after a test, back skips the finished test). */
    fun isResultPath(path: String): Boolean = path.endsWith("/results")

    /** The tab for the page at [path]: the tab's own page or one below it (not /jobseeker for /jobs). */
    fun tabFor(path: String, mockExamsPath: String, jobsPath: String): Tab? {
        fun under(root: String) = root.isNotEmpty() && (path == root || path.startsWith("$root/"))
        return when {
            path.isEmpty() -> Tab.HOME
            under(READING_LIST_PATH) -> Tab.READING_LIST
            under(mockExamsPath) -> Tab.MOCK_EXAMS
            under(jobsPath) -> Tab.JOBS
            else -> null
        }
    }

    /** The focused page [url] is, or null for an ordinary page (or another site's: the app shows its host). */
    fun focusedPageFor(url: String?, jobsPath: String): FocusedPage? {
        if (url == null || !AppConfig.isValidAppUrl(url)) return null
        val path = pathOf(url)
        return when {
            path == "/new" || path.startsWith("/new/") -> FocusedPage.CREATE_POST
            path == "$jobsPath/new" -> FocusedPage.SUGGEST_JOB
            path.startsWith("$jobsPath/") && path.endsWith("/edit") -> FocusedPage.EDIT_JOB
            path.endsWith("/edit") -> FocusedPage.EDIT_POST
            path == SIGN_OUT_CONFIRM_PATH -> FocusedPage.SIGN_OUT
            isMockTestUrl(url) -> FocusedPage.MOCK_TEST
            path == "/users/sign_up" ||
                (path == "/enter" && url.toHttpUrlOrNull()?.queryParameter("state") == "new-user") ->
                FocusedPage.CREATE_ACCOUNT
            isAuthPath(path) -> FocusedPage.LOG_IN
            else -> null
        }
    }
}
