package com.murari.careerpolitics.ui.shell

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.murari.careerpolitics.R
import com.murari.careerpolitics.util.CoverImageUploader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Native image upload in the post editor: the cover (ArticleCoverImage.jsx → coverUploadMessage, cropped to its
 * ratio) and images in the body (ImageUploader.jsx → imageUploadMessage). Same Photo Picker and upload
 * (CoverImageUploader); the answer ("uploading", "success" with the link, "error") goes back to the page on the
 * namespace it asked on, through [send].
 *
 * Create in the activity's constructor (it registers an activity result). [csrfToken] reads the page's token.
 */
class EditorImageUpload(
    private val activity: ComponentActivity,
    private val scope: CoroutineScope,
    private val csrfToken: suspend () -> String?,
    private val send: (namespace: String, message: Map<String, Any>) -> Unit
) {

    // What the picker was opened for (kept across a process death while the picker is open)
    private var namespace = COVER
    private var coverRatio: Float? = null

    private val picker = activity.registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(::upload)
    }

    fun pickCover(ratio: Float?) = pick(COVER, ratio)

    fun pickBodyImage() = pick(BODY, ratio = null)

    fun saveState(outState: Bundle) {
        coverRatio?.let { outState.putFloat(STATE_COVER_RATIO, it) }
        outState.putString(STATE_NAMESPACE, namespace)
    }

    fun restoreState(savedInstanceState: Bundle?) {
        if (savedInstanceState == null) return
        if (savedInstanceState.containsKey(STATE_COVER_RATIO)) coverRatio = savedInstanceState.getFloat(STATE_COVER_RATIO)
        savedInstanceState.getString(STATE_NAMESPACE)?.let { namespace = it }
    }

    private fun pick(namespace: String, ratio: Float?) {
        this.namespace = namespace
        coverRatio = ratio
        picker.launch(
            PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly)
                .build()
        )
    }

    private fun upload(uri: Uri) {
        val namespace = namespace
        val ratio = if (namespace == COVER) coverRatio else null
        scope.launch {
            send(namespace, mapOf("action" to "uploading"))
            val token = csrfToken()
            val result = if (token == null) {
                CoverImageUploader.Result.Failure(null)
            } else {
                CoverImageUploader.upload(activity, uri, ratio, token)
            }
            when (result) {
                is CoverImageUploader.Result.Success ->
                    send(namespace, mapOf("action" to "success", "link" to result.link))
                is CoverImageUploader.Result.Failure -> send(
                    namespace,
                    mapOf("action" to "error", "error" to (result.message ?: activity.getString(R.string.cover_upload_failed)))
                )
            }
        }
    }

    private companion object {
        // The pages' namespaces (handleNativeMessage)
        const val COVER = "coverUpload"
        const val BODY = "imageUpload"
        const val STATE_COVER_RATIO = "cover_ratio"
        const val STATE_NAMESPACE = "upload_namespace"
    }
}
