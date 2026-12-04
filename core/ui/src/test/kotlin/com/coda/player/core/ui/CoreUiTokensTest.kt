package com.coda.player.core.ui

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.ui.graphics.Color
import com.coda.player.core.model.AccentPreset
import com.coda.player.core.model.ThemeAppearance
import com.coda.player.core.model.ThemeConfig
import com.coda.player.core.ui.components.getTrackColor
import com.coda.player.core.ui.palette.ArtworkPaletteExtractor
import com.coda.player.core.ui.theme.CodaColors
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.codaGlassCardColor
import com.coda.player.core.ui.theme.codaSheetContainerColor
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CoreUiTokensTest {

    @Test
    fun getTrackColor_isDeterministicAcrossCalls() {
        val c1 = getTrackColor("Midnight City", "M83")
        val c2 = getTrackColor("Midnight City", "M83")
        assertThat(c1).isEqualTo(c2)
    }

    @Test
    fun extractFromBitmap_producesThreeHarmonizedColorsFromVibrantArt() {
        val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(AndroidColor.rgb(25, 230, 160)) // Emerald

        val palette = ArtworkPaletteExtractor.extractFromBitmap(bmp, "test_emerald")
        assertThat(palette.colors).hasSize(3)
        assertThat(palette.accent).isEqualTo(palette.colors.first())
        assertThat(palette.luminance).isGreaterThan(0.5f)
        assertThat(palette.isBrightArtwork).isTrue()
        bmp.recycle()
    }

    @Test
    fun extractFromBitmap_fallsBackToDefaultColorsOnGrayscaleAndMeasuresLuminance() {
        val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(AndroidColor.rgb(120, 120, 120))

        val palette = ArtworkPaletteExtractor.extractFromBitmap(bmp, "test_gray")
        assertThat(palette.colors).isEqualTo(ArtworkPaletteExtractor.DEFAULT_PALETTE.colors)
        assertThat(palette.accent).isEqualTo(ArtworkPaletteExtractor.DEFAULT_PALETTE.accent)
        assertThat(palette.luminance).isWithin(0.03f).of(120f / 255f)
        assertThat(palette.isBrightArtwork).isFalse()
        bmp.recycle()
    }

    @Test
    fun extractFromBitmap_whiteCoverTriggersAdaptiveDimmingScrimInAuraGlass() {
        val whiteBmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        whiteBmp.eraseColor(AndroidColor.rgb(245, 245, 245))

        val whitePalette = ArtworkPaletteExtractor.extractFromBitmap(whiteBmp, "test_white_cover")
        assertThat(whitePalette.isBrightArtwork).isTrue()
        assertThat(whitePalette.luminance).isGreaterThan(0.90f)
        whiteBmp.recycle()

        val auraScrim = ArtworkPaletteExtractor.adaptiveScrimAlpha(whitePalette.luminance, isAuraGlass = true)
        assertThat(auraScrim).isAtLeast(0.35f)
        assertThat(auraScrim).isAtMost(0.45f)

        val obsidianScrim = ArtworkPaletteExtractor.adaptiveScrimAlpha(whitePalette.luminance, isAuraGlass = false)
        assertThat(obsidianScrim).isEqualTo(0f)

        val darkScrim = ArtworkPaletteExtractor.adaptiveScrimAlpha(0.18f, isAuraGlass = true)
        assertThat(darkScrim).isEqualTo(0f)
    }

    @Test
    fun liquidGlassColorTokens_respectAppearanceAndReduceEffects() {
        val obsidian = CodaColors(
            appearance = ThemeAppearance.CLASSIC_OBSIDIAN,
            reduceEffects = false,
        )
        assertThat(obsidian.isAuraGlass).isFalse()
        assertThat(codaSheetContainerColor(obsidian)).isEqualTo(CodaPalette.BgSurface)
        assertThat(codaGlassCardColor(obsidian, elevated = false)).isEqualTo(CodaPalette.BgSurface)
        assertThat(codaGlassCardColor(obsidian, elevated = true)).isEqualTo(CodaPalette.BgSurfaceElevated)

        val glass = CodaColors(
            appearance = ThemeAppearance.AURA_GLASS,
            accentPreset = AccentPreset.GOLD,
            reduceEffects = false,
        )
        assertThat(glass.isAuraGlass).isTrue()
        assertThat(codaSheetContainerColor(glass).alpha).isLessThan(1f)
        assertThat(codaGlassCardColor(glass, elevated = true).alpha).isLessThan(1f)

        val reducedGlass = glass.copy(reduceEffects = true)
        assertThat(codaSheetContainerColor(reducedGlass).alpha).isEqualTo(1f)
        assertThat(codaGlassCardColor(reducedGlass, elevated = true).alpha).isEqualTo(1f)

        val defaultConfig = ThemeConfig()
        assertThat(defaultConfig.appearance).isEqualTo(ThemeAppearance.CLASSIC_OBSIDIAN)
        assertThat(Color.White.alpha).isEqualTo(1f)
    }
}
