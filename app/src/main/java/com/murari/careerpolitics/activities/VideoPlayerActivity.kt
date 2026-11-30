package com.murari.careerpolitics.activities

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.LayoutInflater
import androidx.annotation.MainThread
import androidx.lifecycle.lifecycleScope
import com.murari.careerpolitics.databinding.ActivityVideoPlayerBinding
import com.murari.careerpolitics.events.VideoPlayerPauseEvent
import com.murari.careerpolitics.events.VideoPlayerTickEvent
import com.murari.careerpolitics.util.AppEventBus
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.murari.careerpolitics.config.AppConfig
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class VideoPlayerActivity : BaseActivity<ActivityVideoPlayerBinding>() {

    private var player: ExoPlayer? = null
    private var tickJob: Job? = null

    override fun inflateBinding(inflater: LayoutInflater) = ActivityVideoPlayerBinding.inflate(inflater)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!playVideoFrom(intent)) {
            finish() // Avoid crashing if URL is invalid
            return
        }
        startTickJob()
    }

    // singleTask: a video tapped while this one is open (e.g. in PiP) arrives here
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        playVideoFrom(intent)
    }

    /** @return `false` if the intent has no video URL. */
    private fun playVideoFrom(intent: Intent): Boolean {
        val videoUrl = intent.getStringExtra(ARG_VIDEO_URL)?.takeIf { it.isNotEmpty() } ?: return false
        // The page sends seconds as a decimal string ("12.5")
        val videoTimeMs = intent.getStringExtra(ARG_VIDEO_TIME)?.toFloatOrNull()?.let { (it * 1000).toLong() } ?: 0L
        val exoPlayer = player ?: createPlayer().also { player = it }

        val mediaItem = MediaItem.Builder()
            .setUri(videoUrl)
            .apply { if (isHls(videoUrl)) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .build()
        exoPlayer.setMediaItem(mediaItem)
        exoPlayer.prepare()
        exoPlayer.seekTo(videoTimeMs)
        exoPlayer.playWhenReady = true
        return true
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun createPlayer(): ExoPlayer {
        val dataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(AppConfig.userAgent)

        return ExoPlayer.Builder(this)
            // Picks HLS or progressive (MP4, WebM, …) per item instead of assuming HLS
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
            .also { exoPlayer ->
                binding?.playerView?.player = exoPlayer
                exoPlayer.addListener(pipParamsUpdater)
            }
    }

    // ------------------------------------------------------------------
    // Picture-in-Picture: leaving the app while the video plays keeps it in a floating window
    // ------------------------------------------------------------------

    private val supportsPip by lazy {
        packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }

    private val pipParamsUpdater = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = updatePipParams()
        override fun onVideoSizeChanged(videoSize: VideoSize) = updatePipParams()
    }

    private fun pipParams(): PictureInPictureParams {
        val size = player?.videoSize
        // The system only accepts ratios between 1:2.39 and 2.39:1 (inclusive); use exact
        // Rationals so rounding can't push a clamped value outside that range
        val aspectRatio = if (size != null && size.width > 0 && size.height > 0) {
            val ratio = size.width.toFloat() / size.height
            when {
                ratio < MIN_PIP_RATIO -> Rational(100, 239)
                ratio > MAX_PIP_RATIO -> Rational(239, 100)
                else -> Rational(size.width, size.height)
            }
        } else {
            Rational(16, 9)
        }
        return PictureInPictureParams.Builder()
            .setAspectRatio(aspectRatio)
            .apply {
                // Animate into PiP from where the video is on screen
                binding?.playerView?.let { view ->
                    val bounds = Rect()
                    if (view.getGlobalVisibleRect(bounds)) setSourceRectHint(bounds)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    // Android 12+: enter PiP automatically when the user leaves while playing
                    setAutoEnterEnabled(player?.isPlaying == true)
                    setSeamlessResizeEnabled(true)
                }
            }
            .build()
    }

    private fun updatePipParams() {
        if (supportsPip) setPictureInPictureParams(pipParams())
    }

    // Android 10–11 (no auto-enter): enter PiP when the user leaves with the video playing
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && supportsPip && player?.isPlaying == true) {
            enterPictureInPictureMode(pipParams())
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        // No player controls in the tiny window
        binding?.playerView?.useController = !isInPictureInPictureMode
    }

    /**
     * Platform video uploads are HLS, sometimes without an `.m3u8` extension, so anything that
     * isn't clearly a progressive file is treated as HLS (the previous behaviour for all URLs).
     */
    private fun isHls(url: String): Boolean {
        val path = url.toUri().path.orEmpty().lowercase()
        return PROGRESSIVE_EXTENSIONS.none { path.endsWith(it) }
    }

    // Leaving the screen (home without PiP, closing the PiP window, screen off) pauses instead
    // of playing on unseen. While in PiP the activity is only paused, so this doesn't run.
    override fun onStop() {
        super.onStop()
        player?.pause()
    }

    private fun startTickJob() {
        tickJob = lifecycleScope.launch {
            while (isActive) {
                player?.currentPosition?.let {
                    val currentSeconds = (it / 1000).toString()
                    AppEventBus.post(VideoPlayerTickEvent(currentSeconds))
                }
                delay(1000)
            }
        }
    }

    override fun onDestroy() {
        tickJob?.cancel()
        AppEventBus.post(VideoPlayerPauseEvent())
        player?.release()
        player = null
        super.onDestroy()
    }

    companion object {
        const val ARG_VIDEO_URL = "ARG_VIDEO_URL"
        const val ARG_VIDEO_TIME = "ARG_VIDEO_TIME"

        private val PROGRESSIVE_EXTENSIONS = listOf(".mp4", ".m4v", ".webm", ".mov", ".mkv", ".3gp")

        private const val MIN_PIP_RATIO = 1f / 2.39f
        private const val MAX_PIP_RATIO = 2.39f

        @MainThread
        fun newIntent(context: Context, url: String, time: String) =
            Intent(context, VideoPlayerActivity::class.java).apply {
                putExtra(ARG_VIDEO_URL, url)
                putExtra(ARG_VIDEO_TIME, time)
            }
    }
}