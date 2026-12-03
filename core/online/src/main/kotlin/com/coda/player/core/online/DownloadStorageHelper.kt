package com.coda.player.core.online

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import androidx.documentfile.provider.DocumentFile
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Abstraction for reading/writing downloaded audio files across SAF `DocumentFile`
 * tree URIs and standard filesystem Music directories.
 */
interface DownloadStorage {
    fun findExistingTrack(
        downloadDirUri: String?,
        safeBaseName: String,
        preferredExtension: String,
    ): ExistingDownloadFile?

    fun writeTaggedAudio(
        downloadDirUri: String?,
        fileName: String,
        mimeType: String,
        tempFile: File,
    ): String

    fun createTempFile(prefix: String, extension: String): File
}

data class ExistingDownloadFile(
    val uriOrPath: String,
    val sizeBytes: Long,
)

@Singleton
class AndroidDownloadStorage @Inject constructor(
    @ApplicationContext private val context: Context,
) : DownloadStorage {

    override fun createTempFile(prefix: String, extension: String): File {
        val dir = File(context.cacheDir, "coda_downloads").apply { mkdirs() }
        val cleanExt = extension.trimStart('.').ifBlank { "m4a" }
        return File.createTempFile("${prefix}_", ".$cleanExt", dir)
    }

    override fun findExistingTrack(
        downloadDirUri: String?,
        safeBaseName: String,
        preferredExtension: String,
    ): ExistingDownloadFile? {
        val candidateNames = buildCandidateFileNames(safeBaseName, preferredExtension)
        val trimmedDir = downloadDirUri?.trim().orEmpty()

        if (trimmedDir.startsWith("content://", ignoreCase = true)) {
            val tree = DocumentFile.fromTreeUri(context, Uri.parse(trimmedDir)) ?: return null
            if (!tree.exists() || !tree.isDirectory) return null
            for (name in candidateNames) {
                val found = tree.findFile(name)
                if (found != null && found.isFile) {
                    val len = found.length()
                    if (len > SKIP_EXISTING_THRESHOLD_BYTES) {
                        return ExistingDownloadFile(
                            uriOrPath = found.uri.toString(),
                            sizeBytes = len,
                        )
                    }
                }
            }
            return null
        }

        val targetDir = resolveFileDirectory(trimmedDir)
        if (!targetDir.exists() || !targetDir.isDirectory) return null
        for (name in candidateNames) {
            val file = File(targetDir, name)
            if (file.isFile && file.length() > SKIP_EXISTING_THRESHOLD_BYTES) {
                return ExistingDownloadFile(
                    uriOrPath = file.absolutePath,
                    sizeBytes = file.length(),
                )
            }
        }
        return null
    }

    override fun writeTaggedAudio(
        downloadDirUri: String?,
        fileName: String,
        mimeType: String,
        tempFile: File,
    ): String {
        val cleanMime = sanitizeMimeType(mimeType)
        val trimmedDir = downloadDirUri?.trim().orEmpty()
        if (trimmedDir.startsWith("content://", ignoreCase = true)) {
            val tree = DocumentFile.fromTreeUri(context, Uri.parse(trimmedDir))
                ?: throw IOException("Unable to open SAF download folder: $trimmedDir")
            val existing = tree.findFile(fileName)
            val targetDoc = existing ?: tree.createFile(cleanMime, fileName)
                ?: throw IOException("Unable to create SAF file: $fileName")

            openSafOutputStream(targetDoc.uri).use { out ->
                tempFile.inputStream().use { input ->
                    input.copyTo(out, COPY_BUFFER_BYTES)
                }
            }

            return targetDoc.uri.toString()
        }

        val targetDir = resolveFileDirectory(trimmedDir)
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            throw IOException("Failed to create download directory: ${targetDir.absolutePath}")
        }
        val destFile = File(targetDir, fileName)
        tempFile.inputStream().use { input ->
            destFile.outputStream().use { out ->
                input.copyTo(out, COPY_BUFFER_BYTES)
            }
        }
        runCatching {
            MediaScannerConnection.scanFile(
                context,
                arrayOf(destFile.absolutePath),
                arrayOf(cleanMime),
                null,
            )
        }
        return destFile.absolutePath
    }

    private fun openSafOutputStream(uri: Uri): OutputStream {
        val resolver = context.contentResolver
        var lastError: Throwable? = null
        for (mode in listOf("wt", "w")) {
            val stream = try {
                resolver.openOutputStream(uri, mode)
            } catch (t: Throwable) {
                lastError = t
                null
            }
            if (stream != null) return stream
        }
        for (mode in listOf("wt", "w")) {
            val pfdStream = try {
                resolver.openFileDescriptor(uri, mode)?.let { ParcelFileDescriptor.AutoCloseOutputStream(it) }
            } catch (t: Throwable) {
                lastError = t
                null
            }
            if (pfdStream != null) return pfdStream
        }
        val fallbackStream = try {
            resolver.openOutputStream(uri)
        } catch (t: Throwable) {
            lastError = t
            null
        }
        return fallbackStream ?: throw IOException("Unable to open SAF output stream for: $uri", lastError)
    }

    private fun resolveFileDirectory(dirPath: String): File {
        if (dirPath.isNotBlank()) {
            val cleaned = if (dirPath.startsWith("file://", ignoreCase = true)) {
                Uri.parse(dirPath).path ?: dirPath
            } else {
                dirPath
            }
            return File(cleaned)
        }
        val musicBase = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: context.filesDir
        return File(musicBase, "CODA")
    }

    companion object {
        /**
         * Matches `savify_bridge.py`: skip existing files strictly larger than 500 KB.
         */
        const val SKIP_EXISTING_THRESHOLD_BYTES = 500_000L
        private const val COPY_BUFFER_BYTES = 64 * 1024

        private val KNOWN_AUDIO_EXTENSIONS = listOf("m4a", "mp3", "opus", "ogg", "webm")

        internal fun buildCandidateFileNames(
            safeBaseName: String,
            preferredExtension: String,
        ): List<String> {
            val cleanPref = preferredExtension.trimStart('.').lowercase().ifBlank { "m4a" }
            return (listOf(cleanPref) + KNOWN_AUDIO_EXTENSIONS)
                .distinct()
                .map { ext -> "$safeBaseName.$ext" }
        }

        internal fun sanitizeMimeType(rawMime: String): String {
            val base = rawMime.substringBefore(';').trim().lowercase()
            return base.ifBlank { "audio/mp4" }
        }

        internal fun sanitizeFileName(raw: String): String {
            return raw
                .replace(Regex("""[<>:"/\\|?*\u0000-\u001F]"""), "_")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .trimEnd('.', ' ')
                .ifBlank { "Track_${System.currentTimeMillis()}" }
                .take(140)
        }
    }
}
