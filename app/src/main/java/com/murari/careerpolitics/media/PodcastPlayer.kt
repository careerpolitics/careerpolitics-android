package com.murari.careerpolitics.media

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.MainThread
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.murari.careerpolitics.config.AppConfig
import com.murari.careerpolitics.util.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Main-thread front end for [PodcastService], driven by the WebView's podcast messages
 * (platform `podcastPlayback.js`). Commands issued before the MediaController has connected
 * are queued.
 *
 * Reports back to the page through [sendToWeb] (namespace "podcast"):
 *  - `tick` (currentTime / duration in seconds) or `init` every second while an episode is loaded
 *  - `play` / `pause` when playback changes without the page asking (notification, lock screen,
 *    headphones unplugged), so the web player stays in sync
 */
@MainThread
class PodcastPlayer(
    private val context: Context,
    private val scope: CoroutineScope
) {

    /** What's loaded, for the native mini-player / now-playing sheet (`null` = nothing). */
    data class NowPlaying(
        val title: String?,
        val show: String?,
        val artworkUri: Uri?,
        val isPlaying: Boolean,
        val positionMs: Long,
        val durationMs: Long,
        val speed: Float
    )

    /** Messages to the page (set by the bridge once the WebView client exists). */
    var sendToWeb: (Map<String, Any>) -> Unit = {}

    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val pendingCommands = mutableListOf<(MediaController) -> Unit>()
    private var tickJob: Job? = null
    private var metadata: MediaMetadata = MediaMetadata.EMPTY

    // playWhenReady the page just asked for; that change isn't echoed back to it
    private var requestedByWeb: Boolean? = null

    private val listener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            val expected = requestedByWeb
            requestedByWeb = null
            if (playWhenReady != expected) {
                sendToWeb(mapOf("action" to if (playWhenReady) "play" else "pause"))
            }
        }

        override fun onEvents(player: Player, events: Player.Events) = updateNowPlaying()

        // Ticks only while audio actually plays; one last tick on pause for the final position
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                startTicks()
            } else {
                stopTicks()
                sendTick()
            }
        }
    }

    // ------------------------------------------------------------------
    // Native controls (mini-player / now-playing sheet)
    // ------------------------------------------------------------------

    /** Reconnects to a podcast that's still playing (e.g. after the activity was recreated). */
    fun connectIfRunning() {
        if (PodcastService.isRunning) connect()
    }

    fun togglePlayPause() = withController { c -> c.playWhenReady = !c.playWhenReady }

    fun seekBy(deltaMs: Long) = withController { c ->
        val duration = c.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
        c.seekTo((c.currentPosition + deltaMs).coerceIn(0, duration))
    }

    fun seekToPosition(positionMs: Long) = withController { c -> c.seekTo(positionMs) }

    fun setSpeed(speed: Float) = withController { c -> c.setPlaybackSpeed(speed) }

    // ------------------------------------------------------------------
    // Commands from the page
    // ------------------------------------------------------------------

    fun load(url: String) = withController { c ->
        if (c.currentMediaItem?.mediaId != url) {
            requestPlayWhenReady(c, false)
            c.setMediaItem(mediaItem(url))
            c.prepare()
        }
    }

    fun play(url: String?, seconds: String?) = withController { c ->
        if (url != null && c.currentMediaItem?.mediaId != url) {
            c.setMediaItem(mediaItem(url))
            c.prepare()
            c.seekTo(0)
        } else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            seconds.toPositionMs()?.let(c::seekTo)
        }
        requestPlayWhenReady(c, true)
    }

    fun pause() = withController { c -> requestPlayWhenReady(c, false) }

    fun seek(seconds: String?) = withController { c -> seconds.toPositionMs()?.let(c::seekTo) }

    fun rate(rate: String?) = withController { c -> rate?.toFloatOrNull()?.let(c::setPlaybackSpeed) }

    fun mute(muted: String?) = withController { c -> c.volume = if (muted.toBoolean()) 0f else 1f }

    fun volume(volume: String?) = withController { c -> volume?.toFloatOrNull()?.let { c.volume = it } }

    /** Title, show and artwork for the notification / lock screen. */
    fun metadata(episodeName: String?, podcastName: String?, imageUrl: String?) {
        metadata = MediaMetadata.Builder()
            .setTitle(episodeName)
            .setArtist(podcastName)
            .setArtworkUri(imageUrl?.takeIf { it.isNotBlank() }?.toUri())
            .build()

        // Update the loaded episode in place (same URI → no playback interruption)
        val c = controller ?: return
        val current = c.currentMediaItem ?: return
        c.replaceMediaItem(c.currentMediaItemIndex, mediaItem(current.mediaId))
    }

    /** The page closed its player (or the user signed out): stop and end the service. */
    fun terminate() {
        controller?.run {
            stop()
            clearMediaItems()
        }
        release()
        context.stopService(Intent(context, PodcastService::class.java))
    }

    /** The native mini-player's close button: also tell the page, so its player stops showing "playing". */
    fun closeFromApp() {
        sendToWeb(mapOf("action" to "pause"))
        terminate()
    }

    /** Video is starting: pause the episode if we're connected (audio focus covers the rest). */
    fun pauseForVideo() {
        controller?.pause()
    }

    /** Disconnects from the service. Playback, if any, continues in the background. */
    fun release() {
        tickJob?.cancel()
        tickJob = null
        pendingCommands.clear()
        controller?.removeListener(listener)
        controllerFuture?.let(MediaController::releaseFuture)
        controllerFuture = null
        controller = null
        requestedByWeb = null
        _nowPlaying.value = null
    }

    private fun updateNowPlaying() {
        val c = controller
        val item = c?.currentMediaItem
        _nowPlaying.value = if (c == null || item == null) {
            null
        } else {
            NowPlaying(
                title = item.mediaMetadata.title?.toString(),
                show = item.mediaMetadata.artist?.toString(),
                artworkUri = item.mediaMetadata.artworkUri,
                isPlaying = c.playWhenReady,
                positionMs = c.currentPosition,
                durationMs = c.duration.takeIf { it != C.TIME_UNSET } ?: 0L,
                speed = c.playbackParameters.speed
            )
        }
    }

    // ------------------------------------------------------------------
    // Internals
    // ------------------------------------------------------------------

    private fun withController(command: (MediaController) -> Unit) {
        val c = controller
        if (c != null) {
            command(c)
        } else {
            pendingCommands += command
            connect()
        }
    }

    private fun connect() {
        if (controllerFuture != null) return

        val token = SessionToken(context, ComponentName(context, PodcastService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future

        future.addListener({
            if (controllerFuture !== future) return@addListener // released meanwhile
            val c = try {
                future.get()
            } catch (e: Exception) {
                Logger.e(LOG_TAG, "Could not connect to PodcastService", e)
                controllerFuture = null
                pendingCommands.clear()
                return@addListener
            }
            controller = c
            c.addListener(listener)
            pendingCommands.toList().forEach { it(c) }
            pendingCommands.clear()
            updateNowPlaying()
            // Ticks run only while playing (onIsPlayingChanged); otherwise report the state once
            if (c.isPlaying) startTicks() else sendTick()
        }, ContextCompat.getMainExecutor(context))
    }

    private fun startTicks() {
        tickJob?.cancel()
        tickJob = scope.launch {
            while (isActive) {
                sendTick()
                delay(AppConfig.PODCAST_TICK_INTERVAL_MS)
            }
        }
    }

    private fun stopTicks() {
        tickJob?.cancel()
        tickJob = null
    }

    private fun sendTick() {
        updateNowPlaying() // position for the native UI
        val c = controller ?: return
        if (c.currentMediaItem == null) return

        val duration = c.duration
        if (duration == C.TIME_UNSET) {
            sendToWeb(mapOf("action" to "init"))
        } else {
            sendToWeb(
                mapOf(
                    "action" to "tick",
                    "duration" to duration / 1000,
                    "currentTime" to c.currentPosition / 1000
                )
            )
        }
    }

    private fun requestPlayWhenReady(c: MediaController, playWhenReady: Boolean) {
        if (c.playWhenReady != playWhenReady) requestedByWeb = playWhenReady
        c.playWhenReady = playWhenReady
    }

    // mediaId carries the URL: unlike the URI it always reaches controllers, and
    // PodcastService turns it back into a playable URI
    private fun mediaItem(url: String) = MediaItem.Builder()
        .setMediaId(url)
        .setUri(url)
        .setMediaMetadata(metadata)
        .build()

    private fun String?.toPositionMs(): Long? =
        this?.toFloatOrNull()?.let { (it * 1000).toLong() }

    private companion object {
        const val LOG_TAG = "PodcastPlayer"
    }
}