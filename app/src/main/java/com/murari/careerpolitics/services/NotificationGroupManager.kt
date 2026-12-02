package com.murari.careerpolitics.services

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.murari.careerpolitics.R
import com.murari.careerpolitics.config.AppConfig

/**
 * Posts push notifications: one notification per conversation (comments and mentions on the same
 * post), per reacted post, per follower…, each updated in place rather than piling up, and one summary
 * that bundles them when there are several.
 */
class NotificationGroupManager(
    private val context: Context,
    private val builderFactory: NotificationBuilderFactory
) {

    fun showNotification(data: NotificationData) {
        val id = notificationIdFor(data)
        val previous = activeNotifications(context).firstOrNull { it.id == id }?.notification
        val builder = builderFactory.createBuilder(data, id, previous)
        manager(context).notify(id, builder.build())
        updateSummary(context, posted = id)
    }

    companion object {
        /** All push notifications are in this group, so Android bundles them under one summary. */
        const val GROUP_KEY = "careerpolitics_push"
        private const val SUMMARY_ID = 0x0C95_0001

        /**
         * One id per thing the notification is about, so a new one updates it: the platform's group key
         * (the post for comments and mentions, the reacted post), otherwise the type and target.
         */
        internal fun notificationIdFor(data: NotificationData): Int {
            val key = data.groupKey ?: listOf(data.notificationType, data.target?.type, data.target?.id ?: data.url).joinToString(":")
            return key.hashCode().let { if (it == SUMMARY_ID) it + 1 else it }
        }

        /** The tapped / acted-on notification [id] is gone (its summary too, if it was the last but one). */
        fun cancel(context: Context, id: Int) {
            manager(context).cancel(id)
            updateSummary(context, removed = id)
        }

        /** The notifications page was opened: everything there is read, clear the push notifications. */
        fun cancelAll(context: Context) {
            activeNotifications(context).filter { it.notification.group == GROUP_KEY }.forEach { manager(context).cancel(it.id) }
        }

        /** Shows the bundle's summary when 2+ notifications are showing, removes it otherwise. */
        fun updateSummary(context: Context, posted: Int? = null, removed: Int? = null) {
            val children = activeNotifications(context)
                .filter { it.notification.group == GROUP_KEY && it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }
                .filter { it.id != removed }
            val ids = children.map { it.id }.toMutableSet().apply { posted?.let(::add) }
            if (ids.size < 2) {
                manager(context).cancel(SUMMARY_ID)
                return
            }

            val count = ids.size
            val text = context.resources.getQuantityString(R.plurals.notification_summary, count, count)
            val style = NotificationCompat.InboxStyle().setSummaryText(text)
            children.mapNotNull { it.notification.extras.getCharSequence(NotificationCompat.EXTRA_TITLE) }.take(5).forEach(style::addLine)

            val summary = NotificationCompat.Builder(context, NotificationCategory.DEFAULT.channelId)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.app_name))
                .setContentText(text)
                .setStyle(style)
                .setGroup(GROUP_KEY)
                .setGroupSummary(true)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
                .setSilent(true)
                .setAutoCancel(true)
                // Tapping the collapsed bundle opens the notifications page
                .setContentIntent(
                    NotificationBuilderFactory(context, NotificationChannelManager(context))
                        .createContentIntent(AppConfig.url("notifications"), "summary", SUMMARY_ID)
                )
                .build()
            manager(context).notify(SUMMARY_ID, summary)
        }

        private fun activeNotifications(context: Context): List<StatusBarNotification> =
            runCatching { manager(context).activeNotifications.toList() }.getOrDefault(emptyList())

        private fun manager(context: Context) =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }
}
