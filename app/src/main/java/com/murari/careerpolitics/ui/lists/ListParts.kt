package com.murari.careerpolitics.ui.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.murari.careerpolitics.R
import com.murari.careerpolitics.lists.EmptyList
import com.murari.careerpolitics.lists.ListTab
import com.murari.careerpolitics.lists.TagAlerts
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter

/** The site's brand colour (admin's accent), for logos and links; the site's default until it's been read. */
val SiteBrand = Color(0xFF3B49DF)

/** A card in the list, like the site's `.job-card`: logo, then the details, then the bookmark. */
@Composable
fun ListCard(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        Box(Modifier.padding(12.dp)) { content() }
    }
}

/** The square with the organisation's (or exam's) initials (the site's `.job-logo`). */
@Composable
fun ListLogo(text: String, brand: Color) {
    Box(
        Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(brand),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text.take(4),
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Black,
            maxLines = 1
        )
    }
}

/** The site's status chips (`job-chip--<kind>`): open, closing-soon, closed, exam, stage, new, … */
@Composable
fun StatusChip(text: String, kind: String, brand: Color = SiteBrand) {
    val dark = isSystemInDarkTheme()
    val (background, content) = when (kind) {
        "open", "out" -> if (dark) Color(0x2622C55E) to Color(0xFF4ADE80) else Color(0x1A16A34A) to Color(0xFF15803D)
        "closing-soon" -> if (dark) Color(0x26F59E0B) to Color(0xFFFBBF24) else Color(0x1AF59E0B) to Color(0xFFB45309)
        "exam", "stage", "awaiting", "tba" ->
            if (dark) Color(0x268B5CF6) to Color(0xFFC4B5FD) else Color(0x1A7C3AED) to Color(0xFF6D28D9)
        "new" -> brand.copy(alpha = 0.12f) to if (dark) Color(0xFFA5B4FC) else brand
        "closed" -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurface
    }
    Text(
        text,
        color = content,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(background)
            .padding(horizontal = 8.dp, vertical = 2.dp)
    )
}

/** The facts under a title ("1,200 posts · Graduate · Last date 20 Dec"). */
@Composable
fun MetaLine(parts: List<String>) {
    if (parts.isEmpty()) return
    Text(
        parts.joinToString(" · "),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp)
    )
}

@Composable
fun SaveButton(saved: Boolean, onClick: () -> Unit, brand: Color = SiteBrand) {
    IconButton(onClick = onClick) {
        Icon(
            painterResource(if (saved) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark),
            contentDescription = stringResource(if (saved) R.string.list_saved else R.string.list_save),
            tint = if (saved) brand else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** The tabs ("For you", "All 120", "Online forms 40") and the Filters button, scrolled sideways. */
@Composable
fun ListTabsRow(tabs: List<ListTab>, filterCount: Int, onTab: (ListTab) -> Unit, onFilters: () -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(vertical = 8.dp)
    ) {
        item(key = "filters") {
            FilterChip(
                selected = filterCount > 0,
                onClick = onFilters,
                label = {
                    Text(
                        if (filterCount > 0) stringResource(R.string.list_filters_count, filterCount)
                        else stringResource(R.string.list_filters)
                    )
                },
                leadingIcon = { Icon(painterResource(R.drawable.ic_filter), contentDescription = null, Modifier.size(18.dp)) }
            )
        }
        items(tabs, key = { it.key }) { tab ->
            FilterChip(
                selected = tab.selected,
                onClick = { onTab(tab) },
                label = { Text(if (tab.count != null) "${tab.label} ${tab.count}" else tab.label) }
            )
        }
    }
}

/** What's applied, one tap to remove (the site's `.jobs-applied`). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppliedFilters(chips: List<Pair<String, () -> Unit>>) {
    if (chips.isEmpty()) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(horizontal = 12.dp)
    ) {
        chips.forEach { (label, onRemove) ->
            val description = stringResource(R.string.list_remove_filter, label)
            InputChip(
                selected = false,
                onClick = onRemove,
                label = { Text(label) },
                trailingIcon = { Icon(painterResource(R.drawable.ic_close), contentDescription = null, Modifier.size(16.dp)) },
                modifier = Modifier.semantics { contentDescription = description }
            )
        }
    }
}

/** "Get alerts for #tag" (follow + pushes in one tap), or that they're on. */
@Composable
fun AlertsCard(alerts: TagAlerts, onTurnOn: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(alerts.text, style = MaterialTheme.typography.bodyMedium)
            if (!alerts.on) {
                Button(onClick = onTurnOn, modifier = Modifier.padding(top = 8.dp)) { Text(alerts.button) }
            }
        }
    }
}

