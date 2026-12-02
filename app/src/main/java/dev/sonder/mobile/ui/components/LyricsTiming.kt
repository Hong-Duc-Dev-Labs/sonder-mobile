package dev.sonder.mobile.ui.components

import dev.sonder.mobile.data.LyricsLineDto
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

data class TimedLyricWord(
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val charStart: Int,
    val charEnd: Int,
)

data class TimedLyricLine(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<TimedLyricWord>,
    val hasExplicitWordTimings: Boolean,
)

data class InterludeInfo(
    val startMs: Long,
    val endMs: Long,
) {
    fun progressAt(positionMs: Long): Float {
        val span = (endMs - startMs).coerceAtLeast(100L)
        return ((positionMs - startMs).toFloat() / span.toFloat()).coerceIn(0f, 1f)
    }
}

/**
 * Pure timing and word-interpolation engine for running lyrics, adapted from
 * Sonder Desktop's `lyrics.ts` for Compose `TextLayoutResult` character sweeps.
 */
object LyricsTiming {
    private const val DEFAULT_LINE_SPAN_MS = 6_000L
    private const val MAX_LINE_SPAN_MS = 8_000L
    private const val ACTIVE_SING_SPAN_RATIO = 0.85
    private const val INTERLUDE_THRESHOLD_MS = 4_000L

    private val PUNCTUATION_CHARS = setOf('.', ',', '!', '?', ':', ';', '…', '—', '"', '\'', '(', ')', '[', ']', '{', '}')

    fun isCjkChar(ch: Char): Boolean {
        val code = ch.code
        return code in 0x4E00..0x9FFF || // CJK Unified Ideographs
            code in 0x3400..0x4DBF || // CJK Extension A
            code in 0x3040..0x309F || // Hiragana
            code in 0x30A0..0x30FF || // Katakana
            code in 0xAC00..0xD7AF // Hangul Syllables
    }

    internal fun tokenWeight(token: String): Double {
        var weight = 0.0
        for (c in token) {
            weight += if (c in PUNCTUATION_CHARS) 0.25 else 1.0
        }
        return max(0.5, weight)
    }

