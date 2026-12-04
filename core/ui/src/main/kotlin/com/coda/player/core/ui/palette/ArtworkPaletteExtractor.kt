package com.coda.player.core.ui.palette

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Extracted 3-color harmonious palette + dominant UI accent matching `src/utils/palette.ts`.
 */
@Immutable
data class ExtractedArtworkPalette(
    val colors: List<Color>,
    val accent: Color,
    val luminance: Float = 0.25f,
) {
    val isBrightArtwork: Boolean
        get() = luminance >= ArtworkPaletteExtractor.BRIGHT_ARTWORK_LUMINANCE_THRESHOLD
}

object ArtworkPaletteExtractor {

    private const val SAMPLE_SIZE = 32
    private const val HUE_BINS = 12 // 30 degrees each
    const val BRIGHT_ARTWORK_LUMINANCE_THRESHOLD = 0.52f

    val DEFAULT_PALETTE = ExtractedArtworkPalette(
        colors = listOf(
            hslColor(162f, 0.76f, 0.38f),
            hslColor(182f, 0.70f, 0.36f),
            hslColor(200f, 0.66f, 0.34f),
        ),
        accent = hslColor(162f, 0.82f, 0.48f),
        luminance = 0.25f,
    )

    /**
     * Returns an adaptive dark scrim alpha (0f..0.45f) based on cover art luminance.
     * Bright covers (>= 0.52 luminance) receive ~35% dimming to keep controls & lyrics legible,
     * while darker covers shine through un-dimmed.
     */
    fun adaptiveScrimAlpha(luminance: Float, isAuraGlass: Boolean = true): Float {
        if (!isAuraGlass) return 0f
        val clamped = luminance.coerceIn(0f, 1f)
        return when {
            clamped <= 0.36f -> 0f
            clamped >= BRIGHT_ARTWORK_LUMINANCE_THRESHOLD -> {
                (0.35f + (clamped - BRIGHT_ARTWORK_LUMINANCE_THRESHOLD) * 0.25f).coerceIn(0.35f, 0.45f)
            }
            else -> {
                val t = (clamped - 0.36f) / (BRIGHT_ARTWORK_LUMINANCE_THRESHOLD - 0.36f)
                (t * 0.35f).coerceIn(0f, 0.35f)
            }
        }
    }

    private val cache = LruCache<String, ExtractedArtworkPalette>(128)

    private data class SwatchHsl(val h: Float, val s: Float, val l: Float)

    private class HueBin(
        var weight: Float = 0f,
        var hSum: Float = 0f,
        var sSum: Float = 0f,
        var lSum: Float = 0f,
    )

    suspend fun extractFromUriOrPath(
        context: Context,
        source: String?,
        cacheKey: String,
    ): ExtractedArtworkPalette {
        if (source.isNullOrBlank()) return DEFAULT_PALETTE
        cache.get(cacheKey)?.let { return it }

        return withContext(Dispatchers.IO) {
            runCatching {
                val options = BitmapFactory.Options().apply {
                    inJustDecodeBounds = false
                    inSampleSize = 4
                }
                val bitmap: Bitmap? = when {
                    source.startsWith("content://") -> {
                        context.contentResolver.openInputStream(Uri.parse(source))?.use { stream ->
                            BitmapFactory.decodeStream(stream, null, options)
                        }
                    }
                    source.startsWith("file://") -> {
                        val path = Uri.parse(source).path
                        if (path != null) BitmapFactory.decodeFile(path, options) else null
                    }
                    else -> {
                        val file = File(source)
                        if (file.exists()) BitmapFactory.decodeFile(file.absolutePath, options) else null
                    }
                }
                if (bitmap != null) {
                    try {
                        extractFromBitmap(bitmap, cacheKey)
                    } finally {
                        bitmap.recycle()
                    }
                } else {
                    DEFAULT_PALETTE
                }
            }.getOrDefault(DEFAULT_PALETTE)
        }
    }

