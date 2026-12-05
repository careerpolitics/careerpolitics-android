package com.murari.careerpolitics.ui.shell

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.snackbar.Snackbar
import com.murari.careerpolitics.R
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.databinding.ActivityMainBinding
import com.murari.careerpolitics.lists.AppListsApi
import com.murari.careerpolitics.lists.JobCard
import com.murari.careerpolitics.lists.JobFilterOptions
import com.murari.careerpolitics.lists.JobsPage
import com.murari.careerpolitics.lists.ListState
import com.murari.careerpolitics.lists.MockTestsPage
import com.murari.careerpolitics.lists.TagAlerts
import com.murari.careerpolitics.lists.TestCard
import com.murari.careerpolitics.ui.lists.JobsListScreen
import com.murari.careerpolitics.ui.lists.MockTestsListScreen
import com.murari.careerpolitics.ui.lists.SiteBrand
import com.murari.careerpolitics.ui.shell.ShellRoutes.Tab
import com.murari.careerpolitics.ui.theme.CareerPoliticsTheme
import com.murari.careerpolitics.util.AlertPermissionRequest
import com.murari.careerpolitics.util.Analytics
import com.murari.careerpolitics.util.AppPreferences
import com.murari.careerpolitics.util.AppTheme
import com.murari.careerpolitics.util.SiteBrandColors
import com.murari.careerpolitics.util.network.NetworkUtils
import kotlinx.coroutines.launch

/**
 * The Jobs and Mock tests tabs as native lists (Compose, over the page, under the app's bars): instant, keep their
 * place and filters, and open on their last copy offline. Everything else stays web: a card opens its page in the
 * WebView, and back from that page returns to the list where it was.
 *
 * In the page history the list sits on top of the page that was showing when its tab was chosen: back from the list
 * shows that page again, and back from a page opened from the list comes back to the list.
 *
 * Switched off in Settings, or when the server can't give a list (an older server: AppListsApi.NotAvailable), the
 * tab is the site's web list as before.
 *
 * [openPage]: load a URL in the WebView (the list is already hidden); [webListUrl]: the site's list for a tab;
 * [onShownChanged]: the list was shown or hidden ([syncTabs]: whether the tabs should follow the page again).
 */
