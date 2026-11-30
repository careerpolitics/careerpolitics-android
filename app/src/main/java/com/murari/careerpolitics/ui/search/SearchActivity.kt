package com.murari.careerpolitics.ui.search

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.murari.careerpolitics.search.ArticleSearch
import com.murari.careerpolitics.ui.OpenUrlResult
import com.murari.careerpolitics.ui.theme.CareerPoliticsTheme
import com.murari.careerpolitics.util.AppPreferences

/** Native search: live article results, recent searches, and the site's full results page. */
class SearchActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            CareerPoliticsTheme {
                SearchScreen(
                    loadRecentSearches = { AppPreferences.recentSearches(this) },
                    clearRecentSearches = { AppPreferences.clearRecentSearches(this) },
                    search = ArticleSearch::search,
                    onOpenArticle = { query, url -> open(query, url) },
                    onSeeAllResults = { query -> open(query, ArticleSearch.webResultsUrl(query)) },
                    onBack = ::finish
                )
            }
        }
    }

    private fun open(query: String, url: String) {
        AppPreferences.addRecentSearch(this, query)
        OpenUrlResult.finishWith(this, url)
    }

    companion object {
        fun newIntent(context: Context) = Intent(context, SearchActivity::class.java)
    }
}