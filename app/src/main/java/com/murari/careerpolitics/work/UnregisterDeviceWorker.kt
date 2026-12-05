package com.murari.careerpolitics.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.murari.careerpolitics.services.PushNotificationService
import com.murari.careerpolitics.util.UserSession
import java.util.concurrent.TimeUnit

/**
 * A sign-out whose push-token removal failed (offline): tried again as soon as there's a network, also with the app
 * closed, so the server stops sending the previous person's pushes to this phone. (They're dropped on the phone
 * meanwhile: MyFirebaseMessagingService only shows pushes for the signed-in user.)
 */
class UnregisterDeviceWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // Someone signed in meanwhile: their registration took the token over
        if (UserSession.userId(applicationContext) != null) {
            PushNotificationService.clearPendingUnregister(applicationContext)
            return Result.success()
        }
        return if (PushNotificationService.unregisterNow(applicationContext)) Result.success() else Result.retry()
    }

    companion object {
        private const val NAME = "unregister_device"

        fun enqueue(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                NAME,
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<UnregisterDeviceWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build()
            )
        }
    }
}
