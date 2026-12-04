package com.coda.player.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.coda.player.core.model.EqualizerPreset
import com.coda.player.core.model.EqualizerState
import com.coda.player.core.model.LyricLine
import com.coda.player.core.model.LyricsDocument
import com.coda.player.core.model.PlaybackUiState
import com.coda.player.core.model.QueueUiState
import com.coda.player.core.model.ThemeAppearance
import com.coda.player.core.model.ThemeConfig
import com.coda.player.core.model.Track
import com.coda.player.core.ui.palette.ExtractedArtworkPalette
import com.coda.player.core.ui.theme.CodaTheme
import com.coda.player.ui.player.EqualizerModalContent
import com.coda.player.ui.player.LyricsScreenContent
import com.coda.player.ui.player.PlayerBarContent
import com.coda.player.ui.player.QueueDrawerContent
import com.coda.player.ui.player.TheaterViewContent
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
class LiquidGlassUiVerificationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val sampleTrack = Track(
        id = "track-glass-1",
        filePath = "/music/MidnightGlass.flac",
        title = "Midnight Glass",
        artist = "CODA Ensemble",
        album = "Obsidian Waves",
        durationSec = 215.0,
        durationStr = "3:35",
    )

    private val brightPalette = ExtractedArtworkPalette(
        colors = listOf(Color(0xFFECEFF4), Color(0xFF90CAF9), Color(0xFFB39DDB)),
        accent = Color(0xFF64B5F6),
        luminance = 0.92f,
    )

    private val glassTheme = ThemeConfig(
        appearance = ThemeAppearance.AURA_GLASS,
        dynamicSongAccent = true,
        reduceEffects = false,
    )

    @Test
    fun playerBar_auraGlass_rendersAndHandlesLikeAndPlayClicks() {
        var likedClicks = 0
        var playClicks = 0
        var theaterOpened = false

        composeRule.setContent {
            CodaTheme(themeConfig = glassTheme, songAccent = brightPalette.accent) {
                PlayerBarContent(
                    playbackState = PlaybackUiState(
                        currentTrack = sampleTrack,
                        isPlaying = false,
                        positionMs = 64_000L,
                        durationMs = 215_000L,
                    ),
                    isLiked = false,
                    onOpenTheater = { theaterOpened = true },
                    onToggleLike = { likedClicks++ },
                    onTogglePlayPause = { playClicks++ },
                    onPrevious = {},
                    onNext = {},
                )
            }
        }

        composeRule.onNodeWithText("Midnight Glass").assertIsDisplayed()
        composeRule.onNodeWithText("CODA Ensemble").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Like").performClick()
        composeRule.onNodeWithContentDescription("Play").performClick()
        composeRule.onNodeWithText("Midnight Glass").performClick()

        assertThat(likedClicks).isEqualTo(1)
        assertThat(playClicks).isEqualTo(1)
        assertThat(theaterOpened).isTrue()
    }

    @Test
    fun theaterView_auraGlassBrightCover_rendersAndTogglesInlineLyrics() {
        val syncedDoc = LyricsDocument(
            lines = listOf(
                LyricLine(timeSec = 2.0, text = "First glass line"),
                LyricLine(timeSec = 8.0, text = "Second crystal verse"),
            ),
            isSynced = true,
            rawText = "[00:02.00] First glass line\n[00:08.00] Second crystal verse",
        )

        composeRule.setContent {
            CodaTheme(themeConfig = glassTheme, songAccent = brightPalette.accent) {
                TheaterViewContent(
                    playbackState = PlaybackUiState(
                        currentTrack = sampleTrack,
                        isPlaying = true,
                        positionMs = 3_000L,
                        durationMs = 215_000L,
                    ),
                    queueState = QueueUiState(currentTrack = sampleTrack),
                    lyricsDocument = syncedDoc,
                    lyricsLoading = false,
                    useSynthesizedWordTimings = true,
                    isLiked = true,
                    artworkPalette = brightPalette,
                    onClose = {},
                    onToggleLike = {},
                    onTogglePlayPause = {},
                    onPrevious = {},
                    onNext = {},
                    onSeekTo = {},
                    onSeekSeconds = {},
                    onToggleShuffle = {},
                    onCycleRepeat = {},
                    onPlayQueueTrack = {},
                    onPlayContextTrack = {},
                )
            }
        }

        composeRule.onNodeWithText("NOW PLAYING").assertIsDisplayed()
        composeRule.onNodeWithText("Obsidian Waves").assertIsDisplayed()
        composeRule.onNodeWithText("Midnight Glass").assertIsDisplayed()

        // Toggle inline lyrics over blurred backdrop
        composeRule.onNodeWithContentDescription("Lyrics").performClick()
        composeRule.onNodeWithText("LYRICS").assertIsDisplayed()
        composeRule.onNodeWithText("First").assertIsDisplayed()
    }

    @Test
    fun lyricsScreen_auraGlass_rendersAndAdjustsSyncOffset() {
        val syncedDoc = LyricsDocument(
            lines = listOf(LyricLine(timeSec = 4.0, text = "Refracted skyline")),
            isSynced = true,
            rawText = "[00:04.00] Refracted skyline",
        )
        var adjustedDelta = 0

        composeRule.setContent {
            CodaTheme(themeConfig = glassTheme, songAccent = brightPalette.accent) {
                LyricsScreenContent(
                    currentTrack = sampleTrack,
                    positionMs = 4_500L,
                    lyricsDocument = syncedDoc,
                    lyricsLoading = false,
                    useSynthesizedWordTimings = false,
                    onToggleSynthesizedWordTimings = {},
                    onSeekSeconds = {},
                    onSaveLrc = { _, _ -> },
                    onAdjustOffset = { _, delta -> adjustedDelta = delta },
                    artworkPalette = brightPalette,
                )
            }
        }

        composeRule.onNodeWithText("Refracted skyline").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Adjust lyric sync offset").performClick()
        composeRule.onNodeWithText("+0.5s").performClick()
        assertThat(adjustedDelta).isEqualTo(500)
    }

    @Test
    fun queueDrawer_auraGlass_rendersAndClearsQueue() {
        var clearedQueue = false

        composeRule.setContent {
            CodaTheme(themeConfig = glassTheme, songAccent = brightPalette.accent) {
                QueueDrawerContent(
                    queueState = QueueUiState(
                        currentTrack = sampleTrack,
                        userQueue = listOf(sampleTrack.copy(id = "q2", queueId = "qid-2", title = "Next Track")),
                    ),
                    isPlaying = true,
                    onPlayQueueTrack = {},
                    onPlayContextTrack = {},
                    onAddToQueue = {},
                    onReorderQueue = { _, _ -> },
                    onRemoveFromQueue = {},
                    onClearQueue = { clearedQueue = true },
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithText("Play Queue").assertIsDisplayed()
        composeRule.onNodeWithText("Next Track").assertIsDisplayed()
        composeRule.onNodeWithText("Clear").performClick()
        assertThat(clearedQueue).isTrue()
    }

    @Test
    @Config(sdk = [28], qualifiers = "w411dp-h891dp-xhdpi")
    fun equalizerModal_auraGlassApi28Fallback_rendersAndSelectsPreset() {
        var selectedPreset: EqualizerPreset? = null

        composeRule.setContent {
            CodaTheme(themeConfig = glassTheme, songAccent = brightPalette.accent) {
                EqualizerModalContent(
                    equalizerState = EqualizerState(enabled = true, preset = EqualizerPreset.CUSTOM),
                    onBandGainChange = { _, _ -> },
                    onSelectPreset = { selectedPreset = it },
                    onSetEnabled = {},
                    onReset = {},
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithText("Equalizer").assertIsDisplayed()
        composeRule.onNodeWithText(EqualizerPreset.ROCK.displayName)
            .performScrollTo()
            .performClick()
        assertThat(selectedPreset).isEqualTo(EqualizerPreset.ROCK)
    }
}
