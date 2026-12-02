package com.murari.careerpolitics.util

import android.content.Context
import androidx.core.content.edit

/**
 * Who the web page last reported as signed in (via the bridge's userLogin/userLogout messages).
 * The web sends these on every page load, so callers use the return values to act only on
 * real changes.
 */
object UserSession {

    /** What the menu shows for the signed-in user (from the site's user data). */
    data class Profile(
        val userId: String,
        val username: String,
        val name: String?,
        val avatarUrl: String?,
        val isAdmin: Boolean,
        val isTrusted: Boolean
    )

    private const val PREFS = "user_session"
    private const val KEY_USER_ID = "user_id"
    private const val KEY_USERNAME = "username"
    private const val KEY_NAME = "name"
    private const val KEY_AVATAR_URL = "avatar_url"
    private const val KEY_ADMIN = "admin"
    private const val KEY_TRUSTED = "trusted"

    fun userId(context: Context): String? =
        prefs(context).getString(KEY_USER_ID, null)?.takeIf { it.isNotBlank() }

    /** Username of the signed-in user, or `null` when signed out. */
    fun username(context: Context): String? =
        if (userId(context) == null) null
        else prefs(context).getString(KEY_USERNAME, null)?.takeIf { it.isNotBlank() }

    /** The signed-in user's profile, or `null` when signed out. */
    fun profile(context: Context): Profile? {
        val prefs = prefs(context)
        val userId = userId(context) ?: return null
        return Profile(
            userId = userId,
            username = prefs.getString(KEY_USERNAME, null).orEmpty(),
            name = prefs.getString(KEY_NAME, null)?.takeIf { it.isNotBlank() },
            avatarUrl = prefs.getString(KEY_AVATAR_URL, null)?.takeIf { it.isNotBlank() },
            isAdmin = prefs.getBoolean(KEY_ADMIN, false),
            isTrusted = prefs.getBoolean(KEY_TRUSTED, false)
        )
    }

    /** @return `true` if this is a different user than before (i.e. someone just signed in). */
    fun save(context: Context, profile: Profile): Boolean {
        val changed = userId(context) != profile.userId
        prefs(context).edit {
            putString(KEY_USER_ID, profile.userId)
            putString(KEY_USERNAME, profile.username)
            putString(KEY_NAME, profile.name)
            putString(KEY_AVATAR_URL, profile.avatarUrl)
            putBoolean(KEY_ADMIN, profile.isAdmin)
            putBoolean(KEY_TRUSTED, profile.isTrusted)
        }
        return changed
    }

    /** Clears the session. @return the user id that was signed in, or `null` if nobody was. */
    fun clear(context: Context): String? {
        val previousUserId = userId(context)
        if (previousUserId != null) prefs(context).edit { clear() }
        return previousUserId
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}