package com.murari.careerpolitics.ui.image

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.murari.careerpolitics.R
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.ui.theme.CareerPoliticsTheme
import com.murari.careerpolitics.util.Downloads
import com.murari.careerpolitics.util.RemoteImages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Full-screen article image: pinch / double-tap to zoom, drag to pan, share and save. */
class ImageViewerActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        // Light icons on the black background
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        val url = intent.getStringExtra(EXTRA_URL)?.takeIf { it.startsWith("https://") }
        if (url == null) {
            finish()
            return
        }

        setContent {
            CareerPoliticsTheme {
                ImageViewer(
                    description = intent.getStringExtra(EXTRA_DESCRIPTION)?.takeIf { it.isNotBlank() },
                    url = url,
                    onClose = ::finish,
                    onShare = { share(url) },
                    onSave = { Downloads.enqueue(this, url, AppConfig.userAgent) }
                )
            }
        }
    }

    private fun share(url: String) {
        startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url),
                null
            )
        )
    }

    companion object {
        private const val EXTRA_URL = "url"
        private const val EXTRA_DESCRIPTION = "description"

        fun newIntent(context: Context, url: String, description: String? = null) =
            Intent(context, ImageViewerActivity::class.java).putExtra(EXTRA_URL, url).putExtra(EXTRA_DESCRIPTION, description)
    }
}

private const val MAX_SCALE = 5f
private const val DOUBLE_TAP_SCALE = 2.5f
private const val MAX_IMAGE_SIZE_PX = 2048

@Composable
private fun ImageViewer(
    url: String,
    description: String?,
    onClose: () -> Unit,
    onShare: () -> Unit,
    onSave: () -> Unit
) {
    // null = loading; Result.failure = couldn't load
    val image by produceState<Result<Bitmap>?>(initialValue = null, url) {
        value = withContext(Dispatchers.IO) {
            RemoteImages.load(url, MAX_IMAGE_SIZE_PX)?.let { Result.success(it) }
                ?: Result.failure(IllegalStateException("load failed"))
        }
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var showChrome by remember { mutableStateOf(true) }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { showChrome = !showChrome },
                    onDoubleTap = {
                        if (scale > 1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = DOUBLE_TAP_SCALE
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, MAX_SCALE)
                    // Keep the image roughly on screen
                    val maxX = size.width * (scale - 1) / 2
                    val maxY = size.height * (scale - 1) / 2
                    offset = if (scale == 1f) {
                        Offset.Zero
                    } else {
                        Offset(
                            (offset.x + pan.x).coerceIn(-maxX, maxX),
                            (offset.y + pan.y).coerceIn(-maxY, maxY)
                        )
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val result = image
        when {
            result == null -> CircularProgressIndicator(color = Color.White)
            result.isFailure -> Text(stringResource(R.string.image_viewer_error), color = Color.White)
            else -> Image(
                bitmap = result.getOrThrow().asImageBitmap(),
                // The article image's alt text; a generic label without one
                contentDescription = description ?: stringResource(R.string.image_viewer_image),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y
                    )
            )
        }

        AnimatedVisibility(visible = showChrome, modifier = Modifier.align(Alignment.TopCenter)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.4f))
                    .statusBarsPadding()
            ) {
                IconButton(onClick = onClose) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.image_viewer_close), tint = Color.White)
                }
                Box(Modifier.weight(1f))
                TextButton(onClick = onShare) { Text(stringResource(R.string.image_viewer_share), color = Color.White) }
                TextButton(onClick = onSave) { Text(stringResource(R.string.image_viewer_save), color = Color.White) }
            }
        }
    }
}
