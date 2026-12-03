package com.coda.player.core.model

import kotlinx.serialization.Serializable

/**
 * Word-level karaoke timestamp inside an Enhanced LRC lyric line.
 */
@Serializable
data class LyricWord(
    val timeSec: Double,
    val endTimeSec: Double? = null,
    val text: String,
)

/**
 * Single lyric line (synced, enhanced karaoke, or plain fallback).
 */
@Serializable
data class LyricLine(
    val timeSec: Double,
    val text: String,
    val words: List<LyricWord>? = null,
)

/**
 * Resolved lyrics payload with source metadata and raw LRC content.
 */
@Serializable
data class LyricsDocument(
    val isSynced: Boolean = false,
    val lines: List<LyricLine> = emptyList(),
    val rawText: String = "",
    val source: String = "none",
)

/**
 * Track search result returned by online search (iTunes Search API).
 */
@Serializable
data class OnlineTrackResult(
    val id: String,
    val trackName: String,
    val artistName: String,
    val albumName: String,
    val previewUrl: String? = null,
    val artworkUrl: String? = null,
    val durationMs: Long = 0L,
    val trackUrl: String? = null,
    val cachedFullStreamUrl: String? = null,
)

/**
 * Execution state of an in-app download task.
 */
@Serializable
enum class DownloadStatus {
    QUEUED,
    RESOLVING,
    DOWNLOADING,
    TAGGING,
    COMPLETED,
    FAILED,
    CANCELLED,
}

/**
 * Live state for a queued/active track or collection download.
 */
@Serializable
data class DownloadTaskState(
    val id: String,
    val queryOrUrl: String,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val coverUrl: String? = null,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val progressPercent: Int = 0,
    val currentIndex: Int = 0,
    val totalCount: Int = 1,
    val outputFilePath: String? = null,
    val playlistName: String? = null,
    val isCollection: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * State of an in-app GitHub release update check.
 */
@Serializable
enum class UpdateStatus {
    IDLE,
    CHECKING,
    UP_TO_DATE,
    UPDATE_AVAILABLE,
    ERROR,
}

/**
 * Result of checking GitHub Releases for a newer CODA build.
 */
@Serializable
data class UpdateCheckResult(
    val status: UpdateStatus = UpdateStatus.IDLE,
    val currentVersion: String = "",
    val latestVersion: String? = null,
    val releaseNotes: String? = null,
    val downloadUrl: String? = null,
    val publishedAt: String? = null,
    val errorMessage: String? = null,
)
