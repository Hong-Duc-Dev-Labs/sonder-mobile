package dev.sonder.mobile.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import dev.sonder.mobile.data.TrackDto
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import uniffi.sonder_mobile_core.ProgressiveStreamControl
import uniffi.sonder_mobile_core.RustAudioDecoder
import uniffi.sonder_mobile_core.TrackReplayGain
import uniffi.sonder_mobile_core.UsbDirectAudioSink
import uniffi.sonder_mobile_core.UsbDirectPlayer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/**
 * Native Rust [PlaybackBackend] streaming PCM and DSD-to-PCM decoded via `sonder-decode` /
 * `sonder-dsp` (UniFFI) into Android [AudioTrack] or [UsbDirectAudioSink], paired with
 * [UsbBitPerfectHelper], [UsbDirectController], and [SonderPlaybackService]'s
 * [androidx.media3.session.MediaSession].
 */
class RustPlaybackBackend(private val context: Context) : PlaybackBackend {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val usbHelper = UsbBitPerfectHelper(context)
    private val usbDirectController = UsbDirectController(context)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val streamCache = RemoteStreamCache(File(context.cacheDir, "stream_cache"))

    @Volatile
    var onFallbackToMedia3: ((List<TrackDto>, Int) -> Unit)? = null

    private val _state = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = _state.asStateFlow()

    @Volatile
    private var streamUrlResolver: (Long) -> String = { "" }

    @Volatile
    private var artUrlResolver: (String?) -> String? = { null }

    @Volatile
    private var pausedByUser = false

    @Volatile
    private var usbDirectEnabled = false

    @Volatile
    private var dspSettings = DspSettings()

    @Volatile
    private var activeDecoder: RustAudioDecoder? = null

    @Volatile
    private var activeTrack: AudioTrack? = null

    @Volatile
    private var activeUsbSink: UsbDirectAudioSink? = null

    @Volatile
    private var activeUsbPlayer: UsbDirectPlayer? = null

    @Volatile
    private var activeUsbSession: UsbDirectSession? = null

    @Volatile
    private var activeProgressiveControl: ProgressiveStreamControl? = null

    @Volatile
    private var activeStreamHandle: RemoteStreamCache.StreamHandle? = null

    private var playbackJob: Job? = null
    private val playbackGeneration = AtomicLong(0L)
    private var activeGeneration: Long = 0L
    private var noisyReceiverRegistered = false
    private var volumeObserversRegistered = false
    private var focusRequest: AudioFocusRequest? = null
    private val stateLock = Any()

