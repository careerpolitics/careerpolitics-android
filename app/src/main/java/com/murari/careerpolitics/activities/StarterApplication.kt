package com.murari.careerpolitics.activities

import android.app.Application
import android.os.StrictMode
import com.murari.careerpolitics.BuildConfig

class StarterApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        instance = this
        // No Material You (DynamicColors): the frame keeps the site's fixed black/white brand colours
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