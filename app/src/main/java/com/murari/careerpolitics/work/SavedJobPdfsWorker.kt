package com.murari.careerpolitics.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.murari.careerpolitics.ui.pdf.PdfFiles
import com.murari.careerpolitics.util.OfflineArticles
import com.murari.careerpolitics.util.UserSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Keeps the official PDFs of the signed-in user's saved jobs on the phone for the PDF viewer, also while the app is
 * closed: twice a day on Wi-Fi (unmetered), not on low battery or storage. The saved copies of pages still need the
 * app open (they're saved by a WebView, OfflineArticles).
 */
class SavedJobPdfsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (UserSession.userId(applicationContext) == null) return@withContext Result.success()
        val urls = OfflineArticles.savedJobPdfUrls() ?: return@withContext Result.retry()
        for (url in urls) {
            if (isStopped) return@withContext Result.retry()
            PdfFiles.fetch(applicationContext, url) // the cached copy if there is one
        }
        Result.success()
    }

    companion object {
        private const val PERIODIC = "saved_job_pdfs"
        private const val NOW = "saved_job_pdfs_now"
        private const val EVERY_HOURS = 12L

        private val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.UNMETERED)
            .setRequiresBatteryNotLow(true)
            .setRequiresStorageNotLow(true)
            .build()

        /** Signed in (app start, sign-in): twice a day from now on, and once as soon as there's Wi-Fi. */
        fun schedule(context: Context) {
            val manager = WorkManager.getInstance(context)
            manager.enqueueUniquePeriodicWork(
                PERIODIC,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<SavedJobPdfsWorker>(EVERY_HOURS, TimeUnit.HOURS).setConstraints(constraints).build()
            )
            manager.enqueueUniqueWork(
                NOW,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<SavedJobPdfsWorker>().setConstraints(constraints).build()
            )
        }

        /** Signed out: the next person's saved jobs aren't fetched with the previous one's schedule. */
        fun cancel(context: Context) {
            WorkManager.getInstance(context).apply {
                cancelUniqueWork(PERIODIC)
                cancelUniqueWork(NOW)
            }
        }
    }
}
