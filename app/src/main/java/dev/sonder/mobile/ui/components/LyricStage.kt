package dev.sonder.mobile.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sonder.mobile.R
import dev.sonder.mobile.data.LibraryRepository
import dev.sonder.mobile.data.LyricsDto
import dev.sonder.mobile.ui.theme.rememberReducedMotion

/**
 * Synced / plain lyrics stage mirroring Sonder Desktop: highlights active LRC line,
 * supports tap-to-seek, and honors Android reduced motion.
 */
@Composable
fun LyricStage(
    trackId: Long,
    positionMs: Long,
    repository: LibraryRepository,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reduced = rememberReducedMotion()
    var lyrics by remember(trackId) { mutableStateOf<LyricsDto?>(null) }
    var loading by remember(trackId) { mutableStateOf(true) }

    LaunchedEffect(trackId, repository) {
        loading = true
        lyrics = runCatching { repository.lyrics(trackId) }.getOrNull()
        loading = false
    }

    val listState = rememberLazyListState()
    val data = lyrics
    val activeIndex = remember(data, positionMs) {
        if (data == null || !data.synced || data.lines.isEmpty()) {
            -1
        } else {
            data.lines.indexOfLast { it.startMs <= positionMs }
        }
    }

    LaunchedEffect(activeIndex, reduced) {
        if (activeIndex >= 0) {
            val target = (activeIndex - 2).coerceAtLeast(0)
            if (reduced) {
                listState.scrollToItem(target)
            } else {
                listState.animateScrollToItem(target)
            }
        }
    }

    val seekLabel = stringResource(R.string.lyrics_seek_action)
    val activeLineState = stringResource(R.string.lyrics_active_line)

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when {
            loading -> CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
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
            else -> Column(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    itemsIndexed(data.lines) { idx, line ->
                        val isActive = idx == activeIndex
                        val color = when {
                            !data.synced -> MaterialTheme.colorScheme.onSurface
                            isActive -> MaterialTheme.colorScheme.onSurface
                            idx < activeIndex -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.62f)
                            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                        }
                        Text(
                            text = line.text.ifBlank { "···" },
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontSize = if (isActive) 22.sp else 18.sp,
                                lineHeight = if (isActive) 30.sp else 26.sp,
                                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = color,
                            modifier = Modifier
                                .fillMaxWidth()
                                .let { m ->
                                    if (data.synced) {
                                        m.minimumInteractiveComponentSize()
                                            .clickable { onSeekTo(line.startMs) }
                                            .semantics {
                                                selected = isActive
                                                if (isActive) stateDescription = activeLineState
                                                onClick(label = seekLabel, action = null)
                                            }
                                    } else {
                                        m
                                    }
                                }
                                .padding(vertical = 6.dp),
                        )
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
