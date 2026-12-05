package com.murari.careerpolitics.util

import android.content.Context
import androidx.core.content.edit

/** App-only settings (not the site's account settings). */
object AppPreferences {

    private const val PREFS = "app_prefs"
    private const val KEY_TEXT_ZOOM = "text_zoom"
    private const val KEY_RECENT_SEARCHES = "recent_searches"
    private const val KEY_BRAND_COLORS_LIGHT = "brand_colors_light"
    private const val KEY_BRAND_COLORS_DARK = "brand_colors_dark"
    private const val KEY_THEME = "theme"
    private const val KEY_USAGE_STATISTICS = "usage_statistics"
    private const val KEY_NOTIFICATION_ASKED_AT = "notification_asked_at"
    private const val KEY_SHORTCUTS_VERSION = "shortcuts_version"
    private const val KEY_UPDATE_OFFERED_AT = "update_offered_at"
    private const val KEY_FINISHED_MOCK_TESTS = "finished_mock_tests"
    private const val KEY_REVIEW_ASKED_AT = "review_asked_at"
    private const val KEY_NATIVE_LISTS = "native_lists"
    private const val MAX_RECENT_SEARCHES = 8

    /** Page text size choices in percent; 100 = the site's default. */
    val TEXT_ZOOM_OPTIONS = listOf(85, 100, 115, 130)

    fun textZoom(context: Context): Int =
        prefs(context).getInt(KEY_TEXT_ZOOM, 100).takeIf { it in TEXT_ZOOM_OPTIONS } ?: 100

    fun setTextZoom(context: Context, percent: Int) {
        prefs(context).edit { putInt(KEY_TEXT_ZOOM, percent) }
    }

    /** Usage statistics (Analytics): on unless switched off in Settings. */
    fun usageStatistics(context: Context): Boolean = prefs(context).getBoolean(KEY_USAGE_STATISTICS, true)

    fun setUsageStatistics(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_USAGE_STATISTICS, enabled) }
    }

    /** The Jobs and Mock tests tabs as native lists (NativeLists); off: the site's lists. On unless switched off. */
    fun nativeLists(context: Context): Boolean = prefs(context).getBoolean(KEY_NATIVE_LISTS, true)

    fun setNativeLists(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_NATIVE_LISTS, enabled) }
    }

    /** When the app last asked for the notification permission (0 = never). */
    fun notificationAskedAt(context: Context): Long = prefs(context).getLong(KEY_NOTIFICATION_ASKED_AT, 0L)

    fun setNotificationAskedAt(context: Context, time: Long) {
        prefs(context).edit { putLong(KEY_NOTIFICATION_ASKED_AT, time) }
    }

    /** The app version the launcher shortcuts were last published for. */
    fun shortcutsVersion(context: Context): Int = prefs(context).getInt(KEY_SHORTCUTS_VERSION, 0)

    fun setShortcutsVersion(context: Context, version: Int) {
        prefs(context).edit { putInt(KEY_SHORTCUTS_VERSION, version) }
    }

    /** When a flexible app update was last offered (0 = never; PlayUpdates). */
    fun updateOfferedAt(context: Context): Long = prefs(context).getLong(KEY_UPDATE_OFFERED_AT, 0L)

    fun setUpdateOfferedAt(context: Context, time: Long) {
        prefs(context).edit { putLong(KEY_UPDATE_OFFERED_AT, time) }
    }

    /** Mock tests finished on this phone, and when Play's review card was last asked for (PlayReview). */
    fun finishedMockTests(context: Context): Int = prefs(context).getInt(KEY_FINISHED_MOCK_TESTS, 0)

    fun setFinishedMockTests(context: Context, count: Int) {
        prefs(context).edit { putInt(KEY_FINISHED_MOCK_TESTS, count) }
    }

    fun reviewAskedAt(context: Context): Long = prefs(context).getLong(KEY_REVIEW_ASKED_AT, 0L)

    fun setReviewAskedAt(context: Context, time: Long) {
        prefs(context).edit { putLong(KEY_REVIEW_ASKED_AT, time) }
    }

    /** Most recent first. */
    fun recentSearches(context: Context): List<String> =
        prefs(context).getString(KEY_RECENT_SEARCHES, null)
            ?.split('\n')
            ?.filter { it.isNotBlank() }
            .orEmpty()

    fun addRecentSearch(context: Context, query: String) {
        val trimmed = query.trim().replace('\n', ' ')
        if (trimmed.isEmpty()) return
        val updated = (listOf(trimmed) + recentSearches(context).filterNot { it.equals(trimmed, ignoreCase = true) })
            .take(MAX_RECENT_SEARCHES)
        prefs(context).edit { putString(KEY_RECENT_SEARCHES, updated.joinToString("\n")) }
    }

    fun clearRecentSearches(context: Context) {
        prefs(context).edit { remove(KEY_RECENT_SEARCHES) }
    }

    /**
     * The site's branded button colours (admin → Customization → brand colour), as last read from a
     * page in the site's light or [dark] theme: `background|text`, or `null` if never read.
     */
    fun siteBrandColors(context: Context, dark: Boolean): String? =
        prefs(context).getString(if (dark) KEY_BRAND_COLORS_DARK else KEY_BRAND_COLORS_LIGHT, null)

    fun setSiteBrandColors(context: Context, dark: Boolean, colors: String) {
        prefs(context).edit { putString(if (dark) KEY_BRAND_COLORS_DARK else KEY_BRAND_COLORS_LIGHT, colors) }
    }

    /** The site's theme setting as last reported (see [AppTheme]); system until known. */
    fun themePreference(context: Context): AppTheme.Preference =
        prefs(context).getString(KEY_THEME, null)
            ?.let { name -> AppTheme.Preference.entries.firstOrNull { it.name == name } }
            ?: AppTheme.Preference.SYSTEM

    fun setThemePreference(context: Context, preference: AppTheme.Preference) {
        prefs(context).edit { putString(KEY_THEME, preference.name) }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
