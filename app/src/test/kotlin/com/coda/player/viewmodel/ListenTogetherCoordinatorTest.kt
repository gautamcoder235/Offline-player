package com.coda.player.viewmodel

import androidx.media3.common.util.UnstableApi
import com.coda.player.core.audio.PlaybackController
import com.coda.player.core.database.SettingsRepository
import com.coda.player.core.library.LibraryRepository
import com.coda.player.core.model.AppSettings
import com.coda.player.core.model.ListenTogetherRole
import com.coda.player.core.model.ListenTogetherStatePayload
import com.coda.player.core.model.OnlineTrackResult
import com.coda.player.core.model.PlaybackUiState
import com.coda.player.core.model.QueueUiState
import com.coda.player.core.model.SyncedTrackInfo
import com.coda.player.core.model.Track
import com.coda.player.core.online.OnlineSearchRepository
import com.coda.player.core.online.listentogether.ListenTogetherSessionManager
import com.coda.player.core.online.listentogether.ListenTogetherTransport
import com.coda.player.core.online.listentogether.TransportConnectionEvent
import com.coda.player.ui.player.MainDispatcherRule
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
@UnstableApi
class ListenTogetherCoordinatorTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeTransport : ListenTogetherTransport {
        override val connectionState = MutableStateFlow<TransportConnectionEvent>(TransportConnectionEvent.Disconnected)
        override val incomingPayloads = MutableSharedFlow<ByteArray>(extraBufferCapacity = 32)
        val publishedPayloads = mutableListOf<ByteArray>()

        override fun connect(topic: String, customBrokerUrl: String?) {
            connectionState.value = TransportConnectionEvent.Connected("wss://broker.emqx.io:8084/mqtt")
        }

        override fun publish(payload: ByteArray): Boolean {
            publishedPayloads.add(payload)
            return true
        }

