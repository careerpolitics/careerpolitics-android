package com.murari.careerpolitics.services

import android.app.NotificationManager
import androidx.annotation.StringRes
import com.murari.careerpolitics.R

/**
 * Kinds of push notifications, one Android notification channel each (users can turn each off in the
 * system settings), sorted into two channel groups. Channel ids match the platform's `channel` names
 * (`PushNotifications::NotificationTypes`). A channel's importance only applies when it's first created.
 */
enum class NotificationCategory(
    val channelId: String,
    @param:StringRes val nameRes: Int,
    @param:StringRes val descriptionRes: Int,
    val importance: Int,
    val group: ChannelGroup
) {
    COMMENT("comment_replies", R.string.channel_comments, R.string.channel_comments_description, NotificationManager.IMPORTANCE_HIGH, ChannelGroup.ACTIVITY),
    MENTION("mentions", R.string.channel_mentions, R.string.channel_mentions_description, NotificationManager.IMPORTANCE_HIGH, ChannelGroup.ACTIVITY),
    COMMENT_THREAD("comment_threads", R.string.channel_threads, R.string.channel_threads_description, NotificationManager.IMPORTANCE_HIGH, ChannelGroup.ACTIVITY),
    REACTION("reactions", R.string.channel_reactions, R.string.channel_reactions_description, NotificationManager.IMPORTANCE_DEFAULT, ChannelGroup.ACTIVITY),
    FOLLOWER("followers", R.string.channel_followers, R.string.channel_followers_description, NotificationManager.IMPORTANCE_DEFAULT, ChannelGroup.ACTIVITY),
    // Platform job_alert (followed tags) and job_update (saved jobs)
    JOBS("jobs", R.string.channel_jobs, R.string.channel_jobs_description, NotificationManager.IMPORTANCE_DEFAULT, ChannelGroup.ACTIVITY),
    // Platform mock_exam_new_set (followed tags) and mock_exam_finish (a test left with time to go)
    MOCK_TESTS("mock_tests", R.string.channel_mock_tests, R.string.channel_mock_tests_description, NotificationManager.IMPORTANCE_DEFAULT, ChannelGroup.ACTIVITY),
    // Platform followed_post (opt-in on the site)
    NEW_POSTS("new_posts", R.string.channel_new_posts, R.string.channel_new_posts_description, NotificationManager.IMPORTANCE_DEFAULT, ChannelGroup.ACTIVITY),
    // Platform weekly_digest: quiet, once a week
    DIGEST("digest", R.string.channel_digest, R.string.channel_digest_description, NotificationManager.IMPORTANCE_LOW, ChannelGroup.ACTIVITY),
    ACHIEVEMENT("achievements", R.string.channel_badges, R.string.channel_badges_description, NotificationManager.IMPORTANCE_DEFAULT, ChannelGroup.ACCOUNT),
    MILESTONE("milestones", R.string.channel_milestones, R.string.channel_milestones_description, NotificationManager.IMPORTANCE_DEFAULT, ChannelGroup.ACCOUNT),
    MODERATION("moderation", R.string.channel_moderation, R.string.channel_moderation_description, NotificationManager.IMPORTANCE_DEFAULT, ChannelGroup.ACCOUNT),
    DEFAULT("default", R.string.channel_general, R.string.channel_general_description, NotificationManager.IMPORTANCE_DEFAULT, ChannelGroup.ACCOUNT);

    enum class ChannelGroup(val id: String, @param:StringRes val nameRes: Int) {
        ACTIVITY("activity", R.string.channel_group_activity),
        ACCOUNT("account", R.string.channel_group_account)
    }

    companion object {
        /**
         * Safely parse a category from a string key: the platform's `channel` names
         * (platform `PushNotifications::NotificationTypes`), its `notification_type` names,
         * or the short category names.
         * Defaults to [DEFAULT] if the key is unknown or null.
         */
        fun fromString(value: String?): NotificationCategory {
            return when (value?.lowercase()) {
                "comment", "comment_replies", "comment_reply" -> COMMENT
                "mention", "mentions" -> MENTION
                "reaction", "reactions", "reaction_single", "reaction_multiple" -> REACTION
                "follower", "followers", "new_follower", "social" -> FOLLOWER
                "achievement", "achievements", "badges", "badge_earned" -> ACHIEVEMENT
                "milestone", "milestones", "milestone_reached" -> MILESTONE
                "comment_thread", "comment_threads", "comment_article" -> COMMENT_THREAD
                "moderation" -> MODERATION
                "jobs", "job_alert", "job_update", "job_digest", "job_deadline" -> JOBS
                "mock_tests", "mock_exam_new_set", "mock_exam_finish" -> MOCK_TESTS
                "new_posts", "followed_post" -> NEW_POSTS
                "digest", "weekly_digest" -> DIGEST
                else -> DEFAULT
            }
        }
    }
}
