package com.coda.player.core.database.mapper

import com.coda.player.core.database.entity.PlayHistoryEntity
import com.coda.player.core.database.entity.PlaylistEntity
import com.coda.player.core.database.entity.TrackEntity
import com.coda.player.core.model.PlayEvent
import com.coda.player.core.model.Playlist
import com.coda.player.core.model.SmartPlaylistRule
import com.coda.player.core.model.Track
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val mapperJson = Json { ignoreUnknownKeys = true }

fun TrackEntity.toDomain(): Track = Track(
    id = id,
    filePath = filePath,
    title = title,
    artist = artist,
    album = album,
    albumArtist = albumArtist,
    fileFormat = fileFormat,
    dateAdded = dateAdded,
    lastPlayed = lastPlayed,
    durationSec = durationSec,
    durationStr = durationStr,
    year = year,
    bitrate = bitrate,
    sizeBytes = sizeBytes,
    coverArt = coverArt,
    streamUrl = streamUrl,
    playCount = playCount,
    lyrics = lyrics,
    replayGainDb = replayGainDb,
    trackNumber = trackNumber,
    discNumber = discNumber,
    genre = genre,
    mtimeMs = mtimeMs,
)

fun Track.toEntity(nowSec: Long = System.currentTimeMillis() / 1000L): TrackEntity = TrackEntity(
    id = id,
    filePath = filePath,
    title = title,
    artist = artist,
    album = album,
    albumArtist = albumArtist,
    durationSec = durationSec,
    durationStr = durationStr,
    year = year,
    bitrate = bitrate,
    sizeBytes = sizeBytes,
    coverArt = coverArt,
    streamUrl = streamUrl,
    lyrics = lyrics,
    replayGainDb = replayGainDb,
    trackNumber = trackNumber,
    discNumber = discNumber,
    genre = genre,
    fileFormat = fileFormat,
    dateAdded = dateAdded ?: nowSec,
    playCount = playCount,
    lastPlayed = lastPlayed,
    mtimeMs = mtimeMs,
)

fun PlaylistEntity.toDomain(trackIds: List<String> = emptyList()): Playlist = Playlist(
    id = id,
    name = name,
    description = description,
    trackIds = trackIds,
    createdAt = createdAt,
    updatedAt = updatedAt,
    coverColor = coverColor,
    coverArt = coverArt,
    isSmart = isSmart,
    smartRule = smartRulesJson?.let { raw ->
        runCatching { mapperJson.decodeFromString<SmartPlaylistRule>(raw) }.getOrNull()
    },
    sortOrder = sortOrder,
)

fun Playlist.toEntity(): PlaylistEntity = PlaylistEntity(
    id = id,
    name = name,
    description = description,
    coverArt = coverArt,
    coverColor = coverColor,
    isSmart = isSmart,
    smartRulesJson = smartRule?.let { mapperJson.encodeToString(it) },
    createdAt = createdAt,
    updatedAt = updatedAt,
    sortOrder = sortOrder,
)

fun PlayHistoryEntity.toDomain(): PlayEvent = PlayEvent(
    id = id,
    trackId = trackId,
    timestampMs = timestampMs,
    durationPlayedSec = durationPlayedSec,
    trackDurationSec = 0.0,
    completed = completed,
    wasReplay = wasReplay,
)
