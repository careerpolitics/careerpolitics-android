package com.murari.careerpolitics.services

import android.app.NotificationChannel
import android.app.NotificationChannelGroup
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationManagerCompat

class NotificationChannelManager(private val context: Context) {

    private val notificationManager: NotificationManager by lazy {
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    /**
     * Creates (or renames, in the current language) the channel groups and channels. Called at app
     * start, so they're listed in the system settings before the first push arrives. Safe to call
     * multiple times; importance and sound stay as the user set them.
     */
    fun createAllChannels() {
        notificationManager.createNotificationChannelGroups(
            NotificationCategory.ChannelGroup.entries.map { NotificationChannelGroup(it.id, context.getString(it.nameRes)) }
        )
        notificationManager.createNotificationChannels(
            NotificationCategory.entries.map { category ->
                NotificationChannel(category.channelId, context.getString(category.nameRes), category.importance).apply {
                    description = context.getString(category.descriptionRes)
                    group = category.group.id
                    enableVibration(true)
                }
            }
        )
    }

    /**
     * Check if notifications are enabled globally
     */
    fun areNotificationsEnabled(): Boolean {
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun getChannelIdForCategory(category: NotificationCategory): String {
        return category.channelId
    }
}
