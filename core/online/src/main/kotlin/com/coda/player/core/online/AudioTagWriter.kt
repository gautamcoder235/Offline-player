package com.coda.player.core.online

import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.images.ArtworkFactory
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Writes audio metadata tags (title, artist, album, albumArtist) and embedded
 * front cover artwork using `jaudiotagger`.
 */
@Singleton
open class AudioTagWriter @Inject constructor() {

    open fun writeTags(
        audioFile: File,
        title: String,
        artist: String,
        album: String,
        albumArtist: String? = null,
        coverBytes: ByteArray? = null,
    ): Result<Unit> = runCatching {
        val parsed = AudioFileIO.read(audioFile)
        val tag = parsed.tagOrCreateAndSetDefault

        if (title.isNotBlank()) {
            tag.setField(FieldKey.TITLE, title.trim())
        }
        if (artist.isNotBlank()) {
            tag.setField(FieldKey.ARTIST, artist.trim())
        }
        if (album.isNotBlank()) {
            tag.setField(FieldKey.ALBUM, album.trim())
        }
        if (!albumArtist.isNullOrBlank()) {
            runCatching { tag.setField(FieldKey.ALBUM_ARTIST, albumArtist.trim()) }
        }

        if (coverBytes != null && coverBytes.isNotEmpty()) {
            val artwork = ArtworkFactory.getNew().apply {
                binaryData = coverBytes
                mimeType = detectImageMimeType(coverBytes)
                pictureType = PICTURE_TYPE_COVER_FRONT
                description = ""
            }
            runCatching { tag.deleteArtworkField() }
            tag.setField(artwork)
        }

        parsed.commit()
    }

    companion object {
        private const val PICTURE_TYPE_COVER_FRONT = 3

        internal fun detectImageMimeType(bytes: ByteArray): String {
            if (bytes.size >= 8 &&
                bytes[0] == 0x89.toByte() &&
                bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() &&
                bytes[3] == 0x47.toByte()
            ) {
                return "image/png"
            }
            if (bytes.size >= 12 &&
                bytes[0] == 0x52.toByte() &&
                bytes[1] == 0x49.toByte() &&
                bytes[2] == 0x46.toByte() &&
                bytes[3] == 0x46.toByte() &&
                bytes[8] == 0x57.toByte() &&
                bytes[9] == 0x45.toByte() &&
                bytes[10] == 0x42.toByte() &&
                bytes[11] == 0x50.toByte()
            ) {
                return "image/webp"
            }
            return "image/jpeg"
        }
    }
}