class NativeLists(
    private val activity: ComponentActivity,
    private val binding: () -> ActivityMainBinding?,
    private val pageBackground: () -> Int,
    private val openPage: (url: String) -> Unit,
    private val webListUrl: (Tab) -> String,
    private val onShownChanged: (syncTabs: Boolean) -> Unit,
    private val askForAlerts: (AlertPermissionRequest) -> Unit,
    private val snackbar: (text: Int, duration: Int) -> Snackbar?
) {

    /** The tab whose native list is showing, or null (the WebView is). */
    var shown: Tab? = null
        private set

    private val unavailable = mutableSetOf<Tab>()

    private val jobs = ListState<JobsPage, JobCard>(
        scope = activity.lifecycleScope,
        load = { filters, cursor -> AppListsApi.jobs(activity, filters, cursor) },
        itemsOf = { it.jobs },
        cursorOf = { it.nextCursor },
        filtersOf = { it.filters },
        keyOf = { it.id }
    )
    private val tests = ListState<MockTestsPage, TestCard>(
        scope = activity.lifecycleScope,
        load = { filters, cursor -> AppListsApi.mockTests(activity, filters, cursor) },
        itemsOf = { it.tests },
        cursorOf = { it.nextCursor },
        filtersOf = { it.filters },
        keyOf = { it.id }
    )

    // Kept here, not in the composition: the place in each list survives switching between the two
    private val jobsScroll = LazyListState()
    private val testsScroll = LazyListState()

    private var jobFilterOptions by mutableStateOf<JobFilterOptions?>(null)
    private var visibleTab by mutableStateOf<Tab?>(null)
    private var topDp by mutableIntStateOf(0)
    private var bottomDp by mutableIntStateOf(0)

    // A page opened from a list: the history entry it got, so back from it returns to the list
    private var openedFrom: Tab? = null
    private var openedAtIndex = -1

    /** Back: from the list to the page under it, or from a page opened from the list back to it. */
    val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (shown != null) hide() else backToList()
        }
    }

    fun attach() {
        binding()?.nativeList?.setContent {
            CareerPoliticsTheme {
                val dark = AppTheme.isNight(activity.resources.configuration)
                val brand = SiteBrandColors.cached(activity, dark)?.background?.let(::Color) ?: SiteBrand
                val background = Color(pageBackground())
                val offline = NetworkUtils.hasNoNetwork(activity)
                when (visibleTab) {
                    Tab.JOBS -> JobsListScreen(
                        state = jobs,
                        listState = jobsScroll,
                        filterOptions = jobFilterOptions,
                        top = topDp.dp,
                        bottom = bottomDp.dp,
                        background = background,
                        brand = brand,
                        offline = offline,
                        onOpen = { path -> open(path) },
                        onToggleSave = ::toggleSave,
                        onTurnOnAlerts = { alerts -> turnOnAlerts(alerts, jobs.page?.signedIn, jobs.page?.csrfToken) },
                        onFiltersOpened = ::loadFilterOptions,
                        onOpenWebList = { fallBackToWeb(Tab.JOBS) }
                    )
                    Tab.MOCK_EXAMS -> MockTestsListScreen(
                        state = tests,
                        listState = testsScroll,
                        top = topDp.dp,
                        bottom = bottomDp.dp,
                        background = background,
                        brand = brand,
                        offline = offline,
                        onOpen = { path -> open(path) },
                        onToggleSave = ::toggleSave,
                        onTurnOnAlerts = { alerts -> turnOnAlerts(alerts, tests.page?.signedIn, tests.page?.csrfToken) },
                        onOpenWebList = { fallBackToWeb(Tab.MOCK_EXAMS) }
                    )
                    else -> Unit
                }
                // An older server: the site's list from now on (this run)
                visibleTab?.let { tab ->
                    if (state(tab).unavailable) LaunchedEffect(tab) { fallBackToWeb(tab) }
                }
            }
        }
    }

    /** Whether [tab] shows as a native list (else the site's list). */
    fun handles(tab: Tab): Boolean =
        (tab == Tab.JOBS || tab == Tab.MOCK_EXAMS) && tab !in unavailable && AppPreferences.nativeLists(activity)

    /** Shows [tab]'s list; false if it isn't a native one. */
    fun show(tab: Tab): Boolean {
        if (!handles(tab)) return false
        val b = binding() ?: return false
        shown = tab
        visibleTab = tab
        openedFrom = null
        b.nativeList.isVisible = true
        state(tab).openIfNeeded()
        if (tab == Tab.JOBS && jobFilterOptions == null) loadFilterOptions()
        Analytics.page(if (tab == Tab.JOBS) "/jobs" else "/mock_exams")
        updateBackCallback()
        onShownChanged(true)
        return true
    }

    /** Back to the page under the list (or another page is about to load: [syncTabs] false). */
    fun hide(syncTabs: Boolean = true) {
        if (shown == null) return
        shown = null
        binding()?.nativeList?.isVisible = false
        updateBackCallback()
        onShownChanged(syncTabs)
    }

    /** Back to the app: a list switched off in Settings meanwhile gives way to the site's. */
    fun onStart() {
        val tab = shown ?: return
        if (!handles(tab)) {
            hide(syncTabs = false)
            openPage(webListUrl(tab))
        }
    }

    /** The tab was tapped again: to the top, or (already there) a refresh. */
    fun reselected() {
        val tab = shown ?: return
        val scroll = if (tab == Tab.JOBS) jobsScroll else testsScroll
        if (scroll.firstVisibleItemIndex == 0 && scroll.firstVisibleItemScrollOffset == 0) {
            state(tab).refresh()
        } else {
            activity.lifecycleScope.launch { scroll.animateScrollToItem(0) }
        }
    }

    /** Room for the app's bars (dp), like the page's. */
    fun setInsets(top: Int, bottom: Int) {
        topDp = top
        bottomDp = bottom
    }

    /** Back online: a list showing its offline copy gets the real one. */
    fun onBackOnline() {
        listOf(jobs, tests).forEach { if (it.fromCache) it.refresh() }
    }

    /** Signed in, out, or another account: nothing loaded or kept may show to the next person. */
    fun userChanged() {
        AppListsApi.clearCache(activity)
        jobs.clear()
        tests.clear()
        shown?.let { state(it).openIfNeeded() }
    }

    /** The page history changed: whether back from the current page returns to a list. */
    fun updateBackCallback() {
        backCallback.isEnabled = shown != null || canGoBackToList()
    }

    /** The current page was opened from a list, so back returns to it. */
    fun canGoBackToList(): Boolean {
        val tab = openedFrom ?: return false
        if (!handles(tab)) return false
        val index = binding()?.webView?.copyBackForwardList()?.currentIndex ?: return false
        if (index < openedAtIndex) openedFrom = null // went back past it some other way
        return index == openedAtIndex
    }

    /** Back from a page opened from the list: the page before it, under the list again. */
    fun backToList() {
        val tab = openedFrom ?: return
        binding()?.webView?.takeIf { it.canGoBack() }?.goBack()
        show(tab)
    }

    fun saveState(outState: Bundle) {
        shown?.let { outState.putString(STATE_SHOWN, it.name) }
    }

    /** After the activity was recreated (dark mode, renderer gone): the list that was showing. */
    fun restoreState(savedInstanceState: Bundle?) {
        val name = savedInstanceState?.getString(STATE_SHOWN) ?: return
        Tab.entries.firstOrNull { it.name == name }?.let(::show)
    }

    private fun state(tab: Tab): ListState<*, *> = if (tab == Tab.JOBS) jobs else tests

    private fun open(path: String) {
        val tab = shown ?: return
        Analytics.event("list_open", "kind" to if (tab == Tab.JOBS) "job" else "mock_test")
        val index = binding()?.webView?.copyBackForwardList()?.currentIndex ?: -1
        hide(syncTabs = false)
        openPage(AppConfig.url(path))
        openedFrom = tab
        openedAtIndex = index + 1
    }

    private fun toggleSave(job: JobCard) =
        toggleSave(jobs.page?.signedIn, jobs.page?.csrfToken, job.path, job.saved, "job") { saved ->
            jobs.updateItem(job.id) { it.copy(saved = saved) }
        }

    private fun toggleSave(test: TestCard) =
        toggleSave(tests.page?.signedIn, tests.page?.csrfToken, test.path, test.saved, "mock_test") { saved ->
            tests.updateItem(test.id) { it.copy(saved = saved) }
        }

    /** Shown at once; put back if the site refused. Signed out: the site's sign-in first. */
    private fun toggleSave(
        signedIn: Boolean?,
        csrfToken: String?,
        path: String,
        saved: Boolean,
        kind: String,
        display: (saved: Boolean) -> Unit
    ) {
        if (signedIn != true || csrfToken == null) return signIn()
        display(!saved)
        Analytics.event("list_save", "kind" to kind, "saved" to (!saved).toString())
        activity.lifecycleScope.launch {
            val result = AppListsApi.toggleSaved(path, csrfToken)
            if (result == null) {
                display(saved)
                snackbar(R.string.list_save_failed, Snackbar.LENGTH_SHORT)?.show()
            } else if (result == saved) {
                display(result)
            }
        }
    }

    private fun turnOnAlerts(alerts: TagAlerts, signedIn: Boolean?, csrfToken: String?) {
        if (signedIn != true || csrfToken == null) return signIn()
        val tab = shown ?: return
        activity.lifecycleScope.launch {
            if (AppListsApi.turnOnAlerts(alerts.tag, alerts.kind, csrfToken)) {
                val kind = if (alerts.kind == "mock_tests") AlertPermissionRequest.Kind.MOCK_TESTS else AlertPermissionRequest.Kind.JOBS
                askForAlerts(AlertPermissionRequest(kind, alerts.tag))
                state(tab).refresh()
            } else {
                snackbar(R.string.list_alerts_failed, Snackbar.LENGTH_SHORT)?.show()
            }
        }
    }

    private fun loadFilterOptions() {
        activity.lifecycleScope.launch {
            runCatching { AppListsApi.jobFilterOptions() }.getOrNull()?.let { jobFilterOptions = it }
        }
    }

    private fun signIn() {
        hide(syncTabs = false)
        openPage(AppConfig.url("enter"))
    }

    /** The site's own list for [tab] (this run): the server can't give it, or the person chose it after a failure. */
    private fun fallBackToWeb(tab: Tab) {
        unavailable += tab
        hide(syncTabs = false)
        openPage(webListUrl(tab))
    }

    private companion object {
        const val STATE_SHOWN = "native_list_shown"
    }
}
