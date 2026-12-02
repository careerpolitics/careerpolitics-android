package com.murari.careerpolitics.util

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import androidx.browser.customtabs.CustomTabsServiceConnection
import java.net.URISyntaxException

/**
 * Opens links that must leave the WebView:
 *  - http(s) in a Custom Tab
 *  - everything else (mailto:, tel:, intent:, market:, …) in the app that handles it
 *
 * Never throws when no handler is installed.
 */
object ExternalLinks {

    private const val LOG_TAG = "ExternalLinks"
    private const val EXTRA_BROWSER_FALLBACK_URL = "browser_fallback_url"

    // Local schemes are never handed to other apps (file:// would also throw FileUriExposedException)
    private val blockedSchemes = setOf("file", "content", "javascript", "about", "data", "blob")

    fun open(context: Context, uri: Uri) {
        when (val scheme = uri.scheme?.lowercase()) {
            "http", "https" -> openInCustomTab(context, uri)
            "intent" -> openIntentUri(context, uri)
            null, in blockedSchemes -> Logger.w(LOG_TAG, "Blocked $scheme link")
            else -> startBrowsable(context, Intent(Intent.ACTION_VIEW, uri))
        }
    }

    fun openInCustomTab(context: Context, uri: Uri) {
        try {
            CustomTabsIntent.Builder()
                // Same white/black as the site's header, following the app's light/dark (the site's setting)
                .setColorScheme(
                    if (AppTheme.isDark(context)) CustomTabsIntent.COLOR_SCHEME_DARK else CustomTabsIntent.COLOR_SCHEME_LIGHT
                )
                .setColorSchemeParams(CustomTabsIntent.COLOR_SCHEME_LIGHT, toolbarColors(Color.WHITE))
                .setColorSchemeParams(CustomTabsIntent.COLOR_SCHEME_DARK, toolbarColors(Color.BLACK))
                .setShowTitle(true)
                .setShareState(CustomTabsIntent.SHARE_STATE_ON)
                .build()
                .launchUrl(context, uri)
        } catch (e: ActivityNotFoundException) {
            Logger.w(LOG_TAG, "No browser available to open ${uri.scheme} link")
        }
    }

    private fun toolbarColors(color: Int) = CustomTabColorSchemeParams.Builder()
        .setToolbarColor(color)
        .setNavigationBarColor(color)
        .build()

    // ------------------------------------------------------------------
    // Warm-up: pre-starts the browser so Custom Tabs open faster
    // ------------------------------------------------------------------

    private var warmUpConnection: CustomTabsServiceConnection? = null

    /** Call while the app is visible (onStart). No-op without a Custom Tabs browser. */
    fun warmUp(context: Context) {
        if (warmUpConnection != null) return
        val appContext = context.applicationContext
        val browserPackage = CustomTabsClient.getPackageName(appContext, null) ?: return

        val connection = object : CustomTabsServiceConnection() {
            override fun onCustomTabsServiceConnected(name: ComponentName, client: CustomTabsClient) {
                client.warmup(0)
            }

            // Browser process died: the binding stays and reconnects by itself, so keep the
            // reference (releaseWarmUp must still be able to unbind it)
            override fun onServiceDisconnected(name: ComponentName) = Unit
        }
        if (CustomTabsClient.bindCustomTabsService(appContext, browserPackage, connection)) {
            warmUpConnection = connection
        }
    }

    /** Call when the app leaves the foreground (onStop). */
    fun releaseWarmUp(context: Context) {
        val connection = warmUpConnection ?: return
        warmUpConnection = null
        try {
            context.applicationContext.unbindService(connection)
        } catch (_: IllegalArgumentException) {
            // Already unbound
        }
    }

    private fun openIntentUri(context: Context, uri: Uri) {
        val intent = try {
            Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME)
        } catch (e: URISyntaxException) {
            Logger.w(LOG_TAG, "Malformed intent: URI")
            return
        }
        // Like Chrome: web content may only reach activities that opted in to BROWSABLE,
        // never a specific component chosen by the page, and may not carry flags or
        // ClipData that would grant the target access to our FileProvider URIs.
        intent.component = null
        intent.selector = null
        intent.flags = 0
        intent.clipData = null
        if (intent.data?.scheme?.lowercase() in blockedSchemes) {
            Logger.w(LOG_TAG, "Blocked intent: URI with local data scheme")
            return
        }
        if (startBrowsable(context, intent)) return

        val fallback = intent.getStringExtra(EXTRA_BROWSER_FALLBACK_URL)?.let(Uri::parse) ?: return
        if (fallback.scheme.equals("https", ignoreCase = true) ||
            fallback.scheme.equals("http", ignoreCase = true)
        ) {
            openInCustomTab(context, fallback)
        }
    }

    private fun startBrowsable(context: Context, intent: Intent): Boolean {
        intent.addCategory(Intent.CATEGORY_BROWSABLE)
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            Logger.w(LOG_TAG, "No app can handle ${intent.scheme} link")
            false
        } catch (e: SecurityException) {
            Logger.w(LOG_TAG, "Not allowed to open ${intent.scheme} link", e)
            false
        }
    }
}
