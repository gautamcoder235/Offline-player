package com.coda.player.core.library

import com.coda.player.core.model.AlbumGroup
import com.coda.player.core.model.AlbumType
import com.coda.player.core.model.Track
import java.net.URLDecoder
import java.text.Normalizer

/**
 * Album grouping, junk filtering, multi-disc merging, and release classification
 * matching MusicVault's `albumUtils.ts`.
 */
object AlbumUtils {

    val GENERIC_ALBUM_NAMES: Set<String> = setOf(
        "greatest hits",
        "live",
        "ep",
        "single",
        "singles",
        "best of",
        "the best of",
        "remix",
        "remixes",
        "anthology",
        "acoustic",
        "unplugged",
        "deluxe",
        "self-titled",
        "platinum hits",
        "gold",
    )

    private val GENERIC_FOLDER_NAMES: Set<String> = setOf(
        "music",
        "my music",
        "downloads",
        "download",
        "offline music",
        "songs",
        "tracks",
        "audio",
        "desktop",
        "mp3",
        "flac",
        "unknown",
        "unknown album",
        "various",
    )

    private val JUNK_ALBUM_NAMES: Set<String> = setOf(
        "offline music",
        "unknown album",
        "unknown",
        "untitled",
        "album",
        "various",
        "track",
        "none",
        "n/a",
        "search result",
        "download",
        "downloads",
    )

    private val NON_ALNUM_REGEX = Regex("[^\\p{L}\\p{N}]")
    private val COMBINING_DIACRITICS_REGEX = Regex("[\\u0300-\\u036f]")
    private val DISC_MARKER_BRACKETED_REGEX = Regex(
        "\\s*[\\[(](?:disc|cd)\\s*\\d+(?:\\s*of\\s*\\d+)?[\\])]",
        RegexOption.IGNORE_CASE,
    )
    private val DISC_MARKER_DASH_REGEX = Regex(
        "\\s+-\\s+(?:disc|cd)\\s*\\d+$",
        RegexOption.IGNORE_CASE,
    )
    private val PARENT_DISC_SUFFIX_REGEX = Regex(
        "\\s*[\\[(]?(?:disc|cd)\\s*\\d+[\\])]?$",
        RegexOption.IGNORE_CASE,
    )
    private val LEADING_TRACK_NUM_REGEX = Regex("^(\\d{1,3})\\s*[-._\\s]")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    fun isJunkAlbumName(name: String?): Boolean {
        if (name.isNullOrBlank()) return true
        val trimmed = name.trim()
        val lettersOrDigits = trimmed.replace(NON_ALNUM_REGEX, "")
        if (lettersOrDigits.isEmpty()) return true
        return trimmed.lowercase() in JUNK_ALBUM_NAMES
    }

    internal fun extractParentFolderName(filePath: String?): String? {
        if (filePath.isNullOrBlank()) return null
        val decoded = if (filePath.startsWith("content://", ignoreCase = true)) {
            runCatching { URLDecoder.decode(filePath, Charsets.UTF_8.name()) }.getOrDefault(filePath)
        } else {
            filePath
        }
        val parts = decoded.split('/', '\\', ':').filter { it.isNotBlank() }
        if (parts.size < 2) return null
        val parent = parts[parts.size - 2].trim()
        if (parent.isEmpty() || parent.endsWith(":")) return null
        val cleaned = parent.replace(PARENT_DISC_SUFFIX_REGEX, "").trim()
        if (cleaned.isEmpty() || cleaned.lowercase() in GENERIC_FOLDER_NAMES) return null
        return cleaned
    }

    fun resolveTrackAlbumName(track: Track, folderCounts: Map<String, Int>? = null): String {
        if (!isJunkAlbumName(track.album)) {
            val cleaned = track.album
                .trim()
                .replace(DISC_MARKER_BRACKETED_REGEX, "")
                .replace(DISC_MARKER_DASH_REGEX, "")
                .trim()
            if (cleaned.isNotEmpty() && !isJunkAlbumName(cleaned)) {
                return cleaned
            }
            return track.album.trim()
        }

        val parentFolder = extractParentFolderName(track.filePath)
        if (parentFolder != null && (folderCounts == null || (folderCounts[parentFolder.lowercase()] ?: 0) >= 2)) {
            return parentFolder
        }

        return "Singles & Unsorted"
    }

