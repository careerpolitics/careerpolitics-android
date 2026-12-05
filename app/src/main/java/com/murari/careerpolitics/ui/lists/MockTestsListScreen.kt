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
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.murari.careerpolitics.R
import com.murari.careerpolitics.lists.FilterOption
import com.murari.careerpolitics.lists.ListFilters
import com.murari.careerpolitics.lists.ListState
import com.murari.careerpolitics.lists.MockFilterOptions
import com.murari.careerpolitics.lists.MockTestsPage
import com.murari.careerpolitics.lists.ResumeTest
import com.murari.careerpolitics.lists.TagAlerts
import com.murari.careerpolitics.lists.TestCard
import kotlinx.coroutines.delay

/** The filters the sheet sets (the tab is the tabs'). */
private val SHEET_KEYS = listOf("tag", "difficulty", "fresh")

/**
 * The Mock tests tab, native: the site's list (same tests, tabs and filters) as cards, with the tests in progress to
 * resume, best scores and free tests left. The test page and taking a test stay web ([onOpen]).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun MockTestsListScreen(
    state: ListState<MockTestsPage, TestCard>,
    listState: LazyListState,
    top: Dp,
    bottom: Dp,
    background: Color,
    brand: Color,
    offline: Boolean,
    onOpen: (path: String) -> Unit,
    onToggleSave: (TestCard) -> Unit,
    onTurnOnAlerts: (TagAlerts) -> Unit,
    onOpenWebList: () -> Unit
) {
    val page = state.page
    val filters = state.shownFilters
    var sheetOpen by remember { mutableStateOf(false) }
    // Running tests count down
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(30_000)
        }
    }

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
                    onTab = { tab -> apply(mapOf("tab" to tab.key, "page" to null)) },
                    onFilters = { sheetOpen = true }
                )
            }
            item(key = "applied") {
                AppliedFilters(appliedChips(filters, page?.filterOptions) { key -> apply(mapOf(key to null)) })
            }
            if (state.fromCache && offline) item(key = "offline") { OfflineCopyNote() }
            page?.resume?.let { resume ->
                items(resume, key = { "resume-${it.path}" }) { test -> ResumeCard(test, brand, now) { onOpen(test.path) } }
            }
            page?.freeTests?.let { free ->
                item(key = "free") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    ) {
                        Text(free.text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f, fill = false))
                        TextButton(onClick = { onOpen(free.upgradePath) }) { Text(free.upgradeText) }
                    }
                }
            }
            page?.alerts?.let { alerts -> item(key = "alerts") { AlertsCard(alerts) { onTurnOnAlerts(alerts) } } }
            page?.hint?.let { hint ->
                item(key = "hint") {
                    Text(
                        hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }
            }

            when {
                state.loading -> items(5, key = { "skeleton-$it" }) { CardSkeleton() }
                page == null -> item(key = "message") {
                    ListMessage(null, failed = true, onRetry = state::refresh, actionLabel = null, onAction = onOpenWebList)
                }
                else -> {
                    item(key = "section") { SectionTitle(page.sectionTitle, page.totalText) }
                    if (state.items.isEmpty()) {
                        item(key = "empty") {
                            val empty = page.empty
                            ListMessage(empty, failed = false, onRetry = state::refresh,
                                actionLabel = stringResource(R.string.list_filter_clear)) { state.applyFilters(mapOf("tab" to "all")) }
                        }
                    }
                    items(state.items, key = { it.id }) { test ->
                        TestCardView(test, brand, now, onOpen = { onOpen(test.running?.path ?: test.path) }, onSave = { onToggleSave(test) })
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
        MockFilterSheet(page?.filterOptions, filters, onDismiss = { sheetOpen = false }) { changes ->
            sheetOpen = false
            apply(changes)
        }
    }
}

/** A test in progress: back into it (the timer is running). */
@Composable
private fun ResumeCard(test: ResumeTest, brand: Color, now: Long, onOpen: () -> Unit) {
    ListCard(onClick = onOpen) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            ListLogo(test.logoText, brand)
            Column(Modifier.weight(1f)) {
                Text(test.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(test.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            StatusChip(timeLeftText(test.expiresAtMillis, now), "closing-soon")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TestCardView(test: TestCard, brand: Color, now: Long, onOpen: () -> Unit, onSave: () -> Unit) {
    ListCard(onClick = onOpen) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ListLogo(test.logoText, brand)
            Column(Modifier.weight(1f)) {
                Text(test.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                MetaLine(test.meta)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 6.dp)
                ) {
                    val running = test.running
                    when {
                        running != null ->
                            StatusChip("${running.text} · ${timeLeftText(running.expiresAtMillis, now)}", "closing-soon")
                        test.best != null -> StatusChip(test.best, "open")
                    }
                    test.tag?.let { StatusChip("#$it", "") }
                    if (test.languages.isNotEmpty()) StatusChip(test.languages, "")
                    if (test.setsText.isNotEmpty()) StatusChip(test.setsText, "")
                }
            }
            SaveButton(test.saved, onSave, brand)
        }
    }
}

@Composable
private fun MockFilterSheet(
    options: MockFilterOptions?,
    filters: ListFilters,
    onDismiss: () -> Unit,
    onApply: (Map<String, String?>) -> Unit
) {
    var tag by remember { mutableStateOf(filters["tag"]) }
    var difficulty by remember { mutableStateOf(filters["difficulty"]) }
    var fresh by remember { mutableStateOf(filters["fresh"] != null) }

    FilterSheet(
        onDismiss = onDismiss,
        onClear = { onApply(SHEET_KEYS.associateWith { null } + ("page" to null)) },
        onApply = {
            onApply(mapOf("tag" to tag, "difficulty" to difficulty, "fresh" to if (fresh) "1" else null, "page" to null))
        }
    ) {
        ChipChoices(stringResource(R.string.list_filter_exam), options?.tags.orEmpty().map { FilterOption(it, "#$it") }, tag) { tag = it }
        ChipChoices(stringResource(R.string.list_filter_difficulty), options?.difficulties.orEmpty(), difficulty) { difficulty = it }
        if (options?.fresh == true) SwitchChoice(stringResource(R.string.list_filter_not_taken), fresh) { fresh = it }
    }
}

@Composable
private fun appliedChips(
    filters: ListFilters,
    options: MockFilterOptions?,
    remove: (String) -> Unit
): List<Pair<String, () -> Unit>> = SHEET_KEYS.mapNotNull { key ->
    val value = filters[key] ?: return@mapNotNull null
    val label = when (key) {
        "tag" -> "#$value"
        "difficulty" -> options?.difficulties?.firstOrNull { it.value == value }?.label ?: value
        else -> stringResource(R.string.list_filter_not_taken)
    }
    label to { remove(key) }
}
