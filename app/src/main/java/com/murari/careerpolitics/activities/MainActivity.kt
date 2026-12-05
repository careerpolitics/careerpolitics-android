package com.murari.careerpolitics.activities

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.ContextMenu
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.snackbar.Snackbar
import com.murari.careerpolitics.BuildConfig
import com.murari.careerpolitics.R
import com.murari.careerpolitics.auth.WebViewGoogleSignIn
import com.murari.careerpolitics.billing.PlayBillingPage
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.databinding.ActivityMainBinding
import com.murari.careerpolitics.media.PodcastPlayer
import com.murari.careerpolitics.services.NotificationGroupManager
import com.murari.careerpolitics.ui.OpenUrlResult
import com.murari.careerpolitics.ui.image.ImageViewerActivity
import com.murari.careerpolitics.ui.search.SearchActivity
import com.murari.careerpolitics.ui.settings.SettingsActivity
import com.murari.careerpolitics.ui.shell.EditorImageUpload
import com.murari.careerpolitics.ui.shell.FullscreenVideo
import com.murari.careerpolitics.ui.shell.LinkContextMenu
import com.murari.careerpolitics.ui.shell.NativeLists
import com.murari.careerpolitics.ui.shell.NotificationBadge
import com.murari.careerpolitics.ui.shell.NotificationPermissionPrompt
import com.murari.careerpolitics.ui.shell.OfflineBar
import com.murari.careerpolitics.ui.shell.PageLoading
import com.murari.careerpolitics.ui.shell.PageMode
import com.murari.careerpolitics.ui.shell.PodcastControls
import com.murari.careerpolitics.ui.shell.PullToRefresh
import com.murari.careerpolitics.ui.shell.ShellBars
import com.murari.careerpolitics.ui.shell.ShellDrawer
import com.murari.careerpolitics.ui.shell.ShellRoutes
import com.murari.careerpolitics.ui.shell.ShellRoutes.Tab
import com.murari.careerpolitics.ui.shell.ShellTabs
import com.murari.careerpolitics.ui.shell.WebBack
import com.murari.careerpolitics.ui.shell.WebFileChooser
import com.murari.careerpolitics.util.AndroidWebViewBridge
import com.murari.careerpolitics.util.AppPreferences
import com.murari.careerpolitics.util.AppShortcuts
import com.murari.careerpolitics.util.AppTheme
import com.murari.careerpolitics.util.ExternalLinks
import com.murari.careerpolitics.util.IntentHandler
import com.murari.careerpolitics.util.NavigationLinks
import com.murari.careerpolitics.util.OfflineArticles
import com.murari.careerpolitics.util.PlayUpdates
import com.murari.careerpolitics.util.SiteBrandColors
import com.murari.careerpolitics.util.UserSession
import com.murari.careerpolitics.util.WebViewManager
import com.murari.careerpolitics.util.WebViewScripts
import com.murari.careerpolitics.util.network.NetworkUtils
import com.murari.careerpolitics.webclients.CustomWebChromeClient
import com.murari.careerpolitics.webclients.CustomWebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The app: the site in a WebView inside a native frame (top bar, menu drawer, tabs, offline bar, podcast player), and
 * the Jobs and Mock tests tabs as native lists. The frame's parts live in ui/shell (ShellBars, ShellTabs, ShellDrawer,
 * PageMode, NativeLists, â€¦); this activity wires them to the page and to each other: where a page opens, sign-in,
 * intents, the splash, the site's theme and the WebView's lifecycle.
 */
