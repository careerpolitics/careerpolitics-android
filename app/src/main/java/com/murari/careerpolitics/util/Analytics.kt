package com.murari.careerpolitics.util

import android.content.Context
import android.os.Bundle
import com.google.firebase.analytics.FirebaseAnalytics

/**
 * Usage statistics (Firebase Analytics): which kinds of pages are used and a few actions. Never names, emails,
 * page text or full URLs; no advertising ID (AndroidManifest). People can switch it off in Settings.
 */
object Analytics {

    private var analytics: FirebaseAnalytics? = null
    private var lastScreen: String? = null

    fun init(context: Context) {
        analytics = FirebaseAnalytics.getInstance(context).apply {
            setAnalyticsCollectionEnabled(AppPreferences.usageStatistics(context))
        }
        setNativeLists(AppPreferences.nativeLists(context))
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        AppPreferences.setUsageStatistics(context, enabled)
        analytics?.setAnalyticsCollectionEnabled(enabled)
    }

    /** A web page was shown: logged as its kind ([pageType]), once per change. */
    fun page(path: String) {
        val type = pageType(path)
        if (type == lastScreen) return
        val previous = lastScreen
        lastScreen = type
        screen(type)
        // A finished test shows its result next
        if (previous == "mock_test" && type == "mock_result") event("mock_test_submit")
        if (type == "mock_test" && previous != "mock_test") event("mock_test_open")
    }

    /** A native screen (search, settings, PDF viewer). */
    fun screen(name: String) {
        analytics?.logEvent(FirebaseAnalytics.Event.SCREEN_VIEW, Bundle().apply {
            putString(FirebaseAnalytics.Param.SCREEN_NAME, name)
            putString(FirebaseAnalytics.Param.SCREEN_CLASS, if (name.startsWith("native_")) "Native" else "WebView")
        })
    }

    fun event(name: String, vararg params: Pair<String, String>) {
        analytics?.logEvent(name, Bundle().apply { params.forEach { (key, value) -> putString(key, value.take(100)) } })
    }

    fun setSignedIn(signedIn: Boolean) {
        analytics?.setUserProperty("signed_in", signedIn.toString())
    }

    fun setTheme(theme: String) {
        analytics?.setUserProperty("theme", theme)
    }

    /** Native or web Jobs and Mock tests lists: time in the tab, jobs opened and saves compared between the two. */
    fun setNativeLists(enabled: Boolean) {
        analytics?.setUserProperty("native_lists", enabled.toString())
    }

    /** The kind of site page for a URL path (no slugs or ids in the statistics). */
    fun pageType(path: String): String {
        val parts = path.trim('/').split('/').filter { it.isNotEmpty() }
        return when {
            parts.isEmpty() -> "feed"
            parts[0] == "jobs" -> when {
                parts.size == 1 -> "jobs"
                parts[1] == "new" || parts.getOrNull(2) == "edit" -> "job_form"
                else -> "job"
            }
            parts[0] == "mock_exams" -> when {
                parts.size == 1 -> "mock_exams"
                parts[1] == "dashboard" -> "mock_dashboard"
                parts.getOrNull(2) == "attempts" && parts.getOrNull(4) == "results" -> "mock_result"
                parts.getOrNull(2) == "attempts" -> "mock_test"
                else -> "mock_exam"
            }
            parts[0] == "t" -> "tag"
            parts[0] == "readinglist" -> "reading_list"
            parts[0] == "notifications" -> "notifications"
            parts[0] == "search" -> "search"
            parts[0] == "settings" -> "settings"
            parts[0] == "new" || parts.lastOrNull() == "edit" -> "editor"
            parts[0] in AUTH_PAGES -> "sign_in"
            parts[0] in SITE_PAGES -> parts[0].replace('-', '_')
            parts.size == 1 -> "profile"
            parts.size == 2 -> "article"
            else -> "other"
        }
    }

    private val AUTH_PAGES = setOf("enter", "users", "signout_confirm", "magic_links")
    private val SITE_PAGES = setOf("about", "privacy", "terms", "code-of-conduct", "faq", "contact")
}
