package com.murari.careerpolitics.ui.shell

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.databinding.ActivityMainBinding
import com.murari.careerpolitics.ui.theme.CareerPoliticsTheme
import com.murari.careerpolitics.util.Analytics
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * While a page loads. Fast loads show nothing (no flicker); after [SHOW_AFTER_MS] the progress bar along the top
 * bar, and for the feed and articles a placeholder of the page's shape ([PageSkeleton]) instead of the previous page
 * or a blank one, until the new page paints.
 *
 * [shellBars]: the placeholder sits under the app's bars like the page; [pageBackground]: the site's page colour.
 */
class PageLoading(
    private val activity: ComponentActivity,
    private val binding: () -> ActivityMainBinding?,
    private val shellBars: ShellBars,
    private val pageBackground: () -> Int
) {

    private var skeleton by mutableStateOf<PageSkeletonKind?>(null)
    private var topPx by mutableIntStateOf(0)
    private var bottomPx by mutableIntStateOf(0)
    private var background by mutableStateOf(Color.Transparent)

    private var progress = 0
    private var showProgressJob: Job? = null
    private var showSkeletonJob: Job? = null

    fun attach() {
        binding()?.pageSkeleton?.setContent {
            CareerPoliticsTheme {
                skeleton?.let { PageSkeleton(it, background, topPx, bottomPx) }
            }
        }
    }

    /** A page started loading: a placeholder if it's slow and has a known shape. */
    fun started(url: String?) {
        showSkeletonJob?.cancel()
        hideSkeleton()
        val kind = url?.takeIf { AppConfig.isValidAppUrl(it) }?.let { skeletonFor(ShellRoutes.pathOf(it)) } ?: return
        showSkeletonJob = activity.lifecycleScope.launch {
            delay(SHOW_AFTER_MS)
            topPx = shellBars.pageTopPx
            bottomPx = shellBars.pageBottomPx
            background = Color(pageBackground())
            skeleton = kind
            binding()?.pageSkeleton?.isVisible = true
        }
    }

    fun progress(progress: Int) {
        this.progress = progress
        val bar = binding()?.pageProgress ?: return
        if (progress < 100) {
            if (bar.isShown) {
                bar.setProgressCompat(progress, true)
            } else if (showProgressJob?.isActive != true) {
                showProgressJob = activity.lifecycleScope.launch {
                    delay(SHOW_AFTER_MS)
                    bar.setProgressCompat(this@PageLoading.progress, false)
                    bar.show()
                }
            }
        } else {
            showProgressJob?.cancel()
            bar.hide()
            // A page restored from the back/forward cache may not paint a "new" frame: never leave a placeholder
            done()
        }
    }

    /** The new page painted (or finished, or failed): no placeholder. */
    fun done() {
        showSkeletonJob?.cancel()
        hideSkeleton()
    }

    private fun hideSkeleton() {
        if (skeleton == null) return
        skeleton = null
        binding()?.pageSkeleton?.isVisible = false
    }

    private fun skeletonFor(path: String): PageSkeletonKind? = when (Analytics.pageType(path)) {
        "feed", "tag" -> PageSkeletonKind.FEED
        "article" -> PageSkeletonKind.ARTICLE
        else -> null
    }

    private companion object {
        const val SHOW_AFTER_MS = 250L
    }
}
