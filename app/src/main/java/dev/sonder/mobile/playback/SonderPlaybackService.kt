package dev.sonder.mobile.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dev.sonder.mobile.data.TrackDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicReference

/**
 * Holds the active pinned-TLS + Bearer-auth [OkHttpClient] so [SonderPlaybackService]
 * uses it for all Media3 HTTP Range requests without ever placing tokens in URLs.
 */
object PlaybackClientHolder {
    private val clientRef = AtomicReference<OkHttpClient>(OkHttpClient())

    fun setClient(client: OkHttpClient) {
        clientRef.set(client)
    }

    val dynamicCallFactory: Call.Factory = Call.Factory { request ->
        clientRef.get().newCall(request)
    }
}

/**
 * Background Media3 [MediaSessionService] providing lock-screen controls, Bluetooth AVRCP,
 * and lossless FLAC/WAV (and server-decoded ALAC/AIFF WAV) HTTP Range streaming.
 */
class SonderPlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null
    private val usbHelper by lazy { UsbBitPerfectHelper(this) }
    private var rustSessionPlayer: RustMediaSessionPlayer? = null
    private var rustStateJob: Job? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val sessionCallback = object : MediaSession.Callback {
        @OptIn(UnstableApi::class)
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val base = super.onConnect(session, controller)
            val sessionCommands = base.availableSessionCommands
                .buildUpon()
                .add(SessionCommand(ACTION_SELECT_AUDIO_OUTPUT, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .setAvailablePlayerCommands(base.availablePlayerCommands)
                .build()
        }

        @OptIn(UnstableApi::class)
        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == ACTION_SELECT_AUDIO_OUTPUT) {
                val deviceId = if (args.containsKey(EXTRA_DEVICE_ID)) {
                    args.getInt(EXTRA_DEVICE_ID)
                } else {
                    null
                }
                val deviceInfo = usbHelper.findAudioDeviceInfo(deviceId)
                exoPlayer?.setPreferredAudioDevice(deviceInfo)
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        activeService = WeakReference(this)

        val httpDataSourceFactory = OkHttpDataSource.Factory(PlaybackClientHolder.dynamicCallFactory)
        val dataSourceFactory = DefaultDataSource.Factory(this, httpDataSourceFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(dataSourceFactory)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        exoPlayer = player
        mediaSession = MediaSession.Builder(this, player)
            .setCallback(sessionCallback)
            .build()
        pendingRustBackend?.let { attachRustBackend(it) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    @OptIn(UnstableApi::class)
    override fun onDestroy() {
        activeService = null
        rustStateJob?.cancel()
        rustStateJob = null
        rustSessionPlayer?.release()
        rustSessionPlayer = null
        mediaSession?.release()
        mediaSession = null
        exoPlayer?.release()
        exoPlayer = null
        serviceScope.cancel()
        super.onDestroy()
    }

    @OptIn(UnstableApi::class)
    private fun attachRustBackend(backend: RustPlaybackBackend?) {
        val session = mediaSession ?: return
        rustStateJob?.cancel()
        rustStateJob = null
        if (backend == null) {
            rustSessionPlayer?.release()
            rustSessionPlayer = null
            exoPlayer?.let { session.player = it }
            return
        }
        val bridgePlayer = RustMediaSessionPlayer(backend)
        rustSessionPlayer?.release()
        rustSessionPlayer = bridgePlayer
        session.player = bridgePlayer
        rustStateJob = serviceScope.launch {
            backend.state.collect {
                bridgePlayer.notifyStateChanged()
            }
        }
    }

    companion object {
        const val ACTION_SELECT_AUDIO_OUTPUT = "dev.sonder.mobile.action.SELECT_AUDIO_OUTPUT"
        const val EXTRA_DEVICE_ID = "device_id"

        private val mainHandler = Handler(Looper.getMainLooper())

        @Volatile
        private var activeService: WeakReference<SonderPlaybackService>? = null

        @Volatile
        private var pendingRustBackend: RustPlaybackBackend? = null

        fun setActiveRustBackend(backend: RustPlaybackBackend?) {
            pendingRustBackend = backend
            mainHandler.post {
                activeService?.get()?.attachRustBackend(backend)
            }
        }
    }
}

@OptIn(UnstableApi::class)
private class RustMediaSessionPlayer(
    private val backend: RustPlaybackBackend,
) : SimpleBasePlayer(Looper.getMainLooper()) {

    fun notifyStateChanged() {
        invalidateState()
    }

    override fun getState(): State {
        val s = backend.state.value
        val items = s.queue.map { track ->
            val meta = MediaMetadata.Builder()
                .setTitle(track.title)
                .setArtist(track.artist)
                .setAlbumTitle(track.album)
                .apply {
                    backend.currentArtUrl(track.artHash)?.let { setArtworkUri(Uri.parse(it)) }
                }
                .build()
            MediaItemData.Builder(track.id.toString())
                .setMediaMetadata(meta)
                .setDurationUs(track.durationMs.coerceAtLeast(0L) * 1000L)
                .build()
        }
        val commands = Player.Commands.Builder()
            .addAll(
                Player.COMMAND_PLAY_PAUSE,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_MEDIA_ITEM,
                Player.COMMAND_STOP,
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_METADATA,
                Player.COMMAND_GET_TIMELINE,
                Player.COMMAND_GET_DEVICE_VOLUME,
                Player.COMMAND_SET_DEVICE_VOLUME,
                Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS,
                Player.COMMAND_ADJUST_DEVICE_VOLUME,
                Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS,
            )
            .build()
        val (curVol, maxVol) = backend.getSystemMusicVolume()
        val deviceInfo = androidx.media3.common.DeviceInfo.Builder(androidx.media3.common.DeviceInfo.PLAYBACK_TYPE_LOCAL)
            .setMinVolume(0)
            .setMaxVolume(maxVol)
            .build()
        val playbackState = when {
            s.queue.isEmpty() -> Player.STATE_IDLE
            s.isBuffering -> Player.STATE_BUFFERING
            else -> Player.STATE_READY
        }
        return State.Builder()
            .setAvailableCommands(commands)
            .setPlayWhenReady(s.isPlaying, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(playbackState)
            .setPlaylist(items)
            .setCurrentMediaItemIndex(if (s.currentIndex in s.queue.indices) s.currentIndex else C.INDEX_UNSET)
            .setContentPositionMs(s.positionMs.coerceAtLeast(0L))
            .setDeviceInfo(deviceInfo)
            .setDeviceVolume(curVol)
            .setIsDeviceMuted(curVol == 0)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady) backend.play() else backend.pause()
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(
        mediaItemIndex: Int,
        positionMs: Long,
        seekCommand: @Player.Command Int,
    ): ListenableFuture<*> {
        when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            -> backend.next()

            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            -> backend.previous()

            Player.COMMAND_SEEK_TO_MEDIA_ITEM -> {
                if (mediaItemIndex >= 0 && mediaItemIndex != backend.state.value.currentIndex) {
                    backend.jumpToIndex(mediaItemIndex)
                } else {
                    backend.seekTo(positionMs)
                }
            }

            else -> backend.seekTo(positionMs)
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        backend.stop()
        return Futures.immediateVoidFuture()
    }

    override fun handleSetDeviceVolume(deviceVolume: Int, flags: Int): ListenableFuture<*> {
        backend.setSystemMusicVolume(deviceVolume)
        invalidateState()
        return Futures.immediateVoidFuture()
    }

    override fun handleIncreaseDeviceVolume(flags: Int): ListenableFuture<*> {
        backend.adjustSystemMusicVolume(android.media.AudioManager.ADJUST_RAISE)
        invalidateState()
        return Futures.immediateVoidFuture()
    }

    override fun handleDecreaseDeviceVolume(flags: Int): ListenableFuture<*> {
        backend.adjustSystemMusicVolume(android.media.AudioManager.ADJUST_LOWER)
        invalidateState()
        return Futures.immediateVoidFuture()
    }

    override fun handleSetDeviceMuted(muted: Boolean, flags: Int): ListenableFuture<*> {
        if (muted) {
            backend.setSystemMusicVolume(0)
        } else {
            val (cur, max) = backend.getSystemMusicVolume()
            if (cur == 0) backend.setSystemMusicVolume((max / 3).coerceAtLeast(1))
        }
        invalidateState()
        return Futures.immediateVoidFuture()
    }
}

/**
 * Media3 [PlaybackBackend] implementation backed by [SonderPlaybackService] via [MediaController].
 */
class Media3PlaybackBackend(private val context: Context) : PlaybackBackend {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val usbHelper = UsbBitPerfectHelper(context)
    private val usbDirectController = UsbDirectController(context)
    private val _state = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var controller: MediaController? = null
    private var positionJob: Job? = null
    private var pendingPlayAction: (() -> Unit)? = null
    private var queueIsLocalSource: Boolean = false
    private var lastStreamUrlOf: (Long) -> String = { "" }
    private var lastArtUrlOf: (String?) -> String? = { null }

    init {
        refreshAudioOutputsAndSignalPath()
        usbHelper.registerDeviceCallback {
            refreshAudioOutputsAndSignalPath()
        }
        scope.launch {
            val token = SessionToken(
                context,
                ComponentName(context, SonderPlaybackService::class.java),
            )
            val ctrl = runCatching {
                MediaController.Builder(context, token).buildAsync().await()
            }.getOrNull() ?: return@launch

            controller = ctrl
            ctrl.addListener(playerListener)
            _state.value.selectedOutputId?.let { sendSelectOutputCommand(ctrl, it) }
            pendingPlayAction?.invoke()
            pendingPlayAction = null
            startPositionTicker()
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val ctrl = controller ?: return
            _state.update {
                it.copy(
                    isBuffering = playbackState == Player.STATE_BUFFERING,
                    durationMs = ctrl.duration.coerceAtLeast(0L),
                )
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val ctrl = controller ?: return
            val idx = ctrl.currentMediaItemIndex
            val track = _state.value.queue.getOrNull(idx)
            val selectedId = _state.value.selectedOutputId
            val snapshot = usbHelper.discoverOutputs(selectedId)
            val usbStatus = track?.let {
                usbHelper.negotiateForTrack(it.sampleRate, it.bitDepth, selectedId)
            } ?: UsbOutputStatus()
            _state.update {
                it.copy(
                    currentIndex = idx,
                    positionMs = 0L,
                    durationMs = track?.durationMs ?: ctrl.duration.coerceAtLeast(0L),
                    errorMessage = null,
                    signalPath = computeSignalPath(track, usbStatus, isLocalSource = queueIsLocalSource),
                    availableOutputs = snapshot.outputs,
                    activeOutput = snapshot.activeOutput,
                )
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val track = _state.value.currentTrack
            val message = if (track?.isDsd == true) {
                "DSD playback is not supported in v1 (coming in v2)."
            } else {
                error.localizedMessage ?: "Playback failed"
            }
            _state.update { it.copy(isPlaying = false, isBuffering = false, errorMessage = message) }
        }
    }

    private fun startPositionTicker() {
        positionJob?.cancel()
        positionJob = scope.launch {
            while (isActive) {
                val ctrl = controller
                if (ctrl != null && ctrl.isPlaying) {
                    _state.update {
                        it.copy(
                            positionMs = ctrl.currentPosition.coerceAtLeast(0L),
                            durationMs = ctrl.duration.coerceAtLeast(it.durationMs),
                        )
                    }
                }
                delay(250L)
            }
        }
    }

    override fun playQueue(
        tracks: List<TrackDto>,
        startIndex: Int,
        streamUrlOf: (Long) -> String,
        artUrlOf: (String?) -> String?,
    ) {
        if (tracks.isEmpty() || startIndex !in tracks.indices) return
        lastStreamUrlOf = streamUrlOf
        lastArtUrlOf = artUrlOf
        val selected = tracks[startIndex]
        val selectedUrl = streamUrlOf(selected.id)
        queueIsLocalSource = selectedUrl.startsWith("content://") || selectedUrl.startsWith("file://")
        if (selected.isDsd) {
            _state.update {
                it.copy(
                    queue = tracks,
                    currentIndex = startIndex,
                    isPlaying = false,
                    errorMessage = "DSD playback is not supported in v1.",
                    signalPath = computeSignalPath(selected, UsbOutputStatus(), isLocalSource = queueIsLocalSource),
                )
            }
            return
        }

        val selectedId = _state.value.selectedOutputId
        val snapshot = usbHelper.discoverOutputs(selectedId)
        val usbStatus = usbHelper.negotiateForTrack(selected.sampleRate, selected.bitDepth, selectedId)
        _state.update {
            it.copy(
                queue = tracks,
                currentIndex = startIndex,
                positionMs = 0L,
                durationMs = selected.durationMs,
                errorMessage = null,
                signalPath = computeSignalPath(selected, usbStatus, isLocalSource = queueIsLocalSource),
                availableOutputs = snapshot.outputs,
                activeOutput = snapshot.activeOutput,
            )
        }

        val action = {
            val ctrl = controller
            if (ctrl != null) {
                val items = tracks.map { track ->
                    val meta = MediaMetadata.Builder()
                        .setTitle(track.title)
                        .setArtist(track.artist)
                        .setAlbumTitle(track.album)
                        .apply {
                            artUrlOf(track.artHash)?.let { setArtworkUri(Uri.parse(it)) }
                        }
                        .build()
                    MediaItem.Builder()
                        .setMediaId(track.id.toString())
                        .setUri(streamUrlOf(track.id))
                        .setMediaMetadata(meta)
                        .build()
                }
                ctrl.setMediaItems(items, startIndex, 0L)
                ctrl.prepare()
                ctrl.play()
            }
        }

        if (controller != null) {
            action()
        } else {
            pendingPlayAction = action
        }
    }

    override fun play() {
        controller?.play()
    }

    override fun pause() {
        controller?.pause()
    }

    override fun togglePlayPause() {
        val ctrl = controller ?: return
        if (ctrl.isPlaying) ctrl.pause() else ctrl.play()
    }

    override fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs.coerceAtLeast(0L))
        _state.update { it.copy(positionMs = positionMs.coerceAtLeast(0L)) }
    }

    override fun next() {
        controller?.seekToNextMediaItem()
    }

    override fun previous() {
        controller?.seekToPreviousMediaItem()
    }

    override fun cycleRepeatMode() {
        val next = when (_state.value.repeatMode) {
            RepeatModeSetting.Off -> RepeatModeSetting.All
            RepeatModeSetting.All -> RepeatModeSetting.One
            RepeatModeSetting.One -> RepeatModeSetting.Off
        }
        controller?.repeatMode = when (next) {
            RepeatModeSetting.Off -> Player.REPEAT_MODE_OFF
            RepeatModeSetting.All -> Player.REPEAT_MODE_ALL
            RepeatModeSetting.One -> Player.REPEAT_MODE_ONE
        }
        _state.update { it.copy(repeatMode = next) }
    }

    override fun toggleShuffle() {
        val enabled = !_state.value.shuffleEnabled
        controller?.shuffleModeEnabled = enabled
        _state.update { it.copy(shuffleEnabled = enabled) }
    }

    override fun jumpToIndex(index: Int) {
        val q = _state.value.queue
        if (index !in q.indices) return
        controller?.seekToDefaultPosition(index)
        controller?.play()
        val track = q[index]
        val selectedId = _state.value.selectedOutputId
        val snapshot = usbHelper.discoverOutputs(selectedId)
        val usb = usbHelper.negotiateForTrack(track.sampleRate, track.bitDepth, selectedId)
        _state.update {
            it.copy(
                currentIndex = index,
                positionMs = 0L,
                durationMs = track.durationMs,
                errorMessage = null,
                signalPath = computeSignalPath(track, usb, isLocalSource = queueIsLocalSource),
                availableOutputs = snapshot.outputs,
                activeOutput = snapshot.activeOutput,
            )
        }
    }

    override fun removeFromQueue(index: Int) {
        val q = _state.value.queue
        if (index !in q.indices) return
        if (q.size <= 1) {
            clearQueue()
            return
        }
        controller?.removeMediaItem(index)
        val mutable = q.toMutableList().also { it.removeAt(index) }
        val newIndex = when {
            index < _state.value.currentIndex -> _state.value.currentIndex - 1
            index == _state.value.currentIndex -> index.coerceAtMost(mutable.lastIndex)
            else -> _state.value.currentIndex
        }
        _state.update { it.copy(queue = mutable, currentIndex = newIndex) }
    }

    override fun shuffleQueue() {
        val q = _state.value.queue
        val cur = _state.value.currentIndex
        if (q.size <= 1 || cur !in q.indices) return
        val shuffled = shuffleQueueKeepingCurrent(q, cur)
        val ctrl = controller
        if (ctrl != null) {
            if (cur != 0) {
                ctrl.moveMediaItem(cur, 0)
            }
            if (ctrl.mediaItemCount > 1) {
                ctrl.removeMediaItems(1, ctrl.mediaItemCount)
            }
            val restItems = shuffled.drop(1).map { track ->
                val meta = MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .setAlbumTitle(track.album)
                    .apply {
                        lastArtUrlOf(track.artHash)?.let { setArtworkUri(Uri.parse(it)) }
                    }
                    .build()
                MediaItem.Builder()
                    .setMediaId(track.id.toString())
                    .setUri(lastStreamUrlOf(track.id))
                    .setMediaMetadata(meta)
                    .build()
            }
            ctrl.addMediaItems(restItems)
        }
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
        controller?.moveMediaItem(fromIndex, toIndex)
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
        controller?.let { sendSelectOutputCommand(it, deviceId) }
        refreshAudioOutputsAndSignalPath()
    }

    override fun setUsbDirectEnabled(enabled: Boolean) {
        val dac = usbDirectController.findAudioDac()
        _state.update {
            it.copy(
                usbDirectEnabled = enabled,
                usbDirectPermissionNeeded = enabled && dac != null && !dac.hasPermission,
                usbDirectDacName = dac?.displayName,
            )
        }
    }

    override fun requestUsbDirectPermission() {
        usbDirectController.requestPermission()
    }

    override fun setDspSettings(settings: DspSettings) {
        _state.update { it.copy(dspSettings = settings) }
    }

    private fun sendSelectOutputCommand(ctrl: MediaController, deviceId: Int?) {
        val args = Bundle().apply {
            if (deviceId != null) {
                putInt(SonderPlaybackService.EXTRA_DEVICE_ID, deviceId)
            }
        }
        ctrl.sendCustomCommand(
            SessionCommand(SonderPlaybackService.ACTION_SELECT_AUDIO_OUTPUT, Bundle.EMPTY),
            args,
        )
    }

    private fun refreshAudioOutputsAndSignalPath() {
        val currentState = _state.value
        val currentSelected = currentState.selectedOutputId
        var snapshot = usbHelper.discoverOutputs(currentSelected)
        val effectiveSelected = if (currentSelected != null && snapshot.outputs.none { it.id == currentSelected }) {
            controller?.let { sendSelectOutputCommand(it, null) }
            snapshot = usbHelper.discoverOutputs(null)
            null
        } else {
            currentSelected
        }

        val track = currentState.currentTrack
        val updatedSignalPath = if (track != null && !track.isDsd) {
            val usbStatus = usbHelper.negotiateForTrack(track.sampleRate, track.bitDepth, effectiveSelected)
            computeSignalPath(track, usbStatus, isLocalSource = queueIsLocalSource)
        } else {
            currentState.signalPath
        }

        val dac = usbDirectController.findAudioDac()
        _state.update {
            it.copy(
                availableOutputs = snapshot.outputs,
                selectedOutputId = effectiveSelected,
                activeOutput = snapshot.activeOutput,
                signalPath = updatedSignalPath,
                usbDirectPermissionNeeded = it.usbDirectEnabled && dac != null && !dac.hasPermission,
                usbDirectDacName = dac?.displayName,
            )
        }
    }

    override fun stop() {
        controller?.stop()
        controller?.clearMediaItems()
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
        usbHelper.unregisterDeviceCallback()
        positionJob?.cancel()
        controller?.removeListener(playerListener)
        controller?.release()
        controller = null
        scope.cancel()
    }
}
