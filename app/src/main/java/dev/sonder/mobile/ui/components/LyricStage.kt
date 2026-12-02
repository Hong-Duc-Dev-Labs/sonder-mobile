package dev.sonder.mobile.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sonder.mobile.R
import dev.sonder.mobile.data.LibraryRepository
import dev.sonder.mobile.data.LyricsDto
import dev.sonder.mobile.ui.theme.SonderTokens
import dev.sonder.mobile.ui.theme.rememberReducedMotion
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.sin

/**
 * Synced / plain lyrics stage mirroring Sonder Desktop:
 * - 60/120fps frame-interpolated progress sweep (word-by-word & line-level)
 * - Spring-centered auto-scroll that yields to manual scrolling and resumes gracefully
 * - Atmospheric depth falloff for past and upcoming lines
 * - Interlude breathing dots for breaks > 4s
 */
@Composable
fun LyricStage(
    trackId: Long,
    positionMs: Long,
    repository: LibraryRepository,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
    isPlaying: Boolean = true,
) {
    val reduced = rememberReducedMotion()
    var lyrics by remember(trackId) { mutableStateOf<LyricsDto?>(null) }
    var loading by remember(trackId) { mutableStateOf(true) }

    LaunchedEffect(trackId, repository) {
        loading = true
        lyrics = runCatching { repository.lyrics(trackId) }.getOrNull()
        loading = false
    }

    val data = lyrics
    val timedLines = remember(data) {
        if (data != null && data.synced && data.lines.isNotEmpty()) {
            LyricsTiming.prepareTimedLines(data.lines)
        } else {
            emptyList()
        }
    }

    // Anchor-based 60/120fps clock interpolation between player position ticks.
    var anchorPositionMs by remember(trackId) { mutableLongStateOf(positionMs) }
    var anchorNanos by remember(trackId) { mutableLongStateOf(System.nanoTime()) }
    var smoothPositionMs by remember(trackId) { mutableLongStateOf(positionMs) }

    LaunchedEffect(positionMs, isPlaying, trackId) {
        anchorPositionMs = positionMs
        anchorNanos = System.nanoTime()
        if (!isPlaying || reduced || abs(positionMs - smoothPositionMs) > 350L) {
            smoothPositionMs = positionMs
        }
    }

    LaunchedEffect(trackId, isPlaying, reduced, data?.synced) {
        if (!isPlaying || reduced || data?.synced != true) {
            smoothPositionMs = anchorPositionMs
            return@LaunchedEffect
        }
        while (true) {
            withFrameNanos { now ->
                val elapsedMs = ((now - anchorNanos) / 1_000_000L).coerceIn(0L, 450L)
                smoothPositionMs = anchorPositionMs + elapsedMs
            }
        }
    }

    val activeIndex by remember(timedLines) {
        derivedStateOf {
            if (timedLines.isEmpty()) -1 else LyricsTiming.activeLineIndex(timedLines, smoothPositionMs)
        }
    }

    val listState = rememberLazyListState()
    var userScrolling by remember(trackId) { mutableStateOf(false) }

    LaunchedEffect(listState, trackId) {
        var isDragging = false
        listState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> {
                    isDragging = true
                    userScrolling = true
                }
                is DragInteraction.Stop, is DragInteraction.Cancel -> {
                    isDragging = false
                }
            }
        }
        if (!isDragging && userScrolling) {
            delay(3_500L)
            userScrolling = false
        }
    }

    // Auto-resume sync 3.5s after user stops dragging.
    LaunchedEffect(userScrolling, listState.isScrollInProgress) {
        if (userScrolling && !listState.isScrollInProgress) {
            delay(3_500L)
            userScrolling = false
        }
    }

    LaunchedEffect(activeIndex, reduced, userScrolling) {
        if (activeIndex >= 0 && !userScrolling) {
            val layoutInfo = listState.layoutInfo
            val viewportH = layoutInfo.viewportSize.height
            val activeItemInfo = layoutInfo.visibleItemsInfo.firstOrNull { it.index == activeIndex }
            val estimatedItemH = activeItemInfo?.size ?: (viewportH / 7).coerceAtLeast(48)
            val centerOffset = if (viewportH > 0) {
                -((viewportH - estimatedItemH) / 2).coerceAtLeast(0)
            } else {
                0
            }
            if (reduced) {
                listState.scrollToItem(activeIndex, centerOffset)
            } else {
                listState.animateScrollToItem(activeIndex, centerOffset)
            }
        }
    }

    val seekLabel = stringResource(R.string.lyrics_seek_action)
    val activeLineState = stringResource(R.string.lyrics_active_line)

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when {
            loading -> SonderContainedLoadingIndicator()
            data == null -> Text(
                text = stringResource(R.string.lyrics_not_available),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            data.instrumental -> Text(
                text = stringResource(R.string.lyrics_instrumental),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            data.lines.isEmpty() -> Text(
                text = stringResource(R.string.lyrics_not_available),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val verticalPad = (maxHeight * 0.36f).coerceIn(32.dp, 180.dp)
                Column(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(
                                start = 24.dp,
                                end = 24.dp,
                                top = if (data.synced) verticalPad else 28.dp,
                                bottom = if (data.synced) verticalPad else 28.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            if (data.synced) {
                                itemsIndexed(
                                    items = timedLines,
                                    key = { idx, line -> "${idx}_${line.startMs}" },
                                ) { idx, line ->
                                    SyncedLyricRow(
                                        line = line,
                                        isActive = idx == activeIndex,
                                        distance = if (activeIndex < 0) idx else idx - activeIndex,
                                        positionMsProvider = { smoothPositionMs },
                                        reduced = reduced,
                                        seekLabel = seekLabel,
                                        activeLineState = activeLineState,
                                        onClick = {
                                            userScrolling = false
                                            onSeekTo(line.startMs)
                                        },
                                    )
                                }
                            } else {
                                itemsIndexed(data.lines) { _, line ->
                                    Text(
                                        text = line.text.ifBlank { "···" },
                                        style = MaterialTheme.typography.titleLarge.copy(
                                            fontSize = 19.sp,
                                            lineHeight = 28.sp,
                                            fontWeight = FontWeight.Normal,
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                    )
                                }
                            }
                        }

                        if (data.synced) {
                            val interlude by remember(timedLines) {
                                derivedStateOf {
                                    LyricsTiming.interludeInfo(timedLines, activeIndex, smoothPositionMs)
                                }
                            }
                            androidx.compose.animation.AnimatedVisibility(
                                visible = interlude != null,
                                enter = fadeIn() + scaleIn(initialScale = 0.85f),
                                exit = fadeOut() + scaleOut(targetScale = 0.85f),
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 12.dp),
                            ) {
                                interlude?.let { info ->
                                    InterludeDotsPill(
                                        progressProvider = { info.progressAt(smoothPositionMs) },
                                        timeMsProvider = { smoothPositionMs },
                                        reduced = reduced,
                                    )
                                }
                            }

                            androidx.compose.animation.AnimatedVisibility(
                                visible = userScrolling && activeIndex >= 0,
                                enter = fadeIn() + scaleIn(initialScale = 0.85f),
                                exit = fadeOut() + scaleOut(targetScale = 0.85f),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(end = 16.dp, bottom = 12.dp),
                            ) {
                                FilledTonalIconButton(
                                    onClick = { userScrolling = false },
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.9f),
                                        contentColor = MaterialTheme.colorScheme.primary,
                                    ),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MyLocation,
                                        contentDescription = stringResource(R.string.lyrics_active_line),
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = stringResource(R.string.lyrics_source, data.source),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(bottom = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SyncedLyricRow(
    line: TimedLyricLine,
    isActive: Boolean,
    distance: Int,
    positionMsProvider: () -> Long,
    reduced: Boolean,
    seekLabel: String,
    activeLineState: String,
    onClick: () -> Unit,
) {
    val spatialSpec = remember(reduced) {
        if (reduced) {
            snap<Float>()
        } else {
            spring(
                dampingRatio = 0.85f,
                stiffness = Spring.StiffnessMediumLow,
            )
        }
    }
    val absDist = abs(distance)
    val targetScale = when {
        reduced -> 1f
        isActive -> 1.05f
        absDist == 1 -> 0.97f
        else -> 0.93f
    }
    val targetAlpha = when {
        isActive -> 1f
        distance < 0 && absDist == 1 -> 0.42f
        distance > 0 && absDist == 1 -> 0.60f
        absDist == 2 -> 0.30f
        else -> 0.18f
    }
    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = spatialSpec,
        label = "lyricScale",
    )
    val rowAlpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = spatialSpec,
        label = "lyricAlpha",
    )
    val blurDp = when {
        reduced || isActive || absDist <= 1 -> 0.dp
        absDist == 2 -> 0.8.dp
        else -> 1.6.dp
    }

    val baseStyle = MaterialTheme.typography.titleLarge.copy(
        fontSize = 21.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.SemiBold,
    )
    val glowColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.48f)
    var textLayout by remember(line.text) { mutableStateOf<TextLayoutResult?>(null) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .minimumInteractiveComponentSize()
            .clickable(onClick = onClick)
            .semantics {
                selected = isActive
                if (isActive) stateDescription = activeLineState
                onClick(label = seekLabel, action = null)
            }
            .padding(horizontal = 4.dp, vertical = 6.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0.5f)
                alpha = rowAlpha
            }
            .then(if (blurDp > 0.dp) Modifier.blur(blurDp) else Modifier),
    ) {
        // Base unfilled / inactive text
        Text(
            text = line.text,
            style = baseStyle,
            color = if (isActive) {
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.34f)
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            onTextLayout = { textLayout = it },
            modifier = Modifier.fillMaxWidth(),
        )

        // Bright active running sweep overlay (Draw-phase only, 0 recompositions per frame)
        if (isActive) {
            Text(
                text = line.text,
                style = baseStyle.copy(
                    shadow = if (reduced) null else Shadow(color = glowColor, blurRadius = 16f),
                ),
                color = SonderTokens.Ink,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        if (!reduced) {
                            val layout = textLayout
                            if (layout != null) {
                                val charPos = LyricsTiming.sweepCharPosition(line, positionMsProvider())
                                drawSweepMask(layout = layout, charPos = charPos)
                            }
                        }
                    },
            )
        }
    }
}

private fun DrawScope.drawSweepMask(
    layout: TextLayoutResult,
    charPos: Float,
) {
    val featherPx = 24f
    for (lineIdx in 0 until layout.lineCount) {
        val lineStart = layout.getLineStart(lineIdx)
        val lineEnd = layout.getLineEnd(lineIdx, visibleEnd = true)
        val left = layout.getLineLeft(lineIdx)
        val right = layout.getLineRight(lineIdx)
        val top = layout.getLineTop(lineIdx)
        val bottom = layout.getLineBottom(lineIdx)
        val width = (right - left).coerceAtLeast(0f)
        val height = (bottom - top).coerceAtLeast(0f)
        if (width <= 0f || height <= 0f) continue

        when {
            charPos >= lineEnd -> {
                drawRect(
                    color = Color.White,
                    topLeft = Offset(left, top),
                    size = Size(width, height),
                    blendMode = BlendMode.DstIn,
                )
            }
            charPos <= lineStart -> {
                drawRect(
                    color = Color.Transparent,
                    topLeft = Offset(left, top),
                    size = Size(width, height),
                    blendMode = BlendMode.DstIn,
                )
            }
            else -> {
                val safeLast = (lineEnd - 1).coerceAtLeast(lineStart)
                val floorIdx = charPos.toInt().coerceIn(lineStart, safeLast)
                val frac = (charPos - floorIdx).coerceIn(0f, 1f)
                val charBox = layout.getBoundingBox(floorIdx)
                val sweepX = (charBox.left + charBox.width * frac).coerceIn(left, right)
                val startX = (sweepX - featherPx).coerceAtLeast(left)
                val endX = (sweepX + featherPx).coerceAtMost(right).coerceAtLeast(startX + 1f)
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.White, Color.Transparent),
                        startX = startX,
                        endX = endX,
                    ),
                    topLeft = Offset(left, top),
                    size = Size(width, height),
                    blendMode = BlendMode.DstIn,
                )
            }
        }
    }
}

@Composable
private fun InterludeDotsPill(
    progressProvider: () -> Float,
    timeMsProvider: () -> Long,
    reduced: Boolean,
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(3) { dotIndex ->
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .graphicsLayer {
                            val p = progressProvider()
                            val threshold = dotIndex / 3f
                            val localFill = ((p - threshold) * 3f).coerceIn(0f, 1f)
                            val breath = if (reduced) 1f else 1f + 0.14f * sin(timeMsProvider() / 420.0).toFloat()
                            val s = (0.85f + 0.25f * localFill) * breath
                            scaleX = s
                            scaleY = s
                            alpha = 0.35f + 0.65f * localFill
                        }
                        .clip(CircleShape),
                ) {
                    androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                        drawCircle(color = SonderTokens.Ink)
                    }
                }
            }
        }
    }
}
