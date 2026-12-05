package com.murari.careerpolitics.util.network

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
import org.robolectric.Shadows.shadowOf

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
        webView = WebView(context)
        webView.settings.cacheMode = WebSettings.LOAD_DEFAULT
        client = OfflineWebViewClient(context, webView, CoroutineScope(Job()), host) {
            cacheModeRestored++
            webView.settings.cacheMode = WebSettings.LOAD_DEFAULT
        }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun lastLoaded(): String? = shadowOf(webView).lastLoadedUrl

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
