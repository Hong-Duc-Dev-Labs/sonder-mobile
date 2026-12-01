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
    fun remoteLosslessAndDsdStreamsRouteToRustWhenAvailable() {
        val formats = listOf("dsf", "dff", "aiff", "aif", "aifc", "alac", "m4a", "flac", "wav")
        for (fmt in formats) {
            assertTrue(
                "Expected https:// $fmt to route to Rust",
                shouldUseRustBackend("https://192.168.1.10:8443/api/v1/stream/1", fmt, rustAvailable = true),
            )
            assertTrue(
                "Expected http:// $fmt to route to Rust",
                shouldUseRustBackend("http://127.0.0.1:8080/api/v1/stream/1", fmt, rustAvailable = true),
            )
        }
    }

    @Test
    fun unsupportedFormatsAndUnknownSchemesNeverRouteToRust() {
        assertFalse(
            shouldUseRustBackend("https://192.168.1.10:8443/api/v1/stream/1", "mp3", rustAvailable = true),
        )
        assertFalse(
            shouldUseRustBackend("content://media/external/audio/media/42", "ogg", rustAvailable = true),
        )
        assertFalse(
            shouldUseRustBackend("rtsp://192.168.1.10/stream", "flac", rustAvailable = true),
        )
        assertFalse(
            shouldUseRustBackend("", "flac", rustAvailable = true),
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
        assertFalse(
            shouldUseRustBackend("https://192.168.1.10:8443/api/v1/stream/1", "flac", rustAvailable = false),
        )
    }
}
