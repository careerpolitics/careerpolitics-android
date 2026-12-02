package com.murari.careerpolitics.ui.pdf

import android.content.Context
import android.net.Uri
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.util.Logger
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Official PDFs (job notifications, admit card notices) downloaded for the in-app viewer and kept in the app
 * cache, so a PDF opened once also opens offline. The link stays the official one; nothing is re-hosted.
 */
object PdfFiles {

    private const val LOG_TAG = "PdfFiles"
    private const val DIR = "pdfs" // res/xml/file_paths.xml shares it for "Share"
    private const val TIMEOUT_MS = 20_000
    private const val MAX_BYTES = 40L * 1024 * 1024
    private const val MAX_CACHED = 30
    private const val MAX_REDIRECTS = 5

    /** Whether [url] looks like a PDF link (by its path; servers that hide it are caught by the download listener). */
    fun isPdfUrl(url: String?): Boolean {
        val uri = url?.let(Uri::parse) ?: return false
        val scheme = uri.scheme?.lowercase()
        return (scheme == "https" || scheme == "http") && uri.path.orEmpty().lowercase().endsWith(".pdf")
    }

    fun cachedFile(context: Context, url: String): File = File(dir(context), "${sha1(url)}.pdf")

    /**
     * The PDF at [url]: the cached copy if there is one, otherwise downloaded. Blocking (background thread).
     * @return the file, or `null` if it couldn't be downloaded or isn't a PDF.
     */
    fun fetch(context: Context, url: String): File? {
        val file = cachedFile(context, url)
        if (file.isFile && file.length() > 0) {
            file.setLastModified(System.currentTimeMillis())
            return file
        }
        if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) return null
        return try {
            val connection = open(url) ?: return null
            try {
                if (connection.responseCode !in 200..299 || connection.contentLengthLong > MAX_BYTES) return null
                val tmp = File(file.parentFile, "${file.name}.tmp")
                file.parentFile?.mkdirs()
                connection.inputStream.use { input ->
                    tmp.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > MAX_BYTES) {
                                tmp.delete()
                                return null
                            }
                            output.write(buffer, 0, read)
                        }
                    }
                }
                // A login page or an error page instead of a PDF: don't keep it
                if (!looksLikePdf(tmp) || !tmp.renameTo(file)) {
                    tmp.delete()
                    return null
                }
                trim(context)
                file
            } finally {
                connection.disconnect()
            }
        } catch (e: Exception) {
            Logger.w(LOG_TAG, "Couldn't download PDF: ${e.javaClass.simpleName}")
            null
        }
    }

    /**
     * Opens [url] like the WebView would: its cookies (PDFs behind a sign-in) and user agent, following redirects
     * one by one (each hop gets its own cookies; a redirect to plain http fails, as cleartext is blocked).
     */
    private fun open(url: String): HttpURLConnection? {
        var current = url
        repeat(MAX_REDIRECTS) {
            val connection = URL(current).openConnection() as HttpURLConnection
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", AppConfig.userAgent)
            android.webkit.CookieManager.getInstance().getCookie(current)?.let { connection.setRequestProperty("Cookie", it) }
            val code = connection.responseCode
            if (code !in 300..399) return connection
            val location = connection.getHeaderField("Location")
            connection.disconnect()
            current = location?.let { URL(URL(current), it).toString() } ?: return null
            if (!current.startsWith("https://", ignoreCase = true)) return null
        }
        return null
    }

    private fun looksLikePdf(file: File): Boolean = try {
        file.inputStream().use { input ->
            val header = ByteArray(5)
            input.read(header) == 5 && String(header, Charsets.US_ASCII) == "%PDF-"
        }
    } catch (_: Exception) {
        false
    }

    // Keep the most recently opened ones
    private fun trim(context: Context) {
        val files = dir(context).listFiles { file -> file.name.endsWith(".pdf") } ?: return
        files.sortedByDescending { it.lastModified() }.drop(MAX_CACHED).forEach { it.delete() }
    }

    private fun dir(context: Context) = File(context.cacheDir, DIR)

    private fun sha1(text: String) =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}
