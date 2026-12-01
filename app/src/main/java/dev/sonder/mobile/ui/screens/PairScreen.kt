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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import dev.sonder.mobile.data.DiscoveredServer
import dev.sonder.mobile.data.PairedServerConfig
import dev.sonder.mobile.data.PairingPayload
import dev.sonder.mobile.data.PairingUriParser
import dev.sonder.mobile.data.PinnedTlsFactory
import dev.sonder.mobile.data.ServerDiscovery
import dev.sonder.mobile.data.SonderApiClient
import dev.sonder.mobile.ui.theme.SonderFiguresStyle
import dev.sonder.mobile.ui.theme.SonderTokens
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

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            scannerOpen = true
            errorMessage = null
        } else {
            errorMessage = "Camera permission is required to scan QR codes."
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SonderTokens.Canvas)
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Text(
            text = "Sonder",
            style = MaterialTheme.typography.displayLarge,
        )
        Text(
            text = "Pair with Sonder Desktop over encrypted LAN HTTPS to stream your lossless library.",
            style = MaterialTheme.typography.bodySmall,
        )

        if (scannerOpen) {
            QrScannerBox(
                onScanned = { raw ->
                    val parsed = PairingUriParser.parse(raw)
                    parsed.onSuccess { payload ->
                        scannerOpen = false
                        host = payload.host
                        port = payload.port.toString()
                        code = payload.code
                        fingerprint = payload.fingerprint
                        submitPairing(payload)
                    }.onFailure { err ->
                        errorMessage = err.message
                    }
                },
                onClose = { scannerOpen = false },
            )
        } else {
            Button(
                onClick = {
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
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SonderTokens.Ink,
                    contentColor = SonderTokens.Canvas,
                ),
                shape = MaterialTheme.shapes.medium,
            ) {
                Text("Scan Pairing QR Code")
            }
        }

        if (discovered.isNotEmpty()) {
            DiscoveredServersCard(
                servers = discovered,
                onSelect = { srv ->
                    host = srv.host
                    port = srv.port.toString()
                },
            )
        }

        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Manual Pairing",
                    style = MaterialTheme.typography.titleMedium,
                )

                val fieldColors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = SonderTokens.Ink,
                    unfocusedTextColor = SonderTokens.Ink,
                    focusedBorderColor = SonderTokens.Ink2,
                    unfocusedBorderColor = SonderTokens.Hairline,
                    focusedLabelColor = SonderTokens.Ink2,
                    unfocusedLabelColor = SonderTokens.Ink3,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = host,
                        onValueChange = { host = it },
                        label = { Text("Host IP") },
                        singleLine = true,
                        colors = fieldColors,
                        textStyle = SonderFiguresStyle.copy(color = SonderTokens.Ink),
                        modifier = Modifier.weight(1.7f),
                    )
                    OutlinedTextField(
                        value = port,
                        onValueChange = { port = it },
                        label = { Text("Port") },
                        singleLine = true,
                        colors = fieldColors,
                        textStyle = SonderFiguresStyle.copy(color = SonderTokens.Ink),
                        modifier = Modifier.weight(1f),
                    )
                }

                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = { Text("One-Time Pairing Code") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = fingerprint,
                    onValueChange = { fingerprint = it },
                    label = { Text("TLS SHA-256 Fingerprint (64 hex)") },
                    singleLine = true,
                    colors = fieldColors,
                    textStyle = SonderFiguresStyle.copy(color = SonderTokens.Ink),
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = deviceName,
                    onValueChange = { deviceName = it.take(64) },
                    label = { Text("Device Name") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (errorMessage != null) {
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = SonderTokens.Error,
                    )
                }

                Button(
                    onClick = {
                        val portNum = port.trim().toIntOrNull()
                        if (host.isBlank() || portNum == null || portNum !in 1024..65535) {
                            errorMessage = "Enter a valid host IP and port (1024–65535)."
                            return@Button
                        }
                        if (code.isBlank() || fingerprint.trim().length != 64) {
                            errorMessage = "Enter the pairing code and full 64-character SHA-256 fingerprint."
                            return@Button
                        }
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
                    enabled = !pairing,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.small,
                ) {
                    if (pairing) {
                        CircularProgressIndicator(
                            color = SonderTokens.Canvas,
                            strokeWidth = 2.dp,
                            modifier = Modifier.height(18.dp),
                        )
                    } else {
                        Text("Pair & Connect")
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoveredServersCard(
    servers: List<DiscoveredServer>,
    onSelect: (DiscoveredServer) -> Unit,
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Discovered on LAN (mDNS)",
                style = MaterialTheme.typography.titleMedium,
            )
            servers.forEach { srv ->
                Card(
                    onClick = { onSelect(srv) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.small,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = {
                            Text(srv.displayName, style = MaterialTheme.typography.bodyMedium)
                        },
                        supportingContent = {
                            Text(
                                text = "${srv.host}:${srv.port}",
                                style = SonderFiguresStyle.copy(color = SonderTokens.Ink2),
                            )
                        },
                        trailingContent = {
                            Text("Select", style = MaterialTheme.typography.labelSmall, color = SonderTokens.Ok)
                        },
                    )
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
    val context = LocalContext.current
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
                Text("Point camera at Sonder Desktop QR", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(1.dp))
                OutlinedButton(onClick = onClose) {
                    Text("Cancel")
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
