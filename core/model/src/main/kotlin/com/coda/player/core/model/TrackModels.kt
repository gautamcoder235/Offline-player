package com.coda.player.core.model

import kotlinx.serialization.Serializable

/**
 * Core immutable audio track domain model matching MusicVault's Track contract.
 */
@Serializable
data class Track(
    val id: String,
    val filePath: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String? = null,
    val fileFormat: String? = null,
    val dateAdded: Long? = null,
    val lastPlayed: Long? = null,
    val durationSec: Double = 0.0,
    val durationStr: String = "0:00",
    val year: Int? = null,
    val bitrate: Int? = null,
    val sizeBytes: Long = 0L,
    val coverArt: String? = null,
    val streamUrl: String = "",
    val previewUrl: String? = null,
    val isOnline: Boolean = false,
    val playCount: Int = 0,
    val lyrics: String? = null,
    val matchingLyricSnippet: String? = null,
    val replayGainDb: Double? = null,
    val queueId: String? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val genre: String? = null,
    val mtimeMs: Long = 0L,
    val stats: TrackListeningStats? = null,
)

/**
 * Affinity and listening telemetry statistics for a track across all time ranges.
 */
@Serializable
data class TrackListeningStats(
    val trackId: String,
    val playCount: Int = 0,
    val completeCount: Int = 0,
    val skipCount: Int = 0,
    val partialCount: Int = 0,
    val totalListenDurationSec: Double = 0.0,
    val lastPlayedAt: Long = 0L,
    val firstPlayedAt: Long = 0L,
    val replayCount: Int = 0,
    val completionRate: Int = 0,
    val scoreTrending: Double = 0.0,
    val scoreShortTerm: Double = 0.0,
    val scoreMediumTerm: Double = 0.0,
    val scoreAllTime: Double = 0.0,
    val isOnRepeat: Boolean = false,
    val isTrending: Boolean = false,
)

/**
 * Individual playback session event persisted for affinity calculations.
 */
@Serializable
data class PlayEvent(
    val id: String,
    val trackId: String,
    val timestampMs: Long,
    val durationPlayedSec: Double,
    val trackDurationSec: Double,
    val completed: Boolean,
    val wasReplay: Boolean,
)

/**
 * Time-range filter options for the Top Tracks affinity leaderboard.
 */
@Serializable
enum class TopTracksRange(val id: String, val label: String) {
    TRENDING("trending", "Hot Now"),
    SHORT_TERM("short_term", "On Repeat"),
    MEDIUM_TERM("medium_term", "Past 6 Months"),
    ALL_TIME("all_time", "All Time"),
}

/**
 * Release classification for grouped albums.
 */
@Serializable
enum class AlbumType(val label: String) {
    SINGLE("Single"),
    EP("EP"),
    ALBUM("Album"),
    COMPILATION("Compilation"),
}

/**
 * Grouped album collection derived from tracks in the library.
 */
@Serializable
data class AlbumGroup(
    val key: String,
    val name: String,
    val artist: String,
    val year: Int? = null,
    val coverArt: String? = null,
    val tracks: List<Track> = emptyList(),
    val isCompilation: Boolean = false,
    val trackCount: Int = tracks.size,
    val totalDurationSec: Double = 0.0,
    val releaseType: AlbumType = AlbumType.ALBUM,
    val dateAdded: Long = 0L,
    val playCount: Int = 0,
)

/**
 * Grouped artist collection separating lead credits from collaborations.
 */
@Serializable
data class ArtistGroup(
    val name: String,
    val normalizedKey: String,
    val tracks: List<Track> = emptyList(),
    val leadTracks: List<Track> = emptyList(),
    val collabTracks: List<Track> = emptyList(),
    val albumCount: Int = 0,
    val coverArt: String? = null,
    val isChannelOrLabel: Boolean = false,
)

/**
 * User-submitted edits to an audio file's embedded metadata tags.
 */
@Serializable
data class TagUpdate(
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String? = null,
    val year: Int? = null,
    val genre: String? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val removeCoverArt: Boolean = false,
)
