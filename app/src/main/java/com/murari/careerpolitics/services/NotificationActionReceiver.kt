package com.murari.careerpolitics.services

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.murari.careerpolitics.R
import com.murari.careerpolitics.util.UserSession
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.util.Logger
import com.murari.careerpolitics.util.network.ApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * The buttons on push notifications: Reply (typed in the notification), Like, Follow back, Mark as
 * read. Sent to the platform's `/app/notification_actions` signed in with the WebView's cookies.
 */
class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        scope.launch {
            try {
                // Broadcasts get about 10 s: give up before Android does
                withTimeoutOrNull(ACTION_TIMEOUT_MS) { handle(app, intent) }
            } catch (e: Exception) {
                Logger.e(LOG_TAG, "Notification action failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    private fun handle(context: Context, intent: Intent) {
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)
        // Signed out since the notification came: nothing is sent (it would go out as nobody, or the next person)
        if (UserSession.userId(context) == null) {
            NotificationGroupManager.cancel(context, notificationId)
            return
        }
        val action = intent.getStringExtra(EXTRA_ACTION) ?: return
        val targetType = intent.getStringExtra(EXTRA_TARGET_TYPE)
        val targetId = intent.getStringExtra(EXTRA_TARGET_ID)
        val body = JSONObject().put("notification_action", action)

        when (action) {
            ACTION_REPLY -> {
                val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_REPLY_TEXT)?.toString()?.trim()
                if (text.isNullOrEmpty() || targetId == null) {
                    refresh(context, notificationId) // stop the "sending" spinner
                    return
                }
                body.put("body", text)
                if (targetType == "Article") body.put("article_id", targetId) else body.put("comment_id", targetId)
                if (send(body)) {
                    appendOwnReply(context, notificationId, text)
                } else {
                    refresh(context, notificationId, context.getString(R.string.notification_reply_failed))
                }
            }
            ACTION_LIKE -> {
                body.put("comment_id", targetId ?: return)
                if (send(body)) NotificationGroupManager.cancel(context, notificationId)
            }
            ACTION_FOLLOW_BACK -> {
                body.put("user_id", intent.getStringExtra(EXTRA_ACTOR_ID) ?: return)
                if (send(body)) NotificationGroupManager.cancel(context, notificationId)
            }
            ACTION_MARK_READ -> {
                // Gone right away; the site catches up in the background
                NotificationGroupManager.cancel(context, notificationId)
                body.put("notifiable_type", targetType ?: return).put("notifiable_id", targetId ?: return)
                send(body)
            }
        }
    }

    private fun send(body: JSONObject): Boolean = try {
        val response = ApiClient.post(
            url = AppConfig.url(ACTIONS_PATH),
            body = body,
            headers = mapOf(APP_HEADER to "1")
        )
        if (!response.isSuccess) Logger.w(LOG_TAG, "Notification action rejected (${response.code})")
        response.isSuccess
    } catch (e: Exception) {
        Logger.w(LOG_TAG, "Couldn't send notification action", e)
        false
    }

    /** The reply was posted: show it in the conversation, like a chat app (no new sound). */
    private fun appendOwnReply(context: Context, notificationId: Int, text: String) {
        val current = activeNotification(context, notificationId) ?: return
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(current)
        if (style == null) {
            NotificationGroupManager.cancel(context, notificationId)
            return
        }
        // A null person is the user themselves
        style.addMessage(text, System.currentTimeMillis(), null as androidx.core.app.Person?)
        val updated = NotificationCompat.Builder(context, current)
            .setStyle(style)
            .setSubText(null)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        manager(context).notify(notificationId, updated)
    }

    /** Posts the notification again (ends the reply spinner), optionally with a note under it. */
    private fun refresh(context: Context, notificationId: Int, note: String? = null) {
        val current = activeNotification(context, notificationId) ?: return
        val updated = NotificationCompat.Builder(context, current)
            .setSubText(note)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        manager(context).notify(notificationId, updated)
    }

    private fun activeNotification(context: Context, id: Int) =
        runCatching { manager(context).activeNotifications.firstOrNull { it.id == id }?.notification }.getOrNull()

    private fun manager(context: Context) = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    companion object {
        private const val LOG_TAG = "NotificationAction"
        private const val ACTIONS_PATH = "app/notification_actions"
        private const val APP_HEADER = "X-CareerPolitics-App"
        private const val ACTION_TIMEOUT_MS = 9_000L

        const val INTENT_ACTION_PREFIX = "com.murari.careerpolitics.notification."
        const val EXTRA_NOTIFICATION_ID = "notification_id"
        const val EXTRA_ACTION = "notification_action"
        const val EXTRA_TARGET_TYPE = "target_type"
        const val EXTRA_TARGET_ID = "target_id"
        const val EXTRA_ACTOR_ID = "actor_id"
        const val EXTRA_URL = "url"
        const val KEY_REPLY_TEXT = "reply_text"

        // Platform action ids (PushNotifications::Payload::BasePayload#build_action)
        const val ACTION_REPLY = "reply"
        const val ACTION_LIKE = "like"
        const val ACTION_FOLLOW_BACK = "follow_back"
        const val ACTION_MARK_READ = "mark_read"

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
