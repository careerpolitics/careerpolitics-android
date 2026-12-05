package com.murari.careerpolitics.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import android.os.Looper
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.murari.careerpolitics.R
import com.murari.careerpolitics.ui.pdf.PdfViewerActivity
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.webclients.CustomWebChromeClient
import com.murari.careerpolitics.webclients.CustomWebViewClient
import com.murari.careerpolitics.util.network.NetworkUtils
import com.murari.careerpolitics.util.network.OfflineWebViewClient
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import org.json.JSONObject

/**
 * Encapsulates WebView initialisation: settings, clients, the JS bridge and downloads.
 *
 * Keeps [MainActivity] free of low-level WebView configuration details.
 */
class WebViewManager(
    private val webView: WebView,
    private val bridge: AndroidWebViewBridge,
    private val scope: CoroutineScope,
    private val chromeClientListener: CustomWebChromeClient.CustomListener,
    private val host: CustomWebViewClient.Host,
    /**
     * The site applied its light or dark theme (`update_color_mode`): [isDark] is the result, [preference]
     * the user's setting ("light" / "dark" / "system"; `null` from older site versions). Main thread.
     */
    private val onSiteColorModeChanged: (isDark: Boolean, preference: String?) -> Unit,
    /** Unread notifications (`update_notification_count`). Main thread. */
    private val onNotificationCountChanged: (count: Int) -> Unit,
    /** An article image was tapped (full-size URL). Main thread. */
    private val onOpenImage: (url: String, description: String) -> Unit,
    /** A page's bottom sheet (job / test filters) opened or closed. Main thread. */
    private val onSheetStateChanged: (open: Boolean) -> Unit = {},
    /** The ✕ on a mock test's screen. Main thread. */
    private val onLeaveMockTest: () -> Unit = {},
    /** Alerts for a tag were just turned on on the site ("Get alerts for #tag"): ask for the permission. Main thread. */
    private val onAlertsTurnedOn: (AlertPermissionRequest) -> Unit = {},
    /** The CP++ page asks for Play's prices or a purchase (`billingMessage`, JSON). Main thread. */
    private val onBillingMessage: (String) -> Unit = {}
) {

    lateinit var webViewClient: OfflineWebViewClient
        private set

    private val connectivityManager =
        webView.context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    // Offline: serve already-visited pages from the HTTP cache instead of failing
    private val cacheModeUpdater = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = updateCacheMode()
        override fun onLost(network: Network) = updateCacheMode()
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = updateCacheMode()
    }

    fun setup() {
        configureSettings()
        attachBridge()
        attachClients()
        attachDownloadListener()
        updateCacheMode()
        connectivityManager.registerDefaultNetworkCallback(cacheModeUpdater)
    }

    /** Page text size in percent (Settings → Text size); 100 = the site's default. */
    /** The app's text size choice on top of the phone's font size (Settings → Display → Font size). */
    fun setTextZoom(percent: Int) {
        webView.settings.textZoom = (percent * webView.resources.configuration.fontScale).roundToInt()
    }

    /**
     * Tells the page how much room the app's bars take, in dp (= CSS px): [top]/[bottom] are the
     * full bar heights (page padding, see [SHELL_CSS]); the `visible` values shrink while the bars
     * slide away, so the site's own fixed bars (e.g. an article's reactions bar) can follow them.
     */
    fun setShellInsets(top: Int, bottom: Int, topVisible: Int, bottomVisible: Int) {
        // Remembered for saved copies (PageSaver bakes the room for the bars into them)
        shellTopDp = top
        shellBottomDp = bottom
        val url = webView.url ?: return
        if (!AppConfig.isValidAppUrl(url) && !OfflineArticles.isSavedCopy(webView.context, url)) return
        webView.evaluateJavascript(
            "(function(s){s.setProperty('--cp-app-top','${top}px');s.setProperty('--cp-app-bottom','${bottom}px');" +
                    "s.setProperty('--cp-app-top-visible','${topVisible}px');s.setProperty('--cp-app-bottom-visible','${bottomVisible}px');" +
                    "})(document.documentElement.style)",
            null
        )
    }

    /**
     * The site's branded button colours (Create account): `background|text` as CSS colours, e.g.
     * `rgb(59, 73, 223)|rgb(255, 255, 255)`, or `null` on other pages. They follow the site's admin
     * brand colour and its light/dark theme.
     */
    fun readSiteBrandColors(onResult: (String?) -> Unit) {
        if (!AppConfig.isValidAppUrl(webView.url.orEmpty())) return onResult(null)
        webView.evaluateJavascript(READ_BRAND_COLORS_JS) { raw ->
            onResult(runCatching { JSONObject("{\"v\":$raw}").optString("v") }.getOrNull()?.takeIf { "|" in it })
        }
    }

    /** Sign-out: the previous user's pages must not be shown (offline) to the next one. */
    fun clearCache() {
        webView.clearCache(true)
    }

    private fun updateCacheMode() {
        // Like LinkedIn: with no network at all, pages come from the cache (pages that aren't cached still
        // try the network). Connected but not validated (weak signal, captive portal, a network that blocks
        // Android's check): network first, and a page that fails is retried from the cache
        // (OfflineWebViewClient). Set right away on the main thread, so the very first page already uses it.
        val apply = {
            webView.settings.cacheMode = if (NetworkUtils.hasNoNetwork(webView.context)) {
                WebSettings.LOAD_CACHE_ELSE_NETWORK
            } else {
                WebSettings.LOAD_DEFAULT
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) apply() else webView.post(apply)
    }

    // Links to files (PDFs, attachments) → system DownloadManager
    private fun attachDownloadListener() {
        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            // PDFs (official notices) open in the app's own viewer, also when the server calls them a generic file
            // but names them .pdf; the file name is the viewer's title. Other files go to Downloads.
            val fileName = android.webkit.URLUtil.guessFileName(url, contentDisposition, mimeType)
            val isPdf = mimeType.equals("application/pdf", ignoreCase = true) ||
                (mimeType.equals("application/octet-stream", ignoreCase = true) && fileName.endsWith(".pdf", ignoreCase = true))
            if (isPdf && url.startsWith("https://", ignoreCase = true)) {
                webView.context.startActivity(PdfViewerActivity.newIntent(webView.context, url, fileName))
                return@setDownloadListener
            }
            Downloads.enqueue(webView.context, url, userAgent, contentDisposition, mimeType)
        }
    }

    // ------------------------------------------------------------------
    // Settings
    // ------------------------------------------------------------------

    private fun configureSettings() {
        WebView.setWebContentsDebuggingEnabled(AppConfig.enableWebViewDebugging)

        // The site's page background instead of WebView's default white: no flash before the first page
        // paints (the app's light/dark already follows the site's setting, see AppTheme)
        webView.setBackgroundColor(webView.context.getColor(R.color.page_background))

        with(webView.settings) {
            javaScriptEnabled = AppConfig.enableJavaScript
            domStorageEnabled = AppConfig.enableDomStorage
            userAgentString = AppConfig.userAgent
            // Only so the app can open saved copies (OfflineArticles: MHTML archives, which WebView opens
            // from file: URLs only). Web pages still can't reach file: URLs, and file pages can't read other
            // files (both off by default). No content: access, nothing needs it.
            allowFileAccess = true
            allowContentAccess = false
            cacheMode = WebSettings.LOAD_DEFAULT
            // The site has a real dark theme; never let WebView auto-darken it
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                isAlgorithmicDarkeningAllowed = false
            }
        }

        // Keep the renderer important while visible (less likely to be killed under memory
        // pressure); when the app is in the background it may be killed first
        webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)

        enableBackForwardCache()
    }

    /**
     * Back (and forward) shows the previous page exactly as it was, scroll position and state included, instead of
     * loading it again. Pages the browser can't keep (`Cache-Control: no-store`, `unload` handlers, an open
     * connection) just load as before. Experimental in androidx.webkit; WebViews without it load as before too.
     */
    @androidx.annotation.OptIn(markerClass = [WebSettingsCompat.ExperimentalBackForwardCacheSettings::class])
    private fun enableBackForwardCache() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.BACK_FORWARD_CACHE)) return
        // WebView's own limits (a few pages, for a few minutes) are kept: each kept page holds renderer memory
        WebSettingsCompat.setBackForwardCacheEnabled(webView.settings, true)
    }

    // ------------------------------------------------------------------
    // Clients & bridge
    // ------------------------------------------------------------------

    private val reactNativeBridge = ReactNativeWebViewBridge()

    /**
     * Exposes `window.AndroidBridge` and `window.ReactNativeWebView` (same API the platform's JS
     * already uses) **only on our own origins**: a document-start script defines both objects on
     * top of a message listener, and WebView injects/delivers them only for [BRIDGE_ORIGINS] — not
     * for third-party pages or embeds. WebView versions without these features get no bridge.
     */
    private fun attachBridge() {
        // Room for the app's bars on our pages (MainActivity keeps the values current)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(webView, SHELL_JS, BRIDGE_ORIGINS)
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                WebViewCompat.addWebMessageListener(webView, NATIVE_CHANNEL, BRIDGE_ORIGINS) { _, message, _, _, _ ->
                    // Delivered on the main thread, from an allowed origin only
                    message.data?.let(::dispatchBridgeCall)
                }
                WebViewCompat.addDocumentStartJavaScript(webView, BRIDGE_SHIM_JS, BRIDGE_ORIGINS)
                return
            }
        }
        // No addJavascriptInterface fallback: it would expose the bridge to every frame and
        // origin. On such (very old) WebViews the site works as a plain website.
        Logger.w(LOG_TAG, "WebView lacks message listeners; native bridge features disabled")
    }

    /** `{"target": …, "method": …, "args": [strings]}` from [BRIDGE_SHIM_JS]. */
    private fun dispatchBridgeCall(data: String) {
        try {
            val call = JSONObject(data)
            val args = call.optJSONArray("args")
            fun arg(index: Int): String = args?.optString(index).orEmpty()

            when (call.optString("target")) {
                "AndroidBridge" -> when (call.optString("method")) {
                    "logError" -> bridge.logError(arg(0), arg(1))
                    "copyToClipboard" -> bridge.copyToClipboard(arg(0))
                    "showToast" -> bridge.showToast(arg(0))
                    "shareText" -> bridge.shareText(arg(0))
                    "podcastMessage" -> bridge.podcastMessage(arg(0))
                    "userLoginMessage" -> bridge.userLoginMessage(arg(0))
                    "userLogoutMessage" -> bridge.userLogoutMessage(arg(0))
                    "videoMessage" -> bridge.videoMessage(arg(0))
                    "coverUploadMessage" -> bridge.coverUploadMessage(arg(0))
                    "imageUploadMessage" -> bridge.imageUploadMessage(arg(0))
                    // App-only (CareerPolitics pages): a bottom sheet opened / closed, the test's ✕ tapped, CP++ through Play
                    "sheetStateMessage" -> onSheetStateChanged(arg(0) == "open")
                    "leaveMockTestMessage" -> onLeaveMockTest()
                    "notificationPermissionMessage" -> AlertPermissionRequest.parse(arg(0))?.let(onAlertsTurnedOn)
                    "billingMessage" -> onBillingMessage(arg(0))
                    else -> Logger.w(LOG_TAG, "Unknown bridge method: ${call.optString("method")}")
                }
                "ReactNativeWebView" -> reactNativeBridge.postMessage(arg(0))
                // App-only messages from BRIDGE_SHIM_JS (not part of the platform's API)
                "App" -> when (call.optString("method")) {
                    "openImage" -> arg(0).takeIf { it.startsWith("https://") }?.let { onOpenImage(it, arg(1)) }
                }
            }
        } catch (e: Exception) {
            Logger.w(LOG_TAG, "Malformed bridge message", e)
        }
    }

    /**
     * `window.ReactNativeWebView`. Because it exists, the platform posts:
     *  - `haptic` (sendHapticMessage.js)
     *  - `update_color_mode` with `value` "dark"/"light" and `preference` "light"/"dark"/"system"
     *    (applyColorMode.js), on load and on change
     *  - `update_notification_count` with `count` (layouts/_top_bar.html.erb) → bottom-nav badge
     */
    private inner class ReactNativeWebViewBridge {
        fun postMessage(json: String) {
            try {
                val message = JSONObject(json)
                when (message.optString("action")) {
                    "update_color_mode" -> {
                        val isDark = message.optString("value") == "dark"
                        val preference = message.optString("preference").ifEmpty { null }
                        webView.post { onSiteColorModeChanged(isDark, preference) }
                    }
                    "update_notification_count" -> {
                        // Sent as a number or a numeric string ("0", "12")
                        val count = message.optString("count").toIntOrNull() ?: 0
                        webView.post { onNotificationCountChanged(count) }
                    }
                    "haptic" -> {
                        val intensity = message.optString("value", "medium")
                        val feedbackType = when (intensity) {
                            "light" -> HapticFeedbackConstants.CLOCK_TICK
                            "medium" -> HapticFeedbackConstants.VIRTUAL_KEY
                            "heavy" -> HapticFeedbackConstants.LONG_PRESS
                            else -> HapticFeedbackConstants.VIRTUAL_KEY
                        }
                        webView.post { webView.performHapticFeedback(feedbackType) }
                    }
                    // Sent for Forem's React Native app (initializeBodyData.js); nothing to do here: `user` repeats
                    // userLoginMessage, and `go_home` only comes on the home page, where the Home tab already shows
                    "user", "go_home" -> Unit
                }
            } catch (e: Exception) {
                Logger.w("ReactNativeWebViewBridge", "Failed to parse message", e)
            }
        }
    }

    private fun attachClients() {
        val context = webView.context
        webViewClient = OfflineWebViewClient(context, webView, scope, host, restoreCacheMode = ::updateCacheMode)
        webView.webViewClient = webViewClient as WebViewClient
        webView.webChromeClient = CustomWebChromeClient(chromeClientListener)
        bridge.webViewClient = webViewClient as CustomWebViewClient
    }

    // ------------------------------------------------------------------
    // Lifecycle helpers
    // ------------------------------------------------------------------

    /** Stops callbacks that would otherwise outlive the WebView (safe to call more than once). */
    fun release() {
        try {
            connectivityManager.unregisterNetworkCallback(cacheModeUpdater)
        } catch (_: IllegalArgumentException) {
            // Already unregistered
        }
    }

    fun destroy() {
        release()
        webView.clearHistory()
        webView.loadUrl("about:blank")
        webView.onPause()
        webView.removeAllViews()
        webView.destroy()
    }

    companion object {
        private const val LOG_TAG = "WebViewManager"

        // Room for the bars until the app has measured them (dp): 40 status bar + 52 top bar + 1
        // divider; 1 divider + 56 tabs + 24 gesture area
        private const val DEFAULT_SHELL_TOP_DP = 93
        private const val DEFAULT_SHELL_BOTTOM_DP = 81

        /** Last room for the app's bars sent to the page (dp), for saved copies. */
        var shellTopDp = DEFAULT_SHELL_TOP_DP
            private set
        var shellBottomDp = DEFAULT_SHELL_BOTTOM_DP
            private set

        // A hidden branded button: its computed colours are exactly what the site uses
        private const val READ_BRAND_COLORS_JS = "(function(){var a=document.createElement('a');" +
                "a.className='c-cta c-cta--branded';a.style.position='absolute';a.style.visibility='hidden';" +
                "document.body.appendChild(a);var s=getComputedStyle(a);var r=s.backgroundColor+'|'+s.color;" +
                "a.remove();return r;})()"

        /**
         * Pages cross-fade into each other (back included) instead of swapping, on WebViews with cross-document view
         * transitions (Chromium 126+; older ones just don't animate). Only in the app: it's an at-rule, so it can't be
         * scoped to html.cp-native-app in the site's CSS. Short, so taps still feel instant.
         */
        private const val PAGE_TRANSITION_CSS = "@view-transition{navigation:auto}" +
                "::view-transition-old(root),::view-transition-new(root){animation-duration:.16s}" +
                "@media (prefers-reduced-motion:reduce){::view-transition-group(*),::view-transition-old(*)," +
                "::view-transition-new(*){animation:none !important}}"

        /**
         * The app's bars float over the page, so the page gets that much padding (values set by
         * [setShellInsets]; the fallbacks match the usual heights: status bar + top bar, tabs + gesture
         * area). Specific enough to win over the site's own `body.hidden-shell { padding-top: 0 !important }`.
         * Plus the page transitions ([PAGE_TRANSITION_CSS]).
         */
        const val SHELL_CSS = "html.cp-native-app body{" +
                "padding-top:var(--cp-app-top,${DEFAULT_SHELL_TOP_DP}px) !important;" +
                "padding-bottom:var(--cp-app-bottom,${DEFAULT_SHELL_BOTTOM_DP}px) !important}" +
                PAGE_TRANSITION_CSS

        /** [SHELL_CSS] as a JavaScript string literal. */
        val SHELL_CSS_JS_STRING: String = JSONObject.quote(SHELL_CSS)

        // Marks the page as shown inside the app (site CSS can target html.cp-native-app) and adds
        // the padding. Runs before the page's own scripts, on our origins only.
        private val SHELL_JS = """
            (function () {
              var root = document.documentElement;
              if (!root || root.classList.contains('cp-native-app')) return;
              root.classList.add('cp-native-app');
              var style = document.createElement('style');
              style.textContent = $SHELL_CSS_JS_STRING;
              root.appendChild(style);
            })();
        """.trimIndent()

        // Name of the injected message channel object (not used by the platform's JS directly)
        private const val NATIVE_CHANNEL = "__careerPoliticsNative"

        private val BRIDGE_ORIGINS = setOf(
            "https://${AppConfig.baseDomain}",
            "https://www.${AppConfig.baseDomain}"
        )

        // Defines window.AndroidBridge / window.ReactNativeWebView with the methods the platform's
        // JS calls (runtime.js isNativeAndroid checks they exist). Arguments are passed as strings,
        // like addJavascriptInterface did. All methods are fire-and-forget (no return values).
        private val BRIDGE_SHIM_JS = """
            (function () {
              var channel = window.$NATIVE_CHANNEL;
              if (!channel || window.AndroidBridge) return;
              function send(target, method, args) {
                channel.postMessage(JSON.stringify({
                  target: target,
                  method: method,
                  args: Array.prototype.map.call(args, function (a) { return String(a); })
                }));
              }
              var methods = ['logError', 'copyToClipboard', 'showToast', 'shareText', 'podcastMessage',
                             'userLoginMessage', 'userLogoutMessage', 'videoMessage', 'coverUploadMessage', 'imageUploadMessage',
                             'sheetStateMessage', 'leaveMockTestMessage', 'notificationPermissionMessage',
                             'billingMessage'];
              var bridge = {};
              methods.forEach(function (name) {
                bridge[name] = function () { send('AndroidBridge', name, arguments); };
              });
              window.AndroidBridge = bridge;
              window.ReactNativeWebView = {
                postMessage: function () { send('ReactNativeWebView', 'postMessage', arguments); }
              };
              // Article images (wrapped in a.article-body-image-wrapper by the platform's
              // Html::Parser) open in the native viewer instead of navigating to the raw image
              document.addEventListener('click', function (event) {
                var link = event.target && event.target.closest && event.target.closest('a.article-body-image-wrapper');
                if (!link || !link.href) return;
                event.preventDefault();
                var img = link.querySelector('img');
                send('App', 'openImage', [link.href, (img && img.alt) || '']);
              }, true);
            })();
        """.trimIndent()
    }
}
