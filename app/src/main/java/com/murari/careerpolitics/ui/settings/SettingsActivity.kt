package com.murari.careerpolitics.ui.settings

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.format.Formatter
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.murari.careerpolitics.BuildConfig
import com.murari.careerpolitics.R
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.ui.OpenUrlResult
import com.murari.careerpolitics.ui.theme.CareerPoliticsTheme
import com.murari.careerpolitics.util.AppPreferences
import com.murari.careerpolitics.util.OfflineArticles
import com.murari.careerpolitics.util.UserSession

/**
 * App settings. Site pages it links to (account settings, sign out, policies) are returned to
 * MainActivity and opened in the WebView.
 */
class SettingsActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            CareerPoliticsTheme {
                SettingsScreen(
                    initialTextZoom = AppPreferences.textZoom(this),
                    onTextZoomChange = { AppPreferences.setTextZoom(this, it) },
                    isSignedIn = UserSession.userId(this) != null,
                    versionLabel = getString(R.string.settings_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                    onOpenNotificationSettings = ::openNotificationSettings,
                    onClearCache = ::clearCache,
                    initialOfflineReading = AppPreferences.offlineReading(this),
                    onOfflineReadingChange = { AppPreferences.setOfflineReading(this, it) },
                    initialSavedArticlesSummary = savedArticlesSummary(),
                    onClearSavedArticles = ::clearSavedArticles,
                    onOpenSitePage = { path -> OpenUrlResult.finishWith(this, AppConfig.url(path)) },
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
        Toast.makeText(this, R.string.settings_cache_cleared, Toast.LENGTH_SHORT).show()
    }

    private fun savedArticlesSummary(): String {
        val count = OfflineArticles.savedCount(this)
        return resources.getQuantityString(
            R.plurals.settings_offline_saved_summary,
            count,
            count,
            Formatter.formatShortFileSize(this, OfflineArticles.usageBytes(this))
        )
    }

    private fun clearSavedArticles(): String {
        OfflineArticles.clear(this)
        Toast.makeText(this, R.string.settings_offline_cleared, Toast.LENGTH_SHORT).show()
        return savedArticlesSummary()
    }

    companion object {
        fun newIntent(context: Context) = Intent(context, SettingsActivity::class.java)
    }
}