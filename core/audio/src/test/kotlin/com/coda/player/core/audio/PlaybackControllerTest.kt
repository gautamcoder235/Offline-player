package com.coda.player.core.audio

import androidx.media3.common.util.UnstableApi
import com.coda.player.core.audio.engine.AudioOutputManager
import com.coda.player.core.audio.engine.DeckPlaybackSnapshot
import com.coda.player.core.audio.engine.DualDeckAudioEngine
import com.coda.player.core.audio.queue.QueueManager
import com.coda.player.core.audio.smart.SmartPlaybackMonitor
import com.coda.player.core.database.SettingsRepository
import com.coda.player.core.database.dao.LikedTracksDao
import com.coda.player.core.database.dao.PlayHistoryDao
import com.coda.player.core.model.EqualizerPreset
import com.coda.player.core.model.EqualizerState
import com.coda.player.core.model.PlaybackPreferences
import com.coda.player.core.model.RepeatMode
import com.coda.player.core.model.SmartPlaybackSettings
import com.coda.player.core.model.SmartPlaybackStatus
import com.coda.player.core.model.Track
import com.coda.player.core.model.VisualizerFrame
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
@UnstableApi
class PlaybackControllerTest {

    private fun track(id: String): Track = Track(
        id = id,
        filePath = "/music/$id.mp3",
        title = "Title $id",
        artist = "Artist $id",
        album = "Album",
        durationSec = 180.0,
        replayGainDb = -3.0,
    )

    @Test
    fun `coordinates transport, EQ, repeat, shuffle, and likes`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val snapshotFlow = MutableStateFlow(DeckPlaybackSnapshot())
        val visFlow = MutableStateFlow(VisualizerFrame())
        val bassFlow = MutableStateFlow(0f)

        val engine = mockk<DualDeckAudioEngine>(relaxed = true) {
            every { snapshot } returns snapshotFlow
            every { visualizerFrame } returns visFlow
            every { bassEnergy } returns bassFlow
            every { hasLoadedMedia() } returns true
        }
        val settingsRepo = mockk<SettingsRepository>(relaxed = true) {
            every { playbackPreferences } returns MutableStateFlow(PlaybackPreferences())
            every { equalizerState } returns MutableStateFlow(EqualizerState())
            every { smartPlaybackSettings } returns MutableStateFlow(SmartPlaybackSettings())
        }
        val playHistoryDao = mockk<PlayHistoryDao>(relaxed = true)
        val likedTracksDao = mockk<LikedTracksDao>(relaxed = true) {
            every { observeLikedTrackIds() } returns MutableStateFlow(listOf("t1"))
            coEvery { toggleLike(any(), any()) } returns true
        }
        val smartMonitor = mockk<SmartPlaybackMonitor>(relaxed = true) {
            every { status } returns MutableStateFlow(SmartPlaybackStatus())
            every { currentSettings() } returns SmartPlaybackSettings()
        }
        val outputManager = mockk<AudioOutputManager>(relaxed = true) {
            every { audioDevices } returns MutableStateFlow(emptyList())
            every { activeDeviceId } returns MutableStateFlow(null)
        }

        val controller = PlaybackController(
            context = null,
            engine = engine,
            queueManager = QueueManager(),
            settingsRepository = settingsRepo,
            playHistoryDao = playHistoryDao,
            likedTracksDao = likedTracksDao,
            smartPlaybackMonitor = smartMonitor,
            audioOutputManager = outputManager,
            mainDispatcher = dispatcher,
            ioDispatcher = dispatcher,
            startServiceAutomatically = false,
        )
        runCurrent()

        val tracks = listOf(track("t1"), track("t2"), track("t3"))
        controller.playTrack(tracks[0], tracks)
        runCurrent()

        verify { engine.loadAndPlay("t1", "/music/t1.mp3", -3.0, 0L, any()) }
        assertThat(controller.playbackState.value.currentTrack?.id).isEqualTo("t1")
        assertThat(controller.isCurrentTrackLiked.value).isTrue()

        controller.next()
        runCurrent()
        assertThat(controller.playbackState.value.currentTrack?.id).isEqualTo("t2")

        controller.setEqualizerBandGain(0, 6.5f)
        runCurrent()
        assertThat(controller.equalizerState.value.preset).isEqualTo(EqualizerPreset.CUSTOM)
        assertThat(controller.equalizerState.value.bandGainsDb.first()).isEqualTo(6.5f)

        controller.cycleRepeat()
        runCurrent()
        assertThat(controller.playbackState.value.repeatMode).isEqualTo(RepeatMode.ALL)

        controller.toggleShuffle()
        runCurrent()
        assertThat(controller.playbackState.value.isShuffle).isTrue()

        controller.toggleCurrentTrackLike()
        runCurrent()
        coVerify { likedTracksDao.toggleLike("t2", any()) }

        controller.setRepeatMode(RepeatMode.ONE)
        runCurrent()
        assertThat(controller.playbackState.value.repeatMode).isEqualTo(RepeatMode.ONE)

        controller.setPlaybackSpeed(1.25f)
        controller.setAlbumAwareCrossfade(false)
        runCurrent()
        verify { engine.setPlaybackSpeed(1.25f) }
        assertThat(controller.playbackState.value.playbackSpeed).isEqualTo(1.25f)
        assertThat(controller.playbackState.value.albumAwareCrossfade).isFalse()

