package com.coda.player.core.library

import com.coda.player.core.model.Track
import java.text.Normalizer

/**
 * Weighted metadata + lyrics fuzzy search engine with NFD normalization, CJK support,
 * highlighted snippet generation, and a bounded 1500-entry LRU cache matching `lyricsSearch.tsx`.
 */
object LyricsSearchEngine {

    const val MAX_CACHE_SIZE: Int = 1500

    private data class SearchableLine(
        val original: String,
        val lower: String,
        val normalized: String,
        val words: List<String>,
    )

    private data class CachedLyrics(
        val cleanLines: List<String>,
        val searchableLines: List<SearchableLine>,
        val fullLowerText: String,
        val fullNormalizedText: String,
    )

    private val cacheLock = Any()
    private val lyricsCache = LinkedHashMap<String, CachedLyrics>(256, 0.75f, true)

    private val CJK_REGEX = Regex(
        "[\\u3040-\\u30ff\\u3400-\\u4dbf\\u4e00-\\u9fff\\uf900-\\ufaff\\uff66-\\uff9f]",
    )
    private val COMBINING_LATIN_REGEX = Regex("[\\u0300-\\u036f]")
    private val APOSTROPHE_REGEX = Regex("['\\u2018\\u2019`]")
    private val SMART_QUOTE_REGEX = Regex("[\"\\u201C\\u201D]")
    private val NON_WORD_SPACE_REGEX = Regex("[^\\p{L}\\p{M}\\p{N}\\s]")
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val HEADER_TAG_REGEX = Regex("^\\[[a-zA-Z]+:[^\\]]*\\]")
    private val TIMESTAMP_REGEX = Regex(
        "\\[\\d{1,2}:\\d{2}(?:[.:]\\d{1,3})?\\]|<\\d{1,2}:\\d{2}(?:[.:]\\d{1,3})?>",
    )

    fun isCjkText(str: String): Boolean = CJK_REGEX.containsMatchIn(str)

    fun normalizeSearchText(text: String): String {
        if (text.isEmpty()) return ""
        val withoutBom = text.removePrefix("\uFEFF")
        return Normalizer.normalize(withoutBom, Normalizer.Form.NFD)
            .replace(COMBINING_LATIN_REGEX, "")
            .replace(APOSTROPHE_REGEX, "")
            .replace(SMART_QUOTE_REGEX, " ")
            .replace(NON_WORD_SPACE_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
            .lowercase()
    }

    fun extractCleanLyricLines(rawLyrics: String): List<String> {
        if (rawLyrics.isBlank()) return emptyList()
        val rawLines = rawLyrics.removePrefix("\uFEFF").split(Regex("\\r?\\n"))
        val clean = mutableListOf<String>()

        for (raw in rawLines) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            if (HEADER_TAG_REGEX.containsMatchIn(trimmed)) continue
            val text = trimmed.replace(TIMESTAMP_REGEX, "").trim()
            if (text.isNotEmpty()) {
                clean.add(text)
            }
        }

        return clean
    }

    internal fun clearCache() {
        synchronized(cacheLock) {
            lyricsCache.clear()
        }
    }

    internal fun cacheSize(): Int {
        synchronized(cacheLock) {
            return lyricsCache.size
        }
    }

    private fun getCachedLyrics(trackId: String, rawLyrics: String): CachedLyrics {
        val cacheKey = "${trackId}_${rawLyrics.length}"
        synchronized(cacheLock) {
            lyricsCache[cacheKey]?.let { return it }

            if (lyricsCache.size >= MAX_CACHE_SIZE) {
                val toRemove = lyricsCache.keys.take(MAX_CACHE_SIZE / 2)
                for (k in toRemove) {
                    lyricsCache.remove(k)
                }
            }

            val cleanLines = extractCleanLyricLines(rawLyrics)
            val searchableLines = cleanLines.map { line ->
                val lower = line.lowercase()
                val normalized = normalizeSearchText(line)
                val words = normalized.split(MULTI_SPACE_REGEX).filter { it.isNotEmpty() }
                SearchableLine(
                    original = line,
                    lower = lower,
                    normalized = normalized,
                    words = words,
                )
            }

            val built = CachedLyrics(
                cleanLines = cleanLines,
                searchableLines = searchableLines,
                fullLowerText = searchableLines.joinToString("\n") { it.lower },
                fullNormalizedText = searchableLines.joinToString("\n") { it.normalized },
            )
            lyricsCache[cacheKey] = built
            return built
        }
    }

