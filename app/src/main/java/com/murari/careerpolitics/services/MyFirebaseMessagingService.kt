package com.murari.careerpolitics.services

import com.murari.careerpolitics.events.PushReceivedEvent
import com.murari.careerpolitics.util.AppEventBus
import com.murari.careerpolitics.util.UserSession
import android.util.Log
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class MyFirebaseMessagingService : FirebaseMessagingService() {

    companion object {
        private const val TAG = "MessagingService"
    }

    private lateinit var channelManager: NotificationChannelManager
    private lateinit var builderFactory: NotificationBuilderFactory
    private lateinit var groupManager: NotificationGroupManager

    override fun onCreate() {
        super.onCreate()

        // Channels are created at app start too (StarterApplication); again here in case of a language change
        channelManager = NotificationChannelManager(applicationContext)
        builderFactory= NotificationBuilderFactory(applicationContext, channelManager)
        groupManager= NotificationGroupManager(applicationContext, builderFactory)
        channelManager.createAllChannels()
        Log.d(TAG, "Notification system initialized")
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        // No payload in the log: it holds names and comment text
        Log.d(TAG, "Push received (${message.data["notification_type"] ?: "unknown"})")
        // Only for the person signed in on this phone: nothing while signed out, nothing for a previous account
        // (its token may still be registered if unregistering failed offline)
        val signedIn = UserSession.userId(applicationContext)
        val recipient = message.data["recipient_id"]
        if (signedIn == null || (!recipient.isNullOrBlank() && recipient != signedIn)) {
            Log.d(TAG, "Push dropped: not for the signed-in user")
            return
        }
        try {
            val data = parseNotificationData(message)
            showRichNotification(data)
            // The app's badge, if it's open
            AppEventBus.post(PushReceivedEvent)
        } catch (ex: Exception) {
            Log.e(TAG, "Failed to process notification", ex)
        }
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.d(TAG, "FCM token refreshed")

        // Register the new token now if someone is signed in; otherwise the next sign-in does
        UserSession.userId(applicationContext)?.let { userId ->
            PushNotificationService.registerFcmToken(applicationContext, userId)
        }
    }

    /**
     * Parse RemoteMessage into NotificationData
     */
    private fun parseNotificationData(message: RemoteMessage): NotificationData {
        if (message.data.isEmpty()) {
            throw IllegalArgumentException("FCM message data payload is empty")
        }

        val data = NotificationData.fromDataPayload(message.data)
            ?: throw IllegalArgumentException("Failed to parse NotificationData")

        if (data.body.isBlank()) {
            throw IllegalArgumentException("Notification body is empty")
        }

        return data
    }


    /** One notification per conversation / reacted post / …, updated in place (NotificationGroupManager). */
    private fun showRichNotification(data: NotificationData) {
        groupManager.showNotification(data)
    }
}
