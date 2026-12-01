package dev.sonder.mobile.data.local

import dev.sonder.mobile.data.TrackDto
import dev.sonder.mobile.playback.shuffleQueueKeepingCurrent
import dev.sonder.mobile.ui.screens.formatListeningDuration
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

class QueueAndHistoryTest {

    private fun track(id: Long) = TrackDto(
        id = id,
        title = "Track $id",
        artist = "Artist $id",
        album = "Album",
        albumId = 1L,
        durationMs = 180_000L,
        format = "flac",
        sampleRate = 44_100,
        bitDepth = 16,
        channels = 2,
        isDsd = false,
    )

    @Test
    fun `shuffleQueueKeepingCurrent keeps current track at index 0 and preserves all items`() {
        val queue = (1L..6L).map(::track)
        val shuffled = shuffleQueueKeepingCurrent(queue, currentIndex = 3, random = Random(42))

        assertEquals(6, shuffled.size)
        assertEquals(4L, shuffled.first().id)
        assertEquals(queue.map { it.id }.toSet(), shuffled.map { it.id }.toSet())
    }

    @Test
    fun `playHistoryTracker records once after threshold and resets on track change`() {
        val recorded = mutableListOf<Long>()
        val tracker = PlayHistoryTracker(thresholdMs = 10_000L) { recorded.add(it.id) }
        val t1 = track(10L)
        val t2 = track(20L)

        tracker.onPlaybackUpdate(t1, isPlaying = true, nowMs = 0L)
        tracker.onPlaybackUpdate(t1, isPlaying = true, nowMs = 4_000L)
        tracker.onPlaybackUpdate(t1, isPlaying = true, nowMs = 8_000L)
        assertEquals(emptyList<Long>(), recorded)

        // Paused period should not accumulate
        tracker.onPlaybackUpdate(t1, isPlaying = false, nowMs = 20_000L)
        tracker.onPlaybackUpdate(t1, isPlaying = true, nowMs = 20_500L)
        assertEquals(emptyList<Long>(), recorded)

        // Cross 10s threshold
        tracker.onPlaybackUpdate(t1, isPlaying = true, nowMs = 23_000L)
        assertEquals(listOf(10L), recorded)

        // Additional ticks on same track must not duplicate
        tracker.onPlaybackUpdate(t1, isPlaying = true, nowMs = 27_000L)
        assertEquals(listOf(10L), recorded)

        // Switching to t2 resets and records t2 after 10s
        tracker.onPlaybackUpdate(t2, isPlaying = true, nowMs = 30_000L)
        tracker.onPlaybackUpdate(t2, isPlaying = true, nowMs = 35_000L)
        tracker.onPlaybackUpdate(t2, isPlaying = true, nowMs = 40_000L)
        assertEquals(listOf(10L, 20L), recorded)
    }

    @Test
    fun `formatListeningDuration formats minutes and hours`() {
        assertEquals("0m", formatListeningDuration(0L))
        assertEquals("45m", formatListeningDuration(45 * 60_000L))
        assertEquals("2h 15m", formatListeningDuration((2 * 60 + 15) * 60_000L))
    }
}
