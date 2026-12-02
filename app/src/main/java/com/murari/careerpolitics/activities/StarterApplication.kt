package com.murari.careerpolitics.activities

import android.app.Application
import android.os.StrictMode
import com.murari.careerpolitics.BuildConfig
import com.murari.careerpolitics.services.NotificationChannelManager
import com.murari.careerpolitics.util.AppTheme

class StarterApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        // Usage statistics, if not switched off in Settings
        com.murari.careerpolitics.util.Analytics.init(this)
        // A sign-out that couldn't unregister the device (offline) tries again
        com.murari.careerpolitics.services.PushNotificationService.retryPendingUnregister(this)
        instance = this
        // No Material You (DynamicColors): the frame keeps the site's fixed black/white brand colours
        // The site's light/dark setting, before the first screen (splash, bars, page background)
        AppTheme.applySaved(this)
        // Notification categories show in the system settings before the first push arrives
        NotificationChannelManager(this).createAllChannels()
        if (BuildConfig.DEBUG) enableStrictMode()
    }

    /** Debug builds only: log disk/network work on the main thread and leaked resources. */
    private fun enableStrictMode() {
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder()
                .detectAll()
                .penaltyLog()
                .build()
        )
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder()
                .detectLeakedClosableObjects()
                .detectLeakedRegistrationObjects()
                .detectActivityLeaks()
                .detectFileUriExposure()
                .detectContentUriWithoutPermission()
                .penaltyLog()
                .build()
        )
    }

    companion object {
        @JvmStatic
        var instance: StarterApplication? = null
            private set
    }
}