@Composable
fun SectionTitle(title: String, detail: String? = null) {
    Row(
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (detail != null) {
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
    }
}

@Composable
fun OfflineCopyNote() {
    Text(
        stringResource(R.string.list_offline_copy),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
    )
}

/** While the first page loads: cards in the shape of the real ones. */
@Composable
fun CardSkeleton() {
    ListCard(onClick = {}) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SkeletonLine(0.9f, 16)
                SkeletonLine(0.5f, 12)
                SkeletonLine(0.3f, 18)
                SkeletonLine(0.7f, 12)
            }
        }
    }
}

@Composable
private fun SkeletonLine(width: Float, heightDp: Int) {
    Box(
        Modifier
            .fillMaxWidth(width)
            .height(heightDp.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    )
}

/** Below the cards: loading the next page, or a retry. */
@Composable
fun ListFooter(loadingMore: Boolean, failed: Boolean, onRetry: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        when {
            loadingMore -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            failed -> TextButton(onClick = onRetry) { Text(stringResource(R.string.list_load_more_failed) + " · " + stringResource(R.string.list_retry)) }
        }
    }
}

/** Nothing to show: the site's empty text (or a failure), and a way on. */
@Composable
fun ListMessage(empty: EmptyList?, failed: Boolean, onRetry: () -> Unit, actionLabel: String?, onAction: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (failed) {
            Text(stringResource(R.string.list_failed), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Button(onClick = onRetry) { Text(stringResource(R.string.list_retry)) }
            TextButton(onClick = onAction) { Text(stringResource(R.string.list_open_web)) }
        } else {
            empty?.title?.let { Text(it, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center) }
            Text(
                empty?.text.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (actionLabel != null) OutlinedButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

/** A horizontal row of small cards (the site's featured jobs). */
@Composable
fun <T> CardStrip(items: List<T>, key: (T) -> Any, card: @Composable (T) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(items, key = key) { item ->
            Box(Modifier.width(240.dp)) { card(item) }
        }
    }
}

/** A compact clickable row (closing soon). */
@Composable
fun CompactRow(title: String, trailing: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(trailing, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
    }
}

/** Calls [onLoadMore] when the list is scrolled near its end. */
@Composable
fun EndlessScroll(state: LazyListState, enabled: Boolean, onLoadMore: () -> Unit) {
    val load by rememberUpdatedState(onLoadMore)
    LaunchedEffect(state, enabled) {
        if (!enabled) return@LaunchedEffect
        snapshotFlow {
            val info = state.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount > 0 && last >= info.totalItemsCount - LOAD_MORE_BEFORE_END
        }
            .distinctUntilChanged()
            .filter { it }
            .collect { load() }
    }
}

/** "45 min left" / "1 h 20 min left" until [expiresAtMillis]. */
@Composable
fun timeLeftText(expiresAtMillis: Long, nowMillis: Long): String {
    val minutes = ((expiresAtMillis - nowMillis) / 60_000L).toInt()
    return when {
        minutes <= 0 -> stringResource(R.string.list_time_up)
        minutes < 60 -> stringResource(R.string.list_time_left_minutes, minutes)
        else -> stringResource(R.string.list_time_left_hours, minutes / 60, minutes % 60)
    }
}

private const val LOAD_MORE_BEFORE_END = 5
