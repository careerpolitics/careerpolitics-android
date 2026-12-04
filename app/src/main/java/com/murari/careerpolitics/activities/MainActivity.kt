package com.murari.careerpolitics.activities

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationManagerCompat
import com.google.android.material.snackbar.Snackbar
import com.murari.careerpolitics.BuildConfig
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.util.Analytics
import com.murari.careerpolitics.util.Logger
import com.murari.careerpolitics.util.IntentHandler
import com.murari.careerpolitics.util.WebViewManager
import android.view.ContextMenu
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.messaging.FirebaseMessaging
import com.murari.careerpolitics.R
import com.murari.careerpolitics.auth.GoogleAuthManager
import com.murari.careerpolitics.databinding.ActivityMainBinding
import com.murari.careerpolitics.media.PodcastPlayer
import com.murari.careerpolitics.media.PodcastService
import com.murari.careerpolitics.ui.OpenUrlResult
import com.murari.careerpolitics.ui.image.ImageViewerActivity
import com.murari.careerpolitics.services.NotificationGroupManager
import com.murari.careerpolitics.ui.search.SearchActivity
import com.murari.careerpolitics.util.AppShortcuts
import com.murari.careerpolitics.util.CoverImageUploader
import com.murari.careerpolitics.util.optStringOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import kotlin.coroutines.resume
import com.murari.careerpolitics.ui.settings.SettingsActivity
import com.murari.careerpolitics.ui.shell.MiniPlayer
import com.murari.careerpolitics.ui.shell.NowPlayingSheet
import com.murari.careerpolitics.ui.theme.CareerPoliticsTheme
import com.murari.careerpolitics.util.AlertPermissionRequest
import com.murari.careerpolitics.util.AndroidWebViewBridge
import com.murari.careerpolitics.util.AppPreferences
import com.murari.careerpolitics.util.AppTheme
import com.murari.careerpolitics.util.Downloads
import com.murari.careerpolitics.util.ExternalLinks
import com.murari.careerpolitics.util.UserSession
import com.murari.careerpolitics.webclients.CustomWebChromeClient
import com.murari.careerpolitics.webclients.CustomWebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import com.murari.careerpolitics.ui.shell.AppDrawer
import com.murari.careerpolitics.ui.shell.DrawerModel
import com.murari.careerpolitics.util.NavigationLinks
import com.murari.careerpolitics.util.SiteBrandColors
import com.murari.careerpolitics.util.OfflineArticles
import com.murari.careerpolitics.util.RemoteImages
import com.murari.careerpolitics.util.network.NetworkUtils
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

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
        onCoverUploadRequested = ::pickCoverImage,
        onUserSignedIn = ::requestNotificationPermissionIfNeeded,
        onUserInfo = ::onUserInfo
    )
    private var webViewManager: WebViewManager? = null

    // Editor cover image: Photo Picker → crop/scale → upload (CoverImageUploader)
    private var pendingCoverRatio: Float? = null
    private val pickCoverImageLauncher = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(::uploadCoverImage)
    }

    // Native screens (search, settings) hand back a page to open
    private val openUrlFromScreen = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        OpenUrlResult.urlFrom(result)?.let { url -> binding?.webView?.loadUrl(url) }
    }

    // Set while the bottom nav selection follows the current page, so it doesn't navigate
    private var syncingBottomNav = false

    // App frame state
    private var drawerModel by mutableStateOf(DrawerModel())
    private var navigationLinks: List<NavigationLinks.Link> = emptyList()
    private var avatarUrlShown: String? = null
    private var avatarBitmap: Bitmap? = null
    private var focusedPage = false // sign-in / editor / other sites: back + title, no tabs
    private var insetPage = false // other sites: the page sits between the bars
    private var sheetOpen = false // a page's bottom sheet: no pull-to-refresh while it's open
    private val tabLastUrl = mutableMapOf<Int, String>() // the last page seen in the Jobs / Mock Exams tabs
    private var mockTestPage = false // a mock test in progress: focused, screen on, back asks first
    private var barsHidden = false
    private var scrollTravel = 0
    private var offline = false
    // Went offline: when the connection is back (validated), the page is reloaded or refreshed
    private var reconnectPending = false
    // "Back online · Tap to refresh" is showing for a page that came from the cache
    private var refreshOffered = false
    private var hideBackOnlineJob: Job? = null
    // Saving Reading List articles for offline; stops while the app is in the background
    private var offlineSyncJob: Job? = null
    private var lastHistoryUrl: String? = null
    private var siteDark = false
    // Signed out: the previous user's pages leave the history once the next page shows
    private var clearHistoryOnNextPage = false
    // System bars (px): the top bar sits below the status bar, the tabs above the gesture area
    private var statusBarInset = 0
    private var navigationBarInset = 0
    private val drawerBackCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = closeDrawer()
    }

    // ------------------------------------------------------------------
    // <input type=file>: Photo Picker / camera / document picker
    // ------------------------------------------------------------------

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var cameraImageFile: java.io.File? = null

    private val pickMedia = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        deliverFiles(uri?.let { arrayOf(it) })
    }
    private val pickMultipleMedia =
        registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
            deliverFiles(uris.takeIf { it.isNotEmpty() }?.toTypedArray())
        }
    private val takePicture = registerForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val file = cameraImageFile
        cameraImageFile = null
        if (saved && file != null && filePathCallback == null) {
            // Android closed the app while the camera was open: the page that asked for the photo is gone
            Toast.makeText(this, R.string.camera_photo_lost, Toast.LENGTH_LONG).show()
            file.delete()
        } else if (saved && file != null) {
            deliverFiles(arrayOf(cameraFileUri(file)))
        } else {
            file?.delete()
            deliverFiles(null)
        }
    }
    private val openDocument = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        deliverFiles(WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data))
    }

    // Embedded video fullscreen (onShowCustomView)
    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private val fullscreenBackCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = exitFullscreen()
    }

    private lateinit var googleAuthManager: GoogleAuthManager
    private var returnUrlAfterSignIn: String? = null
    private var isSplashScreenReady = false

    // Set once the WebView renderer is gone: that WebView is destroyed and the activity is
    // being recreated, so nothing may touch binding.webView any more
    private var rendererGone = false
    private var urlToReloadAfterRendererGone: String? = null

    // Enabled only while the WebView can go back. At the root the system handles back:
    // predictive back-to-home animation, and the task moves to the background instead of
    // finishing (WebView and podcast stay alive, so returning is instant).
    private val webBackCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = goBackInWebView()
    }

    // During a mock test, back (or the bar's back arrow) asks first: the timer keeps running
    private val mockTestBackCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = confirmLeaveMockTest()
    }

    // Whether the pending permission request came from "Get alerts for #tag" (then a refusal Android no longer asks
    // about gets a way to the settings)
    private var permissionRequestedForAlerts = false

    private val requestNotificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            if (isGranted) {
                initializePushNotifications()
            } else if (permissionRequestedForAlerts &&
                !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
            ) {
                // Blocked earlier ("Don't allow" twice): Android shows no prompt any more
                showNotificationsOffSnackbar()
            }
            permissionRequestedForAlerts = false
        }

    override fun inflateBinding(inflater: LayoutInflater) = ActivityMainBinding.inflate(inflater)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Keep the splash until the first page paints (onPageVisible), capped below — on a cold
        // start only. On a recreate (dark-mode switch, renderer crash) there's no system splash,
        // and the keep-condition would just block drawing.
        isSplashScreenReady = savedInstanceState != null
        val splashScreen = installSplashScreen()
        splashScreen.setKeepOnScreenCondition { !isSplashScreenReady }

        // BaseActivity enables edge-to-edge (transparent bars, icon colours follow dark mode)
        super.onCreate(savedInstanceState)
        binding?.let {
            applyEdgeToEdgeInsets()

            onBackPressedDispatcher.addCallback(this, webBackCallback)
            onBackPressedDispatcher.addCallback(this, mockTestBackCallback)
            // Added later = higher priority: back leaves video fullscreen before navigating
            onBackPressedDispatcher.addCallback(this, fullscreenBackCallback)
            onBackPressedDispatcher.addCallback(this, drawerBackCallback)

            deleteOldCameraFiles()

            navigationLinks = NavigationLinks.cached(this)
            initGoogleAuth()
            initWebView(it.webView)
            setupTopBar()
            setupDrawer()
            setupBottomNavigation()
            setupHideOnScroll()
            setupPullToRefresh()
            setupMiniPlayer()
            refreshUser()
            refreshNavigationLinks()

            savedInstanceState?.getString(STATE_CAMERA_FILE)?.let { cameraImageFile = java.io.File(it) }
            if (savedInstanceState?.containsKey(STATE_COVER_RATIO) == true) {
                pendingCoverRatio = savedInstanceState.getFloat(STATE_COVER_RATIO)
            }
            val reloadUrl = savedInstanceState?.getString(STATE_RELOAD_URL)
            // Like the web: the home feed first; signing in is the site's own flow (Account ► Log in)
            when {
                reloadUrl != null -> it.webView.loadUrl(reloadUrl)
                savedInstanceState != null -> it.webView.loadUrl(AppConfig.baseUrl)
                !handleIncomingIntent(intent) -> it.webView.loadUrl(AppConfig.baseUrl)
            }
            updateBackCallback()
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

    /**
     * Edge to edge, like LinkedIn: the page runs under the system bars and shows through the
     * gesture area when the tabs slide away. The top bar sits right below a solid status-bar strip,
     * the tabs right above the gesture area.
     */
    private fun applyEdgeToEdgeInsets() {
        val b = binding ?: return
        ViewCompat.setOnApplyWindowInsetsListener(b.content) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            // While typing, give the page the room: no tabs / mini-player above the keyboard
            keyboardVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
            // Lift the page above the keyboard so comment boxes stay visible
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.updatePadding(
                left = bars.left,
                top = 0,
                right = bars.right,
                bottom = if (keyboardVisible) ime.bottom else 0
            )
            statusBarInset = bars.top
            navigationBarInset = if (keyboardVisible) 0 else bars.bottom
            b.statusBarScrim.updateLayoutParams { height = statusBarInset }
            b.topChrome.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = statusBarInset }
            b.bottomChrome.updatePadding(bottom = navigationBarInset)
            updateChrome()
            updatePullToRefreshEnabled()
            insets
        }
        // BottomNavigationView always pads itself for the system bars (its own insets listener ignores
        // paddingBottomSystemWindowInsets). bottom_chrome and the content view already do, so without this
        // the tabs sat a whole gesture area too high (and too narrow in landscape).
        ViewCompat.setOnApplyWindowInsetsListener(b.bottomNav) { view, insets ->
            view.updatePadding(left = 0, right = 0, bottom = 0)
            insets
        }
    }

    // ------------------------------------------------------------------
    // App frame: top bar, menu drawer, tabs, hide-on-scroll, offline bar
    // ------------------------------------------------------------------

    private fun setupTopBar() {
        val b = binding ?: return
        b.topBarAvatar.setOnClickListener { openDrawer() }
        b.topBarSearch.setOnClickListener { openUrlFromScreen.launch(SearchActivity.newIntent(this)) }
        b.topBarNotifications.setOnClickListener {
            showNotificationCount(0) // the site sends the real count once the page loads
            if (isOnPath("notifications")) b.webView.reload() else loadSitePath("notifications")
        }
        // Focused pages (sign-in, editor) opened straight from a shortcut have nothing behind them
        b.focusedBack.setOnClickListener {
            if (mockTestBackCallback.isEnabled || webBackCallback.isEnabled) onBackPressedDispatcher.onBackPressed()
            else loadSitePath("")
        }

        // Bars change height (mini-player, offline bar, focused bar): keep the page's room in sync
        val onResize = View.OnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) {
                if (barsHidden) applyBarTranslation(animate = false)
                applyShellInsets()
            }
        }
        b.topChrome.addOnLayoutChangeListener(onResize)
        b.bottomChrome.addOnLayoutChangeListener(onResize)
    }

    private fun setupDrawer() {
        val b = binding ?: return
        b.drawer.setContent {
            CareerPoliticsTheme {
                AppDrawer(
                    model = drawerModel,
                    onOpenPath = { path ->
                        closeDrawer()
                        loadSitePath(path)
                    },
                    onOpenUrl = { url ->
                        closeDrawer()
                        openLink(url)
                    },
                    onOpenAppSettings = {
                        closeDrawer()
                        openUrlFromScreen.launch(SettingsActivity.newIntent(this@MainActivity))
                    }
                )
            }
        }
        b.drawerLayout.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
            override fun onDrawerOpened(drawerView: View) {
                drawerBackCallback.isEnabled = true
            }

            override fun onDrawerClosed(drawerView: View) {
                drawerBackCallback.isEnabled = false
            }

            // Swiped open from the edge: show current details
            override fun onDrawerStateChanged(newState: Int) {
                if (newState == DrawerLayout.STATE_DRAGGING) refreshDrawer()
            }
        })
    }

    private fun openDrawer() {
        refreshDrawer()
        binding?.drawerLayout?.openDrawer(GravityCompat.START)
    }

    private fun closeDrawer() {
        binding?.drawerLayout?.closeDrawer(GravityCompat.START)
    }

    /** Our pages open in the WebView; other sites (a link the admin added) in a Custom Tab. */
    private fun openLink(url: String) {
        if (AppConfig.isValidAppUrl(url)) binding?.webView?.loadUrl(url) else ExternalLinks.open(this, url.toUri())
    }

    private fun refreshDrawer() {
        val tabPaths = setOf("", "/readinglist", pathOf(mockExamsUrl()), pathOf(jobsUrl()))
        drawerModel = DrawerModel(
            profile = UserSession.profile(this),
            avatar = avatarBitmap,
            explore = navigationLinks.filter { it.section == NavigationLinks.Section.MAIN && pathOf(it.url) !in tabPaths },
            other = navigationLinks.filter { it.section == NavigationLinks.Section.OTHER },
            authPrompt = NavigationLinks.cachedAuthPrompt(this),
            // The drawer follows the app's theme
            brandColors = SiteBrandColors.cached(this, dark = isNightMode())
        )
    }

    private fun isNightMode(): Boolean =
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    /** The page reported who's signed in ([userChanged]: a real sign-in or sign-out). */
    private fun onUserInfo(userChanged: Boolean) {
        refreshUser()
        if (userChanged) {
            refreshNavigationLinks() // some links are for signed-in users only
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
        clearHistoryOnNextPage = pathOf(webView.url) == "/signout_confirm"
        updateBackCallback()
    }

    /** Avatar in the top bar and the drawer's profile header. */
    private fun refreshUser() {
        val profile = UserSession.profile(this)
        val avatarUrl = profile?.avatarUrl?.let { if (it.startsWith("/")) AppConfig.url(it) else it }
        if (avatarUrl != avatarUrlShown) {
            avatarUrlShown = avatarUrl
            avatarBitmap = null
            showAvatar(null)
            if (avatarUrl != null) {
                lifecycleScope.launch {
                    val sizePx = (AVATAR_SIZE_DP * resources.displayMetrics.density).roundToInt()
                    val bitmap = withContext(Dispatchers.IO) {
                        RemoteImages.loadCached(java.io.File(cacheDir, AVATAR_CACHE_DIR), avatarUrl, sizePx)
                            ?.let(RemoteImages::circleCrop)
                    }
                    if (bitmap != null && avatarUrlShown == avatarUrl) {
                        avatarBitmap = bitmap
                        showAvatar(bitmap)
                        refreshDrawer()
                    }
                }
            }
        }
        if (profile == null) showNotificationCount(0) // no stale unread count after signing out
        refreshDrawer()
    }

    private fun showAvatar(bitmap: Bitmap?) {
        val avatar = binding?.topBarAvatar ?: return
        if (bitmap != null) {
            avatar.imageTintList = null
            avatar.setImageBitmap(bitmap)
        } else {
            avatar.setImageResource(R.drawable.ic_nav_account)
            avatar.imageTintList = ColorStateList.valueOf(getColor(R.color.on_surface_variant))
        }
    }

    /** The site's sidebar links (drawer's Explore / Other, and the Mock Exams and Jobs tabs). */
    private fun refreshNavigationLinks() {
        lifecycleScope.launch {
            val changed = withContext(Dispatchers.IO) { NavigationLinks.refresh(applicationContext) }
            if (changed) {
                navigationLinks = NavigationLinks.cached(this@MainActivity)
                refreshDrawer()
                syncBottomNavWithPage()
            }
        }
    }

    private fun mockExamsUrl() = NavigationLinks.urlFor(navigationLinks, "Mock Exams", "mock_exams")

    private fun jobsUrl() = NavigationLinks.urlFor(navigationLinks, "Jobs", "jobs")

    private fun pathOf(url: String?): String = url?.toUri()?.path.orEmpty().trimEnd('/')

    private fun setupBottomNavigation() {
        val bottomNav = binding?.bottomNav ?: return
        bottomNav.setOnItemSelectedListener { item ->
            if (syncingBottomNav) return@setOnItemSelectedListener true
            Analytics.event("tab_select", "tab" to resources.getResourceEntryName(item.itemId).removePrefix("nav_"))
            when (item.itemId) {
                R.id.nav_home -> { loadSitePath(""); true }
                // Offline it opens from the cache (kept fresh by OfflineArticles), like any page
                R.id.nav_reading_list -> { loadSitePath("readinglist"); true }
                // The editor is a focused page (no tabs), so the selection stays where it was
                R.id.nav_post -> { loadSitePath("new"); false }
                // Back where you were in that tab (filters, a job page), like other apps' tabs
                R.id.nav_mock_exams -> { binding?.webView?.loadUrl(tabLastUrl[item.itemId] ?: mockExamsUrl()); true }
                R.id.nav_jobs -> { binding?.webView?.loadUrl(tabLastUrl[item.itemId] ?: jobsUrl()); true }
                else -> false
            }
        }
        bottomNav.setOnItemReselectedListener { item ->
            val url = binding?.webView?.url.orEmpty()
            // On the tab's own page: to the top; on one of its pages (a job, a result): back to the tab's page
            val onTabRoot = AppConfig.isValidAppUrl(url) && pathOf(url) == pathOf(tabRootUrl(item.itemId))
            tabLastUrl.remove(item.itemId)
            when {
                onTabRoot -> scrollPageToTop()
                item.itemId == R.id.nav_home -> loadSitePath("")
                item.itemId == R.id.nav_reading_list -> loadSitePath("readinglist")
                item.itemId == R.id.nav_mock_exams -> binding?.webView?.loadUrl(mockExamsUrl())
                item.itemId == R.id.nav_jobs -> binding?.webView?.loadUrl(jobsUrl())
            }
        }
    }

    // The tab's own page or one below it (not /jobseeker for /jobs)
    private fun tabForPath(path: String): Int? {
        fun under(root: String) = root.isNotEmpty() && (path == root || path.startsWith("$root/"))
        return when {
            path.isEmpty() -> R.id.nav_home
            under("/readinglist") -> R.id.nav_reading_list
            under(pathOf(mockExamsUrl())) -> R.id.nav_mock_exams
            under(pathOf(jobsUrl())) -> R.id.nav_jobs
            else -> null
        }
    }

    private fun tabRootUrl(tab: Int): String = when (tab) {
        R.id.nav_reading_list -> AppConfig.url("readinglist")
        R.id.nav_mock_exams -> mockExamsUrl()
        R.id.nav_jobs -> jobsUrl()
        else -> AppConfig.baseUrl
    }

    /** Highlights the tab for the current page (other pages keep the tab you came from). */
    private fun syncBottomNavWithPage() {
        val bottomNav = binding?.bottomNav ?: return
        val url = binding?.webView?.url?.takeIf { AppConfig.isValidAppUrl(it) } ?: return
        val tab = tabForPath(pathOf(url)) ?: return
        // Remembered for coming back to this tab (not a test in progress: that's resumed from the list)
        if (tab == R.id.nav_jobs || tab == R.id.nav_mock_exams) {
            if (isMockTestUrl(url)) tabLastUrl.remove(tab) else tabLastUrl[tab] = url
        }
        if (bottomNav.selectedItemId != tab) {
            syncingBottomNav = true
            bottomNav.selectedItemId = tab
            syncingBottomNav = false
        }
    }

    private fun showNotificationCount(count: Int) {
        val b = binding ?: return
        val shown = if (UserSession.userId(this) == null) 0 else count
        b.notificationBadge.isVisible = shown > 0
        b.notificationBadge.text = if (shown > 99) "99+" else shown.toString()
        b.topBarNotifications.contentDescription =
            if (shown > 0) resources.getQuantityString(R.plurals.notifications_unread, shown, shown)
            else getString(R.string.nav_notifications)
    }

    /**
     * Focused view (back arrow + title, no tabs, no hiding on scroll) for sign-in and editor pages,
     * and for other sites' pages (GitHub / X sign-in), which can't make room for floating bars and so
     * sit between them instead.
     */
    private fun updatePageMode() {
        val b = binding ?: return
        val url = b.webView.url
        val external = url != null && url.startsWith("http") && !AppConfig.isValidAppUrl(url)
        val title = if (external) url?.toUri()?.host else focusedTitleFor(url)?.let(::getString)
        focusedPage = title != null
        b.focusedTitle.text = title
        if (url != null && AppConfig.isValidAppUrl(url)) {
            Analytics.page(pathOf(url))
            if (pathOf(url) == "/notifications") offerToTurnOnNotifications()
        }
        val mockTest = !external && isMockTestUrl(url)
        if (mockTestPage != mockTest) {
            mockTestPage = mockTest
            // A test takes up to a few hours of reading: the screen stays on (only while this page shows)
            b.webView.keepScreenOn = mockTest
            mockTestBackCallback.isEnabled = mockTest
        }
        if (insetPage != external) {
            insetPage = external
            val params = b.swipeRefresh.layoutParams as ConstraintLayout.LayoutParams
            params.topToTop = if (external) ConstraintLayout.LayoutParams.UNSET else ConstraintLayout.LayoutParams.PARENT_ID
            params.topToBottom = if (external) R.id.top_chrome else ConstraintLayout.LayoutParams.UNSET
            params.bottomToBottom = if (external) ConstraintLayout.LayoutParams.UNSET else ConstraintLayout.LayoutParams.PARENT_ID
            params.bottomToTop = if (external) R.id.bottom_chrome else ConstraintLayout.LayoutParams.UNSET
            b.swipeRefresh.layoutParams = params
        }
        updateChrome()
    }

    private fun focusedTitleFor(url: String?): Int? {
        if (url == null || !AppConfig.isValidAppUrl(url)) return null
        val path = pathOf(url)
        return when {
            path == "/new" || path.startsWith("/new/") -> R.string.focused_create_post
            path == pathOf(jobsUrl()) + "/new" -> R.string.focused_suggest_job
            path.startsWith(pathOf(jobsUrl()) + "/") && path.endsWith("/edit") -> R.string.focused_edit_job
            path.endsWith("/edit") -> R.string.focused_edit_post
            path == "/signout_confirm" -> R.string.focused_sign_out
            isMockTestUrl(url) -> R.string.focused_mock_test
            path == "/users/sign_up" || (path == "/enter" && url.toUri().getQueryParameter("state") == "new-user") ->
                R.string.focused_create_account
            AUTH_PATH_PREFIXES.any { path.startsWith(it) } -> R.string.focused_log_in
            else -> null
        }
    }

    // The page of a test being taken: /mock_exams/<slug>/attempts/<id> (not its results)
    private fun isMockTestUrl(url: String?): Boolean =
        url != null && AppConfig.isValidAppUrl(url) && MOCK_TEST_PATH.matches(pathOf(url))

    /** [leave]: where to go instead of back (a notification or link that arrived during the test). */
    private fun confirmLeaveMockTest(leave: (() -> Unit)? = null) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.mock_test_leave_title)
            .setMessage(R.string.mock_test_leave_message)
            .setNegativeButton(R.string.mock_test_leave_stay, null)
            .setPositiveButton(R.string.mock_test_leave_confirm) { _, _ ->
                when {
                    leave != null -> leave()
                    binding?.webView?.canGoBack() == true -> goBackInWebView()
                    else -> loadSitePath("mock_exams")
                }
            }
            .show()
    }

    /** Which bars show (focused page, keyboard), then the page's room for them. */
    private fun updateChrome() {
        val b = binding ?: return
        b.topBar.isVisible = !focusedPage
        // A mock test has its own header (✕, title, timer); the app's bar would be a second one
        b.focusedBar.isVisible = focusedPage && !mockTestPage
        val showTabs = !focusedPage && !keyboardVisible
        b.bottomNav.isVisible = showTabs
        b.bottomDivider.isVisible = showTabs
        b.miniPlayer.isVisible = showTabs
        b.drawerLayout.setDrawerLockMode(
            if (focusedPage) DrawerLayout.LOCK_MODE_LOCKED_CLOSED else DrawerLayout.LOCK_MODE_UNLOCKED
        )
        if (focusedPage || keyboardVisible) setBarsHidden(false, animate = false)
        b.root.post { applyShellInsets() } // heights are known after layout
    }

    // Scrolling down hides the bars, any scroll up (or reaching the top) shows them again
    private fun setupHideOnScroll() {
        val webView = binding?.webView ?: return
        val density = resources.displayMetrics.density
        val hideAfter = HIDE_BARS_AFTER_DP * density
        val showAfter = SHOW_BARS_AFTER_DP * density
        webView.setOnScrollChangeListener { _, _, scrollY, _, oldScrollY ->
            val dy = scrollY - oldScrollY
            if (scrollY <= (binding?.topChrome?.height ?: 0) / 2) {
                scrollTravel = 0
                setBarsHidden(false)
                return@setOnScrollChangeListener
            }
            scrollTravel = if ((dy > 0) == (scrollTravel > 0)) scrollTravel + dy else dy
            if (scrollTravel > hideAfter) setBarsHidden(true)
            else if (scrollTravel < -showAfter) setBarsHidden(false)
        }
    }

    private fun setBarsHidden(hidden: Boolean, animate: Boolean = true) {
        if (hidden && (focusedPage || insetPage || keyboardVisible)) return
        if (barsHidden == hidden) return
        barsHidden = hidden
        applyBarTranslation(animate)
        applyShellInsets()
    }

    private fun applyBarTranslation(animate: Boolean) {
        val b = binding ?: return
        // The top bar slides under the status-bar strip
        val topY = if (barsHidden) -b.topChrome.height.toFloat() else 0f
        val bottomY = if (barsHidden) (b.bottomChrome.height - bottomRoomWhenHidden()).toFloat() else 0f
        if (animate) {
            b.topChrome.animate().translationY(topY).setDuration(BAR_ANIMATION_MS).start()
            b.bottomChrome.animate().translationY(bottomY).setDuration(BAR_ANIMATION_MS).start()
        } else {
            b.topChrome.translationY = topY
            b.bottomChrome.translationY = bottomY
        }
    }

    // What stays of the bottom bars when hidden: nothing (the page shows through the gesture area),
    // except while the offline (or "Back online") bar shows: then they all stay, so it stays readable
    private fun bottomRoomWhenHidden(): Int {
        val b = binding ?: return 0
        return if (b.offlineBar.isVisible) b.bottomChrome.height else 0
    }

    /** Tells the page how much room the bars take (see WebViewManager.setShellInsets). */
    private fun applyShellInsets() {
        val b = binding ?: return
        val density = resources.displayMetrics.density
        fun dp(px: Int) = (px / density).roundToInt()
        // Other sites' pages sit between the bars (see updatePageMode)
        val top = if (insetPage) 0 else statusBarInset + b.topChrome.height
        val bottom = if (insetPage) 0 else b.bottomChrome.height
        webViewManager?.setShellInsets(
            top = dp(top),
            bottom = dp(bottom),
            // Bars hidden: the page scrolls under the system bars, but the site's fixed bars (article
            // actions, snackbars) stay clear of the status bar and the gesture area / navigation buttons
            topVisible = dp(if (insetPage) 0 else if (barsHidden) statusBarInset else top),
            bottomVisible = dp(
                if (insetPage) 0 else if (barsHidden) maxOf(bottomRoomWhenHidden(), navigationBarInset) else bottom
            )
        )
        // Pull-to-refresh spinner appears below the top bar
        val spinnerTop = if (insetPage) 0 else top
        b.swipeRefresh.setProgressViewOffset(
            false, spinnerTop, spinnerTop + (PULL_TO_REFRESH_DISTANCE_DP * density).roundToInt()
        )
    }

    // Offline bar: "You're offline" (pages come from the cache), then "Back online" for a moment
    private val connectivityCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = postOfflineUpdate()
        override fun onLost(network: Network) = postOfflineUpdate()
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = postOfflineUpdate()
    }

    private fun postOfflineUpdate() {
        runOnUiThread { updateOfflineState() }
    }

    private fun updateOfflineState(): Boolean {
        val b = binding ?: return false
        // Offline = no network at all. A network Android hasn't validated (weak signal, captive portal, one
        // that blocks the check) isn't announced as offline; pages that fail there come from the cache.
        val noNetwork = NetworkUtils.hasNoNetwork(this)
        offline = noNetwork
        when {
            noNetwork -> {
                hideBackOnlineJob?.cancel()
                refreshOffered = false
                reconnectPending = true
                b.offlineBar.setBackgroundColor(getColor(R.color.offline_bar))
                b.offlineBarIcon.isVisible = true
                b.offlineBarText.setText(R.string.offline_bar)
                b.offlineBar.setOnClickListener(null)
                b.offlineBar.isClickable = false
                b.offlineBar.isVisible = true
            }
            // Back, and the internet works again (validated): only then reload, or it would fail again
            reconnectPending && NetworkUtils.isOnline(this) -> {
                reconnectPending = false
                val stale = reloadAfterReconnect()
                showBackOnline(offerRefresh = stale)
                startOfflineSync()
                return true
            }
            // Network back but not validated yet: drop the offline bar, wait for validation
            hideBackOnlineJob?.isActive != true && !refreshOffered -> b.offlineBar.isVisible = false
        }
        return false
    }

    private fun showBackOnline(offerRefresh: Boolean) {
        val b = binding ?: return
        hideBackOnlineJob?.cancel()
        refreshOffered = offerRefresh
        b.offlineBar.setBackgroundColor(getColor(R.color.online_bar))
        b.offlineBarIcon.isVisible = false
        b.offlineBarText.setText(if (offerRefresh) R.string.back_online_refresh else R.string.back_online)
        b.offlineBar.isVisible = true
        if (offerRefresh) {
            // Stays until tapped or the next page
            b.offlineBar.setOnClickListener {
                refreshOffered = false
                b.offlineBar.isVisible = false
                b.webView.reload()
            }
        } else {
            b.offlineBar.setOnClickListener(null)
            b.offlineBar.isClickable = false
            hideBackOnlineJob = lifecycleScope.launch {
                delay(BACK_ONLINE_BAR_MS)
                binding?.offlineBar?.isVisible = false
            }
        }
    }

    /**
     * Back online: the offline page or a saved copy is replaced by the real page. A page that came from
     * the cache is reloaded if you haven't started reading it (still at the top).
     * @return `true` if it came from the cache and you're reading it: offer a refresh instead.
     */
    private fun reloadAfterReconnect(): Boolean {
        if (rendererGone || mockTestPage) return false
        val webView = binding?.webView ?: return false
        return when (webViewManager?.webViewClient?.reloadAfterReconnect(webView)) {
            CustomWebViewClient.Reconnect.STALE -> if (webView.scrollY < RELOAD_IF_SCROLLED_LESS_THAN_PX) {
                webView.reload()
                false
            } else {
                true
            }
            else -> false
        }
    }

    /** Saves the Reading List for offline when due (Wi-Fi, every few hours, or [force]d on a change of user). */
    private fun startOfflineSync(force: Boolean = false) {
        if (!force && offlineSyncJob?.isActive == true) return
        offlineSyncJob = lifecycleScope.launch { OfflineArticles.syncIfDue(this@MainActivity, force) }
    }

    private var keyboardVisible = false

    // A reload would throw away a half-written post or comment, and swipes inside the editor are
    // meant for its own scrolling: no pull-to-refresh while typing or on editor pages
    private fun updatePullToRefreshEnabled() {
        val path = binding?.webView?.url?.takeIf { AppConfig.isValidAppUrl(it) }?.toUri()?.path.orEmpty()
        val editing = path.startsWith("/new") || path.trimEnd('/').endsWith("/new") || path.trimEnd('/').endsWith("/edit")
        binding?.swipeRefresh?.isEnabled = !keyboardVisible && !editing && !focusedPage && !sheetOpen
    }

    private fun setupPullToRefresh() {
        val swipeRefresh = binding?.swipeRefresh ?: return
        // Only when the page itself is scrolled to the top
        swipeRefresh.setOnChildScrollUpCallback { _, _ -> (binding?.webView?.scrollY ?: 0) > 0 }
        swipeRefresh.setOnRefreshListener {
            val webView = binding?.webView ?: return@setOnRefreshListener
            // On the offline page or a saved copy, retry the real page (the entry behind it)
            val client = webViewManager?.webViewClient
            if (client?.reloadAfterReconnect(webView) != CustomWebViewClient.Reconnect.RELOADED) webView.reload()
        }
    }

    private fun setupMiniPlayer() {
        binding?.miniPlayer?.setContent {
            CareerPoliticsTheme {
                val nowPlaying by podcastPlayer.nowPlaying.collectAsStateWithLifecycle()
                nowPlaying?.let { current ->
                    MiniPlayer(
                        nowPlaying = current,
                        onTogglePlay = podcastPlayer::togglePlayPause,
                        onClose = podcastPlayer::closeFromApp,
                        onExpand = ::showNowPlayingSheet
                    )
                }
            }
        }
    }

    private fun showNowPlayingSheet() {
        val dialog = BottomSheetDialog(this)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        dialog.setContentView(ComposeView(this).apply {
            setContent {
                CareerPoliticsTheme {
                    val nowPlaying by podcastPlayer.nowPlaying.collectAsStateWithLifecycle()
                    val sleepTimerEndsAt by PodcastService.sleepTimerEndsAt.collectAsStateWithLifecycle()
                    val pauseAtEndOfEpisode by PodcastService.pauseAtEndOfEpisode.collectAsStateWithLifecycle()
                    val current = nowPlaying
                    if (current == null) {
                        LaunchedEffect(Unit) { dialog.dismiss() } // episode closed
                    } else {
                        NowPlayingSheet(
                            nowPlaying = current,
                            sleepTimerEndsAt = sleepTimerEndsAt,
                            pauseAtEndOfEpisode = pauseAtEndOfEpisode,
                            onTogglePlay = podcastPlayer::togglePlayPause,
                            onSeekTo = podcastPlayer::seekToPosition,
                            onSeekBy = podcastPlayer::seekBy,
                            onSpeed = podcastPlayer::setSpeed,
                            onSleepTimer = { minutes ->
                                if (minutes == null) PodcastService.cancelSleepTimer()
                                else PodcastService.startSleepTimer(minutes)
                            },
                            onPauseAtEndOfEpisode = PodcastService::setPauseAtEndOfEpisode
                        )
                    }
                }
            }
        })
        dialog.show()
    }

    // ------------------------------------------------------------------
    // Native cover image upload (platform ArticleCoverImage.jsx → coverUploadMessage)
    // ------------------------------------------------------------------

    private fun pickCoverImage(ratio: Float?) {
        pendingCoverRatio = ratio
        pickCoverImageLauncher.launch(
            PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly)
                .build()
        )
    }

    private fun uploadCoverImage(uri: Uri) {
        lifecycleScope.launch {
            sendCoverUploadEvent(mapOf("action" to "uploading"))
            val token = pageCsrfToken()
            val result = if (token == null) {
                CoverImageUploader.Result.Failure(null)
            } else {
                CoverImageUploader.upload(this@MainActivity, uri, pendingCoverRatio, token)
            }
            when (result) {
                is CoverImageUploader.Result.Success ->
                    sendCoverUploadEvent(mapOf("action" to "success", "link" to result.link))
                is CoverImageUploader.Result.Failure ->
                    sendCoverUploadEvent(
                        mapOf("action" to "error", "error" to (result.message ?: getString(R.string.cover_upload_failed)))
                    )
            }
        }
    }

    // Read by ArticleCoverImage.jsx's handleNativeMessage (namespace "coverUpload")
    private fun sendCoverUploadEvent(message: Map<String, Any>) {
        webViewManager?.webViewClient?.sendBridgeMessage("coverUpload", message)
    }

    /** The signed-in page's Rails CSRF token (`<meta name="csrf-token">`), needed by /image_uploads. */
    private suspend fun pageCsrfToken(): String? = suspendCancellableCoroutine { continuation ->
        val webView = binding?.webView
        if (webView == null || rendererGone) {
            continuation.resume(null)
            return@suspendCancellableCoroutine
        }
        webView.evaluateJavascript(
            "(function(){var m=document.querySelector('meta[name=\"csrf-token\"]');return m?m.content:null;})()"
        ) { raw ->
            // evaluateJavascript returns a JSON value: "\"token\"" or "null"
            val token = runCatching { JSONObject("{\"v\":$raw}").optStringOrNull("v") }.getOrNull()
            continuation.resume(token?.takeIf { it.isNotBlank() })
        }
    }

    private fun loadSitePath(path: String) {
        binding?.webView?.loadUrl(AppConfig.url(path))
    }

    private fun isOnPath(path: String): Boolean =
        binding?.webView?.url?.toUri()?.path?.trimEnd('/') == "/$path".trimEnd('/')

    private fun scrollPageToTop() {
        binding?.webView?.evaluateJavascript("window.scrollTo({top: 0, behavior: 'smooth'})", null)
    }

    private fun dismissSplashScreen() {
        if (isSplashScreenReady) return
        isSplashScreenReady = true
        // Signed in: ask (with an explanation, not too often), also people who signed in before this version and
        // were never asked; signed out: just subscribe if notifications are allowed
        if (UserSession.userId(this) != null) {
            requestNotificationPermissionIfNeeded()
        } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            initializePushNotifications()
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
        val background = if (isDark) Color.BLACK else getColor(R.color.page_background_light)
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

    private fun initGoogleAuth() {
        googleAuthManager = GoogleAuthManager(
            activity = this,
            scope = lifecycleScope,
            onAuthComplete = {
                binding?.webView?.loadUrl(returnUrlAfterSignIn ?: AppConfig.baseUrl)
                returnUrlAfterSignIn = null
            },
            onAuthFailed = { reason ->
                Logger.w(LOG_TAG, "Native Google sign-in failed ($reason)")
                showGoogleSignInUnavailable()
            }
        )
        googleAuthManager.init()
    }

    /**
     * Google's web OAuth can't sign the WebView in (Google blocks it in WebViews, and finishing it
     * in a Custom Tab signs in Chrome instead), so stay in the app on the site's sign-in page,
     * where email sign-in works.
     */
    private fun showGoogleSignInUnavailable() {
        Toast.makeText(this, R.string.google_sign_in_failed, Toast.LENGTH_LONG).show()
        if (!isOnPath("enter")) loadSitePath("enter")
    }

    /**
     * The most recent page in the WebView history that isn't a sign-in page (e.g. the article
     * where the user tapped "log in to comment"), or the home page if there is none.
     */
    private fun pageToReturnToAfterSignIn(): String {
        val history = binding?.webView?.copyBackForwardList() ?: return AppConfig.baseUrl
        for (index in history.currentIndex downTo 0) {
            val url = history.getItemAtIndex(index)?.url ?: continue
            val path = url.toUri().path.orEmpty()
            if (AppConfig.isValidAppUrl(url) && AUTH_PATH_PREFIXES.none { path.startsWith(it) }) {
                return url
            }
        }
        return AppConfig.baseUrl
    }

    /**
     * Signed in (or signing in): asks for the notification permission with a short explanation first. Not
     * again within [NOTIFICATION_ASK_INTERVAL_MS] after "Not now"; after that the notifications page offers it.
     */
    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            initializePushNotifications()
            return
        }
        val permission = Manifest.permission.POST_NOTIFICATIONS
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) {
            initializePushNotifications()
            return
        }
        val askedAt = AppPreferences.notificationAskedAt(this)
        if (askedAt != 0L && System.currentTimeMillis() - askedAt < NOTIFICATION_ASK_INTERVAL_MS) return
        AppPreferences.setNotificationAskedAt(this, System.currentTimeMillis())
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.notification_permission_title)
            .setMessage(R.string.notification_permission_message)
            .setNegativeButton(R.string.notification_permission_not_now, null)
            .setPositiveButton(R.string.notification_permission_allow) { _, _ ->
                requestNotificationPermissionLauncher.launch(permission)
            }
            .show()
    }

    private var offeredNotifications = false

    /** On the notifications page, when the app's notifications are off: a way to turn them on (once per session). */
    private fun offerToTurnOnNotifications() {
        if (offeredNotifications || UserSession.userId(this) == null) return
        if (NotificationManagerCompat.from(this).areNotificationsEnabled()) return
        offeredNotifications = true
        showNotificationsOffSnackbar()
    }

    /**
     * Alerts for a tag were just turned on on the site ("Get alerts for #bpsc"). They asked for alerts, so the
     * notification permission is asked for right away (no cool-down), with a line saying what it's for. Already
     * allowed: the device is registered for pushes; notifications switched off for the app: a way to its settings.
     */
    private fun requestNotificationPermissionForAlerts(request: AlertPermissionRequest) {
        if (UserSession.userId(this) == null) return
        val permission = Manifest.permission.POST_NOTIFICATIONS
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
        ) {
            initializePushNotifications()
            if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) showNotificationsOffSnackbar()
            return
        }
        val alerts = getString(
            if (request.kind == AlertPermissionRequest.Kind.JOBS) R.string.alert_permission_jobs
            else R.string.alert_permission_mock_tests
        )
        val message = request.tag?.let { getString(R.string.alert_permission_message_tag, alerts, it) }
            ?: getString(R.string.alert_permission_message, alerts)
        AppPreferences.setNotificationAskedAt(this, System.currentTimeMillis())
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.alert_permission_title)
            .setMessage(message)
            .setNegativeButton(R.string.notification_permission_not_now, null)
            .setPositiveButton(R.string.notification_permission_allow) { _, _ ->
                permissionRequestedForAlerts = true
                requestNotificationPermissionLauncher.launch(permission)
            }
            .show()
    }

    /** "Notifications are off for this app" with a way to the app's notification settings. */
    private fun showNotificationsOffSnackbar() {
        val b = binding ?: return
        Snackbar.make(b.root, R.string.notifications_off_banner, Snackbar.LENGTH_LONG)
            .setAnchorView(b.bottomNav)
            .setAction(R.string.notifications_off_action) {
                // Works for both "never asked" and "Don't allow" (on Android 13+ the switch there grants the permission)
                startActivity(
                    Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
                )
            }
            .show()
    }

    private fun initializePushNotifications() {
        try {
            // Subscribe to Firebase topic using config
            FirebaseMessaging.getInstance().subscribeToTopic(AppConfig.firebaseBroadcastTopic)

            Logger.d(LOG_TAG, "Push Notifications initialized (awaiting user auth for token registration)")
        } catch (e: Exception) {
            Logger.e(LOG_TAG, "Error initializing push notifications", e)
        }
    }

    override fun onStart() {
        super.onStart()
        ExternalLinks.warmUp(this)
        webViewManager?.setTextZoom(AppPreferences.textZoom(this)) // may have changed in Settings
        podcastPlayer.connectIfRunning() // mini-player for a podcast still playing in the background
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(connectivityCallback)
        // Came back online while in the background: handled like any reconnect; otherwise make sure no
        // offline page is left from a failed load
        val reconnected = updateOfflineState()
        if (!reconnected && !offline && NetworkUtils.isOnline(this)) {
            val client = webViewManager?.webViewClient
            val webView = binding?.webView
            if (client != null && webView != null && !rendererGone && !mockTestPage) client.reloadAfterReconnect(webView)
        }
        startOfflineSync() // on Wi-Fi, every few hours
        if (!rendererGone) {
            binding?.webView?.let {
                it.onResume()
                it.resumeTimers()
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // The off-screen saver would stall in the background (timers paused): stop, finish next time
        offlineSyncJob?.cancel()
        ExternalLinks.releaseWarmUp(this)
        try {
            getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(connectivityCallback)
        } catch (_: IllegalArgumentException) {
            // Not registered
        }
        // Stop page JS (timers, polling, animations) while in the background — except while the
        // native video player is up and still reporting progress to the page
        if (!rendererGone && !webViewBridge.isVideoActive) {
            binding?.webView?.let {
                it.onPause()
                it.pauseTimers()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // Disconnects only — a playing podcast keeps going in PodcastService
        webViewBridge.release()
        if (!rendererGone) webViewManager?.destroy()
    }

    // Only the current page's URL: WebView.saveState() serialises the whole back/forward list
    // (form data included), which can exceed the Binder limit (TransactionTooLargeException)
    // after a long session.
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val url = if (rendererGone) urlToReloadAfterRendererGone else binding?.webView?.url
        url?.takeIf { AppConfig.isValidAppUrl(it) }?.let { outState.putString(STATE_RELOAD_URL, it) }
        // The camera or photo picker may outlive this process
        cameraImageFile?.let { outState.putString(STATE_CAMERA_FILE, it.absolutePath) }
        pendingCoverRatio?.let { outState.putFloat(STATE_COVER_RATIO, it) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (rendererGone) return

        // A notification, link or shortcut during a mock test: ask first (the timer keeps running)
        val opensPage = intent.data != null || intent.getStringExtra("url") != null ||
            intent.action == AppShortcuts.ACTION_SEARCH || intent.action == Intent.ACTION_SEND
        if (mockTestPage && opensPage) {
            confirmLeaveMockTest { handleIncomingIntent(intent) }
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
        return IntentHandler.handleAppLink(intent, webView) ||
                IntentHandler.handleShare(intent, webView) ||
                IntentHandler.handleNotification(intent, webView)
    }


    private fun initWebView(webView: WebView) {
        webViewManager = WebViewManager(
            webView = webView,
            bridge = webViewBridge,
            scope = lifecycleScope,
            chromeClientListener = this,
            host = this,
            onSiteColorModeChanged = ::applySiteColorMode,
            onNotificationCountChanged = ::showNotificationCount,
            onOpenImage = { url, description -> startActivity(ImageViewerActivity.newIntent(this, url, description)) },
            onSheetStateChanged = { open ->
                sheetOpen = open
                updatePullToRefreshEnabled()
            },
            onLeaveMockTest = { if (mockTestPage) confirmLeaveMockTest() },
            onAlertsTurnedOn = ::requestNotificationPermissionForAlerts
        ).also { it.setup() }

        // Long-press on links and images → onCreateContextMenu
        registerForContextMenu(webView)
    }

    // ------------------------------------------------------------------
    // CustomWebViewClient.Host
    // ------------------------------------------------------------------

    override fun onPageVisible() {
        dismissSplashScreen()
        applyShellInsets() // each page starts with the default room for the bars
        val webView = binding?.webView ?: return
        if (clearHistoryOnNextPage && pathOf(webView.url) != "/signout_confirm") {
            clearHistoryOnNextPage = false
            webView.clearHistory()
            updateBackCallback()
        }
        // The drawer's Create account button matches the site's (admin brand colour)
        val dark = siteDark
        webViewManager?.readSiteBrandColors { colors ->
            if (colors != null) SiteBrandColors.save(this, dark, colors)
        }
    }

    override fun onHistoryChanged() {
        updateBackCallback()
        val url = binding?.webView?.url
        if (url != lastHistoryUrl) {
            lastHistoryUrl = url
            scrollTravel = 0
            if (refreshOffered) {
                refreshOffered = false
                binding?.offlineBar?.isVisible = false
            }
            setBarsHidden(false, animate = false) // a new page starts with the bars shown
        }
        updatePageMode()
        syncBottomNavWithPage()
        updatePullToRefreshEnabled()
        updateOfflineState()
        // The site marks everything read when its notifications page opens: clear the phone's too
        if (isOnPath("notifications")) NotificationGroupManager.cancelAll(this)
    }

    override fun onRendererGone(webView: WebView) {
        if (rendererGone) return
        rendererGone = true
        urlToReloadAfterRendererGone = webView.url?.takeIf { AppConfig.isValidAppUrl(it) } ?: AppConfig.baseUrl
        webBackCallback.isEnabled = false
        onHideFullscreen()
        webViewBridge.release()
        webViewManager?.release()

        // The dead WebView must be removed and destroyed before anything else uses it; then
        // recreate the activity (fresh WebView from the layout) and reload the page there
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.destroy()
        recreate()
    }

    override fun onGoogleNativeSignInRequested(url: String) {
        returnUrlAfterSignIn = pageToReturnToAfterSignIn()
        if (!googleAuthManager.launchSignIn()) showGoogleSignInUnavailable()
    }

    // ------------------------------------------------------------------
    // Back navigation
    // ------------------------------------------------------------------

    private fun updateBackCallback() {
        webBackCallback.isEnabled = !rendererGone && binding?.webView?.canGoBack() == true
    }

    private fun goBackInWebView() {
        val webView = binding?.webView ?: return
        // Leaving the offline page or a saved copy: skip the failed page behind it too
        val fallbackPage = webView.url == AppConfig.OFFLINE_PAGE_URL || OfflineArticles.isSavedCopy(this, webView.url)
        // From a mock test's result, skip the finished test behind it
        val history = webView.copyBackForwardList()
        val finishedTestBehind = pathOf(webView.url).endsWith("/results") &&
            isMockTestUrl(history.getItemAtIndex(history.currentIndex - 1)?.url)
        if ((fallbackPage || finishedTestBehind) && webView.canGoBackOrForward(-2)) {
            webView.goBackOrForward(-2)
        } else {
            webView.goBack()
        }
    }

    // ------------------------------------------------------------------
    // CustomWebChromeClient.CustomListener
    // ------------------------------------------------------------------

    override fun onPageProgress(progress: Int) {
        val bar = binding?.pageProgress ?: return
        if (progress < 100) {
            if (!bar.isShown) bar.show()
            bar.setProgressCompat(progress, true)
        } else {
            bar.hide()
            binding?.swipeRefresh?.isRefreshing = false
        }
    }

    override fun onShowFullscreen(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (fullscreenView != null) {
            callback.onCustomViewHidden()
            return
        }
        fullscreenView = view
        fullscreenCallback = callback

        view.setBackgroundColor(Color.BLACK)
        view.keepScreenOn = true
        (window.decorView as ViewGroup).addView(
            view,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        fullscreenBackCallback.isEnabled = true
    }

    override fun onHideFullscreen() {
        val view = fullscreenView ?: return
        fullscreenView = null
        fullscreenCallback = null
        (window.decorView as ViewGroup).removeView(view)
        WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
        fullscreenBackCallback.isEnabled = false
    }

    /** Back pressed in fullscreen: tell the page, then remove the view. */
    private fun exitFullscreen() {
        fullscreenCallback?.onCustomViewHidden()
        onHideFullscreen()
    }

    override fun showFileChooser(
        filePathCallback: ValueCallback<Array<Uri>>,
        params: WebChromeClient.FileChooserParams?
    ) {
        // A chooser still open from before must be answered, or the page's input stays stuck
        this.filePathCallback?.onReceiveValue(null)
        this.filePathCallback = filePathCallback

        val mediaType = visualMediaType(params?.acceptTypes)
        val multiple = params?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
        val imagesAllowed = mediaType != null && mediaType != ActivityResultContracts.PickVisualMedia.VideoOnly
        val canTakePhoto = imagesAllowed && packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)

        when {
            // Anything other than images/videos (or no accept filter): system document picker
            mediaType == null -> launchDocumentPicker(params)
            // <input capture>: straight to the camera
            params?.isCaptureEnabled == true && canTakePhoto -> launchCamera()
            // Images: offer the camera next to the Photo Picker
            canTakePhoto -> showPhotoSourceDialog(mediaType, multiple)
            else -> launchPhotoPicker(mediaType, multiple)
        }
    }

    /** Photo Picker type for the input's `accept` list, or `null` if it allows other files. */
    private fun visualMediaType(acceptTypes: Array<String>?): ActivityResultContracts.PickVisualMedia.VisualMediaType? {
        val types = acceptTypes.orEmpty().flatMap { it.split(',') }.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (types.isEmpty()) return null
        val images = types.all { it.startsWith("image/") }
        val videos = types.all { it.startsWith("video/") }
        val mixed = types.all { it.startsWith("image/") || it.startsWith("video/") }
        return when {
            images -> ActivityResultContracts.PickVisualMedia.ImageOnly
            videos -> ActivityResultContracts.PickVisualMedia.VideoOnly
            mixed -> ActivityResultContracts.PickVisualMedia.ImageAndVideo
            else -> null
        }
    }

    private fun showPhotoSourceDialog(
        mediaType: ActivityResultContracts.PickVisualMedia.VisualMediaType,
        multiple: Boolean
    ) {
        var handled = false
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.file_chooser_title)
            .setItems(
                arrayOf(getString(R.string.file_chooser_gallery), getString(R.string.file_chooser_camera))
            ) { _, which ->
                handled = true
                if (which == 0) launchPhotoPicker(mediaType, multiple) else launchCamera()
            }
            .setOnDismissListener { if (!handled) deliverFiles(null) }
            .show()
    }

    private fun launchPhotoPicker(
        mediaType: ActivityResultContracts.PickVisualMedia.VisualMediaType,
        multiple: Boolean
    ) {
        val request = PickVisualMediaRequest.Builder().setMediaType(mediaType).build()
        if (multiple) pickMultipleMedia.launch(request) else pickMedia.launch(request)
    }

    private fun launchCamera() {
        try {
            // Must match the FileProvider path in res/xml/file_paths.xml
            val cameraDir = java.io.File(cacheDir, CAMERA_DIR).apply { mkdirs() }
            val imageFile = java.io.File.createTempFile("IMG_${System.currentTimeMillis()}", ".jpg", cameraDir)
            cameraImageFile = imageFile
            takePicture.launch(cameraFileUri(imageFile))
        } catch (e: Exception) {
            Logger.w(LOG_TAG, "Camera unavailable: ${e.message}")
            cameraImageFile?.delete()
            cameraImageFile = null
            deliverFiles(null)
        }
    }

    private fun launchDocumentPicker(params: WebChromeClient.FileChooserParams?) {
        val intent = params?.createIntent()
            ?: Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        try {
            openDocument.launch(intent)
        } catch (e: ActivityNotFoundException) {
            Logger.w(LOG_TAG, "No file picker available")
            deliverFiles(null)
        }
    }

    private fun cameraFileUri(file: java.io.File): Uri =
        FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)

    private fun deliverFiles(uris: Array<Uri>?) {
        filePathCallback?.onReceiveValue(uris)
        filePathCallback = null
    }

    /** Camera captures are only needed until the page has uploaded them. */
    private fun deleteOldCameraFiles() {
        lifecycleScope.launch(Dispatchers.IO) {
            val cutoff = System.currentTimeMillis() - CAMERA_FILE_MAX_AGE_MS
            java.io.File(cacheDir, CAMERA_DIR).listFiles()
                ?.filter { it.lastModified() < cutoff }
                ?.forEach { it.delete() }
        }
    }

    // ------------------------------------------------------------------
    // Long-press menu on links and images
    // ------------------------------------------------------------------

    override fun onCreateContextMenu(menu: ContextMenu, view: View, menuInfo: ContextMenu.ContextMenuInfo?) {
        super.onCreateContextMenu(menu, view, menuInfo)
        val result = (view as? WebView)?.hitTestResult ?: return
        val url = result.extra ?: return
        val uri = url.toUri()
        if (!uri.scheme.equals("https", true) && !uri.scheme.equals("http", true)) return

        when (result.type) {
            WebView.HitTestResult.SRC_ANCHOR_TYPE -> {
                menu.setHeaderTitle(url)
                menu.addAction(R.string.context_open_in_browser) { ExternalLinks.openInCustomTab(this, uri) }
                menu.addAction(R.string.context_share_link) { shareUrl(url) }
                menu.addAction(R.string.context_copy_link) { copyUrl(url) }
            }
            WebView.HitTestResult.IMAGE_TYPE,
            WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                menu.setHeaderTitle(url)
                menu.addAction(R.string.context_open_image) { ExternalLinks.openInCustomTab(this, uri) }
                menu.addAction(R.string.context_share_image) { shareUrl(url) }
                menu.addAction(R.string.context_save_image) {
                    Downloads.enqueue(this, url, AppConfig.userAgent)
                }
            }
            else -> Unit // text, editable fields, …: no menu
        }
    }

    private fun ContextMenu.addAction(titleRes: Int, action: () -> Unit) {
        add(titleRes).setOnMenuItemClickListener {
            action()
            true
        }
    }

    private fun shareUrl(url: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, url)
        }
        startActivity(Intent.createChooser(intent, null))
    }

    private fun copyUrl(url: String) {
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(url, url))
        // Android 13+ shows its own clipboard confirmation
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(this, R.string.context_link_copied, Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        private const val LOG_TAG = "MainActivity"

        private const val AVATAR_SIZE_DP = 56
        private const val HIDE_BARS_AFTER_DP = 24
        private const val SHOW_BARS_AFTER_DP = 8
        private const val BAR_ANIMATION_MS = 220L
        private const val BACK_ONLINE_BAR_MS = 2_000L
        private const val RELOAD_IF_SCROLLED_LESS_THAN_PX = 200
        private const val AVATAR_CACHE_DIR = "avatars"
        private const val PULL_TO_REFRESH_DISTANCE_DP = 64

        // Saved when the renderer died: the URL to load in the recreated activity
        private const val STATE_RELOAD_URL = "reload_url_after_renderer_gone"
        private const val STATE_CAMERA_FILE = "camera_image_file"
        private const val STATE_COVER_RATIO = "cover_ratio"
        private const val NOTIFICATION_ASK_INTERVAL_MS = 30L * 24 * 60 * 60 * 1000

        // cache/<CAMERA_DIR> is the FileProvider path (res/xml/file_paths.xml)
        private const val CAMERA_DIR = "camera"
        private const val CAMERA_FILE_MAX_AGE_MS = 24 * 60 * 60 * 1000L

        // Sign-in/sign-up pages (platform devise routes) never to return to after signing in
        private val MOCK_TEST_PATH = Regex("^/mock_exams/[^/]+/attempts/[0-9]+$")

        private val AUTH_PATH_PREFIXES = listOf(
            "/enter",
            "/users/sign_in",
            "/users/sign_up",
            "/users/auth",
            "/users/password",
            "/confirm-email",
            "/sign_out",
            // After signing out, the next person signing in must not end up on the sign-out page
            "/signout_confirm",
            "/magic_links"
        )
    }
}
