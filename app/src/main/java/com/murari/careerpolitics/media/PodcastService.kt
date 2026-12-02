package com.murari.careerpolitics.media

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.annotation.MainThread
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.murari.careerpolitics.R
import com.murari.careerpolitics.activities.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Plays podcast episodes in the background.
 *
 * Media3 handles the rest: it starts the service in the foreground with a media notification
 * (its own channel) while playing, so playback survives the activity being destroyed
 * (rotation, back, swipe away), and exposes lock-screen / Bluetooth / headset controls.
 * The WebView drives it through [PodcastPlayer] (a MediaController).
 */
// DefaultMediaNotificationProvider customisation and the extractor options are @UnstableApi
@OptIn(UnstableApi::class)
class PodcastService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    companion object {
        /** True while the service exists (same process), so the UI can reconnect after recreation. */
        @Volatile
        var isRunning = false
            private set

        // Set in onCreate, cleared in onDestroy: never outlives the service
        @SuppressLint("StaticFieldLeak")
        private var instance: PodcastService? = null

        private val _sleepTimerEndsAt = MutableStateFlow<Long?>(null)

        /** Wall-clock time (ms) at which the sleep timer pauses playback, or `null` if off. */
        val sleepTimerEndsAt: StateFlow<Long?> = _sleepTimerEndsAt.asStateFlow()

        /** Pauses playback after [minutes]. Lives in the service, so it survives the activity. */
        @MainThread
        fun startSleepTimer(minutes: Int) {
            instance?.scheduleSleep(minutes * 60_000L)
        }

        @MainThread
        fun cancelSleepTimer() {
            instance?.cancelSleep()
        }

        private val _pauseAtEndOfEpisode = MutableStateFlow(false)

        /** Sleep timer "end of episode": pause when the current episode finishes. */
        val pauseAtEndOfEpisode: StateFlow<Boolean> = _pauseAtEndOfEpisode.asStateFlow()

        // ExoPlayer-only option (not on the Player interface a MediaController sees)
        @MainThread
        fun setPauseAtEndOfEpisode(enabled: Boolean) {
            val player = instance?.exoPlayer ?: return
            player.pauseAtEndOfMediaItems = enabled
            _pauseAtEndOfEpisode.value = enabled
        }
    }

    private var exoPlayer: ExoPlayer? = null

    // Playback holds a wake lock (WAKE_MODE_NETWORK), so the handler's uptime clock keeps running
    private val handler = Handler(Looper.getMainLooper())
    private val sleepRunnable = Runnable {
        mediaSession?.player?.pause()
        _sleepTimerEndsAt.value = null
    }

    private fun scheduleSleep(delayMs: Long) {
        handler.removeCallbacks(sleepRunnable)
        handler.postDelayed(sleepRunnable, delayMs)
        _sleepTimerEndsAt.value = System.currentTimeMillis() + delayMs
    }

    private fun cancelSleep() {
        handler.removeCallbacks(sleepRunnable)
        _sleepTimerEndsAt.value = null
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        instance = this

        // MP3 podcasts often lack a seek table; constant-bitrate seeking keeps seeks accurate
        val extractorsFactory = DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)

        val player = ExoPlayer.Builder(this)
            // Progressive (MP3/M4A) and HLS, picked from the URL
            .setMediaSourceFactory(DefaultMediaSourceFactory(this, extractorsFactory))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                /* handleAudioFocus = */ true
            )
            // Pause when headphones are unplugged / Bluetooth disconnects
            .setHandleAudioBecomingNoisy(true)
            // Keep the CPU and Wi-Fi awake while streaming with the screen off
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        // Tapping the media notification opens the app (MainActivity is singleTask)
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        exoPlayer = player
        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivity)
            .setCallback(PlayableUriCallback)
            .build()

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setChannelName(R.string.playback_channel_description)
                .build()
                .apply { setSmallIcon(R.drawable.ic_notification) }
        )
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    // App swiped away from recents: keep playing if audio is playing, otherwise stop
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        exoPlayer = null
        _pauseAtEndOfEpisode.value = false
        cancelSleep()
        instance = null
        isRunning = false
        super.onDestroy()
    }

    /**
     * Items arriving from a MediaController may lack their URI (local configuration isn't always
     * transferred); [PodcastPlayer] puts the episode URL in the mediaId, so rebuild it from there.
     * Only http(s) URLs are accepted.
     */
    private object PlayableUriCallback : MediaSession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            val playable = mediaItems.mapNotNull { item ->
                val uri = item.localConfiguration?.uri ?: item.mediaId.toUri()
                if (uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) {
                    item.buildUpon().setUri(uri).build()
                } else {
                    null
                }
            }
            return Futures.immediateFuture(playable.toMutableList())
        }
    }
}