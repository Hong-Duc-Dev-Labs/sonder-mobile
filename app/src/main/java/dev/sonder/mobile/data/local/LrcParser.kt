package dev.sonder.mobile.data.local

import dev.sonder.mobile.data.LyricsDto
import dev.sonder.mobile.data.LyricsLineDto

object LrcParser {
    private val TIME_TAG_REGEX = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val META_TAG_REGEX = Regex("""^\[[a-zA-Z]+:.*]$""")

    fun parse(rawText: String?, source: String = "Local .lrc"): LyricsDto? {
        if (rawText.isNullOrBlank()) return null

        val syncedLines = mutableListOf<LyricsLineDto>()
        val plainLines = mutableListOf<LyricsLineDto>()

        for (rawLine in rawText.lineSequence()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue

            val matches = TIME_TAG_REGEX.findAll(trimmed).toList()
            if (matches.isNotEmpty()) {
                val text = TIME_TAG_REGEX.replace(trimmed, "").trim()
                if (text.isNotEmpty()) {
                    for (match in matches) {
                        val minutes = match.groupValues[1].toLongOrNull() ?: 0L
                        val seconds = match.groupValues[2].toLongOrNull() ?: 0L
                        val fracRaw = match.groupValues[3]
                        val millis = when (fracRaw.length) {
                            0 -> 0L
                            1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                            2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                            else -> fracRaw.take(3).toLongOrNull() ?: 0L
                        }
                        val startMs = minutes * 60_000L + seconds * 1_000L + millis
                        syncedLines.add(LyricsLineDto(startMs = startMs, text = text))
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
