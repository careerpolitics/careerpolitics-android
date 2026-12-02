package com.murari.careerpolitics.ui.search

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.google.firebase.analytics.FirebaseAnalytics
import com.murari.careerpolitics.search.ArticleSearch
import com.murari.careerpolitics.ui.OpenUrlResult
import com.murari.careerpolitics.ui.theme.CareerPoliticsTheme
import com.murari.careerpolitics.util.Analytics
import com.murari.careerpolitics.util.AppPreferences

/** Native search: live article results, recent searches, and the site's full results page. */
class SearchActivity : AppCompatActivity() {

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
        Analytics.event(FirebaseAnalytics.Event.SEARCH, "kind" to if (url.contains("/jobs/")) "job" else "post")
        OpenUrlResult.finishWith(this, url)
    }

    companion object {
        fun newIntent(context: Context) = Intent(context, SearchActivity::class.java)
    }
}
