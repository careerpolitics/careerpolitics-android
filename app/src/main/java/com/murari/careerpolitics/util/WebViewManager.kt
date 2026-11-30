package com.murari.careerpolitics.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.android.material.color.MaterialColors
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.webclients.CustomWebChromeClient
import com.murari.careerpolitics.webclients.CustomWebViewClient
import com.murari.careerpolitics.util.network.NetworkUtils
import com.murari.careerpolitics.util.network.OfflineWebViewClient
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
    /** The site switched between its light and dark theme (`update_color_mode`). Main thread. */
    private val onSiteColorModeChanged: (isDark: Boolean) -> Unit,
    /** Unread notifications (`update_notification_count`). Main thread. */
    private val onNotificationCountChanged: (count: Int) -> Unit,
    /** An article image was tapped (full-size URL). Main thread. */
    private val onOpenImage: (url: String) -> Unit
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
    fun setTextZoom(percent: Int) {
        webView.settings.textZoom = percent
    }

    /**
     * Tells the page how much room the app's bars take, in dp (= CSS px): [top]/[bottom] are the
     * full bar heights (page padding, see [SHELL_CSS]); the `visible` values shrink while the bars
     * slide away, so the site's own fixed bars (e.g. an article's reactions bar) can follow them.
     */
    fun setShellInsets(top: Int, bottom: Int, topVisible: Int, bottomVisible: Int) {
        val url = webView.url ?: return
        if (!AppConfig.isValidAppUrl(url) && !OfflineArticles.isSavedCopy(webView.context, url)) return
        webView.evaluateJavascript(
            "(function(s){s.setProperty('--cp-app-top','${top}px');s.setProperty('--cp-app-bottom','${bottom}px');" +
                    "s.setProperty('--cp-app-top-visible','${topVisible}px');s.setProperty('--cp-app-bottom-visible','${bottomVisible}px');" +
                    "})(document.documentElement.style)",
            null
        )
    }

    private fun updateCacheMode() {
        // Only with no network at all: a connected but unvalidated network (captive portal,
        // corporate Wi-Fi) must keep loading fresh pages, not stale cached ones
        val mode = if (NetworkUtils.hasNoNetwork(webView.context)) {
            WebSettings.LOAD_CACHE_ELSE_NETWORK
        } else {
            WebSettings.LOAD_DEFAULT
        }
        webView.post { webView.settings.cacheMode = mode }
    }

    // Links to files (PDFs, attachments) → system DownloadManager
    private fun attachDownloadListener() {
        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            Downloads.enqueue(webView.context, url, userAgent, contentDisposition, mimeType)
        }
    }

    // ------------------------------------------------------------------
    // Settings
    // ------------------------------------------------------------------

    private fun configureSettings() {
        WebView.setWebContentsDebuggingEnabled(AppConfig.enableWebViewDebugging)

        // Theme background instead of WebView's default white: no white flash before the
        // first page paints in dark mode
        webView.setBackgroundColor(MaterialColors.getColor(webView, android.R.attr.colorBackground))

        with(webView.settings) {
            javaScriptEnabled = AppConfig.enableJavaScript
            domStorageEnabled = AppConfig.enableDomStorage
            userAgentString = AppConfig.userAgent
            // Only so the app can open saved copies (OfflineArticles, app-private files). Web pages
            // still can't reach file: URLs, and file pages can't read other files (both off by default).
            allowFileAccess = true
            allowContentAccess = true
            cacheMode = WebSettings.LOAD_DEFAULT
            // The site has a real dark theme; never let WebView auto-darken it
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                isAlgorithmicDarkeningAllowed = false
            }
        }

        // Keep the renderer important while visible (less likely to be killed under memory
        // pressure); when the app is in the background it may be killed first
        webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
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
                    else -> Logger.w(LOG_TAG, "Unknown bridge method: ${call.optString("method")}")
                }
                "ReactNativeWebView" -> reactNativeBridge.postMessage(arg(0))
                // App-only messages from BRIDGE_SHIM_JS (not part of the platform's API)
                "App" -> when (call.optString("method")) {
                    "openImage" -> arg(0).takeIf { it.startsWith("https://") }?.let(onOpenImage)
                }
            }
        } catch (e: Exception) {
            Logger.w(LOG_TAG, "Malformed bridge message", e)
        }
    }

    /**
     * `window.ReactNativeWebView`. Because it exists, the platform posts:
     *  - `haptic` (sendHapticMessage.js)
     *  - `update_color_mode` with `value` "dark"/"light" (applyColorMode.js), on load and on change
     *  - `update_notification_count` with `count` (layouts/_top_bar.html.erb) → bottom-nav badge
     */
    private inner class ReactNativeWebViewBridge {
        fun postMessage(json: String) {
            try {
                val message = JSONObject(json)
                when (message.optString("action")) {
                    "update_color_mode" -> {
                        val isDark = message.optString("value") == "dark"
                        webView.post { onSiteColorModeChanged(isDark) }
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
                }
            } catch (e: Exception) {
                Logger.w("ReactNativeWebViewBridge", "Failed to parse message", e)
            }
        }
    }

    private fun attachClients() {
        val context = webView.context
        webViewClient = OfflineWebViewClient(context, webView, scope, host)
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

        /**
         * The app's bars float over the page, so the page gets that much padding (values set by
         * [setShellInsets]; the fallbacks match the bars' usual heights). Specific enough to win over
         * the site's own `body.hidden-shell { padding-top: 0 !important }`.
         */
        const val SHELL_CSS = "html.cp-native-app body{" +
                "padding-top:var(--cp-app-top,57px) !important;" +
                "padding-bottom:var(--cp-app-bottom,65px) !important}"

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
                             'userLoginMessage', 'userLogoutMessage', 'videoMessage', 'coverUploadMessage'];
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
                send('App', 'openImage', [link.href]);
              }, true);
            })();
        """.trimIndent()
    }
}