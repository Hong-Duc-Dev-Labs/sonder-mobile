package dev.sonder.mobile.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.sonder.mobile.R
import dev.sonder.mobile.dac.DacCapabilities
import dev.sonder.mobile.dac.DacConnectionStatus
import dev.sonder.mobile.dac.DacControlsController
import dev.sonder.mobile.dac.DacControlsUiState
import dev.sonder.mobile.dac.DacEqBand
import dev.sonder.mobile.dac.DacNamedOption
import dev.sonder.mobile.dac.DacUnsupportedFeature
import dev.sonder.mobile.playback.DspSettings
import dev.sonder.mobile.ui.components.LocalSonderBottomContentPadding
import dev.sonder.mobile.ui.components.SonderContainedLoadingIndicator
import dev.sonder.mobile.ui.components.SonderEmptyState
import dev.sonder.mobile.ui.components.SonderErrorState
import dev.sonder.mobile.ui.components.SonderGroupedListContainer
import dev.sonder.mobile.ui.components.SonderLoadingState
import dev.sonder.mobile.ui.theme.SonderFiguresStyle
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Advanced vendor DSP controls for the attached USB DAC: hardware PEQ, reconstruction filter,
 * gain level, amp class, LED mode, hardware volume and channel balance.
 *
 * Uses static composition and Material 3 [SonderContainedLoadingIndicator]/LoadingIndicator only —
 * deliberately no morph or shared-element transitions, per Sonder's motion policy.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DacCustomControlsScreen(
    dspSettings: DspSettings,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val controller = remember(context) { DacControlsController(context) }
    val state by controller.state.collectAsState()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var showResetDialog by remember { mutableStateOf(false) }

    DisposableEffect(controller) {
        controller.start()
        onDispose { controller.stop() }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            title = { Text(stringResource(R.string.dac_reset_dialog_title)) },
            text = { Text(stringResource(R.string.dac_reset_dialog_body)) },
            confirmButton = {
                FilledTonalButton(
                    onClick = {
                        showResetDialog = false
                        controller.resetEqualizer()
                    },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                ) {
                    Text(stringResource(R.string.dac_action_reset))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    text = stringResource(R.string.dac_title),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                    )
                }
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
            when (state.status) {
                DacConnectionStatus.NoDevice -> DacNoDeviceContent(onRefresh = controller::refresh)
                DacConnectionStatus.PermissionRequired -> DacPermissionContent(
                    state = state,
                    onGrant = controller::requestPermission,
                    onRefresh = controller::refresh,
                )
                DacConnectionStatus.Unsupported -> DacUnsupportedContent(
                    state = state,
                    onRefresh = controller::refresh,
                )
                DacConnectionStatus.Connecting -> SonderLoadingState(
                    label = stringResource(R.string.dac_status_connecting),
                )
                DacConnectionStatus.Error, DacConnectionStatus.Disconnected -> Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 840.dp)
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    DacDeviceCard(state = state)
                    SonderErrorState(
                        message = state.error ?: stringResource(R.string.dac_error_open_transport),
                        onRetry = controller::refresh,
                    )
                }
                DacConnectionStatus.Ready -> DacReadyContent(
                    state = state,
                    controller = controller,
                    dspSettings = dspSettings,
                    onResetRequested = { showResetDialog = true },
                )
            }
        }
    }
}

@Composable
private fun DacNoDeviceContent(onRefresh: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 840.dp),
    ) {
        SonderEmptyState(
            icon = Icons.Default.Usb,
            title = stringResource(R.string.dac_empty_title),
            description = stringResource(R.string.dac_empty_body),
            actionLabel = stringResource(R.string.dac_action_refresh),
            onAction = onRefresh,
        )
    }
}

@Composable
private fun DacPermissionContent(
    state: DacControlsUiState,
    onGrant: () -> Unit,
    onRefresh: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 840.dp)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        DacDeviceCard(state = state)
        if (state.error != null) {
            DacStatusBanner(message = state.error, isError = true)
        }
        SonderGroupedListContainer {
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                leadingContent = {
                    Icon(
                        imageVector = Icons.Default.Usb,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                    )
                },
                headlineContent = {
                    Text(
                        text = stringResource(R.string.dac_permission_title),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                },
                supportingContent = {
                    Text(
                        text = stringResource(
                            R.string.dac_permission_body,
                            state.device?.displayName ?: "USB DAC",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilledTonalButton(onClick = onGrant) {
                    Text(stringResource(R.string.dac_permission_action))
                }
                OutlinedButton(onClick = onRefresh) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.dac_action_refresh))
                }
            }
        }
    }
}

