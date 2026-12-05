package com.murari.careerpolitics.util

import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** App links, "Share to CareerPolitics" and notification taps (MainActivity is exported: any app can send these). */
@RunWith(AndroidJUnit4::class)
class IntentHandlerRobolectricTest {

    private lateinit var webView: WebView

    @Before
    fun setUp() {
        webView = WebView(ApplicationProvider.getApplicationContext())
    }

    private fun lastLoaded(): String? = shadowOf(webView).lastLoadedUrl

    @Test
    fun `an app link to the site opens in the WebView`() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://careerpolitics.com/jobs/ssc-cgl-2026"))

        assertTrue(IntentHandler.handleAppLink(intent, webView))
        assertEquals("https://careerpolitics.com/jobs/ssc-cgl-2026", lastLoaded())
    }

    @Test
    fun `links to other sites or schemes are not loaded`() {
        for (link in listOf("https://evil.example/careerpolitics.com", "http://careerpolitics.com/", "javascript:alert(1)",
                            "https://old.careerpolitics.com/")) {
            assertFalse(link, IntentHandler.handleAppLink(Intent(Intent.ACTION_VIEW, Uri.parse(link)), webView))
        }
        assertNull(lastLoaded())
    }

    @Test
    fun `a notification opens its page and is handled once`() {
        val intent = Intent().putExtra("url", "https://careerpolitics.com/notifications").putExtra("notification_type", "comment")

        assertTrue(IntentHandler.handleNotification(intent, webView))
        assertEquals("https://careerpolitics.com/notifications", lastLoaded())
        assertNull(intent.getStringExtra("url"))
        assertFalse(IntentHandler.handleNotification(intent, webView))
    }

    @Test
    fun `a notification with a foreign or javascript URL is ignored`() {
        assertFalse(IntentHandler.handleNotification(Intent().putExtra("url", "javascript:alert(document.cookie)"), webView))
        assertFalse(IntentHandler.handleNotification(Intent().putExtra("url", "https://evil.example/"), webView))
        assertNull(lastLoaded())
    }

    @Test
    fun `shared text opens the editor once`() {
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Worth reading")

        assertTrue(IntentHandler.handleShare(intent, webView))
        assertTrue(lastLoaded().orEmpty().startsWith("https://careerpolitics.com/new"))
        assertEquals(Intent.ACTION_MAIN, intent.action)
        assertFalse(IntentHandler.handleShare(intent, webView))
    }

    @Test
    fun `an empty share does nothing`() {
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "  ")

        assertFalse(IntentHandler.handleShare(intent, webView))
        assertNull(lastLoaded())
    }
}