    fun createLyricSnippet(line: String, query: String, maxLength: Int = 70): String {
        val trimmed = line.trim()
        if (trimmed.length <= maxLength) {
            return trimmed
        }

        val qLower = query.lowercase().trim()
        val lineLower = trimmed.lowercase()

        var matchIdx = lineLower.indexOf(qLower)
        var matchLen = qLower.length

        if (matchIdx == -1) {
            val rawTerms = qLower.split(MULTI_SPACE_REGEX).filter { it.length >= 2 }
            for (term in rawTerms) {
                val idx = lineLower.indexOf(term)
                if (idx != -1) {
                    matchIdx = idx
                    matchLen = term.length
                    break
                }
            }
        }

        if (matchIdx == -1) {
            val normTerms = normalizeSearchText(query).split(MULTI_SPACE_REGEX).filter { it.length >= 2 }
            for (term in normTerms) {
                val idx = lineLower.indexOf(term)
                if (idx != -1) {
                    matchIdx = idx
                    matchLen = term.length
                    break
                }
            }
        }

        if (matchIdx == -1) {
            matchIdx = 0
            matchLen = minOf(query.length, 10)
        }

        val matchEnd = matchIdx + matchLen
        val halfWindow = (maxLength - matchLen) / 2
        var start = maxOf(0, matchIdx - maxOf(10, halfWindow))
        var end = minOf(trimmed.length, start + maxLength)

        if (end - start < maxLength && start > 0) {
            start = maxOf(0, end - maxLength)
        }

        if (start > 0) {
            val nextSpace = trimmed.indexOf(' ', start)
            if (nextSpace != -1 && nextSpace < matchIdx && nextSpace - start < 8) {
                start = nextSpace + 1
            }
        }

        if (end < trimmed.length) {
            val prevSpace = trimmed.lastIndexOf(' ', end)
            if (prevSpace != -1 && prevSpace > matchEnd && end - prevSpace < 8) {
                end = prevSpace
            }
        }

        var snippet = trimmed.substring(start, end).trim()
        if (start > 0) snippet = "...$snippet"
        if (end < trimmed.length) snippet = "$snippet..."
        return snippet
    }

    fun getMatchingLyricSnippet(
        trackId: String,
        lyrics: String?,
        query: String,
    ): LyricSnippetResult? {
        val q = query.trim()
        if (q.isEmpty() || lyrics.isNullOrBlank()) return null

        val isCjk = isCjkText(q)
        if (!isCjk && q.length < 3) return null

        val cached = getCachedLyrics(trackId, lyrics)
        val qLower = q.lowercase()
        val qNorm = normalizeSearchText(q)
        val qWords = qNorm.split(MULTI_SPACE_REGEX).filter { it.isNotEmpty() }

        val quickLowerHit = cached.fullLowerText.contains(qLower)
        val quickNormHit = qNorm.length >= 2 && cached.fullNormalizedText.contains(qNorm)
        val quickWordsHit = qWords.isNotEmpty() && qWords.all { cached.fullNormalizedText.contains(it) }

        if (!quickLowerHit && !quickNormHit && !quickWordsHit) {
            return null
        }

        // 1. Exact phrase match in any line
        for (line in cached.searchableLines) {
            if (line.lower.contains(qLower) || (qNorm.length >= 2 && line.normalized.contains(qNorm))) {
                return LyricSnippetResult(
                    snippet = createLyricSnippet(line.original, q),
                    score = 55,
                )
            }
        }

        // 2. Multi-word: all words in same line
        if (qWords.size >= 2) {
            for (line in cached.searchableLines) {
                if (qWords.all { line.normalized.contains(it) }) {
                    return LyricSnippetResult(
                        snippet = createLyricSnippet(line.original, q),
                        score = 42,
                    )
                }
            }

            // 3. Multi-word: >= 2 significant words (len >= 3) in same line
            val sigWords = qWords.filter { it.length >= 3 }
            if (sigWords.size >= 2) {
                for (line in cached.searchableLines) {
                    val matchCount = sigWords.count { line.normalized.contains(it) }
                    if (matchCount >= 2) {
                        return LyricSnippetResult(
                            snippet = createLyricSnippet(line.original, q),
                            score = 28,
                        )
                    }
                }
            }
        }

        // 4. Single-word match
        if (qWords.size == 1 && (isCjk || qNorm.length >= 3)) {
            val singleWord = qWords[0]
            for (line in cached.searchableLines) {
                val isWordMatch = if (isCjk) {
                    line.lower.contains(singleWord)
                } else {
                    singleWord in line.words || line.normalized.contains(singleWord)
                }
                if (isWordMatch) {
                    return LyricSnippetResult(
                        snippet = createLyricSnippet(line.original, q),
                        score = 35,
                    )
                }
            }
        }

        return null
    }

