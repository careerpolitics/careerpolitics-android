package com.murari.careerpolitics.util.network

import android.app.Activity
import android.os.Looper
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.webclients.CustomWebViewClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import kotlin.jvm.java

/** Offline fallback: a page that fails is retried from the cache, then shown as the offline page. */
@RunWith(AndroidJUnit4::class)
class OfflineWebViewClientRobolectricTest {

    private val page = "https://careerpolitics.com/jobs/ssc-cgl-2026"

    private lateinit var webView: WebView
    private lateinit var client: OfflineWebViewClient
    private var cacheModeRestored = 0

    private val host = object : CustomWebViewClient.Host {
        override fun onPageVisible() = Unit
        override fun onHistoryChanged() = Unit
        override fun onRendererGone(webView: WebView) = Unit
        override fun onGoogleNativeSignInRequested(url: String) = Unit
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        webView = WebView(activity)
        activity.setContentView(webView)
        webView.settings.cacheMode = WebSettings.LOAD_DEFAULT
        client = OfflineWebViewClient(context, webView, CoroutineScope(Job()), host) {
            cacheModeRestored++
            webView.settings.cacheMode = WebSettings.LOAD_DEFAULT
        }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun lastLoaded(): String? = shadowOf(webView).lastLoadedUrl

    @Test
    fun `a page that can't be reached is retried from the cache`() {
        client.onPageFailed(webView, page, WebViewClient.ERROR_HOST_LOOKUP, "GET")
        idle()

        assertEquals(WebSettings.LOAD_CACHE_ONLY, webView.settings.cacheMode)
        assertEquals(page, lastLoaded())
    }

    @Test
    fun `not in the cache either - the offline page, and the cache mode goes back`() {
        client.onPageFailed(webView, page, WebViewClient.ERROR_HOST_LOOKUP, "GET")
        idle()
        client.onPageFailed(webView, page, WebViewClient.ERROR_UNKNOWN, "GET")
        idle()

        assertEquals(AppConfig.OFFLINE_PAGE_URL, lastLoaded())
        assertEquals(1, cacheModeRestored)
        assertEquals(WebSettings.LOAD_DEFAULT, webView.settings.cacheMode)
    }

    @Test
    fun `back online, the offline page goes back to the real page`() {
        client.onPageFailed(webView, page, WebViewClient.ERROR_HOST_LOOKUP, "GET")
        idle()
        client.onPageFailed(webView, page, WebViewClient.ERROR_UNKNOWN, "GET")
        idle()

        assertEquals(CustomWebViewClient.Reconnect.RELOADED, client.reloadAfterReconnect(webView))
    }

    @Test
    fun `a form that fails while connected isn't retried from the cache`() {
        client.onPageFailed(webView, page, WebViewClient.ERROR_CONNECT, "POST")
        idle()

        assertEquals(AppConfig.OFFLINE_PAGE_URL, lastLoaded())
        assertEquals(WebSettings.LOAD_DEFAULT, webView.settings.cacheMode)
    }

    @Test
    fun `other errors and other sites are left alone while connected`() {
        client.onPageFailed(webView, page, WebViewClient.ERROR_BAD_URL, "GET")
        client.onPageFailed(webView, "https://evil.example/", WebViewClient.ERROR_HOST_LOOKUP, "GET")
        idle()

        assertNull(lastLoaded())
        assertTrue(webView.settings.cacheMode == WebSettings.LOAD_DEFAULT)
    }

    @Test
    fun `a page loaded online needs nothing after reconnecting`() {
        assertEquals(CustomWebViewClient.Reconnect.NOTHING, client.reloadAfterReconnect(webView))
    }
}
