package com.murari.careerpolitics.ui.shell

import androidx.activity.ComponentActivity
import com.google.android.material.navigation.NavigationBarView
import com.murari.careerpolitics.R
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.databinding.ActivityMainBinding
import com.murari.careerpolitics.ui.shell.ShellRoutes.Tab
import com.murari.careerpolitics.util.Analytics
import com.murari.careerpolitics.util.NavigationLinks
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The bottom tabs: Home, Reading List, Post (the editor: a focused page, so no tab stays selected), Mock tests and
 * Jobs. The Mock tests and Jobs tabs follow the site's own links ([links]: an admin can move them), and show as
 * native lists when [nativeLists] handles them; otherwise they're the site's pages, and come back where you were
 * (filters, a job page), like other apps' tabs.
 *
 * [openPage]: a URL in the WebView (hiding a native list); [scrollPageToTop]: the page, smoothly.
 */
class ShellTabs(
    private val activity: ComponentActivity,
    private val binding: () -> ActivityMainBinding?,
    private val nativeLists: () -> NativeLists,
    private val openPage: (url: String) -> Unit,
    private val scrollPageToTop: () -> Unit
) {

    /** The site's sidebar links (the Mock tests and Jobs tabs' pages, and the drawer). */
    var links: List<NavigationLinks.Link> = emptyList()

    // Set while the selection follows the current page, so it doesn't navigate
    private var syncing = false

    // The last page seen in the Jobs / Mock tests tabs (as web pages)
    private val lastUrl = mutableMapOf<Tab, String>()

    fun mockExamsPath() = ShellRoutes.pathOf(rootUrl(Tab.MOCK_EXAMS))

    fun jobsPath() = ShellRoutes.pathOf(rootUrl(Tab.JOBS))

    /** The tabs' own pages (the drawer leaves them out). */
    fun paths(): Set<String> = setOf("", ShellRoutes.READING_LIST_PATH, mockExamsPath(), jobsPath())

    fun rootUrl(tab: Tab): String = when (tab) {
        Tab.HOME -> AppConfig.baseUrl
        Tab.READING_LIST -> AppConfig.url(ShellRoutes.READING_LIST_PATH)
        Tab.MOCK_EXAMS -> NavigationLinks.urlFor(links, "Mock Exams", "mock_exams")
        Tab.JOBS -> NavigationLinks.urlFor(links, "Jobs", "jobs")
    }

    fun attach() {
        val bottomNav = binding()?.bottomNav ?: return
        // Very large font sizes: five labels don't fit under the icons, so only the selected tab keeps its label
        // (the others keep their content description). A font change recreates the activity.
        if (activity.resources.configuration.fontScale >= LARGE_FONT_SCALE) {
            bottomNav.labelVisibilityMode = NavigationBarView.LABEL_VISIBILITY_SELECTED
        }
        bottomNav.setOnItemSelectedListener { item ->
            if (syncing) return@setOnItemSelectedListener true
            Analytics.event("tab_select", "tab" to activity.resources.getResourceEntryName(item.itemId).removePrefix("nav_"))
            // The editor is a focused page (no tabs), so the selection stays where it was
            if (item.itemId == R.id.nav_post) {
                openPage(AppConfig.url("new"))
                return@setOnItemSelectedListener false
            }
            val tab = tabFor(item.itemId) ?: return@setOnItemSelectedListener false
            if (!nativeLists().show(tab)) {
                // Offline the Reading List opens from the cache (kept fresh by OfflineArticles), like any page
                openPage(lastUrl[tab] ?: rootUrl(tab))
            }
            true
        }
        bottomNav.setOnItemReselectedListener { item ->
            val tab = tabFor(item.itemId) ?: return@setOnItemReselectedListener
            if (nativeLists().shown == tab) return@setOnItemReselectedListener nativeLists().reselected()
            // A native list's tab while one of its pages shows: back to the list
            if (nativeLists().canGoBackToList()) return@setOnItemReselectedListener nativeLists().backToList()
            if (nativeLists().show(tab)) return@setOnItemReselectedListener
            val url = binding()?.webView?.url.orEmpty()
            // On the tab's own page: to the top; on one of its pages (a job, a result): back to the tab's page
            val onTabRoot = AppConfig.isValidAppUrl(url) && ShellRoutes.pathOf(url) == ShellRoutes.pathOf(rootUrl(tab))
            lastUrl.remove(tab)
            if (onTabRoot) scrollPageToTop() else openPage(rootUrl(tab))
        }
    }

    /**
     * A tab's own list, opened from anywhere (the drawer, a test's way out): shown natively when it can be.
     * @return true if [url] is one and its native list now shows.
     */
    fun showNativeListFor(url: String): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        if (!AppConfig.isValidAppUrl(url) || parsed.querySize > 0) return false
        val tab = when (ShellRoutes.pathOf(url)) {
            jobsPath() -> Tab.JOBS
            mockExamsPath() -> Tab.MOCK_EXAMS
            else -> return false
        }
        return nativeLists().show(tab)
    }

    /** Highlights the tab for what shows: a native list, or the page (other pages keep the tab you came from). */
    fun syncWithPage() {
        val tab = nativeLists().shown ?: tabForPage() ?: return
        val itemId = itemIdFor(tab)
        val bottomNav = binding()?.bottomNav ?: return
        if (bottomNav.selectedItemId != itemId) {
            syncing = true
            bottomNav.selectedItemId = itemId
            syncing = false
        }
    }

    private fun tabForPage(): Tab? {
        val url = binding()?.webView?.url?.takeIf { AppConfig.isValidAppUrl(it) } ?: return null
        val tab = ShellRoutes.tabFor(ShellRoutes.pathOf(url), mockExamsPath(), jobsPath()) ?: return null
        // Remembered for coming back to this tab (not a test in progress: that's resumed from the list)
        if (tab == Tab.JOBS || tab == Tab.MOCK_EXAMS) {
            if (ShellRoutes.isMockTestUrl(url)) lastUrl.remove(tab) else lastUrl[tab] = url
        }
        return tab
    }

    private fun tabFor(itemId: Int): Tab? = when (itemId) {
        R.id.nav_home -> Tab.HOME
        R.id.nav_reading_list -> Tab.READING_LIST
        R.id.nav_mock_exams -> Tab.MOCK_EXAMS
        R.id.nav_jobs -> Tab.JOBS
        else -> null
    }

    private fun itemIdFor(tab: Tab): Int = when (tab) {
        Tab.HOME -> R.id.nav_home
        Tab.READING_LIST -> R.id.nav_reading_list
        Tab.MOCK_EXAMS -> R.id.nav_mock_exams
        Tab.JOBS -> R.id.nav_jobs
    }

    private companion object {
        const val LARGE_FONT_SCALE = 1.6f
    }
}