@Composable
private fun DacUnsupportedContent(
    state: DacControlsUiState,
    onRefresh: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 840.dp)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        DacDeviceCard(state = state)
        SonderGroupedListContainer {
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                leadingContent = {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                    )
                },
                headlineContent = {
                    Text(
                        text = stringResource(R.string.dac_unsupported_title),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                },
                supportingContent = {
                    Text(
                        text = stringResource(
                            R.string.dac_unsupported_body,
                            state.device?.displayName ?: "USB DAC",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                OutlinedButton(onClick = onRefresh) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.dac_action_refresh))
                }
            }
        }
        Text(
            text = stringResource(R.string.dac_bit_perfect_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun DacDeviceCard(state: DacControlsUiState) {
    val device = state.device
    SonderGroupedListContainer {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = {
                Icon(
                    imageVector = Icons.Default.Usb,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                )
            },
            headlineContent = {
                Text(
                    text = state.profile?.displayName ?: device?.displayName ?: "USB DAC",
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            supportingContent = {
                val supporting = buildList {
                    device?.let {
                        add(
                            stringResource(
                                R.string.dac_device_ids,
                                it.vendorId.toString(16).padStart(4, '0'),
                                it.productId.toString(16).padStart(4, '0'),
                            ),
                        )
                    }
                    state.profile?.let { add(it.family.displayName) }
                    state.firmwareVersion?.let { add(stringResource(R.string.dac_firmware, it)) }
                }.joinToString(" · ")
                Text(
                    text = supporting,
                    style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            trailingContent = if (state.busy) {
                {
                    SonderContainedLoadingIndicator(modifier = Modifier.size(32.dp))
                }
            } else {
                null
            },
        )
        if (state.status == DacConnectionStatus.Ready && state.dirty) {
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Text(
                text = stringResource(R.string.dac_dirty_badge),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DacReadyContent(
    state: DacControlsUiState,
    controller: DacControlsController,
    dspSettings: DspSettings,
    onResetRequested: () -> Unit,
) {
    val capabilities = state.capabilities ?: return
    val context = LocalContext.current
    var selectedBandIndex by remember(state.profile?.id, state.bands.size) { mutableIntStateOf(0) }
    val selected = state.bands.getOrNull(selectedBandIndex) ?: state.bands.firstOrNull()

    LazyColumn(
        modifier = Modifier
            .widthIn(max = 840.dp)
            .fillMaxSize(),
        contentPadding = PaddingValues(
            start = 18.dp,
            end = 18.dp,
            top = 12.dp,
            bottom = LocalSonderBottomContentPadding.current,
        ),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item { DacDeviceCard(state = state) }

        if (state.notice != null) {
            item { DacStatusBanner(message = state.notice, isError = false) }
        }
        if (state.error != null) {
            item { DacStatusBanner(message = state.error, isError = true) }
        }

        item {
            SonderGroupedListContainer {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    headlineContent = {
                        Text(
                            text = stringResource(R.string.dac_section_peq),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    },
                    supportingContent = {
                        Text(
                            text = stringResource(R.string.dac_peq_summary, capabilities.maxBands),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                FlowRow(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    state.bands.forEachIndexed { index, band ->
                        FilterChip(
                            selected = index == selectedBandIndex,
                            onClick = { selectedBandIndex = index },
                            label = {
                                Text(
                                    text = stringResource(R.string.dac_band_chip, index + 1),
                                    style = SonderFiguresStyle.merge(MaterialTheme.typography.labelMedium),
                                )
                            },
                        )
                    }
                }
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                if (selected != null) {
                    DacBandEditor(
                        band = selected,
                        capabilities = capabilities,
                        enabled = state.isInteractive,
                        onUpdate = controller::updateBand,
                    )
                }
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
                    if (capabilities.hasGlobalGain) {
                        Text(
                            text = stringResource(
                                R.string.dac_global_gain,
                                formatDb(state.globalGainDb),
                            ),
                            style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Slider(
                            value = state.globalGainDb.toFloat(),
                            onValueChange = {
                                controller.setGlobalGain((it * 2f).roundToInt() / 2.0)
                            },
                            valueRange = capabilities.globalGainRange.start.toFloat()..
                                capabilities.globalGainRange.endInclusive.toFloat(),
                            enabled = state.isInteractive,
                        )
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = controller::applyToDevice,
                            enabled = state.canApply,
                        ) {
                            Text(stringResource(R.string.dac_action_apply))
                        }
                        OutlinedButton(
                            onClick = { controller.importSonderPeq(dspSettings.peqBands) },
                            enabled = state.isInteractive && dspSettings.peqBands.isNotEmpty(),
                        ) {
                            Text(stringResource(R.string.dac_action_import_peq))
                        }
                        OutlinedButton(
                            onClick = onResetRequested,
                            enabled = state.isInteractive,
                        ) {
                            Text(stringResource(R.string.dac_action_reset))
                        }
                    }
                    Text(
                        text = stringResource(R.string.dac_flash_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        val hasOptions = capabilities.hasDacFilter || capabilities.hasWorkMode ||
            capabilities.hasOutputMode || capabilities.hasLedControl
        if (hasOptions) {
            item {
                SonderGroupedListContainer {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Default.Memory,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                            )
                        },
                        headlineContent = {
                            Text(
                                text = stringResource(R.string.dac_section_options),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        },
                    )
                    if (capabilities.hasDacFilter) {
                        DacOptionChips(
                            title = stringResource(R.string.dac_option_dac_filter),
                            options = capabilities.dacFilterOptions,
                            selectedId = state.dacFilterIndex,
                            enabled = state.isInteractive,
                            onSelect = controller::setDacFilter,
                        )
                    }
                    if (capabilities.hasWorkMode) {
                        DacOptionChips(
                            title = stringResource(R.string.dac_option_gain_level),
                            options = capabilities.workModeOptions,
                            selectedId = state.workModeIndex,
                            enabled = state.isInteractive,
                            onSelect = controller::setWorkMode,
                        )
                    }
                    if (capabilities.hasOutputMode) {
                        DacOptionChips(
                            title = stringResource(R.string.dac_option_amp_class),
                            options = capabilities.outputModeOptions,
                            selectedId = state.outputModeIndex,
                            enabled = state.isInteractive,
                            onSelect = controller::setOutputMode,
                        )
                    }
                    if (capabilities.hasLedControl) {
                        DacOptionChips(
                            title = stringResource(R.string.dac_option_led),
                            options = capabilities.ledOptions,
                            selectedId = state.ledMode,
                            enabled = state.isInteractive,
                            onSelect = controller::setLedMode,
                        )
                    }
                }
            }
        }

        if (capabilities.hasVolume || capabilities.hasChannelBalance) {
            item {
                SonderGroupedListContainer {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = {
                            Text(
                                text = stringResource(R.string.dac_section_volume),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        },
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (capabilities.hasVolume) {
                            Text(
                                text = stringResource(R.string.dac_volume, state.volume, capabilities.maxVolume),
                                style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Slider(
                                value = state.volume.toFloat(),
                                onValueChange = { controller.setVolume(it.roundToInt()) },
                                valueRange = 0f..capabilities.maxVolume.toFloat(),
                                enabled = state.isInteractive,
                            )
                        }
                        if (capabilities.hasChannelBalance) {
                            Text(
                                text = stringResource(
                                    R.string.dac_balance,
                                    formatBalance(state.channelBalance),
                                ),
                                style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Slider(
                                value = state.channelBalance.toFloat(),
                                onValueChange = { controller.setChannelBalance(it.roundToInt()) },
                                valueRange = -capabilities.channelBalanceMax.toFloat()..
                                    capabilities.channelBalanceMax.toFloat(),
                                enabled = state.isInteractive,
                            )
                        }
                    }
                }
            }
        }

        if (capabilities.supportsFlashSave) {
            item {
                SonderGroupedListContainer {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Default.Save,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                            )
                        },
                        headlineContent = {
                            Text(
                                text = stringResource(R.string.dac_action_save_flash),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        },
                        supportingContent = {
                            Text(
                                text = stringResource(R.string.dac_flash_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        trailingContent = {
                            FilledTonalButton(
                                onClick = controller::saveToFlash,
                                // Flashing the DAC RAM while edits are unapplied would persist the
                                // previous curve; Apply first, then Save.
                                enabled = state.isInteractive && !state.dirty,
                            ) {
                                Text(stringResource(R.string.dac_action_save_flash))
                            }
                        },
                    )
                }
            }
        }

        val unsupportedFeatures = capabilities.unsupportedFeatures()
        if (unsupportedFeatures.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.dac_section_unsupported),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = unsupportedFeatures.joinToString(" · ") {
                            context.getString(it.labelRes())
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            Text(
                text = if (capabilities.isReadable) {
                    stringResource(R.string.dac_safety_note)
                } else {
                    stringResource(R.string.dac_readonly_note)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DacBandEditor(
    band: DacEqBand,
    capabilities: DacCapabilities,
    enabled: Boolean,
    onUpdate: (DacEqBand) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.dac_band_enabled),
                style = MaterialTheme.typography.bodyMedium,
            )
            Switch(
                checked = band.enabled,
                onCheckedChange = { onUpdate(band.copy(enabled = it)) },
                enabled = enabled,
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            capabilities.supportedFilters.forEach { type ->
                FilterChip(
                    selected = band.filterType == type,
                    onClick = { onUpdate(band.copy(filterType = type)) },
                    enabled = enabled,
                    label = { Text(type.label) },
                )
            }
        }
        Text(
            text = stringResource(R.string.dac_band_freq, band.frequencyHz),
            style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Slider(
            value = band.frequencyPosition(),
            onValueChange = { position ->
                onUpdate(band.copy(frequencyHz = frequencyFromPosition(position)))
            },
            valueRange = 0f..1f,
            enabled = enabled,
        )
        Text(
            text = stringResource(R.string.dac_band_gain, formatDb(band.gainDb)),
            style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Slider(
            value = band.gainDb.toFloat(),
            onValueChange = { onUpdate(band.copy(gainDb = (it * 10f).roundToInt() / 10.0)) },
            valueRange = capabilities.minGainDb.toFloat()..capabilities.maxGainDb.toFloat(),
            enabled = enabled,
        )
        Text(
            text = stringResource(R.string.dac_band_q, String.format(Locale.getDefault(), "%.2f", band.q)),
            style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Slider(
            value = band.q.toFloat(),
            onValueChange = { onUpdate(band.copy(q = (it * 100f).roundToInt() / 100.0)) },
            valueRange = capabilities.minQ.toFloat()..capabilities.maxQ.toFloat(),
            enabled = enabled,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DacOptionChips(
    title: String,
    options: List<DacNamedOption>,
    selectedId: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    if (options.isEmpty()) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            options.forEach { option ->
                FilterChip(
                    selected = option.id == selectedId,
                    onClick = { onSelect(option.id) },
                    enabled = enabled,
                    label = { Text(option.label) },
                )
            }
        }
    }
}

@Composable
private fun DacStatusBanner(message: String, isError: Boolean) {
    val container = if (isError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val content = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = container,
        contentColor = content,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (isError) {
                Icon(
                    imageVector = Icons.Default.ErrorOutline,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.semantics {
                    contentDescription = message
                },
            )
        }
    }
}

private fun formatDb(value: Double): String = String.format(Locale.getDefault(), "%.1f", value)

/** 20 Hz..20 kHz on a log track, matching the band spacing of [flatDacBands]. */
private fun DacEqBand.frequencyPosition(): Float {
    val clamped = frequencyHz.coerceIn(MIN_FREQUENCY_HZ, MAX_FREQUENCY_HZ).toDouble()
    val ratio = clamped / MIN_FREQUENCY_HZ.toDouble()
    return (ln(ratio) / ln(FREQUENCY_SPAN)).toFloat().coerceIn(0f, 1f)
}

private fun frequencyFromPosition(position: Float): Int =
    (MIN_FREQUENCY_HZ * FREQUENCY_SPAN.pow(position.toDouble()))
        .roundToInt()
        .coerceIn(MIN_FREQUENCY_HZ, MAX_FREQUENCY_HZ)

private const val MIN_FREQUENCY_HZ = 20
private const val MAX_FREQUENCY_HZ = 20_000

/** MAX / MIN = 1000 decades-fold; 20 Hz * 1000 = 20 kHz. */
private const val FREQUENCY_SPAN = 1000.0

private fun DacUnsupportedFeature.labelRes(): Int = when (this) {
    DacUnsupportedFeature.DacFilter -> R.string.dac_option_dac_filter
    DacUnsupportedFeature.GainLevel -> R.string.dac_option_gain_level
    DacUnsupportedFeature.AmpClass -> R.string.dac_option_amp_class
    DacUnsupportedFeature.LedMode -> R.string.dac_option_led
    DacUnsupportedFeature.Volume -> R.string.dac_unsupported_volume
    DacUnsupportedFeature.ChannelBalance -> R.string.dac_unsupported_balance
}

@Composable
private fun formatBalance(balance: Int): String = when {
    balance == 0 -> stringResource(R.string.dac_balance_center)
    // Positive balance attenuates the LEFT channel, shifting the image right, and vice versa.
    balance > 0 -> stringResource(R.string.dac_balance_right, balance)
    else -> stringResource(R.string.dac_balance_left, -balance)
}
