package com.coda.player.core.ui.theme

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.coda.player.core.model.ThemeAppearance
import com.coda.player.core.ui.palette.ArtworkPaletteExtractor

private const val LIQUID_GLASS_EDGE_AGSL = """
    uniform float2 resolution;
    layout(color) uniform half4 tintColor;
    uniform float elevated;

    half4 main(float2 fragCoord) {
        float2 size = max(resolution, float2(1.0, 1.0));
        float2 uv = fragCoord / size;

        // Top meniscus highlight and subtle peripheral refraction band
        float topSpec = exp(-uv.y * 10.0) * mix(0.11, 0.16, elevated);
        float edgeDist = abs(uv.x - 0.5) * 2.0;
        float rimBand = smoothstep(0.62, 1.0, edgeDist) * (1.0 - uv.y * 0.45) * 0.06;
        float bottomLift = exp(-(1.0 - uv.y) * 14.0) * 0.035;

        half3 spec = half3(1.0, 1.0, 1.0) * half(topSpec + bottomLift);
        half3 tint = tintColor.rgb * half(rimBand + topSpec * 0.45);
        half alpha = clamp(half(topSpec + rimBand + bottomLift), half(0.0), half(0.24));
        return half4(spec + tint, alpha);
    }
"""

/**
 * Resolves the ModalBottomSheet container color cleanly for Classic Obsidian vs Aura Glass.
 */
fun codaSheetContainerColor(colors: CodaColors): Color = when {
    colors.isAuraGlass && !colors.reduceEffects -> Color(0xE0131622)
    colors.isAuraGlass -> Color(0xFF14161F)
    else -> CodaPalette.BgSurface
}

/**
 * Resolves card / pill background inside sheets or overlays while keeping dense screens crisp OLED.
 */
fun codaGlassCardColor(
    colors: CodaColors,
    elevated: Boolean = false,
): Color = when {
    colors.isAuraGlass && !colors.reduceEffects -> {
        if (elevated) Color(0xCC1E2233) else Color(0xB3151824)
    }
    colors.isAuraGlass -> {
        if (elevated) Color(0xFF1E2233) else Color(0xFF151824)
    }
    else -> {
        if (elevated) CodaPalette.BgSurfaceElevated else CodaPalette.BgSurface
    }
}

/**
 * Applies minimal dark surface styling with subtle 0.06f alpha hairline borders.
 */
@Composable
fun Modifier.auraGlassSurface(
    appearance: ThemeAppearance = LocalCodaColors.current.appearance,
    cornerRadius: Dp = CodaPalette.RadiusLg,
    elevated: Boolean = false,
): Modifier = codaLiquidGlassSurface(
    shape = RoundedCornerShape(cornerRadius),
    appearance = appearance,
    elevated = elevated,
)

/**
 * Applies selective Liquid Glass styling in [ThemeAppearance.AURA_GLASS] (smoked translucent fill,
 * top specular rim, and AGSL GPU edge refraction on Android 13+ when effects are enabled) while
 * keeping [ThemeAppearance.CLASSIC_OBSIDIAN] on crisp solid OLED surfaces.
 */
@Composable
fun Modifier.codaLiquidGlassSurface(
    shape: Shape = RoundedCornerShape(CodaPalette.RadiusLg),
    appearance: ThemeAppearance = LocalCodaColors.current.appearance,
    elevated: Boolean = false,
    tintColor: Color? = null,
    enableRefraction: Boolean = true,
): Modifier {
    val colors = LocalCodaColors.current
    if (appearance != ThemeAppearance.AURA_GLASS) {
        val solidBg = if (elevated) colors.bgSurfaceElevated else colors.bgSurface
        val solidBorder = if (elevated) colors.borderElevated else colors.borderSubtle
        return this
            .clip(shape)
            .background(solidBg, shape)
            .border(width = 0.5.dp, color = solidBorder, shape = shape)
    }

    val effectiveTint = tintColor ?: colors.songAccent
    val topBase = if (colors.reduceEffects) {
        if (elevated) Color(0xFF1E2231) else Color(0xFF161925)
    } else {
        if (elevated) Color(0xCF1E2233) else Color(0xBA151825)
    }
    val bottomBase = if (colors.reduceEffects) {
        if (elevated) Color(0xFF171A26) else Color(0xFF12141E)
    } else {
        if (elevated) Color(0xE0131622) else Color(0xD20F111A)
    }

    val glassBrush = remember(topBase, bottomBase, effectiveTint, colors.reduceEffects) {
        val topTintMix = if (colors.reduceEffects) 0.04f else 0.10f
        val tintedTop = Color(
            red = (topBase.red + effectiveTint.red * topTintMix).coerceIn(0f, 1f),
            green = (topBase.green + effectiveTint.green * topTintMix).coerceIn(0f, 1f),
            blue = (topBase.blue + effectiveTint.blue * topTintMix).coerceIn(0f, 1f),
            alpha = topBase.alpha,
        )
        Brush.verticalGradient(listOf(tintedTop, bottomBase))
    }

    val specularBorder = remember(elevated, colors.reduceEffects) {
        val topAlpha = when {
            colors.reduceEffects -> 0.16f
            elevated -> 0.30f
            else -> 0.22f
        }
        val midAlpha = if (elevated) 0.10f else 0.07f
        val bottomAlpha = if (elevated) 0.06f else 0.04f
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = topAlpha),
                Color.White.copy(alpha = midAlpha),
                Color.White.copy(alpha = bottomAlpha),
            ),
        )
    }

    val useAgsl = enableRefraction &&
        !colors.reduceEffects &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    val agslShader = if (useAgsl) {
        rememberLiquidGlassRuntimeShader()
    } else {
        null
    }

    return this
        .clip(shape)
        .background(glassBrush, shape)
        .then(
            if (agslShader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Modifier.drawBehind {
                    agslShader.setFloatUniform("resolution", size.width, size.height)
                    agslShader.setColorUniform("tintColor", effectiveTint.toArgb())
                    agslShader.setFloatUniform("elevated", if (elevated) 1f else 0f)
                    drawRect(brush = ShaderBrush(agslShader))
                }
            } else {
                Modifier
            },
        )
        .border(
            width = if (elevated) 0.75.dp else 0.5.dp,
            brush = specularBorder,
            shape = shape,
        )
}

