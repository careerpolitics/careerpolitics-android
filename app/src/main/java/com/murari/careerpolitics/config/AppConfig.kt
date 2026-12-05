package com.murari.careerpolitics.config

import com.murari.careerpolitics.BuildConfig
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Centralized application configuration.
 *
 * This object provides compile-time constants injected via BuildConfig and runtime configuration.
 * All configuration values should be accessed through this single source of truth.
 *
 * Architecture Decision:
 * - Using object (singleton) for simplicity since config is read-only after initialization
 * - For DI-heavy apps, convert to interface + implementation with Hilt/Koin injection
 * - All values are compile-time constants where possible for dead code elimination
 */
object AppConfig {

    // ============================================================================
    // Network Configuration
    // ============================================================================

    /** Base URL for the application */
    val baseUrl: String = BuildConfig.BASE_URL

    /** Base domain (for validation and network checks) */
    val baseDomain: String = BuildConfig.BASE_DOMAIN

    /** WebView user agent string */
    val userAgent: String = BuildConfig.USER_AGENT

    /** Google OAuth web client ID for native Android sign-in */
    val googleWebClientId: String = BuildConfig.GOOGLE_WEB_CLIENT_ID

    // ============================================================================
    // Push Notification Configuration
    // ============================================================================

    /** Firebase topic for broadcast notifications */
    val firebaseBroadcastTopic: String = BuildConfig.FIREBASE_TOPIC

    // ============================================================================
    // WebView Configuration
    // ============================================================================

    /** Enable WebView remote debugging (debug builds only) */
    val enableWebViewDebugging: Boolean = BuildConfig.ENABLE_WEBVIEW_DEBUG

    /** Enable JavaScript in WebView */
    val enableJavaScript: Boolean = true // Always true for this app

    /** Enable DOM storage in WebView */
    val enableDomStorage: Boolean = true


    // ============================================================================
    // Media & Player Configuration
    // ============================================================================

    /** Podcast playback tick interval in milliseconds */
    const val PODCAST_TICK_INTERVAL_MS = 1000L

    // ============================================================================
    // Feature Flags
    // ============================================================================

    /** Longest the splash screen waits for the first page to paint */
    const val SPLASH_SCREEN_MAX_MS = 2500L

    /** Bundled page shown when the main page can't load offline */
    const val OFFLINE_PAGE_URL = "file:///android_asset/offline.html"

    // ============================================================================
    // Security Configuration
    // ============================================================================

    /** Absolute URL for a site path, e.g. `url("users/devices")` — exactly one `/` between parts. */
    fun url(path: String): String = baseUrl.trimEnd('/') + "/" + path.trimStart('/')

    /**
     * Validate that a URL is an https page of the site: the base domain or www (exact host, not substring).
     * Rejects other schemes (javascript:, content:, file:, http:) even if the host matches.
     */
    fun isValidAppUrl(url: String): Boolean {
        // OkHttp's parser: http(s) only, browser-style (WHATWG) parsing, canonical lowercase host,
        // and plain JVM — so this is unit-testable without android.net.Uri.
        val httpUrl = url.toHttpUrlOrNull() ?: return false
        if (!httpUrl.isHttps) return false
        // Not any subdomain: a forgotten one (pointing at a service that's gone) would be someone else's page
        // inside the app. Same hosts as the App Links and the JS bridge.
        return httpUrl.host == baseDomain || httpUrl.host == "www.$baseDomain"
    }

    /** Application ID for backend registration */
    val applicationId: String = BuildConfig.APPLICATION_ID

    const val LOG_TAG = "CareerPolitics"
}
