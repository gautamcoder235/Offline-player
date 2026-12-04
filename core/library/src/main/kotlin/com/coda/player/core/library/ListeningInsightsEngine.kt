package com.coda.player.core.library

import com.coda.player.core.model.PlayEvent
import com.coda.player.core.model.Track
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Aggregated listening analytics ("Sound Capsule") computed locally from Room play history
 * and library metadata.
 */
data class ListeningInsights(
    val totalListeningSec: Double = 0.0,
    val totalPlays: Int = 0,
    val totalCompleted: Int = 0,
    val totalReplays: Int = 0,
    val uniqueTracksPlayed: Int = 0,
    val uniqueArtistsPlayed: Int = 0,
    val currentStreakDays: Int = 0,
    val activeDaysLast30: Int = 0,
    val peakTimeOfDay: String = "—",
    val topArtists: List<InsightArtistEntry> = emptyList(),
    val topTracks: List<InsightTrackEntry> = emptyList(),
    val topAlbums: List<InsightAlbumEntry> = emptyList(),
    val topGenres: List<InsightBucket> = emptyList(),
    val topDecades: List<InsightBucket> = emptyList(),
    val likedCount: Int = 0,
    val libraryCount: Int = 0,
) {
    val hasHistory: Boolean
        get() = totalListeningSec > 0.0 || totalPlays > 0
}

data class InsightArtistEntry(
    val name: String,
    val playCount: Int,
    val listenDurationSec: Double,
    val coverArt: String? = null,
)

data class InsightTrackEntry(
    val track: Track,
    val playCount: Int,
    val listenDurationSec: Double,
)

data class InsightAlbumEntry(
    val name: String,
    val artist: String,
    val playCount: Int,
    val listenDurationSec: Double,
    val coverArt: String? = null,
)

data class InsightBucket(
    val label: String,
    val listenDurationSec: Double,
    val sharePercent: Int,
)

object ListeningInsightsEngine {

    private val GENERIC_ARTISTS = setOf("unknown artist", "unknown", "various artists", "va")
    private val GENERIC_ALBUMS = setOf("unknown album", "online music", "singles & unsorted")
    private val GENERIC_GENRES = setOf("unknown", "other", "music", "misc", "genre")

