package com.coda.player.core.library

import kotlin.math.roundToLong

/**
 * Supported local audio file extensions matching MusicVault desktop `scan_library`.
 */
val SUPPORTED_AUDIO_EXTENSIONS: Set<String> = setOf(
    "mp3",
    "m4a",
    "flac",
    "wav",
    "ogg",
    "opus",
    "aac",
    "webm",
    "alac",
    "aiff",
    "aif",
)

private const val FNV_OFFSET_BASIS: Long = -3750763034362895579L // 0xcbf29ce484222325uL
private const val FNV_PRIME: Long = 1099511628211L // 0x100000001b3uL

/**
 * 64-bit FNV-1a deterministic hash matching MusicVault's `deterministic_id`.
 */
fun deterministicId(input: String): String {
    var hash = FNV_OFFSET_BASIS
    for (byte in input.toByteArray(Charsets.UTF_8)) {
        hash = hash xor (byte.toLong() and 0xFFL)
        hash *= FNV_PRIME
    }
    return java.lang.Long.toUnsignedString(hash, 16).padStart(16, '0')
}

/**
 * Formats seconds into `m:ss` matching MusicVault's `format_duration`.
 */
fun formatDuration(seconds: Double): String {
    if (!seconds.isFinite() || seconds <= 0.0) return "0:00"
    val totalSecs = seconds.roundToLong().coerceAtLeast(0L)
    val mins = totalSecs / 60L
    val secs = totalSecs % 60L
    return "$mins:${secs.toString().padStart(2, '0')}"
}

/**
 * Computes the deterministic artwork cache term for a track's artist + title.
 */
fun coverSearchTerm(artist: String, title: String): String {
    val cleanArtist = if (artist.contains("unknown", ignoreCase = true)) "" else artist.trim()
    val cleanTitle = title.trim()
    return if (cleanArtist.isEmpty()) cleanTitle else "$cleanArtist $cleanTitle"
}
