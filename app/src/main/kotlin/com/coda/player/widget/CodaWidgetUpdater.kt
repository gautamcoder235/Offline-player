package com.coda.player.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.annotation.OptIn
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.media3.common.util.UnstableApi
import com.coda.player.core.audio.PlaybackController
import com.coda.player.core.database.SettingsRepository
import com.coda.player.core.model.PlaybackUiState
import com.coda.player.core.model.QueueUiState
import com.coda.player.core.online.SsrfGuard
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Observes [PlaybackController.playbackState] and [SettingsRepository.themeConfig] to keep
 * all [CodaGlanceWidget] Home Screen instances synchronized in real time.
 */
@OptIn(UnstableApi::class)
@Singleton
class CodaWidgetUpdater @Inject constructor(
    @ApplicationContext private val context: Context,
    private val playbackController: PlaybackController,
    private val settingsRepository: SettingsRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false

    private data class WidgetSnapshot(
        val trackId: String,
        val title: String,
        val artist: String,
        val coverArt: String?,
        val isPlaying: Boolean,
        val isLiked: Boolean,
        val upNextLabel: String,
        val accentHex: Long,
    )

    fun start() {
        if (started) return
        started = true
        scope.launch {
            combine(
                playbackController.playbackState,
                playbackController.queueState,
                playbackController.isCurrentTrackLiked,
                settingsRepository.themeConfig,
            ) { playback: PlaybackUiState, queue: QueueUiState, isLiked: Boolean, theme ->
                buildSnapshot(playback, queue, isLiked, theme.accentPreset.primaryHex)
            }
                .distinctUntilChanged()
                .collectLatest { snapshot ->
                    pushSnapshotToWidgets(snapshot)
                }
        }
    }

    suspend fun syncNow() {
        val playback = playbackController.playbackState.value
        val queue = playbackController.queueState.value
        val isLiked = playbackController.isCurrentTrackLiked.value
        val accentHex = runCatching {
            settingsRepository.themeConfig.first().accentPreset.primaryHex
        }.getOrDefault(CodaGlanceWidget.DEFAULT_ACCENT_HEX)
        val snapshot = buildSnapshot(playback, queue, isLiked, accentHex)
        pushSnapshotToWidgets(snapshot)
    }

    private fun buildSnapshot(
        playback: PlaybackUiState,
        queue: QueueUiState,
        isLiked: Boolean,
        accentHex: Long,
    ): WidgetSnapshot {
        val track = playback.currentTrack
        val upNextTrack = when {
            queue.userQueue.isNotEmpty() -> queue.userQueue.first()
            queue.currentContextIndex in 0 until queue.contextQueue.lastIndex ->
                queue.contextQueue[queue.currentContextIndex + 1]
            else -> null
        }
        val upNextLabel = upNextTrack?.let { "Up next: ${it.title}" }.orEmpty()
        return WidgetSnapshot(
            trackId = track?.id.orEmpty(),
            title = track?.title.orEmpty(),
            artist = track?.artist.orEmpty(),
            coverArt = track?.coverArt,
            isPlaying = playback.isPlaying,
            isLiked = isLiked,
            upNextLabel = upNextLabel,
            accentHex = accentHex,
        )
    }

    private suspend fun pushSnapshotToWidgets(snapshot: WidgetSnapshot) {
        val cachedCoverPath = resolveCachedArtworkPath(context, snapshot.coverArt)
        runCatching {
            val manager = GlanceAppWidgetManager(context)
            val glanceIds = manager.getGlanceIds(CodaGlanceWidget::class.java)
            if (glanceIds.isEmpty()) return
            for (glanceId in glanceIds) {
                updateAppWidgetState(context, glanceId) { prefs ->
                    prefs[CodaGlanceWidget.KEY_TRACK_ID] = snapshot.trackId
                    prefs[CodaGlanceWidget.KEY_TRACK_TITLE] = snapshot.title
                    prefs[CodaGlanceWidget.KEY_TRACK_ARTIST] = snapshot.artist
                    if (cachedCoverPath != null) {
                        prefs[CodaGlanceWidget.KEY_COVER_ART] = cachedCoverPath
                    } else {
                        prefs.remove(CodaGlanceWidget.KEY_COVER_ART)
                    }
                    prefs[CodaGlanceWidget.KEY_IS_PLAYING] = snapshot.isPlaying
                    prefs[CodaGlanceWidget.KEY_IS_LIKED] = snapshot.isLiked
                    prefs[CodaGlanceWidget.KEY_UP_NEXT_LABEL] = snapshot.upNextLabel
                    prefs[CodaGlanceWidget.KEY_ACCENT_HEX] = snapshot.accentHex
                }
            }
            CodaGlanceWidget().updateAll(context)
        }
    }

    companion object {
        const val MAX_WIDGET_ART_PX = 256
        private const val MAX_SOURCE_BYTES = 5 * 1024 * 1024
        private const val MAX_CACHE_FILES = 12
        private const val ART_CACHE_DIR = "widget_art"

        /**
         * Resolves `file://`, `content://`, `https://`, or local path artwork into a downscaled
         * (<= [maxDimPx]px) cached JPEG in `cacheDir/widget_art` to keep widget IPC small.
         */
        internal fun resolveCachedArtworkPath(
            context: Context,
            source: String?,
            maxDimPx: Int = MAX_WIDGET_ART_PX,
        ): String? {
            val trimmed = source?.trim().orEmpty()
            if (trimmed.isEmpty()) return null

            val cacheDir = File(context.cacheDir, ART_CACHE_DIR).apply { mkdirs() }
            val key = sha256Hex("${trimmed}_$maxDimPx")
            val outFile = File(cacheDir, "$key.jpg")

            val localSourceFile = if (
                trimmed.startsWith("file://", ignoreCase = true) ||
                (!trimmed.contains("://") && trimmed.startsWith("/")) ||
                (!trimmed.contains("://") && File(trimmed).exists())
            ) {
                File(trimmed.removePrefix("file://"))
            } else {
                null
            }

            if (outFile.exists() && outFile.length() > 0L) {
                val upToDate = localSourceFile == null ||
                    (localSourceFile.exists() && outFile.lastModified() >= localSourceFile.lastModified())
                if (upToDate) {
                    return outFile.absolutePath
                }
            }

            val bytes = readSourceBytes(context, trimmed, localSourceFile) ?: return null
            val decoded = decodeDownscaledBitmap(bytes, maxDimPx) ?: return null
            return try {
                val tmpFile = File(cacheDir, "$key.tmp")
                FileOutputStream(tmpFile).use { fos ->
                    decoded.compress(Bitmap.CompressFormat.JPEG, 88, fos)
                }
                if (outFile.exists()) outFile.delete()
                if (!tmpFile.renameTo(outFile)) {
                    tmpFile.copyTo(outFile, overwrite = true)
                    tmpFile.delete()
                }
                pruneOldCacheFiles(cacheDir, keepFile = outFile)
                outFile.absolutePath
            } catch (_: Throwable) {
                null
            } finally {
                decoded.recycle()
            }
        }

        private fun readSourceBytes(
            context: Context,
            source: String,
            localSourceFile: File?,
        ): ByteArray? = runCatching {
            when {
                source.startsWith("https://", ignoreCase = true) ||
                    source.startsWith("http://", ignoreCase = true) -> {
                    if (!SsrfGuard.isSafeRemoteUrl(source)) return null
                    val conn = (URL(source).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 6_000
                        readTimeout = 8_000
                        instanceFollowRedirects = false
                    }
                    try {
                        if (conn.responseCode !in 200..299) return null
                        conn.inputStream.use { readBoundedBytes(it) }
                    } finally {
                        conn.disconnect()
                    }
                }
                source.startsWith("content://", ignoreCase = true) -> {
                    context.contentResolver.openInputStream(Uri.parse(source))
                        ?.use { readBoundedBytes(it) }
                }
                localSourceFile != null && localSourceFile.exists() && localSourceFile.isFile -> {
                    localSourceFile.inputStream().use { readBoundedBytes(it) }
                }
                else -> null
            }
        }.getOrNull()

        private fun readBoundedBytes(input: InputStream): ByteArray? {
            val buffer = ByteArray(8192)
            val out = ByteArrayOutputStream()
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (total > MAX_SOURCE_BYTES) return null
                out.write(buffer, 0, read)
            }
            return out.toByteArray().takeIf { it.isNotEmpty() }
        }

        private fun decodeDownscaledBitmap(bytes: ByteArray, maxDimPx: Int): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 0 || srcH <= 0) return null

            var sampleSize = 1
            while (max(srcW / sampleSize, srcH / sampleSize) > maxDimPx * 2) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val sampled = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null
            val maxCur = max(sampled.width, sampled.height)
            if (maxCur <= maxDimPx) return sampled

            val scale = maxDimPx.toFloat() / maxCur.toFloat()
            val targetW = (sampled.width * scale).roundToInt().coerceAtLeast(1)
            val targetH = (sampled.height * scale).roundToInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(sampled, targetW, targetH, true)
            if (scaled !== sampled) {
                sampled.recycle()
            }
            return scaled
        }

        private fun pruneOldCacheFiles(cacheDir: File, keepFile: File) {
            val files = cacheDir.listFiles()?.filter { it.isFile && it != keepFile } ?: return
            if (files.size <= MAX_CACHE_FILES) return
            files.sortedBy { it.lastModified() }
                .take(files.size - MAX_CACHE_FILES)
                .forEach { it.delete() }
        }

        private fun sha256Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
            return digest.joinToString(separator = "") { b -> "%02x".format(b) }
        }
    }
}