class MainActivity : BaseActivity<ActivityMainBinding>(),
    CustomWebChromeClient.CustomListener,
    CustomWebViewClient.Host {

    // Shared by the JS bridge (web podcast player) and the native mini-player
    private val podcastPlayer = PodcastPlayer(this, lifecycleScope)

    // Notification permission is asked when someone signs in, not on first launch
    private val webViewBridge = AndroidWebViewBridge(
        context = this,
        scope = lifecycleScope,
        podcastPlayer = podcastPlayer,
        onCoverUploadRequested = { ratio -> editorImageUpload.pickCover(ratio) },
        onImageUploadRequested = { editorImageUpload.pickBodyImage() },
        onUserSignedIn = { notificationPermission.askIfNeeded() },
        onUserInfo = ::onUserInfo
    )
    private var webViewManager: WebViewManager? = null

    // CP++ through Google Play: the page asks (billingMessage), the server verifies and activates
    private val playBillingPage = PlayBillingPage(this, lifecycleScope) { message -> sendBridgeEvent("billing", message) }

    // In-app updates (priority from release.yml); a downloaded flexible update offers the restart
    private val playUpdates = PlayUpdates(this, lifecycleScope, onDownloaded = ::offerUpdateRestart)

    // Editor images (cover, body): Photo Picker â†’ crop/scale â†’ upload (CoverImageUploader)
    private val editorImageUpload = EditorImageUpload(this, lifecycleScope, csrfToken = ::pageCsrfToken, send = ::sendBridgeEvent)

    // <input type=file>, embedded video fullscreen, the notification permission, Google sign-in
    private val fileChooser = WebFileChooser(this)
    private val fullscreenVideo = FullscreenVideo(this)
    private val notificationPermission = NotificationPermissionPrompt(this, ::snackbarAboveTabs)
    private val googleSignIn: WebViewGoogleSignIn = WebViewGoogleSignIn(this, lifecycleScope) { usableWebView() }

    // The frame around the page: bars (hide on scroll, room for them), offline bar, podcast player, loading
    private val shellBars: ShellBars = ShellBars(
        context = this,
        binding = { binding },
        onShellInsets = { top, bottom, topVisible, bottomVisible ->
            webViewManager?.setShellInsets(top, bottom, topVisible, bottomVisible)
            nativeLists.setInsets(top, bottom)
        },
        onKeyboardChanged = { pullToRefresh.updateEnabled() }
    )
    private val offlineBar: OfflineBar = OfflineBar(
        context = this,
        scope = lifecycleScope,
        binding = { binding },
        reloadAfterReconnect = ::reloadAfterReconnect,
        onBackOnline = {
            startOfflineSync()
            nativeLists.onBackOnline()
        },
        onRefreshTapped = { binding?.webView?.reload() }
    )
    private val podcastControls = PodcastControls(this, podcastPlayer)
    private val pageLoading: PageLoading = PageLoading(this, { binding }, shellBars, ::pageBackground)

    // Tabs (some of them native lists), the menu drawer and the bell's badge
    private val tabs: ShellTabs = ShellTabs(this, { binding }, { nativeLists }, ::openPage, ::scrollPageToTop)
    private val nativeLists: NativeLists = NativeLists(
        activity = this,
        binding = { binding },
        pageBackground = ::pageBackground,
        openPage = ::loadInWebView,
        webListUrl = tabs::rootUrl,
        onShownChanged = ::onNativeListShownChanged,
        askForAlerts = { request -> notificationPermission.askForAlerts(request) },
        snackbar = ::snackbarAboveTabs
    )
    private val drawer: ShellDrawer = ShellDrawer(
        activity = this,
        binding = { binding },
        links = { tabs.links },
        tabPaths = tabs::paths,
        onOpenPath = ::loadSitePath,
        onOpenUrl = ::openLink,
        onOpenAppSettings = { openUrlFromScreen.launch(SettingsActivity.newIntent(this)) }
    )
    private val badge: NotificationBadge = NotificationBadge(this) { binding }

    // What the page is (focused page, mock test), back, pull-to-refresh
    private val webBack: WebBack = WebBack(this) { binding?.webView }
    private val pageMode: PageMode = PageMode(
        activity = this,
        binding = { binding },
        shellBars = shellBars,
        jobsPath = tabs::jobsPath,
        onNotificationsPage = { notificationPermission.offerOnNotificationsPage() },
        goBack = ::goBack,
        openMockTests = { openPage(tabs.rootUrl(Tab.MOCK_EXAMS)) }
    )
    private val pullToRefresh: PullToRefresh = PullToRefresh(
        binding = { binding },
        shellBars = shellBars,
        isFocusedPage = { pageMode.focused },
        // On the offline page or a saved copy, retry the real page (the entry behind it)
        retryRealPage = { webView ->
            webViewManager?.webViewClient?.reloadAfterReconnect(webView) == CustomWebViewClient.Reconnect.RELOADED
        }
    )

    // Native screens (search, settings) hand back a page to open
    private val openUrlFromScreen = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        OpenUrlResult.urlFrom(result)?.let(::openPage)
    }

    private var lastHistoryUrl: String? = null
    // The site's light/dark as last reported (null: not yet, the app's own mode until then)
    private var siteDark: Boolean? = null

    // Saving Reading List articles for offline; stops while the app is in the background
    private var offlineSyncJob: Job? = null
    // Signed out: the previous user's pages leave the history once the next page shows
    private var clearHistoryOnNextPage = false

    private var isSplashScreenReady = false

    // Set once the WebView renderer is gone: that WebView is destroyed and the activity is
    // being recreated, so nothing may touch binding.webView any more
    private var rendererGone = false
    private var urlToReloadAfterRendererGone: String? = null

    override fun inflateBinding(inflater: LayoutInflater) = ActivityMainBinding.inflate(inflater)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Keep the splash until the first page paints (onPageVisible), capped below â€” on a cold
        // start only. On a recreate (dark-mode switch, renderer crash) there's no system splash,
        // and the keep-condition would just block drawing.
        isSplashScreenReady = savedInstanceState != null
        val splashScreen = installSplashScreen()
        splashScreen.setKeepOnScreenCondition { !isSplashScreenReady }

        // BaseActivity enables edge-to-edge (transparent bars, icon colours follow dark mode)
        super.onCreate(savedInstanceState)
        binding?.let {
            // Added later = higher priority: the drawer closes first, then video fullscreen, then a mock test asks,
            // then a native list, then the page history
            onBackPressedDispatcher.addCallback(this, webBack.callback)
            onBackPressedDispatcher.addCallback(this, nativeLists.backCallback)
            onBackPressedDispatcher.addCallback(this, pageMode.mockTestBackCallback)
            onBackPressedDispatcher.addCallback(this, fullscreenVideo.backCallback)
            onBackPressedDispatcher.addCallback(this, drawer.backCallback)

            fileChooser.deleteOldCameraFiles(lifecycleScope)

            tabs.links = NavigationLinks.cached(this)
            googleSignIn.init()
            initWebView(it.webView)
            shellBars.attach(it.webView)
            setupTopBar()
            drawer.attach()
            tabs.attach()
            pullToRefresh.attach()
            pageLoading.attach()
            nativeLists.attach()
            podcastControls.attach(it.miniPlayer)
            refreshUser()
            refreshNavigationLinks()
            badge.watchPushes()

            // The camera or photo picker may have outlived the previous process
            fileChooser.restoreState(savedInstanceState)
            editorImageUpload.restoreState(savedInstanceState)
            val reloadUrl = savedInstanceState?.getString(STATE_RELOAD_URL)
            // Like the web: the home feed first; signing in is the site's own flow (Account â–º Log in)
            when {
                reloadUrl != null -> it.webView.loadUrl(reloadUrl)
                savedInstanceState != null -> it.webView.loadUrl(AppConfig.baseUrl)
                !handleIncomingIntent(intent) -> it.webView.loadUrl(AppConfig.baseUrl)
            }
            nativeLists.restoreState(savedInstanceState)
            updateBackCallbacks()
            // The launcher keeps them: published again only after an update (5 system calls on every start before)
            if (AppPreferences.shortcutsVersion(this) != BuildConfig.VERSION_CODE) {
                AppShortcuts.publish(this)
                AppPreferences.setShortcutsVersion(this, BuildConfig.VERSION_CODE)
            }

            // Don't hold the splash forever if the first page is slow or fails
            lifecycleScope.launch {
                delay(AppConfig.SPLASH_SCREEN_MAX_MS)
                dismissSplashScreen()
            }
        }
    }

    // ------------------------------------------------------------------
    // Where pages open
    // ------------------------------------------------------------------

    /** A page from the app's frame (tabs, drawer, bell, other screens): a tab's native list, or the WebView. */
    private fun openPage(url: String) {
        if (tabs.showNativeListFor(url)) return
        loadInWebView(url)
    }

    private fun loadInWebView(url: String) {
        nativeLists.hide(syncTabs = false)
        usableWebView()?.loadUrl(url)
    }

    private fun loadSitePath(path: String) = openPage(AppConfig.url(path))

    /** Our pages open in the app; other sites (a link the admin added) in a Custom Tab. */
    private fun openLink(url: String) {
        if (AppConfig.isValidAppUrl(url)) openPage(url) else ExternalLinks.open(this, url.toUri())
    }

    private fun isOnPath(path: String): Boolean =
        ShellRoutes.pathOf(binding?.webView?.url) == "/$path".trimEnd('/')

    private fun scrollPageToTop() {
        usableWebView()?.let(WebViewScripts::scrollToTop)
    }

    /** The WebView, unless its renderer is gone (then it's destroyed and the activity is being recreated). */
    private fun usableWebView(): WebView? = binding?.webView?.takeUnless { rendererGone }

    // ------------------------------------------------------------------
    // Top bar, signed-in user, the site's links
    // ------------------------------------------------------------------

    private fun setupTopBar() {
        val b = binding ?: return
        b.topBarAvatar.setOnClickListener { drawer.open() }
        b.topBarSearch.setOnClickListener { openUrlFromScreen.launch(SearchActivity.newIntent(this)) }
        b.topBarNotifications.setOnClickListener {
            badge.show(0) // the site sends the real count once the page loads
            if (nativeLists.shown == null && isOnPath("notifications")) b.webView.reload() else loadSitePath("notifications")
        }
        // Focused pages (sign-in, editor) opened straight from a shortcut have nothing behind them
        b.focusedBack.setOnClickListener {
            val canGoBack = pageMode.mockTestBackCallback.isEnabled || nativeLists.backCallback.isEnabled ||
                webBack.callback.isEnabled
            if (canGoBack) onBackPressedDispatcher.onBackPressed() else loadSitePath("")
        }
    }

    /** The page reported who's signed in ([userChanged]: a real sign-in or sign-out). */
    private fun onUserInfo(userChanged: Boolean) {
        refreshUser()
        if (userChanged) {
            refreshNavigationLinks() // some links are for signed-in users only
            nativeLists.userChanged()
            if (UserSession.userId(this) == null) {
                forgetSignedInPages()
            } else {
                // Signed in or switched account: nothing cached before may be shown offline to this user
                webViewManager?.clearCache()
                OfflineArticles.clear(this)
            }
            startOfflineSync(force = true)
        }
    }

    /**
     * Signed out: the next person to sign in on this phone must not land on (or go back to) the
     * previous user's pages, and their cached pages must not show offline.
     */
    private fun forgetSignedInPages() {
        val webView = binding?.webView ?: return
        webViewManager?.clearCache()
        webView.clearHistory()
        // Still on the sign-out page (the current entry stays): clear again once the next page shows
        clearHistoryOnNextPage = ShellRoutes.pathOf(webView.url) == ShellRoutes.SIGN_OUT_CONFIRM_PATH
        updateBackCallbacks()
    }

    private fun refreshUser() {
        if (UserSession.profile(this) == null) badge.show(0) // no stale unread count after signing out
        drawer.refreshUser()
    }

    /** The site's sidebar links (drawer's Explore / Other, and the Mock tests and Jobs tabs). */
    private fun refreshNavigationLinks() {
        lifecycleScope.launch {
            val changed = withContext(Dispatchers.IO) { NavigationLinks.refresh(applicationContext) }
            if (changed) {
                tabs.links = NavigationLinks.cached(this@MainActivity)
                drawer.refresh()
                tabs.syncWithPage()
            }
        }
    }

    // ------------------------------------------------------------------
    // The frame follows what shows
    // ------------------------------------------------------------------

    /** A native list was shown or hidden: the bars, tabs and back follow ([syncTabs] false: a page is loading). */
    private fun onNativeListShownChanged(syncTabs: Boolean) {
        val listShown = nativeLists.shown != null
        if (listShown) {
            shellBars.newPage()
            pageLoading.done()
        }
        if (listShown || syncTabs) pageMode.update(binding?.webView?.url, nativeList = listShown)
        pullToRefresh.updateEnabled()
        if (syncTabs) tabs.syncWithPage()
        updateBackCallbacks()
    }

    private fun updateBackCallbacks() {
        webBack.update(usable = !rendererGone)
        nativeLists.updateBackCallback()
    }

    /** Back in the page history; from a page opened from a native list, back to the list. */
    private fun goBack() {
        if (nativeLists.canGoBackToList()) nativeLists.backToList() else webBack.goBack()
    }

    // ------------------------------------------------------------------
    // Offline: reconnecting, saving the Reading List
    // ------------------------------------------------------------------

    /**
     * Back online: the offline page or a saved copy is replaced by the real page. A page that came from
     * the cache is reloaded if you haven't started reading it (still at the top).
     * @return `true` if it came from the cache and you're reading it: offer a refresh instead.
     */
    private fun reloadAfterReconnect(): Boolean {
        if (rendererGone || pageMode.mockTest) return false
        val webView = binding?.webView ?: return false
        return when (webViewManager?.webViewClient?.reloadAfterReconnect(webView)) {
            CustomWebViewClient.Reconnect.STALE -> if (webView.scrollY < RELOAD_IF_SCROLLED_LESS_THAN_PX) {
                webView.reload()
                false
            } else {
                // Under a native list nobody is reading it
                nativeLists.shown == null
            }
            else -> false
        }
    }

    /** Saves the Reading List for offline when due (Wi-Fi, every few hours, or [force]d on a change of user). */
    private fun startOfflineSync(force: Boolean = false) {
        if (!force && offlineSyncJob?.isActive == true) return
        offlineSyncJob = lifecycleScope.launch { OfflineArticles.syncIfDue(this@MainActivity, force) }
    }

    // ------------------------------------------------------------------
    // The page: bridge events, splash, theme
    // ------------------------------------------------------------------

    /** A `ForemMobile` event for the page ([namespace]: "billing", "coverUpload", "imageUpload", â€¦). */
    private fun sendBridgeEvent(namespace: String, message: Map<String, Any>) {
        if (rendererGone) return
        webViewManager?.webViewClient?.sendBridgeMessage(namespace, message)
    }

    /** A snackbar above the app's tabs, or null without a screen. */
    private fun snackbarAboveTabs(text: Int, duration: Int): Snackbar? {
        val b = binding ?: return null
        return Snackbar.make(b.root, text, duration).setAnchorView(b.bottomNav)
    }

    /** The signed-in page's Rails CSRF token, needed by /image_uploads. */
    private suspend fun pageCsrfToken(): String? = usableWebView()?.let { WebViewScripts.csrfToken(it) }

    /** The site's page colour (light grey / black): behind the page, under hidden bars, behind native lists. */
    private fun pageBackground(): Int =
        if (siteDark ?: AppTheme.isNight(resources.configuration)) Color.BLACK else getColor(R.color.page_background_light)

    private fun dismissSplashScreen() {
        if (isSplashScreenReady) return
        isSplashScreenReady = true
        // Signed in: ask (with an explanation, not too often), also people who signed in before this version and
        // were never asked; signed out: just subscribe if notifications are allowed
        if (UserSession.userId(this) != null) {
            notificationPermission.askIfNeeded()
            playBillingPage.reportUnfinishedPurchases()
        } else {
            notificationPermission.subscribeIfAllowed()
        }
    }

    /**
     * The site applied its light/dark theme (`update_color_mode`). The app follows the user's setting
     * ([preference], see AppTheme), which recreates this screen if it changed; until then the page
     * background follows the page.
     */
    private fun applySiteColorMode(isDark: Boolean, preference: String?) {
        if (rendererGone) return
        siteDark = isDark
        AppTheme.fromSitePreference(preference)?.let { AppTheme.update(this, it) }
        // The site's own page colours (light grey / black) behind the page and under hidden bars
        val background = pageBackground()
        binding?.root?.setBackgroundColor(background)
        binding?.webView?.setBackgroundColor(background)
        // Icons follow the app's own mode, like the status-bar strip and the bars behind them: never
        // white on white (or black on black) while the page and the app briefly differ
        val appDark = AppTheme.isNight(resources.configuration)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !appDark
            isAppearanceLightNavigationBars = !appDark
        }
    }

    /** A flexible update finished downloading: restart into it when the person is ready (not during a test). */
    private fun offerUpdateRestart() {
        if (pageMode.mockTest) return // offered again at the next start
        snackbarAboveTabs(R.string.update_downloaded, Snackbar.LENGTH_INDEFINITE)
            ?.setAction(R.string.update_restart) { playUpdates.completeUpdate() }
            ?.show()
    }

    // ------------------------------------------------------------------
    // Lifecycle
    // ------------------------------------------------------------------

    override fun onStart() {
        super.onStart()
        ExternalLinks.warmUp(this)
        webViewManager?.setTextZoom(AppPreferences.textZoom(this)) // may have changed in Settings
        podcastPlayer.connectIfRunning() // mini-player for a podcast still playing in the background
        offlineBar.start()
        // Came back online while in the background: handled like any reconnect; otherwise make sure no
        // offline page is left from a failed load
        val reconnected = offlineBar.update()
        if (!reconnected && !offlineBar.offline && NetworkUtils.isOnline(this)) {
            val client = webViewManager?.webViewClient
            val webView = usableWebView()
            if (client != null && webView != null && !pageMode.mockTest) client.reloadAfterReconnect(webView)
        }
        startOfflineSync() // on Wi-Fi, every few hours
        badge.refresh() // may have changed while the app was in the background
        nativeLists.onStart() // may have been switched off in Settings
        playUpdates.onStart()
        // Never in the middle of a test or while writing
        playUpdates.check(canInterrupt = !pageMode.mockTest && !pageMode.focused)
        usableWebView()?.let {
            it.onResume()
            it.resumeTimers()
        }
    }

    override fun onStop() {
        super.onStop()
        playUpdates.onStop()
        // The off-screen saver would stall in the background (timers paused): stop, finish next time
        offlineSyncJob?.cancel()
        ExternalLinks.releaseWarmUp(this)
        offlineBar.stop()
        // Stop page JS (timers, polling, animations) while in the background â€” except while the
        // native video player is up and still reporting progress to the page
        if (!webViewBridge.isVideoActive) {
            usableWebView()?.let {
                it.onPause()
                it.pauseTimers()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // Disconnects only â€” a playing podcast keeps going in PodcastService
        webViewBridge.release()
        playBillingPage.release()
        if (!rendererGone) webViewManager?.destroy()
    }

    // Only the current page's URL: WebView.saveState() serialises the whole back/forward list
    // (form data included), which can exceed the Binder limit (TransactionTooLargeException)
    // after a long session.
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val url = if (rendererGone) urlToReloadAfterRendererGone else binding?.webView?.url
        url?.takeIf { AppConfig.isValidAppUrl(it) }?.let { outState.putString(STATE_RELOAD_URL, it) }
        nativeLists.saveState(outState)
        // The camera or photo picker may outlive this process
        fileChooser.saveState(outState)
        editorImageUpload.saveState(outState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (rendererGone) return

        // A notification, link or shortcut during a mock test: ask first (the timer keeps running)
        val opensPage = intent.data != null || intent.getStringExtra("url") != null ||
            intent.action == AppShortcuts.ACTION_SEARCH || intent.action == Intent.ACTION_SEND
        if (pageMode.mockTest && opensPage) {
            pageMode.confirmLeaveMockTest { handleIncomingIntent(intent) }
            return
        }
        handleIncomingIntent(intent)
    }

    /**
     * App links, launcher shortcuts, "Share to CareerPolitics" and notification taps.
     * @return `true` if the intent opened a page (so the home page shouldn't be loaded).
     */
    private fun handleIncomingIntent(intent: Intent?): Boolean {
        val webView = binding?.webView ?: return false
        if (intent?.action == AppShortcuts.ACTION_SEARCH) {
            intent.action = Intent.ACTION_MAIN // handled once
            openUrlFromScreen.launch(SearchActivity.newIntent(this))
            return false // the page underneath still needs loading
        }
        val opened = IntentHandler.handleAppLink(intent, webView) ||
                IntentHandler.handleShare(intent, webView) ||
                IntentHandler.handleNotification(intent, webView)
        // The page it opened shows, not a native list over it
        if (opened) nativeLists.hide(syncTabs = false)
        return opened
    }

    private fun initWebView(webView: WebView) {
        webViewManager = WebViewManager(
            webView = webView,
            bridge = webViewBridge,
            scope = lifecycleScope,
            chromeClientListener = this,
            host = this,
            onSiteColorModeChanged = ::applySiteColorMode,
            onNotificationCountChanged = badge::show,
            onOpenImage = { url, description -> startActivity(ImageViewerActivity.newIntent(this, url, description)) },
            onSheetStateChanged = { open -> pullToRefresh.sheetOpen = open },
            onLeaveMockTest = { if (pageMode.mockTest) pageMode.confirmLeaveMockTest() },
            onAlertsTurnedOn = { request -> notificationPermission.askForAlerts(request) },
            onBillingMessage = { json -> playBillingPage.onMessage(json) }
        ).also { it.setup() }

        // Long-press on links and images â†’ onCreateContextMenu
        registerForContextMenu(webView)
    }

    // ------------------------------------------------------------------
    // CustomWebViewClient.Host
    // ------------------------------------------------------------------

    override fun onPageStarted(url: String?) {
        // Under a native list (going back behind it) nobody sees the page load
        if (nativeLists.shown == null) pageLoading.started(url)
    }

    override fun onPageVisible() {
        pageLoading.done()
        dismissSplashScreen()
        shellBars.applyShellInsets() // each page starts with the default room for the bars
        val webView = binding?.webView ?: return
        if (clearHistoryOnNextPage && ShellRoutes.pathOf(webView.url) != ShellRoutes.SIGN_OUT_CONFIRM_PATH) {
            clearHistoryOnNextPage = false
            webView.clearHistory()
            updateBackCallbacks()
        }
        // The drawer's Create account button matches the site's (admin brand colour)
        val dark = siteDark == true
        webViewManager?.readSiteBrandColors { colors ->
            if (colors != null) SiteBrandColors.save(this, dark, colors)
        }
    }

    override fun onPageFinished(url: String?) {
        pageLoading.done()
    }

    override fun onHistoryChanged() {
        updateBackCallbacks()
        val listShown = nativeLists.shown != null
        val url = binding?.webView?.url
        if (url != lastHistoryUrl) {
            lastHistoryUrl = url
            offlineBar.pageChanged()
            if (!listShown) {
                shellBars.newPage()
                // A page back from the back/forward cache paints no new first frame: tell it the bars' room now
                shellBars.applyShellInsets()
            }
        }
        pageMode.update(url, nativeList = listShown)
        tabs.syncWithPage()
        pullToRefresh.updateEnabled()
        offlineBar.update()
        // The site marks everything read when its notifications page opens: clear the phone's too
        if (!listShown && isOnPath("notifications")) NotificationGroupManager.cancelAll(this)
    }

    override fun onRendererGone(webView: WebView) {
        if (rendererGone) return
        rendererGone = true
        urlToReloadAfterRendererGone = webView.url?.takeIf { AppConfig.isValidAppUrl(it) } ?: AppConfig.baseUrl
        webBack.callback.isEnabled = false
        onHideFullscreen()
        webViewBridge.release()
        webViewManager?.release()

        // The dead WebView must be removed and destroyed before anything else uses it; then
        // recreate the activity (fresh WebView from the layout) and reload the page there
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.destroy()
        recreate()
    }

    override fun onGoogleNativeSignInRequested(url: String) = googleSignIn.start()

    // ------------------------------------------------------------------
    // CustomWebChromeClient.CustomListener
    // ------------------------------------------------------------------

    override fun onPageProgress(progress: Int) {
        pageLoading.progress(progress)
        if (progress >= 100) pullToRefresh.done()
    }

    override fun onShowFullscreen(view: View, callback: WebChromeClient.CustomViewCallback) =
        fullscreenVideo.show(view, callback)

    override fun onHideFullscreen() = fullscreenVideo.hide()

    override fun showFileChooser(
        filePathCallback: ValueCallback<Array<Uri>>,
        params: WebChromeClient.FileChooserParams?
    ) = fileChooser.show(filePathCallback, params)

    // Long-press on links and images
    override fun onCreateContextMenu(menu: ContextMenu, view: View, menuInfo: ContextMenu.ContextMenuInfo?) {
        super.onCreateContextMenu(menu, view, menuInfo)
        LinkContextMenu.populate(this, menu, view)
    }

    companion object {
        private const val RELOAD_IF_SCROLLED_LESS_THAN_PX = 200

        // Saved when the renderer died: the URL to load in the recreated activity
        private const val STATE_RELOAD_URL = "reload_url_after_renderer_gone"
    }
}
