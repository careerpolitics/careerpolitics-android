package com.murari.careerpolitics.util.network

import android.content.Context
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import androidx.core.net.toUri
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.util.Logger
import com.murari.careerpolitics.util.OfflineArticles
import com.murari.careerpolitics.webclients.CustomWebViewClient
import kotlinx.coroutines.CoroutineScope

/**
 * Offline, like LinkedIn: pages come from the cache (WebViewManager switches to cache-first). When a page
 * isn't cached either, its saved copy is shown if it's one of the Reading List articles saved for offline
 * (OfflineArticles); otherwise the single offline page, which goes back to the page once the connection
 * returns.
 */
class OfflineWebViewClient(
    private val context: Context,
    view: WebView,
    coroutineScope: CoroutineScope,
    host: Host
) : CustomWebViewClient(context, view, coroutineScope, host) {

    // The page that couldn't be shown, to return to once the network is back
    private var failedUrl: String? = null

    override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
        super.onReceivedError(view, request, error)
        // Only when the page itself failed (not one of its images or scripts) and we're offline
        if (view == null || request?.isForMainFrame != true || NetworkUtils.isOnline(context)) return

        val url = request.url.toString()
        val savedCopy = url.takeIf { AppConfig.isValidAppUrl(it) }
            ?.toUri()?.path?.let { OfflineArticles.savedCopyUrl(context, it) }
        failedUrl = url
        Logger.d(LOG_TAG, if (savedCopy != null) "Offline: showing the saved copy" else "Offline: page not available")
        view.post { view.loadUrl(savedCopy ?: AppConfig.OFFLINE_PAGE_URL) }
    }

    override fun reloadAfterReconnect(view: WebView) {
        if (view.url != AppConfig.OFFLINE_PAGE_URL && !OfflineArticles.isSavedCopy(context, view.url)) return
        // The failed page is the history entry right behind the offline page (or saved copy): going
        // back retries it from the network and leaves no offline page in the back stack
        if (view.canGoBack()) view.goBack() else failedUrl?.let(view::loadUrl)
        failedUrl = null
    }

    private companion object {
        const val LOG_TAG = "OfflineWebViewClient"
    }
}