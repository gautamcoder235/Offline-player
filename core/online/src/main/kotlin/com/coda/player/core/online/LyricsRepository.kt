package com.coda.player.core.online

import android.content.Context
import android.net.Uri
import com.coda.player.core.model.LyricsDocument
import com.coda.player.core.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/**
 * Resolves and persists track lyrics in MusicVault's exact priority order:
 * 1) Adjacent `.lrc` / `.ext.lrc` file (or app-private lyrics cache for SAF URIs)
 * 2) Embedded lyrics (`track.lyrics` or `jaudiotagger` `FieldKey.LYRICS`)
 * 3) LRCLIB (`https://lrclib.net/api/get`), auto-saving synced `.lrc` beside audio when writable.
 */
@Singleton
class LyricsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    internal var lrclibBaseUrl: String = LRCLIB_BASE_URL

    /**
     * Loads lyrics for [track] checking local `.lrc` files, embedded tags, and LRCLIB.
     */
    suspend fun loadLyrics(track: Track): LyricsDocument? = withContext(Dispatchers.IO) {
        // 1. Check adjacent .lrc / .ext.lrc or app-private cached .lrc
        readLocalLrc(track)?.let { rawLrc ->
            return@withContext LrcParser.parse(rawLrc).copy(source = SOURCE_LRC_FILE)
        }

        // 2. Check embedded track.lyrics or probe audio file tag
        val embeddedLyrics = track.lyrics?.takeIf { it.isNotBlank() } ?: readEmbeddedTagLyrics(track)
        if (!embeddedLyrics.isNullOrBlank()) {
            return@withContext LrcParser.parse(embeddedLyrics).copy(source = SOURCE_EMBEDDED_TAG)
        }

        // 3. Query LRCLIB
        val remote = fetchFromLrcLib(track)
        if (remote != null) {
            val synced = remote.syncedLyrics?.takeIf { it.isNotBlank() }
            val plain = remote.plainLyrics?.takeIf { it.isNotBlank() }
            val content = synced ?: plain
            if (!content.isNullOrBlank()) {
                if (synced != null) {
                    runCatching { writeLrcInternal(track, synced) }
                }
                return@withContext LrcParser.parse(content).copy(source = SOURCE_LRCLIB)
            }
        }

        null
    }

    /**
     * Persists edited LRC content to disk (beside the audio file when writable, or
     * into app-private `lyrics/` storage) and returns the parsed [LyricsDocument].
     */
    suspend fun saveLrc(track: Track, rawLrc: String): Result<LyricsDocument> =
        withContext(Dispatchers.IO) {
            runCatching {
                writeLrcInternal(track, rawLrc)
                LrcParser.parse(rawLrc).copy(source = SOURCE_LRC_FILE)
            }
        }

    private fun readLocalLrc(track: Track): String? {
        val localAudioFile = resolveLocalFile(track.filePath)
        if (localAudioFile != null) {
            val baseLrc = siblingLrcFile(localAudioFile)
            if (baseLrc.isFile && baseLrc.canRead()) {
                val text = runCatching { baseLrc.readText(Charsets.UTF_8) }.getOrNull()
                if (!text.isNullOrBlank()) return text
            }
            val altLrc = File("${localAudioFile.absolutePath}.lrc")
            if (altLrc.isFile && altLrc.canRead()) {
                val text = runCatching { altLrc.readText(Charsets.UTF_8) }.getOrNull()
                if (!text.isNullOrBlank()) return text
            }
        }

        val appCachedLrc = appPrivateLrcFile(track)
        if (appCachedLrc.isFile && appCachedLrc.canRead()) {
            val text = runCatching { appCachedLrc.readText(Charsets.UTF_8) }.getOrNull()
            if (!text.isNullOrBlank()) return text
        }

        return null
    }

    private fun readEmbeddedTagLyrics(track: Track): String? {
        val localAudioFile = resolveLocalFile(track.filePath) ?: return null
        if (!localAudioFile.isFile || !localAudioFile.canRead()) return null
        return runCatching {
            val audioFile = AudioFileIO.read(localAudioFile)
            audioFile.tag?.getFirst(FieldKey.LYRICS)?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun writeLrcInternal(track: Track, content: String) {
        val localAudioFile = resolveLocalFile(track.filePath)
        if (localAudioFile != null) {
            val targetLrc = siblingLrcFile(localAudioFile)
            val parentDir = targetLrc.parentFile
            if (parentDir != null && (parentDir.exists() || parentDir.mkdirs()) && parentDir.canWrite()) {
                val wroteBesideAudio = runCatching {
                    targetLrc.writeText(content, Charsets.UTF_8)
                    true
                }.getOrDefault(false)
                if (wroteBesideAudio) return
            }
        }

        val fallbackFile = appPrivateLrcFile(track)
        fallbackFile.parentFile?.mkdirs()
        fallbackFile.writeText(content, Charsets.UTF_8)
    }

    private fun fetchFromLrcLib(track: Track): LrcLibResponse? {
        if (track.title.isBlank()) return null
        val base = lrclibBaseUrl.toHttpUrl()
        val urlBuilder = base.newBuilder()
            .addPathSegments("api/get")
            .addQueryParameter("track_name", track.title)
            .addQueryParameter("artist_name", track.artist)

        if (track.album.isNotBlank() && !track.album.equals("Unknown Album", ignoreCase = true)) {
            urlBuilder.addQueryParameter("album_name", track.album)
        }
        val roundedDuration = track.durationSec.roundToInt()
        if (roundedDuration > 0) {
            urlBuilder.addQueryParameter("duration", roundedDuration.toString())
        }

        val url = urlBuilder.build().toString()
        if (!SsrfGuard.isSafeRemoteUrl(url)) return null

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", CODA_USER_AGENT)
            .get()
            .build()

        return try {
            okHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    if (resp.code == 404) return null
                    throw IOException("LRCLIB returned HTTP ${resp.code}")
                }
                val body = resp.body?.string() ?: return null
                json.decodeFromString<LrcLibResponse>(body)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private fun resolveLocalFile(filePath: String): File? {
        val trimmed = filePath.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("content://", ignoreCase = true)) return null
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }
        val path = if (trimmed.startsWith("file://", ignoreCase = true)) {
            Uri.parse(trimmed).path ?: return null
        } else {
            trimmed
        }
        return File(path)
    }

    private fun siblingLrcFile(audioFile: File): File {
        val parent = audioFile.parentFile
        val baseName = audioFile.nameWithoutExtension.ifBlank { audioFile.name }
        return if (parent != null) {
            File(parent, "$baseName.lrc")
        } else {
            File("$baseName.lrc")
        }
    }

    private fun appPrivateLrcFile(track: Track): File {
        val safeId = (track.id.ifBlank { "${track.artist}_${track.title}" })
            .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
            .take(120)
        return File(File(context.filesDir, "lyrics"), "$safeId.lrc")
    }

    @Serializable
    private data class LrcLibResponse(
        val id: Long? = null,
        val trackName: String? = null,
        val artistName: String? = null,
        val albumName: String? = null,
        val duration: Double? = null,
        val instrumental: Boolean? = null,
        val plainLyrics: String? = null,
        val syncedLyrics: String? = null,
    )

    companion object {
        const val SOURCE_LRC_FILE = "lrc_file"
        const val SOURCE_EMBEDDED_TAG = "embedded_tag"
        const val SOURCE_LRCLIB = "lrclib"
        private const val LRCLIB_BASE_URL = "https://lrclib.net"
        private const val CODA_USER_AGENT = "CODA-Android/0.1.14 (https://github.com/gautamcoder235/Offline-player)"
    }
}