        override fun disconnect() {
            connectionState.value = TransportConnectionEvent.Disconnected
        }
    }

    private fun createCoordinatorEnv(
        localTracks: List<Track> = emptyList(),
        nowMsProvider: () -> Long = { 10_000L },
    ): CoordinatorEnv {
        val playbackState = MutableStateFlow(PlaybackUiState())
        val queueState = MutableStateFlow(QueueUiState())
        val playbackController = mockk<PlaybackController>(relaxed = true) {
            every { this@mockk.playbackState } returns playbackState
            every { this@mockk.queueState } returns queueState
        }
        val libraryRepo = mockk<LibraryRepository>(relaxed = true) {
            every { tracks } returns MutableStateFlow(localTracks)
        }
        val onlineRepo = mockk<OnlineSearchRepository>(relaxed = true) {
            every { checkCachedStreamUrl(any<OnlineTrackResult>()) } returns null
        }
        val settingsRepo = mockk<SettingsRepository>(relaxed = true) {
            every { appSettings } returns MutableStateFlow(AppSettings())
        }
        val transport = FakeTransport()
        val sessionManager = ListenTogetherSessionManager(
            transport = transport,
            ioDispatcher = mainDispatcherRule.dispatcher,
            timeProviderMs = nowMsProvider,
        )
        val coordinator = ListenTogetherCoordinator(
            sessionManager = sessionManager,
            playbackController = playbackController,
            libraryRepository = libraryRepo,
            onlineSearchRepository = onlineRepo,
            settingsRepository = settingsRepo,
            ioDispatcher = mainDispatcherRule.dispatcher,
            mainDispatcher = mainDispatcherRule.dispatcher,
            timeProviderMs = nowMsProvider,
        )
        return CoordinatorEnv(
            coordinator = coordinator,
            sessionManager = sessionManager,
            transport = transport,
            playbackState = playbackState,
            queueState = queueState,
            playbackController = playbackController,
            onlineRepo = onlineRepo,
        )
    }

    private data class CoordinatorEnv(
        val coordinator: ListenTogetherCoordinator,
        val sessionManager: ListenTogetherSessionManager,
        val transport: FakeTransport,
        val playbackState: MutableStateFlow<PlaybackUiState>,
        val queueState: MutableStateFlow<QueueUiState>,
        val playbackController: PlaybackController,
        val onlineRepo: OnlineSearchRepository,
    )

    @Test
    fun hostRoom_broadcastsImmediateStateOnHostTransportWithoutGuestFeedbackLoop() = runTest {
        val env = createCoordinatorEnv()
        val track = Track(
            id = "lib_1",
            filePath = "/music/song.mp3",
            title = "Starlight",
            artist = "Muse",
            album = "Black Holes",
            durationSec = 240.0,
        )

        val code = env.coordinator.hostRoom()
        try {
            runCurrent()
            assertThat(code).startsWith("CODA-")
            assertThat(env.coordinator.uiState.value.role).isEqualTo(ListenTogetherRole.HOST)

            val initialCount = env.transport.publishedPayloads.size
            env.playbackState.value = PlaybackUiState(currentTrack = track, isPlaying = true, positionMs = 15_000L)
            runCurrent()
            assertThat(env.transport.publishedPayloads.size).isGreaterThan(initialCount)

            // Manual seek notification broadcasts immediately
            val beforeSeek = env.transport.publishedPayloads.size
            env.coordinator.notifyHostPlaybackChanged()
            assertThat(env.transport.publishedPayloads.size).isEqualTo(beforeSeek + 1)
        } finally {
            env.coordinator.leaveRoom()
            runCurrent()
        }
        assertThat(env.coordinator.uiState.value.role).isEqualTo(ListenTogetherRole.NONE)
    }

    @Test
    fun guestAppliesDriftCorrection_ignoresSmall_nudgesMedium_seeksLarge_andNeverRebroadcasts() = runTest {
        var nowMs = 10_000L
        val localTrack = Track(
            id = "lib_1",
            filePath = "/music/starlight.mp3",
            title = "Starlight",
            artist = "Muse",
            album = "Black Holes",
            durationSec = 240.0,
        )
        val env = createCoordinatorEnv(localTracks = listOf(localTrack), nowMsProvider = { nowMs })

        env.playbackState.value = PlaybackUiState(
            currentTrack = localTrack,
            isPlaying = true,
            positionMs = 30_000L,
            durationMs = 240_000L,
        )
        assertThat(env.coordinator.joinRoom("CODA-1234-ABCD")).isTrue()
        try {
            runCurrent()
            val publishedBeforeSync = env.transport.publishedPayloads.size

            // 1. Small drift (150ms): ignored, no seek and no speed nudge
            env.coordinator.applyIncomingHostState(
                ListenTogetherStatePayload(
                    seq = 1L,
                    hostId = "remote_host",
                    track = SyncedTrackInfo(title = "Starlight", artist = "Muse", durationMs = 240_000L),
                    isPlaying = true,
                    positionMs = 30_150L,
                    sentAtEpochMs = nowMs,
                ),
            )
            verify(exactly = 0) { env.playbackController.seekTo(any()) }
            verify(exactly = 0) { env.playbackController.setTransientSyncSpeed(any()) }

            // 2. Medium drift (+600ms behind host): nudges speed to 1.03x
            env.coordinator.applyIncomingHostState(
                ListenTogetherStatePayload(
                    seq = 2L,
                    hostId = "remote_host",
                    track = SyncedTrackInfo(title = "Starlight", artist = "Muse", durationMs = 240_000L),
                    isPlaying = true,
                    positionMs = 30_600L,
                    sentAtEpochMs = nowMs,
                ),
            )
            verify(exactly = 1) { env.playbackController.setTransientSyncSpeed(1.03f) }
            assertThat(env.coordinator.uiState.value.isSpeedNudging).isTrue()

            // 3. Large drift (> 1500ms): seeks to expectedPos and restores 1.0x speed
            env.coordinator.applyIncomingHostState(
                ListenTogetherStatePayload(
                    seq = 3L,
                    hostId = "remote_host",
                    track = SyncedTrackInfo(title = "Starlight", artist = "Muse", durationMs = 240_000L),
                    isPlaying = true,
                    positionMs = 45_000L,
                    sentAtEpochMs = nowMs,
                ),
            )
            verify(exactly = 1) { env.playbackController.seekTo(45_000L) }
            verify(exactly = 1) { env.playbackController.setTransientSyncSpeed(1.0f) }

            // Guest applying remote updates never emits StateSync back onto the bus
            assertThat(env.transport.publishedPayloads.size).isEqualTo(publishedBeforeSync)
        } finally {
            env.coordinator.leaveRoom()
            runCurrent()
        }
        verify(atLeast = 1) { env.playbackController.restorePersistedPlaybackSpeed() }
    }

    @Test
    fun guestResolvesUnownedOnlineTrackAndSeeksToExpectedPosition() = runTest {
        val nowMs = 20_000L
        val env = createCoordinatorEnv(localTracks = emptyList(), nowMsProvider = { nowMs })
        coEvery {
            env.onlineRepo.resolveFullStreamUrl(match { it.trackName == "Midnight City" })
        } returns Result.success("https://cdn.example.com/midnight_full.m4a")

        every { env.playbackController.playTrack(any(), any(), any(), any(), any()) } answers {
            val played = firstArg<Track>()
            val startPos = arg<Long>(3)
            env.playbackState.value = PlaybackUiState(
                currentTrack = played,
                isPlaying = true,
                isBuffering = false,
                positionMs = startPos,
                durationMs = 243_000L,
            )
        }

        assertThat(env.coordinator.joinRoom("CODA-9876-WXYZ")).isTrue()
        try {
            runCurrent()

            env.coordinator.applyIncomingHostState(
                ListenTogetherStatePayload(
                    seq = 10L,
                    hostId = "remote_host",
                    track = SyncedTrackInfo(
                        title = "Midnight City",
                        artist = "M83",
                        album = "Hurry Up",
                        onlineId = "991",
                        previewUrl = "https://audio-ssl.itunes.apple.com/preview_30s.m4a",
                        durationMs = 243_000L,
                    ),
                    isPlaying = true,
                    positionMs = 65_000L, // > 28s so resolves full stream first then seeks
                    sentAtEpochMs = nowMs,
                ),
            )
            runCurrent()

            coVerify(exactly = 1) {
                env.onlineRepo.resolveFullStreamUrl(match { it.trackName == "Midnight City" })
            }
            verify(exactly = 1) {
                env.playbackController.playTrack(
                    match { it.streamUrl == "https://cdn.example.com/midnight_full.m4a" },
                    any(),
                    ListenTogetherCoordinator.LISTEN_TOGETHER_PLAYLIST_ID,
                    65_000L,
                    true,
                )
            }
        } finally {
            env.coordinator.leaveRoom()
            runCurrent()
        }
    }
}
