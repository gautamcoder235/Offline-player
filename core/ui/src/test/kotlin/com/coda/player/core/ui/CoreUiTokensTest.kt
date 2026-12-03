package com.coda.player.core.ui

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import com.coda.player.core.ui.components.getTrackColor
import com.coda.player.core.ui.palette.ArtworkPaletteExtractor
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
        bmp.recycle()
    }

    @Test
    fun extractFromBitmap_fallsBackToDefaultOnGrayscaleArt() {
        val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(AndroidColor.rgb(120, 120, 120))

        val palette = ArtworkPaletteExtractor.extractFromBitmap(bmp, "test_gray")
        assertThat(palette).isEqualTo(ArtworkPaletteExtractor.DEFAULT_PALETTE)
        bmp.recycle()
    }
}
