package dev.sonder.mobile.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.sonder.mobile.R
import dev.sonder.mobile.playback.AutoEqEntry
import dev.sonder.mobile.playback.AutoEqRepository
import dev.sonder.mobile.playback.DspBandKind
import dev.sonder.mobile.playback.DspCrossfeedPreset
import dev.sonder.mobile.playback.DspPeqBand
import dev.sonder.mobile.playback.DspReplayGainMode
import dev.sonder.mobile.playback.DspSettings
import dev.sonder.mobile.playback.RustCoreBridge
import dev.sonder.mobile.ui.theme.SonderFiguresStyle
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DspSheet(
    settings: DspSettings,
    onUpdateSettings: (DspSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val autoEqRepo = remember(context) { AutoEqRepository(context) }

    var showApoDialog by remember { mutableStateOf(false) }
    var apoInputText by remember { mutableStateOf("") }
    var apoError by remember { mutableStateOf<String?>(null) }

    var autoEqQuery by remember { mutableStateOf("") }
    var autoEqResults by remember { mutableStateOf<List<AutoEqEntry>>(emptyList()) }
    var autoEqLoading by remember { mutableStateOf(false) }
    var autoEqError by remember { mutableStateOf<String?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
        if (text != null) {
            apoInputText = text
            apoError = null
            showApoDialog = true
        }
    }

    if (showApoDialog) {
        AlertDialog(
            onDismissRequest = { showApoDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.dsp_peq_import_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = apoInputText,
                        onValueChange = {
                            apoInputText = it
                            apoError = null
                        },
                        placeholder = { Text(stringResource(R.string.dsp_peq_import_placeholder)) },
                        minLines = 4,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(
                        onClick = { filePicker.launch(arrayOf("text/plain", "*/*")) },
                    ) {
                        Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text(stringResource(R.string.dsp_peq_import_pick_file))
                    }
                    if (apoError != null) {
                        Text(
                            text = apoError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsed = RustCoreBridge.parseApoPreset(apoInputText)
                        if (parsed == null) {
                            apoError = "Could not parse EqualizerAPO text."
                        } else {
                            val (preamp, bands) = parsed
                            onUpdateSettings(
                                settings.copy(
                                    enabled = true,
                                    peqEnabled = true,
                                    peqPreampDb = preamp,
                                    peqBands = bands,
                                    peqPresetName = "EqualizerAPO",
                                ),
                            )
                            showApoDialog = false
                        }
                    },
                ) {
                    Text(stringResource(R.string.dsp_peq_import_apply))
                }
            },
            dismissButton = {
                TextButton(onClick = { showApoDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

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
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Equalizer,
                    contentDescription = null,
                    tint = if (settings.isEffectivelyActive()) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.secondary
                    },
                )
                Text(
                    text = stringResource(R.string.dsp_title),
                    style = MaterialTheme.typography.titleLarge,
                )
            }

            // Master DSP Enable / Bypass
            SonderGroupedListContainer {
                ListItem(
                    modifier = Modifier.clickable {
                        onUpdateSettings(settings.copy(enabled = !settings.enabled))
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = {
                        Text(
                            text = stringResource(R.string.dsp_master_enable),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    },
                    supportingContent = {
                        Text(
                            text = if (settings.enabled) {
                                stringResource(R.string.dsp_master_active_hint)
                            } else {
                                stringResource(R.string.dsp_master_bypass_hint)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = settings.enabled,
                            onCheckedChange = { onUpdateSettings(settings.copy(enabled = it)) },
                        )
                    },
                )
            }

            // Parametric EQ
            Text(
                text = stringResource(R.string.dsp_peq_section),
                style = MaterialTheme.typography.titleMedium,
            )
            SonderGroupedListContainer {
                ListItem(
                    modifier = Modifier.clickable {
                        onUpdateSettings(settings.copy(peqEnabled = !settings.peqEnabled))
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = {
                        Text(
                            text = settings.peqPresetName ?: stringResource(R.string.dsp_peq_section),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    supportingContent = {
                        Text(
                            text = stringResource(
                                R.string.dsp_peq_preamp,
                                "%.1f".format(settings.peqPreampDb),
                            ),
                            style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = settings.peqEnabled,
                            onCheckedChange = { onUpdateSettings(settings.copy(peqEnabled = it)) },
                        )
                    },
                )

                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Slider(
                        value = settings.peqPreampDb.toFloat(),
                        onValueChange = { value ->
                            val rounded = (value * 10f).roundToInt() / 10.0
                            onUpdateSettings(settings.copy(peqPreampDb = rounded))
                        },
                        valueRange = -12f..6f,
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            onClick = { showApoDialog = true },
                        ) {
                            Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(6.dp))
                            Text(stringResource(R.string.dsp_peq_import_apo))
                        }

                        if (settings.peqBands.size < DspSettings.MAX_PEQ_BANDS) {
                            OutlinedButton(
                                onClick = {
                                    val updated = settings.peqBands + DspPeqBand(
                                        kind = DspBandKind.Peak,
                                        freqHz = 1_000.0,
                                        gainDb = 0.0,
                                        q = 1.0,
                                    )
                                    onUpdateSettings(
                                        settings.copy(
                                            peqEnabled = true,
                                            peqBands = updated,
                                        ),
                                    )
                                },
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(6.dp))
                                Text(stringResource(R.string.dsp_peq_add_band))
                            }
                        }
                    }
                }

                settings.peqBands.forEachIndexed { idx, band ->
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    PeqBandRow(
                        index = idx,
                        band = band,
                        onUpdate = { updated ->
                            val next = settings.peqBands.toMutableList()
                            next[idx] = updated
                            onUpdateSettings(settings.copy(peqBands = next))
                        },
                        onRemove = {
                            val next = settings.peqBands.toMutableList()
                            next.removeAt(idx)
                            onUpdateSettings(settings.copy(peqBands = next))
                        },
                    )
                }
            }

            // AutoEQ Headphone Search
            Text(
                text = stringResource(R.string.dsp_autoeq_section),
                style = MaterialTheme.typography.titleMedium,
            )
            SonderGroupedListContainer {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = autoEqQuery,
                            onValueChange = { autoEqQuery = it },
                            placeholder = { Text(stringResource(R.string.dsp_autoeq_search_hint)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        FilledTonalButton(
                            enabled = !autoEqLoading && autoEqQuery.isNotBlank(),
                            onClick = {
                                autoEqLoading = true
                                autoEqError = null
                                scope.launch {
                                    autoEqRepo.search(autoEqQuery, limit = 12)
                                        .onSuccess { autoEqResults = it }
                                        .onFailure { autoEqError = it.localizedMessage ?: "AutoEQ search failed" }
                                    autoEqLoading = false
                                }
                            },
                        ) {
                            Icon(Icons.Default.Search, contentDescription = stringResource(R.string.dsp_autoeq_search_action))
                        }
                    }

                    if (autoEqError != null) {
                        Text(
                            text = autoEqError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    autoEqResults.forEach { entry ->
                        ListItem(
                            modifier = Modifier.clickable {
                                autoEqLoading = true
                                autoEqError = null
                                scope.launch {
                                    autoEqRepo.fetchParametricEq(entry)
                                        .onSuccess { apoText ->
                                            val parsed = RustCoreBridge.parseApoPreset(apoText)
                                            if (parsed != null) {
                                                onUpdateSettings(
                                                    settings.copy(
                                                        enabled = true,
                                                        peqEnabled = true,
                                                        peqPreampDb = parsed.first,
                                                        peqBands = parsed.second,
                                                        peqPresetName = "${entry.name} (${entry.source})",
                                                    ),
                                                )
                                            } else {
                                                autoEqError = "Failed to parse AutoEQ preset"
                                            }
                                        }
                                        .onFailure {
                                            autoEqError = it.localizedMessage ?: "Failed to fetch AutoEQ"
                                        }
                                    autoEqLoading = false
                                }
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = {
                                Icon(Icons.Default.Headphones, contentDescription = null)
                            },
                            headlineContent = {
                                Text(
                                    text = entry.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            supportingContent = {
                                val rigText = entry.rig?.let { " · $it" }.orEmpty()
                                Text(
                                    text = "${entry.source}$rigText",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                        )
                    }
                }
            }

            // Crossfeed
            Text(
                text = stringResource(R.string.dsp_crossfeed_section),
                style = MaterialTheme.typography.titleMedium,
            )
            SonderGroupedListContainer {
                ListItem(
                    modifier = Modifier.clickable {
                        onUpdateSettings(settings.copy(crossfeedEnabled = !settings.crossfeedEnabled))
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = {
                        Text(
                            text = stringResource(R.string.dsp_crossfeed_section),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    },
                    supportingContent = {
                        Text(
                            text = settings.crossfeedPreset.label,
                            style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = settings.crossfeedEnabled,
                            onCheckedChange = { onUpdateSettings(settings.copy(crossfeedEnabled = it)) },
                        )
                    },
                )
                FlowRow(
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    DspCrossfeedPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = settings.crossfeedPreset == preset,
                            onClick = {
                                onUpdateSettings(
                                    settings.copy(
                                        crossfeedEnabled = true,
                                        crossfeedPreset = preset,
                                    ),
                                )
                            },
                            label = { Text(preset.name) },
                        )
                    }
                }
            }

            // ReplayGain
            Text(
                text = stringResource(R.string.dsp_replaygain_section),
                style = MaterialTheme.typography.titleMedium,
            )
            SonderGroupedListContainer {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        val modes = DspReplayGainMode.entries
                        modes.forEachIndexed { idx, mode ->
                            SegmentedButton(
                                selected = settings.replayGainMode == mode,
                                onClick = { onUpdateSettings(settings.copy(replayGainMode = mode)) },
                                shape = SegmentedButtonDefaults.itemShape(index = idx, count = modes.size),
                            ) {
                                Text(mode.label)
                            }
                        }
                    }

                    Text(
                        text = stringResource(
                            R.string.dsp_replaygain_preamp,
                            "%.1f".format(settings.replayGainPreampDb),
                        ),
                        style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Slider(
                        value = settings.replayGainPreampDb.toFloat(),
                        onValueChange = { value ->
                            val rounded = (value * 10f).roundToInt() / 10.0
                            onUpdateSettings(settings.copy(replayGainPreampDb = rounded))
                        },
                        valueRange = -6f..6f,
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PeqBandRow(
    index: Int,
    band: DspPeqBand,
    onUpdate: (DspPeqBand) -> Unit,
    onRemove: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "Band ${index + 1} · ${band.kind.label} · ${band.freqHz.roundToInt()} Hz · ${"%.1f".format(band.gainDb)} dB · Q ${"%.2f".format(band.q)}",
                style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Switch(
                checked = band.enabled,
                onCheckedChange = { onUpdate(band.copy(enabled = it)) },
            )
            IconButton(onClick = onRemove) {
                Icon(Icons.Default.DeleteOutline, contentDescription = null)
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(
                DspBandKind.Peak,
                DspBandKind.LowShelf,
                DspBandKind.HighShelf,
                DspBandKind.LowPass,
                DspBandKind.HighPass,
            ).forEach { kind ->
                FilterChip(
                    selected = band.kind == kind,
                    onClick = { onUpdate(band.copy(kind = kind)) },
                    label = { Text(kind.label) },
                )
            }
        }

        Slider(
            value = band.freqHz.toFloat().coerceIn(20f, 20_000f),
            onValueChange = { onUpdate(band.copy(freqHz = it.roundToInt().toDouble())) },
            valueRange = 20f..20_000f,
        )
        Slider(
            value = band.gainDb.toFloat().coerceIn(-12f, 12f),
            onValueChange = { v ->
                val rounded = (v * 10f).roundToInt() / 10.0
                onUpdate(band.copy(gainDb = rounded))
            },
            valueRange = -12f..12f,
        )
        Slider(
            value = band.q.toFloat().coerceIn(0.2f, 10f),
            onValueChange = { v ->
                val rounded = (v * 100f).roundToInt() / 100.0
                onUpdate(band.copy(q = rounded))
            },
            valueRange = 0.2f..10f,
        )
    }
}
