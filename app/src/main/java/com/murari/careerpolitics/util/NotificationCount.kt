package com.murari.careerpolitics.util

import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.util.network.ApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The signed-in user's unread notifications (`GET /notifications/counts`: the count as plain text), for the top
 * bar's badge between page loads: when the app comes back to the front and when a push arrives. Pages keep sending
 * their own count too (`update_notification_count`).
 */
object NotificationCount {

    private const val PATH = "notifications/counts"
    private const val LOG_TAG = "NotificationCount"

    /** The count, or null when it couldn't be read (offline, say): the badge then stays as it is. */
    suspend fun fetch(): Int? = withContext(Dispatchers.IO) {
        try {
            val response = ApiClient.get(AppConfig.url(PATH))
            if (response.isSuccess) parse(response.body) else null
        } catch (e: Exception) {
            Logger.w(LOG_TAG, "Couldn't read the unread count", e)
            null
        }
    }

    fun parse(body: String): Int? = body.trim().toIntOrNull()?.takeIf { it >= 0 }
}
