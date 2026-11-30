package com.murari.careerpolitics.ui.offline

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.murari.careerpolitics.R
import com.murari.careerpolitics.util.OfflineArticles

sealed interface SavedArticlesState {
    data object SignedOut : SavedArticlesState
    data object Disabled : SavedArticlesState
    data class Articles(val articles: List<OfflineArticles.Article>) : SavedArticlesState
}

private val SavedGreen = Color(0xFF1E7E34)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedArticlesScreen(
    state: SavedArticlesState,
    onOpen: (OfflineArticles.Article) -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.saved_articles_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.search_back))
                    }
                }
            )
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (state) {
                SavedArticlesState.SignedOut -> Message(null, stringResource(R.string.saved_articles_signed_out))
                SavedArticlesState.Disabled -> Message(null, stringResource(R.string.saved_articles_disabled))
                is SavedArticlesState.Articles ->
                    if (state.articles.isEmpty()) {
                        Message(
                            stringResource(R.string.saved_articles_empty_title),
                            stringResource(R.string.saved_articles_empty, OfflineArticles.MAX_ARTICLES)
                        )
                    } else {
                        ArticleList(state.articles, onOpen)
                    }
            }
        }
    }
}

@Composable
private fun ArticleList(articles: List<OfflineArticles.Article>, onOpen: (OfflineArticles.Article) -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text(
                text = stringResource(
                    R.string.saved_articles_count,
                    articles.count { it.isSaved },
                    OfflineArticles.MAX_ARTICLES
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
        }
        items(articles, key = { it.path }) { article ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .alpha(if (article.isSaved) 1f else 0.45f)
                    .clickable(enabled = article.isSaved) { onOpen(article) }
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Text(
                    article.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    stringResource(R.string.saved_articles_meta, article.author, article.readingTimeMinutes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
                Text(
                    stringResource(if (article.isSaved) R.string.saved_articles_saved else R.string.saved_articles_not_saved),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (article.isSaved) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (article.isSaved) SavedGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            HorizontalDivider()
        }
    }
}

@Composable
private fun Message(title: String?, body: String) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            painterResource(R.drawable.ic_cloud_off),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 48.dp, bottom = 16.dp)
        )
        title?.let {
            Text(it, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        }
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp)
        )
    }
}