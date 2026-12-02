package com.murari.careerpolitics.ui.pdf

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.ParcelFileDescriptor
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import com.murari.careerpolitics.R
import com.murari.careerpolitics.ui.theme.CareerPoliticsTheme
import com.murari.careerpolitics.util.Analytics
import com.murari.careerpolitics.util.ExternalLinks
import com.murari.careerpolitics.util.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The app's own PDF viewer for official PDFs (job notifications, admit card notices): downloaded from the
 * official link, kept for offline (PdfFiles), shown page by page with pinch zoom. Share sends the file;
 * "Open in browser" opens the official link.
 */
class PdfViewerActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra(EXTRA_URL)
        if (url == null || !PdfFiles.isPdfUrl(url) && !url.startsWith("https://")) {
            finish()
            return
        }
        val title = intent.getStringExtra(EXTRA_TITLE) ?: url.toUri().lastPathSegment ?: getString(R.string.pdf_viewer_title)
        Analytics.screen("native_pdf_viewer")
        setContent {
            CareerPoliticsTheme {
                PdfViewerScreen(
                    title = title,
                    load = { withContext(Dispatchers.IO) { PdfFiles.fetch(applicationContext, url) } },
                    onBack = ::finish,
                    onShare = { file -> share(file, title) },
                    onOpenWith = { file -> openWith(file, title) },
                    onOpenInBrowser = { ExternalLinks.openInCustomTab(this, url.toUri()) }
                )
            }
        }
    }

    private fun share(file: File, title: String) {
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/pdf")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, title)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, title))
    }

    /** The phone's own PDF app (search, text selection, printing), with the same downloaded file. */
    private fun openWith(file: File, title: String) {
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/pdf")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(Intent.createChooser(view, title))
        } catch (e: android.content.ActivityNotFoundException) {
            android.widget.Toast.makeText(this, R.string.pdf_viewer_no_app, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        private const val EXTRA_URL = "url"
        private const val EXTRA_TITLE = "title"

        fun newIntent(context: Context, url: String, title: String? = null): Intent =
            Intent(context, PdfViewerActivity::class.java).putExtra(EXTRA_URL, url).putExtra(EXTRA_TITLE, title)
    }
}

/**
 * Opens and renders the file. PdfRenderer allows one page at a time, hence the lock, which closing takes too (closing
 * while a page is open would throw). Rendered pages are kept in a small cache (scrolling back doesn't render again).
 */
private class PdfDocument(file: File) {
    private val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(descriptor)
    private val lock = Mutex()
    private var closed = false
    private val cache = object : android.util.LruCache<String, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    val pageCount: Int = renderer.pageCount

    /** Width / height of each page. */
    val aspectRatios: List<Float> = (0 until pageCount).map { index ->
        renderer.openPage(index).use { page -> page.width.toFloat() / page.height.coerceAtLeast(1) }
    }

    suspend fun render(index: Int, widthPx: Int): Bitmap? = lock.withLock {
        val key = "$index@$widthPx"
        cache.get(key)?.let { return@withLock it }
        if (closed) return@withLock null
        withContext(Dispatchers.IO) {
            try {
                renderer.openPage(index).use { page ->
                    val height = (widthPx * page.height.toFloat() / page.width.coerceAtLeast(1)).toInt().coerceAtLeast(1)
                    createBitmap(widthPx, height).also { bitmap ->
                        bitmap.eraseColor(AndroidColor.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }.also { cache.put(key, it) }
            } catch (e: Exception) {
                Logger.w("PdfViewer", "Couldn't render page $index", e)
                null
            }
        }
    }

    /** After the page being rendered (if any) is done. */
    suspend fun close() = lock.withLock {
        if (closed) return@withLock
        closed = true
        cache.evictAll()
        renderer.close()
        descriptor.close()
    }

    companion object {
        private const val CACHE_BYTES = 48 * 1024 * 1024
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PdfViewerScreen(
    title: String,
    load: suspend () -> File?,
    onBack: () -> Unit,
    onShare: (File) -> Unit,
    onOpenWith: (File) -> Unit,
    onOpenInBrowser: () -> Unit
) {
    // null while loading; Result.failure when it couldn't be opened
    val document by produceState<Result<Pair<File, PdfDocument>>?>(null) {
        value = runCatching {
            val file = load() ?: error("not downloaded")
            file to withContext(Dispatchers.IO) { PdfDocument(file) }
        }
    }
    DisposableEffect(document) {
        val open = document?.getOrNull()?.second
        // Not on the composition's scope (it's being cancelled): a short-lived scope that waits for the render lock
        onDispose { open?.let { doc -> CoroutineScope(Dispatchers.IO).launch { doc.close() } } }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.pdf_viewer_back))
                    }
                },
                actions = {
                    document?.getOrNull()?.first?.let { file ->
                        IconButton(onClick = { onShare(file) }) {
                            Icon(painterResource(R.drawable.ic_share), stringResource(R.string.pdf_viewer_share))
                        }
                        IconButton(onClick = { onOpenWith(file) }) {
                            Icon(painterResource(R.drawable.ic_open_in_browser), stringResource(R.string.pdf_viewer_open_with))
                        }
                    }
                    IconButton(onClick = onOpenInBrowser) {
                        Icon(painterResource(R.drawable.ic_open_in_browser), stringResource(R.string.pdf_viewer_open_in_browser))
                    }
                }
            )
        }
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color(0xFF525659)),
            contentAlignment = Alignment.Center
        ) {
            val result = document
            when {
                result == null -> CircularProgressIndicator(color = Color.White)
                result.isFailure -> Surface(shape = MaterialTheme.shapes.medium, modifier = Modifier.padding(24.dp)) {
                    Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.pdf_viewer_error), style = MaterialTheme.typography.bodyLarge)
                        Button(onClick = onOpenInBrowser, modifier = Modifier.padding(top = 12.dp)) {
                            Text(stringResource(R.string.pdf_viewer_open_in_browser))
                        }
                    }
                }
                else -> PdfPages(result.getOrThrow().second)
            }
        }
    }
}

@Composable
private fun PdfPages(document: PdfDocument) {
    val listState = rememberLazyListState()
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val page by remember { derivedStateOf { listState.firstVisibleItemIndex + 1 } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val widthPx = with(LocalDensity.current) { maxWidth.roundToPx() }
        val maxOffsetX = { (scale - 1f) * widthPx / 2f }
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                // Pinch to zoom (up to 4×) and pan sideways; vertical scrolling stays with the list
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 4f)
                        offset = Offset((offset.x + pan.x).coerceIn(-maxOffsetX(), maxOffsetX()), 0f)
                    }
                }
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                }
        ) {
            items(document.pageCount) { index ->
                // Sharper than the screen, so text stays readable when zoomed; sharper still when zoomed in a lot
                val renderWidth = (widthPx * if (scale > 1.6f) 2.5f else 1.5f).toInt().coerceAtMost(MAX_RENDER_WIDTH_PX)
                val bitmap by produceState<Bitmap?>(null, index, renderWidth) { value = document.render(index, renderWidth) }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(document.aspectRatios[index])
                        .background(Color.White)
                ) {
                    bitmap?.let { Image(it.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize()) }
                }
            }
        }
        Text(
            stringResource(R.string.pdf_viewer_page, page, document.pageCount),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp)
                .background(Color(0xB3000000), MaterialTheme.shapes.extraLarge)
                .padding(horizontal = 12.dp, vertical = 4.dp)
        )
    }
}

// Widest page bitmap (about 30 MB for an A4 page): deep zoom stays sharp without running out of memory
private const val MAX_RENDER_WIDTH_PX = 2400
