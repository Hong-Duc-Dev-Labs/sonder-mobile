package dev.sonder.mobile.data.local

import dev.sonder.mobile.data.LyricsDto
import dev.sonder.mobile.data.LyricsLineDto
import dev.sonder.mobile.data.LyricsWordDto

object LrcParser {
    private val TIME_TAG_REGEX = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val WORD_TAG_REGEX = Regex("""<(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?>""")
    private val META_TAG_REGEX = Regex("""^\[[a-zA-Z]+:.*]$""")

    private fun parseTimestampMs(match: MatchResult): Long {
        val minutes = match.groupValues[1].toLongOrNull() ?: 0L
        val seconds = match.groupValues[2].toLongOrNull() ?: 0L
        val fracRaw = match.groupValues[3]
        val millis = when (fracRaw.length) {
            0 -> 0L
            1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
            2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
            else -> fracRaw.take(3).toLongOrNull() ?: 0L
        }
        return minutes * 60_000L + seconds * 1_000L + millis
    }

    private fun parseEnhancedWords(rawLineBody: String, lineStartMs: Long): Pair<String, List<LyricsWordDto>> {
        val wordMatches = WORD_TAG_REGEX.findAll(rawLineBody).toList()
        if (wordMatches.isEmpty()) return rawLineBody.trim() to emptyList()

        val cleanBuilder = StringBuilder()
        val rawSegments = mutableListOf<Pair<Long, String>>()
        if (wordMatches.first().range.first > 0) {
            val prefix = rawLineBody.substring(0, wordMatches.first().range.first)
            if (prefix.isNotEmpty()) {
                rawSegments.add(lineStartMs to prefix)
                cleanBuilder.append(prefix)
            }
        }
        for (i in wordMatches.indices) {
            val m = wordMatches[i]
            val ts = parseTimestampMs(m)
            val segStart = m.range.last + 1
            val segEnd = if (i + 1 < wordMatches.size) wordMatches[i + 1].range.first else rawLineBody.length
            val segText = rawLineBody.substring(segStart, segEnd)
            if (segText.isNotEmpty()) {
                rawSegments.add(ts to segText)
                cleanBuilder.append(segText)
            }
        }
        val cleanText = cleanBuilder.toString().trim()
        if (rawSegments.isEmpty()) return cleanText to emptyList()

        val words = rawSegments.mapIndexed { idx, (start, text) ->
            val nextStart = rawSegments.getOrNull(idx + 1)?.first ?: (start + 400L)
            LyricsWordDto(
                startMs = start,
                endMs = maxOf(start, nextStart),
                text = text,
            )
        }
        return cleanText to words
    }

    fun parse(rawText: String?, source: String = "Local .lrc"): LyricsDto? {
        if (rawText.isNullOrBlank()) return null

        val syncedLines = mutableListOf<LyricsLineDto>()
        val plainLines = mutableListOf<LyricsLineDto>()

        for (rawLine in rawText.lineSequence()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue

            val matches = TIME_TAG_REGEX.findAll(trimmed).toList()
            if (matches.isNotEmpty()) {
                val rawBody = TIME_TAG_REGEX.replace(trimmed, "")
                val firstStartMs = parseTimestampMs(matches.first())
                val (text, enhancedWords) = parseEnhancedWords(rawBody, firstStartMs)
                if (text.isNotEmpty()) {
                    for (match in matches) {
                        val startMs = parseTimestampMs(match)
                        val words = if (matches.size == 1) enhancedWords else emptyList()
                        syncedLines.add(LyricsLineDto(startMs = startMs, text = text, words = words))
                    }
                }
            } else if (!META_TAG_REGEX.matches(trimmed)) {
                plainLines.add(LyricsLineDto(startMs = 0L, text = trimmed))
            }
        }

        return when {
            syncedLines.isNotEmpty() -> LyricsDto(
                source = source,
                synced = true,
                lines = syncedLines.sortedBy { it.startMs },
            )
            plainLines.isNotEmpty() -> LyricsDto(
                source = source,
                synced = false,
                lines = plainLines,
            )
            else -> null
        }
    }
}
