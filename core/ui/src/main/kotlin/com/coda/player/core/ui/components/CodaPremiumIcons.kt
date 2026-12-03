package com.coda.player.core.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Custom crisp geometric vector icons crafted for CODA's minimal Spotify-inspired UI.
 */
object CodaPremiumIcons {

    /**
     * Spotify-inspired stacked bookshelf / vinyl library icon (outlined, inactive).
     */
    val LibraryOutline: ImageVector by lazy {
        ImageVector.Builder(
            name = "CodaLibraryOutline",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                // Vertical shelf lines + tilted leaning spine
                moveTo(5f, 4.5f)
                lineTo(5f, 19.5f)
                moveTo(10f, 4.5f)
                lineTo(10f, 19.5f)
                moveTo(14.5f, 4.8f)
                lineTo(19.5f, 19.2f)
            }
        }.build()
    }

    /**
     * Filled Library icon (bold bars + angled spine).
     */
    val LibraryFilled: ImageVector by lazy {
        ImageVector.Builder(
            name = "CodaLibraryFilled",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                // Bar 1
                moveTo(4f, 4f)
                lineTo(7f, 4f)
                lineTo(7f, 20f)
                lineTo(4f, 20f)
                close()
                // Bar 2
                moveTo(9.5f, 4f)
                lineTo(12.5f, 4f)
                lineTo(12.5f, 20f)
                lineTo(9.5f, 20f)
                close()
                // Leaning Spine
                moveTo(14.6f, 4.8f)
                lineTo(17.5f, 4f)
                lineTo(21.4f, 19.2f)
                lineTo(18.5f, 20f)
                close()
            }
        }.build()
    }

    /**
     * Clean optical search lens (outlined).
     */
    val SearchOutline: ImageVector by lazy {
        ImageVector.Builder(
            name = "CodaSearchOutline",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(11f, 4f)
                arcToRelative(7f, 7f, 0f, true, false, 0f, 14f)
                arcToRelative(7f, 7f, 0f, true, false, 0f, -14f)
                moveTo(16.2f, 16.2f)
                lineTo(20.5f, 20.5f)
            }
        }.build()
    }

    /**
     * Bold active search lens with solid ring feel.
     */
    val SearchFilled: ImageVector by lazy {
        ImageVector.Builder(
            name = "CodaSearchFilled",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.6f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(10.8f, 3.8f)
                arcToRelative(7f, 7f, 0f, true, false, 0f, 14f)
                arcToRelative(7f, 7f, 0f, true, false, 0f, -14f)
                moveTo(16.2f, 16.2f)
                lineTo(20.5f, 20.5f)
            }
        }.build()
    }

    /**
     * Framed circular arrow-down download badge (outlined).
     */
    val DownloadOutline: ImageVector by lazy {
        ImageVector.Builder(
            name = "CodaDownloadOutline",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 3f)
                arcToRelative(9f, 9f, 0f, true, false, 0f, 18f)
                arcToRelative(9f, 9f, 0f, true, false, 0f, -18f)
                moveTo(12f, 8f)
                lineTo(12f, 15.5f)
                moveTo(8.8f, 12.6f)
                lineTo(12f, 15.8f)
                lineTo(15.2f, 12.6f)
            }
        }.build()
    }

    /**
     * Filled circular download badge with crisp cutout arrow.
     */
    val DownloadFilled: ImageVector by lazy {
        ImageVector.Builder(
            name = "CodaDownloadFilled",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.4f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 3.2f)
                arcToRelative(8.8f, 8.8f, 0f, true, false, 0f, 17.6f)
                arcToRelative(8.8f, 8.8f, 0f, true, false, 0f, -17.6f)
                moveTo(12f, 7.8f)
                lineTo(12f, 15.6f)
                moveTo(8.6f, 12.5f)
                lineTo(12f, 15.9f)
                lineTo(15.4f, 12.5f)
            }
        }.build()
    }

    /**
     * Audio mixer sliders icon for Settings (refined over generic gear).
     */
    val SettingsOutline: ImageVector by lazy {
        ImageVector.Builder(
            name = "CodaSettingsOutline",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                // Top slider track + knob
                moveTo(4f, 7f)
                lineTo(13f, 7f)
                moveTo(17f, 7f)
                lineTo(20f, 7f)
                moveTo(15f, 5f)
                arcToRelative(2f, 2f, 0f, true, false, 0f, 4f)
                arcToRelative(2f, 2f, 0f, true, false, 0f, -4f)
                // Middle slider
                moveTo(4f, 12f)
                lineTo(7f, 12f)
                moveTo(11f, 12f)
                lineTo(20f, 12f)
                moveTo(9f, 10f)
                arcToRelative(2f, 2f, 0f, true, false, 0f, 4f)
                arcToRelative(2f, 2f, 0f, true, false, 0f, -4f)
                // Bottom slider
                moveTo(4f, 17f)
                lineTo(14f, 17f)
                moveTo(18f, 17f)
                lineTo(20f, 17f)
                moveTo(16f, 15f)
                arcToRelative(2f, 2f, 0f, true, false, 0f, 4f)
                arcToRelative(2f, 2f, 0f, true, false, 0f, -4f)
            }
        }.build()
    }

    /**
     * Bold active audio mixer sliders icon for Settings.
     */
    val SettingsFilled: ImageVector by lazy {
        ImageVector.Builder(
            name = "CodaSettingsFilled",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.4f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(4f, 7f)
                lineTo(12.5f, 7f)
                moveTo(17.5f, 7f)
                lineTo(20f, 7f)
                moveTo(4f, 12f)
                lineTo(6.5f, 12f)
                moveTo(11.5f, 12f)
                lineTo(20f, 12f)
                moveTo(4f, 17f)
                lineTo(13.5f, 17f)
                moveTo(18.5f, 17f)
                lineTo(20f, 17f)
            }
            path(fill = SolidColor(Color.Black)) {
                moveTo(15f, 4.5f)
                arcToRelative(2.5f, 2.5f, 0f, true, false, 0f, 5f)
                arcToRelative(2.5f, 2.5f, 0f, true, false, 0f, -5f)
                moveTo(9f, 9.5f)
                arcToRelative(2.5f, 2.5f, 0f, true, false, 0f, 5f)
                arcToRelative(2.5f, 2.5f, 0f, true, false, 0f, -5f)
                moveTo(16f, 14.5f)
                arcToRelative(2.5f, 2.5f, 0f, true, false, 0f, 5f)
                arcToRelative(2.5f, 2.5f, 0f, true, false, 0f, -5f)
            }
        }.build()
    }

    /**
     * Four-point radial sparkle emblem for curated mixes & fresh additions.
     */
    val SparkleStar: ImageVector by lazy {
        ImageVector.Builder(
            name = "CodaSparkleStar",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(12f, 2f)
                quadTo(13f, 10.5f, 22f, 12f)
                quadTo(13f, 13.5f, 12f, 22f)
                quadTo(11f, 13.5f, 2f, 12f)
                quadTo(11f, 10.5f, 12f, 2f)
                close()
            }
        }.build()
    }

    /**
     * Crisp waveform / pulse icon for Top Played & Heavy Rotation cards.
     */
    val PulseWave: ImageVector by lazy {
        ImageVector.Builder(
            name = "CodaPulseWave",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.3f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(4f, 10f)
                lineTo(4f, 14f)
                moveTo(8f, 6f)
                lineTo(8f, 18f)
                moveTo(12f, 3.5f)
                lineTo(12f, 20.5f)
                moveTo(16f, 7f)
                lineTo(16f, 17f)
                moveTo(20f, 10f)
                lineTo(20f, 14f)
            }
        }.build()
    }

    /**
     * Precision vinyl / disc emblem with inner spindle ring.
     */
    val VinylDisc: ImageVector by lazy {
        ImageVector.Builder(
            name = "CodaVinylDisc",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(12f, 3f)
                arcToRelative(9f, 9f, 0f, true, false, 0f, 18f)
                arcToRelative(9f, 9f, 0f, true, false, 0f, -18f)
                moveTo(12f, 9.2f)
                arcToRelative(2.8f, 2.8f, 0f, true, false, 0f, 5.6f)
                arcToRelative(2.8f, 2.8f, 0f, true, false, 0f, -5.6f)
                moveTo(6.8f, 9.5f)
                arcToRelative(5.8f, 5.8f, 0f, false, true, 3f, -2.8f)
            }
        }.build()
    }
}
