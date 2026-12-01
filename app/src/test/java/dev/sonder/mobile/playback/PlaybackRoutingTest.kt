package dev.sonder.mobile.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRoutingTest {
    @Test
    fun localLosslessAndDsdRouteToRustWhenAvailable() {
        val formats = listOf("dsf", "dff", "aiff", "aif", "aifc", "alac", "m4a", "flac", "wav")
        for (fmt in formats) {
            assertTrue(
                "Expected content:// $fmt to route to Rust",
                shouldUseRustBackend("content://media/external/audio/media/42", fmt, rustAvailable = true),
            )
            assertTrue(
                "Expected file:// $fmt to route to Rust",
                shouldUseRustBackend("file:///storage/emulated/0/Music/track.$fmt", fmt, rustAvailable = true),
            )
        }
    }

    @Test
    fun remoteStreamsNeverRouteToRust() {
        assertFalse(
            shouldUseRustBackend("https://192.168.1.10:8443/api/tracks/1/stream", "flac", rustAvailable = true),
        )
        assertFalse(
            shouldUseRustBackend("http://127.0.0.1:8080/api/tracks/1/stream", "dsf", rustAvailable = true),
        )
    }

    @Test
    fun fallsBackToMedia3WhenRustUnavailable() {
        assertFalse(
            shouldUseRustBackend("content://media/external/audio/media/42", "flac", rustAvailable = false),
        )
        assertFalse(
            shouldUseRustBackend("content://media/external/audio/media/42", "dsf", rustAvailable = false),
        )
    }
}
