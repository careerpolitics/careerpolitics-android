package com.murari.careerpolitics.ui.shell

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.firebase.messaging.FirebaseMessaging
import com.murari.careerpolitics.R
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.util.AlertPermissionRequest
import com.murari.careerpolitics.util.AppPreferences
import com.murari.careerpolitics.util.Logger
import com.murari.careerpolitics.util.UserSession

/**
 * Android's notification permission (13+), asked when it makes sense: after signing in, with a short explanation
 * first and not again for [ASK_INTERVAL_MS] after "Not now"; right away (no cool-down) when someone turns on alerts
 * for a tag; on the notifications page, a way to the settings when they're off.
 *
 * Create in the activity's constructor (it registers an activity result). [snackbar] makes a snackbar above the
 * app's tabs, or null when there's no screen to show it on.
 */
class NotificationPermissionPrompt(
    private val activity: ComponentActivity,
    private val snackbar: (text: Int, duration: Int) -> Snackbar?
) {

    // Whether the pending request came from "Get alerts for #tag" (then a refusal Android no longer asks about gets
    // a way to the settings)
    private var requestedForAlerts = false
    private var offeredThisSession = false

    private val launcher = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
        if (isGranted) {
            subscribeToBroadcasts()
        } else if (requestedForAlerts && !activity.shouldShowRequestPermissionRationale(PERMISSION)) {
            // Blocked earlier ("Don't allow" twice): Android shows no prompt any more
            showNotificationsOff()
        }
        requestedForAlerts = false
    }

    /** Signed in (or signing in): asks, with a short explanation first, unless asked recently. */
    fun askIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || isGranted()) {
            subscribeToBroadcasts()
            return
        }
        val askedAt = AppPreferences.notificationAskedAt(activity)
        if (askedAt != 0L && System.currentTimeMillis() - askedAt < ASK_INTERVAL_MS) return
        AppPreferences.setNotificationAskedAt(activity, System.currentTimeMillis())
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.notification_permission_title)
            .setMessage(R.string.notification_permission_message)
            .setNegativeButton(R.string.notification_permission_not_now, null)
            .setPositiveButton(R.string.notification_permission_allow) { _, _ -> launcher.launch(PERMISSION) }
            .show()
    }

    /** Signed out at start: subscribe to the broadcasts only if notifications are already allowed. */
    fun subscribeIfAllowed() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || isGranted()) subscribeToBroadcasts()
    }

    /**
     * Alerts for a tag were just turned on on the site ("Get alerts for #bpsc"). They asked for alerts, so the
     * permission is asked for right away, with a line saying what it's for. Already allowed: the device is
     * registered for pushes; notifications switched off for the app: a way to its settings.
     */
    fun askForAlerts(request: AlertPermissionRequest) {
        if (UserSession.userId(activity) == null) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || isGranted()) {
            subscribeToBroadcasts()
            if (!NotificationManagerCompat.from(activity).areNotificationsEnabled()) showNotificationsOff()
            return
        }
        val alerts = activity.getString(
            if (request.kind == AlertPermissionRequest.Kind.JOBS) R.string.alert_permission_jobs
            else R.string.alert_permission_mock_tests
        )
        val message = request.tag?.let { activity.getString(R.string.alert_permission_message_tag, alerts, it) }
            ?: activity.getString(R.string.alert_permission_message, alerts)
        AppPreferences.setNotificationAskedAt(activity, System.currentTimeMillis())
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.alert_permission_title)
            .setMessage(message)
            .setNegativeButton(R.string.notification_permission_not_now, null)
            .setPositiveButton(R.string.notification_permission_allow) { _, _ ->
                requestedForAlerts = true
                launcher.launch(PERMISSION)
            }
            .show()
    }

    /** On the notifications page, when the app's notifications are off: a way to turn them on (once per session). */
    fun offerOnNotificationsPage() {
        if (offeredThisSession || UserSession.userId(activity) == null) return
        if (NotificationManagerCompat.from(activity).areNotificationsEnabled()) return
        offeredThisSession = true
        showNotificationsOff()
    }

    /** "Notifications are off for this app" with a way to the app's notification settings. */
    private fun showNotificationsOff() {
        snackbar(R.string.notifications_off_banner, Snackbar.LENGTH_LONG)
            ?.setAction(R.string.notifications_off_action) {
                // Works for both "never asked" and "Don't allow" (on Android 13+ the switch there grants the permission)
                activity.startActivity(
                    Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, activity.packageName)
                )
            }
            ?.show()
    }

    private fun isGranted() =
        ContextCompat.checkSelfPermission(activity, PERMISSION) == PackageManager.PERMISSION_GRANTED

    // Broadcast topic; the user's own token is registered with the site on sign-in (PushNotificationService)
    private fun subscribeToBroadcasts() {
        try {
            FirebaseMessaging.getInstance().subscribeToTopic(AppConfig.firebaseBroadcastTopic)
            Logger.d(LOG_TAG, "Push Notifications initialized (awaiting user auth for token registration)")
        } catch (e: Exception) {
            Logger.e(LOG_TAG, "Error initializing push notifications", e)
        }
    }

    private companion object {
        const val LOG_TAG = "NotificationPermission"
        const val PERMISSION = Manifest.permission.POST_NOTIFICATIONS
        const val ASK_INTERVAL_MS = 30L * 24 * 60 * 60 * 1000
    }
}
