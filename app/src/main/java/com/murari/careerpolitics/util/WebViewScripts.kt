package com.murari.careerpolitics.util

import android.webkit.WebView
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import kotlin.coroutines.resume

/** Small scripts the app runs in the site's pages. */
object WebViewScripts {

    /** The signed-in page's Rails CSRF token (`<meta name="csrf-token">`), or null. */
    suspend fun csrfToken(webView: WebView): String? = suspendCancellableCoroutine { continuation ->
        webView.evaluateJavascript(
            "(function(){var m=document.querySelector('meta[name=\"csrf-token\"]');return m?m.content:null;})()"
        ) { raw ->
            // evaluateJavascript returns a JSON value: "\"token\"" or "null"
            val token = runCatching { JSONObject("{\"v\":$raw}").optStringOrNull("v") }.getOrNull()
            continuation.resume(token?.takeIf { it.isNotBlank() })
        }
    }

    fun scrollToTop(webView: WebView) {
        webView.evaluateJavascript("window.scrollTo({top: 0, behavior: 'smooth'})", null)
    }
}
