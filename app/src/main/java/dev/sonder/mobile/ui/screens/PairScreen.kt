package dev.sonder.mobile.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import dev.sonder.mobile.R
import dev.sonder.mobile.data.DiscoveredServer
import dev.sonder.mobile.data.PairedServerConfig
import dev.sonder.mobile.data.PairingPayload
import dev.sonder.mobile.data.PairingUriParser
import dev.sonder.mobile.data.PinnedTlsFactory
import dev.sonder.mobile.data.ServerDiscovery
import dev.sonder.mobile.data.SonderApiClient
import dev.sonder.mobile.ui.components.SonderGroupedListContainer
import dev.sonder.mobile.ui.theme.SonderFiguresStyle
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

@Composable
fun PairScreen(
    onPaired: (PairedServerConfig) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val discovery = remember(context) { ServerDiscovery(context) }
    val discovered by discovery.discover().collectAsState(initial = emptyList())

    var scannerOpen by remember { mutableStateOf(false) }
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("48210") }
    var code by remember { mutableStateOf("") }
    var fingerprint by remember { mutableStateOf("") }
    var deviceName by remember {
        mutableStateOf(
            Build.MODEL?.takeIf { it.isNotBlank() }?.take(64) ?: "Android Device",
        )
    }
    var pairing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var hostError by remember { mutableStateOf(false) }
    var credentialError by remember { mutableStateOf(false) }

    val cameraErrorText = stringResource(R.string.pair_error_camera)
    val hostPortErrorText = stringResource(R.string.pair_error_host_port)
    val codeFingerprintErrorText = stringResource(R.string.pair_error_code_fingerprint)

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            scannerOpen = true
            errorMessage = null
        } else {
            errorMessage = cameraErrorText
        }
    }

    fun submitPairing(payload: PairingPayload) {
        if (pairing) return
        pairing = true
        errorMessage = null
        scope.launch {
            runCatching {
                val client = PinnedTlsFactory.buildPinnedClient(payload.fingerprint)
                val api = SonderApiClient("https://${payload.host}:${payload.port}", client)
                val resp = api.pair(payload.code, deviceName.trim().ifEmpty { "Android Device" })
                PairedServerConfig(
                    host = payload.host,
                    port = payload.port,
                    fingerprint = payload.fingerprint,
                    serverName = resp.serverName,
                    deviceId = resp.deviceId,
                    token = resp.token,
                )
            }.onSuccess { config ->
                pairing = false
                onPaired(config)
            }.onFailure { err ->
                pairing = false
                errorMessage = err.message ?: "Pairing failed"
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        val isExpanded = maxWidth >= 840.dp
        val maxContentWidth = if (isExpanded) 960.dp else 560.dp

        Column(
            modifier = Modifier
                .widthIn(max = maxContentWidth)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.displayLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.pair_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (isExpanded) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        QrSection(
                            scannerOpen = scannerOpen,
                            onOpenScanner = {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.CAMERA,
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    scannerOpen = true
                                } else {
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                            },
                            onCloseScanner = { scannerOpen = false },
                            onScanned = { raw ->
                                PairingUriParser.parse(raw).onSuccess { payload ->
                                    scannerOpen = false
                                    host = payload.host
                                    port = payload.port.toString()
                                    code = payload.code
                                    fingerprint = payload.fingerprint
                                    hostError = false
                                    credentialError = false
                                    submitPairing(payload)
                                }.onFailure { err ->
                                    errorMessage = err.message
                                }
                            },
                        )
                        LanDiscoverySection(
                            servers = discovered,
                            onSelect = { srv ->
                                host = srv.host
                                port = srv.port.toString()
                                hostError = false
                            },
                        )
                    }
                    ManualPairingCard(
                        modifier = Modifier.weight(1f),
                        host = host,
                        port = port,
                        code = code,
                        fingerprint = fingerprint,
                        deviceName = deviceName,
                        pairing = pairing,
                        errorMessage = errorMessage,
                        hostError = hostError,
                        credentialError = credentialError,
                        onHostChange = { host = it; hostError = false },
                        onPortChange = { port = it; hostError = false },
                        onCodeChange = { code = it; credentialError = false },
                        onFingerprintChange = { fingerprint = it; credentialError = false },
                        onDeviceNameChange = { deviceName = it.take(64) },
                        onSubmit = {
                            val portNum = port.trim().toIntOrNull()
                            if (host.isBlank() || portNum == null || portNum !in 1024..65535) {
                                hostError = true
                                errorMessage = hostPortErrorText
                                return@ManualPairingCard
                            }
                            if (code.isBlank() || fingerprint.trim().length != 64) {
                                credentialError = true
                                errorMessage = codeFingerprintErrorText
                                return@ManualPairingCard
                            }
                            hostError = false
                            credentialError = false
                            submitPairing(
                                PairingPayload(
                                    host = host.trim(),
                                    port = portNum,
                                    code = code.trim(),
                                    fingerprint = fingerprint.trim().lowercase(),
                                    serverName = host.trim(),
                                ),
                            )
                        },
                    )
                }
            } else {
                QrSection(
                    scannerOpen = scannerOpen,
                    onOpenScanner = {
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA,
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) {
                            scannerOpen = true
                        } else {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    onCloseScanner = { scannerOpen = false },
                    onScanned = { raw ->
                        PairingUriParser.parse(raw).onSuccess { payload ->
                            scannerOpen = false
                            host = payload.host
                            port = payload.port.toString()
                            code = payload.code
                            fingerprint = payload.fingerprint
                            hostError = false
                            credentialError = false
                            submitPairing(payload)
                        }.onFailure { err ->
                            errorMessage = err.message
                        }
                    },
                )
                LanDiscoverySection(
                    servers = discovered,
                    onSelect = { srv ->
                        host = srv.host
                        port = srv.port.toString()
                        hostError = false
                    },
                )
                ManualPairingCard(
                    modifier = Modifier.fillMaxWidth(),
                    host = host,
                    port = port,
                    code = code,
                    fingerprint = fingerprint,
                    deviceName = deviceName,
                    pairing = pairing,
                    errorMessage = errorMessage,
                    hostError = hostError,
                    credentialError = credentialError,
                    onHostChange = { host = it; hostError = false },
                    onPortChange = { port = it; hostError = false },
                    onCodeChange = { code = it; credentialError = false },
                    onFingerprintChange = { fingerprint = it; credentialError = false },
                    onDeviceNameChange = { deviceName = it.take(64) },
                    onSubmit = {
                        val portNum = port.trim().toIntOrNull()
                        if (host.isBlank() || portNum == null || portNum !in 1024..65535) {
                            hostError = true
                            errorMessage = hostPortErrorText
                            return@ManualPairingCard
                        }
                        if (code.isBlank() || fingerprint.trim().length != 64) {
                            credentialError = true
                            errorMessage = codeFingerprintErrorText
                            return@ManualPairingCard
                        }
                        hostError = false
                        credentialError = false
                        submitPairing(
                            PairingPayload(
                                host = host.trim(),
                                port = portNum,
                                code = code.trim(),
                                fingerprint = fingerprint.trim().lowercase(),
                                serverName = host.trim(),
                            ),
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun QrSection(
    scannerOpen: Boolean,
    onOpenScanner: () -> Unit,
    onCloseScanner: () -> Unit,
    onScanned: (String) -> Unit,
) {
    if (scannerOpen) {
        QrScannerBox(
            onScanned = onScanned,
            onClose = onCloseScanner,
        )
    } else {
        Button(
            onClick = onOpenScanner,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            shape = MaterialTheme.shapes.medium,
        ) {
            Icon(
                imageVector = Icons.Default.QrCodeScanner,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.pair_scan_qr))
        }
    }
}

@Composable
private fun LanDiscoverySection(
    servers: List<DiscoveredServer>,
    onSelect: (DiscoveredServer) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.pair_lan_discovery_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        SonderGroupedListContainer {
            if (servers.isEmpty()) {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    },
                    headlineContent = {
                        Text(
                            text = stringResource(R.string.pair_lan_scanning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
            } else {
                servers.forEachIndexed { idx, srv ->
                    ListItem(
                        modifier = Modifier.clickable { onSelect(srv) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Default.Computer,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                            )
                        },
                        headlineContent = {
                            Text(
                                text = srv.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        },
                        supportingContent = {
                            Text(
                                text = "${srv.host}:${srv.port}",
                                style = SonderFiguresStyle.merge(MaterialTheme.typography.bodySmall),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        trailingContent = {
                            Text(
                                text = stringResource(R.string.action_select),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        },
                    )
                    if (idx < servers.lastIndex) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ManualPairingCard(
    host: String,
    port: String,
    code: String,
    fingerprint: String,
    deviceName: String,
    pairing: Boolean,
    errorMessage: String?,
    hostError: Boolean,
    credentialError: Boolean,
    onHostChange: (String) -> Unit,
    onPortChange: (String) -> Unit,
    onCodeChange: (String) -> Unit,
    onFingerprintChange: (String) -> Unit,
    onDeviceNameChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ElevatedCard(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.pair_manual_title),
                style = MaterialTheme.typography.titleMedium,
            )

            val fieldColors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                errorBorderColor = MaterialTheme.colorScheme.error,
                focusedLabelColor = MaterialTheme.colorScheme.primary,
                unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                cursorColor = MaterialTheme.colorScheme.primary,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = host,
                    onValueChange = onHostChange,
                    label = { Text(stringResource(R.string.pair_host_label)) },
                    singleLine = true,
                    isError = hostError,
                    colors = fieldColors,
                    textStyle = SonderFiguresStyle.merge(MaterialTheme.typography.bodyLarge),
                    modifier = Modifier.weight(1.7f),
                )
                OutlinedTextField(
                    value = port,
                    onValueChange = onPortChange,
                    label = { Text(stringResource(R.string.pair_port_label)) },
                    singleLine = true,
                    isError = hostError,
                    colors = fieldColors,
                    textStyle = SonderFiguresStyle.merge(MaterialTheme.typography.bodyLarge),
                    modifier = Modifier.weight(1f),
                )
            }

            OutlinedTextField(
                value = code,
                onValueChange = onCodeChange,
                label = { Text(stringResource(R.string.pair_code_label)) },
                singleLine = true,
                isError = credentialError,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = fingerprint,
                onValueChange = onFingerprintChange,
                label = { Text(stringResource(R.string.pair_fingerprint_label)) },
                singleLine = true,
                isError = credentialError,
                colors = fieldColors,
                textStyle = SonderFiguresStyle.merge(MaterialTheme.typography.bodyLarge),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = deviceName,
                onValueChange = onDeviceNameChange,
                label = { Text(stringResource(R.string.pair_device_name_label)) },
                singleLine = true,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )

            if (errorMessage != null) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            Button(
                onClick = onSubmit,
                enabled = !pairing,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                if (pairing) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                    )
                } else {
                    Text(stringResource(R.string.pair_submit))
                }
            }
        }
    }
}

@Composable
private fun QrScannerBox(
    onScanned: (String) -> Unit,
    onClose: () -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    var handled by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { executor.shutdown() }
    }

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp)
                    .clip(RoundedCornerShape(12.dp)),
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        val previewView = PreviewView(ctx)
                        val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                        cameraProviderFuture.addListener(
                            {
                                val provider = cameraProviderFuture.get()
                                val preview = Preview.Builder().build().also {
                                    it.surfaceProvider = previewView.surfaceProvider
                                }
                                val analysis = ImageAnalysis.Builder()
                                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                    .build()
                                    .also { analyzer ->
                                        analyzer.setAnalyzer(executor) { imageProxy ->
                                            if (!handled) {
                                                decodeQr(imageProxy)?.let { qrText ->
                                                    handled = true
                                                    previewView.post { onScanned(qrText) }
                                                }
                                            }
                                            imageProxy.close()
                                        }
                                    }
                                runCatching {
                                    provider.unbindAll()
                                    provider.bindToLifecycle(
                                        lifecycleOwner,
                                        CameraSelector.DEFAULT_BACK_CAMERA,
                                        preview,
                                        analysis,
                                    )
                                }
                            },
                            ContextCompat.getMainExecutor(ctx),
                        )
                        previewView
                    },
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.pair_qr_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )
                OutlinedButton(onClick = onClose) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        }
    }
}

private fun decodeQr(image: ImageProxy): String? {
    val plane = image.planes.firstOrNull() ?: return null
    val buffer = plane.buffer
    val data = ByteArray(buffer.remaining())
    buffer.get(data)
    val source = PlanarYUVLuminanceSource(
        data,
        image.width,
        image.height,
        0,
        0,
        image.width,
        image.height,
        false,
    )
    val bitmap = BinaryBitmap(HybridBinarizer(source))
    val reader = MultiFormatReader().apply {
        setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE)))
    }
    return runCatching { reader.decodeWithState(bitmap).text }.getOrNull()
}
