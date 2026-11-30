package com.murari.careerpolitics.util

import android.app.DownloadManager
import android.content.Context
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.widget.Toast
import androidx.core.net.toUri

/**
 * Hands files to the system DownloadManager (progress + "open" notification, saved to the
 * public Downloads folder; no storage permission needed on API 29+).
 */
object Downloads {

    private const val LOG_TAG = "Downloads"

    fun enqueue(
        context: Context,
        url: String,
        userAgent: String?,
        contentDisposition: String? = null,
        mimeType: String? = null
    ) {
        val uri = url.toUri()
        // blob:/data: URLs only exist inside the page; DownloadManager can't fetch them
        if (!uri.scheme.equals("https", true) && !uri.scheme.equals("http", true)) {
            Logger.w(LOG_TAG, "Can't download ${uri.scheme} URL")
            Toast.makeText(context, "This file can't be downloaded", Toast.LENGTH_SHORT).show()
            return
        }

        val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
        try {
            val request = DownloadManager.Request(uri)
                .setTitle(fileName)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                .apply {
                    mimeType?.let(::setMimeType)
                    userAgent?.let { addRequestHeader("User-Agent", it) }
                    // Cookies for this URL's host only (so signed-in files work, nothing leaks elsewhere)
                    CookieManager.getInstance().getCookie(url)?.let { addRequestHeader("Cookie", it) }
                }

            val downloadManager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            downloadManager.enqueue(request)
            Toast.makeText(context, "Downloading $fileName…", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Logger.e(LOG_TAG, "Download failed to start", e)
            Toast.makeText(context, "Download failed", Toast.LENGTH_SHORT).show()
        }
    }
}