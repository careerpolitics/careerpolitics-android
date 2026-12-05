package com.murari.careerpolitics.util

import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import com.google.android.play.core.ktx.clientVersionStalenessDays
import com.google.android.play.core.ktx.installStatus
import com.google.android.play.core.ktx.isFlexibleUpdateAllowed
import com.google.android.play.core.ktx.isImmediateUpdateAllowed
import com.google.android.play.core.ktx.requestAppUpdateInfo
import com.google.android.play.core.ktx.updatePriority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Google Play in-app updates. `release.yml` gives each release an update priority (`inAppUpdatePriority`):
 * 4–5 = an update that must be installed now (immediate, full screen); 2–3, or a version a week old, = offered while
 * the app keeps working (flexible), at most once a day; when it's downloaded, [onDownloaded] offers the restart.
 *
 * Create in the activity's constructor (it registers an activity result).
 */
class PlayUpdates(
    private val activity: ComponentActivity,
    private val scope: CoroutineScope,
    private val onDownloaded: () -> Unit
) {

    private val manager by lazy {AppUpdateManagerFactory.create(activity)}

    // Declined or failed: offered again on a later day (flexible) or the next start (immediate)
    private val launcher = activity.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {}

    private val listener = InstallStateUpdatedListener { state ->
        if (state.installStatus == InstallStatus.DOWNLOADED) onDownloaded()
    }

    fun onStart() {
        manager.registerListener(listener)
    }

    fun onStop() {
        manager.unregisterListener(listener)
    }

    /** Checks for an update. [canInterrupt]: not in the middle of a mock test or an editor. */
    fun check(canInterrupt: Boolean) {
        scope.launch {
            val info = try {
                manager.requestAppUpdateInfo()
            } catch (e: Exception) {
                // No Play Store (emulator, sideloaded build): nothing to offer
                Logger.w(LOG_TAG, "No update info", e)
                return@launch
            }
            when {
                info.installStatus == InstallStatus.DOWNLOADED -> onDownloaded()
                // An immediate update was interrupted (app closed): it continues
                info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS &&
                    info.isImmediateUpdateAllowed -> start(info, AppUpdateType.IMMEDIATE)
                info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE && canInterrupt -> {
                    val type = updateTypeFor(
                        priority = info.updatePriority,
                        stalenessDays = info.clientVersionStalenessDays,
                        flexibleAllowed = info.isFlexibleUpdateAllowed,
                        immediateAllowed = info.isImmediateUpdateAllowed,
                        lastOfferedAt = AppPreferences.updateOfferedAt(activity),
                        now = System.currentTimeMillis()
                    ) ?: return@launch
                    if (type == AppUpdateType.FLEXIBLE) AppPreferences.setUpdateOfferedAt(activity, System.currentTimeMillis())
                    start(info, type)
                }
            }
        }
    }

    /** Installs the downloaded update (the app restarts). */
    fun completeUpdate() {
        manager.completeUpdate()
    }

    private fun start(info: AppUpdateInfo, type: Int) {
        try {
            manager.startUpdateFlowForResult(info, launcher, AppUpdateOptions.newBuilder(type).build())
        } catch (e: Exception) {
            Logger.w(LOG_TAG, "Couldn't start the update", e)
        }
    }

    companion object {
        private const val LOG_TAG = "PlayUpdates"
        const val IMMEDIATE_PRIORITY = 4
        const val FLEXIBLE_PRIORITY = 2
        const val STALE_AFTER_DAYS = 7
        const val FLEXIBLE_EVERY_MS = 24 * 60 * 60 * 1000L

        /** Which update to offer ([AppUpdateType]), or null for none. */
        fun updateTypeFor(
            priority: Int,
            stalenessDays: Int?,
            flexibleAllowed: Boolean,
            immediateAllowed: Boolean,
            lastOfferedAt: Long,
            now: Long
        ): Int? = when {
            priority >= IMMEDIATE_PRIORITY && immediateAllowed -> AppUpdateType.IMMEDIATE
            (priority >= FLEXIBLE_PRIORITY || (stalenessDays ?: 0) >= STALE_AFTER_DAYS) && flexibleAllowed &&
                now - lastOfferedAt >= FLEXIBLE_EVERY_MS -> AppUpdateType.FLEXIBLE
            else -> null
        }
    }
}
