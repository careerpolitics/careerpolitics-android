package com.murari.careerpolitics.util

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.MainThread
import androidx.core.net.toUri
import com.murari.careerpolitics.config.AppConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.coroutines.resume

/**
 * Saves website pages as web archives (MHTML: the page with its styles and images) using an
 * off-screen WebView that shares the app's cookies, so pages render signed in, like in the app.
 * Saved copies open in the app's WebView; their scripts don't run.
 */
@MainThread
class PageSaver(context: Context) {

    private var pageLoaded: CompletableDeferred<Boolean>? = null

    // The off-screen renderer crashed or was killed: this WebView can't be used any more
    private var rendererGone = false

    @SuppressLint("SetJavaScriptEnabled")
    private val webView = WebView(context.applicationContext).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        // Marked, so the site doesn't count these background loads as visits (baseTracking.js)
        settings.userAgentString = AppConfig.userAgent + " " + PREFETCH_UA_TOKEN
        settings.allowFileAccess = false
        // A phone-sized viewport, so the page lays out (and loads its images) as it would on screen
        measure(
            View.MeasureSpec.makeMeasureSpec(WIDTH_PX, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(HEIGHT_PX, View.MeasureSpec.EXACTLY)
        )
        layout(0, 0, WIDTH_PX, HEIGHT_PX)
        webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                pageLoaded?.complete(true)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) pageLoaded?.complete(false)
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (request.isForMainFrame && response.statusCode >= 400) pageLoaded?.complete(false)
            }

            // Don't take the app down with it; the remaining articles are saved on the next sync
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                rendererGone = true
                pageLoaded?.complete(false)
                return true
            }

            // Stay on our own pages (no external redirects)
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                !(request.isForMainFrame && AppConfig.isValidAppUrl(request.url.toString()))
        }
    }

    /** Loads [url] and saves it to [file]. @return `true` if the copy was saved. */
    suspend fun save(url: String, file: File): Boolean {
        if (rendererGone) return false
        val loaded = CompletableDeferred<Boolean>().also { pageLoaded = it }
        webView.loadUrl(url)
        if (withTimeoutOrNull(LOAD_TIMEOUT_MS) { loaded.await() } != true) {
            webView.stopLoading()
            return false
        }
        // Not a copy of the article if the site redirected (e.g. to sign-in or another page)
        val finalUrl = webView.url.orEmpty()
        if (!AppConfig.isValidAppUrl(finalUrl) || finalUrl.toUri().path != url.toUri().path) return false

        webView.evaluateJavascript(preparePageJs(), null)
        delay(SETTLE_MS) // lazy images start loading once they're eager
        if (rendererGone) return false

        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        val savedPath = suspendCancellableCoroutine { continuation ->
            webView.saveWebArchive(tmp.absolutePath, false) { path -> continuation.resume(path) }
        }
        return if (savedPath != null && tmp.length() > 0 && tmp.renameTo(file)) {
            true
        } else {
            tmp.delete()
            false
        }
    }

    /**
     * Loads [url] without saving it, so the page and the requests it makes (e.g. the Reading List's
     * articles) are fresh in the cache the app's WebView shares. @return `true` if it loaded.
     */
    suspend fun warmUp(url: String): Boolean {
        if (rendererGone) return false
        val loaded = CompletableDeferred<Boolean>().also { pageLoaded = it }
        webView.loadUrl(url)
        if (withTimeoutOrNull(LOAD_TIMEOUT_MS) { loaded.await() } != true) {
            webView.stopLoading()
            return false
        }
        delay(SETTLE_MS) // the page's own requests finish
        return !rendererGone
    }

    fun destroy() {
        pageLoaded?.cancel()
        if (!rendererGone) webView.stopLoading()
        webView.destroy()
    }

    private companion object {
        const val WIDTH_PX = 1080
        const val HEIGHT_PX = 2340
        const val LOAD_TIMEOUT_MS = 30_000L
        const val SETTLE_MS = 2_500L
        const val EAGER_IMAGES = 12
        const val PREFETCH_UA_TOKEN = "CareerPoliticsPrefetch"

        // Saved copies open without the app's start-of-page script (their scripts don't run), so the
        // room for the app's bars is baked in, at the sizes last seen in the app (status bar + top bar,
        // tabs + gesture area), and images below the fold are loaded before saving.
        fun preparePageJs(): String {
            val css = "html.cp-native-app body{padding-top:${WebViewManager.shellTopDp}px !important;" +
                    "padding-bottom:${WebViewManager.shellBottomDp}px !important}"
            return """
                (function () {
                  document.documentElement.classList.add('cp-native-app');
                  var style = document.createElement('style');
                  style.textContent = ${org.json.JSONObject.quote(css)};
                  (document.head || document.documentElement).appendChild(style);
                  // The first images only: all of them would crowd the small shared WebView cache
                  Array.prototype.slice.call(document.querySelectorAll('img[loading="lazy"]'), 0, $EAGER_IMAGES)
                    .forEach(function (img) { img.loading = 'eager'; });
                })();
            """.trimIndent()
        }
    }
}
