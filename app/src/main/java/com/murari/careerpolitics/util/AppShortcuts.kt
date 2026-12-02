package com.murari.careerpolitics.util

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.net.toUri
import com.murari.careerpolitics.R
import com.murari.careerpolitics.activities.MainActivity
import com.murari.careerpolitics.config.AppConfig

/**
 * Launcher shortcuts (long-press the app icon). Published as dynamic shortcuts so they work for
 * both the release and `.debug` application ids, and with pushDynamicShortcut so they don't wipe
 * the conversation shortcuts that rich notifications add.
 */
object AppShortcuts {

    /** Opens the native search screen (handled by MainActivity). */
    const val ACTION_SEARCH = "com.murari.careerpolitics.action.SEARCH"

    /** Id prefix of the per-conversation shortcuts rich notifications publish. */
    const val CONVERSATION_PREFIX = "conversation_"

    private const val LOG_TAG = "AppShortcuts"

    /**
     * Sign-out: remove the conversation shortcuts (article titles, commenters' avatars) so the
     * next user of the phone doesn't see the previous user's conversations.
     */
    fun removeConversations(context: Context) {
        try {
            val ids = ShortcutManagerCompat.getDynamicShortcuts(context)
                .map { it.id }
                .filter { it.startsWith(CONVERSATION_PREFIX) }
            // Also removes the cached long-lived copies the system keeps for conversations
            if (ids.isNotEmpty()) ShortcutManagerCompat.removeLongLivedShortcuts(context, ids)
        } catch (e: Exception) {
            Logger.w(LOG_TAG, "Couldn't remove conversation shortcuts", e)
        }
    }

    fun publish(context: Context) {
        val shortcuts = listOf(
            siteShortcut(context, "write", R.string.shortcut_write, R.drawable.ic_shortcut_write, AppConfig.url("new"), rank = 0),
            shortcut(
                context, "search", R.string.shortcut_search, R.drawable.ic_shortcut_search, rank = 1,
                intent = Intent(ACTION_SEARCH).setClass(context, MainActivity::class.java)
            ),
            // Launchers usually show the first four. Jobs and Mock tests: the same pages as the tabs (the site's
            // navigation links)
            siteShortcut(context, "jobs", R.string.shortcut_jobs, R.drawable.ic_shortcut_jobs,
                NavigationLinks.urlFor(NavigationLinks.cached(context), "Jobs", "jobs"), rank = 2),
            siteShortcut(context, "mock_exams", R.string.shortcut_mock_exams, R.drawable.ic_shortcut_mock_exams,
                NavigationLinks.urlFor(NavigationLinks.cached(context), "Mock Exams", "mock_exams"), rank = 3),
            siteShortcut(context, "notifications", R.string.shortcut_notifications, R.drawable.ic_shortcut_notifications, AppConfig.url("notifications"), rank = 4),
            siteShortcut(context, "reading_list", R.string.shortcut_reading_list, R.drawable.ic_shortcut_reading_list, AppConfig.url("readinglist"), rank = 5)
        )
        try {
            shortcuts.forEach { ShortcutManagerCompat.pushDynamicShortcut(context, it) }
        } catch (e: Exception) {
            // Launchers may rate-limit or refuse shortcut updates; the app works without them
            Logger.w(LOG_TAG, "Couldn't publish shortcuts", e)
        }
    }

    // ACTION_VIEW with one of our URLs → MainActivity's app-link handling opens it
    private fun siteShortcut(context: Context, id: String, label: Int, icon: Int, url: String, rank: Int) =
        shortcut(
            context, id, label, icon, rank,
            intent = Intent(Intent.ACTION_VIEW, url.toUri(), context, MainActivity::class.java)
        )

    private fun shortcut(context: Context, id: String, label: Int, icon: Int, rank: Int, intent: Intent) =
        ShortcutInfoCompat.Builder(context, id)
            .setShortLabel(context.getString(label))
            .setIcon(IconCompat.createWithResource(context, icon))
            .setIntent(intent)
            .setRank(rank)
            .build()
}