    /**
     * Quantizes a bitmap into 12 hue bins (30 deg each) matching MusicVault's `extractPalette`,
     * augmented with AndroidX Palette fallback for edge-case imagery.
     */
    fun extractFromBitmap(bitmap: Bitmap, cacheKey: String): ExtractedArtworkPalette {
        cache.get(cacheKey)?.let { return it }

        val scaled = if (bitmap.width != SAMPLE_SIZE || bitmap.height != SAMPLE_SIZE) {
            Bitmap.createScaledBitmap(bitmap, SAMPLE_SIZE, SAMPLE_SIZE, true)
        } else {
            bitmap
        }

        return try {
            val pixels = IntArray(SAMPLE_SIZE * SAMPLE_SIZE)
            scaled.getPixels(pixels, 0, SAMPLE_SIZE, 0, 0, SAMPLE_SIZE, SAMPLE_SIZE)

            val bins = Array(HUE_BINS) { HueBin() }
            var lumSum = 0f
            var opaqueCount = 0
            for (px in pixels) {
                val alpha = (px ushr 24) and 0xFF
                if (alpha < 128) continue
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                lumSum += (0.2126f * (r / 255f) + 0.7152f * (g / 255f) + 0.0722f * (b / 255f))
                opaqueCount++
                val (h, s, l) = rgbToHsl(r, g, b)
                if (l < 0.08f || l > 0.95f || s < 0.15f) continue
                val weight = s * (1f - abs(2f * l - 1f))
                val binIndex = (floor((h / 360f) * HUE_BINS).toInt()).coerceIn(0, HUE_BINS - 1)
                val bin = bins[binIndex]
                bin.weight += weight
                bin.hSum += h * weight
                bin.sSum += s * weight
                bin.lSum += l * weight
            }
            val avgLuminance = if (opaqueCount > 0) (lumSum / opaqueCount).coerceIn(0f, 1f) else 0.25f

            val ranked = bins.filter { it.weight > 0f }.sortedByDescending { it.weight }
            if (ranked.isEmpty()) {
                // Secondary pass via AndroidX Palette in case image has subtle saturation
                val androidPalette = Palette.from(scaled).generate()
                val dominantRgb = androidPalette.getVibrantColor(
                    androidPalette.getDominantColor(0),
                )
                if (dominantRgb == 0) {
                    val fallback = DEFAULT_PALETTE.copy(luminance = avgLuminance)
                    cache.put(cacheKey, fallback)
                    return fallback
                }
                val (h, s, l) = rgbToHsl(
                    (dominantRgb shr 16) and 0xFF,
                    (dominantRgb shr 8) and 0xFF,
                    dominantRgb and 0xFF,
                )
                if (s < 0.12f) {
                    val fallback = DEFAULT_PALETTE.copy(luminance = avgLuminance)
                    cache.put(cacheKey, fallback)
                    return fallback
                }
                val derived = buildHarmonyFromBase(SwatchHsl(h, s, l), luminance = avgLuminance)
                cache.put(cacheKey, derived)
                return derived
            }

            val topBin = ranked.first()
            val baseSwatch = SwatchHsl(
                h = topBin.hSum / topBin.weight,
                s = topBin.sSum / topBin.weight,
                l = topBin.lSum / topBin.weight,
            )

            val picked = mutableListOf(baseSwatch)
            for (bin in ranked.drop(1)) {
                if (bin.weight < topBin.weight * 0.12f) break
                val hCandidate = bin.hSum / bin.weight
                val dist = hueDistance(baseSwatch.h, hCandidate)
                if (dist in 14f..48f) {
                    picked.add(
                        SwatchHsl(
                            h = hCandidate,
                            s = bin.sSum / bin.weight,
                            l = bin.lSum / bin.weight,
                        ),
                    )
                    if (picked.size == 3) break
                }
            }

            val result = buildHarmonyList(baseSwatch, picked, luminance = avgLuminance)
            cache.put(cacheKey, result)
            result
        } finally {
            if (scaled !== bitmap) {
                scaled.recycle()
            }
        }
    }

    private fun buildHarmonyFromBase(
        base: SwatchHsl,
        luminance: Float = 0.25f,
    ): ExtractedArtworkPalette {
        return buildHarmonyList(base, mutableListOf(base), luminance = luminance)
    }

    private fun buildHarmonyList(
        baseSwatch: SwatchHsl,
        picked: MutableList<SwatchHsl>,
        luminance: Float = 0.25f,
    ): ExtractedArtworkPalette {
        val offsets = floatArrayOf(0f, 26f, -22f)
        while (picked.size < 3) {
            val idx = picked.size
            val offset = offsets[idx]
            picked.add(
                SwatchHsl(
                    h = (baseSwatch.h + offset + 360f) % 360f,
                    s = (baseSwatch.s * 0.95f).coerceIn(0.45f, 0.85f),
                    l = (baseSwatch.l + if (idx == 1) 0.05f else -0.05f).coerceIn(0.32f, 0.52f),
                ),
            )
        }
        val colors = picked.map { swatch ->
            val clampedS = (swatch.s * 1.1f).coerceIn(0.45f, 0.90f)
            val clampedL = swatch.l.coerceIn(0.30f, 0.55f)
            hslColor(swatch.h, clampedS, clampedL)
        }
        return ExtractedArtworkPalette(colors = colors, accent = colors.first(), luminance = luminance)
    }

    private fun hueDistance(a: Float, b: Float): Float {
        val d = abs(a - b) % 360f
        return if (d > 180f) 360f - d else d
    }

    private fun rgbToHsl(rInt: Int, gInt: Int, bInt: Int): Triple<Float, Float, Float> {
        val r = rInt / 255f
        val g = gInt / 255f
        val b = bInt / 255f
        val maxVal = max(r, max(g, b))
        val minVal = min(r, min(g, b))
        val l = (maxVal + minVal) / 2f
        val d = maxVal - minVal
        if (d == 0f) return Triple(0f, 0f, l)
        val s = d / (1f - abs(2f * l - 1f))
        var h = when (maxVal) {
            r -> ((g - b) / d) % 6f
            g -> (b - r) / d + 2f
            else -> (r - g) / d + 4f
        }
        h *= 60f
        if (h < 0f) h += 360f
        return Triple(h, s, l)
    }

    fun hslColor(h: Float, s: Float, l: Float, alpha: Float = 1f): Color {
        return Color.hsl(
            hue = ((h % 360f) + 360f) % 360f,
            saturation = s.coerceIn(0f, 1f),
            lightness = l.coerceIn(0f, 1f),
            alpha = alpha.coerceIn(0f, 1f),
        )
    }
}
