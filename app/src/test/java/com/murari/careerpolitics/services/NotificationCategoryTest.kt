package com.murari.careerpolitics.services

import org.junit.Assert.*
import org.junit.Test

class NotificationCategoryTest {

    @Test
    fun `fromString maps comment variants`() {
        assertEquals(NotificationCategory.COMMENT, NotificationCategory.fromString("comment"))
        assertEquals(NotificationCategory.COMMENT, NotificationCategory.fromString("comment_replies"))
    }

    @Test
    fun `fromString maps mention variants`() {
        assertEquals(NotificationCategory.MENTION, NotificationCategory.fromString("mention"))
        assertEquals(NotificationCategory.MENTION, NotificationCategory.fromString("mentions"))
    }

    @Test
    fun `fromString is case insensitive`() {
        assertEquals(NotificationCategory.REACTION, NotificationCategory.fromString("REACTION"))
        assertEquals(NotificationCategory.REACTION, NotificationCategory.fromString("Reactions"))
    }

    @Test
    fun `fromString maps every platform channel name to its own channel`() {
        // Platform PushNotifications::NotificationTypes CHANNEL_* values
        assertEquals(NotificationCategory.COMMENT, NotificationCategory.fromString("comment_replies"))
        assertEquals(NotificationCategory.COMMENT_THREAD, NotificationCategory.fromString("comment_threads"))
        assertEquals(NotificationCategory.MENTION, NotificationCategory.fromString("mentions"))
        assertEquals(NotificationCategory.REACTION, NotificationCategory.fromString("reactions"))
        assertEquals(NotificationCategory.FOLLOWER, NotificationCategory.fromString("followers"))
        assertEquals(NotificationCategory.ACHIEVEMENT, NotificationCategory.fromString("badges"))
        assertEquals(NotificationCategory.MILESTONE, NotificationCategory.fromString("milestones"))
        assertEquals(NotificationCategory.MODERATION, NotificationCategory.fromString("moderation"))
        assertEquals(NotificationCategory.DEFAULT, NotificationCategory.fromString("general"))
    }

    @Test
    fun `fromString maps platform notification types`() {
        assertEquals(NotificationCategory.COMMENT, NotificationCategory.fromString("comment_reply"))
        assertEquals(NotificationCategory.COMMENT_THREAD, NotificationCategory.fromString("comment_article"))
        assertEquals(NotificationCategory.REACTION, NotificationCategory.fromString("reaction_multiple"))
        assertEquals(NotificationCategory.FOLLOWER, NotificationCategory.fromString("new_follower"))
        assertEquals(NotificationCategory.ACHIEVEMENT, NotificationCategory.fromString("badge_earned"))
        assertEquals(NotificationCategory.MILESTONE, NotificationCategory.fromString("milestone_reached"))
    }

    @Test
    fun `fromString returns DEFAULT for unknown`() {
        assertEquals(NotificationCategory.DEFAULT, NotificationCategory.fromString("unknown"))
    }

    @Test
    fun `fromString returns DEFAULT for null`() {
        assertEquals(NotificationCategory.DEFAULT, NotificationCategory.fromString(null))
    }

    @Test
    fun `all categories have non-empty channel ids`() {
        NotificationCategory.entries.forEach { category ->
            assertTrue("${category.name} has empty channelId", category.channelId.isNotEmpty())
            assertTrue("${category.name} has no channel name", category.nameRes != 0 && category.descriptionRes != 0)
        }
    }

    @Test
    fun `new push types have their own channels`() {
        assertEquals(NotificationCategory.JOBS, NotificationCategory.fromString("job_digest"))
        assertEquals(NotificationCategory.JOBS, NotificationCategory.fromString("job_deadline"))
        assertEquals(NotificationCategory.MOCK_TESTS, NotificationCategory.fromString("mock_tests"))
        assertEquals(NotificationCategory.MOCK_TESTS, NotificationCategory.fromString("mock_exam_finish"))
        assertEquals(NotificationCategory.NEW_POSTS, NotificationCategory.fromString("new_posts"))
        assertEquals(NotificationCategory.DIGEST, NotificationCategory.fromString("weekly_digest"))
    }
}
