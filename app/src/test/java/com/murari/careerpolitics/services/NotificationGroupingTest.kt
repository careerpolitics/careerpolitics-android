package com.murari.careerpolitics.services

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationGroupingTest {

    private fun data(vararg pairs: Pair<String, String>) =
        NotificationData.fromDataPayload(mapOf("title" to "t", "body" to "b") + pairs)!!

    @Test
    fun `comments on the same post share one notification`() {
        val first = data("notification_type" to "comment_reply", "group_key" to "article_7", "target" to """{"id":"1","type":"Comment"}""")
        val second = data("notification_type" to "comment_thread", "group_key" to "article_7", "target" to """{"id":"2","type":"Comment"}""")
        val otherPost = data("notification_type" to "comment_reply", "group_key" to "article_8", "target" to """{"id":"3","type":"Comment"}""")

        assertEquals(NotificationGroupManager.notificationIdFor(first), NotificationGroupManager.notificationIdFor(second))
        assertNotEquals(NotificationGroupManager.notificationIdFor(first), NotificationGroupManager.notificationIdFor(otherPost))
    }

    @Test
    fun `without a group key, the type and target decide`() {
        val badge = data("notification_type" to "badge_earned", "target" to """{"id":"5","type":"Badge"}""")
        val sameBadge = data("notification_type" to "badge_earned", "target" to """{"id":"5","type":"Badge"}""")
        val otherBadge = data("notification_type" to "badge_earned", "target" to """{"id":"6","type":"Badge"}""")

        assertEquals(NotificationGroupManager.notificationIdFor(badge), NotificationGroupManager.notificationIdFor(sameBadge))
        assertNotEquals(NotificationGroupManager.notificationIdFor(badge), NotificationGroupManager.notificationIdFor(otherBadge))
    }

    @Test
    fun `reaction updates are silent only when the platform says so`() {
        assertTrue(data("notification_type" to "reaction_multiple", "silent" to "true").silent)
        assertFalse(data("notification_type" to "reaction_single").silent)
    }
}
