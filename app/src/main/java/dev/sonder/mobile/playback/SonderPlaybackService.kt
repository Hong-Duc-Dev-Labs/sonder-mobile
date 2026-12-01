package dev.sonder.mobile.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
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

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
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

        mediaSession = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }
}

/**
 * Media3 [PlaybackBackend] implementation backed by [SonderPlaybackService] via [MediaController].
 */
class Media3PlaybackBackend(private val context: Context) : PlaybackBackend {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val usbHelper = UsbBitPerfectHelper(context)
    private val _state = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var controller: MediaController? = null
    private var positionJob: Job? = null
    private var pendingPlayAction: (() -> Unit)? = null
    private var queueIsLocalSource: Boolean = false

    init {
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
            val usbStatus = track?.let {
                usbHelper.negotiateForTrack(it.sampleRate, it.bitDepth)
            } ?: UsbOutputStatus()
            _state.update {
                it.copy(
                    currentIndex = idx,
                    positionMs = 0L,
                    durationMs = track?.durationMs ?: ctrl.duration.coerceAtLeast(0L),
                    errorMessage = null,
                    signalPath = computeSignalPath(track, usbStatus, isLocalSource = queueIsLocalSource),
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

        val usbStatus = usbHelper.negotiateForTrack(selected.sampleRate, selected.bitDepth)
        _state.update {
            it.copy(
                queue = tracks,
                currentIndex = startIndex,
                positionMs = 0L,
                durationMs = selected.durationMs,
                errorMessage = null,
                signalPath = computeSignalPath(selected, usbStatus, isLocalSource = queueIsLocalSource),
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
        val usb = usbHelper.negotiateForTrack(track.sampleRate, track.bitDepth)
        _state.update {
            it.copy(
                currentIndex = index,
                positionMs = 0L,
                durationMs = track.durationMs,
                errorMessage = null,
                signalPath = computeSignalPath(track, usb, isLocalSource = queueIsLocalSource),
            )
        }
    }

    override fun removeFromQueue(index: Int) {
        val q = _state.value.queue
        if (index !in q.indices || q.size <= 1) return
        controller?.removeMediaItem(index)
        val mutable = q.toMutableList().also { it.removeAt(index) }
        val newIndex = when {
            index < _state.value.currentIndex -> _state.value.currentIndex - 1
            index == _state.value.currentIndex -> index.coerceAtMost(mutable.lastIndex)
            else -> _state.value.currentIndex
        }
        _state.update { it.copy(queue = mutable, currentIndex = newIndex) }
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
        positionJob?.cancel()
        controller?.removeListener(playerListener)
        controller?.release()
        controller = null
        scope.cancel()
    }
}
