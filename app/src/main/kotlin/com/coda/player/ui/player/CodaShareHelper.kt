package com.coda.player.ui.player

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.coda.player.core.model.LyricsDocument
import com.coda.player.core.model.Track
import java.io.File

/**
 * Builds and launches outgoing Android share sheets (`Intent.ACTION_SEND`) for tracks and lyrics.
 */
object CodaShareHelper {

    fun formatTrackSummary(track: Track): String {
        return if (track.artist.isNotBlank()) {
            "${track.title} — ${track.artist}"
        } else {
            track.title
        }
    }

    fun formatTrackShareText(track: Track): String {
        val summary = formatTrackSummary(track)
        val link = track.streamUrl?.takeIf { it.startsWith("http", ignoreCase = true) }
            ?: track.previewUrl?.takeIf { it.startsWith("http", ignoreCase = true) }
        return if (link != null) "$summary\n$link" else summary
    }

    fun formatLyricsShareText(track: Track, lyricsDocument: LyricsDocument?): String? {
        val body = when {
            lyricsDocument != null && lyricsDocument.lines.isNotEmpty() ->
                lyricsDocument.lines.joinToString(separator = "\n") { it.text }.trim()
            !lyricsDocument?.rawText.isNullOrBlank() ->
                lyricsDocument!!.rawText.trim()
            !track.lyrics.isNullOrBlank() ->
                track.lyrics!!.trim()
            else -> ""
        }
        if (body.isBlank()) return null
        return "${formatTrackSummary(track)}\n\n$body"
    }

    fun buildShareTrackIntent(context: Context, track: Track): Intent {
        val summary = formatTrackSummary(track)
        val shareUri = resolveShareableAudioUri(context, track)
        return if (shareUri != null) {
            Intent(Intent.ACTION_SEND).apply {
                type = "audio/*"
                putExtra(Intent.EXTRA_STREAM, shareUri)
                putExtra(Intent.EXTRA_SUBJECT, summary)
                putExtra(Intent.EXTRA_TEXT, summary)
                clipData = ClipData.newRawUri(summary, shareUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, summary)
                putExtra(Intent.EXTRA_TEXT, formatTrackShareText(track))
            }
        }
    }

    fun buildShareLyricsIntent(track: Track, lyricsDocument: LyricsDocument?): Intent? {
        val text = formatLyricsShareText(track, lyricsDocument) ?: return null
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "${formatTrackSummary(track)} (Lyrics)")
            putExtra(Intent.EXTRA_TEXT, text)
        }
    }

    fun shareTrack(context: Context, track: Track) {
        launchChooser(context, buildShareTrackIntent(context, track), "Share Track")
    }

    fun shareLyrics(context: Context, track: Track, lyricsDocument: LyricsDocument?) {
        val intent = buildShareLyricsIntent(track, lyricsDocument) ?: return
        launchChooser(context, intent, "Share Lyrics")
    }

    private fun resolveShareableAudioUri(context: Context, track: Track): Uri? {
        if (track.isOnline) return null
        val path = track.filePath.trim()
        if (path.isBlank()) return null
        if (path.startsWith("content://", ignoreCase = true)) {
            return runCatching { Uri.parse(path) }.getOrNull()
        }
        val localPath = path.removePrefix("file://")
        val file = File(localPath)
        if (!file.exists() || !file.isFile) return null
        return runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull()
    }

    private fun launchChooser(context: Context, intent: Intent, title: String) {
        val chooser = Intent.createChooser(intent, title).apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        runCatching { context.startActivity(chooser) }
    }
}
