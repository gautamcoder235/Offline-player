package com.coda.player.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.coda.player.core.ui.palette.ArtworkPaletteExtractor
import com.coda.player.core.ui.theme.CodaPalette
import kotlin.math.abs

@Immutable
data class TrackColor(
    val bg: Color,
    val text: Color,
    val glow: Color,
)

private val HARMONIZED_TONES: List<TrackColor> = listOf(
    TrackColor(
        bg = ArtworkPaletteExtractor.hslColor(162f, 0.36f, 0.17f),
        text = ArtworkPaletteExtractor.hslColor(162f, 0.72f, 0.74f),
        glow = ArtworkPaletteExtractor.hslColor(162f, 0.70f, 0.45f, alpha = 0.25f),
    ),
    TrackColor(
        bg = ArtworkPaletteExtractor.hslColor(182f, 0.34f, 0.18f),
        text = ArtworkPaletteExtractor.hslColor(182f, 0.68f, 0.74f),
        glow = ArtworkPaletteExtractor.hslColor(182f, 0.65f, 0.45f, alpha = 0.25f),
    ),
    TrackColor(
        bg = ArtworkPaletteExtractor.hslColor(198f, 0.35f, 0.19f),
        text = ArtworkPaletteExtractor.hslColor(198f, 0.70f, 0.76f),
        glow = ArtworkPaletteExtractor.hslColor(198f, 0.68f, 0.48f, alpha = 0.25f),
    ),
    TrackColor(
        bg = ArtworkPaletteExtractor.hslColor(224f, 0.30f, 0.20f),
        text = ArtworkPaletteExtractor.hslColor(224f, 0.65f, 0.80f),
        glow = ArtworkPaletteExtractor.hslColor(224f, 0.60f, 0.50f, alpha = 0.25f),
    ),
    TrackColor(
        bg = ArtworkPaletteExtractor.hslColor(256f, 0.26f, 0.20f),
        text = ArtworkPaletteExtractor.hslColor(256f, 0.58f, 0.78f),
        glow = ArtworkPaletteExtractor.hslColor(256f, 0.55f, 0.48f, alpha = 0.25f),
    ),
    TrackColor(
        bg = ArtworkPaletteExtractor.hslColor(348f, 0.28f, 0.20f),
        text = ArtworkPaletteExtractor.hslColor(348f, 0.62f, 0.78f),
        glow = ArtworkPaletteExtractor.hslColor(348f, 0.60f, 0.48f, alpha = 0.25f),
    ),
    TrackColor(
        bg = ArtworkPaletteExtractor.hslColor(36f, 0.32f, 0.18f),
        text = ArtworkPaletteExtractor.hslColor(36f, 0.68f, 0.76f),
        glow = ArtworkPaletteExtractor.hslColor(36f, 0.65f, 0.46f, alpha = 0.25f),
    ),
    TrackColor(
        bg = ArtworkPaletteExtractor.hslColor(140f, 0.24f, 0.18f),
        text = ArtworkPaletteExtractor.hslColor(140f, 0.50f, 0.75f),
        glow = ArtworkPaletteExtractor.hslColor(140f, 0.48f, 0.45f, alpha = 0.25f),
    ),
)

/**
 * Deterministic harmonized HSL fallback color matching `getTrackColor(title, artist)` in `helpers.ts`.
 */
fun getTrackColor(title: String, artist: String): TrackColor {
    val str = "$title-$artist"
    var hash = 0
    for (ch in str) {
        hash = ch.code + ((hash shl 5) - hash)
    }
    val safeIndex = if (hash == Int.MIN_VALUE) 0 else abs(hash) % HARMONIZED_TONES.size
    return HARMONIZED_TONES[safeIndex]
}

@Composable
fun TrackArtPlaceholder(
    title: String,
    artist: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = CodaPalette.RadiusMd,
    iconSize: Dp = 20.dp,
    tintOverride: Color? = null,
) {
    val trackColor = getTrackColor(title, artist)
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .clip(shape)
            .background(trackColor.bg)
            .border(1.dp, CodaPalette.BorderGlass, shape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Album,
            contentDescription = null,
            tint = tintOverride ?: trackColor.text,
            modifier = Modifier.size(iconSize),
        )
    }
}