        controller.sleepTimerController.dispose()
    }

    @Test
    fun `restoreLastTrackIfNeeded restores track and position without auto-playing`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val snapshotFlow = MutableStateFlow(DeckPlaybackSnapshot())
        val visFlow = MutableStateFlow(VisualizerFrame())
        val bassFlow = MutableStateFlow(0f)

        val engine = mockk<DualDeckAudioEngine>(relaxed = true) {
            every { snapshot } returns snapshotFlow
            every { visualizerFrame } returns visFlow
            every { bassEnergy } returns bassFlow
            every { hasLoadedMedia() } returns false
        }
        val settingsRepo = mockk<SettingsRepository>(relaxed = true) {
            every { playbackPreferences } returns MutableStateFlow(
                PlaybackPreferences(lastTrackId = "t2", lastPositionMs = 42_000L),
            )
            every { equalizerState } returns MutableStateFlow(EqualizerState())
            every { smartPlaybackSettings } returns MutableStateFlow(SmartPlaybackSettings())
        }
        val playHistoryDao = mockk<PlayHistoryDao>(relaxed = true)
        val likedTracksDao = mockk<LikedTracksDao>(relaxed = true) {
            every { observeLikedTrackIds() } returns MutableStateFlow(emptyList())
        }
        val smartMonitor = mockk<SmartPlaybackMonitor>(relaxed = true) {
            every { status } returns MutableStateFlow(SmartPlaybackStatus())
            every { currentSettings() } returns SmartPlaybackSettings()
        }
        val outputManager = mockk<AudioOutputManager>(relaxed = true) {
            every { audioDevices } returns MutableStateFlow(emptyList())
            every { activeDeviceId } returns MutableStateFlow(null)
        }

        val controller = PlaybackController(
            context = null,
            engine = engine,
            queueManager = QueueManager(),
            settingsRepository = settingsRepo,
            playHistoryDao = playHistoryDao,
            likedTracksDao = likedTracksDao,
            smartPlaybackMonitor = smartMonitor,
            audioOutputManager = outputManager,
            mainDispatcher = dispatcher,
            ioDispatcher = dispatcher,
            startServiceAutomatically = false,
        )
        runCurrent()

        val tracks = listOf(track("t1"), track("t2"))
        controller.restoreLastTrackIfNeeded(tracks)
        runCurrent()

        assertThat(controller.playbackState.value.currentTrack?.id).isEqualTo("t2")
        assertThat(controller.playbackState.value.positionMs).isEqualTo(42_000L)
        assertThat(controller.playbackState.value.isPlaying).isFalse()
        verify(exactly = 0) { engine.loadAndPlay(any(), any(), any(), any(), any()) }

        controller.play()
        runCurrent()
        verify { engine.loadAndPlay("t2", "/music/t2.mp3", -3.0, 42_000L, any()) }

        controller.sleepTimerController.dispose()
    }

    @Test
    fun `shouldBypassCrossfadeForNextTrack is true for consecutive same-album tracks without shuffle or user queue`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val engine = mockk<DualDeckAudioEngine>(relaxed = true) {
            every { snapshot } returns MutableStateFlow(DeckPlaybackSnapshot())
            every { visualizerFrame } returns MutableStateFlow(VisualizerFrame())
            every { bassEnergy } returns MutableStateFlow(0f)
        }
        val settingsRepo = mockk<SettingsRepository>(relaxed = true) {
            every { playbackPreferences } returns MutableStateFlow(PlaybackPreferences(albumAwareCrossfade = true))
            every { equalizerState } returns MutableStateFlow(EqualizerState())
            every { smartPlaybackSettings } returns MutableStateFlow(SmartPlaybackSettings())
        }
        val controller = PlaybackController(
            context = null,
            engine = engine,
            queueManager = QueueManager(),
            settingsRepository = settingsRepo,
            playHistoryDao = mockk(relaxed = true),
            likedTracksDao = mockk(relaxed = true) {
                every { observeLikedTrackIds() } returns MutableStateFlow(emptyList())
            },
            smartPlaybackMonitor = mockk(relaxed = true) {
                every { status } returns MutableStateFlow(SmartPlaybackStatus())
                every { currentSettings() } returns SmartPlaybackSettings()
            },
            audioOutputManager = mockk(relaxed = true) {
                every { audioDevices } returns MutableStateFlow(emptyList())
                every { activeDeviceId } returns MutableStateFlow(null)
            },
            mainDispatcher = dispatcher,
            ioDispatcher = dispatcher,
            startServiceAutomatically = false,
        )
        runCurrent()

        val albumA1 = track("a1").copy(album = "Random Access Memories", albumArtist = "Daft Punk")
        val albumA2 = track("a2").copy(album = "Random Access Memories", albumArtist = "Daft Punk")
        val albumB1 = track("b1").copy(album = "Cross", albumArtist = "Justice")

        controller.playTrack(albumA1, listOf(albumA1, albumA2, albumB1))
        runCurrent()
        assertThat(controller.shouldBypassCrossfadeForNextTrack()).isTrue()

        // Different next album -> crossfade active
        controller.next()
        runCurrent()
        assertThat(controller.shouldBypassCrossfadeForNextTrack()).isFalse()

        // User queue item overrides gapless album flow
        controller.playTrack(albumA1, listOf(albumA1, albumA2))
        controller.enqueueNext(listOf(albumB1))
        runCurrent()
        assertThat(controller.shouldBypassCrossfadeForNextTrack()).isFalse()

        controller.sleepTimerController.dispose()
    }
}
