package com.murari.careerpolitics.ui.shell

import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.murari.careerpolitics.R
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.databinding.ActivityMainBinding
import com.murari.careerpolitics.ui.shell.ShellRoutes.FocusedPage
import com.murari.careerpolitics.util.Analytics
import com.murari.careerpolitics.util.PlayReview

/**
 * What the current page is, and the frame that goes with it:
 * - a focused page (back arrow + title, no tabs, no hiding on scroll) for sign-in and editor pages, and for other
 *   sites' pages (GitHub / X sign-in), which can't make room for floating bars and so sit between them instead;
 * - a mock test in progress: the screen stays on, the test has its own header, and back asks first (the timer keeps
 *   running).
 *
 * [goBack]: back in the page history; [openMockTests]: where leaving a test goes when there's nothing behind it.
 */
class PageMode(
    private val activity: ComponentActivity,
    private val binding: () -> ActivityMainBinding?,
    private val shellBars: ShellBars,
    private val jobsPath: () -> String,
    private val onNotificationsPage: () -> Unit,
    private val goBack: () -> Unit,
    private val openMockTests: () -> Unit
) {

    /** Sign-in / editor / other sites: back + title, no tabs. */
    var focused = false
        private set

    /** A mock test in progress. */
    var mockTest = false
        private set

    // During a mock test, back (or the bar's back arrow) asks first
    val mockTestBackCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = confirmLeaveMockTest()
    }

    /** The WebView shows [url] (or a native list shows: [nativeList], the frame of an ordinary tab). */
    fun update(url: String?, nativeList: Boolean = false) {
        val b = binding() ?: return
        if (nativeList) {
            focused = false
            setMockTest(false)
            shellBars.setMode(focused = false, betweenBars = false, ownHeader = false)
            return
        }
        val external = url != null && url.startsWith("http") && !AppConfig.isValidAppUrl(url)
        val title = if (external) url?.toUri()?.host
        else ShellRoutes.focusedPageFor(url, jobsPath())?.let { activity.getString(titleOf(it)) }
        focused = title != null
        b.focusedTitle.text = title
        if (url != null && AppConfig.isValidAppUrl(url)) {
            Analytics.page(ShellRoutes.pathOf(url))
            if (ShellRoutes.pathOf(url) == "/notifications") onNotificationsPage()
        }
        val mockTest = !external && ShellRoutes.isMockTestUrl(url)
        // From the test to its result: a finished test (a good moment for Play's review card)
        if (this.mockTest && !mockTest && ShellRoutes.isResultPath(ShellRoutes.pathOf(url))) {
            PlayReview.onMockTestFinished(activity, activity.lifecycleScope)
        }
        setMockTest(mockTest)
        shellBars.setMode(focused = focused, betweenBars = external, ownHeader = mockTest)
    }

    /** [leave]: where to go instead of back (a notification or link that arrived during the test). */
    fun confirmLeaveMockTest(leave: (() -> Unit)? = null) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.mock_test_leave_title)
            .setMessage(R.string.mock_test_leave_message)
            .setNegativeButton(R.string.mock_test_leave_stay, null)
            .setPositiveButton(R.string.mock_test_leave_confirm) { _, _ ->
                when {
                    leave != null -> leave()
                    binding()?.webView?.canGoBack() == true -> goBack()
                    else -> openMockTests()
                }
            }
            .show()
    }

    private fun setMockTest(mockTest: Boolean) {
        if (this.mockTest == mockTest) return
        this.mockTest = mockTest
        // A test takes up to a few hours of reading: the screen stays on (only while this page shows)
        binding()?.webView?.keepScreenOn = mockTest
        mockTestBackCallback.isEnabled = mockTest
    }

    private fun titleOf(page: FocusedPage): Int = when (page) {
        FocusedPage.CREATE_POST -> R.string.focused_create_post
        FocusedPage.SUGGEST_JOB -> R.string.focused_suggest_job
        FocusedPage.EDIT_JOB -> R.string.focused_edit_job
        FocusedPage.EDIT_POST -> R.string.focused_edit_post
        FocusedPage.SIGN_OUT -> R.string.focused_sign_out
        FocusedPage.MOCK_TEST -> R.string.focused_mock_test
        FocusedPage.CREATE_ACCOUNT -> R.string.focused_create_account
        FocusedPage.LOG_IN -> R.string.focused_log_in
    }
}
