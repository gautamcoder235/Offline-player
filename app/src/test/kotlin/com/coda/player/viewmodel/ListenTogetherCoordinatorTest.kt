package com.coda.player.viewmodel

import androidx.media3.common.util.UnstableApi
import com.coda.player.core.audio.PlaybackController
import com.coda.player.core.database.SettingsRepository
import com.coda.player.core.library.LibraryRepository
import com.coda.player.core.model.AppSettings
import com.coda.player.core.model.ListenTogetherCommandAction
import com.coda.player.core.model.ListenTogetherReactionKind
import com.coda.player.core.model.ListenTogetherRole
import com.coda.player.core.model.ListenTogetherStatePayload
import com.coda.player.core.model.ListenTogetherWireMessage
import com.coda.player.core.model.OnlineTrackResult
import com.coda.player.core.model.PlaybackUiState
import com.coda.player.core.model.QueueUiState
import com.coda.player.core.model.SyncedQueueItem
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
import kotlinx.coroutines.launch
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

            // 2. Medium drift (+600ms behind host): nudges speed to 1.02x smoothly without seeking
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
            verify(exactly = 1) { env.playbackController.setTransientSyncSpeed(1.02f) }
            assertThat(env.coordinator.uiState.value.isSpeedNudging).isTrue()

            // 3. Explicit Host scrub (+14.4s jump): seeks to expectedPos and restores 1.0x speed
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

    @Test
    fun guestControlCommandsAddToRoomQueueAndNextTrackPrefetch_workCleanly() = runTest {
        val nowMs = 30_000L
        val env = createCoordinatorEnv(localTracks = emptyList(), nowMsProvider = { nowMs })
        coEvery {
            env.onlineRepo.resolveFullStreamUrl(match { it.trackName == "Next Horizon" })
        } returns Result.success("https://cdn.example.com/next_horizon.m4a")

        // 1. Host accepts guest control & shared queue addition
        env.coordinator.hostRoom()
        try {
            runCurrent()
            env.coordinator.setAllowGuestControl(true)
            runCurrent()

            env.coordinator.handleHostControlCommand(
                ListenTogetherWireMessage.ControlCommand(
                    peerId = "guest_1",
                    displayName = "Alex",
                    action = ListenTogetherCommandAction.PAUSE,
                    sentAtMs = nowMs,
                ),
            )
            verify(exactly = 1) { env.playbackController.pause() }

            env.coordinator.handleHostControlCommand(
                ListenTogetherWireMessage.ControlCommand(
                    peerId = "guest_1",
                    displayName = "Alex",
                    action = ListenTogetherCommandAction.ADD_TO_QUEUE,
                    queueItem = SyncedQueueItem(
                        title = "Next Horizon",
                        artist = "Metric",
                        onlineId = "next_99",
                        durationMs = 210_000L,
                    ),
                    sentAtMs = nowMs,
                ),
            )
            runCurrent()
            coVerify(atLeast = 1) {
                env.onlineRepo.resolveFullStreamUrl(match { it.trackName == "Next Horizon" })
            }
            verify(exactly = 1) {
                env.playbackController.enqueueAdd(match { it.singleOrNull()?.title == "Next Horizon" })
            }
        } finally {
            env.coordinator.leaveRoom()
            runCurrent()
        }

        // 2. Guest prefetches first upcoming queued track ~12s before current track ends
        val envGuest = createCoordinatorEnv(localTracks = emptyList(), nowMsProvider = { nowMs })
        coEvery {
            envGuest.onlineRepo.resolveFullStreamUrl(match { it.trackName == "Upcoming Anthem" })
        } returns Result.success("https://cdn.example.com/upcoming_anthem.m4a")

        val activeTrack = Track(
            id = "online_1",
            filePath = "",
            title = "Current Song",
            artist = "Artist",
            album = "Singles",
            durationSec = 180.0,
            isOnline = true,
            streamUrl = "https://cdn.example.com/current.m4a",
        )
        envGuest.playbackState.value = PlaybackUiState(
            currentTrack = activeTrack,
            isPlaying = true,
            isBuffering = false,
            positionMs = 100_000L,
            durationMs = 180_000L,
        )
        assertThat(envGuest.coordinator.joinRoom("CODA-PREF-1234")).isTrue()
        try {
            runCurrent()
            envGuest.coordinator.applyIncomingHostState(
                ListenTogetherStatePayload(
                    seq = 5L,
                    hostId = "remote_host",
                    track = SyncedTrackInfo(title = "Current Song", artist = "Artist", onlineId = "1", durationMs = 180_000L),
                    isPlaying = true,
                    positionMs = 100_000L,
                    sentAtEpochMs = nowMs,
                    queue = listOf(
                        SyncedQueueItem(
                            title = "Upcoming Anthem",
                            artist = "Stars",
                            onlineId = "up_77",
                            durationMs = 200_000L,
                        ),
                    ),
                ),
            )
            runCurrent()
            // Move into prefetch window (12s remaining)
            envGuest.playbackState.value = envGuest.playbackState.value.copy(positionMs = 168_000L)
            runCurrent()

            coVerify(exactly = 1) {
                envGuest.onlineRepo.resolveFullStreamUrl(match { it.trackName == "Upcoming Anthem" })
            }
        } finally {
            envGuest.coordinator.leaveRoom()
            runCurrent()
        }
    }

    @Test
    fun twoWayUnplayableTrackFeedback_notifiesGuestAndHostInsteadOfSilentFailure() = runTest {
        val nowMs = 40_000L
        val envGuest = createCoordinatorEnv(localTracks = emptyList(), nowMsProvider = { nowMs })
        val guestToasts = ArrayList<String>()
        val guestToastJob = launch { envGuest.coordinator.statusToastEvents.collect { guestToasts.add(it) } }
        coEvery {
            envGuest.onlineRepo.resolveFullStreamUrl(any())
        } returns Result.failure(RuntimeException("No match"))

        assertThat(envGuest.coordinator.joinRoom("CODA-UNAV-1234")).isTrue()
        try {
            runCurrent()
            envGuest.coordinator.applyIncomingHostState(
                ListenTogetherStatePayload(
                    seq = 1L,
                    hostId = "remote_host",
                    track = SyncedTrackInfo(
                        title = "AUD-20260101-WA0002.mp3",
                        artist = "Unknown Artist",
                        previewUrl = null,
                        durationMs = 95_000L,
                    ),
                    isPlaying = true,
                    positionMs = 5_000L,
                    sentAtEpochMs = nowMs,
                ),
            )
            runCurrent()

            assertThat(envGuest.coordinator.uiState.value.trackWarning?.trackTitle)
                .isEqualTo("AUD-20260101-WA0002.mp3")
            assertThat(guestToasts.any { it.contains("AUD-20260101-WA0002.mp3") }).isTrue()
            val publishedTrackUnavailable = envGuest.transport.publishedPayloads
                .mapNotNull { encrypted ->
                    val key = com.coda.player.core.online.listentogether.ListenTogetherCrypto
                        .deriveAesKey("CODA-UNAV-1234")
                    val topic = com.coda.player.core.online.listentogether.ListenTogetherCrypto
                        .deriveTopicId("CODA-UNAV-1234")
                        .toByteArray()
                    runCatching {
                        val raw = com.coda.player.core.online.listentogether.ListenTogetherCrypto
                            .decrypt(key, encrypted, topic)
                        kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
                            .decodeFromString<ListenTogetherWireMessage>(String(raw))
                    }.getOrNull()
                }
                .filterIsInstance<ListenTogetherWireMessage.TrackUnavailable>()
            assertThat(publishedTrackUnavailable).hasSize(1)
            assertThat(publishedTrackUnavailable.single().trackTitle).isEqualTo("AUD-20260101-WA0002.mp3")
        } finally {
            guestToastJob.cancel()
            envGuest.coordinator.leaveRoom()
            runCurrent()
        }

        // Host receiving TrackUnavailable from a guest surfaces toast & banner + warns on untagged local track
        val envHost = createCoordinatorEnv(localTracks = emptyList(), nowMsProvider = { nowMs })
        val hostToasts = ArrayList<String>()
        val hostToastJob = launch { envHost.coordinator.statusToastEvents.collect { hostToasts.add(it) } }
        coEvery {
            envHost.onlineRepo.resolveFullStreamUrl(any())
        } returns Result.failure(RuntimeException("No online stream"))

        val roomCode = envHost.coordinator.hostRoom()
        try {
            runCurrent()
            val key = com.coda.player.core.online.listentogether.ListenTogetherCrypto.deriveAesKey(roomCode)
            val topic = com.coda.player.core.online.listentogether.ListenTogetherCrypto.deriveTopicId(roomCode)
            val wireJson = kotlinx.serialization.json.Json.encodeToString(
                ListenTogetherWireMessage.serializer(),
                ListenTogetherWireMessage.TrackUnavailable(
                    peerId = "guest_99",
                    displayName = "Riya",
                    trackTitle = "Rare Demo.flac",
                    reason = "No local copy",
                    sentAtMs = nowMs,
                ),
            )
            val encrypted = com.coda.player.core.online.listentogether.ListenTogetherCrypto.encrypt(
                key = key,
                plaintext = wireJson.toByteArray(),
                aad = topic.toByteArray(),
            )
            envHost.transport.incomingPayloads.tryEmit(encrypted)
            runCurrent()
            assertThat(hostToasts.any { it.contains("Rare Demo.flac") && it.contains("Riya") }).isTrue()
            assertThat(envHost.coordinator.uiState.value.trackWarning?.listenerName).isEqualTo("Riya")

            // Host queueing an untagged local-only track also surfaces pre-flight warning
            val localOnly = Track(
                id = "loc_raw",
                filePath = "/storage/AUD-1234.mp3",
                title = "AUD-1234.mp3",
                artist = "Unknown Artist",
                album = "",
                durationSec = 60.0,
                isOnline = false,
            )
            assertThat(envHost.coordinator.addTrackToRoomQueue(localOnly)).isTrue()
            runCurrent()
            assertThat(hostToasts.any { it.contains("offline song") && it.contains("AUD-1234.mp3") }).isTrue()
        } finally {
            hostToastJob.cancel()
            envHost.coordinator.leaveRoom()
            runCurrent()
        }
    }

    @Test
    fun coordinator_playCommandSearchInstantPlayAndSkipFollowsMajorityVote() = runTest {
        var nowMs = 10_000L
        val localMidnight = Track(
            id = "loc_mid",
            filePath = "/music/midnight_local.mp3",
            title = "Midnight City",
            artist = "M83",
            album = "Hurry Up",
            durationSec = 244.0,
            isOnline = false,
        )
        val onlineHit = OnlineTrackResult(
            id = "yt_mid_99",
            trackName = "Midnight Rain",
            artistName = "Taylor",
            albumName = "Midnights",
            previewUrl = "https://cdn.example.com/midnight_rain.m4a",
            durationMs = 175_000L,
        )
        val envHost = createCoordinatorEnv(localTracks = listOf(localMidnight), nowMsProvider = { nowMs })
        coEvery {
            envHost.onlineRepo.search(query = "midnight", limit = 10)
        } returns Result.success(listOf(onlineHit))
        coEvery {
            envHost.onlineRepo.resolveFullStreamUrl(any())
        } returns Result.success("https://cdn.example.com/full_stream.m4a")

        val results = envHost.coordinator.searchSongsForRoom("midnight")
        assertThat(results).hasSize(2)
        assertThat(results.first().isLocal).isTrue()
        assertThat(results.first().title).isEqualTo("Midnight City")
        assertThat(results.last().isLocal).isFalse()
        assertThat(results.last().onlineTrack?.id).isEqualTo("yt_mid_99")

        val roomCode = envHost.coordinator.hostRoom()
        try {
            runCurrent()
            // Host instant-playing an online track via /play calls playTrack & logs chat event
            assertThat(envHost.coordinator.playOnlineTrackForRoom(onlineHit)).isTrue()
            runCurrent()
            verify(exactly = 1) {
                envHost.playbackController.playTrack(
                    match { it.title == "Midnight Rain" && it.isOnline },
                    contextQueue = null,
                    sourcePlaylistId = ListenTogetherCoordinator.LISTEN_TOGETHER_PLAYLIST_ID,
                    startPositionMs = 0L,
                    autoPlay = true,
                )
            }
            assertThat(
                envHost.coordinator.uiState.value.reactions.any {
                    it.kind == ListenTogetherReactionKind.SYSTEM_TRACK &&
                        it.message.contains("Midnight Rain")
                },
            ).isTrue()

            // Inject 2 guests so active listener count = 3 (majority threshold = 2)
            val key = com.coda.player.core.online.listentogether.ListenTogetherCrypto.deriveAesKey(roomCode)
            val topic = com.coda.player.core.online.listentogether.ListenTogetherCrypto.deriveTopicId(roomCode)
            suspend fun sendEncrypted(msg: ListenTogetherWireMessage) {
                val json = kotlinx.serialization.json.Json.encodeToString(ListenTogetherWireMessage.serializer(), msg)
                envHost.transport.incomingPayloads.tryEmit(
                    com.coda.player.core.online.listentogether.ListenTogetherCrypto.encrypt(
                        key = key,
                        plaintext = json.toByteArray(),
                        aad = topic.toByteArray(),
                    ),
                )
                runCurrent()
            }
            sendEncrypted(ListenTogetherWireMessage.Join(peerId = "g1", displayName = "Alex", sentAtMs = nowMs))
            sendEncrypted(ListenTogetherWireMessage.Join(peerId = "g2", displayName = "Sam", sentAtMs = nowMs))

            // 1st guest /skip vote (1/3) must NOT skip yet; Host's 2nd vote (2/3 -> >50%) skips
            sendEncrypted(ListenTogetherWireMessage.VoteSkip(peerId = "g1", displayName = "Alex", sentAtMs = nowMs))
            verify(exactly = 0) { envHost.playbackController.next() }
            assertThat(envHost.coordinator.voteSkip()).isTrue()
            runCurrent()
            verify(exactly = 1) { envHost.playbackController.next() }

            // Guest PLAY_TRACK obeys allowGuestControl
            val playCmd = ListenTogetherWireMessage.ControlCommand(
                peerId = "g1",
                displayName = "Alex",
                action = ListenTogetherCommandAction.PLAY_TRACK,
                queueItem = SyncedQueueItem(
                    onlineId = "yt_guest_play",
                    title = "Guest Choice",
                    artist = "Artist",
                    previewUrl = "https://cdn.example.com/guest.m4a",
                    durationMs = 180_000L,
                ),
                sentAtMs = nowMs,
            )
            sendEncrypted(playCmd)
            verify(exactly = 0) {
                envHost.playbackController.playTrack(
                    match { it.title == "Guest Choice" },
                    any(),
                    any(),
                    any(),
                    any(),
                )
            }
            envHost.coordinator.setAllowGuestControl(true)
            sendEncrypted(playCmd)
            verify(exactly = 1) {
                envHost.playbackController.playTrack(
                    match { it.title == "Guest Choice" && it.isOnline },
                    contextQueue = null,
                    sourcePlaylistId = ListenTogetherCoordinator.LISTEN_TOGETHER_PLAYLIST_ID,
                    startPositionMs = 0L,
                    autoPlay = true,
                )
            }
        } finally {
            envHost.coordinator.leaveRoom()
            runCurrent()
        }
    }

    @Test
    fun guestDoesNotRepeatedlySeekResetWhileBufferingAndCancelsStaleTransitionOnBounceBack() = runTest {
        val nowMs = 50_000L
        val trackA = Track(
            id = "lib_a",
            filePath = "/music/a.mp3",
            title = "Track Alpha",
            artist = "Band A",
            album = "Album",
            durationSec = 200.0,
        )
        val env = createCoordinatorEnv(localTracks = listOf(trackA), nowMsProvider = { nowMs })
        // Slow online resolution for Track Beta so we can bounce back to Track Alpha mid-flight
        val deferredGate = kotlinx.coroutines.CompletableDeferred<Result<String>>()
        coEvery {
            env.onlineRepo.resolveFullStreamUrl(match { it.trackName == "Track Beta" })
        } coAnswers { deferredGate.await() }

        env.playbackState.value = PlaybackUiState(
            currentTrack = trackA,
            isPlaying = true,
            isBuffering = true,
            positionMs = 1_000L,
            durationMs = 200_000L,
        )
        assertThat(env.coordinator.joinRoom("CODA-BUFF-5678")).isTrue()
        try {
            runCurrent()

            // While Guest is actively buffering Track Alpha, moderate drift (2.5s) must NOT seek-reset
            env.coordinator.applyIncomingHostState(
                ListenTogetherStatePayload(
                    seq = 1L,
                    hostId = "remote_host",
                    track = SyncedTrackInfo(title = "Track Alpha", artist = "Band A", durationMs = 200_000L),
                    isPlaying = true,
                    positionMs = 3_500L,
                    sentAtEpochMs = nowMs,
                ),
            )
            verify(exactly = 0) { env.playbackController.seekTo(any()) }

            // Once buffering finishes, observeGuestPostBufferSync catches up smoothly via 1.02x nudge without re-seeking
            env.playbackState.value = env.playbackState.value.copy(isBuffering = false)
            runCurrent()
            verify(exactly = 0) { env.playbackController.seekTo(any()) }
            verify(atLeast = 1) { env.playbackController.setTransientSyncSpeed(1.02f) }

            // Host switches to Track Beta (async resolve in-flight), then bounces back to Track Alpha
            env.coordinator.applyIncomingHostState(
                ListenTogetherStatePayload(
                    seq = 2L,
                    hostId = "remote_host",
                    track = SyncedTrackInfo(title = "Track Beta", artist = "Band B", durationMs = 180_000L),
                    isPlaying = true,
                    positionMs = 500L,
                    sentAtEpochMs = nowMs,
                ),
            )
            runCurrent()
            env.coordinator.applyIncomingHostState(
                ListenTogetherStatePayload(
                    seq = 3L,
                    hostId = "remote_host",
                    track = SyncedTrackInfo(title = "Track Alpha", artist = "Band A", durationMs = 200_000L),
                    isPlaying = true,
                    positionMs = 10_000L,
                    sentAtEpochMs = nowMs,
                ),
            )
            deferredGate.complete(Result.success("https://cdn.example.com/beta.m4a"))
            runCurrent()

            // Stale Beta transition was cancelled; Track Alpha caught up instead
            verify(exactly = 0) {
                env.playbackController.playTrack(
                    match { it.title == "Track Beta" },
                    any(),
                    any(),
                    any(),
                    any(),
                )
            }
            verify(atLeast = 1) { env.playbackController.seekTo(10_000L) }
        } finally {
            if (!deferredGate.isCompleted) {
                deferredGate.complete(Result.failure(RuntimeException("cancelled")))
            }
            env.coordinator.leaveRoom()
            runCurrent()
        }
    }

    @Test
    fun keepaliveHeartbeatsEvery5sDoNotStutterSeekOnModerateOrSingleSpikeDrift() = runTest {
        var nowMs = 100_000L
        val track = Track(
            id = "lib_keepalive",
            filePath = "/music/keepalive.mp3",
            title = "Smooth Flow",
            artist = "Band",
            album = "Album",
            durationSec = 240.0,
        )
        val env = createCoordinatorEnv(localTracks = listOf(track), nowMsProvider = { nowMs })
        env.playbackState.value = PlaybackUiState(
            currentTrack = track,
            isPlaying = true,
            positionMs = 20_000L,
            durationMs = 240_000L,
        )
        assertThat(env.coordinator.joinRoom("CODA-KEEP-1111")).isTrue()
        try {
            runCurrent()

            // Simulate 3 successive 5s keepalive heartbeats with 1.8s drift (within 500..3500ms)
            for (step in 1L..3L) {
                nowMs += 5_000L
                val guestPos = 20_000L + step * 5_000L
                env.playbackState.value = env.playbackState.value.copy(positionMs = guestPos)
                env.coordinator.applyIncomingHostState(
                    ListenTogetherStatePayload(
                        seq = step,
                        hostId = "remote_host",
                        track = SyncedTrackInfo(title = "Smooth Flow", artist = "Band", durationMs = 240_000L),
                        isPlaying = true,
                        positionMs = guestPos + 1_800L,
                        sentAtEpochMs = nowMs,
                        isKeepalive = true,
                    ),
                )
            }
            verify(exactly = 0) { env.playbackController.seekTo(any()) }
            verify(atLeast = 1) { env.playbackController.setTransientSyncSpeed(1.02f) }

            // Single noisy keepalive spike (+3.8s > 3.5s) nudges instead of seeking immediately
            nowMs += 5_000L
            env.playbackState.value = env.playbackState.value.copy(positionMs = 40_000L)
            env.coordinator.applyIncomingHostState(
                ListenTogetherStatePayload(
                    seq = 4L,
                    hostId = "remote_host",
                    track = SyncedTrackInfo(title = "Smooth Flow", artist = "Band", durationMs = 240_000L),
                    isPlaying = true,
                    positionMs = 43_800L,
                    sentAtEpochMs = nowMs,
                    isKeepalive = true,
                ),
            )
            verify(exactly = 0) { env.playbackController.seekTo(any()) }

            // 2nd consecutive heartbeat still >3.5s confirms sustained macro desync -> seeks cleanly
            nowMs += 5_000L
            env.playbackState.value = env.playbackState.value.copy(positionMs = 45_000L)
            env.coordinator.applyIncomingHostState(
                ListenTogetherStatePayload(
                    seq = 5L,
                    hostId = "remote_host",
                    track = SyncedTrackInfo(title = "Smooth Flow", artist = "Band", durationMs = 240_000L),
                    isPlaying = true,
                    positionMs = 48_800L,
                    sentAtEpochMs = nowMs,
                    isKeepalive = true,
                ),
            )
            verify(exactly = 1) { env.playbackController.seekTo(48_800L) }
        } finally {
            env.coordinator.leaveRoom()
            runCurrent()
        }
    }

    @Test
    fun guestSyncsLiveUserQueueAndContextQueueWhileOnSameTrack_andRelaysSongSelectionWithContext() = runTest {
        val nowMs = 70_000L
        val trackA = Track(
            id = "lib_q_a",
            filePath = "/music/qa.mp3",
            title = "Song A",
            artist = "Artist A",
            album = "Album",
            durationSec = 200.0,
        )
        val env = createCoordinatorEnv(localTracks = listOf(trackA), nowMsProvider = { nowMs })
        env.playbackState.value = PlaybackUiState(
            currentTrack = trackA,
            isPlaying = true,
            positionMs = 15_000L,
            durationMs = 200_000L,
        )
        assertThat(env.coordinator.joinRoom("CODA-QUEU-7777")).isTrue()
        try {
            runCurrent()

            // While still on Song A, Host updates queue -> Guest syncs userQueue & contextQueue live
            val syncedQueuePayload = listOf(
                SyncedQueueItem(
                    onlineId = "yt_q1",
                    title = "Queued Hit",
                    artist = "DJ",
                    durationMs = 180_000L,
                    isUserQueued = true,
                ),
                SyncedQueueItem(
                    onlineId = "yt_ctx1",
                    title = "Next From Mix",
                    artist = "Producer",
                    durationMs = 210_000L,
                    isUserQueued = false,
                ),
            )
            val syncState1 = ListenTogetherStatePayload(
                seq = 1L,
                hostId = "remote_host",
                track = SyncedTrackInfo(title = "Song A", artist = "Artist A", durationMs = 200_000L),
                isPlaying = true,
                positionMs = 15_100L,
                sentAtEpochMs = nowMs,
                allowGuestControl = false,
                queue = syncedQueuePayload,
            )
            env.coordinator.applyIncomingHostState(syncState1)
            verify(exactly = 1) {
                env.playbackController.replaceSyncedQueues(
                    activeTrack = trackA,
                    userQueue = match { it.map { t -> t.title } == listOf("Queued Hit") },
                    contextQueue = match { it.map { t -> t.title } == listOf("Song A", "Next From Mix") },
                )
            }

            // Repeating same queue in heartbeat does not re-trigger replaceSyncedQueues
            env.coordinator.applyIncomingHostState(syncState1.copy(seq = 2L, isKeepalive = true))
            verify(exactly = 1) { env.playbackController.replaceSyncedQueues(any(), any(), any()) }

            // In Host-only mode, Guest trying to play another track is blocked & never plays locally
            val trackB = OnlineTrackResult(
                id = "yt_b",
                trackName = "Track B",
                artistName = "Singer B",
                albumName = "Album B",
                previewUrl = "https://cdn.example.com/b.m4a",
                durationMs = 190_000L,
            )
            assertThat(env.coordinator.playOnlineTrackForRoom(trackB)).isFalse()

            // Enable Guest Control via encrypted StateSync (mirrors real Host -> Guest MQTT update)
            val key = com.coda.player.core.online.listentogether.ListenTogetherCrypto.deriveAesKey("CODA-QUEU-7777")
            val topic = com.coda.player.core.online.listentogether.ListenTogetherCrypto.deriveTopicId("CODA-QUEU-7777").toByteArray()
            val syncJson = kotlinx.serialization.json.Json.encodeToString(
                ListenTogetherWireMessage.serializer(),
                ListenTogetherWireMessage.StateSync(syncState1.copy(seq = 3L, allowGuestControl = true)),
            )
            env.transport.incomingPayloads.tryEmit(
                com.coda.player.core.online.listentogether.ListenTogetherCrypto.encrypt(
                    key = key,
                    plaintext = syncJson.toByteArray(),
                    aad = topic,
                ),
            )
            runCurrent()
            assertThat(env.coordinator.uiState.value.allowGuestControl).isTrue()
            val trackC = OnlineTrackResult(
                id = "yt_c",
                trackName = "Track C",
                artistName = "Singer C",
                albumName = "Album C",
                previewUrl = "https://cdn.example.com/c.m4a",
                durationMs = 200_000L,
            )
            val beforePub = env.transport.publishedPayloads.size
            val domainB = with(PlayerViewModel.Companion) { trackB.toDomainTrack() }
            val domainC = with(PlayerViewModel.Companion) { trackC.toDomainTrack() }
            assertThat(env.coordinator.playTrackForRoom(domainB, listOf(domainB, domainC))).isTrue()
            assertThat(env.transport.publishedPayloads.size).isEqualTo(beforePub + 1)

            // Verify Host decodes and starts Track B with full 2-track contextQueue
            val hostEnv = createCoordinatorEnv(localTracks = emptyList(), nowMsProvider = { nowMs })
            coEvery {
                hostEnv.onlineRepo.resolveFullStreamUrl(any())
            } returns Result.success("https://cdn.example.com/full_b.m4a")
            hostEnv.coordinator.hostRoom()
            try {
                runCurrent()
                hostEnv.coordinator.setAllowGuestControl(true)
                runCurrent()
                hostEnv.coordinator.handleHostControlCommand(
                    ListenTogetherWireMessage.ControlCommand(
                        peerId = "g1",
                        displayName = "Alex",
                        action = ListenTogetherCommandAction.PLAY_TRACK,
                        queueItem = SyncedQueueItem(
                            onlineId = "yt_b",
                            title = "Track B",
                            artist = "Singer B",
                            previewUrl = "https://cdn.example.com/b.m4a",
                            durationMs = 190_000L,
                        ),
                        contextQueue = listOf(
                            SyncedQueueItem(
                                onlineId = "yt_b",
                                title = "Track B",
                                artist = "Singer B",
                                previewUrl = "https://cdn.example.com/b.m4a",
                                durationMs = 190_000L,
                            ),
                            SyncedQueueItem(
                                onlineId = "yt_c",
                                title = "Track C",
                                artist = "Singer C",
                                previewUrl = "https://cdn.example.com/c.m4a",
                                durationMs = 200_000L,
                            ),
                        ),
                        sentAtMs = nowMs,
                    ),
                )
                runCurrent()
                verify(exactly = 1) {
                    hostEnv.playbackController.playTrack(
                        match { it.title == "Track B" && it.isOnline },
                        contextQueue = match { it?.map { t -> t.title } == listOf("Track B", "Track C") },
                        sourcePlaylistId = ListenTogetherCoordinator.LISTEN_TOGETHER_PLAYLIST_ID,
                        startPositionMs = 0L,
                        autoPlay = true,
                    )
                }
            } finally {
                hostEnv.coordinator.leaveRoom()
                runCurrent()
            }
        } finally {
            env.coordinator.leaveRoom()
            runCurrent()
        }
    }
}
