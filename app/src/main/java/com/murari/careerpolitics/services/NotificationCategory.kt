package com.murari.careerpolitics.services

/**
 * Enum class representing different categories of notifications.
 * Each category has a machine-readable key and a human-readable display name.
 */
enum class NotificationCategory(val channelId: String, val channelName: String) {
    COMMENT("comment_replies", "Comment Replies"),
    MENTION("mentions", "Mentions"),
    REACTION("reactions", "Reactions"),
    FOLLOWER("followers", "Followers"),
    ACHIEVEMENT("achievements", "Achievements"),
    MILESTONE("milestones", "Milestones"),
    COMMENT_THREAD("comment_threads", "Comment Threads"),
    MODERATION("moderation","Moderation"),
    DEFAULT("default", "Default");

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
                else -> DEFAULT
            }
        }
    }
}