package com.murari.careerpolitics.util

import com.murari.careerpolitics.util.AppTheme.Preference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppThemeTest {

    @Test
    fun `reads the setting from the site's body class`() {
        assertEquals(Preference.DARK, AppTheme.fromBodyClass("dark-theme sans-serif-article-body mod-status-false ten-x-hacker-theme"))
        assertEquals(Preference.LIGHT, AppTheme.fromBodyClass("light-theme default-header"))
        // A "system" user whose page currently resolved to dark still has the system setting
        assertEquals(Preference.SYSTEM, AppTheme.fromBodyClass("system-theme default-header dark-theme"))
    }

    @Test
    fun `no theme class, no setting`() {
        assertNull(AppTheme.fromBodyClass("sans-serif-article-body default-header"))
        assertNull(AppTheme.fromBodyClass(null))
        // Only whole class names count
        assertNull(AppTheme.fromBodyClass("not-dark-theme"))
    }

    @Test
    fun `reads the setting from the colour-mode message`() {
        assertEquals(Preference.SYSTEM, AppTheme.fromSitePreference("system"))
        assertEquals(Preference.DARK, AppTheme.fromSitePreference("dark"))
        assertEquals(Preference.LIGHT, AppTheme.fromSitePreference("LIGHT"))
        // Older site versions send only the resolved mode: no setting
        assertNull(AppTheme.fromSitePreference(null))
        assertNull(AppTheme.fromSitePreference("sepia"))
    }
}
