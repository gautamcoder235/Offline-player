package com.coda.player.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.media3.common.util.UnstableApi
import com.coda.player.core.audio.PlaybackController
import com.coda.player.core.library.LibraryRepository
import com.coda.player.core.model.LyricLine
import com.coda.player.core.model.LyricsDocument
import com.coda.player.core.model.PlaybackUiState
import com.coda.player.core.model.Track
import com.coda.player.restoreLastTrackAndStartWidgetUpdater
import com.coda.player.ui.player.CodaShareHelper
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.io.FileOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
@UnstableApi
@RunWith(RobolectricTestRunner::class)
class StartupAndWidgetTest {

    private val sampleTracks = listOf(
        Track(
            id = "t1",
            filePath = "/music/one.mp3",
            title = "Track One",
            artist = "Artist One",
            album = "Album One",
            durationSec = 180.0,
        ),
        Track(
            id = "t2",
            filePath = "/music/two.mp3",
            title = "Track Two",
            artist = "Artist Two",
            album = "Album Two",
            durationSec = 200.0,
        ),
    )

    @Test
    fun restoreLastTrackAndStartWidgetUpdater_hydratesAndRestoresBeforeStartingUpdater() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val tracksFlow = MutableStateFlow<List<Track>>(emptyList())
        val playbackStateFlow = MutableStateFlow(PlaybackUiState())

        val libraryRepo = mockk<LibraryRepository>(relaxed = true) {
            every { tracks } returns tracksFlow
            coEvery { hydrateCache() } coAnswers {
                tracksFlow.value = sampleTracks
                sampleTracks
            }
        }
        val playbackController = mockk<PlaybackController>(relaxed = true) {
            every { playbackState } returns playbackStateFlow
            every { restoreLastTrackIfNeeded(sampleTracks) } answers {
                playbackStateFlow.value = PlaybackUiState(currentTrack = sampleTracks.last(), isPlaying = false)
            }
        }
        val widgetUpdater = mockk<CodaWidgetUpdater>(relaxed = true)

        restoreLastTrackAndStartWidgetUpdater(
            libraryRepository = libraryRepo,
            playbackController = playbackController,
            widgetUpdater = widgetUpdater,
            ioDispatcher = dispatcher,
            mainDispatcher = dispatcher,
        )

