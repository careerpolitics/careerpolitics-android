package com.murari.careerpolitics.webclients

import android.content.Context
import android.net.Uri
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.ui.pdf.PdfFiles
import com.murari.careerpolitics.ui.pdf.PdfViewerActivity
import com.murari.careerpolitics.util.ExternalLinks
import com.murari.careerpolitics.util.Logger
import android.view.View
import android.webkit.*
import androidx.core.net.toUri
import kotlinx.coroutines.CoroutineScope
import org.json.JSONObject

open class CustomWebViewClient(
    private val context: Context,
    private val view: WebView,
    private val coroutineScope: CoroutineScope,
    private val host: Host
) : WebViewClient() {

    /** Page events the hosting activity reacts to. All calls arrive on the main thread. */
    interface Host {
        /** A page started loading in the main frame (also when it's restored from the back/forward cache). */
        fun onPageStarted(url: String?) = Unit

        /** A new page has painted its first frame (good moment to drop the splash screen). */
        fun onPageVisible()

        /** The page finished loading. */
        fun onPageFinished(url: String?) = Unit

        /** The back/forward list changed (navigation, back, reload). */
        fun onHistoryChanged()

        /** The renderer crashed or was killed; [webView] must not be used any more. */
        fun onRendererGone(webView: WebView)

        /** The page started Google sign-in ([url]); the host runs the native flow (or explains why not). */
        fun onGoogleNativeSignInRequested(url: String)
    }

    companion object {
        /**
         * The script that hands [message] to the page as a `ForemMobile` event. The JSON goes inside a
         * single-quoted JS string: backslashes and quotes are escaped, and JSON already escapes newlines and
         * U+2028 / U+2029, so page data can't break out of the string.
         */
        fun bridgeEventScript(type: String, message: Map<String, Any>): String {
            val payload = JSONObject(message).apply { put("namespace", type) }
            val escaped = payload.toString().replace("\\", "\\\\").replace("'", "\\'")
            return "(function(){var e=new CustomEvent('ForemMobile',{detail:'$escaped'});document.dispatchEvent(e);})();"
        }

        private const val LOG_TAG = "CustomWebViewClient"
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

    // FCM registration is driven by the web's userLoginMessage (AndroidWebViewBridge),
    // which the platform sends on every signed-in page load.
    override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
        super.onPageStarted(view, url, favicon)
        host.onPageStarted(url)
    }

    override fun onPageFinished(view: WebView, url: String?) {
        view.visibility = View.VISIBLE
        super.onPageFinished(view, url)
        host.onPageFinished(url)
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
        if (scheme != "http" && scheme != "https") {
            ExternalLinks.open(context, parsedUri)
            return true
        }

        // PDFs (job notifications, admit card notices) open in the app's own viewer, kept for offline;
        // the WebView can't show them and a Custom Tab would just download them
        if (PdfFiles.isPdfUrl(url)) {
            context.startActivity(PdfViewerActivity.newIntent(context, url))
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
        val script = bridgeEventScript(type, message)
        view.post { view.evaluateJavascript(script, null) }
    }

    /** What [reloadAfterReconnect] did. */
    enum class Reconnect {
        /** Nothing to do: the page was loaded online. */
        NOTHING,
        /** The offline page or a saved copy is being replaced by the real page. */
        RELOADED,
        /** The page came from the cache while offline: it may be out of date (the host decides). */
        STALE
    }

    /** The connection is back (MainActivity's network listener). */
    open fun reloadAfterReconnect(view: WebView): Reconnect = Reconnect.NOTHING
}
