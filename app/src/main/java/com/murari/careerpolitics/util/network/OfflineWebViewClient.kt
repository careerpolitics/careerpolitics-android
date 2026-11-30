package com.murari.careerpolitics.util.network

import android.content.Context
import android.webkit.*
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.util.Logger
import com.murari.careerpolitics.webclients.CustomWebViewClient
import kotlinx.coroutines.*

class OfflineWebViewClient(
    context: Context,
    view: WebView,
    coroutineScope: CoroutineScope,
    host: Host
) : CustomWebViewClient(context, view, coroutineScope, host) {

    // The page that failed to load, to return to once the network is back
    private var failedUrl: String? = null

    override fun onReceivedError(
        view: WebView?,
        request: WebResourceRequest?,
        error: WebResourceError?
    ) {
        // Only replace the page when the page itself failed, not one of its images/scripts
        if (request?.isForMainFrame == true && NetworkUtils.isOffline(view?.context)) {
            Logger.d("OfflineWebViewClient", "No internet connection, showing offline page")
            failedUrl = request.url.toString()
            view?.post {
                view.loadUrl(AppConfig.OFFLINE_PAGE_URL)
            }
        }

        super.onReceivedError(view, request, error)
    }

    override fun reloadAfterReconnect(view: WebView) {
        if (view.url != AppConfig.OFFLINE_PAGE_URL) return

        // The failed page is the history entry right behind the offline page: going back
        // retries it and leaves no offline page in the back stack
        if (view.canGoBack()) {
            view.goBack()
        } else {
            failedUrl?.let(view::loadUrl)
        }
        failedUrl = null
    }
}