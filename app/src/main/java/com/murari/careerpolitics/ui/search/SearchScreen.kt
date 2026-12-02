
package com.murari.careerpolitics.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.murari.careerpolitics.R
import com.murari.careerpolitics.search.ArticleResult
import com.murari.careerpolitics.util.network.NetworkUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private const val MIN_QUERY_LENGTH = 2
private const val DEBOUNCE_MS = 300L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    loadRecentSearches: () -> List<String>,
    clearRecentSearches: () -> Unit,
    search: suspend (String) -> List<ArticleResult>,
    onOpenArticle: (query: String, url: String) -> Unit,
    onSeeAllResults: (query: String) -> Unit,
    onBack: () -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var recentSearches by remember { mutableStateOf(loadRecentSearches()) }
    var results by remember { mutableStateOf<List<ArticleResult>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val trimmedQuery = query.trim()

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    // Live results while typing (restarts on every change = debounce)
    LaunchedEffect(trimmedQuery) {
        if (trimmedQuery.length < MIN_QUERY_LENGTH) {
            results = emptyList()
            loading = false
            failed = false
            return@LaunchedEffect
        }

        delay(DEBOUNCE_MS)
        loading = true
        failed = false

        results = try {
            search(trimmedQuery)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
            emptyList()
        }

        loading = false
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painterResource(R.drawable.ic_arrow_back),
                            stringResource(R.string.search_back)
                        )
                    }
                },
                title = {
                    TextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = {
                            Text(stringResource(R.string.search_hint))
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                if (trimmedQuery.isNotEmpty()) {
                                    onSeeAllResults(trimmedQuery)
                                }
                            }
                        ),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                    )
                },
                actions = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(
                                painterResource(R.drawable.ic_close),
                                contentDescription = null
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
        ) {
            if (trimmedQuery.isEmpty()) {
                if (recentSearches.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 8.dp, top = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                stringResource(R.string.search_recent),
                                style = MaterialTheme.typography.titleSmall
                            )

                            TextButton(onClick = {
                                clearRecentSearches()
                                recentSearches = emptyList()
                            }) {
                                Text(stringResource(R.string.search_clear_recent))
                            }
                        }
                    }

                    items(recentSearches) { recent ->
                        ListItem(
                            headlineContent = { Text(recent) },
                            leadingContent = {
                                Icon(
                                    painterResource(R.drawable.ic_history),
                                    contentDescription = null
                                )
                            },
                            modifier = Modifier.clickable {
                                query = recent
                            }
                        )
                    }
                }
            } else {
                // Always available: the site's own results page (also covers Algolia-backed search)
                item {
                    ListItem(
                        headlineContent = {
                            Text(stringResource(R.string.search_see_all, trimmedQuery))
                        },
                        leadingContent = {
                            Icon(
                                painterResource(R.drawable.ic_nav_search),
                                contentDescription = null
                            )
                        },
                        modifier = Modifier.clickable {
                            onSeeAllResults(trimmedQuery)
                        }
                    )
                }

                if (loading) {
                    item {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }

                if (failed) {
                    item {
                        // Offline isn't an error: say so plainly, like the app's offline bar
                        val offline = NetworkUtils.isOffline(LocalContext.current)

                        Text(
                            stringResource(
                                if (offline) R.string.offline_bar else R.string.search_error
                            ),
                            modifier = Modifier.padding(16.dp),
                            color = if (offline) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.error
                            }
                        )
                    }
                }

                results.forEachIndexed { index, result ->
                    // "Jobs", "Mock tests" and "Posts" above their results
                    if (index == 0 || results[index - 1].kind != result.kind) {
                        item(key = "header-${result.kind}") {
                            Text(
                                stringResource(
                                    when (result.kind) {
                                        ArticleResult.Kind.JOB -> R.string.search_section_jobs
                                        ArticleResult.Kind.MOCK_TEST -> R.string.search_section_mock_tests
                                        ArticleResult.Kind.POST -> R.string.search_section_posts
                                    }
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)
                            )
                        }
                    }
                    item(key = result.url) {
                        ArticleResultItem(result) {
                            onOpenArticle(trimmedQuery, result.url)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArticleResultItem(result: ArticleResult, onClick: () -> Unit) {
    val details = listOfNotNull(
        result.status,
        result.author,
        result.readingTimeMinutes?.let {
            stringResource(R.string.search_reading_time, it)
        },
        result.tags.take(3)
            .joinToString(" ") { "#$it" }
            .takeIf { it.isNotEmpty() }
    ).joinToString(" · ")

    ListItem(
        leadingContent = when (result.kind) {
            ArticleResult.Kind.JOB -> { { Icon(painterResource(R.drawable.ic_nav_jobs_line), contentDescription = null) } }
            ArticleResult.Kind.MOCK_TEST -> { { Icon(painterResource(R.drawable.ic_nav_exams_line), contentDescription = null) } }
            ArticleResult.Kind.POST -> null
        },
        headlineContent = {
            Text(
                result.title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        supportingContent = if (details.isNotEmpty()) {
            {
                Text(
                    details,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            null
        },
        modifier = Modifier.clickable(onClick = onClick)
    )
}
