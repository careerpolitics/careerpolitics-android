package com.murari.careerpolitics.ui.shell

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.drawerlayout.widget.DrawerLayout
import com.murari.careerpolitics.R
import com.murari.careerpolitics.databinding.ActivityMainBinding
import kotlin.math.roundToInt

/**
 * The app's bars around the page, edge to edge like LinkedIn: the page runs under the system bars; the top bar sits
 * right below a solid status-bar strip, the tabs right above the gesture area. Scrolling down slides both away (the
 * page shows through the gesture area), any scroll up or reaching the top brings them back. The page is told how
 * much room they take ([onShellInsets], CSS px), so it pads itself and its own fixed bars follow ours.
 *
 * The activity sets the page's mode ([setMode]): a focused page (back arrow + title, no tabs, nothing hides), another
 * site's page (between the bars: it can't make room for them), a page with its own header (a mock test).
 */
class ShellBars(
    // Read when used, not when created: an activity's resources don't exist yet in its constructor
    private val context: Context,
    private val binding: () -> ActivityMainBinding?,
    private val onShellInsets: (top: Int, bottom: Int, topVisible: Int, bottomVisible: Int) -> Unit,
    /** The keyboard opened or closed (pull-to-refresh follows it). */
    private val onKeyboardChanged: () -> Unit
) {

    var keyboardVisible = false
        private set

    private var focused = false
    private var betweenBars = false
    private var ownHeader = false
    private var hidden = false
    private var scrollTravel = 0
    // System bars (px): the top bar sits below the status bar, the tabs above the gesture area
    private var statusBarInset = 0
    private var navigationBarInset = 0

    fun attach(webView: WebView) {
        val b = binding() ?: return
        ViewCompat.setOnApplyWindowInsetsListener(b.content) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            // While typing, give the page the room: no tabs / mini-player above the keyboard
            keyboardVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
            // Lift the page above the keyboard so comment boxes stay visible
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.updatePadding(left = bars.left, top = 0, right = bars.right, bottom = if (keyboardVisible) ime.bottom else 0)
            statusBarInset = bars.top
            navigationBarInset = if (keyboardVisible) 0 else bars.bottom
            b.statusBarScrim.updateLayoutParams { height = statusBarInset }
            b.topChrome.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = statusBarInset }
            b.bottomChrome.updatePadding(bottom = navigationBarInset)
            updateChrome()
            onKeyboardChanged()
            insets
        }
        // BottomNavigationView always pads itself for the system bars (its own insets listener ignores
        // paddingBottomSystemWindowInsets). bottom_chrome and the content view already do, so without this the tabs
        // sat a whole gesture area too high (and too narrow in landscape).
        ViewCompat.setOnApplyWindowInsetsListener(b.bottomNav) { view, insets ->
            view.updatePadding(left = 0, right = 0, bottom = 0)
            insets
        }

        // Bars change height (mini-player, offline bar, focused bar, font size): keep the page's room in sync
        val onResize = View.OnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) {
                if (hidden) applyTranslation(animate = false)
                applyShellInsets()
            }
        }
        b.topChrome.addOnLayoutChangeListener(onResize)
        b.bottomChrome.addOnLayoutChangeListener(onResize)

        val density = context.resources.displayMetrics.density
        val hideAfter = HIDE_AFTER_DP * density
        val showAfter = SHOW_AFTER_DP * density
        webView.setOnScrollChangeListener { _, _, scrollY, _, oldScrollY ->
            val dy = scrollY - oldScrollY
            if (scrollY <= (binding()?.topChrome?.height ?: 0) / 2) {
                scrollTravel = 0
                setHidden(false)
                return@setOnScrollChangeListener
            }
            scrollTravel = if ((dy > 0) == (scrollTravel > 0)) scrollTravel + dy else dy
            if (scrollTravel > hideAfter) setHidden(true) else if (scrollTravel < -showAfter) setHidden(false)
        }
    }

    /**
     * [focused]: back arrow + title, no tabs. [betweenBars]: another site's page, laid out between the bars.
     * [ownHeader]: the page has its own header (a mock test), so the focused bar stays hidden.
     */
    fun setMode(focused: Boolean, betweenBars: Boolean, ownHeader: Boolean) {
        val b = binding() ?: return
        this.focused = focused
        this.ownHeader = ownHeader
        if (this.betweenBars != betweenBars) {
            this.betweenBars = betweenBars
            val params = b.swipeRefresh.layoutParams as ConstraintLayout.LayoutParams
            params.topToTop = if (betweenBars) ConstraintLayout.LayoutParams.UNSET else ConstraintLayout.LayoutParams.PARENT_ID
            params.topToBottom = if (betweenBars) R.id.top_chrome else ConstraintLayout.LayoutParams.UNSET
            params.bottomToBottom = if (betweenBars) ConstraintLayout.LayoutParams.UNSET else ConstraintLayout.LayoutParams.PARENT_ID
            params.bottomToTop = if (betweenBars) R.id.bottom_chrome else ConstraintLayout.LayoutParams.UNSET
            b.swipeRefresh.layoutParams = params
        }
        updateChrome()
    }

    /** A new page starts with the bars shown. */
    fun newPage() {
        scrollTravel = 0
        setHidden(false, animate = false)
    }

    /** Tells the page how much room the bars take (WebViewManager.setShellInsets), in dp (= CSS px). */
    fun applyShellInsets() {
        val b = binding() ?: return
        val density = context.resources.displayMetrics.density
        fun dp(px: Int) = (px / density).roundToInt()
        // Other sites' pages sit between the bars
        val top = if (betweenBars) 0 else statusBarInset + b.topChrome.height
        val bottom = if (betweenBars) 0 else b.bottomChrome.height
        onShellInsets(
            dp(top),
            dp(bottom),
            // Bars hidden: the page scrolls under the system bars, but the site's fixed bars (article actions,
            // snackbars) stay clear of the status bar and the gesture area / navigation buttons
            dp(if (betweenBars) 0 else if (hidden) statusBarInset else top),
            dp(if (betweenBars) 0 else if (hidden) maxOf(bottomRoomWhenHidden(), navigationBarInset) else bottom)
        )
        // Pull-to-refresh spinner appears below the top bar
        val spinnerTop = if (betweenBars) 0 else top
        b.swipeRefresh.setProgressViewOffset(false, spinnerTop, spinnerTop + (PULL_TO_REFRESH_DISTANCE_DP * density).roundToInt())
    }

    /** The room the bars take over the page (px; 0 for other sites' pages): native views over the page pad by it. */
    val pageTopPx: Int
        get() = if (betweenBars) 0 else statusBarInset + (binding()?.topChrome?.height ?: 0)
    val pageBottomPx: Int
        get() = if (betweenBars) 0 else binding()?.bottomChrome?.height ?: 0

    /** Which bars show (focused page, keyboard), then the page's room for them. */
    private fun updateChrome() {
        val b = binding() ?: return
        b.topBar.isVisible = !focused
        // A mock test has its own header (✕, title, timer); the app's bar would be a second one
        b.focusedBar.isVisible = focused && !ownHeader
        val showTabs = !focused && !keyboardVisible
        b.bottomNav.isVisible = showTabs
        b.bottomDivider.isVisible = showTabs
        b.miniPlayer.isVisible = showTabs
        b.drawerLayout.setDrawerLockMode(if (focused) DrawerLayout.LOCK_MODE_LOCKED_CLOSED else DrawerLayout.LOCK_MODE_UNLOCKED)
        if (focused || keyboardVisible) setHidden(false, animate = false)
        b.root.post { applyShellInsets() } // heights are known after layout
    }

    private fun setHidden(hidden: Boolean, animate: Boolean = true) {
        if (hidden && (focused || betweenBars || keyboardVisible)) return
        if (this.hidden == hidden) return
        this.hidden = hidden
        applyTranslation(animate)
        applyShellInsets()
    }

    private fun applyTranslation(animate: Boolean) {
        val b = binding() ?: return
        // The top bar slides under the status-bar strip
        val topY = if (hidden) -b.topChrome.height.toFloat() else 0f
        val bottomY = if (hidden) (b.bottomChrome.height - bottomRoomWhenHidden()).toFloat() else 0f
        if (animate) {
            b.topChrome.animate().translationY(topY).setDuration(ANIMATION_MS).start()
            b.bottomChrome.animate().translationY(bottomY).setDuration(ANIMATION_MS).start()
        } else {
            b.topChrome.translationY = topY
            b.bottomChrome.translationY = bottomY
        }
    }

    // What stays of the bottom bars when hidden: nothing (the page shows through the gesture area), except while the
    // offline (or "Back online") bar shows: then they all stay, so it stays readable
    private fun bottomRoomWhenHidden(): Int {
        val b = binding() ?: return 0
        return if (b.offlineBar.isVisible) b.bottomChrome.height else 0
    }

    private companion object {
        const val HIDE_AFTER_DP = 24
        const val SHOW_AFTER_DP = 8
        const val ANIMATION_MS = 220L
        const val PULL_TO_REFRESH_DISTANCE_DP = 64
    }
}
