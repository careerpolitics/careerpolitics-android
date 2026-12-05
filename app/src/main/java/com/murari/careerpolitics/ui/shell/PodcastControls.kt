package com.murari.careerpolitics.ui.shell

import android.app.Activity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.murari.careerpolitics.media.PodcastPlayer
import com.murari.careerpolitics.media.PodcastService
import com.murari.careerpolitics.ui.theme.CareerPoliticsTheme

/** The podcast mini-player above the tabs, and the Now Playing sheet it opens (speed, sleep timer, seeking). */
class PodcastControls(
    private val activity: Activity,
    private val player: PodcastPlayer
) {

    /** [miniPlayer] shows the episode while one is loaded, and nothing otherwise. */
    fun attach(miniPlayer: ComposeView) {
        miniPlayer.setContent {
            CareerPoliticsTheme {
                val nowPlaying by player.nowPlaying.collectAsStateWithLifecycle()
                nowPlaying?.let { current ->
                    MiniPlayer(
                        nowPlaying = current,
                        onTogglePlay = player::togglePlayPause,
                        onClose = player::closeFromApp,
                        onExpand = ::showNowPlayingSheet
                    )
                }
            }
        }
    }

    private fun showNowPlayingSheet() {
        val dialog = BottomSheetDialog(activity)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        dialog.setContentView(ComposeView(activity).apply {
            setContent {
                CareerPoliticsTheme {
                    val nowPlaying by player.nowPlaying.collectAsStateWithLifecycle()
                    val sleepTimerEndsAt by PodcastService.sleepTimerEndsAt.collectAsStateWithLifecycle()
                    val pauseAtEndOfEpisode by PodcastService.pauseAtEndOfEpisode.collectAsStateWithLifecycle()
                    val current = nowPlaying
                    if (current == null) {
                        LaunchedEffect(Unit) { dialog.dismiss() } // episode closed
                    } else {
                        NowPlayingSheet(
                            nowPlaying = current,
                            sleepTimerEndsAt = sleepTimerEndsAt,
                            pauseAtEndOfEpisode = pauseAtEndOfEpisode,
                            onTogglePlay = player::togglePlayPause,
                            onSeekTo = player::seekToPosition,
                            onSeekBy = player::seekBy,
                            onSpeed = player::setSpeed,
                            onSleepTimer = { minutes ->
                                if (minutes == null) PodcastService.cancelSleepTimer()
                                else PodcastService.startSleepTimer(minutes)
                            },
                            onPauseAtEndOfEpisode = PodcastService::setPauseAtEndOfEpisode
                        )
                    }
                }
            }
        })
        dialog.show()
    }
}
