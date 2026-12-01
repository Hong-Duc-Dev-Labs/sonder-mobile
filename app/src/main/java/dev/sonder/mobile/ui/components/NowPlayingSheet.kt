package dev.sonder.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.sonder.mobile.R
import dev.sonder.mobile.data.LibraryRepository
import dev.sonder.mobile.playback.PlaybackBackend
import dev.sonder.mobile.playback.PlaybackState
import dev.sonder.mobile.playback.RepeatModeSetting
import dev.sonder.mobile.playback.formatRate
import dev.sonder.mobile.ui.screens.formatDuration
import dev.sonder.mobile.ui.theme.SonderFiguresStyle
import dev.sonder.mobile.ui.theme.SonderTokens

/**
 * Full-screen Now Playing stage with [AmbientBackdrop], [VinylTurntable] (or Cover toggle),
 * [LyricStage], tabular-figure seekbar, format/signal-path badge, and read-only favorite indicator.
 */
@Composable
fun NowPlayingSheet(
    playback: PlaybackState,
    repository: LibraryRepository,
    backend: PlaybackBackend,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = playback.currentTrack ?: return
    var showVinyl by remember { mutableStateOf(true) }
    var showLyrics by remember { mutableStateOf(false) }
    var showSignalPath by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }

    var scrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }

    val durationMs = playback.durationMs.coerceAtLeast(track.durationMs).coerceAtLeast(1L)
    val liveFraction = (playback.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    val sliderFraction = if (scrubbing) scrubFraction else liveFraction
    val displayedPosMs = if (scrubbing) (scrubFraction * durationMs).toLong() else playback.positionMs

    Box(modifier = modifier.fillMaxSize()) {
        AmbientBackdrop(artColors = track.artColors)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.now_playing_close),
                        tint = SonderTokens.Ink,
                    )
                }
                Text(
                    text = stringResource(R.string.now_playing_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = SonderTokens.Ink2,
                )
                IconButton(onClick = { showVinyl = !showVinyl }) {
                    Icon(
                        imageVector = if (showVinyl) Icons.Default.Image else Icons.Default.Album,
                        contentDescription = stringResource(R.string.now_playing_toggle_cover),
                        tint = SonderTokens.Ink,
                    )
                }
            }

            // Stage: VinylTurntable or LyricStage
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                if (showLyrics) {
                    LyricStage(
                        trackId = track.id,
                        positionMs = playback.positionMs,
                        repository = repository,
                        onSeekTo = { backend.seekTo(it) },
                    )
                } else {
                    VinylTurntable(
                        artUrl = repository.artUrl(track.artHash, full = true),
                        isPlaying = playback.isPlaying,
                        progress = liveFraction,
                        showVinyl = showVinyl,
                    )
                }
            }

            // Track metadata + read-only favorite indicator
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = listOfNotNull(track.artist, track.album).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // Read-only favorite badge in v1 (sonder-server is strictly read-only on SQLite).
                    Icon(
                        imageVector = if (track.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = stringResource(
                            if (track.isFavorite) R.string.favorite_marked else R.string.favorite_unmarked,
                        ),
                        tint = if (track.isFavorite) SonderTokens.Ink else SonderTokens.Ink3,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }

                // Format + Signal Path pill
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(SonderTokens.Soft)
                        .border(1.dp, SonderTokens.Hairline, RoundedCornerShape(999.dp))
                        .clickable { showSignalPath = true }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                if (track.isDsd || !playback.signalPath.isBitPerfect) {
                                    SonderTokens.Warn
                                } else {
                                    SonderTokens.Ok
                                },
                            ),
                    )
                    val formatBadge = if (track.isDsd) {
                        stringResource(R.string.dsd_unsupported_badge)
                    } else {
                        val depth = track.bitDepth?.let { "${it}-bit" } ?: "PCM"
                        "${track.format.uppercase()} · $depth / ${formatRate(track.sampleRate)}"
                    }
                    Text(
                        text = formatBadge,
                        style = SonderFiguresStyle.copy(color = SonderTokens.Ink),
                    )
                }

                // SeekBar with tabular-numeral timestamps
                Column {
                    Slider(
                        value = sliderFraction,
                        onValueChange = {
                            scrubbing = true
                            scrubFraction = it
                        },
                        onValueChangeFinished = {
                            backend.seekTo((scrubFraction * durationMs).toLong())
                            scrubbing = false
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = SonderTokens.Ink,
                            activeTrackColor = SonderTokens.Ink,
                            inactiveTrackColor = SonderTokens.Hairline,
                        ),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = formatDuration(displayedPosMs),
                            style = SonderFiguresStyle.copy(color = SonderTokens.Ink2),
                        )
                        Text(
                            text = "-${formatDuration((durationMs - displayedPosMs).coerceAtLeast(0L))}",
                            style = SonderFiguresStyle.copy(color = SonderTokens.Ink2),
                        )
                    }
                }

                // Transport controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { backend.toggleShuffle() }) {
                        Icon(
                            imageVector = Icons.Default.Shuffle,
                            contentDescription = stringResource(R.string.control_shuffle),
                            tint = if (playback.shuffleEnabled) SonderTokens.Ok else SonderTokens.Ink3,
                        )
                    }
                    IconButton(onClick = { backend.previous() }) {
                        Icon(
                            imageVector = Icons.Default.SkipPrevious,
                            contentDescription = stringResource(R.string.control_previous),
                            tint = SonderTokens.Ink,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(SonderTokens.Ink)
                            .clickable { backend.togglePlayPause() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (playback.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = stringResource(
                                if (playback.isPlaying) R.string.control_pause else R.string.control_play,
                            ),
                            tint = SonderTokens.Canvas,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                    IconButton(onClick = { backend.next() }) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = stringResource(R.string.control_next),
                            tint = SonderTokens.Ink,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                    IconButton(onClick = { backend.cycleRepeatMode() }) {
                        Icon(
                            imageVector = if (playback.repeatMode == RepeatModeSetting.One) {
                                Icons.Default.RepeatOne
                            } else {
                                Icons.Default.Repeat
                            },
                            contentDescription = stringResource(R.string.control_repeat),
                            tint = if (playback.repeatMode == RepeatModeSetting.Off) {
                                SonderTokens.Ink3
                            } else {
                                SonderTokens.Ok
                            },
                        )
                    }
                }

                // Bottom utility bar: Lyrics, Signal Path, Queue
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    IconButton(onClick = { showLyrics = !showLyrics }) {
                        Icon(
                            imageVector = Icons.Default.Lyrics,
                            contentDescription = stringResource(R.string.action_lyrics),
                            tint = if (showLyrics) SonderTokens.Ok else SonderTokens.Ink2,
                        )
                    }
                    IconButton(onClick = { showSignalPath = true }) {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = stringResource(R.string.signal_path_title),
                            tint = if (playback.signalPath.isBitPerfect) SonderTokens.Ok else SonderTokens.Ink2,
                        )
                    }
                    IconButton(onClick = { showQueue = true }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                            contentDescription = stringResource(R.string.action_queue),
                            tint = SonderTokens.Ink2,
                        )
                    }
                }
            }
        }

        if (showSignalPath) {
            SignalPathSheet(
                signalPath = playback.signalPath,
                onDismiss = { showSignalPath = false },
            )
        }

        if (showQueue) {
            QueueSheet(
                queue = playback.queue,
                currentIndex = playback.currentIndex,
                onJump = { idx ->
                    backend.jumpToIndex(idx)
                    showQueue = false
                },
                onMove = { from, to -> backend.moveQueueItem(from, to) },
                onRemove = { idx -> backend.removeFromQueue(idx) },
                onDismiss = { showQueue = false },
            )
        }
    }
}
