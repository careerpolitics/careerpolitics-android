
package com.murari.careerpolitics.ui.settings

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.webkit.WebView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.murari.careerpolitics.BuildConfig
import com.murari.careerpolitics.R
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.ui.OpenUrlResult
import com.murari.careerpolitics.ui.theme.CareerPoliticsTheme
import com.murari.careerpolitics.util.Analytics
import com.murari.careerpolitics.util.AppPreferences
import com.murari.careerpolitics.util.OfflineArticles
import com.murari.careerpolitics.util.UserSession

/**
 * App settings. Site pages it links to (account settings, sign out, policies) are returned to
 * MainActivity and opened in the WebView.
 */
class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        setContent {
            CareerPoliticsTheme {
                SettingsScreen(
                    initialTextZoom = AppPreferences.textZoom(this),
                    onTextZoomChange = { AppPreferences.setTextZoom(this, it) },
                    isSignedIn = UserSession.userId(this) != null,
                    versionLabel = getString(
                        R.string.settings_version,
                        BuildConfig.VERSION_NAME,
                        BuildConfig.VERSION_CODE
                    ),
                    onOpenNotificationSettings = ::openNotificationSettings,
                    onClearCache = ::clearCache,
                    onOpenSitePage = { path ->
                        OpenUrlResult.finishWith(this, AppConfig.url(path))
                    },
                    initialUsageStatistics = AppPreferences.usageStatistics(this),
                    onUsageStatisticsChange = { Analytics.setEnabled(this, it) },
                    initialNativeLists = AppPreferences.nativeLists(this),
                    onNativeListsChange = {
                        AppPreferences.setNativeLists(this, it)
                        Analytics.setNativeLists(it)
                    },
                    onBack = ::finish
                )
            }
        }
    }

    // Per-channel toggles (comments, mentions, …) live in the system settings for the app
    private fun openNotificationSettings() {
        startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        )
    }

    // WebView's HTTP cache is shared by all WebViews in the app, so a throwaway one clears it
    private fun clearCache() {
        WebView(this).apply {
            clearCache(true)
            destroy()
        }
        // And the Reading List articles saved for offline (saved again on Wi-Fi)
        OfflineArticles.clear(this)

        Toast.makeText(
            this,
            R.string.settings_cache_cleared,
            Toast.LENGTH_SHORT
        ).show()
    }

    companion object {
        fun newIntent(context: Context) = Intent(context, SettingsActivity::class.java)
    }
}