    fun normalizeAlbumKey(name: String): String {
        if (name.isEmpty()) return ""
        return Normalizer.normalize(name.lowercase(), Normalizer.Form.NFD)
            .replace(COMBINING_DIACRITICS_REGEX, "")
            .replace(DISC_MARKER_BRACKETED_REGEX, " ")
            .replace(NON_ALNUM_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
    }

    fun inferTrackNumberFromPath(filePath: String?): Int {
        if (filePath.isNullOrBlank()) return 9999
        val decoded = if (filePath.startsWith("content://", ignoreCase = true)) {
            runCatching { URLDecoder.decode(filePath, Charsets.UTF_8.name()) }.getOrDefault(filePath)
        } else {
            filePath
        }
        val fileName = decoded.split('/', '\\', ':').lastOrNull().orEmpty()
        val match = LEADING_TRACK_NUM_REGEX.find(fileName) ?: return 9999
        val num = match.groupValues[1].toIntOrNull() ?: return 9999
        return if (num in 1..499) num else 9999
    }

    private fun resolveAlbumYear(tracks: List<Track>): Int? {
        val counts = HashMap<Int, Int>()
        for (t in tracks) {
            val y = t.year
            if (y != null && y in 1900..2100) {
                counts[y] = (counts[y] ?: 0) + 1
            }
        }
        var bestYear: Int? = null
        var bestCount = 0
        for ((year, count) in counts) {
            if (count > bestCount) {
                bestCount = count
                bestYear = year
            }
        }
        return bestYear
    }

    fun determineAlbumArtist(tracks: List<Track>, albumName: String): Pair<String, Boolean> {
        if (tracks.isEmpty()) {
            return "Unknown Artist" to false
        }

        val explicitAlbumArtist = tracks.firstNotNullOfOrNull { t ->
            val trimmed = t.albumArtist?.trim()
            val lower = trimmed?.lowercase()
            if (!trimmed.isNullOrEmpty() && lower != "various artists" && lower != "various" && lower != "soundtrack") {
                trimmed
            } else {
                null
            }
        }

        val primaryArtistsSet = HashSet<String>()
        val primaryArtistsList = mutableListOf<String>()

        for (t in tracks) {
            val rawArtist = t.artist.trim().ifEmpty { "Unknown Artist" }
            val parts = ArtistUtils.splitArtistString(rawArtist)
            val primary = ArtistUtils.cleanArtistName(parts.firstOrNull() ?: "Unknown Artist")
            val key = ArtistUtils.normalizeArtistKey(primary)
            if (key.isNotEmpty() && primaryArtistsSet.add(key)) {
                primaryArtistsList.add(primary)
            }
        }

        val lowerAlbum = albumName.lowercase()
        val isSoundtrack = lowerAlbum.contains("soundtrack") ||
            lowerAlbum.contains("original motion picture") ||
            lowerAlbum.contains(" ost")

        if (primaryArtistsList.size >= 3) {
            if (isSoundtrack) {
                return "Original Soundtrack" to true
            }
            if (explicitAlbumArtist != null) {
                return ArtistUtils.cleanArtistName(explicitAlbumArtist) to false
            }
            return "Various Artists" to true
        }

        if (explicitAlbumArtist != null) {
            return ArtistUtils.cleanArtistName(explicitAlbumArtist) to false
        }

        if (primaryArtistsList.size == 1) {
            return primaryArtistsList[0] to false
        }

        if (primaryArtistsList.size == 2) {
            return "${primaryArtistsList[0]} & ${primaryArtistsList[1]}" to false
        }

        return "Various Artists" to true
    }

    private fun resolveAlbumArtistKey(
        track: Track,
        albumName: String,
        knownAlbumArtistByAlbum: Map<String, String>,
        multiArtistAlbums: Set<String>,
    ): String {
        val lowerAlbum = albumName.lowercase()
        val normalizedAlbum = normalizeAlbumKey(albumName)
        val rawAlbumArtist = track.albumArtist?.trim().orEmpty()
        val lowerAlbumArtist = rawAlbumArtist.lowercase()

        if (albumName == "Singles & Unsorted") {
            return "__unsorted__"
        }

        val isCompilationOrSoundtrack =
            lowerAlbumArtist == "various artists" ||
                lowerAlbumArtist == "various" ||
                lowerAlbumArtist == "soundtrack" ||
                lowerAlbum.contains("soundtrack") ||
                lowerAlbum.contains("original motion picture") ||
                lowerAlbum.contains(" ost")

        if (isCompilationOrSoundtrack) {
            return "__compilation__"
        }

        if (rawAlbumArtist.isNotEmpty()) {
            return ArtistUtils.normalizeArtistKey(rawAlbumArtist)
        }

        if (normalizedAlbum !in GENERIC_ALBUM_NAMES && normalizedAlbum in multiArtistAlbums) {
            return "__compilation__"
        }

        val knownArtistKey = knownAlbumArtistByAlbum[normalizedAlbum]
        val parts = ArtistUtils.splitArtistString(track.artist)
        val primaryArtistKey = ArtistUtils.normalizeArtistKey(parts.firstOrNull() ?: "Unknown Artist")
        if (knownArtistKey != null) {
            val allArtists = parts.map { ArtistUtils.normalizeArtistKey(it) }
            if (knownArtistKey in allArtists) {
                return knownArtistKey
            }
        }

        if (normalizedAlbum in GENERIC_ALBUM_NAMES) {
            return primaryArtistKey.ifEmpty { "unknown_artist" }
        }

        return primaryArtistKey
    }

    private class MutableAlbumBucket(
        val name: String,
        val key: String,
        val tracks: MutableList<Track>,
    )

    fun groupTracksIntoAlbums(tracks: List<Track>): List<AlbumGroup> {
        val folderCounts = HashMap<String, Int>()
        for (track in tracks) {
            if (isJunkAlbumName(track.album)) {
                val folder = extractParentFolderName(track.filePath)
                if (folder != null) {
                    val key = folder.lowercase()
                    folderCounts[key] = (folderCounts[key] ?: 0) + 1
                }
            }
        }

        val knownAlbumArtistByAlbum = HashMap<String, String>()
        val artistsPerAlbum = HashMap<String, MutableSet<String>>()

        for (track in tracks) {
            val albumName = resolveTrackAlbumName(track, folderCounts)
            val normAlbum = normalizeAlbumKey(albumName)
            if (normAlbum.isEmpty()) continue

            val rawAA = track.albumArtist?.trim()
            if (!rawAA.isNullOrEmpty()) {
                val lowerAA = rawAA.lowercase()
                if (
                    lowerAA != "various artists" &&
                    lowerAA != "various" &&
                    lowerAA != "soundtrack" &&
                    normAlbum !in GENERIC_ALBUM_NAMES &&
                    !knownAlbumArtistByAlbum.containsKey(normAlbum)
                ) {
                    knownAlbumArtistByAlbum[normAlbum] = ArtistUtils.normalizeArtistKey(rawAA)
                }
            }

            if (normAlbum !in GENERIC_ALBUM_NAMES) {
                val parts = ArtistUtils.splitArtistString(track.artist)
                val pKey = ArtistUtils.normalizeArtistKey(parts.firstOrNull() ?: "Unknown Artist")
                if (pKey.isNotEmpty()) {
                    artistsPerAlbum.getOrPut(normAlbum) { HashSet() }.add(pKey)
                }
            }
        }

        val multiArtistAlbums = HashSet<String>()
        for ((normAlbum, artists) in artistsPerAlbum) {
            if (artists.size >= 3) {
                multiArtistAlbums.add(normAlbum)
            }
        }

        val map = LinkedHashMap<String, MutableAlbumBucket>()
        for (track in tracks) {
            val albumName = resolveTrackAlbumName(track, folderCounts)
            val normalizedAlbum = normalizeAlbumKey(albumName)
            val albumArtistKey = resolveAlbumArtistKey(
                track = track,
                albumName = albumName,
                knownAlbumArtistByAlbum = knownAlbumArtistByAlbum,
                multiArtistAlbums = multiArtistAlbums,
            )
            val groupKey = "${albumArtistKey}___$normalizedAlbum"
            val existing = map[groupKey]
            if (existing == null) {
                map[groupKey] = MutableAlbumBucket(
                    name = albumName,
                    key = groupKey,
                    tracks = mutableListOf(track),
                )
            } else {
                existing.tracks.add(track)
            }
        }

        val result = mutableListOf<AlbumGroup>()
        val standaloneSinglesTracks = mutableListOf<Track>()

        for (data in map.values) {
            if (data.name == "Singles & Unsorted" || data.tracks.size == 1) {
                standaloneSinglesTracks.addAll(data.tracks)
                continue
            }

            val sortedTracks = data.tracks.sortedWith(
                compareBy<Track>(
                    { if ((it.discNumber ?: 0) > 0) it.discNumber!! else 1 },
                    { if ((it.trackNumber ?: 0) > 0) it.trackNumber!! else inferTrackNumberFromPath(it.filePath) },
                    { it.title.lowercase() },
                ),
            )

            val (artist, isCompilation) = determineAlbumArtist(sortedTracks, data.name)
            val coverArt = sortedTracks.firstOrNull { !it.coverArt.isNullOrEmpty() }?.coverArt
            val year = resolveAlbumYear(sortedTracks)
            val totalDuration = sortedTracks.sumOf { it.durationSec }
            val dateAdded = sortedTracks.maxOfOrNull { it.dateAdded ?: 0L } ?: 0L
            val playCount = sortedTracks.sumOf { it.playCount }
            val releaseType = if (sortedTracks.size <= 6) AlbumType.EP else AlbumType.ALBUM

            result.add(
                AlbumGroup(
                    key = data.key,
                    name = data.name,
                    artist = artist,
                    year = year,
                    coverArt = coverArt,
                    tracks = sortedTracks,
                    isCompilation = isCompilation,
                    trackCount = sortedTracks.size,
                    totalDurationSec = totalDuration,
                    releaseType = releaseType,
                    dateAdded = dateAdded,
                    playCount = playCount,
                ),
            )
        }

        if (standaloneSinglesTracks.isNotEmpty()) {
            val sortedSingles = standaloneSinglesTracks.sortedBy { it.title.lowercase() }
            val coverArt = sortedSingles.firstOrNull { !it.coverArt.isNullOrEmpty() }?.coverArt
            val year = resolveAlbumYear(sortedSingles)
            val totalDuration = sortedSingles.sumOf { it.durationSec }
            val dateAdded = sortedSingles.maxOfOrNull { it.dateAdded ?: 0L } ?: 0L
            val playCount = sortedSingles.sumOf { it.playCount }

            result.add(
                AlbumGroup(
                    key = "__singles_collection__",
                    name = "Singles & Standalone",
                    artist = "Various Artists",
                    year = year,
                    coverArt = coverArt,
                    tracks = sortedSingles,
                    isCompilation = true,
                    trackCount = sortedSingles.size,
                    totalDurationSec = totalDuration,
                    releaseType = AlbumType.SINGLE,
                    dateAdded = dateAdded,
                    playCount = playCount,
                ),
            )
        }

        return result.sortedBy { it.name.lowercase() }
    }

    fun findAlbumGroupForTrack(tracks: List<Track>, targetTrack: Track): AlbumGroup? {
        return groupTracksIntoAlbums(tracks).firstOrNull { group ->
            group.tracks.any { it.id == targetTrack.id }
        }
    }
}
