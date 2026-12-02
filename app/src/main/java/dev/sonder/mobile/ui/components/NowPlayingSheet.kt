package dev.sonder.mobile.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Equalizer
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
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import dev.sonder.mobile.ui.theme.SonderMotion
import dev.sonder.mobile.ui.theme.sonderSharedBounds
import dev.sonder.mobile.ui.theme.sonderSharedElement
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.sonder.mobile.R
import dev.sonder.mobile.data.LibraryRepository
import dev.sonder.mobile.data.NowPlayingStyle
import dev.sonder.mobile.data.TrackDto
import dev.sonder.mobile.data.isHiRes
import dev.sonder.mobile.playback.DspSettings
import dev.sonder.mobile.playback.PlaybackBackend
import dev.sonder.mobile.playback.PlaybackState
import dev.sonder.mobile.playback.RepeatModeSetting
import dev.sonder.mobile.playback.SleepTimerOption
import dev.sonder.mobile.playback.SleepTimerState
import dev.sonder.mobile.playback.formatRate
import dev.sonder.mobile.ui.screens.formatDuration
import dev.sonder.mobile.ui.theme.SonderFiguresStyle
import dev.sonder.mobile.ui.theme.SonderTokens
import dev.sonder.mobile.ui.theme.rememberReducedMotion

/**
 * Full-screen Now Playing stage with [AmbientBackdrop], [VinylTurntable] (or Cover toggle),
 * [LyricStage], tabular-figure seekbar, semantic Signal Path chip, M3 Expressive transport,
 * and adaptive side-by-side layout on wide/landscape windows.
 */
