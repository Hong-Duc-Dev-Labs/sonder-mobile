package dev.sonder.mobile.playback

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class SleepTimerOption(val minutes: Int?) {
    Off(null),
    Min15(15),
    Min30(30),
    Min45(45),
    Min60(60),
    EndOfTrack(null),
}

data class SleepTimerState(
    val option: SleepTimerOption = SleepTimerOption.Off,
    val remainingMs: Long = 0L,
) {
    val isActive: Boolean get() = option != SleepTimerOption.Off
}

/**
 * Coordinates Sleep Timer countdowns and End-of-Track pauses across playback backends.
 */
class SleepTimerController(
    private val scope: CoroutineScope,
    private val onPausePlayback: () -> Unit,
    private val tickIntervalMs: Long = 1_000L,
) {
    private val _state = MutableStateFlow(SleepTimerState())
    val state: StateFlow<SleepTimerState> = _state.asStateFlow()

    private var timerJob: Job? = null
    private var armedTrackId: Long? = null
    private var armedTrackIndex: Int = -1

    fun setOption(
        option: SleepTimerOption,
        currentTrackId: Long? = null,
        currentIndex: Int = -1,
    ) {
        timerJob?.cancel()
        timerJob = null
        armedTrackId = null
        armedTrackIndex = -1

        when (option) {
            SleepTimerOption.Off -> {
                _state.value = SleepTimerState(option = SleepTimerOption.Off, remainingMs = 0L)
            }
            SleepTimerOption.EndOfTrack -> {
                armedTrackId = currentTrackId
                armedTrackIndex = currentIndex
                _state.value = SleepTimerState(option = SleepTimerOption.EndOfTrack, remainingMs = 0L)
            }
            else -> {
                val totalMs = (option.minutes ?: 0) * 60_000L
                _state.value = SleepTimerState(option = option, remainingMs = totalMs)
                timerJob = scope.launch {
                    var remaining = totalMs
                    while (isActive && remaining > 0L) {
                        val step = minOf(tickIntervalMs, remaining)
                        delay(step)
                        remaining = (remaining - step).coerceAtLeast(0L)
                        if (remaining > 0L) {
                            _state.value = SleepTimerState(option = option, remainingMs = remaining)
                        }
                    }
                    if (isActive) {
                        _state.value = SleepTimerState(option = SleepTimerOption.Off, remainingMs = 0L)
                        onPausePlayback()
                    }
                }
            }
        }
    }

    fun onPlaybackStateObserved(playbackState: PlaybackState) {
        if (_state.value.option != SleepTimerOption.EndOfTrack) return
        val currentTrackId = playbackState.currentTrack?.id
        val currentIndex = playbackState.currentIndex

        if (armedTrackId == null) {
            if (currentTrackId != null) {
                armedTrackId = currentTrackId
                armedTrackIndex = currentIndex
            }
            return
        }

        if (currentTrackId != armedTrackId || currentIndex != armedTrackIndex) {
            _state.value = SleepTimerState(option = SleepTimerOption.Off, remainingMs = 0L)
            armedTrackId = null
            armedTrackIndex = -1
            onPausePlayback()
        }
    }

    fun cancel() {
        setOption(SleepTimerOption.Off)
    }
}
