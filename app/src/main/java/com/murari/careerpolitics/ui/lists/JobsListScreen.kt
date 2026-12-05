package com.murari.careerpolitics.ui.lists

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.murari.careerpolitics.R
import com.murari.careerpolitics.lists.JobCard
import com.murari.careerpolitics.lists.JobFilterOptions
import com.murari.careerpolitics.lists.JobsPage
import com.murari.careerpolitics.lists.ListFilters
import com.murari.careerpolitics.lists.ListState
import com.murari.careerpolitics.lists.ListTab
import com.murari.careerpolitics.lists.TagAlerts

/** The filters the sheet sets (the type is the tabs', the search and "For you" stay as they are). */
private val SHEET_KEYS = listOf("tag", "state", "qualification", "closing", "closed")

/**
 * The Jobs tab, native: the site's jobs list (same jobs, tabs, filters and sections) as cards. Tapping a card opens
 * the job's page ([onOpen]: in the WebView; back returns here, where it was).
 *
 * [top]/[bottom]: room for the app's bars, which float over the list like over the page.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun JobsListScreen(
    state: ListState<JobsPage, JobCard>,
    listState: LazyListState,
    filterOptions: JobFilterOptions?,
    top: Dp,
    bottom: Dp,
    background: Color,
    brand: Color,
    offline: Boolean,
    onOpen: (path: String) -> Unit,
    onToggleSave: (JobCard) -> Unit,
    onTurnOnAlerts: (TagAlerts) -> Unit,
    onFiltersOpened: () -> Unit,
    onOpenWebList: () -> Unit
) {
    val page = state.page
    val filters = state.shownFilters
    var sheetOpen by remember { mutableStateOf(false) }

    fun apply(changes: Map<String, String?>) {
        state.applyFilters(withChanges(filters, changes))
    }

    PullToRefreshBox(
        isRefreshing = state.refreshing,
        onRefresh = state::refresh,
        modifier = Modifier
            .fillMaxSize()
            .background(background)
            .padding(top = top)
    ) {
        LazyColumn(state = listState, contentPadding = PaddingValues(bottom = bottom + 8.dp), modifier = Modifier.fillMaxSize()) {
            stickyHeader(key = "tabs") {
                ListTabsRow(
                    tabs = page?.tabs.orEmpty(),
                    filterCount = SHEET_KEYS.count { it in filters },
                    onTab = { tab: ListTab -> apply(tab.params + ("page" to null)) },
                    onFilters = {
                        onFiltersOpened()
                        sheetOpen = true
                    }
                )
            }
            item(key = "applied") {
                AppliedFilters(appliedChips(filters, filterOptions) { key -> apply(mapOf(key to null)) })
            }
            if (state.fromCache && offline) item(key = "offline") { OfflineCopyNote() }
            page?.alerts?.let { alerts -> item(key = "alerts") { AlertsCard(alerts) { onTurnOnAlerts(alerts) } } }

            when {
                state.loading -> items(5, key = { "skeleton-$it" }) { CardSkeleton() }
                page == null -> item(key = "message") {
                    ListMessage(null, failed = true, onRetry = state::refresh, actionLabel = null, onAction = onOpenWebList)
                }
                else -> {
                    if (page.featured.isNotEmpty()) {
                        item(key = "featured-title") { SectionTitle(stringResource(R.string.list_featured)) }
                        item(key = "featured") {
                            CardStrip(page.featured, key = { it.id }) { job -> FeaturedCard(job, onOpen) }
                        }
                    }
                    if (page.closingSoon.isNotEmpty()) {
                        item(key = "closing-title") { SectionTitle(stringResource(R.string.list_closing_soon)) }
                        items(page.closingSoon, key = { "closing-${it.path}" }) { job ->
                            CompactRow(job.title, job.daysText) { onOpen(job.path) }
                        }
                    }
                    item(key = "section") { SectionTitle(page.sectionTitle, page.totalText) }
                    if (state.items.isEmpty()) {
                        item(key = "empty") {
                            ListMessage(page.empty, failed = false, onRetry = state::refresh,
                                actionLabel = stringResource(R.string.list_filter_clear)) { state.applyFilters(emptyMap()) }
                        }
                    }
                    items(state.items, key = { it.id }) { job ->
                        JobCardView(job, brand, onOpen = { onOpen(job.path) }, onSave = { onToggleSave(job) })
                    }
                    if (state.hasMore || state.loadMoreFailed) {
                        item(key = "footer") { ListFooter(state.loadingMore, state.loadMoreFailed, state::loadMore) }
                    }
                }
            }
        }
    }
    EndlessScroll(listState, enabled = state.hasMore && !state.loadMoreFailed, onLoadMore = state::loadMore)

    if (sheetOpen) {
        JobFilterSheet(filterOptions, filters, onDismiss = { sheetOpen = false }) { changes ->
            sheetOpen = false
            apply(changes)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JobCardView(job: JobCard, brand: Color, onOpen: () -> Unit, onSave: () -> Unit) {
    ListCard(onClick = onOpen) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ListLogo(job.logoText, brand)
            Column(Modifier.weight(1f)) {
                Text(
                    job.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (job.closed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                )
                job.organization?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) {
                    if (job.statusText.isNotEmpty()) StatusChip(job.statusText, job.statusKind, brand)
                    if (job.isNew) StatusChip(stringResource(R.string.list_new), "new", brand)
                }
                MetaLine(job.meta)
                job.freshness?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
            SaveButton(job.saved, onSave, brand)
        }
    }
}

@Composable
private fun FeaturedCard(job: JobCard, onOpen: (String) -> Unit) {
    ListCard(onClick = { onOpen(job.path) }) {
        Column {
            StatusChip(job.statusText, job.statusKind)
            Text(
                job.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp)
            )
            MetaLine(job.meta.take(2))
        }
    }
}

@Composable
private fun JobFilterSheet(
    options: JobFilterOptions?,
    filters: ListFilters,
    onDismiss: () -> Unit,
    onApply: (Map<String, String?>) -> Unit
) {
    var tag by remember { mutableStateOf(filters["tag"]) }
    var state by remember { mutableStateOf(filters["state"]) }
    var qualification by remember { mutableStateOf(filters["qualification"]) }
    var closingSoon by remember { mutableStateOf(filters["closing"] == "soon") }
    var showClosed by remember { mutableStateOf(filters["closed"] != null) }

    FilterSheet(
        onDismiss = onDismiss,
        onClear = { onApply(SHEET_KEYS.associateWith { null }) },
        onApply = {
            onApply(
                mapOf(
                    "tag" to tag,
                    "state" to state,
                    "qualification" to qualification,
                    "closing" to if (closingSoon) "soon" else null,
                    "closed" to if (showClosed) "1" else null,
                    "page" to null
                )
            )
        }
    ) {
        ChipChoices(stringResource(R.string.list_filter_tag), options?.tags.orEmpty().map { it.copy(label = "#${it.label}") }, tag) { tag = it }
        ChipChoices(stringResource(R.string.list_filter_state), options?.states.orEmpty(), state) { state = it }
        ChipChoices(stringResource(R.string.list_filter_qualification), options?.qualifications.orEmpty(), qualification) { qualification = it }
        SwitchChoice(stringResource(R.string.list_filter_closing_soon), closingSoon) { closingSoon = it }
        SwitchChoice(stringResource(R.string.list_filter_show_closed), showClosed) { showClosed = it }
    }
}

@Composable
private fun appliedChips(
    filters: ListFilters,
    options: JobFilterOptions?,
    remove: (String) -> Unit
): List<Pair<String, () -> Unit>> = SHEET_KEYS.mapNotNull { key ->
    val value = filters[key] ?: return@mapNotNull null
    val label = when (key) {
        "tag" -> "#$value"
        "qualification" -> options?.qualifications?.firstOrNull { it.value == value }?.label ?: value
        "closing" -> stringResource(R.string.list_filter_closing_soon)
        "closed" -> stringResource(R.string.list_filter_show_closed)
        else -> value
    }
    label to { remove(key) }
}

/** [filters] with [changes] applied (a null value removes the filter). */
internal fun withChanges(filters: ListFilters, changes: Map<String, String?>): ListFilters =
    (filters + changes.filterValues { it != null }.mapValues { it.value!! }) - changes.filterValues { it == null }.keys
