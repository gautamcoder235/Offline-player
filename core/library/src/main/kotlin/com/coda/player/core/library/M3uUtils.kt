package com.coda.player.core.library

import com.coda.player.core.model.M3uPlaylist
import com.coda.player.core.model.M3uTrackEntry
import com.coda.player.core.model.Track
import java.net.URLDecoder
import kotlin.math.roundToInt

/**
 * M3U / M3U8 playlist serializer, parser, and library track matcher
 * matching MusicVault's `m3u.ts` and `PlayerContext.tsx`.
 */
object M3uUtils {

    fun generateM3u8(playlistName: String, tracks: List<Track>): String {
        return buildString {
            append("#EXTM3U\n")
            append("#EXTENC:UTF-8\n")
            append("#PLAYLIST:").append(playlistName).append('\n')
            for (track in tracks) {
                val durationSec = track.durationSec.roundToInt()
                val title = track.title.ifBlank { "Unknown Title" }
                val artist = track.artist.ifBlank { "Unknown Artist" }
                append("#EXTINF:").append(durationSec).append(',').append(artist).append(" - ").append(title).append('\n')
                append(track.filePath).append('\n')
            }
        }
    }

    fun parseM3u8(content: String): M3uPlaylist {
        val lines = content.removePrefix("\uFEFF").split(Regex("\\r?\\n"))
        val entries = mutableListOf<M3uTrackEntry>()
        var name: String? = null

        var currentDuration = 0.0
        var currentTitle = ""
        var currentArtist = ""

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            when {
                line.startsWith("#PLAYLIST:", ignoreCase = true) -> {
                    name = line.substring(10).trim()
                }
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    val infoPart = line.substring(8)
                    val firstComma = infoPart.indexOf(',')
                    if (firstComma != -1) {
                        val durStr = infoPart.substring(0, firstComma).trim()
                        currentDuration = durStr.toDoubleOrNull() ?: 0.0
                        val textPart = infoPart.substring(firstComma + 1).trim()
                        val hyphenIndex = textPart.indexOf(" - ")
                        if (hyphenIndex != -1) {
                            currentArtist = textPart.substring(0, hyphenIndex).trim()
                            currentTitle = textPart.substring(hyphenIndex + 3).trim()
                        } else {
                            currentArtist = ""
                            currentTitle = textPart
                        }
                    }
                }
                !line.startsWith("#") -> {
                    entries.add(
                        M3uTrackEntry(
                            durationSec = currentDuration,
                            title = currentTitle.ifBlank { "Unknown Title" },
                            artist = currentArtist.ifBlank { null },
                            path = line,
                        ),
                    )
                    currentDuration = 0.0
                    currentTitle = ""
                    currentArtist = ""
                }
            }
        }

        return M3uPlaylist(name = name, entries = entries)
    }

    /**
     * Resolves parsed M3U entries against local library tracks by:
     * 1. Exact path match (normalized)
     * 2. Filename match (for cross-device/re-mounted M3U files)
     * 3. `artist - title` match
     */
    fun matchEntriesToTrackIds(entries: List<M3uTrackEntry>, tracks: List<Track>): List<String> {
        val matchedIds = LinkedHashSet<String>()

        for (entry in entries) {
            val entryPathNorm = normalizePathForMatch(entry.path)
            val entryFileName = extractFileName(entry.path)

            val match = tracks.firstOrNull { t ->
                normalizePathForMatch(t.filePath) == entryPathNorm
            } ?: tracks.firstOrNull { t ->
                entryFileName.isNotEmpty() && extractFileName(t.filePath).equals(entryFileName, ignoreCase = true)
            } ?: tracks.firstOrNull { t ->
                val entryArtist = entry.artist?.trim().orEmpty()
                val entryTitle = entry.title.trim()
                val sameFormatted = entryArtist.isNotEmpty() &&
                    "${t.artist} - ${t.title}".equals("$entryArtist - $entryTitle", ignoreCase = true)
                val sameFields = entryArtist.isNotEmpty() &&
                    t.title.equals(entryTitle, ignoreCase = true) &&
                    t.artist.equals(entryArtist, ignoreCase = true)
                sameFormatted || sameFields
            }

            if (match != null) {
                matchedIds.add(match.id)
            }
        }

        return matchedIds.toList()
    }

    private fun normalizePathForMatch(path: String): String {
        return path.trim().replace('\\', '/')
    }

    private fun extractFileName(path: String): String {
        val decoded = if (path.startsWith("content://", ignoreCase = true)) {
            runCatching { URLDecoder.decode(path, Charsets.UTF_8.name()) }.getOrDefault(path)
        } else {
            path
        }
        return decoded.replace('\\', '/').substringAfterLast('/').substringAfterLast(':').trim()
    }
}
