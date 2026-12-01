package dev.sonder.mobile.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.sonder.mobile.R
import dev.sonder.mobile.data.DesktopConnectionReducer
import dev.sonder.mobile.data.DesktopConnectionState
import dev.sonder.mobile.data.DesktopReachability
import dev.sonder.mobile.data.local.LibrarySourceMode
import dev.sonder.mobile.data.local.LocalRootEntity
import dev.sonder.mobile.data.local.ScanProgressState
import dev.sonder.mobile.playback.DspSettings
import dev.sonder.mobile.playback.PlaybackState
import dev.sonder.mobile.ui.components.AudioOutputSwitcherList
import dev.sonder.mobile.ui.components.DspSheet
import dev.sonder.mobile.ui.components.LocalSonderBottomContentPadding
import dev.sonder.mobile.ui.components.SonderGroupedListContainer
import dev.sonder.mobile.ui.components.SonderLoadingIndicator
import dev.sonder.mobile.ui.components.UsbDirectModeCard
import dev.sonder.mobile.ui.theme.SonderFiguresStyle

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
) {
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
                            text = stringResource(R.string.settings_section_player),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        SonderGroupedListContainer {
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
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                leadingContent = {
                                    Icon(
                                        imageVector = Icons.Default.Info,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                                headlineContent = {
                                    Text(
                                        text = stringResource(R.string.settings_about_title),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                },
                                supportingContent = {
                                    Text(
                                        text = stringResource(R.string.settings_about_version, appVersion),
                                        style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                            )
                        }
                    }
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
