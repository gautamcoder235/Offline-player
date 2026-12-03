package com.coda.player.core.library

import android.app.RecoverableSecurityException
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.coda.player.core.model.TagUpdate
import com.coda.player.core.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.images.ArtworkFactory
import org.jaudiotagger.tag.reference.PictureTypes
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/**
 * Edits embedded audio tags and CoverFront artwork (compressed to max 600px JPEG) via `jaudiotagger`,
 * supporting both local `File` paths and Android `content://` SAF / MediaStore URIs.
 */
@Singleton
class TagEditor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val metadataExtractor: MetadataExtractor,
) {

    /**
     * Persists [update] (and optional [coverBytes]) onto the track's underlying file/URI,
     * invalidates cached covers, and returns the re-extracted [Track].
     */
    fun updateTrackTags(
        track: Track,
        update: TagUpdate,
        coverBytes: ByteArray? = null,
    ): Result<Track> {
        val processedCoverBytes = coverBytes?.let { compressToMaxDimensionJpeg(it, MAX_COVER_PX) }

        return runCatching {
            val uri = Uri.parse(track.filePath)
            if (uri.scheme.equals("content", ignoreCase = true)) {
                writeTagsToContentUri(track, uri, update, processedCoverBytes)
            } else {
                val localFile = if (uri.scheme.equals("file", ignoreCase = true)) {
                    File(uri.path ?: track.filePath)
                } else {
                    File(track.filePath)
                }
                if (!localFile.exists() || !localFile.isFile) {
                    throw IllegalStateException("Audio file does not exist: ${track.filePath}")
                }
                applyTagsToFile(localFile, update, processedCoverBytes)
            }

            invalidateCoverCache(track, update)

            val reExtracted = if (uri.scheme.equals("content", ignoreCase = true)) {
                metadataExtractor.extractFromUri(uri)
            } else {
                val localFile = if (uri.scheme.equals("file", ignoreCase = true)) {
                    File(uri.path ?: track.filePath)
                } else {
                    File(track.filePath)
                }
                metadataExtractor.extractFromFile(localFile)
            } ?: throw IllegalStateException("Failed to re-read metadata after tag update")

            reExtracted.copy(
                id = track.id,
                dateAdded = track.dateAdded ?: reExtracted.dateAdded,
                playCount = track.playCount,
                lastPlayed = track.lastPlayed,
            )
        }
    }

    private fun writeTagsToContentUri(
        track: Track,
        uri: Uri,
        update: TagUpdate,
        coverBytes: ByteArray?,
    ) {
        val ext = track.fileFormat?.takeIf { it.isNotBlank() } ?: "mp3"
        val tempFile = File.createTempFile("coda_tag_edit_", ".$ext", context.cacheDir)
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                tempFile.outputStream().use { output -> input.copyTo(output) }
            } ?: throw IllegalStateException("Unable to read audio stream from URI: $uri")

            applyTagsToFile(tempFile, update, coverBytes)

            try {
                writeTempFileBackToUri(uri, tempFile)
            } catch (sec: SecurityException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && sec is RecoverableSecurityException) {
                    throw TagWritePermissionRequiredException(
                        intentSender = sec.userAction.actionIntent.intentSender,
                        trackId = track.id,
                        message = sec.message ?: "Permission required to write tags",
                    )
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && isMediaStoreUri(uri)) {
                    val pendingIntent = MediaStore.createWriteRequest(context.contentResolver, listOf(uri))
                    throw TagWritePermissionRequiredException(
                        intentSender = pendingIntent.intentSender,
                        trackId = track.id,
                        message = sec.message ?: "MediaStore write approval required",
                    )
                }
                throw sec
            }
        } finally {
            tempFile.delete()
        }
    }

    private fun writeTempFileBackToUri(uri: Uri, tempFile: File) {
        val pfd = runCatching { context.contentResolver.openFileDescriptor(uri, "rwt") }.getOrNull()
            ?: runCatching { context.contentResolver.openFileDescriptor(uri, "rw") }.getOrNull()

        if (pfd != null) {
            pfd.use { descriptor ->
                FileOutputStream(descriptor.fileDescriptor).use { out ->
                    val outChannel = out.channel
                    outChannel.truncate(0L)
                    FileInputStream(tempFile).use { input ->
                        val inChannel = input.channel
                        var transferred = 0L
                        val total = inChannel.size()
                        while (transferred < total) {
                            transferred += inChannel.transferTo(transferred, total - transferred, outChannel)
                        }
                    }
                    outChannel.force(true)
                }
            }
            return
        }

        val stream = context.contentResolver.openOutputStream(uri, "wt")
            ?: context.contentResolver.openOutputStream(uri, "w")
            ?: throw IllegalStateException("Unable to open output stream for URI: $uri")
        stream.use { out ->
            tempFile.inputStream().use { input -> input.copyTo(out) }
        }
    }

    private fun applyTagsToFile(
        file: File,
        update: TagUpdate,
        coverBytes: ByteArray?,
    ) {
        val audioFile = AudioFileIO.read(file)
        val tag = audioFile.tagOrCreateAndSetDefault

        tag.setField(FieldKey.TITLE, update.title.trim())
        tag.setField(FieldKey.ARTIST, update.artist.trim().ifEmpty { "Unknown Artist" })
        tag.setField(FieldKey.ALBUM, update.album.trim().ifEmpty { "Unknown Album" })

        update.albumArtist?.trim()?.let { aa ->
            if (aa.isNotEmpty()) {
                tag.setField(FieldKey.ALBUM_ARTIST, aa)
            } else {
                runCatching { tag.deleteField(FieldKey.ALBUM_ARTIST) }
            }
        }

        update.year?.takeIf { it > 0 }?.let { yr ->
            tag.setField(FieldKey.YEAR, yr.toString())
        }
        update.genre?.trim()?.takeIf { it.isNotEmpty() }?.let { genre ->
            tag.setField(FieldKey.GENRE, genre)
        }
        update.trackNumber?.takeIf { it > 0 }?.let { tn ->
            tag.setField(FieldKey.TRACK, tn.toString())
        }
        update.discNumber?.takeIf { it > 0 }?.let { dn ->
            tag.setField(FieldKey.DISC_NO, dn.toString())
        }

        if (update.removeCoverArt) {
            tag.deleteArtworkField()
        } else if (coverBytes != null && coverBytes.isNotEmpty()) {
            val tempArtFile = File.createTempFile("coda_art_", ".jpg", context.cacheDir)
            try {
                tempArtFile.writeBytes(coverBytes)
                val artwork = ArtworkFactory.createArtworkFromFile(tempArtFile).apply {
                    mimeType = "image/jpeg"
                    pictureType = PictureTypes.DEFAULT_ID
                }
                tag.deleteArtworkField()
                tag.setField(artwork)
            } finally {
                tempArtFile.delete()
            }
        }

        audioFile.commit()
    }

    private fun invalidateCoverCache(track: Track, update: TagUpdate) {
        val dir = metadataExtractor.coversDir
        val oldTermHash = deterministicId(coverSearchTerm(track.artist, track.title))
        val newTermHash = deterministicId(coverSearchTerm(update.artist, update.title))
        val idsToClear = setOf(track.id, oldTermHash, newTermHash)

        for (id in idsToClear) {
            File(dir, "$id.jpg").delete()
            File(dir, "$id.png").delete()
            File(dir, "$id.none").delete()
        }
    }

    internal fun compressToMaxDimensionJpeg(bytes: ByteArray, maxDimensionPx: Int): ByteArray {
        val decoded = runCatching {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull() ?: return bytes

        return try {
            val width = decoded.width
            val height = decoded.height
            if (width <= 0 || height <= 0) {
                return bytes
            }

            val scaled = if (width > maxDimensionPx || height > maxDimensionPx) {
                val scale = maxDimensionPx.toFloat() / maxOf(width, height).toFloat()
                val targetW = (width * scale).roundToInt().coerceAtLeast(1)
                val targetH = (height * scale).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
            } else {
                decoded
            }

            val out = ByteArrayOutputStream()
            val ok = scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            if (scaled !== decoded) {
                scaled.recycle()
            }
            if (ok && out.size() > 0) out.toByteArray() else bytes
        } finally {
            decoded.recycle()
        }
    }

    private fun isMediaStoreUri(uri: Uri): Boolean {
        return uri.authority.equals(MediaStore.AUTHORITY, ignoreCase = true)
    }

    companion object {
        const val MAX_COVER_PX: Int = 600
        private const val JPEG_QUALITY: Int = 88
    }
}
