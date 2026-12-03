package com.coda.player.ui.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.graphics.Color
import com.coda.player.core.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

val PRESET_PLAYLIST_COLORS: List<String> = listOf(
    "#1ED760", // CODA Emerald
    "#00C2FF", // Electric Cyan
    "#FF007F", // Neon Magenta
    "#9D4EDD", // Electric Purple
    "#E5B869", // Champagne Gold
    "#FF7A00", // Sunset Coral
    "#3B82F6", // Cobalt Blue
    "#10B981", // Forest Emerald
)

fun parseHexColor(hex: String?, fallback: Color): Color {
    if (hex.isNullOrBlank()) return fallback
    val clean = hex.trim().removePrefix("#")
    if (clean.length != 6 && clean.length != 8) return fallback
    return runCatching {
        val value = clean.toLong(16)
        val argb = if (clean.length == 6) (0xFF000000L or value) else value
        Color(argb)
    }.getOrDefault(fallback)
}

fun contrastOnColor(color: Color): Color {
    val yiq = (color.red * 255f * 299f + color.green * 255f * 587f + color.blue * 255f * 114f) / 1000f
    return if (yiq >= 128f) Color.Black else Color.White
}

fun formatTotalDuration(tracks: List<Track>): String {
    val totalSeconds = tracks.sumOf { it.durationSec }.toLong()
    if (totalSeconds <= 0L) return ""
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    return when {
        hours > 0L -> "$hours hr $minutes min"
        minutes > 0L -> "$minutes min"
        else -> "< 1 min"
    }
}

fun formatDurationSec(durationSec: Double): String {
    val totalSec = durationSec.toLong().coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "$mins:${secs.toString().padStart(2, '0')}"
}

/**
 * Decodes an image [Uri] safely with downsampling and compresses it to a JPEG [ByteArray]
 * bounded to [maxDimensionPx] along its longest side (e.g. 600px for track ID3 tags,
 * 400px for playlist covers).
 */
suspend fun compressUriImageToJpegBytes(
    context: Context,
    uri: Uri,
    maxDimensionPx: Int = 600,
    quality: Int = 88,
): ByteArray? = withContext(Dispatchers.IO) {
    runCatching {
        val resolver = context.contentResolver
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }

        val rawW = boundsOpts.outWidth
        val rawH = boundsOpts.outHeight
        if (rawW <= 0 || rawH <= 0) {
            return@withContext resolver.openInputStream(uri)?.use { it.readBytes() }
        }

        var sampleSize = 1
        while (rawW / sampleSize > maxDimensionPx * 2 || rawH / sampleSize > maxDimensionPx * 2) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return@withContext null

        try {
            val w = decoded.width
            val h = decoded.height
            val scaled = if (w > maxDimensionPx || h > maxDimensionPx) {
                val scale = maxDimensionPx.toFloat() / maxOf(w, h).toFloat()
                val targetW = (w * scale).roundToInt().coerceAtLeast(1)
                val targetH = (h * scale).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
            } else {
                decoded
            }

            val out = ByteArrayOutputStream()
            val ok = scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (scaled !== decoded) scaled.recycle()
            if (ok && out.size() > 0) out.toByteArray() else null
        } finally {
            decoded.recycle()
        }
    }.getOrNull()
}
