package dev.sonder.mobile.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.sonder.mobile.R
import dev.sonder.mobile.data.DesktopConnectionState
import dev.sonder.mobile.data.TrackDto
import dev.sonder.mobile.playback.formatRate
import dev.sonder.mobile.ui.theme.SonderFiguresStyle

/**
 * Grouped tonal container (`surfaceContainerLow` + `24.dp` M3 large shape) for coherent list sections
 * separated internally by `HorizontalDivider`, avoiding per-row cards.
 */
@Composable
fun SonderGroupedListContainer(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
fun SonderLoadingState(
    modifier: Modifier = Modifier,
    label: String = stringResource(R.string.state_loading),
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp, horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics { contentDescription = label },
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
fun SonderErrorState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = null,
                    )
                    Text(
                        text = stringResource(R.string.state_error_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                )
                FilledTonalButton(
                    onClick = onRetry,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.action_retry))
                }
            }
        }
    }
}

@Composable
fun SonderEmptyState(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 40.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 420.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(56.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if ((actionLabel != null && onAction != null) || (secondaryActionLabel != null && onSecondaryAction != null)) {
                Spacer(Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (secondaryActionLabel != null && onSecondaryAction != null) {
                        FilledTonalButton(
                            onClick = onSecondaryAction,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(secondaryActionLabel)
                        }
                    }
                    if (actionLabel != null && onAction != null) {
                        if (secondaryActionLabel != null && onSecondaryAction != null) {
                            OutlinedButton(
                                onClick = onAction,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(actionLabel)
                            }
                        } else {
                            FilledTonalButton(
                                onClick = onAction,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(actionLabel)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Shared M3 empty state for standalone (unpaired) and disconnected/offline Sonder Desktop states,
 * guiding the user to add a local music folder or configure Settings › Sonder Desktop Connection.
 */
@Composable
fun DesktopUnavailableEmptyState(
    connectionState: DesktopConnectionState,
    standaloneTitle: String,
    standaloneDescription: String,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onAddLocalFolder: (() -> Unit)? = null,
) {
    val serverName = connectionState.config?.serverName.orEmpty()
    val icon: ImageVector
    val title: String
    val description: String

    when {
        !connectionState.isPaired -> {
            icon = Icons.Default.LibraryMusic
            title = standaloneTitle
            description = standaloneDescription
        }
        connectionState.manualDisconnected -> {
            icon = Icons.Default.CloudOff
            title = stringResource(R.string.disconnected_title, serverName)
            description = stringResource(R.string.disconnected_body)
        }
        else -> {
            icon = Icons.Default.CloudOff
            title = stringResource(R.string.offline_title, serverName)
            description = stringResource(R.string.offline_body)
        }
    }

    SonderEmptyState(
        icon = icon,
        title = title,
        description = description,
        actionLabel = stringResource(R.string.action_desktop_connection),
        onAction = onOpenSettings,
        secondaryActionLabel = if (onAddLocalFolder != null) {
            stringResource(R.string.action_add_local_folder)
        } else {
            null
        },
        onSecondaryAction = onAddLocalFolder,
        modifier = modifier,
    )
}

/**
 * Non-interactive semantic audio format badge that scales with `fontScale` and pairs icons with labels
 * for non-color state communication.
 */
@Composable
fun TrackFormatBadge(
    track: TrackDto,
    modifier: Modifier = Modifier,
) {
    val isDsd = track.isDsd
    val isHiRes = !isDsd && (track.sampleRate >= 88_200 || (track.bitDepth ?: 16) > 16)
    val containerColor = if (isDsd) {
        MaterialTheme.colorScheme.tertiaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = if (isDsd) {
        MaterialTheme.colorScheme.onTertiaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraSmall,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (isDsd) {
                Icon(
                    imageVector = Icons.Default.WarningAmber,
                    contentDescription = null,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = stringResource(R.string.dsd_short_badge),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                if (isHiRes) {
                    Icon(
                        imageVector = Icons.Default.HighQuality,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp),
                    )
                }
                Text(
                    text = "${track.format.uppercase()} · ${formatRate(track.sampleRate)}",
                    style = SonderFiguresStyle.merge(MaterialTheme.typography.labelSmall),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Semantic status icon for signal path / playback fidelity so state is never indicated by color alone.
 */
@Composable
fun SignalPathStatusIcon(
    isBitPerfect: Boolean,
    isLossless: Boolean,
    hasWarning: Boolean,
    modifier: Modifier = Modifier,
) {
    val icon: ImageVector
    val tint = when {
        hasWarning -> MaterialTheme.colorScheme.tertiary
        isBitPerfect -> MaterialTheme.colorScheme.secondary
        isLossless -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.85f)
        else -> MaterialTheme.colorScheme.tertiary
    }
    val description = when {
        hasWarning -> stringResource(R.string.status_non_bit_perfect)
        isBitPerfect -> stringResource(R.string.status_bit_perfect)
        isLossless -> stringResource(R.string.status_lossless)
        else -> stringResource(R.string.status_non_bit_perfect)
    }
    icon = when {
        hasWarning -> Icons.Default.WarningAmber
        isBitPerfect -> Icons.Default.Verified
        isLossless -> Icons.Default.GraphicEq
        else -> Icons.Default.WarningAmber
    }

    Icon(
        imageVector = icon,
        contentDescription = description,
        tint = tint,
        modifier = modifier.size(16.dp),
    )
}
