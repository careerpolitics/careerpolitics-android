package com.murari.careerpolitics.lists

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * One native list: its filters, the first page (tabs, sections), the cards loaded so far, and what's loading. Pages
 * come one at a time as the list is scrolled (endless scrolling, by the server's cursor); cards already shown aren't
 * repeated if the list changed in between.
 *
 * [load]: a page for the filters and cursor (null: the first page, maybe from the disk copy). [unavailable] turns
 * true when the server can't give it (AppListsApi.NotAvailable): the host shows the web list instead.
 */
class ListState<P, I>(
    private val scope: CoroutineScope,
    private val load: suspend (filters: ListFilters, cursor: String?) -> AppListsApi.Response<P>,
    private val itemsOf: (P) -> List<I>,
    private val cursorOf: (P) -> String?,
    private val filtersOf: (P) -> ListFilters,
    private val keyOf: (I) -> Long
) {

    /** The filters asked for (the server may add defaults, e.g. the mock tests' tab: see [shownFilters]). */
    var filters by mutableStateOf<ListFilters>(emptyMap())
        private set

    /** The filters of what's shown, as the server applied them (what a change starts from). */
    val shownFilters: ListFilters get() = page?.let(filtersOf) ?: filters

    /** The first page: tabs, sections, alerts, the CSRF token. */
    var page by mutableStateOf<P?>(null)
        private set

    var items by mutableStateOf<List<I>>(emptyList())
        private set

    /** The first page is loading and nothing is shown yet (skeletons). */
    var loading by mutableStateOf(false)
        private set

    /** Pull-to-refresh is running. */
    var refreshing by mutableStateOf(false)
        private set

    var loadingMore by mutableStateOf(false)
        private set

    /** The last load failed (offline without a copy, the server down). */
    var failed by mutableStateOf(false)
        private set

    var loadMoreFailed by mutableStateOf(false)
        private set

    /** What's shown is the copy kept from last time (offline, or unchanged). */
    var fromCache by mutableStateOf(false)
        private set

    var unavailable by mutableStateOf(false)
        private set

    private var nextCursor: String? = null
    private var loadJob: Job? = null

    val hasMore: Boolean get() = nextCursor != null

    /** Shown the first time: the last copy at once (if any), then the server's. */
    fun openIfNeeded() {
        if (page == null && loadJob?.isActive != true) reload()
    }

    /** Pull-to-refresh, or the tab tapped again. */
    fun refresh() {
        refreshing = true
        reload(keepShown = true)
    }

    /** New filters (a tab, a chip, the filter sheet): the list starts again from its first page. */
    fun applyFilters(filters: ListFilters) {
        if (filters == this.filters && page != null) return
        this.filters = filters
        reload()
    }

    /** Near the end of what's shown: the next page. */
    fun loadMore() {
        val cursor = nextCursor ?: return
        if (loadingMore || loadJob?.isActive == true) return
        loadingMore = true
        loadMoreFailed = false
        loadJob = scope.launch {
            try {
                val response = load(filters, cursor)
                val known = items.mapTo(HashSet(), keyOf)
                items = items + itemsOf(response.page).filter { keyOf(it) !in known }
                nextCursor = cursorOf(response.page)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loadMoreFailed = true
            } finally {
                loadingMore = false
            }
        }
    }

    /** A card changed here (saved): shown at once (the caller changes it back if the server refuses). */
    fun updateItem(key: Long, change: (I) -> I) {
        items = items.map { if (keyOf(it) == key) change(it) else it }
    }

    /** Everything loaded is for a person who's gone (signed out, another account). */
    fun clear() {
        loadJob?.cancel()
        page = null
        items = emptyList()
        nextCursor = null
        fromCache = false
        failed = false
    }

    private fun reload(keepShown: Boolean = false) {
        loadJob?.cancel()
        if (!keepShown) {
            loading = true
            items = emptyList()
            page = null
        }
        failed = false
        loadMoreFailed = false
        loadingMore = false
        loadJob = scope.launch {
            try {
                val response = load(filters, null)
                page = response.page
                items = itemsOf(response.page)
                nextCursor = cursorOf(response.page)
                fromCache = response.fromCache
            } catch (e: CancellationException) {
                throw e
            } catch (e: AppListsApi.NotAvailable) {
                unavailable = true
            } catch (e: ListJson.UnsupportedVersion) {
                unavailable = true
            } catch (e: Exception) {
                failed = true
            } finally {
                loading = false
                refreshing = false
            }
        }
    }
}
