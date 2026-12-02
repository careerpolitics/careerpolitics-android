package com.murari.careerpolitics.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.core.graphics.createBitmap
import java.io.File
import java.net.HttpURLConnection
import java.security.MessageDigest
import java.net.URL

/**
 * Small image loader for avatars, podcast artwork and the image viewer.
 * Blocking — call from a background thread. https only; downsampled to roughly [maxSizePx].
 */
object RemoteImages {

    private const val LOG_TAG = "RemoteImages"
    private const val TIMEOUT_MS = 5_000
    private const val MAX_DOWNLOAD_BYTES = 15L * 1024 * 1024

    /** Like [load], keeping a copy in [dir] (app cache) so the image also shows offline (avatars). */
    fun loadCached(dir: File, url: String, maxSizePx: Int): Bitmap? {
        val name = MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
        val file = File(dir, "$name.png")
        if (file.isFile) BitmapFactory.decodeFile(file.path)?.let { return it }
        val bitmap = load(url, maxSizePx) ?: return null
        try {
            dir.mkdirs()
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } catch (e: Exception) {
            Logger.w(LOG_TAG, "Couldn't cache image: ${e.javaClass.simpleName}")
        }
        return bitmap
    }

    fun load(url: String, maxSizePx: Int): Bitmap? {
        if (!url.startsWith("https://", ignoreCase = true)) return null
        return try {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            val bytes = try {
                if (connection.contentLengthLong > MAX_DOWNLOAD_BYTES) return null
                connection.inputStream.use { input -> readAtMost(input, MAX_DOWNLOAD_BYTES) } ?: return null
            } finally {
                connection.disconnect()
            }

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            // Power-of-two downsampling until the longest side fits maxSizePx
            var sampleSize = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > maxSizePx) sampleSize *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sampleSize })
        } catch (e: Exception) {
            Logger.w(LOG_TAG, "Couldn't load image: ${e.javaClass.simpleName}")
            null
        } catch (e: OutOfMemoryError) {
            Logger.w(LOG_TAG, "Image too large to decode")
            null
        }
    }

    /** The whole stream, or `null` if it's longer than [limit] bytes. */
    private fun readAtMost(input: java.io.InputStream, limit: Long): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return out.toByteArray()
            total += read
            if (total > limit) return null
            out.write(buffer, 0, read)
        }
    }

    /** Centre square, cropped to a circle (avatars in notifications). */
    fun circleCrop(source: Bitmap): Bitmap {
        val size = minOf(source.width, source.height)
        val output = createBitmap(size, size)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(source, (size - source.width) / 2f, (size - source.height) / 2f, paint)
        return output
    }
}
