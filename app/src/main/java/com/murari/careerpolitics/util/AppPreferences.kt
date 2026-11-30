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
    private const val MAX_RECENT_SEARCHES = 8

    /** Page text size choices in percent; 100 = the site's default. */
    val TEXT_ZOOM_OPTIONS = listOf(85, 100, 115, 130)

    fun textZoom(context: Context): Int =
        prefs(context).getInt(KEY_TEXT_ZOOM, 100).takeIf { it in TEXT_ZOOM_OPTIONS } ?: 100

    fun setTextZoom(context: Context, percent: Int) {
        prefs(context).edit { putInt(KEY_TEXT_ZOOM, percent) }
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

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}