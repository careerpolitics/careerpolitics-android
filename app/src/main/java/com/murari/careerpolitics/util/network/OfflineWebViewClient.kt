package com.murari.careerpolitics.util.network

import android.content.Context
import android.graphics.Bitmap
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.net.toUri
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.util.Logger
import com.murari.careerpolitics.util.OfflineArticles
import com.murari.careerpolitics.webclients.CustomWebViewClient
import kotlinx.coroutines.CoroutineScope

/**
 * Offline, like LinkedIn: pages come from the cache. With no network at all WebViewManager switches to
 * cache-first. When a page fails to load anyway (weak signal, a network that isn't really connected,
 * a captive portal), it's retried from the cache only; if it isn't cached, its saved copy is shown when
 * it's one of the Reading List articles saved for offline (OfflineArticles), otherwise the single
 * offline page. Back online, the offline page or saved copy goes back to the real page.
 */
class OfflineWebViewClient(
    private val context: Context,
    view: WebView,
    coroutineScope: CoroutineScope,
    host: Host,
    /** Sets the cache mode that fits the network again (WebViewManager), after a cache-only retry. */
    private val restoreCacheMode: () -> Unit
) : CustomWebViewClient(context, view, coroutineScope, host) {

    // The page that couldn't be shown, to return to once the network is back
    private var failedUrl: String? = null

    // A page that failed to load, being retried from the cache only (and whether that load has started)
    private var cacheRetryUrl: String? = null
    private var cacheRetryStarted = false

    // The current page came from the cache without the network: maybe out of date once back online
    private var pageFromCache = false

    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        if (cacheRetryUrl != null && url == cacheRetryUrl) {
            cacheRetryStarted = true
        } else {
            if (cacheRetryStarted) {
                // Left the page while it was being loaded from the cache: back to the normal cache mode
                cacheRetryUrl = null
                cacheRetryStarted = false
                restoreCacheMode()
            }
            pageFromCache = view.settings.cacheMode == WebSettings.LOAD_CACHE_ELSE_NETWORK && AppConfig.isValidAppUrl(url.orEmpty())
        }
    }

    override fun onPageFinished(view: WebView, url: String?) {
        super.onPageFinished(view, url)
        if (cacheRetryStarted && url == cacheRetryUrl) {
            Logger.d(LOG_TAG, "Page shown from the cache")
            cacheRetryUrl = null
            cacheRetryStarted = false
            pageFromCache = true
            restoreCacheMode()
        }
    }

    override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
        super.onReceivedError(view, request, error)
        // Only when the page itself failed (not one of its images or scripts)
        if (view == null || request?.isForMainFrame != true) return
        onPageFailed(view, request.url.toString(), error?.errorCode, request.method)
    }

    /** The page [url] itself failed to load with WebViewClient's [errorCode] (separate from onReceivedError for tests). */
    internal fun onPageFailed(view: WebView, url: String, errorCode: Int?, method: String) {
        if (url == cacheRetryUrl) {
            // Not in the cache either
            cacheRetryUrl = null
            cacheRetryStarted = false
            restoreCacheMode()
            showFallback(view, url)
            return
        }

        // Only connection problems (not e.g. a blocked or malformed URL), only our own pages
        if (errorCode !in CONNECTION_ERRORS || !AppConfig.isValidAppUrl(url)) {
            if (NetworkUtils.hasNoNetwork(context)) showFallback(view, url)
            return
        }

        // Already cache-first (no network): it isn't cached
        if (view.settings.cacheMode == WebSettings.LOAD_CACHE_ELSE_NETWORK || method != "GET") {
            showFallback(view, url)
            return
        }

        // Connected but the page didn't load: try the cache
        failedUrl = url
        cacheRetryUrl = url
        cacheRetryStarted = false
        view.post {
            view.settings.cacheMode = WebSettings.LOAD_CACHE_ONLY
            view.loadUrl(url)
        }
    }

    private fun showFallback(view: WebView, url: String) {
        val savedCopy = url.takeIf { AppConfig.isValidAppUrl(it) }
            ?.toUri()?.path?.let { OfflineArticles.savedCopyUrl(context, it) }
        failedUrl = url
        Logger.d(LOG_TAG, if (savedCopy != null) "Offline: showing the saved copy" else "Offline: page not available")
        view.post { view.loadUrl(savedCopy ?: AppConfig.OFFLINE_PAGE_URL) }
    }

    override fun reloadAfterReconnect(view: WebView): Reconnect {
        val url = view.url
        if (url == AppConfig.OFFLINE_PAGE_URL || OfflineArticles.isSavedCopy(context, url)) {
            // The failed page is the history entry right behind the offline page (or saved copy): going
            // back retries it from the network and leaves no offline page in the back stack
            if (view.canGoBack()) view.goBack() else failedUrl?.let(view::loadUrl)
            failedUrl = null
            return Reconnect.RELOADED
        }
        return if (pageFromCache) Reconnect.STALE else Reconnect.NOTHING
    }

    private companion object {
        const val LOG_TAG = "OfflineWebViewClient"

        // Failures that mean "couldn't reach the site": no DNS, no connection, timeout, dropped
        // connection, TLS intercepted (captive portal), or unknown network errors
        val CONNECTION_ERRORS = setOf(
            WebViewClient.ERROR_HOST_LOOKUP,
            WebViewClient.ERROR_CONNECT,
            WebViewClient.ERROR_TIMEOUT,
            WebViewClient.ERROR_IO,
            WebViewClient.ERROR_FAILED_SSL_HANDSHAKE,
            WebViewClient.ERROR_UNKNOWN
        )
    }
}
