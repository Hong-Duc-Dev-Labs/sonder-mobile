package dev.sonder.mobile.ui.components

import dev.sonder.mobile.data.LyricsLineDto
import dev.sonder.mobile.data.LyricsWordDto
import dev.sonder.mobile.data.local.LrcParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsTimingTest {
    @Test
    fun activeLineIndexBinarySearchHandlesBoundaries() {
        val lines = LyricsTiming.prepareTimedLines(
            listOf(
                LyricsLineDto(1_000L, "First line"),
                LyricsLineDto(4_000L, "Second line"),
                LyricsLineDto(9_000L, "Third line"),
            ),
        )

        assertEquals(-1, LyricsTiming.activeLineIndex(lines, 500L))
        assertEquals(0, LyricsTiming.activeLineIndex(lines, 1_000L))
        assertEquals(0, LyricsTiming.activeLineIndex(lines, 3_999L))
        assertEquals(1, LyricsTiming.activeLineIndex(lines, 4_000L))
        assertEquals(2, LyricsTiming.activeLineIndex(lines, 15_000L))
    }

    @Test
    fun spreadWordsTokenizesLatinAndCjkWithMonotonicTimings() {
        val words = LyricsTiming.spreadWords("Hello 世界!", startMs = 1_000L, endMs = 5_000L)
        assertEquals(listOf("Hello", "世", "界", "!"), words.map { it.text })
        assertEquals(0, words.first().charStart)
        assertEquals(5, words.first().charEnd)
        assertTrue(words.zipWithNext().all { (a, b) -> a.endMs <= b.startMs })
        // 85% active singing span of 4000ms = 3400ms -> ends around 4400ms
        assertEquals(4_400L, words.last().endMs)
    }

    @Test
    fun sweepCharPositionInterpolatesSmoothlyAcrossWords() {
        val line = LyricsTiming.prepareTimedLines(
            listOf(
                LyricsLineDto(
                    startMs = 1_000L,
                    text = "Hello world",
                    words = listOf(
                        LyricsWordDto(1_000L, 2_000L, "Hello"),
                        LyricsWordDto(2_000L, 3_000L, "world"),
                    ),
                ),
            ),
        ).first()

        assertEquals(0f, LyricsTiming.sweepCharPosition(line, 900L), 0.01f)
        assertEquals(2.5f, LyricsTiming.sweepCharPosition(line, 1_500L), 0.01f)
        assertEquals(6.0f, LyricsTiming.sweepCharPosition(line, 2_000L), 0.01f)
        assertEquals(8.5f, LyricsTiming.sweepCharPosition(line, 2_500L), 0.01f)
        assertEquals(11.0f, LyricsTiming.sweepCharPosition(line, 3_200L), 0.01f)
    }

    @Test
    fun interludeInfoDetectsIntroAndMidSongBreaksOverFourSeconds() {
        val lines = LyricsTiming.prepareTimedLines(
            listOf(
                LyricsLineDto(6_000L, "Intro finished"),
                LyricsLineDto(16_000L, "After break"),
            ),
        )

        val intro = LyricsTiming.interludeInfo(lines, activeIndex = -1, positionMs = 3_000L)
        assertNotNull(intro)
        assertEquals(0L, intro!!.startMs)
        assertEquals(6_000L, intro.endMs)
        assertEquals(0.5f, intro.progressAt(3_000L), 0.01f)

        // Line 0 ends at min(6000 + 8000, 16000) = 14000, gap = 2000ms <= 4000ms -> no interlude
        assertNull(LyricsTiming.interludeInfo(lines, activeIndex = 0, positionMs = 14_500L))
    }

    @Test
    fun lrcParserExtractsEnhancedWordTimestamps() {
        val raw = "[00:10.00]<00:10.00>Shine <00:10.50>on <00:11.00>you"
        val parsed = LrcParser.parse(raw)
        assertNotNull(parsed)
        assertTrue(parsed!!.synced)
        assertEquals(1, parsed.lines.size)
        val line = parsed.lines.first()
        assertEquals("Shine on you", line.text)
        assertEquals(3, line.words.size)
        assertEquals(10_000L, line.words[0].startMs)
        assertEquals(10_500L, line.words[0].endMs)
        assertEquals("Shine ", line.words[0].text)
    }
}
