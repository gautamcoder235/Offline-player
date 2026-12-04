package com.coda.player.core.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coda.player.core.model.AccentPreset
import com.coda.player.core.model.ThemeAppearance
import com.coda.player.core.model.ThemeConfig

/**
 * Minimal OLED dark palette for CODA mobile.
 */
object CodaPalette {
    val BgOled = Color(0xFF09090B)
    val BgPrimary = Color(0xFF09090B)
    val BgSidebar = Color(0xFF09090B)
    val BgHeader = Color(0xFF09090B)
    val BgSurface = Color(0xFF131317)
    val BgSurfaceElevated = Color(0xFF1B1B21)
    val BgHover = Color(0x0AFFFFFF) // rgba(255,255,255,0.04)
    val BgHoverSolid = Color(0xFF17171C)
    val BgSelected = Color(0x12FFFFFF) // rgba(255,255,255,0.07)
    val BgSelectedSolid = Color(0xFF1F1F26)
    val BgToast = Color(0xF5131317)

    val BorderSubtle = Color(0x0FFFFFFF) // rgba(255,255,255,0.06)
    val BorderDefault = Color(0x0FFFFFFF) // rgba(255,255,255,0.06)
    val BorderGlass = Color(0x14FFFFFF) // rgba(255,255,255,0.08)
    val BorderElevated = Color(0x1AFFFFFF) // rgba(255,255,255,0.10)

    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFA1A1AA)
    val TextMuted = Color(0xFF71717A)

    val Emerald = Color(0xFF1ED760)
    val EmeraldDeep = Color(0xFF1DB954)
    val EmeraldHover = Color(0xFF1FDF64)
    val Gold = Color(0xFFE5B869)
    val GoldHover = Color(0xFFFDE68A)
    val Slate = Color(0xFFA1A1AA)
    val Cyan = Color(0xFF00C2FF)
    val CyanNeon = Color(0xFF00E5FF)

    val Danger = Color(0xFFFF667A)
    val DangerHover = Color(0xFFFF4D6D)

    val RadiusSm = 6.dp
    val RadiusMd = 8.dp
    val RadiusLg = 12.dp
    val RadiusXl = 16.dp
}

@Immutable
data class CodaColors(
    val bgOled: Color = CodaPalette.BgOled,
    val bgPrimary: Color = CodaPalette.BgPrimary,
    val bgSidebar: Color = CodaPalette.BgSidebar,
    val bgHeader: Color = CodaPalette.BgHeader,
    val bgSurface: Color = CodaPalette.BgSurface,
    val bgSurfaceElevated: Color = CodaPalette.BgSurfaceElevated,
    val bgHover: Color = CodaPalette.BgHover,
    val bgSelected: Color = CodaPalette.BgSelected,
    val borderSubtle: Color = CodaPalette.BorderSubtle,
    val borderDefault: Color = CodaPalette.BorderDefault,
    val borderGlass: Color = CodaPalette.BorderGlass,
    val borderElevated: Color = CodaPalette.BorderElevated,
    val textPrimary: Color = CodaPalette.TextPrimary,
    val textSecondary: Color = CodaPalette.TextSecondary,
    val textMuted: Color = CodaPalette.TextMuted,
    val accent: Color = CodaPalette.Emerald,
    val accentSecondary: Color = CodaPalette.EmeraldDeep,
    val accentHover: Color = CodaPalette.EmeraldHover,
    val accentMuted: Color = CodaPalette.Emerald.copy(alpha = 0.15f),
    val accentBorder: Color = CodaPalette.Emerald.copy(alpha = 0.30f),
    val accentGlow: Color = CodaPalette.Emerald.copy(alpha = 0.45f),
    val songAccent: Color = CodaPalette.Emerald,
    val gold: Color = CodaPalette.Gold,
    val danger: Color = CodaPalette.Danger,
    val appearance: ThemeAppearance = ThemeAppearance.CLASSIC_OBSIDIAN,
    val accentPreset: AccentPreset = AccentPreset.EMERALD,
    val reduceEffects: Boolean = false,
) {
    val isAuraGlass: Boolean
        get() = appearance == ThemeAppearance.AURA_GLASS

    val accentGradient: Brush
        get() = Brush.linearGradient(listOf(accentSecondary, accent))
}

val LocalCodaColors = staticCompositionLocalOf { CodaColors() }

