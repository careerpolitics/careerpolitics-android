package com.murari.careerpolitics.ui.shell

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.murari.careerpolitics.R
import com.murari.careerpolitics.util.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

/**
 * `<input type=file>` in the page: the Photo Picker for images / videos (with the camera next to it), the camera
 * straight away for `capture`, the system document picker for anything else.
 *
 * Create in the activity's constructor (it registers activity results).
 */
class WebFileChooser(private val activity: ComponentActivity) {

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var cameraImageFile: File? = null

    private val pickMedia = activity.registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        deliverFiles(uri?.let { arrayOf(it) })
    }
    private val pickMultipleMedia =
        activity.registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
            deliverFiles(uris.takeIf { it.isNotEmpty() }?.toTypedArray())
        }
    private val takePicture = activity.registerForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val file = cameraImageFile
        cameraImageFile = null
        if (saved && file != null && filePathCallback == null) {
            // Android closed the app while the camera was open: the page that asked for the photo is gone
            Toast.makeText(activity, R.string.camera_photo_lost, Toast.LENGTH_LONG).show()
            file.delete()
        } else if (saved && file != null) {
            deliverFiles(arrayOf(cameraFileUri(file)))
        } else {
            file?.delete()
            deliverFiles(null)
        }
    }
    private val openDocument = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        deliverFiles(WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data))
    }

    fun show(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams?) {
        // A chooser still open from before must be answered, or the page's input stays stuck
        filePathCallback?.onReceiveValue(null)
        filePathCallback = callback

        val mediaType = visualMediaType(params?.acceptTypes)
        val multiple = params?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
        val imagesAllowed = mediaType != null && mediaType != ActivityResultContracts.PickVisualMedia.VideoOnly
        val canTakePhoto = imagesAllowed && activity.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)

        when {
            // Anything other than images/videos (or no accept filter): system document picker
            mediaType == null -> launchDocumentPicker(params)
            // <input capture>: straight to the camera
            params?.isCaptureEnabled == true && canTakePhoto -> launchCamera()
            // Images: offer the camera next to the Photo Picker
            canTakePhoto -> showPhotoSourceDialog(mediaType, multiple)
            else -> launchPhotoPicker(mediaType, multiple)
        }
    }

    // The camera may outlive this process
    fun saveState(outState: Bundle) {
        cameraImageFile?.let { outState.putString(STATE_CAMERA_FILE, it.absolutePath) }
    }

    fun restoreState(savedInstanceState: Bundle?) {
        savedInstanceState?.getString(STATE_CAMERA_FILE)?.let { cameraImageFile = File(it) }
    }

    /** Camera captures are only needed until the page has uploaded them. */
    fun deleteOldCameraFiles(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            val cutoff = System.currentTimeMillis() - CAMERA_FILE_MAX_AGE_MS
            File(activity.cacheDir, CAMERA_DIR).listFiles()
                ?.filter { it.lastModified() < cutoff }
                ?.forEach { it.delete() }
        }
    }

    private fun showPhotoSourceDialog(
        mediaType: ActivityResultContracts.PickVisualMedia.VisualMediaType,
        multiple: Boolean
    ) {
        var handled = false
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.file_chooser_title)
            .setItems(
                arrayOf(activity.getString(R.string.file_chooser_gallery), activity.getString(R.string.file_chooser_camera))
            ) { _, which ->
                handled = true
                if (which == 0) launchPhotoPicker(mediaType, multiple) else launchCamera()
            }
            .setOnDismissListener { if (!handled) deliverFiles(null) }
            .show()
    }

    private fun launchPhotoPicker(
        mediaType: ActivityResultContracts.PickVisualMedia.VisualMediaType,
        multiple: Boolean
    ) {
        val request = PickVisualMediaRequest.Builder().setMediaType(mediaType).build()
        if (multiple) pickMultipleMedia.launch(request) else pickMedia.launch(request)
    }

    private fun launchCamera() {
        try {
            // Must match the FileProvider path in res/xml/file_paths.xml
            val cameraDir = File(activity.cacheDir, CAMERA_DIR).apply { mkdirs() }
            val imageFile = File.createTempFile("IMG_${System.currentTimeMillis()}", ".jpg", cameraDir)
            cameraImageFile = imageFile
            takePicture.launch(cameraFileUri(imageFile))
        } catch (e: Exception) {
            Logger.w(LOG_TAG, "Camera unavailable: ${e.message}")
            cameraImageFile?.delete()
            cameraImageFile = null
            deliverFiles(null)
        }
    }

    private fun launchDocumentPicker(params: WebChromeClient.FileChooserParams?) {
        val intent = params?.createIntent()
            ?: Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        try {
            openDocument.launch(intent)
        } catch (e: ActivityNotFoundException) {
            Logger.w(LOG_TAG, "No file picker available")
            deliverFiles(null)
        }
    }

    private fun cameraFileUri(file: File): Uri =
        FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", file)

    private fun deliverFiles(uris: Array<Uri>?) {
        filePathCallback?.onReceiveValue(uris)
        filePathCallback = null
    }

    enum class MediaKind { IMAGES, VIDEOS, IMAGES_AND_VIDEOS }

    companion object {
        private const val LOG_TAG = "WebFileChooser"
        private const val STATE_CAMERA_FILE = "camera_image_file"

        // cache/<CAMERA_DIR> is the FileProvider path (res/xml/file_paths.xml)
        private const val CAMERA_DIR = "camera"
        private const val CAMERA_FILE_MAX_AGE_MS = 24 * 60 * 60 * 1000L

        /** What the input's `accept` list allows: images and/or videos only, or `null` if it allows other files. */
        fun mediaKindFor(acceptTypes: Array<String>?): MediaKind? {
            val types = acceptTypes.orEmpty().flatMap { it.split(',') }.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            if (types.isEmpty()) return null
            return when {
                types.all { it.startsWith("image/") } -> MediaKind.IMAGES
                types.all { it.startsWith("video/") } -> MediaKind.VIDEOS
                types.all { it.startsWith("image/") || it.startsWith("video/") } -> MediaKind.IMAGES_AND_VIDEOS
                else -> null
            }
        }

        private fun visualMediaType(acceptTypes: Array<String>?): ActivityResultContracts.PickVisualMedia.VisualMediaType? =
            when (mediaKindFor(acceptTypes)) {
                MediaKind.IMAGES -> ActivityResultContracts.PickVisualMedia.ImageOnly
                MediaKind.VIDEOS -> ActivityResultContracts.PickVisualMedia.VideoOnly
                MediaKind.IMAGES_AND_VIDEOS -> ActivityResultContracts.PickVisualMedia.ImageAndVideo
                null -> null
            }
    }
}
