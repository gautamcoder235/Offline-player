package com.coda.player.core.ui.theme

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.coda.player.core.model.ThemeAppearance

/**
 * Applies minimal dark surface styling with subtle 0.06f alpha hairline borders.
 */
@Composable
fun Modifier.auraGlassSurface(
    @Suppress("UNUSED_PARAMETER")
    appearance: ThemeAppearance = LocalCodaColors.current.appearance,
    cornerRadius: Dp = CodaPalette.RadiusLg,
    elevated: Boolean = false,
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    val bgColor = if (elevated) CodaPalette.BgSurfaceElevated else CodaPalette.BgSurface
    val borderColor = if (elevated) CodaPalette.BorderElevated else CodaPalette.BorderSubtle

    return this
        .clip(shape)
        .background(bgColor, shape)
        .border(width = 0.5.dp, color = borderColor, shape = shape)
}

/**
 * Applies hardware-accelerated RenderEffect blur on Android 12+ (API 31+)
 * and degrades cleanly to a darker translucent scrim on API 26-30.
 */
@Composable
fun Modifier.auraBlurCompat(
    blurRadius: Dp,
    fallbackScrim: Color = Color(0xAA08080A),
): Modifier {
    if (blurRadius <= 0.dp) return this
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val radiusPx = with(LocalDensity.current) { blurRadius.toPx() }
        this.graphicsLayer {
            renderEffect = RenderEffect.createBlurEffect(
                radiusPx,
                radiusPx,
                Shader.TileMode.CLAMP,
            ).asComposeRenderEffect()
        }
    } else {
        this.blur(blurRadius).background(fallbackScrim)
    }
}
