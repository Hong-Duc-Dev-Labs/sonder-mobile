package dev.sonder.mobile.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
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
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.sonder.mobile.R
import dev.sonder.mobile.data.DesktopConnectionState
import dev.sonder.mobile.data.TrackDto
import dev.sonder.mobile.data.isHiRes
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

/**
 * Material 3 Expressive morphing loading indicator for inline, button, and compact loading states.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SonderLoadingIndicator(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    LoadingIndicator(
        modifier = modifier,
        color = color,
    )
}

/**
 * Material 3 Expressive contained loading indicator for standalone page/sheet/overlay loading
 * states or over artwork and Atmospheric Cosmic Glass backgrounds where a container aids contrast.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SonderContainedLoadingIndicator(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    indicatorColor: Color = MaterialTheme.colorScheme.primary,
) {
    ContainedLoadingIndicator(
        modifier = modifier,
        containerColor = containerColor,
        indicatorColor = indicatorColor,
    )
}

/**
 * Pull-to-refresh container using the Material 3 Expressive [PullToRefreshDefaults.LoadingIndicator]
 * harmonized with Sonder's surface palette.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SonderPullToRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val state = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier,
        state = state,
        indicator = {
            PullToRefreshDefaults.LoadingIndicator(
                state = state,
                isRefreshing = isRefreshing,
                modifier = Modifier.align(Alignment.TopCenter),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                color = MaterialTheme.colorScheme.primary,
            )
        },
        content = content,
    )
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
            SonderContainedLoadingIndicator(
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
    val isHiRes = !isDsd && track.isHiRes()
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

/**
 * Bottom content padding provided by the root scaffold so scrollable screens keep final items
 * unobstructed above the compact floating toolbar and optional MiniPlayer.
 */
val LocalSonderBottomContentPadding = compositionLocalOf { 120.dp }

fun computeBottomContentPadding(
    useNavigationRail: Boolean,
    showFloatingToolbar: Boolean,
    hasMiniPlayer: Boolean,
): Dp {
    if (useNavigationRail || !showFloatingToolbar) return 32.dp
    return if (hasMiniPlayer) 184.dp else 108.dp
}

/**
 * Classic JAS Hi-Res AUDIO two-tone badge:
 * - Compact vertical rectangle (5:6 width-to-height ratio, default 30dp tall)
 * - Thin gold outer border (#E5B800) around a pure black inner frame
 * - Top ~55% warm gold/amber (#ECC114) with subtle curved lower boundary & black bold "Hi-Res"
 * - Bottom ~45% pure black (#000000) with gold uppercase "AUDIO"
 */
@Composable
fun HiResAudioBadge(
    modifier: Modifier = Modifier,
    height: Dp = 30.dp,
) {
    val width = height * (5f / 6f)
    val badgeDescription = stringResource(R.string.hi_res_audio_badge)
    val density = LocalDensity.current
    val hiResFontSize = with(density) { (height * 0.22f).toSp() }
    val audioFontSize = with(density) { (height * 0.16f).toSp() }
    val audioLetterSpacing = with(density) { (height * 0.02f).toSp() }
    val hiResLetterSpacing = with(density) { (-height * 0.008f).toSp() }

    val goldBorder = Color(0xFFE5B800)
    val goldFill = Color(0xFFECC114)
    val goldText = Color(0xFFD9A700)
    val black = Color(0xFF000000)

    Box(
        modifier = modifier
            .size(width = width, height = height)
            .semantics { contentDescription = badgeDescription },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val borderPx = 1.dp.toPx().coerceAtLeast(1f)
            val cornerPx = 1.5.dp.toPx()
            val innerLeft = borderPx
            val innerTop = borderPx
            val innerWidth = (size.width - borderPx * 2f).coerceAtLeast(1f)
            val innerHeight = (size.height - borderPx * 2f).coerceAtLeast(1f)

            drawRoundRect(
                color = goldBorder,
                topLeft = Offset.Zero,
                size = size,
                cornerRadius = CornerRadius(cornerPx, cornerPx),
            )
            drawRect(
                color = black,
                topLeft = Offset(innerLeft, innerTop),
                size = Size(innerWidth, innerHeight),
            )

            val splitY = innerTop + innerHeight * 0.54f
            val curveDip = innerHeight * 0.04f
            val topPath = Path().apply {
                moveTo(innerLeft, innerTop)
                lineTo(innerLeft + innerWidth, innerTop)
                lineTo(innerLeft + innerWidth, splitY)
                quadraticTo(
                    innerLeft + innerWidth / 2f,
                    splitY + curveDip,
                    innerLeft,
                    splitY,
                )
                close()
            }
            drawPath(path = topPath, color = goldFill)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(1.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .weight(0.56f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    text = "Hi-Res",
                    style = TextStyle(
                        color = black,
                        fontSize = hiResFontSize,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.SansSerif,
                        letterSpacing = hiResLetterSpacing,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Box(
                modifier = Modifier
                    .weight(0.44f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    text = "AUDIO",
                    style = TextStyle(
                        color = goldText,
                        fontSize = audioFontSize,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.SansSerif,
                        letterSpacing = audioLetterSpacing,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}
