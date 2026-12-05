package com.murari.careerpolitics.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.core.graphics.scale
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.util.network.ApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * Native images for the post editor: the cover (platform ArticleCoverImage.jsx → `coverUploadMessage`) and images
 * in the body (ImageUploader.jsx → `imageUploadMessage`): decode (EXIF rotation applied), centre-crop to the
 * editor's ratio (the cover only), scale down, and upload to
 * `POST /image_uploads` with the page's CSRF token and the shared session cookies.
 */
object CoverImageUploader {

    sealed interface Result {
        data class Success(val link: String) : Result
        data class Failure(val message: String?) : Result
    }

    private const val LOG_TAG = "CoverImageUploader"
    private const val MAX_WIDTH_PX = 2000
    private const val JPEG_QUALITY = 85

    /** `"1000.0 / 420.0"` (width / height, as the editor sends it) → 2.38…; `null` if absent/invalid. */
    fun parseRatio(ratio: String?): Float? {
        val parts = ratio?.split('/')?.map { it.trim().toFloatOrNull() } ?: return null
        if (parts.size != 2) return null
        val (width, height) = parts
        return if (width != null && height != null && width > 0f && height > 0f) width / height else null
    }

    suspend fun upload(context: Context, uri: Uri, ratio: Float?, csrfToken: String): Result =
        withContext(Dispatchers.IO) {
            try {
                val decoded = decode(context, uri)
                val cropped = ratio?.let { centerCrop(decoded, it) } ?: decoded
                val scaled = if (cropped.width > MAX_WIDTH_PX) {
                    cropped.scale(MAX_WIDTH_PX, cropped.height * MAX_WIDTH_PX / cropped.width)
                } else {
                    cropped
                }
                val bytes = ByteArrayOutputStream().use { out ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                    out.toByteArray()
                }

                val response = ApiClient.postMultipart(
                    url = AppConfig.url("image_uploads"),
                    fields = mapOf("authenticity_token" to csrfToken),
                    fileField = "image[]",
                    fileName = "cover.jpg",
                    mimeType = "image/jpeg",
                    bytes = bytes,
                    headers = mapOf("X-CSRF-Token" to csrfToken)
                )
                val json = runCatching { JSONObject(response.body) }.getOrNull()
                val link = json?.optJSONArray("links")?.optString(0)?.takeIf { it.isNotBlank() }
                if (response.isSuccess && link != null) {
                    Result.Success(link)
                } else {
                    Result.Failure(json?.optStringOrNull("error"))
                }
            } catch (e: Exception) {
                Logger.e(LOG_TAG, "Cover upload failed", e)
                Result.Failure(null)
            } catch (e: OutOfMemoryError) {
                // Not an Exception: would otherwise crash the app from lifecycleScope
                Logger.e(LOG_TAG, "Cover image too large to process", e)
                Result.Failure(null)
            }
        }

    // ImageDecoder applies EXIF orientation; software bitmap so it can be cropped/compressed
    private fun decode(context: Context, uri: Uri): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            // Limit the longest side, so a very tall screenshot doesn't decode at full size
            val longestSide = maxOf(info.size.width, info.size.height)
            val limit = MAX_WIDTH_PX * 2
            if (longestSide > limit) {
                decoder.setTargetSize(
                    (info.size.width.toLong() * limit / longestSide).toInt().coerceAtLeast(1),
                    (info.size.height.toLong() * limit / longestSide).toInt().coerceAtLeast(1)
                )
            }
        }

    private fun centerCrop(source: Bitmap, ratio: Float): Bitmap {
        val sourceRatio = source.width.toFloat() / source.height
        return if (sourceRatio > ratio) {
            val width = (source.height * ratio).toInt()
            Bitmap.createBitmap(source, (source.width - width) / 2, 0, width, source.height)
        } else {
            val height = (source.width / ratio).toInt()
            Bitmap.createBitmap(source, 0, (source.height - height) / 2, source.width, height)
        }
    }
}
