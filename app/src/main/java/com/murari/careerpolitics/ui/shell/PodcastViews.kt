package com.murari.careerpolitics.ui.shell

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.murari.careerpolitics.R
import com.murari.careerpolitics.media.PodcastPlayer.NowPlaying
import com.murari.careerpolitics.util.RemoteImages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private val SPEEDS = listOf(0.8f, 1f, 1.25f, 1.5f, 2f)
private val SLEEP_MINUTES = listOf(15, 30, 60)

/** Persistent bar above the bottom navigation while an episode is loaded. */
@Composable
fun MiniPlayer(
    nowPlaying: NowPlaying,
    onTogglePlay: () -> Unit,
    onClose: () -> Unit,
    onExpand: () -> Unit
) {
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column {
            LinearProgressIndicator(
                progress = { nowPlaying.progressFraction() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clickable(onClick = onExpand)
                    .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
            ) {
                Icon(painterResource(R.drawable.ic_podcast), contentDescription = null)
                Column(
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp)
                ) {
                    Text(
                        nowPlaying.title.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    nowPlaying.show?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                PlayPauseButton(nowPlaying.isPlaying, onTogglePlay)
                IconButton(onClick = onClose) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.podcast_close))
                }
            }
        }
    }
}

/** Expanded player: artwork, scrubber, skip, speed and sleep timer. */
@Composable
fun NowPlayingSheet(
    nowPlaying: NowPlaying,
    sleepTimerEndsAt: Long?,
    pauseAtEndOfEpisode: Boolean,
    onTogglePlay: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onSpeed: (Float) -> Unit,
    onSleepTimer: (minutes: Int?) -> Unit,
    onPauseAtEndOfEpisode: (Boolean) -> Unit
) {
    // While dragging, show the drag position instead of the live one
    var dragPosition by remember { mutableStateOf<Float?>(null) }
    val duration = nowPlaying.durationMs.coerceAtLeast(1L).toFloat()

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 16.dp)
    ) {
        Artwork(nowPlaying.artworkUri)
        Spacer(Modifier.height(16.dp))
        Text(
            nowPlaying.title.orEmpty(),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        nowPlaying.show?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Slider(
            value = dragPosition ?: nowPlaying.positionMs.toFloat().coerceIn(0f, duration),
            onValueChange = { dragPosition = it },
            onValueChangeFinished = {
                dragPosition?.let { onSeekTo(it.toLong()) }
                dragPosition = null
            },
            valueRange = 0f..duration,
            enabled = nowPlaying.durationMs > 0,
            modifier = Modifier.fillMaxWidth()
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                formatTime(dragPosition?.toLong() ?: nowPlaying.positionMs),
                style = MaterialTheme.typography.labelSmall
            )
            Text(formatTime(nowPlaying.durationMs), style = MaterialTheme.typography.labelSmall)
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            IconButton(onClick = { onSeekBy(-15_000) }) {
                Icon(painterResource(R.drawable.ic_rewind), stringResource(R.string.podcast_rewind))
            }
            FilledIconButton(onClick = onTogglePlay, modifier = Modifier.size(64.dp)) {
                Icon(
                    painterResource(if (nowPlaying.isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                    stringResource(if (nowPlaying.isPlaying) R.string.podcast_pause else R.string.podcast_play)
                )
            }
            IconButton(onClick = { onSeekBy(30_000) }) {
                Icon(painterResource(R.drawable.ic_forward), stringResource(R.string.podcast_forward))
            }
        }

        Spacer(Modifier.height(12.dp))
        ChipRow(stringResource(R.string.podcast_speed)) {
            SPEEDS.forEach { speed ->
                FilterChip(
                    selected = nowPlaying.speed == speed,
                    onClick = { onSpeed(speed) },
                    label = { Text(formatSpeed(speed)) }
                )
            }
        }

        val remainingMinutes = sleepTimerEndsAt?.let { ((it - System.currentTimeMillis()) / 60_000L + 1).toInt() }
        ChipRow(
            remainingMinutes?.let { stringResource(R.string.podcast_sleep_remaining, it) }
                ?: stringResource(R.string.podcast_sleep_timer)
        ) {
            FilterChip(
                selected = sleepTimerEndsAt == null && !pauseAtEndOfEpisode,
                onClick = {
                    onSleepTimer(null)
                    onPauseAtEndOfEpisode(false)
                },
                label = { Text(stringResource(R.string.podcast_sleep_off)) }
            )
            SLEEP_MINUTES.forEach { minutes ->
                FilterChip(
                    selected = false,
                    onClick = {
                        onPauseAtEndOfEpisode(false)
                        onSleepTimer(minutes)
                    },
                    label = { Text(stringResource(R.string.podcast_sleep_minutes, minutes)) }
                )
            }
            FilterChip(
                selected = pauseAtEndOfEpisode,
                onClick = {
                    onSleepTimer(null)
                    onPauseAtEndOfEpisode(true)
                },
                label = { Text(stringResource(R.string.podcast_sleep_end_of_episode)) }
            )
        }
    }
}

@Composable
private fun PlayPauseButton(isPlaying: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            painterResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
            stringResource(if (isPlaying) R.string.podcast_pause else R.string.podcast_play)
        )
    }
}

@Composable
private fun ChipRow(label: String, chips: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState())
        ) { chips() }
    }
}

@Composable
private fun Artwork(uri: Uri?) {
    val bitmap by produceState<Bitmap?>(initialValue = null, uri) {
        value = uri?.let { loadArtwork(it) }
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(200.dp)
            .clip(RoundedCornerShape(16.dp))
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                image.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(200.dp)
            )
        } else {
            Surface(tonalElevation = 2.dp, modifier = Modifier.size(200.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_podcast), contentDescription = null, modifier = Modifier.width(64.dp))
                }
            }
        }
    }
}

/** Downsampled to roughly the display size; https only (artwork comes from the site). */
private suspend fun loadArtwork(uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
    RemoteImages.load(uri.toString(), maxSizePx = 600)
}

private fun NowPlaying.progressFraction(): Float =
    if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

private fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
    }
}

private fun formatSpeed(speed: Float): String =
    if (speed % 1f == 0f) "${speed.toInt()}×" else "${speed}×"
