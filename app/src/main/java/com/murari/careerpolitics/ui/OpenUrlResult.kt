package com.murari.careerpolitics.ui

import android.app.Activity
import android.content.Intent
import androidx.activity.result.ActivityResult
import com.murari.careerpolitics.config.AppConfig

/** Native screens (search, settings, saved articles) finish with a page for MainActivity to open in the WebView. */
object OpenUrlResult {

    private const val EXTRA_URL = "com.murari.careerpolitics.OPEN_URL"
    private const val EXTRA_SAVED_ARTICLE = "com.murari.careerpolitics.OPEN_SAVED_ARTICLE"

    fun finishWith(activity: Activity, url: String) {
        activity.setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_URL, url))
        activity.finish()
    }

    /** Open the saved copy of the article at [path] (offline Reading List). */
    fun finishWithSavedArticle(activity: Activity, path: String) {
        activity.setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_SAVED_ARTICLE, path))
        activity.finish()
    }

    /** The site path of the saved article to open, if the screen returned one. */
    fun savedArticleFrom(result: ActivityResult): String? =
        result.data?.getStringExtra(EXTRA_SAVED_ARTICLE)
            ?.takeIf { result.resultCode == Activity.RESULT_OK && it.startsWith("/") }

    /** The URL to open, if the screen returned one of our own pages. */
    fun urlFrom(result: ActivityResult): String? =
        result.data?.getStringExtra(EXTRA_URL)
            ?.takeIf { result.resultCode == Activity.RESULT_OK && AppConfig.isValidAppUrl(it) }
}