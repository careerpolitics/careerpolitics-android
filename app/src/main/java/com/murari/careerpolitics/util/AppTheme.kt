package com.murari.careerpolitics.util

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate

/**
 * Light / dark for the whole app, following the site's own theme setting (Settings → Customization:
 * light, system or dark), so the native parts (bars, menu, splash, Settings, Search, the offline
 * page) match the page. Signed out there's no setting: follow the phone, as the site does.
 *
 * Applied as the app-wide night mode, so it's in place before the first page loads. The app keeps
 * the **setting**, never the site's resolved "dark"/"light": inside the app the site resolves
 * "system" from the app's own mode, so forcing the result would lock a "system" user into it.
 */
object AppTheme {

    enum class Preference(val nightMode: Int, val uiNightMode: Int) {
        LIGHT(AppCompatDelegate.MODE_NIGHT_NO, UiModeManager.MODE_NIGHT_NO),
        DARK(AppCompatDelegate.MODE_NIGHT_YES, UiModeManager.MODE_NIGHT_YES),
        SYSTEM(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, UiModeManager.MODE_NIGHT_AUTO)
    }

    /** At app start, before any screen: the last known setting. */
    fun applySaved(context: Context) = apply(context, AppPreferences.themePreference(context))

    /**
     * The site reported the user's setting (or the user signed out: [Preference.SYSTEM]).
     * Open screens are recreated only when it actually changed. Main thread.
     */
    fun update(context: Context, preference: Preference) {
        if (AppPreferences.themePreference(context) == preference) return
        AppPreferences.setThemePreference(context, preference)
        apply(context, preference)
    }

    /** Whether the app is (or is about to be) dark, for things drawn outside its screens (Custom Tabs). */
    fun isDark(context: Context): Boolean = when (AppPreferences.themePreference(context)) {
        Preference.DARK -> true
        Preference.LIGHT -> false
        Preference.SYSTEM -> isNight(context.applicationContext.resources.configuration)
    }

    fun isNight(configuration: Configuration): Boolean =
        configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    /** The site's colour-mode message: `light`, `dark` or `system`. */
    internal fun fromSitePreference(value: String?): Preference? = when (value?.lowercase()) {
        "light" -> Preference.LIGHT
        "dark" -> Preference.DARK
        "system" -> Preference.SYSTEM
        else -> null
    }

    /** The theme class in the site's user data (`config_body_class`, e.g. "dark-theme ten-x-hacker-theme …"). */
    internal fun fromBodyClass(bodyClass: String?): Preference? {
        val classes = bodyClass?.split(' ')?.toSet() ?: return null
        return when {
            "system-theme" in classes -> Preference.SYSTEM
            "dark-theme" in classes -> Preference.DARK
            "light-theme" in classes -> Preference.LIGHT
            else -> null
        }
    }

    private fun apply(context: Context, preference: Preference) {
        AppCompatDelegate.setDefaultNightMode(preference.nightMode)
        // Android 12+: also for the system-drawn splash screen at the next cold start
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(preference.uiNightMode)
        }
    }
}
