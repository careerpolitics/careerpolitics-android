package com.murari.careerpolitics.webclients

import android.content.Context
import android.net.Uri
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.util.AppEventBus
import com.murari.careerpolitics.util.ExternalLinks
import com.murari.careerpolitics.util.Logger
import android.view.View
import android.webkit.*
import androidx.core.net.toUri
import com.murari.careerpolitics.events.NetworkStatusEvent
import com.murari.careerpolitics.util.network.NetworkStatus
import com.murari.careerpolitics.util.network.NetworkUtils
import com.murari.careerpolitics.util.network.NetworkWatcher
import kotlinx.coroutines.*
import org.json.JSONObject

open class CustomWebViewClient(
    private val context: Context,
    private val view: WebView,
    private val coroutineScope: CoroutineScope,
    private val host: Host
) : WebViewClient() {

    /** Page events the hosting activity reacts to. All calls arrive on the main thread. */
    interface Host {
        /** A new page has painted its first frame (good moment to drop the splash screen). */
        fun onPageVisible()

        /** The back/forward list changed (navigation, back, reload). */
        fun onHistoryChanged()

        /** The renderer crashed or was killed; [webView] must not be used any more. */
        fun onRendererGone(webView: WebView)

        /** The page started Google sign-in ([url]); the host runs the native flow (or explains why not). */
        fun onGoogleNativeSignInRequested(url: String)

        /** "Saved articles" on the offline page: show the articles saved for offline reading. */
        fun onOpenSavedArticles()
    }

    companion object {
        private const val LOG_TAG = "CustomWebViewClient"

        /** Links only the app's own pages use (assets/offline.html), e.g. `careerpolitics-app://saved-articles`. */
        const val APP_LINK_SCHEME = "careerpolitics-app"
    }

    // Third-party OAuth pages that stay in the WebView (host → path prefixes), so the
    // resulting session lands in the WebView rather than the browser. Matched on parsed
    // host + path, never as substrings of the whole URL.
    private val inAppOAuthPages = mapOf(
        "api.twitter.com" to listOf("/oauth", "/login/error", "/account/login_verification"),
        "github.com" to listOf("/login", "/sessions/")
    )

    private val googleAuthHosts = setOf(
        "accounts.google.com",
        "oauth2.googleapis.com"
    )

    // Devise/OmniAuth request path for Google sign-in
    private val googleOAuthPath = "/users/auth/google_oauth2"

    private var networkWatcher: NetworkWatcher? = null
    private var networkWatcherRegistered = false
    private var networkObserveJob: Job? = null

    // FCM registration is driven by the web's userLoginMessage (AndroidWebViewBridge),
    // which the platform sends on every signed-in page load.
    override fun onPageFinished(view: WebView, url: String?) {
        view.visibility = View.VISIBLE
        super.onPageFinished(view, url)
    }

    override fun onPageCommitVisible(view: WebView, url: String?) {
        super.onPageCommitVisible(view, url)
        host.onPageVisible()
    }

    override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
        super.doUpdateVisitedHistory(view, url, isReload)
        host.onHistoryChanged()
    }

    // Without this, a renderer crash or OOM kill takes the whole app down
    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        Logger.e(LOG_TAG, "WebView renderer gone (crashed=${detail.didCrash()})")
        host.onRendererGone(view)
        return true
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url?.toString().orEmpty()
        if (!request.isForMainFrame) {
            // Iframes (YouTube, CodePen, Twitter embeds) navigate within themselves; only
            // non-web schemes they open on a user tap leave the app
            val scheme = request.url?.scheme?.lowercase()
            if (scheme == "http" || scheme == "https") return false
            if (request.hasGesture()) ExternalLinks.open(context, url.toUri())
            return true
        }
        return handleUrlOverride(view, url)
    }

    private fun handleUrlOverride(view: WebView, url: String): Boolean {
        Logger.d(LOG_TAG, "Intercepting URL: $url")

        val parsedUri = url.toUri()

        // mailto:, tel:, intent:, … are never loaded in the WebView
        val scheme = parsedUri.scheme?.lowercase()
        if (scheme == APP_LINK_SCHEME) {
            // Only from the app's own offline page (a local asset), never from websites
            if (view.url == AppConfig.OFFLINE_PAGE_URL && parsedUri.host == "saved-articles") host.onOpenSavedArticles()
            return true
        }
        if (scheme != "http" && scheme != "https") {
            ExternalLinks.open(context, parsedUri)
            return true
        }

        // Never load Google's OAuth in the WebView (Google blocks it) or a Custom Tab (that would
        // sign in Chrome, not the app): the host runs native sign-in instead
        if (shouldStartNativeGoogleSignIn(parsedUri)) {
            host.onGoogleNativeSignInRequested(url)
            return true
        }

        if (shouldLoadInApp(parsedUri)) return false

        ExternalLinks.openInCustomTab(context, parsedUri)

        return true
    }

    private fun shouldLoadInApp(uri: Uri): Boolean {
        if (AppConfig.isValidAppUrl(uri.toString())) return true

        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val prefixes = inAppOAuthPages[uri.host.orEmpty().lowercase()] ?: return false
        val path = uri.path.orEmpty()
        return prefixes.any { path.startsWith(it) }
    }

    private fun shouldStartNativeGoogleSignIn(uri: Uri): Boolean {
        if (uri.host.orEmpty().lowercase() in googleAuthHosts) return true

        return AppConfig.isValidAppUrl(uri.toString()) &&
                uri.path.orEmpty().trimEnd('/').equals(googleOAuthPath, ignoreCase = true)
    }


    fun sendBridgeMessage(type: String, message: Map<String, Any>) {
        val payload = JSONObject(message).apply { put("namespace", type) }
        val escaped = payload.toString().replace("\\", "\\\\").replace("'", "\\'")
        val script = "(function(){var e=new CustomEvent('ForemMobile',{detail:'$escaped'});document.dispatchEvent(e);})();"
        view.post { view.evaluateJavascript(script, null) }
    }

    override fun onReceivedError(
        view: WebView?,
        request: WebResourceRequest?,
        error: WebResourceError?
    ) {
        super.onReceivedError(view, request, error)

        // A failed image or script while offline doesn't mean the page is unusable
        if (request?.isForMainFrame == true && NetworkUtils.isOffline(context)) {
            AppEventBus.post(NetworkStatusEvent(NetworkStatus.OFFLINE))
        }
    }

    /** Called when the network is back after an offline main-frame error. */
    protected open fun reloadAfterReconnect(view: WebView) {
        view.url?.takeIf { it.isNotEmpty() }?.let(view::loadUrl)
    }

    private fun registerNetworkWatcher() {
        if (networkWatcher == null) {
            networkWatcher = NetworkWatcher(context)
        }
        if (!networkWatcherRegistered) {
            networkWatcher?.register()
            networkWatcherRegistered = true
        }
    }

    private fun unregisterNetworkWatcher() {
        if (networkWatcherRegistered) {
            networkWatcher?.unregister()
            networkWatcherRegistered = false
        }
    }

    private fun onNetworkStatusEvent(event: NetworkStatusEvent) {
        when (event.networkStatus) {
            NetworkStatus.OFFLINE -> registerNetworkWatcher()
            NetworkStatus.BACK_ONLINE -> {
                unregisterNetworkWatcher()
                coroutineScope.launch(Dispatchers.Main) { reloadAfterReconnect(view) }
            }
        }
    }

    open fun observeNetwork() {
        if (networkObserveJob?.isActive == true) return
        networkObserveJob = coroutineScope.launch {
            AppEventBus.on<NetworkStatusEvent>().collect { event ->
                onNetworkStatusEvent(event)
            }
        }
    }

    open fun unobserveNetwork() {
        networkObserveJob?.cancel()
        networkObserveJob = null
        unregisterNetworkWatcher()
    }
}