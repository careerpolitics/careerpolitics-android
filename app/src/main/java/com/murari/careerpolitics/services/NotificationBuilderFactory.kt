package com.murari.careerpolitics.services

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.toColorInt
import androidx.core.net.toUri
import com.murari.careerpolitics.R
import com.murari.careerpolitics.activities.MainActivity
import com.murari.careerpolitics.util.AppShortcuts
import com.murari.careerpolitics.util.Logger
import com.murari.careerpolitics.util.RemoteImages

class NotificationBuilderFactory(
    private val context: Context,
    val channelManager: NotificationChannelManager
) {

    /**
     * Builds the notification for [data], posted with [notificationId]. [previous] is the notification
     * currently showing with that id (same conversation or same reacted post): a new comment is added to
     * its conversation instead of replacing it.
     */
    fun createBuilder(data: NotificationData, notificationId: Int, previous: Notification?): NotificationCompat.Builder {
        val channelId = channelManager.getChannelIdForCategory(data.category)
        // When it was sent, not when it arrived (a phone that was off gets it late); never in the future
        val sentAt = minOf(data.sentAt ?: Long.MAX_VALUE, System.currentTimeMillis())

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(data.title)
            .setContentText(data.body)
            .setAutoCancel(true)
            .setWhen(sentAt)
            .setShowWhen(true)
            // All push notifications form one bundle (NotificationGroupManager's summary)
            .setGroup(NotificationGroupManager.GROUP_KEY)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            // More reactions on the same post: update quietly
            .setSilent(data.silent)

        // Sender avatar + style. FCM calls onMessageReceived off the main thread, so the
        // (short, time-limited) avatar download is fine here.
        val avatar = data.actor?.avatarUrl
            ?.let { RemoteImages.load(it, AVATAR_SIZE_PX) }
            ?.let(RemoteImages::circleCrop)
        avatar?.let(builder::setLargeIcon)

        val actor = data.actor
        val picture = data.imageUrl?.let { RemoteImages.load(it, PICTURE_SIZE_PX) }
        if (actor != null && data.category in CONVERSATION_CATEGORIES) {
            applyConversationStyle(builder, data, actor, avatar, previous, sentAt)
        } else if (picture != null) {
            // A new post with its cover image: the picture when expanded, the title as text
            builder.setStyle(NotificationCompat.BigPictureStyle().bigPicture(picture).setSummaryText(data.body))
        } else if (data.body.isNotEmpty()) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(data.body))
        }

        builder.priority = if (data.category in CONVERSATION_CATEGORIES) {
            NotificationCompat.PRIORITY_HIGH
        } else {
            NotificationCompat.PRIORITY_DEFAULT
        }

        // Color (an invalid value must not drop the whole notification)
        val color = data.color?.let { runCatching { it.toColorInt() }.getOrNull() }
        color?.let { builder.color = it }

        // Lock screen: who and what ("@ana replied to your comment"), the text only once unlocked, unless
        // the user chose to show everything in the system settings
        builder.setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        builder.setPublicVersion(
            NotificationCompat.Builder(context, channelId)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(data.title)
                .apply { color?.let(::setColor) }
                .build()
        )

        data.url?.let { url ->
            builder.setContentIntent(createContentIntent(url, data.notificationType, notificationId))
        }

        // Reply / Like / Follow back / Mark as read (NotificationActionReceiver); tapping opens the page
        data.actions.mapNotNull { it.id.lowercase().takeIf(::isSupported) }
            .filter { canPerform(it, data) }
            .take(MAX_ACTIONS)
            .forEachIndexed { index, actionId -> addAction(builder, actionId, data, notificationId, index) }

        builder.setCategory(
            when (data.category) {
                NotificationCategory.COMMENT,
                NotificationCategory.MENTION,
                NotificationCategory.COMMENT_THREAD -> NotificationCompat.CATEGORY_MESSAGE
                NotificationCategory.REACTION,
                NotificationCategory.FOLLOWER -> NotificationCompat.CATEGORY_SOCIAL
                NotificationCategory.ACHIEVEMENT,
                NotificationCategory.MILESTONE -> NotificationCompat.CATEGORY_STATUS
                NotificationCategory.MODERATION -> NotificationCompat.CATEGORY_SYSTEM
                // Not messages (Do Not Disturb and ranking treat messages as conversations)
                NotificationCategory.JOBS -> NotificationCompat.CATEGORY_EVENT
                NotificationCategory.MOCK_TESTS -> NotificationCompat.CATEGORY_REMINDER
                NotificationCategory.NEW_POSTS,
                NotificationCategory.DIGEST -> NotificationCompat.CATEGORY_RECOMMENDATION
                else -> NotificationCompat.CATEGORY_MESSAGE
            }
        )

        return builder
    }

    /**
     * Comments / mentions as a conversation, one per post: MessagingStyle with the sender as a Person,
     * new comments added to the ones already showing, plus a long-lived conversation shortcut so
     * Android 11+ lists it under "Conversations" (and the user can mark it as priority). The shortcut is
     * kept off the launcher's long-press menu.
     */
    private fun applyConversationStyle(
        builder: NotificationCompat.Builder,
        data: NotificationData,
        actor: Actor,
        avatar: Bitmap?,
        previous: Notification?,
        sentAt: Long
    ) {
        val sender = Person.Builder()
            .setName(actor.name.ifBlank { actor.username })
            .setKey(actor.id)
            .apply { avatar?.let { setIcon(IconCompat.createWithBitmap(it)) } }
            .build()
        val self = Person.Builder().setName(context.getString(R.string.notification_you)).build()
        val conversationTitle = data.target?.title ?: data.title

        val style = previous?.let { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(it) }
            ?: NotificationCompat.MessagingStyle(self)
        style.setConversationTitle(conversationTitle)
            .setGroupConversation(true)
            .addMessage(data.body, sentAt, sender)
        // The latest few messages; the rest are on the page
        while (style.messages.size > MAX_MESSAGES) style.messages.removeAt(0)
        builder.setStyle(style)

        val url = data.url ?: return
        val shortcutId = AppShortcuts.CONVERSATION_PREFIX + (data.groupKey ?: data.target?.id ?: url.hashCode().toString())
        val shortcut = ShortcutInfoCompat.Builder(context, shortcutId)
            .setShortLabel(conversationTitle.ifBlank { sender.name.toString() })
            .setLongLived(true)
            .setPerson(sender)
            .setIcon(avatar?.let(IconCompat::createWithBitmap) ?: IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            .setIntent(Intent(Intent.ACTION_VIEW, url.toUri(), context, MainActivity::class.java))
            // After the app's own launcher shortcuts (rank 0–4)
            .setRank(CONVERSATION_SHORTCUT_RANK)
            .apply {
                // Keep it off the launcher's long-press menu — but only on Android 13+: below that,
                // ShortcutManagerCompat doesn't publish launcher-excluded shortcuts to the system at
                // all, so the notification couldn't become a conversation
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    setExcludedFromSurfaces(ShortcutInfoCompat.SURFACE_LAUNCHER)
                }
            }
            .build()
        try {
            ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
            builder.setShortcutId(shortcutId)
        } catch (e: Exception) {
            // Rate-limited or refused: still a MessagingStyle notification, just not a "conversation"
            Logger.w("NotificationBuilder", "Couldn't publish conversation shortcut", e)
        }
    }

    /**
     * Opens [url] in MainActivity (singleTask, so an existing instance gets onNewIntent).
     * [requestCode] must be unique per notification, otherwise FLAG_UPDATE_CURRENT would
     * overwrite another notification's extras.
     */
    fun createContentIntent(url: String, notificationType: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("url", url)
            putExtra("notification_type", notificationType)
            putExtra(NotificationActionReceiver.EXTRA_NOTIFICATION_ID, requestCode)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun isSupported(actionId: String) = actionId in SUPPORTED_ACTIONS

    // Each action needs something to act on
    private fun canPerform(actionId: String, data: NotificationData): Boolean = when (actionId) {
        NotificationActionReceiver.ACTION_REPLY -> data.target?.type == "Comment" || data.target?.type == "Article"
        NotificationActionReceiver.ACTION_LIKE -> data.target?.type == "Comment"
        NotificationActionReceiver.ACTION_FOLLOW_BACK -> data.actor != null
        NotificationActionReceiver.ACTION_MARK_READ -> data.target?.type == "Comment" || data.target?.type == "Article"
        else -> false
    }

    private fun addAction(builder: NotificationCompat.Builder, actionId: String, data: NotificationData, notificationId: Int, index: Int) {
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.INTENT_ACTION_PREFIX + actionId
            putExtra(NotificationActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
            putExtra(NotificationActionReceiver.EXTRA_ACTION, actionId)
            putExtra(NotificationActionReceiver.EXTRA_TARGET_TYPE, data.target?.type)
            putExtra(NotificationActionReceiver.EXTRA_TARGET_ID, data.target?.id)
            putExtra(NotificationActionReceiver.EXTRA_ACTOR_ID, data.actor?.id)
            putExtra(NotificationActionReceiver.EXTRA_URL, data.url)
        }
        val isReply = actionId == NotificationActionReceiver.ACTION_REPLY
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            // Distinct from the content intent (notificationId) and the other actions
            31 * notificationId + index + 1,
            intent,
            // The reply text is added to the intent by the system, so that one must be mutable
            PendingIntent.FLAG_UPDATE_CURRENT or (if (isReply) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE)
        )
        val (labelRes, semantic) = when (actionId) {
            NotificationActionReceiver.ACTION_REPLY -> R.string.notification_action_reply to NotificationCompat.Action.SEMANTIC_ACTION_REPLY
            NotificationActionReceiver.ACTION_LIKE -> R.string.notification_action_like to NotificationCompat.Action.SEMANTIC_ACTION_THUMBS_UP
            NotificationActionReceiver.ACTION_FOLLOW_BACK -> R.string.notification_action_follow_back to NotificationCompat.Action.SEMANTIC_ACTION_NONE
            else -> R.string.notification_action_mark_read to NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ
        }
        val action = NotificationCompat.Action.Builder(R.drawable.ic_notification, context.getString(labelRes), pendingIntent)
            .setSemanticAction(semantic)
            .setShowsUserInterface(false)
            .apply {
                if (isReply) {
                    addRemoteInput(
                        RemoteInput.Builder(NotificationActionReceiver.KEY_REPLY_TEXT)
                            .setLabel(context.getString(R.string.notification_reply_hint))
                            .build()
                    )
                    setAllowGeneratedReplies(true)
                }
            }
            .build()
        builder.addAction(action)
    }

    private companion object {
        val SUPPORTED_ACTIONS = setOf(
            NotificationActionReceiver.ACTION_REPLY,
            NotificationActionReceiver.ACTION_LIKE,
            NotificationActionReceiver.ACTION_FOLLOW_BACK,
            NotificationActionReceiver.ACTION_MARK_READ
        )

        val CONVERSATION_CATEGORIES = setOf(
            NotificationCategory.COMMENT,
            NotificationCategory.MENTION,
            NotificationCategory.COMMENT_THREAD
        )

        const val AVATAR_SIZE_PX = 192

        const val PICTURE_SIZE_PX = 1024
        const val CONVERSATION_SHORTCUT_RANK = 100
        const val MAX_ACTIONS = 3
        const val MAX_MESSAGES = 5
    }
}
