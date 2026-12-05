package com.murari.careerpolitics.auth

import android.app.Activity
import android.webkit.WebView
import android.widget.Toast
import com.murari.careerpolitics.R
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.ui.shell.ShellRoutes
import com.murari.careerpolitics.util.Logger
import kotlinx.coroutines.CoroutineScope

/**
 * "Continue with Google" on the site's pages. Google's web OAuth can't sign the WebView in (Google blocks it in
 * WebViews, and finishing it in a Custom Tab signs in Chrome instead), so the native flow ([GoogleAuthManager]) signs
 * in, and the WebView goes back to the page where sign-in started.
 */
class WebViewGoogleSignIn(
    private val activity: Activity,
    scope: CoroutineScope,
    private val webView: () -> WebView?
) {

    private var returnUrl: String? = null

    private val googleAuthManager = GoogleAuthManager(
        activity = activity,
        scope = scope,
        onAuthComplete = {
            webView()?.loadUrl(returnUrl ?: AppConfig.baseUrl)
            returnUrl = null
        },
        onAuthFailed = { reason ->
            Logger.w(LOG_TAG, "Native Google sign-in failed ($reason)")
            showUnavailable()
        }
    )

    fun init() = googleAuthManager.init()

    /** The page started Google sign-in. */
    fun start() {
        returnUrl = pageToReturnTo()
        if (!googleAuthManager.launchSignIn()) showUnavailable()
    }

    /** Stay in the app on the site's sign-in page, where email sign-in works. */
    private fun showUnavailable() {
        Toast.makeText(activity, R.string.google_sign_in_failed, Toast.LENGTH_LONG).show()
        val webView = webView() ?: return
        if (ShellRoutes.pathOf(webView.url) != "/enter") webView.loadUrl(AppConfig.url("enter"))
    }

    /**
     * The most recent page in the WebView history that isn't a sign-in page (e.g. the article
     * where the user tapped "log in to comment"), or the home page if there is none.
     */
    private fun pageToReturnTo(): String {
        val history = webView()?.copyBackForwardList() ?: return AppConfig.baseUrl
        for (index in history.currentIndex downTo 0) {
            val url = history.getItemAtIndex(index)?.url ?: continue
            if (AppConfig.isValidAppUrl(url) && !ShellRoutes.isAuthPath(ShellRoutes.pathOf(url))) return url
        }
        return AppConfig.baseUrl
    }

    private companion object {
        const val LOG_TAG = "WebViewGoogleSignIn"
    }
}
