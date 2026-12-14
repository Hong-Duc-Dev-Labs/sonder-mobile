package dev.sonder.mobile.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.sonder.mobile.R
import dev.sonder.mobile.data.AppLanguage
import dev.sonder.mobile.data.AppPreferences
import dev.sonder.mobile.data.DesktopConnectionReducer
import dev.sonder.mobile.data.DesktopConnectionState
import dev.sonder.mobile.data.DesktopReachability
import dev.sonder.mobile.data.NowPlayingStyle
import dev.sonder.mobile.data.local.LibrarySourceMode
import dev.sonder.mobile.data.local.LocalRootEntity
import dev.sonder.mobile.data.local.ScanProgressState
import dev.sonder.mobile.data.update.AppUpdater
import dev.sonder.mobile.data.update.GITHUB_RELEASES_PAGE_URL
import dev.sonder.mobile.data.update.GitHubRelease
import dev.sonder.mobile.data.update.GitHubUpdateChecker
import dev.sonder.mobile.data.update.InstallLaunchResult
import dev.sonder.mobile.data.update.UpdateCheckResult
import dev.sonder.mobile.data.update.UpdateError
import dev.sonder.mobile.playback.DspSettings
import dev.sonder.mobile.playback.PlaybackState
import dev.sonder.mobile.ui.components.AudioOutputSwitcherList
import dev.sonder.mobile.ui.components.DspSheet
import dev.sonder.mobile.ui.components.LocalSonderBottomContentPadding
import dev.sonder.mobile.ui.components.SonderGroupedListContainer
import dev.sonder.mobile.ui.components.SonderLoadingIndicator
import dev.sonder.mobile.ui.components.UsbDirectModeCard
import dev.sonder.mobile.ui.components.WavyLinearProgress
import dev.sonder.mobile.ui.theme.SonderFiguresStyle
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

private const val SONDER_DESKTOP_RELEASES_URL =
    "https://github.com/Hong-Duc-Dev-Labs/sonder/releases"

