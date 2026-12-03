package com.coda.player.core.library

import android.content.IntentSender
import com.coda.player.core.model.Playlist
import com.coda.player.core.model.Track

/**
 * Result of a library scan operation.
 */
data class ScanResult(
    val tracks: List<Track>,
    val addedOrUpdatedCount: Int,
    val prunedCount: Int,
)

/**
 * Result of deleting audio files from storage.
 */
sealed interface DeleteFilesResult {
    data class Success(val deletedTrackIds: List<String>) : DeleteFilesResult

    /**
     * Scoped Storage requires explicit user approval via [intentSender]
     * (from `RecoverableSecurityException` or `MediaStore.createDeleteRequest`).
     */
    data class RequiresUserConsent(
        val intentSender: IntentSender,
        val pendingTrackIds: List<String>,
        val alreadyDeletedTrackIds: List<String> = emptyList(),
    ) : DeleteFilesResult

    data class PartialFailure(
        val deletedTrackIds: List<String>,
        val errors: Map<String, String>,
    ) : DeleteFilesResult
}

/**
 * Exception thrown when modifying an audio file's tags requires user consent
 * via an Android Scoped Storage [intentSender].
 */
class TagWritePermissionRequiredException(
    val intentSender: IntentSender,
    val trackId: String,
    message: String = "User permission required to modify audio file tags",
) : SecurityException(message)

/**
 * Result of importing an M3U/M3U8 playlist file.
 */
data class M3uImportResult(
    val playlist: Playlist?,
    val playlistName: String,
    val totalInFile: Int,
    val matchedCount: Int,
)

/**
 * Parsed lead and featured artists for a single track.
 */
data class ParsedArtists(
    val primary: String,
    val features: List<String>,
    val all: List<String>,
)

/**
 * Matched lyric snippet and its relevance score.
 */
data class LyricSnippetResult(
    val snippet: String,
    val score: Int,
)

/**
 * Weighted search match result combining metadata and lyrics matching.
 */
data class TrackMatchResult(
    val track: Track,
    val matched: Boolean,
    val score: Int,
    val lyricsSnippet: String?,
    val isLyricsOnlyMatch: Boolean,
)
