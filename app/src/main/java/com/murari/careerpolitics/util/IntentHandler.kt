package com.murari.careerpolitics.util

import android.content.Intent
import android.webkit.WebView
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.services.NotificationActionReceiver
import com.murari.careerpolitics.services.NotificationGroupManager

/**
 * Handles incoming intents for the main activity:
 *  - Android App Links (deep links)
 *  - Push-notification click intents
 *
 * Keeps intent-parsing logic out of the Activity.
 */
object IntentHandler {

    private const val LOG_TAG = "IntentHandler"

    /**
     * Attempt to handle an App-Link deep-link intent.
     * @return `true` if the URL was loaded in the WebView.
     */
    fun handleAppLink(intent: Intent?, webView: WebView): Boolean {
        val deepLinkUrl = intent?.dataString ?: return false

        if (!AppConfig.isValidAppUrl(deepLinkUrl)) {
            Logger.d(LOG_TAG, "Ignoring non-app deep link: $deepLinkUrl")
            return false
        }

        Logger.d(LOG_TAG, "Opening app link in WebView: $deepLinkUrl")
        webView.loadUrl(deepLinkUrl)
        return true
    }

    /**
     * "Share to CareerPolitics" from another app: opens the editor prefilled with the shared text.
     * @return `true` if the intent was a text share.
     */
    fun handleShare(intent: Intent?, webView: WebView): Boolean {
        if (intent?.action != Intent.ACTION_SEND || intent.type != "text/plain") return false
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() } ?: return false
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)

        Logger.d(LOG_TAG, "Opening editor for shared text")
        webView.loadUrl(SharePrefill.newPostUrl(subject, text))
        // Handled once: don't reopen the editor when the intent is re-delivered
        intent.action = Intent.ACTION_MAIN
        return true
    }

    /**
     * Handle a push-notification click intent.
     * Loads the notification URL and cleans up the extras.
     * @return `true` if a notification URL was loaded.
     */
    fun handleNotification(intent: Intent?, webView: WebView): Boolean {
        if (intent == null) return false

        try {
            val url = intent.getStringExtra("url")
            val notificationType = intent.getStringExtra("notification_type")
            val actionType = intent.getStringExtra("action")

            if (url.isNullOrBlank()) {
                Logger.d(LOG_TAG, "Notification intent without URL, ignoring")
                return false
            }
            Analytics.event("notification_open", "type" to (notificationType ?: "unknown"))

            // MainActivity is exported, so any app can send this extra. Only load our own
            // https pages: loadUrl() bypasses shouldOverrideUrlLoading, and a javascript:
            // URL would run inside the signed-in page.
            if (!AppConfig.isValidAppUrl(url)) {
                Logger.w(LOG_TAG, "Ignoring notification intent with non-app URL")
                return false
            }

            webView.loadUrl(url)
            // The tapped notification is gone; so is the bundle's summary if it was the last but one
            intent.getIntExtra(NotificationActionReceiver.EXTRA_NOTIFICATION_ID, 0)
                .takeIf { it != 0 }
                ?.let { NotificationGroupManager.cancel(webView.context, it) }

            Logger.d(
                LOG_TAG,
                "Notification clicked: type=$notificationType, action=$actionType, url=$url"
            )

            intent.removeExtra("url")
            intent.removeExtra("notification_type")
            intent.removeExtra("action")
            return true
        } catch (e: Exception) {
            Logger.e(LOG_TAG, "Failed to handle notification intent", e)
            return false
        }
    }
}
