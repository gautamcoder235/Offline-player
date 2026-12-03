package com.coda.player.core.library

import com.coda.player.core.model.ArtistGroup
import com.coda.player.core.model.Track
import java.text.Normalizer

/**
 * Artist parsing, normalization, and grouping utilities matching MusicVault's `artistUtils.ts`.
 */
object ArtistUtils {

    private val PROTECTED_ARTISTS = linkedSetOf(
        "ac/dc",
        "simon & garfunkel",
        "earth, wind & fire",
        "crosby, stills, nash & young",
        "crosby, stills & nash",
        "above & beyond",
        "florence + the machine",
        "florence and the machine",
        "kool & the gang",
        "hall & oates",
        "daryl hall & john oates",
        "tom petty and the heartbreakers",
        "bob dylan & the band",
        "kc & the sunshine band",
        "huey lewis & the news",
        "captain & tennille",
        "mumford & sons",
        "iron & wine",
        "king gizzard & the lizard wizard",
        "tyler, the creator",
        "blood, sweat & tears",
        "emerson, lake & palmer",
        "peter, paul and mary",
        "sly & the family stone",
        "joan jett & the blackhearts",
        "echo & the bunnymen",
        "siouxsie and the banshees",
        "of monsters and men",
        "francis and the lights",
        "marina and the diamonds",
        "alvin and the chipmunks",
        "ziggy marley & the melody makers",
    )

    private val JUNK_ARTIST_TOKENS = setOf(
        "unknown artist",
        "unknown",
        "various artists",
        "various",
        "none",
        "n/a",
        "na",
        "null",
        "undefined",
        "h?",
        "artist",
    )

    private val CHANNEL_OR_LABEL_EXACT = setOf(
        "t-series",
        "t series",
        "sony music india",
        "sonymusicindiavevo",
        "sony music",
        "zee music company",
        "zee music",
        "lyrical bam hindi",
        "yrf",
        "yash raj films",
        "vishesh films",
        "saregama",
        "saregama music",
        "tips official",
        "tips music",
        "speed records",
        "shemaroo",
        "eros now",
        "dharma productions",
        "super cassettes industries private limited",
        "think music india",
        "think music telugu",
        "rootnode cinema",
        "s originals",
        "d-muze india",
        "ta editor",
    )

