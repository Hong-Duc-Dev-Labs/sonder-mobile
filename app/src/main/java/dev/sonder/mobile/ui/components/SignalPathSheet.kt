package dev.sonder.mobile.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.SettingsInputHdmi
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.sonder.mobile.R
import dev.sonder.mobile.playback.AudioOutputDevice
import dev.sonder.mobile.playback.AudioOutputType
import dev.sonder.mobile.playback.SignalPathState
import dev.sonder.mobile.playback.formatOutputCapabilities
import dev.sonder.mobile.ui.theme.SonderFiguresStyle

/**
 * Truthful Signal Path modal sheet showing Source -> Transport -> Android Output
 * (`USB Bit-Perfect` vs `OS Mixer`) plus an interactive Audio Output switcher.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignalPathSheet(
    signalPath: SignalPathState,
    availableOutputs: List<AudioOutputDevice> = emptyList(),
    selectedOutputId: Int? = null,
    activeOutput: AudioOutputDevice? = null,
    usbDirectEnabled: Boolean = false,
    usbDirectPermissionNeeded: Boolean = false,
    usbDirectDacName: String? = null,
    onToggleUsbDirect: (Boolean) -> Unit = {},
    onRequestUsbPermission: () -> Unit = {},
    onSelectOutput: (Int?) -> Unit = {},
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            androidx.compose.foundation.layout.Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SignalPathStatusIcon(
                    isBitPerfect = signalPath.isBitPerfect,
                    isLossless = signalPath.isLossless,
                    hasWarning = !signalPath.isLossless,
                    modifier = Modifier.size(22.dp),
                )
                Column {
                    Text(
                        text = stringResource(R.string.signal_path_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = signalPath.summary,
                        style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            SonderGroupedListContainer {
                signalPath.stages.forEachIndexed { idx, stage ->
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = {
                            Icon(
                                imageVector = if (stage.isLossless) {
                                    Icons.Default.CheckCircle
                                } else {
                                    Icons.Default.WarningAmber
                                },
                                contentDescription = stringResource(
                                    if (stage.isLossless) {
                                        R.string.signal_path_lossless
                                    } else {
                                        R.string.signal_path_converted
                                    },
                                ),
                                tint = if (stage.isLossless) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.tertiary
                                },
                                modifier = Modifier.size(20.dp),
                            )
                        },
                        overlineContent = {
                            Text(
                                text = stage.title,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        headlineContent = {
                            Text(
                                text = stage.detail,
                                style = SonderFiguresStyle.merge(MaterialTheme.typography.bodyMedium),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        },
                    )
                    if (idx < signalPath.stages.lastIndex) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }
            }

            Text(
                text = stringResource(R.string.audio_output_section_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )

            UsbDirectModeCard(
                enabled = usbDirectEnabled,
                permissionNeeded = usbDirectPermissionNeeded,
                dacName = usbDirectDacName,
                onToggle = onToggleUsbDirect,
                onRequestPermission = onRequestUsbPermission,
            )

            AudioOutputSwitcherList(
                availableOutputs = availableOutputs,
                selectedOutputId = selectedOutputId,
                activeOutput = activeOutput,
                onSelectOutput = onSelectOutput,
            )

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun UsbDirectModeCard(
    enabled: Boolean,
    permissionNeeded: Boolean,
    dacName: String?,
    onToggle: (Boolean) -> Unit,
    onRequestPermission: () -> Unit,
) {
    SonderGroupedListContainer {
        ListItem(
            modifier = Modifier.clickable { onToggle(!enabled) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = {
                Icon(
                    imageVector = Icons.Default.Usb,
                    contentDescription = null,
                    tint = if (enabled) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            },
            headlineContent = {
                Text(
                    text = stringResource(R.string.usb_direct_title),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            supportingContent = {
                Text(
                    text = if (enabled && permissionNeeded) {
                        stringResource(
                            R.string.usb_direct_permission_needed,
                            dacName ?: "USB DAC",
                        )
                    } else {
                        stringResource(R.string.usb_direct_body)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (enabled && permissionNeeded) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            },
            trailingContent = {
                Switch(
                    checked = enabled,
                    onCheckedChange = onToggle,
                )
            },
        )
        if (enabled && permissionNeeded) {
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                FilledTonalButton(onClick = onRequestPermission) {
                    Text(stringResource(R.string.usb_direct_grant_action))
                }
            }
        }
    }
}

@Composable
fun AudioOutputSwitcherList(
    availableOutputs: List<AudioOutputDevice>,
    selectedOutputId: Int?,
    activeOutput: AudioOutputDevice?,
    onSelectOutput: (Int?) -> Unit,
) {
    SonderGroupedListContainer {
        val defaultSelected = selectedOutputId == null
        ListItem(
            modifier = Modifier.clickable { onSelectOutput(null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = {
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = null,
                    tint = if (defaultSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            },
            headlineContent = {
                Text(
                    text = stringResource(R.string.audio_output_system_default),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            supportingContent = {
                val subtitle = if (defaultSelected && activeOutput != null) {
                    stringResource(R.string.audio_output_system_default_active, activeOutput.name)
                } else {
                    stringResource(R.string.audio_output_system_default_idle)
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            trailingContent = {
                RadioButton(
                    selected = defaultSelected,
                    onClick = { onSelectOutput(null) },
                )
            },
        )

        availableOutputs.forEach { device ->
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            val isSelected = selectedOutputId == device.id
            val isActive = activeOutput?.id == device.id
            val caps = formatOutputCapabilities(device)
            ListItem(
                modifier = Modifier.clickable { onSelectOutput(device.id) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                leadingContent = {
                    Icon(
                        imageVector = outputDeviceIcon(device.type),
                        contentDescription = null,
                        tint = when {
                            isSelected || isActive -> MaterialTheme.colorScheme.secondary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                },
                headlineContent = {
                    Text(
                        text = device.name,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                supportingContent = if (caps.isNotEmpty()) {
                    {
                        Text(
                            text = caps,
                            style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    null
                },
                trailingContent = {
                    RadioButton(
                        selected = isSelected,
                        onClick = { onSelectOutput(device.id) },
                    )
                },
            )
        }
    }
}

fun outputDeviceIcon(type: AudioOutputType): ImageVector = when (type) {
    AudioOutputType.USB_DAC -> Icons.Default.Usb
    AudioOutputType.BLUETOOTH -> Icons.Default.BluetoothAudio
    AudioOutputType.WIRED -> Icons.Default.Headphones
    AudioOutputType.HDMI -> Icons.Default.SettingsInputHdmi
    AudioOutputType.SPEAKER, AudioOutputType.OTHER -> Icons.Default.Speaker
}