@Composable
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun rememberLiquidGlassRuntimeShader(): RuntimeShader? {
    return remember {
        runCatching { RuntimeShader(LIQUID_GLASS_EDGE_AGSL) }.getOrNull()
    }
}

/**
 * Shared fluid media-backed Liquid Glass backdrop with luminance-adaptive dimming so bright
 * covers (~35% dark scrim) never wash out white typography or transport icons.
 */
@Composable
fun FluidArtworkGlassBackdrop(
    paletteColors: List<Color>,
    accentColor: Color,
    luminance: Float,
    appearance: ThemeAppearance = LocalCodaColors.current.appearance,
    reduceEffects: Boolean = LocalCodaColors.current.reduceEffects,
    blurRadius: Dp = 44.dp,
    extraLyricsDim: Boolean = false,
    modifier: Modifier = Modifier,
) {
    if (appearance != ThemeAppearance.AURA_GLASS) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .drawBehind {
                    drawRect(color = CodaPalette.BgOled)
                    drawRect(
                        brush = Brush.verticalGradient(
                            0.0f to accentColor.copy(alpha = 0.30f),
                            0.45f to accentColor.copy(alpha = 0.08f),
                            0.85f to CodaPalette.BgOled,
                        ),
                    )
                },
        )
        return
    }

    val colors = LocalCodaColors.current
    val primary = paletteColors.getOrElse(0) { accentColor }
    val secondary = paletteColors.getOrElse(1) { accentColor }
    val tertiary = paletteColors.getOrElse(2) { primary }
    val scrimAlpha = (
        ArtworkPaletteExtractor.adaptiveScrimAlpha(luminance, isAuraGlass = true) +
            (if (extraLyricsDim) 0.28f else 0f) +
            (if (reduceEffects) 0.10f else 0f)
        ).coerceIn(0f, 0.74f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgOled),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (!reduceEffects) {
                        Modifier.auraBlurCompat(blurRadius = blurRadius, fallbackScrim = Color.Transparent)
                    } else {
                        Modifier
                    },
                )
                .drawBehind {
                    val maxDim = size.maxDimension.coerceAtLeast(1f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                primary.copy(alpha = if (reduceEffects) 0.34f else 0.56f),
                                primary.copy(alpha = 0.14f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.24f, size.height * 0.22f),
                            radius = maxDim * 0.68f,
                        ),
                        radius = maxDim * 0.68f,
                        center = Offset(size.width * 0.24f, size.height * 0.22f),
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                secondary.copy(alpha = if (reduceEffects) 0.24f else 0.44f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.82f, size.height * 0.36f),
                            radius = maxDim * 0.62f,
                        ),
                        radius = maxDim * 0.62f,
                        center = Offset(size.width * 0.82f, size.height * 0.36f),
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                tertiary.copy(alpha = if (reduceEffects) 0.18f else 0.34f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.50f, size.height * 0.72f),
                            radius = maxDim * 0.66f,
                        ),
                        radius = maxDim * 0.66f,
                        center = Offset(size.width * 0.50f, size.height * 0.72f),
                    )
                },
        )

        // Contrast-preserving vertical vignette + luminance-adaptive dark scrim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    if (scrimAlpha > 0f) {
                        drawRect(color = Color.Black.copy(alpha = scrimAlpha))
                    }
                    drawRect(
                        brush = Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.22f),
                            0.42f to Color.Transparent,
                            0.80f to Color.Black.copy(alpha = 0.48f),
                            1.0f to colors.bgOled.copy(alpha = 0.86f),
                        ),
                    )
                },
        )
    }
}

/**
 * Applies hardware-accelerated RenderEffect blur on Android 12+ (API 31+)
 * and degrades cleanly to a darker translucent scrim on API 26-30 or when reduceEffects is enabled.
 */
@Composable
fun Modifier.auraBlurCompat(
    blurRadius: Dp,
    fallbackScrim: Color = Color(0xAA08080A),
): Modifier {
    if (blurRadius <= 0.dp) return this
    if (LocalCodaColors.current.reduceEffects) {
        return this.background(fallbackScrim)
    }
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