    @Volatile
    private var currentUsbVolume: Float = 1.0f

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action == ACTION_VOLUME_CHANGED) {
                val streamType = intent.getIntExtra(EXTRA_VOLUME_STREAM_TYPE, -1)
                if (streamType == AudioManager.STREAM_MUSIC || streamType == -1) {
                    syncUsbDirectVolumeFromSystem()
                }
            }
        }
    }

    private val volumeObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            syncUsbDirectVolumeFromSystem()
        }
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                pause()
            }
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            -> pause()
        }
    }

    fun currentArtUrl(artHash: String?): String? = artUrlResolver(artHash)

    init {
        currentUsbVolume = readSystemMusicVolumeNormalized()
        registerVolumeObservers()
        refreshAudioOutputsAndSignalPath()
        usbHelper.registerDeviceCallback {
            refreshAudioOutputsAndSignalPath()
        }
        usbDirectController.registerCallbacks(
            onTopologyChanged = {
                if (usbDirectController.findAudioDac() == null && activeUsbSink != null) {
                    closeUsbDirectResources()
                }
                refreshAudioOutputsAndSignalPath()
            },
            onPermissionResult = { granted ->
                refreshAudioOutputsAndSignalPath()
                if (granted && usbDirectEnabled) {
                    val cur = _state.value
                    if (cur.currentTrack != null && activeUsbSink == null) {
                        restartCurrentTrackPreservingPosition()
                    }
                }
            },
        )
    }

    override fun playQueue(
        tracks: List<TrackDto>,
        startIndex: Int,
        streamUrlOf: (Long) -> String,
        artUrlOf: (String?) -> String?,
    ) {
        if (tracks.isEmpty() || startIndex !in tracks.indices) return
        streamUrlResolver = streamUrlOf
        artUrlResolver = artUrlOf
        pausedByUser = false
        startTrackAt(tracks, startIndex)
    }

    private fun startTrackAt(tracks: List<TrackDto>, index: Int, initialSeekMs: Long = 0L) {
        val track = tracks.getOrNull(index) ?: return
        val prevJob = playbackJob
        playbackJob = null
        prevJob?.cancel()
        val generation = playbackGeneration.incrementAndGet()

        val selectedId = _state.value.selectedOutputId
        val snapshot = usbHelper.discoverOutputs(selectedId)
        val usbPreview = usbHelper.negotiateForTrack(track.sampleRate, track.bitDepth, selectedId)
        val dacInfo = usbDirectController.findAudioDac()
        _state.update {
            it.copy(
                queue = tracks,
                currentIndex = index,
                isPlaying = false,
                isBuffering = true,
                positionMs = initialSeekMs,
                durationMs = track.durationMs,
                errorMessage = null,
                signalPath = computeSignalPath(
                    track = track,
                    usbOutput = usbPreview,
                    isLocalSource = isLocalTrack(track.id),
                    usingRustDecoder = true,
                    dspSettings = dspSettings,
                ),
                availableOutputs = snapshot.outputs,
                activeOutput = snapshot.activeOutput,
                usbDirectEnabled = usbDirectEnabled,
                usbDirectPermissionNeeded = usbDirectEnabled && dacInfo != null && !dacInfo.hasPermission,
                usbDirectDacName = dacInfo?.displayName,
                usbDirectActive = false,
                dspSettings = dspSettings,
            )
        }

        playbackJob = scope.launch {
            prevJob?.cancelAndJoin()
            if (playbackGeneration.get() != generation) return@launch
            runTrackLoop(track, index, initialSeekMs, generation)
        }
    }

    private fun isCurrentGeneration(generation: Long): Boolean =
        scope.isActive && playbackGeneration.get() == generation

    private suspend fun openRemoteDecoderProgressively(
        streamHandle: RemoteStreamCache.StreamHandle,
        track: TrackDto,
        generation: Long,
    ): RustAudioDecoder? {
        val readyFile = runCatching { streamHandle.awaitReady() }
            .onFailure { err ->
                if (err !is CancellationException) {
                    Log.w(TAG, "Remote stream awaitReady failed for ${track.title}: ${err.message}", err)
                }
            }
            .getOrNull() ?: return null

        if (!isCurrentGeneration(generation)) return null

        val control = RustCoreBridge.createProgressiveControl(streamHandle.contentLength)
        return if (control != null) {
            synchronized(stateLock) {
                if (playbackGeneration.get() != generation) {
                    runCatching {
                        control.cancel()
                        control.close()
                    }
                    return null
                }
                activeProgressiveControl = control
            }
            streamHandle.attachProgressSink(
                object : RemoteStreamCache.StreamHandle.StreamProgressSink {
                    override fun onProgress(bytesWritten: Long) {
                        control.notifyProgress(bytesWritten.toULong())
                    }

                    override fun onComplete(totalBytes: Long) {
                        control.markComplete(totalBytes.toULong())
                    }

                    override fun onFailed() {
                        control.markFailed()
                    }

                    override fun onCancelled() {
                        control.cancel()
                    }
                },
            )
            RustCoreBridge.openDecoderProgressivePath(readyFile.absolutePath, track.format, control)
        } else {
            openDecoderFromFile(readyFile, track.format)
        }
    }

    private fun readNextPcmChunk(
        targetBits: UInt,
        streamHandle: RemoteStreamCache.StreamHandle?,
        track: TrackDto,
    ): ByteArray? {
        val res = runCatching {
            synchronized(stateLock) {
                activeDecoder?.readPcmBytes(targetBits, CHUNK_FRAMES)
            }
        }
        return res.fold(
            onSuccess = { it },
            onFailure = { err ->
                if (streamHandle != null &&
                    !streamHandle.isComplete &&
                    !streamHandle.isCancelled &&
                    streamHandle.error == null
                ) {
                    Log.w(
                        TAG,
                        "Partial stream read hit EOF/decode error for ${track.title} at ${streamHandle.bytesWritten}B; awaiting more bytes: ${err.message}",
                    )
                    ByteArray(0)
                } else {
                    throw err
                }
            },
        )
    }

    private suspend fun runTrackLoop(
        track: TrackDto,
        trackIndex: Int,
        initialSeekMs: Long = 0L,
        generation: Long,
    ) {
        val url = streamUrlResolver(track.id)
        val isRemote = isRemoteStreamUrl(url)
        val isLocal = !isRemote
        var streamHandle: RemoteStreamCache.StreamHandle? = null

        try {
            streamHandle = if (isRemote) {
                streamCache.startStream(track.id, url).also { handle ->
                    synchronized(stateLock) {
                        if (playbackGeneration.get() != generation) {
                            handle.cancel()
                            return
                        }
                        activeGeneration = generation
                        activeStreamHandle = handle
                    }
                }
            } else {
                synchronized(stateLock) {
                    if (playbackGeneration.get() != generation) return
                    activeGeneration = generation
                }
                null
            }

            val decoder = if (streamHandle != null) {
                openRemoteDecoderProgressively(streamHandle, track, generation)
            } else {
                openDecoder(url, track.format)
            }

            if (!isCurrentGeneration(generation)) {
                decoder?.let {
                    runCatching {
                        it.closeDecoder()
                        it.close()
                    }
                }
                return
            }

            if (decoder == null) {
                Log.w(TAG, "Failed to open ${track.title} (${track.format}) with Rust decoder; isRemote=$isRemote")
                streamHandle?.cancel()
                val fallback = onFallbackToMedia3
                if (isRemote && fallback != null && isCurrentGeneration(generation)) {
                    fallback(_state.value.queue, trackIndex)
                    return
                }
                _state.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        errorMessage = "Failed to open ${track.title} with Rust decoder",
                    )
                }
                return
            }

            if (initialSeekMs > 0L) {
                runCatching { decoder.seekMs(initialSeekMs.toULong()) }
            }

            synchronized(stateLock) {
                if (playbackGeneration.get() != generation) {
                    runCatching {
                        decoder.closeDecoder()
                        decoder.close()
                    }
                    return
                }
                activeDecoder = decoder
                runCatching {
                    decoder.setDspConfig(dspSettings.toUniffi(), track.toTrackReplayGain())
                }
            }

            val info = decoder.formatInfo()
            val outRate = info.outputSampleRate.toInt().coerceAtLeast(8_000)
            val sourceBits = info.bitDepth.toInt().coerceAtLeast(16)
            val channels = info.channels.toInt().coerceIn(1, 2)

            val selectedId = _state.value.selectedOutputId
            val snapshot = usbHelper.discoverOutputs(selectedId)

            val initialVol = readSystemMusicVolumeNormalized().also { currentUsbVolume = it }
            val usbSession = if (usbDirectEnabled) {
                Log.i(TAG, "Attempting USB Direct openSession for ${track.title}: ${outRate}Hz/${sourceBits}bit/${channels}ch vol=${(initialVol * 100).roundToInt()}%")
                usbDirectController.openSession(outRate, sourceBits, channels, initialVol).also { sess ->
                    if (sess == null) {
                        Log.w(TAG, "USB Direct openSession returned null; falling back to AudioTrack")
                    }
                }
            } else {
                null
            }
            val usbSink = usbSession?.let { sess ->
                RustCoreBridge.openUsbDirectSink(
                    fd = sess.fd,
                    endpointAddress = sess.altSetting.endpoint.address,
                    maxPacketSize = sess.altSetting.endpoint.maxPacketSize,
                    interval = sess.altSetting.endpoint.interval,
                    isUac2 = sess.isUac2,
                    sampleRate = sess.sampleRate,
                    channels = channels,
                    subslotSize = sess.subslotSize,
                ) ?: run {
                    Log.e(TAG, "UsbDirectAudioSink.open failed for ${sess.deviceName}; closing USB session and falling back to AudioTrack")
                    sess.close()
                    null
                }
            }

            if (usbSession != null && usbSink != null) {
                val targetBits = (usbSession.subslotSize * 8).toInt()
                val initialLinearGain = if (usbSession.hardwareVolumeActive) {
                    1.0f
                } else {
                    UacVolumeMath.volumeToLinearGain(initialVol)
                }
                val usbPlayer = RustCoreBridge.startUsbDirectPlayer(
                    decoder = decoder,
                    sink = usbSink,
                    targetBits = targetBits,
                    initialPaused = pausedByUser,
                    initialVolumeLinear = initialLinearGain,
                )
                if (usbPlayer != null) {
                    synchronized(stateLock) {
                        if (playbackGeneration.get() != generation) {
                            runCatching {
                                usbPlayer.stop()
                                usbPlayer.close()
                            }
                            runCatching {
                                usbSink.closeSink()
                                usbSink.close()
                            }
                            runCatching { usbSession.close() }
                            return
                        }
                        activeUsbSession = usbSession
                        activeUsbSink = usbSink
                        activeUsbPlayer = usbPlayer
                    }
                    requestAudioFocus()
                    registerNoisyReceiver()

                    val directUsbStatus = UsbOutputStatus(
                        deviceName = usbSession.deviceName,
                        isUsbDac = true,
                        bitPerfectActive = true,
                        negotiatedSampleRate = usbSession.sampleRate,
                        negotiatedBitDepth = usbSession.bitDepth,
                        outputType = AudioOutputType.USB_DAC,
                        isUsbDirect = true,
                        uacLabel = usbSession.uacLabel,
                        usbVolumeMode = if (usbSession.hardwareVolumeActive) {
                            UsbVolumeMode.HARDWARE_UAC
                        } else {
                            UsbVolumeMode.DIGITAL_FALLBACK
                        },
                        usbVolumePercent = (initialVol * 100f).roundToInt().coerceIn(0, 100),
                    )

                    _state.update {
                        it.copy(
                            isPlaying = !pausedByUser,
                            isBuffering = false,
                            durationMs = info.durationMs.toLong().takeIf { d -> d > 0L } ?: track.durationMs,
                            errorMessage = null,
                            signalPath = computeSignalPath(
                                track = track,
                                usbOutput = directUsbStatus,
                                isLocalSource = isLocal,
                                usingRustDecoder = true,
                                dspSettings = dspSettings,
                            ),
                            availableOutputs = snapshot.outputs,
                            activeOutput = snapshot.activeOutput,
                            usbDirectEnabled = usbDirectEnabled,
                            usbDirectPermissionNeeded = false,
                            usbDirectDacName = usbSession.deviceName,
                            usbDirectActive = true,
                        )
                    }

                    var usbFailed = false
                    while (isCurrentGeneration(generation)) {
                        val status = usbPlayer.pollStatus()
                        if (status.error != null) {
                            Log.e(TAG, "USB Direct player error; falling back to AudioTrack: ${status.error}")
                            usbFailed = true
                            break
                        }
                        if (status.isFinished) {
                            closeUsbDirectResources()
                            advanceAfterCompletion(trackIndex)
                            return
                        }
                        _state.update { it.copy(positionMs = status.positionMs.toLong()) }
                        delay(200L)
                    }

                    if (!isCurrentGeneration(generation)) return
                    if (!usbFailed) return
                    // USB detached or write failed mid-stream: fall back gracefully to AudioTrack
                    closeUsbDirectResources()
                    _state.update { it.copy(usbDirectActive = false) }
                } else {
                    runCatching {
                        usbSink.closeSink()
                        usbSink.close()
                    }
                    runCatching { usbSession.close() }
                }
            }

            if (!isCurrentGeneration(generation)) return

            val usbStatus = usbHelper.negotiateForTrack(outRate, sourceBits, selectedId)
            val (encoding, targetBits, bytesPerSample) = choosePcmFormat(sourceBits, usbStatus)

            val audioTrack = createAudioTrack(outRate, channels, encoding, bytesPerSample)
                ?: createAudioTrack(outRate, channels, AudioFormat.ENCODING_PCM_16BIT, 2)
            if (audioTrack == null) {
                Log.e(TAG, "AudioTrack init failed for ${outRate}Hz/${channels}ch")
                _state.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        errorMessage = "AudioTrack init failed for ${outRate}Hz",
                    )
                }
                return
            }

            audioTrack.preferredDevice = usbHelper.findAudioDeviceInfo(selectedId)

            synchronized(stateLock) {
                if (playbackGeneration.get() != generation) {
                    runCatching { audioTrack.release() }
                    return
                }
                activeTrack = audioTrack
            }

            val actualTargetBits = when (audioTrack.audioFormat) {
                AudioFormat.ENCODING_PCM_16BIT -> 16u
                AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24u
                AudioFormat.ENCODING_PCM_32BIT -> 32u
                AudioFormat.ENCODING_PCM_FLOAT -> 0u
                else -> targetBits
            }

            requestAudioFocus()
            registerNoisyReceiver()
            if (!pausedByUser) {
                audioTrack.play()
                if (audioTrack.playState != AudioTrack.PLAYSTATE_PLAYING) {
                    Log.w(
                        TAG,
                        "AudioTrack.play() did not enter PLAYSTATE_PLAYING for ${track.title} (state=${audioTrack.state}, playState=${audioTrack.playState}, encoding=${audioTrack.audioFormat})",
                    )
                }
            }

            val dacInfo = usbDirectController.findAudioDac()
            _state.update {
                it.copy(
                    isPlaying = !pausedByUser,
                    isBuffering = false,
                    durationMs = info.durationMs.toLong().takeIf { d -> d > 0L } ?: track.durationMs,
                    errorMessage = null,
                    signalPath = computeSignalPath(
                        track = track,
                        usbOutput = usbStatus,
                        isLocalSource = isLocal,
                        usingRustDecoder = true,
                        dspSettings = dspSettings,
                    ),
                    availableOutputs = snapshot.outputs,
                    activeOutput = snapshot.activeOutput,
                    usbDirectEnabled = usbDirectEnabled,
                    usbDirectPermissionNeeded = usbDirectEnabled && dacInfo != null && !dacInfo.hasPermission,
                    usbDirectDacName = dacInfo?.displayName,
                    usbDirectActive = false,
                )
            }

            var totalBytesWritten = 0L
            var lastPositionUpdate = 0L
            while (isCurrentGeneration(generation)) {
                if (pausedByUser) {
                    delay(40L)
                    continue
                }

                val bytes = readNextPcmChunk(actualTargetBits, streamHandle, track) ?: break

                if (bytes.isEmpty()) {
                    if (awaitMoreStreamBytesIfPending(streamHandle, track)) {
                        continue
                    }
                    if (streamHandle?.error != null) {
                        throw streamHandle.error!!
                    }
                    if (!shouldAdvanceAfterEof(totalBytesWritten)) {
                        throw IllegalStateException(
                            "Decoder reached EOF with 0 PCM bytes written for ${track.title} (${track.format})",
                        )
                    }
                    // End of stream: drain & advance
                    runCatching { audioTrack.stop() }
                    advanceAfterCompletion(trackIndex)
                    return
                }

                totalBytesWritten += writePcmChunkToAudioTrack(
                    audioTrack = audioTrack,
                    bytes = bytes,
                    generation = generation,
                    trackTitle = track.title,
                )

                val now = System.currentTimeMillis()
                if (now - lastPositionUpdate >= 200L) {
                    lastPositionUpdate = now
                    val posMs = synchronized(stateLock) {
                        activeDecoder?.positionMs()?.toLong()
                    } ?: 0L
                    _state.update { it.copy(positionMs = posMs) }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.e(TAG, "Rust playback error for ${track.title}: ${t.message}", t)
            if (playbackGeneration.get() == generation) {
                _state.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        errorMessage = t.localizedMessage ?: "Rust playback error",
                    )
                }
            }
        } finally {
            closeResourcesForGeneration(generation)
            if (playbackGeneration.get() == generation && _state.value.isBuffering) {
                _state.update { it.copy(isBuffering = false) }
            }
        }
    }

    private fun advanceAfterCompletion(completedIndex: Int) {
        val current = _state.value
        val queue = current.queue
        if (queue.isEmpty()) return

        val nextIndex = when (current.repeatMode) {
            RepeatModeSetting.One -> completedIndex
            RepeatModeSetting.All -> if (current.shuffleEnabled && queue.size > 1) {
                Random.nextInt(queue.size)
            } else {
                (completedIndex + 1) % queue.size
            }
            RepeatModeSetting.Off -> if (current.shuffleEnabled && queue.size > 1) {
                Random.nextInt(queue.size)
            } else if (completedIndex + 1 < queue.size) {
                completedIndex + 1
            } else {
                -1
            }
        }

        if (nextIndex in queue.indices) {
            pausedByUser = false
            startTrackAt(queue, nextIndex)
        } else {
            _state.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    positionMs = 0L,
                )
            }
        }
    }

    private fun isLocalTrack(trackId: Long): Boolean =
        !isRemoteStreamUrl(streamUrlResolver(trackId))

    private suspend fun awaitMoreStreamBytesIfPending(
        streamHandle: RemoteStreamCache.StreamHandle?,
        track: TrackDto,
    ): Boolean {
        if (streamHandle == null || streamHandle.isComplete || streamHandle.isCancelled || streamHandle.error != null) {
            return false
        }
        val prevWritten = streamHandle.bytesWritten
        val lastPosMs = synchronized(stateLock) {
            activeDecoder?.positionMs()?.toLong()
        } ?: 0L

        _state.update { it.copy(isBuffering = true) }
        val ok = streamHandle.awaitMoreBytesOrComplete(
            afterBytes = prevWritten,
            minDeltaBytes = PROGRESSIVE_REOPEN_MIN_DELTA_BYTES,
        )
        _state.update { it.copy(isBuffering = false) }
        if (!ok) return false

        val reopened = openDecoderFromFile(streamHandle.file, track.format) ?: return false
        if (lastPosMs > 0L) {
            runCatching { reopened.seekMs(lastPosMs.toULong()) }
        }
        val previousDecoder = synchronized(stateLock) {
            val prev = activeDecoder
            activeDecoder = reopened
            runCatching {
                reopened.setDspConfig(dspSettings.toUniffi(), track.toTrackReplayGain())
            }
            prev
        }
        runCatching {
            previousDecoder?.closeDecoder()
            previousDecoder?.close()
        }
        return true
    }

    private suspend fun writePcmChunkToAudioTrack(
        audioTrack: AudioTrack,
        bytes: ByteArray,
        generation: Long,
        trackTitle: String,
    ): Int {
        if (audioTrack.audioFormat == AudioFormat.ENCODING_PCM_FLOAT) {
            // AudioTrack.write(byte[], ...) rejects ENCODING_PCM_FLOAT with ERROR_INVALID_OPERATION (-3).
            val floats = pcmBytesToFloatArray(bytes)
            var floatOffset = 0
            while (floatOffset < floats.size && isCurrentGeneration(generation) && !pausedByUser) {
                val written = audioTrack.write(
                    floats,
                    floatOffset,
                    floats.size - floatOffset,
                    AudioTrack.WRITE_BLOCKING,
                )
                if (written < 0) {
                    throw IllegalStateException(
                        "AudioTrack.write(float[]) failed with code $written for $trackTitle",
                    )
                }
                if (written == 0) {
                    delay(10L)
                    continue
                }
                floatOffset += written
            }
            return floatOffset * 4
        }

        var offset = 0
        while (offset < bytes.size && isCurrentGeneration(generation) && !pausedByUser) {
            val written = audioTrack.write(
                bytes,
                offset,
                bytes.size - offset,
                AudioTrack.WRITE_BLOCKING,
            )
            if (written < 0) {
                throw IllegalStateException(
                    "AudioTrack.write(byte[]) failed with code $written for $trackTitle (encoding=${audioTrack.audioFormat})",
                )
            }
            if (written == 0) {
                delay(10L)
                continue
            }
            offset += written
        }
        return offset
    }

    private fun openDecoderFromFile(file: File, extHint: String): RustAudioDecoder? =
        RustCoreBridge.openDecoderPath(file.absolutePath, extHint)

    private fun openDecoder(url: String, extHint: String): RustAudioDecoder? {
        if (url.isBlank()) return null
        return if (url.startsWith("file://")) {
            val path = Uri.parse(url).path ?: return null
            RustCoreBridge.openDecoderPath(path, extHint)
        } else {
            val uri = Uri.parse(url)
            runCatching {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    RustCoreBridge.openDecoderFd(pfd.fd, extHint)
                } ?: run {
                    Log.e(TAG, "openFileDescriptor returned null for $uri")
                    null
                }
            }.onFailure { err ->
                Log.e(TAG, "openDecoder failed for $uri (ext=$extHint): ${err.message}", err)
            }.getOrNull()
        }
    }

    private data class PcmFormatChoice(
        val encoding: Int,
        val targetBits: UInt,
        val bytesPerSample: Int,
    )

    private fun choosePcmFormat(sourceBits: Int, usbStatus: UsbOutputStatus): PcmFormatChoice {
        val negotiatedBits = if (usbStatus.bitPerfectActive) usbStatus.negotiatedBitDepth else null
        val desiredBits = negotiatedBits ?: sourceBits

        return when {
            desiredBits <= 16 -> PcmFormatChoice(AudioFormat.ENCODING_PCM_16BIT, 16u, 2)
            desiredBits == 24 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && usbStatus.bitPerfectActive ->
                PcmFormatChoice(AudioFormat.ENCODING_PCM_24BIT_PACKED, 24u, 3)
            desiredBits >= 32 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && usbStatus.bitPerfectActive ->
                PcmFormatChoice(AudioFormat.ENCODING_PCM_32BIT, 32u, 4)
            else -> PcmFormatChoice(AudioFormat.ENCODING_PCM_FLOAT, 0u, 4)
        }
    }

    private fun createAudioTrack(
        sampleRate: Int,
        channels: Int,
        encoding: Int,
        bytesPerSample: Int,
    ): AudioTrack? {
        val channelMask = if (channels == 1) {
            AudioFormat.CHANNEL_OUT_MONO
        } else {
            AudioFormat.CHANNEL_OUT_STEREO
        }
        val minBuf = AudioTrack.getMinBufferSize(sampleRate, channelMask, encoding)
        if (minBuf <= 0) return null
        val bufSize = maxOf(minBuf * 2, CHUNK_FRAMES.toInt() * channels * bytesPerSample * 4)

        return runCatching {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val format = AudioFormat.Builder()
                .setSampleRate(sampleRate)
                .setChannelMask(channelMask)
                .setEncoding(encoding)
                .build()
            val track = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            if (track.state == AudioTrack.STATE_INITIALIZED) {
                track
            } else {
                track.release()
                null
            }
        }.getOrNull()
    }

    override fun play() {
        pausedByUser = false
        synchronized(stateLock) {
            requestAudioFocus()
            runCatching { activeUsbPlayer?.setPaused(false) ?: activeUsbSink?.setPaused(false) }
            runCatching { activeTrack?.play() }
        }
        if (_state.value.currentTrack != null) {
            _state.update { it.copy(isPlaying = true) }
        }
    }

    override fun pause() {
        pausedByUser = true
        synchronized(stateLock) {
            runCatching { activeUsbPlayer?.setPaused(true) ?: activeUsbSink?.setPaused(true) }
            runCatching { activeTrack?.pause() }
        }
        _state.update { it.copy(isPlaying = false) }
    }

    override fun togglePlayPause() {
        if (_state.value.isPlaying) pause() else play()
    }

    override fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        synchronized(stateLock) {
            runCatching {
                val player = activeUsbPlayer
                if (player != null) {
                    player.seekMs(clamped.toULong())
                } else {
                    activeDecoder?.seekMs(clamped.toULong())
                    activeUsbSink?.flush()
                }
                activeTrack?.flush()
            }
        }
        _state.update { it.copy(positionMs = clamped) }
    }

    override fun next() {
        val s = _state.value
        if (s.queue.isEmpty()) return
        val nextIdx = if (s.shuffleEnabled && s.queue.size > 1) {
            Random.nextInt(s.queue.size)
        } else if (s.currentIndex + 1 < s.queue.size) {
            s.currentIndex + 1
        } else if (s.repeatMode == RepeatModeSetting.All) {
            0
        } else {
            return
        }
        pausedByUser = false
        startTrackAt(s.queue, nextIdx)
    }

    override fun previous() {
        val s = _state.value
        if (s.queue.isEmpty()) return
        if (s.positionMs > 3_000L) {
            seekTo(0L)
            return
        }
        val prevIdx = if (s.currentIndex - 1 >= 0) {
            s.currentIndex - 1
        } else if (s.repeatMode == RepeatModeSetting.All) {
            s.queue.lastIndex
        } else {
            0
        }
        pausedByUser = false
        startTrackAt(s.queue, prevIdx)
    }

    override fun cycleRepeatMode() {
        val next = when (_state.value.repeatMode) {
            RepeatModeSetting.Off -> RepeatModeSetting.All
            RepeatModeSetting.All -> RepeatModeSetting.One
            RepeatModeSetting.One -> RepeatModeSetting.Off
        }
        _state.update { it.copy(repeatMode = next) }
    }

    override fun toggleShuffle() {
        _state.update { it.copy(shuffleEnabled = !it.shuffleEnabled) }
    }

    override fun jumpToIndex(index: Int) {
        val q = _state.value.queue
        if (index !in q.indices) return
        pausedByUser = false
        startTrackAt(q, index)
    }

    override fun removeFromQueue(index: Int) {
        val q = _state.value.queue
        if (index !in q.indices) return
        if (q.size <= 1) {
            clearQueue()
            return
        }
        val mutable = q.toMutableList().also { it.removeAt(index) }
        val cur = _state.value.currentIndex
        if (index == cur) {
            val nextIdx = index.coerceAtMost(mutable.lastIndex)
            startTrackAt(mutable, nextIdx)
        } else {
            val newIndex = if (index < cur) cur - 1 else cur
            _state.update { it.copy(queue = mutable, currentIndex = newIndex) }
        }
    }

    override fun shuffleQueue() {
        val q = _state.value.queue
        val cur = _state.value.currentIndex
        if (q.size <= 1 || cur !in q.indices) return
        val shuffled = shuffleQueueKeepingCurrent(q, cur)
        _state.update { it.copy(queue = shuffled, currentIndex = 0) }
    }

    override fun clearQueue() {
        stop()
    }

    override fun updateTrackFavorite(trackId: Long, isFavorite: Boolean) {
        _state.update { s ->
            s.copy(queue = s.queue.map { if (it.id == trackId) it.copy(isFavorite = isFavorite) else it })
        }
    }

    override fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val q = _state.value.queue
        if (fromIndex !in q.indices || toIndex !in q.indices || fromIndex == toIndex) return
        val mutable = q.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        val cur = _state.value.currentIndex
        val newIndex = when {
            cur == fromIndex -> toIndex
            fromIndex < cur && toIndex >= cur -> cur - 1
            fromIndex > cur && toIndex <= cur -> cur + 1
            else -> cur
        }
        _state.update { it.copy(queue = mutable, currentIndex = newIndex) }
    }

    override fun selectAudioOutput(deviceId: Int?) {
        _state.update { it.copy(selectedOutputId = deviceId) }
        val deviceInfo = usbHelper.findAudioDeviceInfo(deviceId)
        synchronized(stateLock) {
            runCatching { activeTrack?.preferredDevice = deviceInfo }
        }
        refreshAudioOutputsAndSignalPath()
    }

    override fun setUsbDirectEnabled(enabled: Boolean) {
        if (usbDirectEnabled == enabled) return
        usbDirectEnabled = enabled
        if (enabled) {
            val dac = usbDirectController.findAudioDac()
            if (dac != null && !dac.hasPermission) {
                usbDirectController.requestPermission()
            }
        }
        refreshAudioOutputsAndSignalPath()
        if (_state.value.currentTrack != null) {
            restartCurrentTrackPreservingPosition()
        }
    }

    override fun requestUsbDirectPermission() {
        usbDirectController.requestPermission()
    }

    override fun setDspSettings(settings: DspSettings) {
        dspSettings = settings
        val track = _state.value.currentTrack
        synchronized(stateLock) {
            if (track != null) {
                runCatching {
                    activeDecoder?.setDspConfig(settings.toUniffi(), track.toTrackReplayGain())
                }
            }
        }
        _state.update { it.copy(dspSettings = settings) }
        refreshAudioOutputsAndSignalPath()
    }

    private fun TrackDto.toTrackReplayGain(): TrackReplayGain = TrackReplayGain(
        trackGainDb = rgTrackGain,
        trackPeak = rgTrackPeak,
        albumGainDb = rgAlbumGain,
        albumPeak = rgAlbumPeak,
    )

    private fun restartCurrentTrackPreservingPosition() {
        val cur = _state.value
        val queue = cur.queue
        val idx = cur.currentIndex
        if (queue.isEmpty() || idx !in queue.indices) return
        startTrackAt(queue, idx, initialSeekMs = cur.positionMs)
    }

    private fun refreshAudioOutputsAndSignalPath() {
        val currentState = _state.value
        val currentSelected = currentState.selectedOutputId
        var snapshot = usbHelper.discoverOutputs(currentSelected)
        val effectiveSelected = if (currentSelected != null && snapshot.outputs.none { it.id == currentSelected }) {
            synchronized(stateLock) {
                runCatching { activeTrack?.preferredDevice = null }
            }
            snapshot = usbHelper.discoverOutputs(null)
            null
        } else {
            currentSelected
        }

        val dacInfo = usbDirectController.findAudioDac()
        val activeSession = activeUsbSession
        val usbDirectActiveNow = activeSession != null && activeUsbSink != null

        val track = currentState.currentTrack
        val updatedSignalPath = if (track != null) {
            val usbStatus = if (usbDirectActiveNow && activeSession != null) {
                UsbOutputStatus(
                    deviceName = activeSession.deviceName,
                    isUsbDac = true,
                    bitPerfectActive = true,
                    negotiatedSampleRate = activeSession.sampleRate,
                    negotiatedBitDepth = activeSession.bitDepth,
                    outputType = AudioOutputType.USB_DAC,
                    isUsbDirect = true,
                    uacLabel = activeSession.uacLabel,
                    usbVolumeMode = if (activeSession.hardwareVolumeActive) {
                        UsbVolumeMode.HARDWARE_UAC
                    } else {
                        UsbVolumeMode.DIGITAL_FALLBACK
                    },
                    usbVolumePercent = (currentUsbVolume * 100f).roundToInt().coerceIn(0, 100),
                )
            } else {
                usbHelper.negotiateForTrack(track.sampleRate, track.bitDepth, effectiveSelected)
            }
            computeSignalPath(
                track = track,
                usbOutput = usbStatus,
                isLocalSource = isLocalTrack(track.id),
                usingRustDecoder = true,
                dspSettings = dspSettings,
            )
        } else {
            currentState.signalPath
        }

        _state.update {
            it.copy(
                availableOutputs = snapshot.outputs,
                selectedOutputId = effectiveSelected,
                activeOutput = snapshot.activeOutput,
                signalPath = updatedSignalPath,
                usbDirectEnabled = usbDirectEnabled,
                usbDirectPermissionNeeded = usbDirectEnabled && dacInfo != null && !dacInfo.hasPermission,
                usbDirectDacName = dacInfo?.displayName,
                usbDirectActive = usbDirectActiveNow,
            )
        }
    }

    override fun stop() {
        stopCurrentEngine()
        _state.update {
            it.copy(
                queue = emptyList(),
                currentIndex = -1,
                isPlaying = false,
                isBuffering = false,
                positionMs = 0L,
                durationMs = 0L,
                errorMessage = null,
                signalPath = SignalPathState(),
            )
        }
    }

    override fun release() {
        unregisterVolumeObservers()
        usbHelper.unregisterDeviceCallback()
        usbDirectController.unregisterCallbacks()
        stopCurrentEngine()
        streamCache.release()
        scope.cancel()
    }

    private fun stopCurrentEngine() {
        playbackGeneration.incrementAndGet()
        playbackJob?.cancel()
        playbackJob = null
        closeCurrentResources()
        abandonAudioFocus()
        unregisterNoisyReceiver()
    }

    private fun closeUsbDirectResources() {
        synchronized(stateLock) {
            runCatching {
                activeUsbPlayer?.stop()
                activeUsbPlayer?.close()
            }
            activeUsbPlayer = null
            runCatching {
                activeUsbSink?.closeSink()
                activeUsbSink?.close()
            }
            activeUsbSink = null
            runCatching { activeUsbSession?.close() }
            activeUsbSession = null
        }
    }

    private fun closeResourcesForGeneration(generation: Long) {
        synchronized(stateLock) {
            if (activeGeneration != generation) return
        }
        closeCurrentResources()
    }

    private fun closeCurrentResources() {
        synchronized(stateLock) {
            runCatching { activeProgressiveControl?.cancel() }
            runCatching { activeStreamHandle?.cancel() }
            activeStreamHandle = null
        }
        closeUsbDirectResources()
        synchronized(stateLock) {
            runCatching {
                activeProgressiveControl?.close()
            }
            activeProgressiveControl = null
            runCatching {
                activeTrack?.pause()
                activeTrack?.flush()
                activeTrack?.release()
            }
            activeTrack = null
            runCatching {
                activeDecoder?.closeDecoder()
                activeDecoder?.close()
            }
            activeDecoder = null
        }
    }

    private fun requestAudioFocus() {
        val mgr = audioManager ?: return
        if (focusRequest != null) return
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener(focusListener)
            .build()
        focusRequest = req
        mgr.requestAudioFocus(req)
    }

    private fun abandonAudioFocus() {
        val mgr = audioManager ?: return
        focusRequest?.let { req ->
            runCatching { mgr.abandonAudioFocusRequest(req) }
        }
        focusRequest = null
    }

    private fun registerNoisyReceiver() {
        if (noisyReceiverRegistered) return
        runCatching {
            context.registerReceiver(noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
            noisyReceiverRegistered = true
        }
    }

    private fun unregisterNoisyReceiver() {
        if (!noisyReceiverRegistered) return
        runCatching { context.unregisterReceiver(noisyReceiver) }
        noisyReceiverRegistered = false
    }

    private fun registerVolumeObservers() {
        if (volumeObserversRegistered) return
        runCatching {
            ContextCompat.registerReceiver(
                context,
                volumeReceiver,
                IntentFilter(ACTION_VOLUME_CHANGED),
                ContextCompat.RECEIVER_EXPORTED,
            )
            context.contentResolver.registerContentObserver(
                Settings.System.CONTENT_URI,
                true,
                volumeObserver,
            )
            volumeObserversRegistered = true
        }
    }

    private fun unregisterVolumeObservers() {
        if (!volumeObserversRegistered) return
        runCatching { context.unregisterReceiver(volumeReceiver) }
        runCatching { context.contentResolver.unregisterContentObserver(volumeObserver) }
        volumeObserversRegistered = false
    }

    private fun readSystemMusicVolumeNormalized(): Float {
        val mgr = audioManager ?: return 1.0f
        val max = mgr.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0) return 1.0f
        val cur = mgr.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, max)
        return cur.toFloat() / max.toFloat()
    }

    fun getSystemMusicVolume(): Pair<Int, Int> {
        val mgr = audioManager ?: return 0 to 15
        val max = mgr.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = mgr.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, max)
        return cur to max
    }

    fun setSystemMusicVolume(volume: Int) {
        val mgr = audioManager ?: return
        val max = mgr.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val clamped = volume.coerceIn(0, max)
        runCatching { mgr.setStreamVolume(AudioManager.STREAM_MUSIC, clamped, 0) }
        applyUsbDirectVolume(clamped.toFloat() / max.toFloat())
    }

    fun adjustSystemMusicVolume(direction: Int) {
        val mgr = audioManager ?: return
        runCatching { mgr.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0) }
        syncUsbDirectVolumeFromSystem()
    }

    private fun syncUsbDirectVolumeFromSystem() {
        applyUsbDirectVolume(readSystemMusicVolumeNormalized())
    }

    private fun applyUsbDirectVolume(volume: Float) {
        val v = volume.coerceIn(0.0f, 1.0f)
        val prevPercent = (currentUsbVolume * 100f).roundToInt()
        val nextPercent = (v * 100f).roundToInt()
        currentUsbVolume = v

        val session = activeUsbSession
        val player = activeUsbPlayer
        if (session == null || player == null) return

        val hwApplied = session.hardwareVolumeActive && session.setHardwareVolume(v)
        val linearGain = if (hwApplied) 1.0f else UacVolumeMath.volumeToLinearGain(v)
        runCatching { player.setVolumeLinear(linearGain) }

        if (prevPercent != nextPercent || !hwApplied) {
            refreshAudioOutputsAndSignalPath()
        }
    }

    companion object {
        private const val TAG = "SonderRustPlayback"
        private const val CHUNK_FRAMES: UInt = 2048u
        private const val PROGRESSIVE_REOPEN_MIN_DELTA_BYTES = 128L * 1024L
        private const val ACTION_VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
        private const val EXTRA_VOLUME_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"
    }
}

internal fun pcmBytesToFloatArray(bytes: ByteArray): FloatArray {
    val floatCount = bytes.size / 4
    if (floatCount == 0) return FloatArray(0)
    val floats = FloatArray(floatCount)
    ByteBuffer.wrap(bytes, 0, floatCount * 4)
        .order(ByteOrder.LITTLE_ENDIAN)
        .asFloatBuffer()
        .get(floats)
    return floats
}

internal fun shouldAdvanceAfterEof(totalBytesWritten: Long): Boolean = totalBytesWritten > 0L