val CodaShapes = Shapes(
    extraSmall = RoundedCornerShape(CodaPalette.RadiusSm),
    small = RoundedCornerShape(CodaPalette.RadiusMd),
    medium = RoundedCornerShape(CodaPalette.RadiusLg),
    large = RoundedCornerShape(CodaPalette.RadiusXl),
    extraLarge = RoundedCornerShape(20.dp),
)

val CodaTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 29.sp,
        letterSpacing = (-0.4).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 23.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.1).sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        letterSpacing = 0.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.1.sp,
        fontFeatureSettings = "tnum",
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.2.sp,
        fontFeatureSettings = "tnum",
    ),
)

@Composable
fun CodaTheme(
    themeConfig: ThemeConfig = ThemeConfig(),
    songAccent: Color? = null,
    content: @Composable () -> Unit,
) {
    val presetPrimary = Color(themeConfig.accentPreset.primaryHex)
    val presetSecondary = Color(themeConfig.accentPreset.secondaryHex)
    val presetHover = Color(themeConfig.accentPreset.hoverHex)

    val useDynamicAccent = themeConfig.dynamicSongAccent && songAccent != null
    val accentColor = if (useDynamicAccent) songAccent!! else presetPrimary
    val accentSecondary = if (useDynamicAccent) {
        lerp(songAccent!!, Color.Black, 0.20f)
    } else {
        presetSecondary
    }
    val accentHover = if (useDynamicAccent) {
        lerp(songAccent!!, Color.White, 0.18f)
    } else {
        presetHover
    }

    val isAuraGlass = themeConfig.appearance == ThemeAppearance.AURA_GLASS
    val bgOled = if (isAuraGlass) Color(0xFF06070B) else CodaPalette.BgOled
    val bgSurface = if (isAuraGlass) {
        if (themeConfig.reduceEffects) Color(0xFF14161F) else Color(0xCC14161F)
    } else {
        CodaPalette.BgSurface
    }
    val bgSurfaceElevated = if (isAuraGlass) {
        if (themeConfig.reduceEffects) Color(0xFF1C1F2B) else Color(0xD91E2130)
    } else {
        CodaPalette.BgSurfaceElevated
    }
    val borderSubtle = if (isAuraGlass) Color(0x1AFFFFFF) else CodaPalette.BorderSubtle
    val borderGlass = if (isAuraGlass) Color(0x28FFFFFF) else CodaPalette.BorderGlass
    val borderElevated = if (isAuraGlass) Color(0x33FFFFFF) else CodaPalette.BorderElevated

    val codaColors = CodaColors(
        bgOled = bgOled,
        bgPrimary = bgOled,
        bgSidebar = bgOled,
        bgHeader = bgOled,
        bgSurface = bgSurface,
        bgSurfaceElevated = bgSurfaceElevated,
        borderSubtle = borderSubtle,
        borderDefault = borderSubtle,
        borderGlass = borderGlass,
        borderElevated = borderElevated,
        accent = accentColor,
        accentSecondary = accentSecondary,
        accentHover = accentHover,
        accentMuted = accentColor.copy(alpha = 0.15f),
        accentBorder = accentColor.copy(alpha = 0.30f),
        accentGlow = accentColor.copy(alpha = if (themeConfig.reduceEffects) 0.18f else 0.36f),
        songAccent = songAccent ?: accentColor,
        appearance = themeConfig.appearance,
        accentPreset = themeConfig.accentPreset,
        reduceEffects = themeConfig.reduceEffects,
    )

    val materialScheme = darkColorScheme(
        primary = accentColor,
        onPrimary = Color.Black,
        secondary = accentSecondary,
        onSecondary = Color.Black,
        tertiary = CodaPalette.Gold,
        background = bgOled,
        onBackground = CodaPalette.TextPrimary,
        surface = bgSurface,
        onSurface = CodaPalette.TextPrimary,
        surfaceVariant = bgSurfaceElevated,
        onSurfaceVariant = CodaPalette.TextSecondary,
        outline = borderSubtle,
        outlineVariant = borderSubtle,
        error = CodaPalette.Danger,
        onError = Color.White,
    )

    CompositionLocalProvider(LocalCodaColors provides codaColors) {
        MaterialTheme(
            colorScheme = materialScheme,
            typography = CodaTypography,
            shapes = CodaShapes,
            content = content,
        )
    }
}
