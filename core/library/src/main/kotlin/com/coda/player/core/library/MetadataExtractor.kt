package com.coda.player.core.library

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.coda.player.core.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import org.jaudiotagger.audio.AudioFile
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import org.jaudiotagger.tag.id3.AbstractID3v2Frame
import org.jaudiotagger.tag.id3.framebody.FrameBodyTXXX
import org.jaudiotagger.tag.mp4.field.Mp4TagReverseDnsField
import org.jaudiotagger.tag.vorbiscomment.VorbisCommentTagField
import java.io.File
import java.net.URLDecoder
import java.util.logging.Level
import java.util.logging.Logger
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Extracts audio metadata, ReplayGain, lyrics (adjacent `.lrc` / `.ext.lrc` or embedded),
 * track/folder artwork with album-match guard, and filename fallbacks via `jaudiotagger`.
 */
@Singleton
class MetadataExtractor @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    init {
        Logger.getLogger("org.jaudiotagger").level = Level.OFF
    }

    internal val coversDir: File
        get() = File(context.filesDir, "covers").apply { mkdirs() }

    /**
     * Extracts metadata from a local filesystem audio [file].
     */
    fun extractFromFile(
        file: File,
        mtimeMsOverride: Long? = null,
        sizeBytesOverride: Long? = null,
    ): Track? {
        if (!file.exists() || !file.isFile) return null
        val filePath = file.absolutePath
        val sizeBytes = sizeBytesOverride ?: file.length()
        val mtimeMs = mtimeMsOverride ?: file.lastModified()
        val ext = file.extension.lowercase().ifBlank { null }
        val parentFolderName = file.parentFile?.name
        val stem = file.nameWithoutExtension

        val adjacentLrc = findAdjacentLrcInDirectory(file.parentFile, file.name, stem)
            ?.let { sanitizeTagValue(it, preserveNewlines = true) }

        return extractCore(
            filePath = filePath,
            streamUrl = Uri.fromFile(file).toString(),
            fileNameWithoutExt = stem,
            fileFormat = ext,
            sizeBytes = sizeBytes,
            mtimeMs = mtimeMs,
            dateAddedSec = (mtimeMs / 1000L).takeIf { it > 0L },
            adjacentLrc = adjacentLrc,
            audioFileProvider = { AudioFileIO.read(file) },
            trackSpecificArtProvider = { findTrackSpecificArtInDirectory(file.parentFile, stem) },
            folderArtProvider = { album ->
                findFolderArtInDirectory(file.parentFile, parentFolderName, album)
            },
        )
    }

    /**
     * Extracts metadata from a `content://` or `file://` [uri], optionally using [parentDocument]
     * from a SAF tree walk for sibling `.lrc` and folder artwork lookup.
     */
    fun extractFromUri(
        uri: Uri,
        parentDocument: DocumentFile? = null,
        displayNameHint: String? = null,
        sizeBytesHint: Long? = null,
        mtimeMsHint: Long? = null,
    ): Track? {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            val path = uri.path ?: return null
            return extractFromFile(File(path), mtimeMsHint, sizeBytesHint)
        }

        val resolvedName = displayNameHint ?: queryDisplayName(uri) ?: uri.lastPathSegment ?: "Unknown Track"
        val sizeBytes = sizeBytesHint ?: querySizeBytes(uri) ?: 0L
        val mtimeMs = mtimeMsHint ?: 0L

        val dotIdx = resolvedName.lastIndexOf('.')
        val stem = if (dotIdx > 0) resolvedName.substring(0, dotIdx) else resolvedName
        val ext = if (dotIdx > 0 && dotIdx < resolvedName.length - 1) {
            resolvedName.substring(dotIdx + 1).lowercase()
        } else {
            guessExtensionFromMime(context.contentResolver.getType(uri))
        }

        val adjacentLrc = parentDocument?.let { findAdjacentLrcInDocumentTree(it, resolvedName, stem) }
            ?.let { sanitizeTagValue(it, preserveNewlines = true) }
        val parentFolderName = parentDocument?.name ?: AlbumUtils.extractParentFolderName(uri.toString())

        var tempFile: File? = null
        return try {
            tempFile = copyUriToTempFile(uri, ext)
            val audioProvider: () -> AudioFile? = {
                tempFile?.let { AudioFileIO.read(it) }
            }
            extractCore(
                filePath = uri.toString(),
                streamUrl = uri.toString(),
                fileNameWithoutExt = stem,
                fileFormat = ext,
                sizeBytes = sizeBytes,
                mtimeMs = mtimeMs,
                dateAddedSec = (mtimeMs / 1000L).takeIf { it > 0L } ?: (System.currentTimeMillis() / 1000L),
                adjacentLrc = adjacentLrc,
                audioFileProvider = audioProvider,
                trackSpecificArtProvider = {
                    parentDocument?.let { findTrackSpecificArtInDocumentTree(it, stem) }
                },
                folderArtProvider = { album ->
                    parentDocument?.let { findFolderArtInDocumentTree(it, parentFolderName, album) }
                },
            )
        } finally {
            tempFile?.delete()
        }
    }

    private fun extractCore(
        filePath: String,
        streamUrl: String,
        fileNameWithoutExt: String,
        fileFormat: String?,
        sizeBytes: Long,
        mtimeMs: Long,
        dateAddedSec: Long?,
        adjacentLrc: String?,
        audioFileProvider: () -> AudioFile?,
        trackSpecificArtProvider: () -> String?,
        folderArtProvider: (String) -> String?,
    ): Track {
        val trackId = deterministicId(filePath)
        val (defaultArtist, defaultTitle) = parseFilenameFallback(fileNameWithoutExt)

        val audioFile = runCatching { audioFileProvider() }.getOrNull()
        if (audioFile == null) {
            val cachedFallbackArt = findCachedCoverPath(trackId, coverSearchTerm(defaultArtist, defaultTitle))
            return Track(
                id = trackId,
                filePath = filePath,
                title = defaultTitle,
                artist = defaultArtist,
                album = "Offline Music",
                fileFormat = fileFormat,
                dateAdded = dateAddedSec,
                durationSec = 0.0,
                durationStr = "0:00",
                sizeBytes = sizeBytes,
                coverArt = cachedFallbackArt,
                streamUrl = streamUrl,
                lyrics = adjacentLrc,
                mtimeMs = mtimeMs,
            )
        }

        val header = audioFile.audioHeader
        val durationSec = header?.trackLength?.toDouble()?.coerceAtLeast(0.0) ?: 0.0
        val durationStr = formatDuration(durationSec)
        val bitrate = header?.bitRateAsNumber?.toInt()?.takeIf { it > 0 }

        val tag = audioFile.tag
        val rawTitle = tag?.firstNonBlank(FieldKey.TITLE)
        val rawArtist = tag?.firstNonBlank(FieldKey.ARTIST)
        val rawAlbum = tag?.firstNonBlank(FieldKey.ALBUM)
        val albumArtist = tag?.firstNonBlank(FieldKey.ALBUM_ARTIST)
        val year = parseYear(tag?.firstNonBlank(FieldKey.YEAR))
        val trackNumber = parseSlashNumber(tag?.firstNonBlank(FieldKey.TRACK))
        val discNumber = parseSlashNumber(tag?.firstNonBlank(FieldKey.DISC_NO))
        val genre = tag?.firstNonBlank(FieldKey.GENRE)
        val replayGainDb = extractReplayGainDb(tag)
        val embeddedLyrics = tag?.firstNonBlank(FieldKey.LYRICS, preserveNewlines = true)
        val lyrics = adjacentLrc?.takeIf { it.isNotBlank() } ?: embeddedLyrics

        val title = rawTitle ?: defaultTitle
        val artist = rawArtist ?: defaultArtist
        val album = rawAlbum ?: "Offline Music"

        val termHash = deterministicId(coverSearchTerm(artist, title))

        var coverArt: String? = null

        // 1. Embedded artwork -> persist into filesDir/covers/{trackId}.(jpg|png)
        val embeddedArtBytes = runCatching { tag?.firstArtwork?.binaryData }.getOrNull()
        if (embeddedArtBytes != null && embeddedArtBytes.isNotEmpty()) {
            coverArt = writeCoverBytesToCache(trackId, embeddedArtBytes)
        }

        // 2. Track-specific adjacent image (e.g. Song.jpg / Song.png / Song.jpeg)
        if (coverArt == null) {
            coverArt = trackSpecificArtProvider()
        }

        // 3. Folder-level artwork with album-match guard (only if folder name contains album name)
        if (coverArt == null && rawAlbum != null) {
            coverArt = folderArtProvider(rawAlbum)
        }

        // 4. Previously enriched/cached cover in filesDir/covers/
        if (coverArt == null) {
            coverArt = findCachedCoverPath(trackId, termHash)
        }

        return Track(
            id = trackId,
            filePath = filePath,
            title = title,
            artist = artist,
            album = album,
            albumArtist = albumArtist,
            fileFormat = fileFormat,
            dateAdded = dateAddedSec,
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
            mtimeMs = mtimeMs,
        )
    }

    internal fun writeCoverBytesToCache(id: String, bytes: ByteArray): String? {
        val isPng = bytes.size >= 4 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte()
        val ext = if (isPng) "png" else "jpg"
        val target = File(coversDir, "$id.$ext")
        return runCatching {
            if (!target.exists() || target.length() == 0L) {
                target.writeBytes(bytes)
            }
            target.absolutePath
        }.getOrNull()
    }

    internal fun findCachedCoverPath(trackId: String, termHash: String): String? {
        val dir = coversDir
        val candidates = listOf(
            File(dir, "$trackId.jpg"),
            File(dir, "$trackId.png"),
            File(dir, "$termHash.jpg"),
            File(dir, "$termHash.png"),
        )
        return candidates.firstOrNull { it.isFile && it.length() > 0L }?.absolutePath
    }

    private fun findAdjacentLrcInDirectory(parent: File?, fileName: String, stem: String): String? {
        if (parent == null || !parent.isDirectory) return null
        val primary = File(parent, "$stem.lrc")
        if (primary.isFile) {
            return runCatching { primary.readText(Charsets.UTF_8) }.getOrNull()
        }
        val secondary = File(parent, "$fileName.lrc")
        if (secondary.isFile) {
            return runCatching { secondary.readText(Charsets.UTF_8) }.getOrNull()
        }
        return null
    }

    private fun findAdjacentLrcInDocumentTree(
        parent: DocumentFile,
        fileName: String,
        stem: String,
    ): String? {
        val lrcFile = parent.findFile("$stem.lrc") ?: parent.findFile("$fileName.lrc") ?: return null
        if (!lrcFile.isFile) return null
        return runCatching {
            context.contentResolver.openInputStream(lrcFile.uri)?.use { stream ->
                stream.bufferedReader(Charsets.UTF_8).readText()
            }
        }.getOrNull()
    }

    private fun findTrackSpecificArtInDirectory(parent: File?, stem: String): String? {
        if (parent == null || !parent.isDirectory) return null
        for (ext in listOf("jpg", "png", "jpeg")) {
            val cand = File(parent, "$stem.$ext")
            if (cand.isFile && cand.length() > 0L) {
                return cand.absolutePath
            }
        }
        return null
    }

    private fun findTrackSpecificArtInDocumentTree(parent: DocumentFile, stem: String): String? {
        for (ext in listOf("jpg", "png", "jpeg")) {
            val cand = parent.findFile("$stem.$ext")
            if (cand != null && cand.isFile) {
                return cand.uri.toString()
            }
        }
        return null
    }

    private fun findFolderArtInDirectory(
        parent: File?,
        parentFolderName: String?,
        albumName: String,
    ): String? {
        if (parent == null || !parent.isDirectory) return null
        if (!matchesAlbumFolderGuard(parentFolderName, albumName)) return null
        for (name in FOLDER_ART_CANDIDATES) {
            val cand = File(parent, name)
            if (cand.isFile && cand.length() > 0L) {
                return cand.absolutePath
            }
        }
        return null
    }

    private fun findFolderArtInDocumentTree(
        parent: DocumentFile,
        parentFolderName: String?,
        albumName: String,
    ): String? {
        if (!matchesAlbumFolderGuard(parentFolderName, albumName)) return null
        for (name in FOLDER_ART_CANDIDATES) {
            val cand = parent.findFile(name)
            if (cand != null && cand.isFile) {
                return cand.uri.toString()
            }
        }
        return null
    }

    private fun copyUriToTempFile(uri: Uri, ext: String?): File? {
        val safeExt = ext?.takeIf { it.isNotBlank() } ?: "tmp"
        val temp = File.createTempFile("coda_meta_", ".$safeExt", context.cacheDir)
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: return null.also { temp.delete() }
            temp
        }.getOrElse {
            temp.delete()
            null
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull() ?: runCatching {
            URLDecoder.decode(uri.lastPathSegment.orEmpty(), Charsets.UTF_8.name())
                .substringAfterLast('/')
                .substringAfterLast(':')
                .takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun querySizeBytes(uri: Uri): Long? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getLong(0) else null
                }
        }.getOrNull()
    }

    private fun guessExtensionFromMime(mimeType: String?): String? {
        return when (mimeType?.lowercase()) {
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/mp4", "audio/m4a", "audio/x-m4a" -> "m4a"
            "audio/flac", "audio/x-flac" -> "flac"
            "audio/wav", "audio/x-wav" -> "wav"
            "audio/ogg", "application/ogg" -> "ogg"
            "audio/opus" -> "opus"
            "audio/aac" -> "aac"
            "audio/webm" -> "webm"
            "audio/aiff", "audio/x-aiff" -> "aiff"
            else -> null
        }
    }

    companion object {
        private val FOLDER_ART_CANDIDATES = listOf(
            "cover.jpg",
            "cover.png",
            "album.jpg",
            "album.png",
            "folder.jpg",
            "folder.png",
        )

        private val LEADING_TRACK_INDEX_REGEX = Regex(
            "^\\d{1,3}(?:\\s*[-._]\\s*|\\s+(?=.*\\s-\\s))",
        )
        private val YEAR_REGEX = Regex("\\b(19\\d{2}|20\\d{2}|2100)\\b")
        private val REPLAY_GAIN_VALUE_REGEX = Regex("([+-]?\\d+(?:\\.\\d+)?)")

        /**
         * Folder-art album-match guard matching `metadata.rs`:
         * only accepts `cover.jpg` / `folder.jpg` / `album.jpg` if parent folder name
         * equals or contains the album name (case-insensitive).
         */
        fun matchesAlbumFolderGuard(parentFolderName: String?, albumName: String?): Boolean {
            val albClean = albumName?.trim()?.lowercase().orEmpty()
            val folderClean = parentFolderName?.trim()?.lowercase().orEmpty()
            if (albClean.isEmpty() || folderClean.isEmpty()) return false
            return folderClean == albClean || folderClean.contains(albClean)
        }

        /**
         * Filename fallback heuristic matching `metadata.rs`:
         * strips leading track index prefix (e.g. `"04 - Artist Name - Song Title"`),
         * splits `"Artist - Title"` when present, or defaults artist to `"Unknown Artist"`.
         */
        fun parseFilenameFallback(fileNameWithoutExt: String): Pair<String, String> {
            val strippedNumber = fileNameWithoutExt
                .trim()
                .replace(LEADING_TRACK_INDEX_REGEX, "")
            val cleanFallback = strippedNumber.trimStart { it == ' ' || it == '-' }.trim()
                .ifEmpty { fileNameWithoutExt.trim().ifEmpty { "Unknown Track" } }

            return if (cleanFallback.contains(" - ")) {
                val parts = cleanFallback.split(" - ", limit = 2)
                val artistCandidate = parts[0].trim()
                val titleCandidate = parts[1].trim()
                if (artistCandidate.isEmpty()) {
                    "Unknown Artist" to titleCandidate
                } else {
                    artistCandidate to titleCandidate
                }
            } else {
                "Unknown Artist" to cleanFallback
            }
        }

        internal fun parseSlashNumber(raw: String?): Int? {
            if (raw.isNullOrBlank()) return null
            val first = raw.split('/').firstOrNull()?.trim() ?: return null
            return first.toIntOrNull()?.takeIf { it > 0 }
        }

        internal fun parseYear(raw: String?): Int? {
            if (raw.isNullOrBlank()) return null
            val trimmed = raw.trim()
            val exact = trimmed.toIntOrNull()
            if (exact != null && exact in 1000..9999) return exact
            return YEAR_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.toIntOrNull()
        }

        internal fun extractReplayGainDb(tag: Tag?): Double? {
            if (tag == null) return null
            val iterator = runCatching { tag.fields }.getOrNull() ?: return null
            while (iterator.hasNext()) {
                val field = iterator.next() ?: continue
                val idUpper = field.id?.uppercase().orEmpty()
                val isReplayGainField = when (field) {
                    is AbstractID3v2Frame -> {
                        val body = field.body
                        body is FrameBodyTXXX &&
                            body.description.equals("REPLAYGAIN_TRACK_GAIN", ignoreCase = true)
                    }
                    is VorbisCommentTagField -> {
                        idUpper == "REPLAYGAIN_TRACK_GAIN"
                    }
                    is Mp4TagReverseDnsField -> {
                        field.descriptor?.equals("replaygain_track_gain", ignoreCase = true) == true
                    }
                    else -> idUpper.contains("REPLAYGAIN_TRACK_GAIN")
                }
                if (isReplayGainField) {
                    val rawText = when (field) {
                        is AbstractID3v2Frame -> (field.body as? FrameBodyTXXX)?.text
                        is VorbisCommentTagField -> field.content
                        is Mp4TagReverseDnsField -> field.content
                        else -> field.toString()
                    }
                    val cleaned = sanitizeTagValue(rawText)
                        ?.replace("dB", "", ignoreCase = true)
                        ?.trim { it <= ' ' }
                    val parsed = cleaned?.toDoubleOrNull()
                        ?: cleaned?.let { REPLAY_GAIN_VALUE_REGEX.find(it)?.groupValues?.getOrNull(1)?.toDoubleOrNull() }
                    if (parsed != null && parsed.isFinite()) {
                        return parsed
                    }
                }
            }
            return null
        }

        internal fun sanitizeTagValue(raw: String?, preserveNewlines: Boolean = false): String? {
            if (raw == null) return null
            val cleaned = buildString(raw.length) {
                for (ch in raw) {
                    val keep = when {
                        ch == '\u0000' -> false
                        preserveNewlines && (ch == '\n' || ch == '\r' || ch == '\t') -> true
                        ch < ' ' || ch == '\u007F' -> false
                        else -> true
                    }
                    if (keep) append(ch)
                }
            }.trim { it <= ' ' }
            return cleaned.takeIf { it.isNotEmpty() }
        }

        private fun Tag.firstNonBlank(key: FieldKey, preserveNewlines: Boolean = false): String? {
            return sanitizeTagValue(
                runCatching { getFirst(key) }.getOrNull(),
                preserveNewlines = preserveNewlines,
            )
        }
    }
}