        coVerifyOrder {
            libraryRepo.hydrateCache()
            playbackController.restoreLastTrackIfNeeded(sampleTracks)
            widgetUpdater.start()
        }
        assertThat(playbackStateFlow.value.currentTrack?.id).isEqualTo("t2")
    }

    @Test
    fun performWidgetTransportAction_coldStartNextAndPrev_hydrateAndStartPlayback() = runTest {
        val context: Context = RuntimeEnvironment.getApplication()
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val tracksFlow = MutableStateFlow<List<Track>>(emptyList())
        val playbackStateFlow = MutableStateFlow(PlaybackUiState())

        val libraryRepo = mockk<LibraryRepository>(relaxed = true) {
            every { tracks } returns tracksFlow
            coEvery { hydrateCache() } coAnswers {
                tracksFlow.value = sampleTracks
                sampleTracks
            }
        }
        val controller = mockk<PlaybackController>(relaxed = true) {
            every { playbackState } returns playbackStateFlow
            every { playFreshRandom(sampleTracks) } returns sampleTracks.last()
        }
        val widgetUpdater = mockk<CodaWidgetUpdater>(relaxed = true)

        performWidgetTransportAction(
            context = context,
            controller = controller,
            libraryRepo = libraryRepo,
            widgetUpdater = widgetUpdater,
            command = WidgetTransportCommand.NEXT,
            ioDispatcher = dispatcher,
            mainDispatcher = dispatcher,
        )

        coVerify(exactly = 1) { libraryRepo.hydrateCache() }
        verify(exactly = 1) { controller.playFreshRandom(sampleTracks) }
        coVerify(exactly = 1) { widgetUpdater.syncNow() }

        // Cold-start Previous falls back to playing first hydrated track when no saved track exists
        tracksFlow.value = emptyList()
        performWidgetTransportAction(
            context = context,
            controller = controller,
            libraryRepo = libraryRepo,
            widgetUpdater = widgetUpdater,
            command = WidgetTransportCommand.PREVIOUS,
            ioDispatcher = dispatcher,
            mainDispatcher = dispatcher,
        )
        verify(exactly = 1) { controller.playTrack(sampleTracks.first(), sampleTracks) }
    }

    @Test
    fun performWidgetTransportAction_coldStartPlayRestoresAndShortcutsWork() = runTest {
        val context: Context = RuntimeEnvironment.getApplication()
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val tracksFlow = MutableStateFlow<List<Track>>(emptyList())
        val playbackStateFlow = MutableStateFlow(PlaybackUiState())

        val libraryRepo = mockk<LibraryRepository>(relaxed = true) {
            every { tracks } returns tracksFlow
            coEvery { hydrateCache() } coAnswers {
                tracksFlow.value = sampleTracks
                sampleTracks
            }
        }
        val controller = mockk<PlaybackController>(relaxed = true) {
            every { playbackState } returns playbackStateFlow
            every { playFreshRandom(sampleTracks) } returns sampleTracks.last()
            every { restoreLastTrackIfNeeded(sampleTracks) } answers {
                playbackStateFlow.value = PlaybackUiState(currentTrack = sampleTracks.last(), isPlaying = false)
            }
        }
        val widgetUpdater = mockk<CodaWidgetUpdater>(relaxed = true)

        // Cold-start Play restores last track and plays when restoreLastTrackIfNeeded populates currentTrack
        performWidgetTransportAction(
            context = context,
            controller = controller,
            libraryRepo = libraryRepo,
            widgetUpdater = widgetUpdater,
            command = WidgetTransportCommand.PLAY_PAUSE,
            ioDispatcher = dispatcher,
            mainDispatcher = dispatcher,
        )
        verify(exactly = 1) { controller.restoreLastTrackIfNeeded(sampleTracks) }
        verify(exactly = 1) { controller.play() }

        // Toggle Like & Shuffle All shortcuts
        performWidgetTransportAction(
            context = context,
            controller = controller,
            libraryRepo = libraryRepo,
            widgetUpdater = widgetUpdater,
            command = WidgetTransportCommand.TOGGLE_LIKE,
            ioDispatcher = dispatcher,
            mainDispatcher = dispatcher,
        )
        verify(exactly = 1) { controller.toggleCurrentTrackLike() }

        performWidgetTransportAction(
            context = context,
            controller = controller,
            libraryRepo = libraryRepo,
            widgetUpdater = widgetUpdater,
            command = WidgetTransportCommand.SHUFFLE_ALL,
            ioDispatcher = dispatcher,
            mainDispatcher = dispatcher,
        )
        verify(exactly = 1) { controller.toggleShuffle() }
        verify(exactly = 1) { controller.playFreshRandom(sampleTracks) }
    }

    @Test
    fun widgetArtworkCache_downscalesLargeFileTo256Px() {
        val context: Context = RuntimeEnvironment.getApplication()
        val sourceFile = File(context.cacheDir, "large_test_cover.png")
        val largeBitmap = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.MAGENTA)
        }
        FileOutputStream(sourceFile).use { fos ->
            largeBitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        largeBitmap.recycle()

        val cachedPath = CodaWidgetUpdater.resolveCachedArtworkPath(
            context = context,
            source = "file://${sourceFile.absolutePath}",
        )

        assertThat(cachedPath).isNotNull()
        val cachedFile = File(cachedPath!!)
        assertThat(cachedFile.exists()).isTrue()

        val decoded = BitmapFactory.decodeFile(cachedFile.absolutePath)
        assertThat(decoded).isNotNull()
        assertThat(maxOf(decoded.width, decoded.height)).isAtMost(CodaWidgetUpdater.MAX_WIDGET_ART_PX)
        decoded.recycle()
        sourceFile.delete()
        cachedFile.delete()
    }

    @Test
    fun codaShareHelper_buildsShareIntentsForOnlineTrackAndLyrics() {
        val context: Context = RuntimeEnvironment.getApplication()
        val onlineTrack = Track(
            id = "online_1",
            filePath = "",
            title = "Midnight City",
            artist = "M83",
            album = "Hurry Up",
            streamUrl = "https://cdn.example.com/midnight.m4a",
            isOnline = true,
        )

        val trackIntent = CodaShareHelper.buildShareTrackIntent(context, onlineTrack)
        assertThat(trackIntent.action).isEqualTo(Intent.ACTION_SEND)
        assertThat(trackIntent.type).isEqualTo("text/plain")
        assertThat(trackIntent.getStringExtra(Intent.EXTRA_TEXT)).contains("Midnight City — M83")
        assertThat(trackIntent.getStringExtra(Intent.EXTRA_TEXT)).contains("https://cdn.example.com/midnight.m4a")

        val lyricsDoc = LyricsDocument(
            isSynced = true,
            lines = listOf(
                LyricLine(1.0, "Waiting in a car"),
                LyricLine(5.0, "Waiting for a ride in the dark"),
            ),
            rawText = "[00:01.00]Waiting in a car",
        )
        val lyricsIntent = CodaShareHelper.buildShareLyricsIntent(onlineTrack, lyricsDoc)
        assertThat(lyricsIntent).isNotNull()
        assertThat(lyricsIntent!!.action).isEqualTo(Intent.ACTION_SEND)
        assertThat(lyricsIntent.getStringExtra(Intent.EXTRA_TEXT)).contains("Midnight City — M83")
        assertThat(lyricsIntent.getStringExtra(Intent.EXTRA_TEXT)).contains("Waiting in a car")
    }
}