    /**
     * Binary-searches for the last line whose [TimedLyricLine.startMs] <= [positionMs].
     * Returns -1 before the first line.
     */
    fun activeLineIndex(lines: List<TimedLyricLine>, positionMs: Long): Int {
        var lo = 0
        var hi = lines.lastIndex
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].startMs <= positionMs) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return found
    }

    /**
     * Prepares timed lines with bounded end timestamps and word-level timing ranges.
     * Uses explicit enhanced-LRC word timings when present, otherwise synthesizes
     * character-weighted word timings over 85% of the line's active singing span.
     */
    fun prepareTimedLines(lines: List<LyricsLineDto>): List<TimedLyricLine> {
        return lines.mapIndexed { index, line ->
            val nextLine = lines.getOrNull(index + 1)
            val displayText = line.text.trim().ifBlank { "···" }
            val boundedEnd = if (nextLine != null) {
                max(line.startMs, min(line.startMs + MAX_LINE_SPAN_MS, nextLine.startMs))
            } else {
                line.startMs + DEFAULT_LINE_SPAN_MS
            }

            if (line.words.isNotEmpty()) {
                val mappedWords = mapExplicitWords(displayText, line)
                val explicitEnd = mappedWords.lastOrNull()?.endMs ?: boundedEnd
                TimedLyricLine(
                    index = index,
                    startMs = line.startMs,
                    endMs = max(boundedEnd, explicitEnd),
                    text = displayText,
                    words = mappedWords,
                    hasExplicitWordTimings = true,
                )
            } else {
                val spread = spreadWords(displayText, line.startMs, boundedEnd)
                TimedLyricLine(
                    index = index,
                    startMs = line.startMs,
                    endMs = boundedEnd,
                    text = displayText,
                    words = spread,
                    hasExplicitWordTimings = false,
                )
            }
        }
    }

    private fun mapExplicitWords(displayText: String, line: LyricsLineDto): List<TimedLyricWord> {
        val result = ArrayList<TimedLyricWord>(line.words.size)
        var cursor = 0
        for (word in line.words) {
            val cleanWord = word.text.trim()
            if (cleanWord.isEmpty()) continue
            val foundAt = displayText.indexOf(cleanWord, startIndex = cursor)
            val charStart = if (foundAt >= 0) foundAt else cursor.coerceAtMost(displayText.length)
            val charEnd = (charStart + cleanWord.length).coerceAtMost(displayText.length)
            cursor = charEnd
            result.add(
                TimedLyricWord(
                    text = cleanWord,
                    startMs = word.startMs,
                    endMs = max(word.startMs, word.endMs),
                    charStart = charStart,
                    charEnd = charEnd,
                ),
            )
        }
        return result
    }

    fun spreadWords(text: String, startMs: Long, endMs: Long): List<TimedLyricWord> {
        if (text.isEmpty()) return emptyList()

        data class TokenRange(val token: String, val start: Int, val end: Int)
        val tokens = mutableListOf<TokenRange>()
        var tokenStart = -1

        for (i in text.indices) {
            val ch = text[i]
            when {
                ch.isWhitespace() -> {
                    if (tokenStart >= 0) {
                        tokens.add(TokenRange(text.substring(tokenStart, i), tokenStart, i))
                        tokenStart = -1
                    }
                }
                isCjkChar(ch) -> {
                    if (tokenStart >= 0) {
                        tokens.add(TokenRange(text.substring(tokenStart, i), tokenStart, i))
                        tokenStart = -1
                    }
                    tokens.add(TokenRange(ch.toString(), i, i + 1))
                }
                else -> {
                    if (tokenStart < 0) tokenStart = i
                }
            }
        }
        if (tokenStart >= 0) {
            tokens.add(TokenRange(text.substring(tokenStart), tokenStart, text.length))
        }

        if (tokens.isEmpty()) return emptyList()

        val safeEndMs = max(startMs, endMs)
        val span = (safeEndMs - startMs) * ACTIVE_SING_SPAN_RATIO
        val totalWeight = tokens.sumOf { tokenWeight(it.token) }
        if (totalWeight <= 0.0) return emptyList()

        var cumWeight = 0.0
        return tokens.map { tr ->
            val w = tokenWeight(tr.token)
            val nextWeight = cumWeight + w
            val wordStart = startMs + ((cumWeight / totalWeight) * span).roundToLong()
            val wordEnd = startMs + ((nextWeight / totalWeight) * span).roundToLong()
            cumWeight = nextWeight
            TimedLyricWord(
                text = tr.token,
                startMs = wordStart,
                endMs = max(wordStart, wordEnd),
                charStart = tr.start,
                charEnd = tr.end,
            )
        }
    }

    /**
     * Returns the continuous fractional character index `[0f, line.text.length]` reached at [positionMs].
     * Used by the Draw-phase gradient sweep so multi-line and word-timed lyrics glide at 60/120fps.
     */
    fun sweepCharPosition(line: TimedLyricLine, positionMs: Long): Float {
        val len = line.text.length.toFloat()
        if (len <= 0f) return 0f
        if (positionMs <= line.startMs) return 0f
        if (line.words.isEmpty()) {
            val span = (line.endMs - line.startMs).coerceAtLeast(1L)
            return (((positionMs - line.startMs).toFloat() / span.toFloat()).coerceIn(0f, 1f)) * len
        }
        val firstWord = line.words.first()
        if (positionMs < firstWord.startMs) return 0f

        for (i in line.words.indices) {
            val word = line.words[i]
            if (positionMs < word.endMs) {
                val wordSpan = (word.endMs - word.startMs).coerceAtLeast(1L)
                val t = ((positionMs - word.startMs).toFloat() / wordSpan.toFloat()).coerceIn(0f, 1f)
                return word.charStart + (word.charEnd - word.charStart) * t
            }
            val nextWord = line.words.getOrNull(i + 1)
            if (nextWord != null && positionMs < nextWord.startMs) {
                // Smoothly bridge trailing space between words
                val gap = (nextWord.startMs - word.endMs).coerceAtLeast(1L)
                val t = ((positionMs - word.endMs).toFloat() / gap.toFloat()).coerceIn(0f, 1f)
                return word.charEnd + (nextWord.charStart - word.charEnd) * t
            }
        }
        return len
    }

    /**
     * Detects instrumental / interlude gaps (> 4s) before the first lyric or between lines.
     */
    fun interludeInfo(
        lines: List<TimedLyricLine>,
        activeIndex: Int,
        positionMs: Long,
    ): InterludeInfo? {
        if (lines.isEmpty()) return null
        val first = lines.first()
        if (first.startMs > INTERLUDE_THRESHOLD_MS && positionMs < first.startMs) {
            return InterludeInfo(startMs = 0L, endMs = first.startMs)
        }
        val cur = lines.getOrNull(activeIndex) ?: return null
        val next = lines.getOrNull(activeIndex + 1) ?: return null
        val gap = next.startMs - cur.endMs
        if (gap > INTERLUDE_THRESHOLD_MS && positionMs in cur.endMs until next.startMs) {
            return InterludeInfo(startMs = cur.endMs, endMs = next.startMs)
        }
        return null
    }
}
