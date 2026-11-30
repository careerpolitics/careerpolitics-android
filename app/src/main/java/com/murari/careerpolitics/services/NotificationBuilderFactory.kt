package com.murari.careerpolitics.services

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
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
     * Creates a NotificationCompat.Builder for a given category.
     * Channel must already be created.
     *
     * @param notificationId the id the notification is posted with; also keeps its
     *   PendingIntents distinct from other notifications'.
     */
    fun createBuilder(data: NotificationData, notificationId: Int): NotificationCompat.Builder {

        val channelId = channelManager.getChannelIdForCategory(data.category)

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(data.title)
            .setContentText(data.body)
            .setAutoCancel(true)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)

        // ----------------------------------------------------
        // Sender avatar + style. FCM calls onMessageReceived off the main thread, so the
        // (short, time-limited) avatar download is fine here.
        // ----------------------------------------------------
        val avatar = data.actor?.avatarUrl
            ?.let { RemoteImages.load(it, AVATAR_SIZE_PX) }
            ?.let(RemoteImages::circleCrop)
        avatar?.let(builder::setLargeIcon)

        val actor = data.actor
        if (actor != null && data.category in CONVERSATION_CATEGORIES) {
            applyConversationStyle(builder, data, actor, avatar)
        } else if (data.body.isNotEmpty()) {
            val style = NotificationCompat.BigTextStyle()
                .bigText(data.body)

            data.actor?.username?.let { username ->
                style.setSummaryText("@$username")
            }

            builder.setStyle(style)
        }

        // ----------------------------------------------------
        // Priority
        // ----------------------------------------------------
        builder.priority = when (data.category) {
            NotificationCategory.COMMENT,
            NotificationCategory.MENTION,
            NotificationCategory.COMMENT_THREAD ->
                NotificationCompat.PRIORITY_HIGH
            else ->
                NotificationCompat.PRIORITY_DEFAULT
        }

        // ----------------------------------------------------
        // Color (an invalid value must not drop the whole notification)
        // ----------------------------------------------------
        data.color
            ?.let { runCatching { it.toColorInt() }.getOrNull() }
            ?.let { builder.color = it }

        // ----------------------------------------------------
        // Content intent (deep link)
        // ----------------------------------------------------
        data.url?.let { url ->
            builder.setContentIntent(createContentIntent(url, data.notificationType, notificationId))
        }

        // ----------------------------------------------------
        // Grouping
        // ----------------------------------------------------
        data.groupKey?.let {
            builder.setGroup(it)
        }

        // ----------------------------------------------------
        // Actions — only ones that open a page. Reply/like/mark-read need a receiver that
        // calls the platform, which doesn't exist yet, so they're not shown.
        // ----------------------------------------------------
        data.actions
            .filter { it.type.lowercase() in NAVIGATION_ACTION_TYPES }
            .forEachIndexed { index, action -> addNavigationAction(builder, action, data, notificationId, index) }

        // ----------------------------------------------------
        // System category (Android optimization)
        // ----------------------------------------------------
        builder.setCategory(
            when (data.category) {
                NotificationCategory.COMMENT,
                NotificationCategory.MENTION,
                NotificationCategory.COMMENT_THREAD ->
                    NotificationCompat.CATEGORY_MESSAGE

                NotificationCategory.REACTION,
                NotificationCategory.FOLLOWER ->
                    NotificationCompat.CATEGORY_SOCIAL

                NotificationCategory.ACHIEVEMENT,
                NotificationCategory.MILESTONE ->
                    NotificationCompat.CATEGORY_STATUS

                NotificationCategory.MODERATION ->
                    NotificationCompat.CATEGORY_SYSTEM

                else ->
                    NotificationCompat.CATEGORY_MESSAGE
            }
        )

        return builder
    }

    /**
     * Comments / mentions as a conversation: MessagingStyle with the sender as a Person, plus a
     * long-lived conversation shortcut so Android 11+ lists it under "Conversations" (and the
     * user can mark it as priority). The shortcut is kept off the launcher's long-press menu.
     */
    private fun applyConversationStyle(
        builder: NotificationCompat.Builder,
        data: NotificationData,
        actor: Actor,
        avatar: Bitmap?
    ) {
        val sender = Person.Builder()
            .setName(actor.name.ifBlank { actor.username })
            .setKey(actor.id)
            .apply { avatar?.let { setIcon(IconCompat.createWithBitmap(it)) } }
            .build()
        val self = Person.Builder().setName(context.getString(R.string.notification_you)).build()
        val conversationTitle = data.target?.title ?: data.title

        builder.setStyle(
            NotificationCompat.MessagingStyle(self)
                .setConversationTitle(conversationTitle)
                .setGroupConversation(true)
                .addMessage(data.body, System.currentTimeMillis(), sender)
        )

        val url = data.url ?: return
        val shortcutId = AppShortcuts.CONVERSATION_PREFIX + (data.groupKey ?: data.target?.id ?: url.hashCode().toString())
        val shortcut = ShortcutInfoCompat.Builder(context, shortcutId)
            .setShortLabel(conversationTitle.ifBlank { sender.name.toString() })
            .setLongLived(true)
            .setPerson(sender)
            .setIcon(avatar?.let(IconCompat::createWithBitmap) ?: IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            .setIntent(Intent(Intent.ACTION_VIEW, url.toUri(), context, MainActivity::class.java))
            // After the app's own launcher shortcuts (rank 0–3)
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
    fun createContentIntent(
        url: String,
        notificationType: String,
        requestCode: Int
    ): PendingIntent {

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("url", url)
            putExtra("notification_type", notificationType)
        }

        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    // ------------------------------------
    // View / Navigate action
    // ------------------------------------
    private fun addNavigationAction(
        builder: NotificationCompat.Builder,
        action: NotificationAction,
        data: NotificationData,
        notificationId: Int,
        index: Int
    ) {
        val url = data.url ?: return

        val viewIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("url", url)
            putExtra("action", action.id)
        }

        val viewPendingIntent = PendingIntent.getActivity(
            context,
            // Distinct from the content intent (notificationId) and the other actions
            31 * notificationId + index + 1,
            viewIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        builder.addAction(
            R.drawable.ic_notification,
            action.label,
            viewPendingIntent
        )
    }

    private companion object {
        // Platform action types (PushNotifications::Payload::BasePayload#build_action)
        val NAVIGATION_ACTION_TYPES = setOf("navigation", "navigate", "view")

        val CONVERSATION_CATEGORIES = setOf(
            NotificationCategory.COMMENT,
            NotificationCategory.MENTION,
            NotificationCategory.COMMENT_THREAD
        )

        const val AVATAR_SIZE_PX = 192
        const val CONVERSATION_SHORTCUT_RANK = 100
    }
}