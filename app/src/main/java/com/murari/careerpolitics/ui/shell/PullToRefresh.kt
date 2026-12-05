package com.murari.careerpolitics.ui.shell

import android.webkit.WebView
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.databinding.ActivityMainBinding

/**
 * The app's pull-to-refresh over the page (the site skips its JS one in the app). A reload would throw away a
 * half-written post or comment, and swipes inside the editor are meant for its own scrolling: it's off while typing,
 * on editor and focused pages, and while a page's bottom sheet is open.
 *
 * [retryRealPage]: on the offline page or a saved copy, load the real page instead; false if it isn't one.
 */
class PullToRefresh(
    private val binding: () -> ActivityMainBinding?,
    private val shellBars: ShellBars,
    private val isFocusedPage: () -> Boolean,
    private val retryRealPage: (WebView) -> Boolean
) {

    /** A page's bottom sheet (job / test filters) is open. */
    var sheetOpen = false
        set(value) {
            field = value
            updateEnabled()
        }

    fun attach() {
        val swipeRefresh = binding()?.swipeRefresh ?: return
        // Only when the page itself is scrolled to the top
        swipeRefresh.setOnChildScrollUpCallback { _, _ -> (binding()?.webView?.scrollY ?: 0) > 0 }
        swipeRefresh.setOnRefreshListener {
            val webView = binding()?.webView ?: return@setOnRefreshListener
            if (!retryRealPage(webView)) webView.reload()
        }
    }

    fun updateEnabled() {
        val b = binding() ?: return
        val path = b.webView.url?.takeIf { AppConfig.isValidAppUrl(it) }?.let(ShellRoutes::pathOf).orEmpty()
        b.swipeRefresh.isEnabled =
            !shellBars.keyboardVisible && !ShellRoutes.isEditorPath(path) && !isFocusedPage() && !sheetOpen
    }

    /** The page finished loading. */
    fun done() {
        binding()?.swipeRefresh?.isRefreshing = false
    }
}