@Composable
fun NowPlayingSheet(
    playback: PlaybackState,
    repository: LibraryRepository,
    backend: PlaybackBackend,
    onDismiss: () -> Unit,
    onUpdateDspSettings: (DspSettings) -> Unit = { backend.setDspSettings(it) },
    nowPlayingStyle: NowPlayingStyle = NowPlayingStyle.VinylTurntable,
    onNowPlayingStyleChange: ((NowPlayingStyle) -> Unit)? = null,
    fogBackdropEnabled: Boolean = true,
    onToggleFavorite: ((TrackDto) -> Unit)? = null,
    onSaveQueueAsPlaylist: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val track = playback.currentTrack ?: return
    val reduced = rememberReducedMotion()
    var showVinyl by remember(nowPlayingStyle) {
        mutableStateOf(nowPlayingStyle == NowPlayingStyle.VinylTurntable)
    }
    LaunchedEffect(nowPlayingStyle) {
        showVinyl = nowPlayingStyle == NowPlayingStyle.VinylTurntable
    }
    var showLyrics by remember { mutableStateOf(false) }
    var showSignalPath by remember { mutableStateOf(false) }
    var showDsp by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var showSleepTimer by remember { mutableStateOf(false) }

    var scrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }

    val durationMs = playback.durationMs.coerceAtLeast(track.durationMs).coerceAtLeast(1L)
    val liveFraction = (playback.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    val sliderFraction = if (scrubbing) scrubFraction else liveFraction
    val displayedPosMs = if (scrubbing) (scrubFraction * durationMs).toLong() else playback.positionMs

    val playCornerRadius by animateDpAsState(
        targetValue = if (playback.isPlaying) 18.dp else 34.dp,
        animationSpec = if (reduced) {
            snap()
        } else {
            spring(
                dampingRatio = SonderTokens.SpringDampingRatio,
                stiffness = SonderTokens.SpringStiffness,
            )
        },
        label = "expressivePlayCorner",
    )

    val scope = rememberCoroutineScope()
    val dragOffsetY = remember { Animatable(0f) }
    val dismissThresholdPx = with(LocalDensity.current) { 120.dp.toPx() }
    val dragState = rememberDraggableState { delta ->
        scope.launch {
            dragOffsetY.snapTo((dragOffsetY.value + delta).coerceAtLeast(0f))
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .sonderSharedBounds(key = "now_playing_container_${track.id}")
            .graphicsLayer {
                translationY = dragOffsetY.value
            }
            .draggable(
                orientation = Orientation.Vertical,
                state = dragState,
                onDragStopped = { velocity ->
                    if (dragOffsetY.value > dismissThresholdPx || velocity > 900f) {
                        onDismiss()
                    } else {
                        scope.launch {
                            dragOffsetY.animateTo(
                                targetValue = 0f,
                                animationSpec = if (reduced) {
                                    snap()
                                } else {
                                    spring(
                                        dampingRatio = SonderMotion.MorphSpatialDamping,
                                        stiffness = SonderMotion.MorphSpatialStiffness,
                                    )
                                },
                            )
                        }
                    }
                },
            ),
    ) {
        if (fogBackdropEnabled) {
            AmbientBackdrop(
                artColors = track.artColors,
                isPlaying = playback.isPlaying,
                strength = 0.92f,
            )
        } else {
            Box(modifier = Modifier.fillMaxSize().background(SonderTokens.Canvas))
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            val isSideBySide = maxWidth >= 600.dp && maxWidth > maxHeight

            if (isSideBySide) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.Center,
                    ) {
                        StageContent(
                            showLyrics = showLyrics,
                            showVinyl = showVinyl,
                            track = track,
                            playback = playback,
                            sliderFraction = sliderFraction,
                            durationMs = durationMs,
                            repository = repository,
                            backend = backend,
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .widthIn(max = 520.dp)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        NowPlayingTopBar(
                            showVinyl = showVinyl,
                            onDismiss = onDismiss,
                            onToggleVinyl = { next ->
                                showVinyl = next
                                onNowPlayingStyleChange?.invoke(
                                    if (next) NowPlayingStyle.VinylTurntable else NowPlayingStyle.AlbumCover,
                                )
                            },
                        )

                        NowPlayingControlsPanel(
                            track = track,
                            playback = playback,
                            sliderFraction = sliderFraction,
                            displayedPosMs = displayedPosMs,
                            durationMs = durationMs,
                            playCornerRadius = playCornerRadius,
                            showLyrics = showLyrics,
                            showVinyl = showVinyl,
                            onToggleLyrics = { showLyrics = it },
                            onOpenSignalPath = { showSignalPath = true },
                            onOpenDsp = { showDsp = true },
                            onOpenSleepTimer = { showSleepTimer = true },
                            onOpenQueue = { showQueue = true },
                            onToggleFavorite = onToggleFavorite?.let { cb -> { cb(track) } },
                            onSeekFraction = { target ->
                                backend.seekTo((target * durationMs).toLong())
                                scrubbing = false
                            },
                            onScrubbingChange = { active, target ->
                                scrubbing = active
                                if (active) scrubFraction = target
                            },
                            backend = backend,
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    NowPlayingTopBar(
                        showVinyl = showVinyl,
                        onDismiss = onDismiss,
                        onToggleVinyl = { next ->
                            showVinyl = next
                            onNowPlayingStyleChange?.invoke(
                                if (next) NowPlayingStyle.VinylTurntable else NowPlayingStyle.AlbumCover,
                            )
                        },
                        modifier = Modifier.widthIn(max = 600.dp),
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        StageContent(
                            showLyrics = showLyrics,
                            showVinyl = showVinyl,
                            track = track,
                            playback = playback,
                            sliderFraction = sliderFraction,
                            durationMs = durationMs,
                            repository = repository,
                            backend = backend,
                        )
                    }

                    NowPlayingControlsPanel(
                        track = track,
                        playback = playback,
                        sliderFraction = sliderFraction,
                        displayedPosMs = displayedPosMs,
                        durationMs = durationMs,
                        playCornerRadius = playCornerRadius,
                        showLyrics = showLyrics,
                        showVinyl = showVinyl,
                        onToggleLyrics = { showLyrics = it },
                        onOpenSignalPath = { showSignalPath = true },
                        onOpenDsp = { showDsp = true },
                        onOpenSleepTimer = { showSleepTimer = true },
                        onOpenQueue = { showQueue = true },
                        onToggleFavorite = onToggleFavorite?.let { cb -> { cb(track) } },
                        onSeekFraction = { target ->
                            backend.seekTo((target * durationMs).toLong())
                            scrubbing = false
                        },
                        onScrubbingChange = { active, target ->
                            scrubbing = active
                            if (active) scrubFraction = target
                        },
                        backend = backend,
                        modifier = Modifier.widthIn(max = 600.dp),
                    )
                }
            }
        }

        if (showSignalPath) {
            SignalPathSheet(
                signalPath = playback.signalPath,
                availableOutputs = playback.availableOutputs,
                selectedOutputId = playback.selectedOutputId,
                activeOutput = playback.activeOutput,
                usbDirectEnabled = playback.usbDirectEnabled,
                usbDirectPermissionNeeded = playback.usbDirectPermissionNeeded,
                usbDirectDacName = playback.usbDirectDacName,
                onToggleUsbDirect = { enabled -> backend.setUsbDirectEnabled(enabled) },
                onRequestUsbPermission = { backend.requestUsbDirectPermission() },
                onSelectOutput = { backend.selectAudioOutput(it) },
                onDismiss = { showSignalPath = false },
            )
        }

        if (showDsp) {
            DspSheet(
                settings = playback.dspSettings,
                onUpdateSettings = onUpdateDspSettings,
                onDismiss = { showDsp = false },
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
                onShuffleQueue = { backend.shuffleQueue() },
                onClearQueue = { backend.clearQueue() },
                onSaveAsPlaylist = onSaveQueueAsPlaylist,
                onDismiss = { showQueue = false },
            )
        }

        if (showSleepTimer) {
            SleepTimerSheet(
                sleepTimer = playback.sleepTimer,
                onSelectOption = { option ->
                    backend.setSleepTimer(option)
                    showSleepTimer = false
                },
                onDismiss = { showSleepTimer = false },
            )
        }
    }
}

@Composable
private fun NowPlayingTopBar(
    showVinyl: Boolean,
    onDismiss: () -> Unit,
    onToggleVinyl: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val modeDesc = stringResource(
        if (showVinyl) R.string.now_playing_mode_vinyl else R.string.now_playing_mode_cover,
    )
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilledTonalIconButton(
            onClick = onDismiss,
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ),
        ) {
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = stringResource(R.string.now_playing_close),
            )
        }
        Text(
            text = stringResource(R.string.now_playing_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        IconToggleButton(
            checked = showVinyl,
            onCheckedChange = onToggleVinyl,
            modifier = Modifier.semantics { stateDescription = modeDesc },
        ) {
            Icon(
                imageVector = if (showVinyl) Icons.Default.Image else Icons.Default.Album,
                contentDescription = stringResource(R.string.now_playing_toggle_cover),
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun StageContent(
    showLyrics: Boolean,
    showVinyl: Boolean,
    track: TrackDto,
    playback: PlaybackState,
    sliderFraction: Float,
    durationMs: Long,
    repository: LibraryRepository,
    backend: PlaybackBackend,
) {
    val reduced = rememberReducedMotion()
    AnimatedContent(
        targetState = showLyrics,
        transitionSpec = {
            if (reduced) {
                EnterTransition.None togetherWith ExitTransition.None
            } else {
                val springSpec = spring<Float>(
                    dampingRatio = SonderMotion.MorphSpatialDamping,
                    stiffness = SonderMotion.MorphSpatialStiffness,
                )
                (fadeIn(springSpec) + scaleIn(initialScale = 0.94f, animationSpec = springSpec)) togetherWith
                    (fadeOut(springSpec) + scaleOut(targetScale = 0.96f, animationSpec = springSpec))
            } using SizeTransform(clip = false)
        },
        label = "nowPlayingStageMorph",
    ) { lyricsVisible ->
        if (lyricsVisible) {
            LyricStage(
                trackId = track.id,
                positionMs = playback.positionMs,
                isPlaying = playback.isPlaying,
                repository = repository,
                onSeekTo = { backend.seekTo(it) },
            )
        } else {
            VinylTurntable(
                artUrl = repository.artUrl(track.artHash, full = true),
                isPlaying = playback.isPlaying,
                progress = sliderFraction,
                showVinyl = showVinyl,
                isHiRes = track.isHiRes(),
                albumTitle = track.album,
                durationMs = durationMs,
                onSeekFraction = { fraction ->
                    backend.seekTo((fraction * durationMs).toLong())
                },
                modifier = Modifier.sonderSharedElement(
                    key = "now_playing_art_${track.id}",
                    zIndexInOverlay = 1f,
                ),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NowPlayingControlsPanel(
    track: TrackDto,
    playback: PlaybackState,
    sliderFraction: Float,
    displayedPosMs: Long,
    durationMs: Long,
    playCornerRadius: Dp,
    showLyrics: Boolean,
    showVinyl: Boolean,
    onToggleLyrics: (Boolean) -> Unit,
    onOpenSignalPath: () -> Unit,
    onOpenDsp: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenQueue: () -> Unit,
    onToggleFavorite: (() -> Unit)?,
    onSeekFraction: (Float) -> Unit,
    onScrubbingChange: (Boolean, Float) -> Unit,
    backend: PlaybackBackend,
    modifier: Modifier = Modifier,
) {
    val onState = stringResource(R.string.toggle_state_on)
    val offState = stringResource(R.string.toggle_state_off)
    val repeatState = when (playback.repeatMode) {
        RepeatModeSetting.Off -> stringResource(R.string.repeat_off)
        RepeatModeSetting.All -> stringResource(R.string.repeat_all)
        RepeatModeSetting.One -> stringResource(R.string.repeat_one)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.sonderSharedBounds(
                        key = "now_playing_title_${track.id}",
                        zIndexInOverlay = 1f,
                    ),
                )
                Text(
                    text = listOfNotNull(track.artist, track.album).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onToggleFavorite != null) {
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        imageVector = if (track.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = stringResource(
                            if (track.isFavorite) R.string.favorite_remove else R.string.favorite_add,
                        ),
                        tint = if (track.isFavorite) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            } else {
                Icon(
                    imageVector = if (track.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = stringResource(
                        if (track.isFavorite) R.string.favorite_marked else R.string.favorite_unmarked,
                    ),
                    tint = if (track.isFavorite) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
        }

        val formatBadge = if (track.isDsd) {
            stringResource(R.string.dsd_unsupported_badge)
        } else {
            val depth = track.bitDepth?.let { "${it}-bit" } ?: "PCM"
            "${track.format.uppercase()} · $depth / ${formatRate(track.sampleRate)}"
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            AssistChip(
                onClick = onOpenSignalPath,
                label = {
                    Text(
                        text = formatBadge,
                        style = SonderFiguresStyle.merge(MaterialTheme.typography.labelMedium),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                },
                leadingIcon = {
                    SignalPathStatusIcon(
                        isBitPerfect = playback.signalPath.isBitPerfect,
                        isLossless = playback.signalPath.isLossless,
                        hasWarning = track.isDsd || !playback.signalPath.isBitPerfect,
                    )
                },
                shape = CircleShape,
                colors = AssistChipDefaults.assistChipColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                    labelColor = MaterialTheme.colorScheme.onSurface,
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            )
            if (track.isHiRes() && (showVinyl || showLyrics)) {
                HiResAudioBadge(height = 24.dp)
            }
            if (playback.sleepTimer.isActive) {
                val timerLabel = if (playback.sleepTimer.option == SleepTimerOption.EndOfTrack) {
                    stringResource(R.string.sleep_timer_end_of_track_short)
                } else {
                    formatDuration(playback.sleepTimer.remainingMs)
                }
                AssistChip(
                    onClick = onOpenSleepTimer,
                    label = {
                        Text(
                            text = timerLabel,
                            style = SonderFiguresStyle.merge(MaterialTheme.typography.labelMedium),
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Bedtime,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    shape = CircleShape,
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                        labelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                )
            }
        }

        if (playback.errorMessage != null) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.WarningAmber,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = playback.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Column {
            WavySeekBar(
                fraction = sliderFraction,
                isPlaying = playback.isPlaying,
                activeColor = MaterialTheme.colorScheme.primary,
                inactiveColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                thumbColor = MaterialTheme.colorScheme.primary,
                onSeekFraction = onSeekFraction,
                onScrubbingChange = onScrubbingChange,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = formatDuration(displayedPosMs),
                    style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "-${formatDuration((durationMs - displayedPosMs).coerceAtLeast(0L))}",
                    style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // M3 Expressive transport cluster
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconToggleButton(
                checked = playback.shuffleEnabled,
                onCheckedChange = { backend.toggleShuffle() },
                modifier = Modifier.semantics {
                    stateDescription = if (playback.shuffleEnabled) onState else offState
                },
            ) {
                Icon(
                    imageVector = Icons.Default.Shuffle,
                    contentDescription = stringResource(R.string.control_shuffle),
                    tint = if (playback.shuffleEnabled) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            FilledTonalIconButton(
                onClick = { backend.previous() },
                modifier = Modifier.size(48.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
            ) {
                Icon(
                    imageVector = Icons.Default.SkipPrevious,
                    contentDescription = stringResource(R.string.control_previous),
                    modifier = Modifier.size(28.dp),
                )
            }
            FilledIconButton(
                onClick = { backend.togglePlayPause() },
                modifier = Modifier.size(68.dp),
                shape = RoundedCornerShape(playCornerRadius),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Icon(
                    imageVector = if (playback.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = stringResource(
                        if (playback.isPlaying) R.string.control_pause else R.string.control_play,
                    ),
                    modifier = Modifier.size(34.dp),
                )
            }
            FilledTonalIconButton(
                onClick = { backend.next() },
                modifier = Modifier.size(48.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
            ) {
                Icon(
                    imageVector = Icons.Default.SkipNext,
                    contentDescription = stringResource(R.string.control_next),
                    modifier = Modifier.size(28.dp),
                )
            }
            IconToggleButton(
                checked = playback.repeatMode != RepeatModeSetting.Off,
                onCheckedChange = { backend.cycleRepeatMode() },
                modifier = Modifier.semantics { stateDescription = repeatState },
            ) {
                Icon(
                    imageVector = if (playback.repeatMode == RepeatModeSetting.One) {
                        Icons.Default.RepeatOne
                    } else {
                        Icons.Default.Repeat
                    },
                    contentDescription = stringResource(R.string.control_repeat),
                    tint = if (playback.repeatMode == RepeatModeSetting.Off) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.secondary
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
            IconToggleButton(
                checked = showLyrics,
                onCheckedChange = onToggleLyrics,
                modifier = Modifier.semantics {
                    stateDescription = if (showLyrics) onState else offState
                },
            ) {
                Icon(
                    imageVector = Icons.Default.Lyrics,
                    contentDescription = stringResource(R.string.action_lyrics),
                    tint = if (showLyrics) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            FilledTonalIconButton(
                onClick = onOpenSignalPath,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
                    contentColor = if (playback.signalPath.isBitPerfect) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                ),
            ) {
                Icon(
                    imageVector = Icons.Default.GraphicEq,
                    contentDescription = stringResource(R.string.signal_path_title),
                )
            }
            FilledTonalIconButton(
                onClick = onOpenDsp,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
                    contentColor = if (playback.dspSettings.isEffectivelyActive()) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                ),
            ) {
                Icon(
                    imageVector = Icons.Default.Equalizer,
                    contentDescription = stringResource(R.string.dsp_title),
                )
            }
            FilledTonalIconButton(
                onClick = onOpenSleepTimer,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
                    contentColor = if (playback.sleepTimer.isActive) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                ),
            ) {
                Icon(
                    imageVector = Icons.Default.Bedtime,
                    contentDescription = stringResource(R.string.sleep_timer_title),
                )
            }
            FilledTonalIconButton(
                onClick = onOpenQueue,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                    contentDescription = stringResource(R.string.action_queue),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SleepTimerSheet(
    sleepTimer: SleepTimerState,
    onSelectOption: (SleepTimerOption) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.onSurfaceVariant) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(R.string.sleep_timer_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            if (sleepTimer.isActive) {
                val activeText = if (sleepTimer.option == SleepTimerOption.EndOfTrack) {
                    stringResource(R.string.sleep_timer_active_end_of_track)
                } else {
                    stringResource(R.string.sleep_timer_active_remaining, formatDuration(sleepTimer.remainingMs))
                }
                Text(
                    text = activeText,
                    style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                )
            }
            Spacer(Modifier.size(4.dp))
            SleepTimerOption.entries.forEachIndexed { idx, option ->
                val selected = sleepTimer.option == option
                val label = when (option) {
                    SleepTimerOption.Off -> stringResource(R.string.sleep_timer_off)
                    SleepTimerOption.Min15 -> stringResource(R.string.sleep_timer_minutes, 15)
                    SleepTimerOption.Min30 -> stringResource(R.string.sleep_timer_minutes, 30)
                    SleepTimerOption.Min45 -> stringResource(R.string.sleep_timer_minutes, 45)
                    SleepTimerOption.Min60 -> stringResource(R.string.sleep_timer_minutes, 60)
                    SleepTimerOption.EndOfTrack -> stringResource(R.string.sleep_timer_end_of_track)
                }
                ListItem(
                    modifier = Modifier.clickable { onSelectOption(option) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = {
                        Text(
                            text = label,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    },
                    trailingContent = if (selected) {
                        {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    } else {
                        null
                    },
                )
                if (idx < SleepTimerOption.entries.lastIndex) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
        }
    }
}
