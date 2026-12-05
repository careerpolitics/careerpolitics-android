package com.murari.careerpolitics.ui.shell

import android.content.Context
import android.webkit.WebView
import androidx.activity.OnBackPressedCallback
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.util.OfflineArticles

/**
 * Back in the page history. Enabled only while the WebView can go back: at the root the system handles back
 * (predictive back-to-home animation, and the task moves to the background instead of finishing, so the WebView and
 * a podcast stay alive and returning is instant).
 */
class WebBack(private val context: Context, private val webView: () -> WebView?) {

    val callback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = goBack()
    }

    /** [usable]: false once the WebView's renderer is gone (that WebView must not be touched). */
    fun update(usable: Boolean) {
        callback.isEnabled = usable && webView()?.canGoBack() == true
    }

    fun goBack() {
        val webView = webView() ?: return
        // Leaving the offline page or a saved copy: skip the failed page behind it too
        val fallbackPage = webView.url == AppConfig.OFFLINE_PAGE_URL || OfflineArticles.isSavedCopy(context, webView.url)
        // From a mock test's result, skip the finished test behind it
        val history = webView.copyBackForwardList()
        val finishedTestBehind = ShellRoutes.isResultPath(ShellRoutes.pathOf(webView.url)) &&
            ShellRoutes.isMockTestUrl(history.getItemAtIndex(history.currentIndex - 1)?.url)
        if ((fallbackPage || finishedTestBehind) && webView.canGoBackOrForward(-2)) {
            webView.goBackOrForward(-2)
        } else {
            webView.goBack()
        }
    }
}
