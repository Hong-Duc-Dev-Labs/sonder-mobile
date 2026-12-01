package dev.sonder.mobile.playback

import android.content.Context
import dev.sonder.mobile.data.TrackDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Coordinates [Media3PlaybackBackend] (HTTP Range fallback & non-Rust codecs) and
 * [RustPlaybackBackend] (local & Desktop HTTPS lossless PCM + DSD-to-PCM via UniFFI).
 */
class HybridPlaybackBackend(context: Context) : PlaybackBackend {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val media3 = Media3PlaybackBackend(context)
    private val rust = RustPlaybackBackend(context)
    private val sleepTimerController = SleepTimerController(
        scope = scope,
        onPausePlayback = { pause() },
    )

    private val _state = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var usingRust = false
    private var forwardJob: Job? = null
    private var lastStreamUrlOf: (Long) -> String = { "" }
    private var lastArtUrlOf: (String?) -> String? = { null }

    init {
        rust.onFallbackToMedia3 = { tracks, index ->
            scope.launch {
                fallbackToMedia3(tracks, index)
            }
        }
        attachCollector(media3)
    }

    private fun attachCollector(backend: PlaybackBackend) {
        forwardJob?.cancel()
        forwardJob = scope.launch {
            combine(backend.state, sleepTimerController.state) { backendState, timerState ->
                sleepTimerController.onPlaybackStateObserved(backendState)
                backendState.copy(sleepTimer = timerState)
            }.collect { _state.value = it }
        }
    }

    private fun active(): PlaybackBackend = if (usingRust) rust else media3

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
        val url = streamUrlOf(selected.id)
        val useRust = shouldUseRustBackend(url, selected.format)

        if (useRust != usingRust) {
            active().stop()
            usingRust = useRust
            if (useRust) {
                SonderPlaybackService.setActiveRustBackend(rust)
                attachCollector(rust)
            } else {
                SonderPlaybackService.setActiveRustBackend(null)
                attachCollector(media3)
            }
        }
        active().playQueue(tracks, startIndex, streamUrlOf, artUrlOf)
    }

    private fun fallbackToMedia3(tracks: List<TrackDto>, index: Int) {
        if (tracks.isEmpty() || index !in tracks.indices) return
        if (usingRust) {
            rust.stop()
            usingRust = false
            SonderPlaybackService.setActiveRustBackend(null)
            attachCollector(media3)
        }
        media3.playQueue(tracks, index, lastStreamUrlOf, lastArtUrlOf)
    }

    override fun play() = active().play()
    override fun pause() = active().pause()
    override fun togglePlayPause() = active().togglePlayPause()
    override fun seekTo(positionMs: Long) = active().seekTo(positionMs)
    override fun next() = active().next()
    override fun previous() = active().previous()
    override fun cycleRepeatMode() = active().cycleRepeatMode()
    override fun toggleShuffle() = active().toggleShuffle()
    override fun jumpToIndex(index: Int) = active().jumpToIndex(index)
    override fun removeFromQueue(index: Int) = active().removeFromQueue(index)
    override fun moveQueueItem(fromIndex: Int, toIndex: Int) = active().moveQueueItem(fromIndex, toIndex)
    override fun shuffleQueue() = active().shuffleQueue()
    override fun clearQueue() = active().clearQueue()

    override fun setSleepTimer(option: SleepTimerOption) {
        val current = _state.value
        sleepTimerController.setOption(
            option = option,
            currentTrackId = current.currentTrack?.id,
            currentIndex = current.currentIndex,
        )
    }

    override fun updateTrackFavorite(trackId: Long, isFavorite: Boolean) {
        media3.updateTrackFavorite(trackId, isFavorite)
        rust.updateTrackFavorite(trackId, isFavorite)
    }

    override fun selectAudioOutput(deviceId: Int?) {
        media3.selectAudioOutput(deviceId)
        rust.selectAudioOutput(deviceId)
    }

    override fun setUsbDirectEnabled(enabled: Boolean) {
        media3.setUsbDirectEnabled(enabled)
        rust.setUsbDirectEnabled(enabled)
    }

    override fun requestUsbDirectPermission() {
        rust.requestUsbDirectPermission()
    }

    override fun setDspSettings(settings: DspSettings) {
        media3.setDspSettings(settings)
        rust.setDspSettings(settings)
    }

    override fun stop() {
        media3.stop()
        rust.stop()
        SonderPlaybackService.setActiveRustBackend(null)
    }

    override fun release() {
        forwardJob?.cancel()
        sleepTimerController.cancel()
        SonderPlaybackService.setActiveRustBackend(null)
        media3.release()
        rust.release()
        scope.cancel()
    }
}
