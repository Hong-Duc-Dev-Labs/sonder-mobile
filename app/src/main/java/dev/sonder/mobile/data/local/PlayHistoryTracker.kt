package dev.sonder.mobile.data.local

import dev.sonder.mobile.data.TrackDto

/**
 * Tracks accumulated playback time on the active track and fires [onRecordPlay] once
 * the track has played for at least [thresholdMs] (default 10 seconds).
 */
class PlayHistoryTracker(
    private val thresholdMs: Long = DEFAULT_THRESHOLD_MS,
    private val onRecordPlay: (TrackDto) -> Unit,
) {
    private var activeTrackId: Long? = null
    private var accumulatedMs: Long = 0L
    private var lastTickRealtimeMs: Long? = null
    private var recordedForCurrentTrack: Boolean = false

    fun onPlaybackUpdate(
        track: TrackDto?,
        isPlaying: Boolean,
        nowMs: Long,
    ) {
        if (track == null) {
            activeTrackId = null
            accumulatedMs = 0L
            lastTickRealtimeMs = null
            recordedForCurrentTrack = false
            return
        }

        if (track.id != activeTrackId) {
            activeTrackId = track.id
            accumulatedMs = 0L
            lastTickRealtimeMs = if (isPlaying) nowMs else null
            recordedForCurrentTrack = false
            return
        }

        if (!isPlaying) {
            lastTickRealtimeMs = null
            return
        }

        val prev = lastTickRealtimeMs
        lastTickRealtimeMs = nowMs
        if (prev != null && !recordedForCurrentTrack) {
            val delta = (nowMs - prev).coerceIn(0L, 5_000L)
            accumulatedMs += delta
            if (accumulatedMs >= thresholdMs) {
                recordedForCurrentTrack = true
                onRecordPlay(track)
            }
        }
    }

    companion object {
        const val DEFAULT_THRESHOLD_MS = 10_000L
    }
}
