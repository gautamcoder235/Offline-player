package com.coda.player.core.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.coda.player.core.model.ThemeAppearance
import com.coda.player.core.ui.palette.ArtworkPaletteExtractor
import com.coda.player.core.ui.palette.ExtractedArtworkPalette
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.LocalCodaColors

/**
 * Calm, minimal ambient artwork tint backdrop for Now Playing over pure OLED dark (#09090B).
 */
@Composable
fun AmbientGlow(
    palette: ExtractedArtworkPalette = ArtworkPaletteExtractor.DEFAULT_PALETTE,
    isPlaying: Boolean = false,
    @Suppress("UNUSED_PARAMETER")
    bassEnergy: Float = 0f,
    reduceEffects: Boolean = LocalCodaColors.current.reduceEffects,
    @Suppress("UNUSED_PARAMETER")
    appearance: ThemeAppearance = LocalCodaColors.current.appearance,
    modifier: Modifier = Modifier,
) {
    val targetAlpha = when {
        reduceEffects -> 0.12f
        isPlaying -> 0.28f
        else -> 0.16f
    }
    val masterAlpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = tween(durationMillis = 500, easing = EaseInOut),
        label = "ambientMasterAlpha",
    )

    val primaryAccent by animateColorAsState(
        targetValue = palette.colors.getOrElse(0) { ArtworkPaletteExtractor.DEFAULT_PALETTE.colors[0] },
        animationSpec = tween(durationMillis = 800),
        label = "ambientPrimary",
    )
    val secondaryAccent by animateColorAsState(
        targetValue = palette.colors.getOrElse(1) { ArtworkPaletteExtractor.DEFAULT_PALETTE.colors[1] },
        animationSpec = tween(durationMillis = 800),
        label = "ambientSecondary",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CodaPalette.BgOled),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Soft upper radial artwork wash fading smoothly into #09090B
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryAccent.copy(alpha = masterAlpha),
                        secondaryAccent.copy(alpha = masterAlpha * 0.45f),
                        Color.Transparent,
                    ),
                    center = Offset(w * 0.5f, h * 0.28f),
                    radius = maxOf(w, h) * 0.65f,
                ),
                radius = maxOf(w, h) * 0.65f,
                center = Offset(w * 0.5f, h * 0.28f),
            )

            // Bottom contrast scrim into pure OLED dark
            drawRect(
                brush = Brush.verticalGradient(
                    0.0f to Color.Transparent,
                    0.55f to CodaPalette.BgOled.copy(alpha = 0.55f),
                    0.85f to CodaPalette.BgOled,
                ),
            )
        }
    }
}
