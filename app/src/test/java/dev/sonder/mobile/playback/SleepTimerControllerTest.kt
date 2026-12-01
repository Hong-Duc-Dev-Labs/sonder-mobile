package dev.sonder.mobile.playback

import dev.sonder.mobile.data.TrackDto
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SleepTimerControllerTest {

    private fun sampleTrack(id: Long, title: String = "Track $id") = TrackDto(
        id = id,
        title = title,
        artist = "Artist",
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
    fun `countdown ticks down and pauses playback when expired`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        var pausedCount = 0
        val controller = SleepTimerController(
            scope = scope,
            onPausePlayback = { pausedCount++ },
            tickIntervalMs = 60_000L,
        )

        controller.setOption(SleepTimerOption.Min15)
        assertTrue(controller.state.value.isActive)
        assertEquals(15 * 60_000L, controller.state.value.remainingMs)

        scope.advanceTimeBy(5 * 60_000L)
        scope.runCurrent()
        assertEquals(10 * 60_000L, controller.state.value.remainingMs)
        assertEquals(0, pausedCount)

        scope.advanceTimeBy(10 * 60_000L)
        scope.runCurrent()
        assertFalse(controller.state.value.isActive)
        assertEquals(SleepTimerOption.Off, controller.state.value.option)
        assertEquals(1, pausedCount)
    }

    @Test
    fun `cancel resets timer without pausing`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        var pausedCount = 0
        val controller = SleepTimerController(
            scope = scope,
            onPausePlayback = { pausedCount++ },
            tickIntervalMs = 60_000L,
        )

        controller.setOption(SleepTimerOption.Min30)
        scope.advanceTimeBy(5 * 60_000L)
        scope.runCurrent()
        controller.cancel()

        assertFalse(controller.state.value.isActive)
        scope.advanceTimeBy(30 * 60_000L)
        scope.runCurrent()
        assertEquals(0, pausedCount)
    }

    @Test
    fun `end of track pauses when track transitions`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        var pausedCount = 0
        val controller = SleepTimerController(
            scope = scope,
            onPausePlayback = { pausedCount++ },
        )

        val t1 = sampleTrack(1L)
        val t2 = sampleTrack(2L)
        controller.setOption(SleepTimerOption.EndOfTrack, currentTrackId = t1.id, currentIndex = 0)
        assertTrue(controller.state.value.isActive)
        assertEquals(SleepTimerOption.EndOfTrack, controller.state.value.option)

        // Same track still playing -> does not pause
        controller.onPlaybackStateObserved(
            PlaybackState(queue = listOf(t1, t2), currentIndex = 0, isPlaying = true),
        )
        assertEquals(0, pausedCount)
        assertTrue(controller.state.value.isActive)

        // Transition to t2 -> pauses and resets to Off
        controller.onPlaybackStateObserved(
            PlaybackState(queue = listOf(t1, t2), currentIndex = 1, isPlaying = true),
        )
        assertEquals(1, pausedCount)
        assertFalse(controller.state.value.isActive)
        assertEquals(SleepTimerOption.Off, controller.state.value.option)
    }
}