    fun matchTrackWithLyrics(track: Track, rawQuery: String): TrackMatchResult {
        val query = rawQuery.trim()
        if (query.isEmpty()) {
            return TrackMatchResult(
                track = track.copy(matchingLyricSnippet = null),
                matched = true,
                score = 0,
                lyricsSnippet = null,
                isLyricsOnlyMatch = false,
            )
        }

        val qLower = query.lowercase()
        val qNorm = normalizeSearchText(query)
        val isCjk = isCjkText(query)
        val minLength = if (isCjk) 1 else 3

        val titleLower = track.title.lowercase()
        val artistLower = track.artist.lowercase()
        val albumLower = track.album.lowercase()

        val titleNorm = normalizeSearchText(track.title)
        val artistNorm = normalizeSearchText(track.artist)
        val albumNorm = normalizeSearchText(track.album)

        val titleMatch = titleLower.contains(qLower) || (qNorm.length >= minLength && titleNorm.contains(qNorm))
        val artistMatch = artistLower.contains(qLower) || (qNorm.length >= minLength && artistNorm.contains(qNorm))
        val albumMatch = albumLower.contains(qLower) || (qNorm.length >= minLength && albumNorm.contains(qNorm))

        val lyricsResult = if (!track.lyrics.isNullOrBlank() && (isCjk || query.length >= 3)) {
            getMatchingLyricSnippet(track.id, track.lyrics, query)
        } else {
            null
        }
        val lyricsMatch = lyricsResult != null

        val matched = titleMatch || artistMatch || albumMatch || lyricsMatch
        if (!matched) {
            return TrackMatchResult(
                track = track.copy(matchingLyricSnippet = null),
                matched = false,
                score = 0,
                lyricsSnippet = null,
                isLyricsOnlyMatch = false,
            )
        }

        var score = 0
        if (titleMatch) {
            score += when {
                titleLower == qLower || titleNorm == qNorm -> 160
                titleLower.startsWith(qLower) || titleNorm.startsWith(qNorm) -> 130
                else -> 100
            }
        }

        if (artistMatch) {
            score += when {
                artistLower == qLower || artistNorm == qNorm -> 120
                artistLower.startsWith(qLower) || artistNorm.startsWith(qNorm) -> 95
                else -> 75
            }
        }

        if (albumMatch) {
            score += 45
        }

        if (lyricsResult != null) {
            score += lyricsResult.score
        }

        val isLyricsOnlyMatch = lyricsMatch && !titleMatch && !artistMatch
        val displaySnippet = if (isLyricsOnlyMatch) lyricsResult?.snippet else null

        return TrackMatchResult(
            track = track.copy(matchingLyricSnippet = displaySnippet),
            matched = true,
            score = score,
            lyricsSnippet = displaySnippet,
            isLyricsOnlyMatch = isLyricsOnlyMatch,
        )
    }

    /**
     * Searches and ranks [tracks] against [rawQuery] by descending relevance score.
     */
    fun searchTracks(tracks: List<Track>, rawQuery: String): List<TrackMatchResult> {
        val query = rawQuery.trim()
        if (query.isEmpty()) {
            return tracks.map { matchTrackWithLyrics(it, "") }
        }
        return tracks
            .map { matchTrackWithLyrics(it, query) }
            .filter { it.matched }
            .sortedByDescending { it.score }
    }

    /**
     * Finds character ranges inside [snippet] matching [query] terms for Compose highlighting,
     * mirroring `renderHighlightedSnippet` word-boundary and CJK behavior.
     */
    fun findHighlightRanges(snippet: String, query: String): List<IntRange> {
        val trimmedQuery = query.trim()
        if (trimmedQuery.isEmpty() || snippet.isEmpty()) return emptyList()

        val rawTerms = listOf(trimmedQuery) + trimmedQuery.split(MULTI_SPACE_REGEX).filter { it.isNotEmpty() }
        val uniqueTerms = rawTerms.distinct().sortedByDescending { it.length }
        if (uniqueTerms.isEmpty()) return emptyList()

        val patterns = uniqueTerms.map { term ->
            val escaped = Regex.escape(term)
                .replace("'", "['\\u2019]")
                .replace("\u2019", "['\\u2019]")
            if (isCjkText(term)) {
                escaped
            } else {
                "(?<![\\p{L}\\p{M}\\p{N}])$escaped(?![\\p{L}\\p{M}\\p{N}])"
            }
        }

        return runCatching {
            val regex = Regex("(${patterns.joinToString("|")})", setOf(RegexOption.IGNORE_CASE))
            regex.findAll(snippet).map { it.range }.toList()
        }.getOrDefault(emptyList())
    }
}