    fun compute(
        tracks: List<Track>,
        events: List<PlayEvent>,
        likedTrackIds: Set<String> = emptySet(),
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): ListeningInsights {
        val tracksById = tracks.associateBy { it.id }

        var totalSec = 0.0
        var totalPlays = 0
        var totalCompleted = 0
        var totalReplays = 0

        val trackDurations = HashMap<String, Double>()
        val trackPlayCounts = HashMap<String, Int>()
        val activeDates = HashSet<LocalDate>()
        val timeBucketSec = DoubleArray(4) // 0=Morning(5-11), 1=Afternoon(12-16), 2=Evening(17-21), 3=Late Night(22-4)

        val artistPlayCounts = HashMap<String, Int>()
        val artistDurations = HashMap<String, Double>()
        val artistDisplay = HashMap<String, String>()
        val artistArt = HashMap<String, String>()

        val albumPlayCounts = HashMap<String, Int>()
        val albumDurations = HashMap<String, Double>()
        val albumMeta = HashMap<String, Pair<String, String>>() // key -> (name, artist)
        val albumArt = HashMap<String, String>()

        val genreDurations = HashMap<String, Double>()
        val genreDisplay = HashMap<String, String>()
        val decadeDurations = HashMap<Int, Double>()

        val uniqueTrackIds = HashSet<String>()
        val uniqueArtistKeys = HashSet<String>()

        for (ev in events) {
            if (ev.durationPlayedSec < AffinityEngine.MIN_DWELL_SEC) continue
            val matchedTrack = tracksById[ev.trackId]
            val trackDur = if (ev.trackDurationSec > 0.0) {
                ev.trackDurationSec
            } else {
                matchedTrack?.durationSec ?: 0.0
            }
            val isCompleted = ev.completed || (trackDur > 0.0 && (ev.durationPlayedSec / trackDur) >= 0.8)
            val isQualifyingPlay = ev.durationPlayedSec >= 30.0 || isCompleted

            totalSec += ev.durationPlayedSec
            if (isQualifyingPlay) {
                totalPlays++
                trackPlayCounts[ev.trackId] = (trackPlayCounts[ev.trackId] ?: 0) + 1
            }
            if (isCompleted) totalCompleted++
            if (ev.wasReplay && isQualifyingPlay) totalReplays++

            trackDurations[ev.trackId] = (trackDurations[ev.trackId] ?: 0.0) + ev.durationPlayedSec
            if (isQualifyingPlay || ev.durationPlayedSec >= 15.0) {
                uniqueTrackIds.add(ev.trackId)
            }

            val zdt = Instant.ofEpochMilli(ev.timestampMs).atZone(zoneId)
            activeDates.add(zdt.toLocalDate())
            val bucketIdx = when (zdt.hour) {
                in 5..11 -> 0
                in 12..16 -> 1
                in 17..21 -> 2
                else -> 3
            }
            timeBucketSec[bucketIdx] += ev.durationPlayedSec

            if (matchedTrack != null) {
                val primaryArtist = TasteProfileEngine.extractPrimaryArtist(matchedTrack.artist)
                val artistKey = primaryArtist.lowercase(Locale.ROOT)
                if (primaryArtist.isNotBlank() && artistKey !in GENERIC_ARTISTS) {
                    uniqueArtistKeys.add(artistKey)
                    artistDisplay.putIfAbsent(artistKey, primaryArtist)
                    if (!matchedTrack.coverArt.isNullOrBlank()) {
                        artistArt.putIfAbsent(artistKey, matchedTrack.coverArt!!)
                    }
                    artistDurations[artistKey] = (artistDurations[artistKey] ?: 0.0) + ev.durationPlayedSec
                    if (isQualifyingPlay) {
                        artistPlayCounts[artistKey] = (artistPlayCounts[artistKey] ?: 0) + 1
                    }
                }

                val albumName = matchedTrack.album.trim()
                val albumKey = albumName.lowercase(Locale.ROOT)
                if (albumName.isNotBlank() && albumKey !in GENERIC_ALBUMS) {
                    val albumArtist = matchedTrack.albumArtist?.takeIf { it.isNotBlank() } ?: primaryArtist
                    albumMeta.putIfAbsent(albumKey, albumName to albumArtist)
                    if (!matchedTrack.coverArt.isNullOrBlank()) {
                        albumArt.putIfAbsent(albumKey, matchedTrack.coverArt!!)
                    }
                    albumDurations[albumKey] = (albumDurations[albumKey] ?: 0.0) + ev.durationPlayedSec
                    if (isQualifyingPlay) {
                        albumPlayCounts[albumKey] = (albumPlayCounts[albumKey] ?: 0) + 1
                    }
                }

                val genre = matchedTrack.genre?.trim().orEmpty()
                val genreKey = genre.lowercase(Locale.ROOT)
                if (genre.isNotBlank() && genreKey !in GENERIC_GENRES) {
                    genreDisplay.putIfAbsent(genreKey, genre)
                    genreDurations[genreKey] = (genreDurations[genreKey] ?: 0.0) + ev.durationPlayedSec
                }

                val year = matchedTrack.year
                if (year != null && year in 1950..2035) {
                    val decade = (year / 10) * 10
                    decadeDurations[decade] = (decadeDurations[decade] ?: 0.0) + ev.durationPlayedSec
                }
            }
        }

        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val streak = computeStreakDays(activeDates, today)
        val thirtyDaysAgo = today.minusDays(29)
        val activeDaysLast30 = activeDates.count { !it.isBefore(thirtyDaysAgo) && !it.isAfter(today) }

        val peakIdx = timeBucketSec.indices.maxByOrNull { timeBucketSec[it] }
        val peakLabel = if (peakIdx != null && timeBucketSec[peakIdx] > 0.0) {
            when (peakIdx) {
                0 -> "Morning"
                1 -> "Afternoon"
                2 -> "Evening"
                else -> "Late Night"
            }
        } else {
            "—"
        }

        val topArtists = artistDurations.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Double>> { it.value }
                    .thenByDescending { artistPlayCounts[it.key] ?: 0 },
            )
            .take(5)
            .map { (key, sec) ->
                InsightArtistEntry(
                    name = artistDisplay[key] ?: key,
                    playCount = artistPlayCounts[key] ?: 0,
                    listenDurationSec = sec,
                    coverArt = artistArt[key],
                )
            }

