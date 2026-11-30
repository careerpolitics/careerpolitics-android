package com.murari.careerpolitics.ui.offline

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.murari.careerpolitics.ui.OpenUrlResult
import com.murari.careerpolitics.ui.theme.CareerPoliticsTheme
import com.murari.careerpolitics.util.AppPreferences
import com.murari.careerpolitics.util.OfflineArticles
import com.murari.careerpolitics.util.UserSession

/**
 * Offline Reading List: the latest Reading List articles saved on Wi-Fi. Tapping a saved one hands
 * its path back to MainActivity, which opens the saved copy.
 */
class SavedArticlesActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val state = when {
            UserSession.userId(this) == null -> SavedArticlesState.SignedOut
            !AppPreferences.offlineReading(this) -> SavedArticlesState.Disabled
            else -> SavedArticlesState.Articles(OfflineArticles.articles(this))
        }
        setContent {
            CareerPoliticsTheme {
                SavedArticlesScreen(
                    state = state,
                    onOpen = { article -> OpenUrlResult.finishWithSavedArticle(this, article.path) },
                    onBack = ::finish
                )
            }
        }
    }

    companion object {
        fun newIntent(context: Context) = Intent(context, SavedArticlesActivity::class.java)
    }
}