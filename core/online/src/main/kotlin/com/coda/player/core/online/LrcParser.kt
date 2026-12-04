package com.coda.player.core.online

import com.coda.player.core.model.LyricLine
import com.coda.player.core.model.LyricWord
import com.coda.player.core.model.LyricsDocument
import kotlin.math.max
import kotlin.math.min

/**
 * Full-featured LRC / Enhanced LRC parser and karaoke timing synthesizer
 * matching MusicVault's `src/utils/helpers.ts` (`parseLrcLyrics`, `findActiveLyricIndex`,
 * `computeKaraokeWords`).
 */
object LrcParser {

    private val OFFSET_REGEX = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)
    private val LINE_TIME_REGEX = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val WORD_TIME_REGEX = Regex("""<(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?>""")
    private val METADATA_TAG_REGEX = Regex("""^\[(ti|ar|al|au|by|offset|length|re|ve):""", RegexOption.IGNORE_CASE)

    /**
     * Parses standard LRC, multi-timestamp lines, `[offset:ms]`, Enhanced LRC `<mm:ss.xx>`
     * word karaoke tags, or falls back to plain lyrics lines.
     */
    fun parse(lrcText: String): LyricsDocument {
        if (lrcText.isBlank()) {
            return LyricsDocument(isSynced = false, lines = emptyList(), rawText = "", source = "none")
        }

        val lines = lrcText.split(Regex("""\r?\n"""))
        val offsetMatch = OFFSET_REGEX.find(lrcText)
        val offsetSec = offsetMatch?.groupValues?.getOrNull(1)?.toLongOrNull()?.div(1000.0) ?: 0.0

        val parsedLines = mutableListOf<MutableLyricLine>()
        var isSynced = false
        var hasWordTimings = false

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            val matches = LINE_TIME_REGEX.findAll(line).toList()
            if (matches.isNotEmpty()) {
                isSynced = true
                val rawContent = LINE_TIME_REGEX.replace(line, "").trim()
                val plainText = WORD_TIME_REGEX.replace(rawContent, "")
                    .replace(Regex("""\s+"""), " ")
                    .trim()

                for (match in matches) {
                    val baseTime = parseTimestampParts(
                        minsStr = match.groupValues[1],
                        secsStr = match.groupValues[2],
                        fracStr = match.groupValues.getOrNull(3)?.takeIf { it.isNotEmpty() },
                    )
                    val time = max(0.0, baseTime + offsetSec)
                    val words = parseKaraokeWords(
                        lineContent = rawContent,
                        lineTimeSec = time,
                        offsetSec = offsetSec,
                    )
                    if (!words.isNullOrEmpty()) {
                        hasWordTimings = true
                    }
                    parsedLines.add(
                        MutableLyricLine(
                            timeSec = time,
                            text = plainText,
                            words = words,
                        ),
                    )
                }
            }
        }

        if (isSynced && parsedLines.isNotEmpty()) {
            parsedLines.sortBy { it.timeSec }

            // Fill final word endTimeSec per line using the next line's start time
            for (i in parsedLines.indices) {
                val words = parsedLines[i].words
                if (!words.isNullOrEmpty()) {
                    val last = words.last()
                    if (last.endTimeSec == null) {
                        val endTime = if (i + 1 < parsedLines.size) {
                            max(last.timeSec + 0.15, parsedLines[i + 1].timeSec)
                        } else {
                            last.timeSec + 1.5
                        }
                        words[words.lastIndex] = last.copy(endTimeSec = endTime)
                    }
                }
            }

            return LyricsDocument(
                isSynced = true,
                lines = parsedLines.map { it.toImmutable() },
                rawText = lrcText,
                source = if (hasWordTimings) "karaoke" else "synced",
            )
        }

        val plainLines = lines
            .map { it.trim() }
            .filter { it.isNotEmpty() && !METADATA_TAG_REGEX.containsMatchIn(it) }
            .mapIndexed { idx, text ->
                LyricLine(timeSec = idx * 4.0, text = text)
            }

        return LyricsDocument(
            isSynced = false,
            lines = plainLines,
            rawText = lrcText,
            source = "plain",
        )
    }

    /**
     * Parses `[offset:ms]` from [lrcText], returning 0 if absent.
     */
    fun extractOffsetMs(lrcText: String): Int {
        val match = OFFSET_REGEX.find(lrcText) ?: return 0
        return match.groupValues.getOrNull(1)?.toIntOrNull() ?: 0
    }

    /**
     * Shifts `[offset:ms]` in [lrcText] by [deltaMs] milliseconds.
     */
    fun applyOffsetDelta(lrcText: String, deltaMs: Int): String {
        val next = (extractOffsetMs(lrcText) + deltaMs).coerceIn(-60_000, 60_000)
        return setOffsetMs(lrcText, next)
    }

    /**
     * Sets or removes `[offset:ms]` in [lrcText] while preserving all lyric lines.
     */
    fun setOffsetMs(lrcText: String, offsetMs: Int): String {
        if (lrcText.isBlank()) return lrcText
        val clamped = offsetMs.coerceIn(-60_000, 60_000)
        val lines = lrcText.split(Regex("""\r?\n""")).toMutableList()
        val existingIdx = lines.indexOfFirst { OFFSET_REGEX.containsMatchIn(it.trim()) }
        if (clamped == 0) {
            if (existingIdx >= 0) {
                lines.removeAt(existingIdx)
            }
        } else {
            val tag = "[offset:$clamped]"
            if (existingIdx >= 0) {
                lines[existingIdx] = OFFSET_REGEX.replace(lines[existingIdx], tag)
            } else {
                lines.add(0, tag)
            }
        }
        return lines.joinToString("\n")
    }

    /**
     * Binary search for the active lyric line index at [currentTimeSec] with [leadSec] lookahead.
     */
    fun findActiveLyricIndex(
        lines: List<LyricLine>,
        currentTimeSec: Double,
        leadSec: Double = 0.08,
    ): Int {
        if (lines.isEmpty()) return -1
        val target = currentTimeSec + leadSec
        if (target < lines[0].timeSec) return -1

        var lo = 0
        var hi = lines.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].timeSec <= target) {
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return hi
    }

    /**
     * Returns explicit karaoke word timings when present on [line], or synthesizes
     * syllable-weighted word spans bounded against trailing instrumental breaks.
     */
    fun synthesizeWordTimings(line: LyricLine, nextLineTimeSec: Double): List<LyricWord> {
        val existing = line.words
        if (!existing.isNullOrEmpty()) {
            return existing
        }

        val tokens = line.text.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList()

        val weights = tokens.map { word -> max(2.2, word.length * 0.65 + 2.0) }
        val totalWeight = weights.sum()
        val totalChars = tokens.sumOf { it.length }

        val gap = if (nextLineTimeSec > line.timeSec) nextLineTimeSec - line.timeSec else 4.0
        val fullLineSpan = max(0.8, gap - min(0.45, gap * 0.07))
        val span = if (gap > 6.5) {
            min(fullLineSpan, max(4.5, min(7.2, totalChars * 0.14 + tokens.size * 0.35)))
        } else {
            fullLineSpan
        }

        var cursor = line.timeSec
        return tokens.mapIndexed { idx, word ->
            val wordDur = (weights[idx] / totalWeight) * span
            val start = cursor
            val end = cursor + wordDur
            cursor = end
            LyricWord(
                timeSec = start,
                endTimeSec = end,
                text = word,
            )
        }
    }

    private fun parseKaraokeWords(
        lineContent: String,
        lineTimeSec: Double,
        offsetSec: Double,
    ): MutableList<LyricWord>? {
        val matches = WORD_TIME_REGEX.findAll(lineContent).toList()
        if (matches.isEmpty()) return null

        val words = mutableListOf<LyricWord>()
        val firstStart = matches[0].range.first
        if (firstStart > 0) {
            val lead = lineContent.substring(0, firstStart).trim()
            if (lead.isNotEmpty()) {
                words.add(LyricWord(timeSec = lineTimeSec, text = lead))
            }
        }

        for (i in matches.indices) {
            val m = matches[i]
            val startIdx = m.range.last + 1
            val endIdx = if (i + 1 < matches.size) matches[i + 1].range.first else lineContent.length
            val chunk = lineContent.substring(startIdx, endIdx).trim()
            if (chunk.isEmpty()) continue

            val rawWordTime = parseTimestampParts(
                minsStr = m.groupValues[1],
                secsStr = m.groupValues[2],
                fracStr = m.groupValues.getOrNull(3)?.takeIf { it.isNotEmpty() },
            )
            val wordTime = max(0.0, rawWordTime + offsetSec)
            words.add(LyricWord(timeSec = wordTime, text = chunk))
        }

        for (i in 0 until words.size - 1) {
            words[i] = words[i].copy(endTimeSec = words[i + 1].timeSec)
        }

        return if (words.isNotEmpty()) words else null
    }

    private fun parseTimestampParts(minsStr: String, secsStr: String, fracStr: String?): Double {
        val mins = minsStr.toIntOrNull() ?: 0
        val secs = secsStr.toIntOrNull() ?: 0
        val msStr = (fracStr ?: "0").padEnd(3, '0').take(3)
        val ms = msStr.toIntOrNull() ?: 0
        return mins * 60.0 + secs + ms / 1000.0
    }

    private class MutableLyricLine(
        val timeSec: Double,
        val text: String,
        val words: MutableList<LyricWord>?,
    ) {
        fun toImmutable(): LyricLine = LyricLine(
            timeSec = timeSec,
            text = text,
            words = words?.toList(),
        )
    }
}