        val topTracks = trackDurations.entries
            .mapNotNull { (id, sec) ->
                val track = tracksById[id] ?: return@mapNotNull null
                Triple(track, trackPlayCounts[id] ?: 0, sec)
            }
            .sortedWith(
                compareByDescending<Triple<Track, Int, Double>> { it.third }
                    .thenByDescending { it.second },
            )
            .take(5)
            .map { (track, plays, sec) ->
                InsightTrackEntry(
                    track = track,
                    playCount = plays,
                    listenDurationSec = sec,
                )
            }

        val topAlbums = albumDurations.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Double>> { it.value }
                    .thenByDescending { albumPlayCounts[it.key] ?: 0 },
            )
            .take(5)
            .map { (key, sec) ->
                val (name, artist) = albumMeta[key] ?: (key to "")
                InsightAlbumEntry(
                    name = name,
                    artist = artist,
                    playCount = albumPlayCounts[key] ?: 0,
                    listenDurationSec = sec,
                    coverArt = albumArt[key],
                )
            }

        val totalGenreSec = genreDurations.values.sum().coerceAtLeast(1.0)
        val topGenres = genreDurations.entries
            .sortedByDescending { it.value }
            .take(5)
            .map { (key, sec) ->
                InsightBucket(
                    label = genreDisplay[key] ?: key,
                    listenDurationSec = sec,
                    sharePercent = ((sec / totalGenreSec) * 100.0).roundToInt().coerceIn(1, 100),
                )
            }

        val totalDecadeSec = decadeDurations.values.sum().coerceAtLeast(1.0)
        val topDecades = decadeDurations.entries
            .sortedByDescending { it.value }
            .take(4)
            .map { (decade, sec) ->
                InsightBucket(
                    label = "${decade}s",
                    listenDurationSec = sec,
                    sharePercent = ((sec / totalDecadeSec) * 100.0).roundToInt().coerceIn(1, 100),
                )
            }

        return ListeningInsights(
            totalListeningSec = totalSec,
            totalPlays = totalPlays,
            totalCompleted = totalCompleted,
            totalReplays = totalReplays,
            uniqueTracksPlayed = uniqueTrackIds.size,
            uniqueArtistsPlayed = uniqueArtistKeys.size,
            currentStreakDays = streak,
            activeDaysLast30 = activeDaysLast30,
            peakTimeOfDay = peakLabel,
            topArtists = topArtists,
            topTracks = topTracks,
            topAlbums = topAlbums,
            topGenres = topGenres,
            topDecades = topDecades,
            likedCount = likedTrackIds.size,
            libraryCount = tracks.size,
        )
    }

    internal fun computeStreakDays(activeDates: Set<LocalDate>, today: LocalDate): Int {
        if (activeDates.isEmpty()) return 0
        var cursor = when {
            today in activeDates -> today
            today.minusDays(1) in activeDates -> today.minusDays(1)
            else -> return 0
        }
        var streak = 0
        while (cursor in activeDates) {
            streak++
            cursor = cursor.minusDays(1)
        }
        return streak
    }
}