    private val COMBINING_DIACRITICS_REGEX = Regex("[\\u0300-\\u036f]")
    private val NON_ALNUM_REGEX = Regex("[^\\p{L}\\p{N}]")
    private val CHANNEL_KEYWORD_REGEX = Regex(
        "\\b(?:records|productions|films|music company|music india|lyrical|lyrics|playlist|official channel)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val LEADING_TRAILING_QUOTES_REGEX = Regex("^[\"'`\\s]+|[\"'`\\s]+$")
    private val TOPIC_SUFFIX_REGEX = Regex("\\s*-\\s*topic$", RegexOption.IGNORE_CASE)
    private val PAREN_SUFFIX_REGEX = Regex(
        "\\s*\\((?:official(?:\\s+(?:video|audio|music\\s+video))?|remastered|lyrics?|deluxe)\\)$",
        RegexOption.IGNORE_CASE,
    )
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val FEATURE_IN_TITLE_REGEX = Regex(
        "[(\\[{\\s](?:feat\\.?|ft\\.?|featuring|with)\\s+([^\\])}]+)[\\])}]",
        RegexOption.IGNORE_CASE,
    )
    private val SPLIT_ARTIST_REGEX = Regex(
        "(?:;\\s*|\\s*[/\\\\|]\\s*|,\\s*|\\s+(?:feat\\.?|ft\\.?|featuring|with|vs\\.?)\\s+|\\s+(?:&|\\+|x|X)\\s+)",
        RegexOption.IGNORE_CASE,
    )

    fun isJunkArtistName(raw: String?): Boolean {
        if (raw == null) return true
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return true

        val normalized = Normalizer.normalize(trimmed, Normalizer.Form.NFKD)
            .replace(COMBINING_DIACRITICS_REGEX, "")
        val alnum = normalized.replace(NON_ALNUM_REGEX, "")
        if (alnum.length < 2) return true

        val lower = normalized.lowercase().trim()
        if (lower in JUNK_ARTIST_TOKENS) return true

        return lower.contains("private limited") ||
            lower.contains("pvt ltd") ||
            lower.contains("pvt. ltd") ||
            lower.contains("cassettes industries")
    }

    fun isChannelOrLabelName(name: String): Boolean {
        val norm = normalizeArtistKey(name)
        if (norm.isEmpty()) return false
        if (norm in CHANNEL_OR_LABEL_EXACT) return true
        return norm.endsWith("vevo") || CHANNEL_KEYWORD_REGEX.containsMatchIn(norm)
    }

    fun cleanArtistName(raw: String): String {
        if (raw.isEmpty()) return ""
        return raw
            .replace(LEADING_TRAILING_QUOTES_REGEX, "")
            .replace(TOPIC_SUFFIX_REGEX, "")
            .replace(PAREN_SUFFIX_REGEX, "")
            .replace('–', '-')
            .replace('—', '-')
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
    }

    fun normalizeArtistKey(name: String): String {
        if (name.isEmpty()) return ""
        return Normalizer.normalize(name, Normalizer.Form.NFKD)
            .lowercase()
            .replace(COMBINING_DIACRITICS_REGEX, "")
            .replace('.', ' ')
            .replace("'", "")
            .replace("`", "")
            .replace("\"", "")
            .replace(Regex("[-–—]+"), " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
    }

    fun extractArtistsFromTitle(title: String): List<String> {
        if (title.isEmpty()) return emptyList()
        val extracted = mutableListOf<String>()
        for (match in FEATURE_IN_TITLE_REGEX.findAll(title)) {
            val rawContent = match.groupValues.getOrNull(1)
            if (!rawContent.isNullOrBlank()) {
                extracted.addAll(splitArtistString(rawContent))
            }
        }
        return extracted
    }

    fun splitArtistString(raw: String): List<String> {
        val trimmed = cleanArtistName(raw)
        if (trimmed.isEmpty()) return emptyList()

        val lower = trimmed.lowercase()
        if (lower in PROTECTED_ARTISTS) {
            return listOf(trimmed)
        }

        var working = trimmed
        val placeholders = LinkedHashMap<String, String>()
        var placeholderIndex = 0

        for (protectedName in PROTECTED_ARTISTS) {
            val idx = working.lowercase().indexOf(protectedName)
            if (idx != -1) {
                val token = "__PROTECTED_ARTIST_${placeholderIndex++}__"
                val originalSub = working.substring(idx, idx + protectedName.length)
                placeholders[token] = originalSub
                working = working.substring(0, idx) + token + working.substring(idx + protectedName.length)
            }
        }

        val rawParts = working.split(SPLIT_ARTIST_REGEX)
        val result = mutableListOf<String>()

        for (part in rawParts) {
            var resolved = part
            for ((token, orig) in placeholders) {
                resolved = resolved.replace(token, orig)
            }

            val cleaned = cleanArtistName(resolved)
            if (
                cleaned.isNotEmpty() &&
                !isJunkArtistName(cleaned) &&
                result.none { normalizeArtistKey(it) == normalizeArtistKey(cleaned) }
            ) {
                result.add(cleaned)
            }
        }

        if (result.isNotEmpty()) return result
        return if (isJunkArtistName(trimmed)) emptyList() else listOf(trimmed)
    }

    fun parseTrackArtists(track: Track): ParsedArtists {
        val rawArtist = track.artist.trim()
        val artistParts = splitArtistString(rawArtist)
        val titleFeatures = extractArtistsFromTitle(track.title)

        val primary = artistParts.firstOrNull() ?: "Unknown Artist"
        val featureCandidates = artistParts.drop(1) + titleFeatures

        val primaryKey = normalizeArtistKey(primary)
        val seenKeys = mutableSetOf(primaryKey)
        val features = mutableListOf<String>()

        for (feat in featureCandidates) {
            if (isJunkArtistName(feat)) continue
            val key = normalizeArtistKey(feat)
            if (key.isNotEmpty() && seenKeys.add(key)) {
                features.add(feat)
            }
        }

        val all = listOf(primary) + features
        return ParsedArtists(primary = primary, features = features, all = all)
    }

    fun trackIncludesArtist(track: Track, artistName: String): Boolean {
        if (artistName.isBlank()) return false
        val targetKey = normalizeArtistKey(artistName)
        if (targetKey.isEmpty()) return false

        val parsed = parseTrackArtists(track)
        if (parsed.all.any { normalizeArtistKey(it) == targetKey }) {
            return true
        }

        val rawArtistKey = normalizeArtistKey(track.artist)
        return rawArtistKey.contains(targetKey)
    }

    private class MutableArtistBucket(
        val name: String,
        val leadTracks: MutableList<Track> = mutableListOf(),
        val collabTracks: MutableList<Track> = mutableListOf(),
        val albums: MutableSet<String> = mutableSetOf(),
        var coverArt: String? = null,
    )

    fun groupTracksByArtist(tracks: List<Track>): List<ArtistGroup> {
        val map = LinkedHashMap<String, MutableArtistBucket>()

        // First pass: collect known non-channel artist keys
        val knownRealArtistNames = LinkedHashMap<String, String>()
        for (track in tracks) {
            val primary = parseTrackArtists(track).primary
            val key = normalizeArtistKey(primary)
            if (
                key.isNotEmpty() &&
                primary != "Unknown Artist" &&
                !isChannelOrLabelName(primary) &&
                !knownRealArtistNames.containsKey(key)
            ) {
                knownRealArtistNames[key] = primary
            }
        }

        for (track in tracks) {
            val (primary, features, _) = parseTrackArtists(track)
            val primaryKey = normalizeArtistKey(primary)

            if (primaryKey.isNotEmpty() && primary != "Unknown Artist") {
                val bucket = map[primaryKey]
                if (bucket == null) {
                    val albums = mutableSetOf<String>()
                    if (track.album.isNotEmpty()) albums.add(track.album.lowercase())
                    map[primaryKey] = MutableArtistBucket(
                        name = primary,
                        leadTracks = mutableListOf(track),
                        albums = albums,
                        coverArt = track.coverArt,
                    )
                } else {
                    if (bucket.leadTracks.none { it.id == track.id }) {
                        bucket.leadTracks.add(track)
                    }
                    if (track.album.isNotEmpty()) bucket.albums.add(track.album.lowercase())
                    if (bucket.coverArt == null && track.coverArt != null) bucket.coverArt = track.coverArt
                }
            }

            // If primary was a YouTube channel / label or Unknown Artist, match known artists in title
            if (primary == "Unknown Artist" || isChannelOrLabelName(primary)) {
                val normTitle = normalizeArtistKey(track.title)
                if (normTitle.isNotEmpty()) {
                    for ((realKey, _) in knownRealArtistNames) {
                        if (realKey.length >= 4 && normTitle.contains(realKey)) {
                            val existing = map[realKey]
                            if (
                                existing != null &&
                                existing.leadTracks.none { it.id == track.id } &&
                                existing.collabTracks.none { it.id == track.id }
                            ) {
                                existing.collabTracks.add(track)
                                if (existing.coverArt == null && track.coverArt != null) {
                                    existing.coverArt = track.coverArt
                                }
                            }
                        }
                    }
                }
            }

            // Collaborators / Featured artists
            for (feat in features) {
                val featKey = normalizeArtistKey(feat)
                if (featKey.isEmpty() || featKey == primaryKey) continue

                val bucket = map[featKey]
                if (bucket == null) {
                    val albums = mutableSetOf<String>()
                    if (track.album.isNotEmpty()) albums.add(track.album.lowercase())
                    map[featKey] = MutableArtistBucket(
                        name = feat,
                        collabTracks = mutableListOf(track),
                        albums = albums,
                        coverArt = track.coverArt,
                    )
                } else {
                    if (
                        bucket.collabTracks.none { it.id == track.id } &&
                        bucket.leadTracks.none { it.id == track.id }
                    ) {
                        bucket.collabTracks.add(track)
                    }
                    if (track.album.isNotEmpty()) bucket.albums.add(track.album.lowercase())
                    if (bucket.coverArt == null && track.coverArt != null) bucket.coverArt = track.coverArt
                }
            }
        }

        val groups = mutableListOf<ArtistGroup>()
        for ((normalizedKey, data) in map) {
            if (data.leadTracks.isEmpty() && data.collabTracks.size < 2) {
                continue
            }

            val trackMap = LinkedHashMap<String, Track>()
            for (t in data.leadTracks) trackMap[t.id] = t
            for (t in data.collabTracks) {
                if (!trackMap.containsKey(t.id)) trackMap[t.id] = t
            }

            val allTracks = trackMap.values.sortedBy { it.title.lowercase() }
            groups.add(
                ArtistGroup(
                    name = data.name,
                    normalizedKey = normalizedKey,
                    tracks = allTracks,
                    leadTracks = data.leadTracks.toList(),
                    collabTracks = data.collabTracks.toList(),
                    albumCount = data.albums.size.coerceAtLeast(1),
                    coverArt = data.coverArt,
                    isChannelOrLabel = isChannelOrLabelName(data.name),
                ),
            )
        }

        return groups.sortedBy { it.name.lowercase() }
    }

    fun getArtistTracks(tracks: List<Track>, artistName: String): Triple<List<Track>, List<Track>, List<Track>> {
        val targetKey = normalizeArtistKey(artistName)
        if (targetKey.isEmpty()) {
            return Triple(emptyList(), emptyList(), emptyList())
        }

        val lead = mutableListOf<Track>()
        val collab = mutableListOf<Track>()
        val seenIds = mutableSetOf<String>()

        for (track in tracks) {
            if (!seenIds.add(track.id)) continue
            val (primary, features, _) = parseTrackArtists(track)
            val primaryKey = normalizeArtistKey(primary)

            if (primaryKey == targetKey) {
                lead.add(track)
            } else if (
                features.any { normalizeArtistKey(it) == targetKey } ||
                trackIncludesArtist(track, artistName)
            ) {
                collab.add(track)
            } else {
                seenIds.remove(track.id)
            }
        }

        val sortedLead = lead.sortedBy { it.title.lowercase() }
        val sortedCollab = collab.sortedBy { it.title.lowercase() }
        return Triple(sortedLead + sortedCollab, sortedLead, sortedCollab)
    }

    fun getArtistPlaylistTrackIds(tracks: List<Track>, artistName: String): List<String> {
        return getArtistTracks(tracks, artistName).first.map { it.id }
    }
}