private fun openExternalUrl(context: Context, url: String, errorMessage: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(context, errorMessage, Toast.LENGTH_SHORT).show()
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    connectionState: DesktopConnectionState,
    playbackState: PlaybackState = PlaybackState(),
    appVersion: String,
    onOpenPairing: () -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onForgetServer: () -> Unit,
    onSelectAudioOutput: (Int?) -> Unit = {},
    onOpenDacControls: () -> Unit = {},
    usbDirectEnabled: Boolean = playbackState.usbDirectEnabled,
    onToggleUsbDirect: (Boolean) -> Unit = {},
    onRequestUsbPermission: () -> Unit = {},
    dspSettings: DspSettings = playbackState.dspSettings,
    onUpdateDspSettings: (DspSettings) -> Unit = {},
    modifier: Modifier = Modifier,
    localRoots: List<LocalRootEntity> = emptyList(),
    localAlbumCount: Int = 0,
    localTrackCount: Int = 0,
    scanProgress: ScanProgressState = ScanProgressState.Idle,
    sourceMode: LibrarySourceMode = LibrarySourceMode.Auto,
    onSourceModeChange: (LibrarySourceMode) -> Unit = {},
    onAddLocalFolder: () -> Unit = {},
    onScanMediaStore: () -> Unit = {},
    onRescanLocal: () -> Unit = {},
    onRemoveLocalRoot: (Long) -> Unit = {},
    appPreferences: AppPreferences = AppPreferences(),
    onNowPlayingStyleChange: (NowPlayingStyle) -> Unit = {},
    onFogBackdropToggle: (Boolean) -> Unit = {},
    onLanguageChange: (AppLanguage) -> Unit = {},
    onOpenHistoryStats: () -> Unit = {},
) {
    val context = LocalContext.current
    val openUrlErrorText = stringResource(R.string.settings_open_url_error)
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var showForgetDialog by remember { mutableStateOf(false) }
    var showDspSheet by remember { mutableStateOf(false) }
    val pairedConfig = connectionState.config

    if (showDspSheet) {
        DspSheet(
            settings = dspSettings,
            onUpdateSettings = onUpdateDspSettings,
            onDismiss = { showDspSheet = false },
        )
    }

    if (showForgetDialog && pairedConfig != null) {
        AlertDialog(
            onDismissRequest = { showForgetDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            title = { Text(stringResource(R.string.forget_dialog_title, pairedConfig.serverName)) },
            text = { Text(stringResource(R.string.forget_dialog_body)) },
            confirmButton = {
                FilledTonalButton(
                    onClick = {
                        showForgetDialog = false
                        onForgetServer()
                    },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                ) {
                    Text(stringResource(R.string.settings_action_forget))
                }
            },
            dismissButton = {
                TextButton(onClick = { showForgetDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    text = stringResource(R.string.nav_settings),
                    style = MaterialTheme.typography.headlineMedium,
                )
            },
            scrollBehavior = scrollBehavior,
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f),
                titleContentColor = MaterialTheme.colorScheme.onSurface,
            ),
            windowInsets = WindowInsets(0),
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 840.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = LocalSonderBottomContentPadding.current),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                item {
                    LocalLibrarySettingsSection(
                        localRoots = localRoots,
                        localAlbumCount = localAlbumCount,
                        localTrackCount = localTrackCount,
                        scanProgress = scanProgress,
                        sourceMode = sourceMode,
                        isDesktopPaired = pairedConfig != null,
                        onSourceModeChange = onSourceModeChange,
                        onAddLocalFolder = onAddLocalFolder,
                        onScanMediaStore = onScanMediaStore,
                        onRescanLocal = onRescanLocal,
                        onRemoveLocalRoot = onRemoveLocalRoot,
                    )
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = stringResource(R.string.settings_section_desktop),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        SonderGroupedListContainer {
                            val statusLabel = when {
                                pairedConfig == null -> stringResource(R.string.status_not_paired)
                                connectionState.isChecking -> stringResource(R.string.status_connecting)
                                connectionState.isConnected -> stringResource(R.string.status_connected)
                                else -> stringResource(R.string.status_disconnected)
                            }
                            val statusColor = when {
                                pairedConfig == null -> MaterialTheme.colorScheme.onSurfaceVariant
                                connectionState.isChecking -> MaterialTheme.colorScheme.primary
                                connectionState.isConnected -> MaterialTheme.colorScheme.secondary
                                else -> MaterialTheme.colorScheme.tertiary
                            }

                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                leadingContent = {
                                    when {
                                        pairedConfig == null -> Icon(
                                            imageVector = Icons.Default.Computer,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        connectionState.isChecking -> SonderLoadingIndicator(
                                            modifier = Modifier.size(22.dp),
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                        connectionState.isConnected -> Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary,
                                        )
                                        else -> Icon(
                                            imageVector = Icons.Default.CloudOff,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.tertiary,
                                        )
                                    }
                                },
                                overlineContent = {
                                    Text(
                                        text = statusLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = statusColor,
                                    )
                                },
                                headlineContent = {
                                    Text(
                                        text = pairedConfig?.serverName
                                            ?: stringResource(R.string.settings_desktop_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                supportingContent = {
                                    if (pairedConfig == null) {
                                        Text(
                                            text = stringResource(R.string.settings_desktop_not_paired_body),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    } else {
                                        val suffix = when {
                                            connectionState.isConnected ->
                                                connectionState.health?.version?.let { " · v$it" }.orEmpty()
                                            !connectionState.manualDisconnected &&
                                                connectionState.reachability == DesktopReachability.Disconnected ->
                                                " · ${stringResource(R.string.settings_desktop_unreachable)}"
                                            else -> ""
                                        }
                                        Text(
                                            text = "${pairedConfig.host}:${pairedConfig.port}$suffix",
                                            style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                },
                            )

                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )

                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (pairedConfig == null) {
                                    Button(
                                        onClick = onOpenPairing,
                                        modifier = Modifier.heightIn(min = 48.dp),
                                        shape = MaterialTheme.shapes.small,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.QrCodeScanner,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.size(8.dp))
                                        Text(stringResource(R.string.settings_action_pair_connect))
                                    }
                                } else {
                                    if (connectionState.isConnected) {
                                        FilledTonalButton(
                                            onClick = onDisconnect,
                                            modifier = Modifier.heightIn(min = 48.dp),
                                            shape = MaterialTheme.shapes.small,
                                        ) {
                                            Text(stringResource(R.string.action_disconnect))
                                        }
                                    } else {
                                        Button(
                                            onClick = onConnect,
                                            enabled = !connectionState.isChecking,
                                            modifier = Modifier.heightIn(min = 48.dp),
                                            shape = MaterialTheme.shapes.small,
                                        ) {
                                            Text(stringResource(R.string.settings_action_connect))
                                        }
                                    }

                                    OutlinedButton(
                                        onClick = onOpenPairing,
                                        modifier = Modifier.heightIn(min = 48.dp),
                                        shape = MaterialTheme.shapes.small,
                                    ) {
                                        Text(stringResource(R.string.settings_action_repair))
                                    }

                                    TextButton(
                                        onClick = { showForgetDialog = true },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                        colors = ButtonDefaults.textButtonColors(
                                            contentColor = MaterialTheme.colorScheme.error,
                                        ),
                                    ) {
                                        Text(stringResource(R.string.settings_action_forget))
                                    }
                                }
                            }

                            if (pairedConfig != null) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                                ListItem(
                                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                    leadingContent = {
                                        Icon(
                                            imageVector = Icons.Default.VerifiedUser,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary,
                                        )
                                    },
                                    headlineContent = {
                                        Text(
                                            text = stringResource(R.string.settings_tls_pin_title),
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                    },
                                    supportingContent = {
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = DesktopConnectionReducer.formatFingerprintPreview(
                                                    pairedConfig.fingerprint,
                                                ),
                                                style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            Text(
                                                text = stringResource(R.string.settings_tls_pin_keystore),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    },
                                )
                            }

                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                            ListItem(
                                modifier = Modifier.clickable {
                                    openExternalUrl(
                                        context = context,
                                        url = SONDER_DESKTOP_RELEASES_URL,
                                        errorMessage = openUrlErrorText,
                                    )
                                },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                leadingContent = {
                                    Icon(
                                        imageVector = Icons.Default.Download,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                },
                                headlineContent = {
                                    Text(
                                        text = stringResource(R.string.settings_desktop_download_title),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                },
                                supportingContent = {
                                    Text(
                                        text = stringResource(R.string.settings_desktop_download_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                                trailingContent = {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                            )
                        }
                    }
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val usbDac = playbackState.availableOutputs.firstOrNull { it.isUsbDac }
                        Text(
                            text = stringResource(R.string.audio_output_section_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (usbDac != null) {
                            Text(
                                text = stringResource(R.string.audio_output_usb_detected, usbDac.name),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                        UsbDirectModeCard(
                            enabled = usbDirectEnabled,
                            permissionNeeded = playbackState.usbDirectPermissionNeeded,
                            dacName = playbackState.usbDirectDacName ?: usbDac?.name,
                            onToggle = onToggleUsbDirect,
                            onRequestPermission = onRequestUsbPermission,
                        )
                        AudioOutputSwitcherList(
                            availableOutputs = playbackState.availableOutputs,
                            selectedOutputId = playbackState.selectedOutputId,
                            activeOutput = playbackState.activeOutput,
                            onSelectOutput = onSelectAudioOutput,
                        )
                        SonderGroupedListContainer {
                            ListItem(
                                modifier = Modifier.clickable { onOpenDacControls() },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                leadingContent = {
                                    Icon(
                                        imageVector = Icons.Default.Tune,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                    )
                                },
                                headlineContent = {
                                    Text(
                                        text = stringResource(R.string.dac_settings_row_title),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                },
                                supportingContent = {
                                    Text(
                                        text = usbDac?.let {
                                            stringResource(R.string.dac_settings_row_subtitle_detected, it.name)
                                        } ?: stringResource(R.string.dac_settings_row_subtitle_default),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                                trailingContent = {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                            )
                        }
                        SonderGroupedListContainer {
                            ListItem(
                                modifier = Modifier.clickable { showDspSheet = true },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                leadingContent = {
                                    Icon(
                                        imageVector = Icons.Default.Equalizer,
                                        contentDescription = null,
                                        tint = if (dspSettings.isEffectivelyActive()) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.secondary
                                        },
                                    )
                                },
                                headlineContent = {
                                    Text(
                                        text = stringResource(R.string.dsp_title),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                },
                                supportingContent = {
                                    val summary = if (dspSettings.isEffectivelyActive()) {
                                        stringResource(
                                            R.string.settings_dsp_summary_on,
                                            dspSettings.peqBands.count { it.enabled },
                                            if (dspSettings.isCrossfeedActive) dspSettings.crossfeedPreset.name else "Off",
                                            dspSettings.replayGainMode.label,
                                        )
                                    } else {
                                        stringResource(R.string.settings_dsp_summary_off)
                                    }
                                    Text(
                                        text = summary,
                                        style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                            )
                        }
                    }
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = stringResource(R.string.settings_section_appearance),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        SonderGroupedListContainer {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Album,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_now_playing_style),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    NowPlayingStyle.entries.forEachIndexed { index, style ->
                                        SegmentedButton(
                                            selected = appPreferences.nowPlayingStyle == style,
                                            onClick = { onNowPlayingStyleChange(style) },
                                            shape = SegmentedButtonDefaults.itemShape(
                                                index = index,
                                                count = NowPlayingStyle.entries.size,
                                            ),
                                            label = {
                                                Text(
                                                    text = stringResource(
                                                        if (style == NowPlayingStyle.VinylTurntable) {
                                                            R.string.settings_style_vinyl
                                                        } else {
                                                            R.string.settings_style_cover
                                                        },
                                                    ),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                            ListItem(
                                modifier = Modifier.clickable {
                                    onFogBackdropToggle(!appPreferences.fogBackdropEnabled)
                                },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                leadingContent = {
                                    Icon(
                                        imageVector = Icons.Default.BlurOn,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                    )
                                },
                                headlineContent = {
                                    Text(
                                        text = stringResource(R.string.settings_fog_backdrop),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                },
                                supportingContent = {
                                    Text(
                                        text = stringResource(R.string.settings_fog_backdrop_body),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                                trailingContent = {
                                    Switch(
                                        checked = appPreferences.fogBackdropEnabled,
                                        onCheckedChange = onFogBackdropToggle,
                                    )
                                },
                            )
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Language,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_language),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    AppLanguage.entries.forEachIndexed { index, lang ->
                                        SegmentedButton(
                                            selected = appPreferences.language == lang,
                                            onClick = { onLanguageChange(lang) },
                                            shape = SegmentedButtonDefaults.itemShape(
                                                index = index,
                                                count = AppLanguage.entries.size,
                                            ),
                                            label = {
                                                Text(
                                                    text = when (lang) {
                                                        AppLanguage.System -> stringResource(R.string.settings_language_system)
                                                        AppLanguage.English -> "English"
                                                        AppLanguage.Vietnamese -> "Tiếng Việt"
                                                    },
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = stringResource(R.string.settings_section_player),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        SonderGroupedListContainer {
                            ListItem(
                                modifier = Modifier.clickable(onClick = onOpenHistoryStats),
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                leadingContent = {
                                    Icon(
                                        imageVector = Icons.Default.History,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                },
                                headlineContent = {
                                    Text(
                                        text = stringResource(R.string.history_stats_title),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                },
                                supportingContent = {
                                    Text(
                                        text = stringResource(R.string.history_stats_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                            )
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                leadingContent = {
                                    Icon(
                                        imageVector = Icons.Default.HighQuality,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                    )
                                },
                                headlineContent = {
                                    Text(
                                        text = stringResource(R.string.settings_output_title),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                },
                                supportingContent = {
                                    Text(
                                        text = stringResource(R.string.settings_output_body),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                            )
                        }
                    }
                }

                item {
                    AppUpdatesSettingsSection(appVersion = appVersion)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LocalLibrarySettingsSection(
    localRoots: List<LocalRootEntity>,
    localAlbumCount: Int,
    localTrackCount: Int,
    scanProgress: ScanProgressState,
    sourceMode: LibrarySourceMode,
    isDesktopPaired: Boolean,
    onSourceModeChange: (LibrarySourceMode) -> Unit,
    onAddLocalFolder: () -> Unit,
    onScanMediaStore: () -> Unit,
    onRescanLocal: () -> Unit,
    onRemoveLocalRoot: (Long) -> Unit,
) {
    val isScanning = scanProgress is ScanProgressState.Scanning
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.settings_section_local),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        SonderGroupedListContainer {
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                leadingContent = {
                    Icon(
                        imageVector = Icons.Default.LibraryMusic,
                        contentDescription = null,
                        tint = if (localTrackCount > 0) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                },
                headlineContent = {
                    Text(
                        text = if (localRoots.isEmpty()) {
                            stringResource(R.string.settings_local_empty_title)
                        } else {
                            stringResource(R.string.settings_local_library_title)
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                },
                supportingContent = {
                    val subtitle = when (scanProgress) {
                        is ScanProgressState.Scanning -> if (scanProgress.total > 0) {
                            stringResource(
                                R.string.settings_scan_progress,
                                scanProgress.rootName,
                                scanProgress.done,
                                scanProgress.total,
                            )
                        } else {
                            stringResource(R.string.settings_scan_walking, scanProgress.rootName)
                        }
                        is ScanProgressState.Completed -> stringResource(
                            R.string.settings_scan_done,
                            scanProgress.added,
                            scanProgress.updated,
                            scanProgress.removed,
                        )
                        is ScanProgressState.Failed -> scanProgress.message
                        ScanProgressState.Idle -> if (localRoots.isEmpty()) {
                            stringResource(R.string.settings_local_empty_body)
                        } else {
                            stringResource(R.string.settings_local_stats, localAlbumCount, localTrackCount)
                        }
                    }
                    Text(
                        text = subtitle,
                        style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                        color = if (scanProgress is ScanProgressState.Failed) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                },
            )

            if (scanProgress is ScanProgressState.Scanning) {
                if (scanProgress.total > 0) {
                    LinearProgressIndicator(
                        progress = { (scanProgress.done.toFloat() / scanProgress.total.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }

            if (localRoots.isNotEmpty()) {
                localRoots.forEach { root ->
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Default.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        headlineContent = {
                            Text(
                                text = root.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingContent = {
                            IconButton(
                                onClick = { onRemoveLocalRoot(root.id) },
                                enabled = !isScanning,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = stringResource(R.string.settings_action_remove_folder),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                    )
                }
            }

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onAddLocalFolder,
                    enabled = !isScanning,
                    modifier = Modifier.heightIn(min = 48.dp),
                    shape = MaterialTheme.shapes.small,
                ) {
                    Icon(
                        imageVector = Icons.Default.CreateNewFolder,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.settings_action_add_folder))
                }

                OutlinedButton(
                    onClick = onScanMediaStore,
                    enabled = !isScanning,
                    modifier = Modifier.heightIn(min = 48.dp),
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(stringResource(R.string.settings_action_scan_mediastore))
                }

                if (localRoots.isNotEmpty()) {
                    FilledTonalButton(
                        onClick = onRescanLocal,
                        enabled = !isScanning,
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(stringResource(R.string.settings_action_rescan))
                    }
                }
            }

            if (isDesktopPaired || localRoots.isNotEmpty()) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_source_mode_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val entries = LibrarySourceMode.entries
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        entries.forEachIndexed { index, mode ->
                            val label = when (mode) {
                                LibrarySourceMode.Auto -> stringResource(R.string.source_mode_auto)
                                LibrarySourceMode.Local -> stringResource(R.string.source_mode_local)
                                LibrarySourceMode.Desktop -> stringResource(R.string.source_mode_desktop)
                            }
                            SegmentedButton(
                                selected = sourceMode == mode,
                                onClick = { onSourceModeChange(mode) },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = entries.size),
                            ) {
                                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

private sealed interface UpdaterUiState {
    data object Idle : UpdaterUiState
    data object Checking : UpdaterUiState
    data object UpToDate : UpdaterUiState
    data object NoReleases : UpdaterUiState
    data class Available(val release: GitHubRelease) : UpdaterUiState
    data class Downloading(val release: GitHubRelease, val progress: Float) : UpdaterUiState
    data class ReadyToInstall(val release: GitHubRelease, val apkFile: File, val needsPermission: Boolean) : UpdaterUiState
    data class Error(val messageRes: Int, val githubUrl: String = GITHUB_RELEASES_PAGE_URL) : UpdaterUiState
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppUpdatesSettingsSection(
    appVersion: String,
) {
    val context = LocalContext.current
    val openUrlErrorText = stringResource(R.string.settings_open_url_error)
    val scope = rememberCoroutineScope()
    val updateChecker = remember { GitHubUpdateChecker() }
    var uiState by remember { mutableStateOf<UpdaterUiState>(UpdaterUiState.Idle) }

    fun openUrl(url: String) = openExternalUrl(context, url, openUrlErrorText)

    fun triggerInstall(release: GitHubRelease, apkFile: File) {
        when (val result = AppUpdater.launchApkInstaller(context, apkFile)) {
            InstallLaunchResult.Launched -> {
                uiState = UpdaterUiState.ReadyToInstall(release, apkFile, needsPermission = false)
            }
            is InstallLaunchResult.UnknownSourcesPermissionRequired -> {
                uiState = UpdaterUiState.ReadyToInstall(release, apkFile, needsPermission = true)
                runCatching { context.startActivity(result.settingsIntent) }
            }
            is InstallLaunchResult.Failed -> {
                uiState = UpdaterUiState.Error(R.string.settings_updates_download_failed, release.htmlUrl)
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.settings_section_updates),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        SonderGroupedListContainer {
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                leadingContent = {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colorResource(R.color.ic_launcher_background))
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(12.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_launcher_foreground),
                            contentDescription = stringResource(R.string.app_name),
                            modifier = Modifier.size(44.dp),
                        )
                    }
                },
                headlineContent = {
                    Text(
                        text = stringResource(R.string.settings_about_title),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                },
                supportingContent = {
                    Text(
                        text = "v$appVersion",
                        style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                trailingContent = {
                    if (uiState is UpdaterUiState.Checking) {
                        SonderLoadingIndicator(
                            modifier = Modifier.size(22.dp),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
            )

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (val state = uiState) {
                    UpdaterUiState.Idle -> Unit
                    UpdaterUiState.Checking -> {
                        Text(
                            text = stringResource(R.string.settings_updates_checking),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    UpdaterUiState.UpToDate -> {
                        Text(
                            text = stringResource(R.string.settings_updates_up_to_date),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                    UpdaterUiState.NoReleases -> {
                        Text(
                            text = stringResource(R.string.settings_updates_no_releases),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    is UpdaterUiState.Available -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.SystemUpdate,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.settings_updates_available, state.release.name),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (state.release.body.isNotBlank()) {
                            Text(
                                text = state.release.body,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 8,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    is UpdaterUiState.Downloading -> {
                        val percent = (state.progress * 100f).roundToInt().coerceIn(0, 100)
                        Text(
                            text = stringResource(R.string.settings_updates_downloading, percent),
                            style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        WavyLinearProgress(
                            progress = state.progress,
                            isPlaying = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp),
                            activeColor = MaterialTheme.colorScheme.primary,
                            inactiveColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        )
                    }
                    is UpdaterUiState.ReadyToInstall -> {
                        Text(
                            text = stringResource(
                                if (state.needsPermission) {
                                    R.string.settings_updates_permission_needed
                                } else {
                                    R.string.settings_updates_install_ready
                                },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.needsPermission) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.secondary
                            },
                        )
                    }
                    is UpdaterUiState.Error -> {
                        Text(
                            text = stringResource(state.messageRes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val isBusy = uiState is UpdaterUiState.Checking || uiState is UpdaterUiState.Downloading
                    FilledTonalButton(
                        onClick = {
                            uiState = UpdaterUiState.Checking
                            scope.launch {
                                uiState = when (val res = updateChecker.checkForUpdates(appVersion)) {
                                    is UpdateCheckResult.UpdateAvailable -> UpdaterUiState.Available(res.release)
                                    is UpdateCheckResult.UpToDate -> UpdaterUiState.UpToDate
                                    UpdateCheckResult.NoPublishedReleases -> UpdaterUiState.NoReleases
                                    is UpdateCheckResult.Error -> {
                                        val msgRes = when (res.error) {
                                            is UpdateError.Network -> R.string.settings_updates_error_network
                                            UpdateError.RateLimited -> R.string.settings_updates_error_rate_limit
                                            is UpdateError.Http, UpdateError.ParseError ->
                                                R.string.settings_updates_error_generic
                                        }
                                        UpdaterUiState.Error(msgRes)
                                    }
                                }
                            }
                        },
                        enabled = !isBusy,
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(stringResource(R.string.settings_updates_check))
                    }

                    when (val state = uiState) {
                        is UpdaterUiState.Available -> {
                            val asset = state.release.apkAsset
                            if (asset != null) {
                                Button(
                                    onClick = {
                                        uiState = UpdaterUiState.Downloading(state.release, 0f)
                                        scope.launch {
                                            val result = updateChecker.downloadApk(
                                                asset = asset,
                                                updatesDir = AppUpdater.updatesCacheDir(context),
                                                onProgress = { progress ->
                                                    uiState = UpdaterUiState.Downloading(state.release, progress)
                                                },
                                            )
                                            result.onSuccess { file ->
                                                triggerInstall(state.release, file)
                                            }.onFailure {
                                                uiState = UpdaterUiState.Error(
                                                    R.string.settings_updates_download_failed,
                                                    state.release.htmlUrl,
                                                )
                                            }
                                        }
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    shape = MaterialTheme.shapes.small,
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.size(8.dp))
                                    Text(stringResource(R.string.settings_updates_download_install))
                                }
                            }
                            OutlinedButton(
                                onClick = { openUrl(state.release.htmlUrl) },
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = MaterialTheme.shapes.small,
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.size(8.dp))
                                Text(stringResource(R.string.settings_updates_open_github))
                            }
                        }
                        is UpdaterUiState.ReadyToInstall -> {
                            if (state.needsPermission && !AppUpdater.canRequestPackageInstalls(context)) {
                                Button(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                AppUpdater.createUnknownSourcesSettingsIntent(context),
                                            )
                                        }
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    shape = MaterialTheme.shapes.small,
                                ) {
                                    Text(stringResource(R.string.settings_updates_allow_permission))
                                }
                            }
                            Button(
                                onClick = { triggerInstall(state.release, state.apkFile) },
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = MaterialTheme.shapes.small,
                            ) {
                                Text(stringResource(R.string.settings_updates_install_now))
                            }
                        }
                        UpdaterUiState.NoReleases -> {
                            OutlinedButton(
                                onClick = { openUrl(GITHUB_RELEASES_PAGE_URL) },
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = MaterialTheme.shapes.small,
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.size(8.dp))
                                Text(stringResource(R.string.settings_updates_open_github))
                            }
                        }
                        is UpdaterUiState.Error -> {
                            OutlinedButton(
                                onClick = { openUrl(state.githubUrl) },
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = MaterialTheme.shapes.small,
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.size(8.dp))
                                Text(stringResource(R.string.settings_updates_open_github))
                            }
                        }
                        else -> Unit
                    }
                }
            }
        }
    }
}
