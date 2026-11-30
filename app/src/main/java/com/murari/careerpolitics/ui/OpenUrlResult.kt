package com.murari.careerpolitics.ui

import android.app.Activity
import android.content.Intent
import androidx.activity.result.ActivityResult
import com.murari.careerpolitics.config.AppConfig

/** Native screens (search, settings) finish with a page for MainActivity to open in the WebView. */
object OpenUrlResult {

    private const val EXTRA_URL = "com.murari.careerpolitics.OPEN_URL"

    fun finishWith(activity: Activity, url: String) {
        activity.setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_URL, url))
        activity.finish()
    }

    /** The URL to open, if the screen returned one of our own pages. */
    fun urlFrom(result: ActivityResult): String? =
        result.data?.getStringExtra(EXTRA_URL)
            ?.takeIf { result.resultCode == Activity.RESULT_OK && AppConfig.isValidAppUrl(it) }
}