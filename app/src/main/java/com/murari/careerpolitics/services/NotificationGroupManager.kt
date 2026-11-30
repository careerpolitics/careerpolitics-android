package com.murari.careerpolitics.services

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import com.murari.careerpolitics.R
import com.murari.careerpolitics.config.AppConfig

class NotificationGroupManager(
    private val context: Context,
    private val builderFactory: NotificationBuilderFactory
) {

    private val notificationManager: NotificationManager by lazy {
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    /**
     * Show notification with automatic grouping
     */
    fun showNotification(data: NotificationData, notificationId: Int) {
        val builder = builderFactory.createBuilder(data, notificationId)

        val groupKey = data.groupKey
        if (groupKey.isNullOrBlank()) {
            notificationManager.notify(notificationId, builder.build())
            return
        }

        builder.setGroup(groupKey)
        builder.setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)

        // Count what's actually showing: the FCM service is short-lived, so in-memory counts
        // reset between messages. +1 for the notification about to be posted.
        val count = activeChildCount(groupKey) + 1

        notificationManager.notify(notificationId, builder.build())

        if (count >= 2) {
            showGroupSummary(groupKey, count, data)
        }
    }

    private fun activeChildCount(groupKey: String): Int =
        notificationManager.activeNotifications.count { statusBarNotification ->
            val notification = statusBarNotification.notification
            notification.group == groupKey &&
                    notification.flags and Notification.FLAG_GROUP_SUMMARY == 0
        }

    /**
     * Create and show group summary notification
     */
    private fun showGroupSummary(
        groupKey: String,
        count: Int,
        data: NotificationData
    ) {
        val channelId = builderFactory.channelManager.getChannelIdForCategory(data.category)

        val summaryTitle = data.target?.title
            ?: when {
                groupKey.startsWith("article_") -> "Article Discussion"
                groupKey.startsWith("thread_") -> "Thread Discussion"
                else -> "CareerPolitics"
            }

        val summaryId = groupKey.hashCode()

        val summaryBuilder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(summaryTitle)
            .setContentText("$count new notifications")
            .setStyle(
                NotificationCompat.InboxStyle()
                    .setBigContentTitle(summaryTitle)
                    .setSummaryText("$count new notifications")
            )
            .setGroup(groupKey)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setAutoCancel(true)
            // Tapping the collapsed group opens the notifications page
            .setContentIntent(
                builderFactory.createContentIntent(
                    AppConfig.url("notifications"),
                    data.notificationType,
                    summaryId
                )
            )

        notificationManager.notify(summaryId, summaryBuilder.build())
    }
}