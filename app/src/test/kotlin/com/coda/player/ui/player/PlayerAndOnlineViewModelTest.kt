package com.coda.player.ui.player

import androidx.media3.common.util.UnstableApi
import com.coda.player.core.audio.PlaybackController
import com.coda.player.core.audio.engine.AudioOutputManager
import com.coda.player.core.audio.smart.SmartPlaybackMonitor
import com.coda.player.core.audio.timer.SleepTimerController
import com.coda.player.core.audio.timer.SleepTimerState
import com.coda.player.core.database.SettingsRepository
import com.coda.player.core.library.LibraryRepository
import com.coda.player.core.library.PlaylistRepository
import com.coda.player.core.model.AccentPreset
import com.coda.player.core.model.AppSettings
import com.coda.player.core.model.AudioOutputDevice
import com.coda.player.core.model.DownloadTaskState
import com.coda.player.core.model.EqualizerState
import com.coda.player.core.model.ListenTogetherRole
import com.coda.player.core.model.ListenTogetherUiState
import com.coda.player.core.model.LyricLine
import com.coda.player.core.model.LyricsDocument
import com.coda.player.core.model.OnlineTrackResult
import com.coda.player.core.model.PlaybackUiState
import com.coda.player.core.model.Playlist
import com.coda.player.core.model.QueueUiState
import com.coda.player.core.model.SmartPlaybackSettings
import com.coda.player.core.model.SmartPlaybackStatus
import com.coda.player.core.model.ThemeAppearance
import com.coda.player.core.model.ThemeConfig
import com.coda.player.core.model.Track
import com.coda.player.core.model.UpdateCheckResult
import com.coda.player.core.model.UpdateStatus
import com.coda.player.core.model.VisualizerFrame
import com.coda.player.core.online.AppUpdateRepository
import com.coda.player.core.online.DownloadCompletionEvent
import com.coda.player.core.online.DownloaderRepository
import com.coda.player.core.online.LyricsRepository
import com.coda.player.core.online.OnlineSearchRepository
import com.coda.player.viewmodel.ListenTogetherCoordinator
import com.coda.player.viewmodel.OnlineAndSettingsViewModel
import com.coda.player.viewmodel.PlayerViewModel
import com.coda.player.viewmodel.PlayerViewModel.Companion.toDomainTrack
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    val dispatcher: TestDispatcher = StandardTestDispatcher(),
) : TestWatcher() {
    override fun starting(description: Description) {
        Dispatchers.setMain(dispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@UnstableApi
class PlayerAndOnlineViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun createMockPlayerEnv(): PlayerEnv {
        val playbackState = MutableStateFlow(PlaybackUiState())
        val queueState = MutableStateFlow(QueueUiState())
        val visualizerFrame = MutableStateFlow(VisualizerFrame())
        val bassEnergy = MutableStateFlow(0f)
        val smartStatus = MutableStateFlow(SmartPlaybackStatus())
        val audioDevices = MutableStateFlow<List<AudioOutputDevice>>(emptyList())
        val eqState = MutableStateFlow(EqualizerState())
        val sleepState = MutableStateFlow(SleepTimerState())
        val sleepController = mockk<SleepTimerController>(relaxed = true) {
            every { state } returns sleepState
        }

        val playbackController = mockk<PlaybackController>(relaxed = true) {
            every { this@mockk.playbackState } returns playbackState
            every { this@mockk.queueState } returns queueState
            every { this@mockk.visualizerFrame } returns visualizerFrame
            every { this@mockk.bassEnergy } returns bassEnergy
            every { this@mockk.smartPlaybackStatus } returns smartStatus
            every { this@mockk.audioDevices } returns audioDevices
            every { this@mockk.equalizerState } returns eqState
            every { this@mockk.sleepTimerController } returns sleepController
        }
        val playlistRepo = mockk<PlaylistRepository>(relaxed = true) {
            every { likedTrackIds } returns MutableStateFlow(emptySet())
            every { playlists } returns MutableStateFlow(emptyList())
        }
        val libraryRepo = mockk<LibraryRepository>(relaxed = true) {
            every { tracks } returns MutableStateFlow(emptyList())
            every { isScanning } returns MutableStateFlow(false)
        }
        val onlineSearchRepo = mockk<OnlineSearchRepository>(relaxed = true) {
            every { checkCachedStreamUrl(any<OnlineTrackResult>()) } returns null
        }
        val lyricsRepo = mockk<LyricsRepository>(relaxed = true)

        return PlayerEnv(
            playbackState = playbackState,
            playbackController = playbackController,
            playlistRepo = playlistRepo,
            libraryRepo = libraryRepo,
            onlineSearchRepo = onlineSearchRepo,
            lyricsRepo = lyricsRepo,
        )
    }

    private data class PlayerEnv(
        val playbackState: MutableStateFlow<PlaybackUiState>,
        val playbackController: PlaybackController,
        val playlistRepo: PlaylistRepository,
        val libraryRepo: LibraryRepository,
        val onlineSearchRepo: OnlineSearchRepository,
        val lyricsRepo: LyricsRepository,
    )

    @Test
    fun playOnlineTrackWithUpgrade_startsPreviewImmediatelyThenUpgradesActiveStream() = runTest {
        val env = createMockPlayerEnv()
        val deferredFullUrl = CompletableDeferred<Result<String>>()
        val onlineTrack = OnlineTrackResult(
            id = "991",
            trackName = "Midnight City",
            artistName = "M83",
            albumName = "Hurry Up",
            previewUrl = "https://audio-ssl.itunes.apple.com/preview_30s.m4a",
            artworkUrl = "https://example.com/art.jpg",
            durationMs = 243_000L,
        )

        val playedSlot = slot<Track>()
        every { env.playbackController.playTrack(capture(playedSlot), any(), any()) } answers {
            env.playbackState.value = PlaybackUiState(currentTrack = playedSlot.captured, isPlaying = true)
        }
        coEvery { env.onlineSearchRepo.resolveFullStreamUrl(onlineTrack) } coAnswers {
            deferredFullUrl.await()
        }
        coEvery { env.playbackController.upgradeActiveStream("https://cdn.example.com/full.m4a") } returns true

        val vm = PlayerViewModel(
            context = null,
            playbackController = env.playbackController,
            playlistRepository = env.playlistRepo,
            libraryRepository = env.libraryRepo,
            onlineSearchRepository = env.onlineSearchRepo,
            lyricsRepository = env.lyricsRepo,
            ioDispatcher = mainDispatcherRule.dispatcher,
        )

        vm.playOnlineTrackWithUpgrade(onlineTrack)
        // Preview starts before full stream resolution completes
        verify(exactly = 1) {
            env.playbackController.playTrack(
                match { it.id == "online_991" && it.streamUrl == "https://audio-ssl.itunes.apple.com/preview_30s.m4a" },
                any(),
                PlayerViewModel.ONLINE_SEARCH_PLAYLIST_ID,
            )
        }

        deferredFullUrl.complete(Result.success("https://cdn.example.com/full.m4a"))
        advanceUntilIdle()

        coVerify(exactly = 1) {
            env.playbackController.upgradeActiveStream("https://cdn.example.com/full.m4a")
        }
    }

    @Test
    fun seekPast28s_triggersFullStreamUpgradeWhenStillOnPreview() = runTest {
        val env = createMockPlayerEnv()
        val onlineTrack = OnlineTrackResult(
            id = "404",
            trackName = "Starlight",
            artistName = "Muse",
            albumName = "Black Holes",
            previewUrl = "https://audio-ssl.itunes.apple.com/starlight_preview.m4a",
            durationMs = 240_000L,
        )

        val playedSlot = slot<Track>()
        every { env.playbackController.playTrack(capture(playedSlot), any(), any()) } answers {
            env.playbackState.value = PlaybackUiState(currentTrack = playedSlot.captured, isPlaying = true)
        }
        // First resolution fails; seeking >28s retries and succeeds
        coEvery { env.onlineSearchRepo.resolveFullStreamUrl(any()) } returnsMany listOf(
            Result.failure(RuntimeException("Transient network error")),
            Result.success("https://cdn.example.com/starlight_full.m4a"),
        )
        coEvery { env.playbackController.upgradeActiveStream("https://cdn.example.com/starlight_full.m4a") } returns true

        val vm = PlayerViewModel(
            context = null,
            playbackController = env.playbackController,
            playlistRepository = env.playlistRepo,
            libraryRepository = env.libraryRepo,
            onlineSearchRepository = env.onlineSearchRepo,
            lyricsRepository = env.lyricsRepo,
            ioDispatcher = mainDispatcherRule.dispatcher,
        )

        vm.playOnlineTrackWithUpgrade(onlineTrack)
        advanceUntilIdle()
        coVerify(exactly = 0) { env.playbackController.upgradeActiveStream(any()) }

        vm.seekTo(29_000L)
        advanceUntilIdle()

        verify { env.playbackController.seekTo(29_000L) }
        coVerify(exactly = 1) {
            env.playbackController.upgradeActiveStream("https://cdn.example.com/starlight_full.m4a")
        }
    }

    @Test
    fun loadLyricsAndSaveLrc_updatesDocumentAndTrackMetadata() = runTest {
        val env = createMockPlayerEnv()
        val track = Track(
            id = "t_lrc",
            filePath = "/music/song.mp3",
            title = "Echoes",
            artist = "Artist",
            album = "Album",
        )
        val initialDoc = LyricsDocument(
            isSynced = true,
            lines = listOf(LyricLine(1.0, "Hello world")),
            rawText = "[00:01.00] Hello world",
            source = "lrclib",
        )
        val editedRaw = "[00:02.00] Edited lyric line"
        val savedDoc = LyricsDocument(
            isSynced = true,
            lines = listOf(LyricLine(2.0, "Edited lyric line")),
            rawText = editedRaw,
            source = "lrc_file",
        )

        coEvery { env.lyricsRepo.loadLyrics(track) } returns initialDoc
        coEvery { env.lyricsRepo.saveLrc(track, editedRaw) } returns Result.success(savedDoc)

        val vm = PlayerViewModel(
            context = null,
            playbackController = env.playbackController,
            playlistRepository = env.playlistRepo,
            libraryRepository = env.libraryRepo,
            onlineSearchRepository = env.onlineSearchRepo,
            lyricsRepository = env.lyricsRepo,
            ioDispatcher = mainDispatcherRule.dispatcher,
        )

        vm.loadLyrics(track)
        advanceUntilIdle()
        assertThat(vm.lyricsDocument.value).isEqualTo(initialDoc)
        assertThat(vm.lyricsLoading.value).isFalse()

        vm.saveLrc(track, editedRaw)
        advanceUntilIdle()
        assertThat(vm.lyricsDocument.value).isEqualTo(savedDoc)
        verify {
            env.playbackController.updateTrackMetadata(match { it.id == "t_lrc" && it.lyrics == editedRaw })
        }
    }

    @Test
    fun downloaderCompletion_rescansLibraryAndCreatesPlaylistForCollections() = runTest {
        val completedFlow = MutableSharedFlow<DownloadCompletionEvent>(extraBufferCapacity = 8)
        val downloadQueueFlow = MutableStateFlow<List<DownloadTaskState>>(emptyList())
        val logsFlow = MutableStateFlow<List<String>>(emptyList())
        val libraryTracksFlow = MutableStateFlow<List<Track>>(emptyList())

        val scannedTrack1 = Track(
            id = "tr_1",
            filePath = "/downloads/track1.m4a",
            title = "Track One",
            artist = "Artist",
            album = "Album",
        )
        val scannedTrack2 = Track(
            id = "tr_2",
            filePath = "/downloads/track2.m4a",
            title = "Track Two",
            artist = "Artist",
            album = "Album",
        )

        val downloaderRepo = mockk<DownloaderRepository>(relaxed = true) {
            every { downloadQueue } returns downloadQueueFlow
            every { logs } returns logsFlow
            every { completedDownloads } returns completedFlow
        }
        val libraryRepo = mockk<LibraryRepository>(relaxed = true) {
            every { tracks } returns libraryTracksFlow
            every { isScanning } returns MutableStateFlow(false)
            coEvery { scanLibrary(any(), any(), any()) } returns listOf(scannedTrack1, scannedTrack2)
        }
        val playlistRepo = mockk<PlaylistRepository>(relaxed = true) {
            every { playlists } returns MutableStateFlow(emptyList())
            coEvery { createPlaylist(any(), any(), any(), any(), any()) } returns Playlist(
                id = "pl_1",
                name = "Roadtrip Mix",
                trackIds = listOf("tr_1", "tr_2"),
            )
        }
        val settingsRepo = mockk<SettingsRepository>(relaxed = true) {
            every { appSettings } returns MutableStateFlow(AppSettings())
            every { smartPlaybackSettings } returns MutableStateFlow(SmartPlaybackSettings())
            every { themeConfig } returns MutableStateFlow(ThemeConfig())
        }
        val smartMonitor = mockk<SmartPlaybackMonitor>(relaxed = true) {
            every { status } returns MutableStateFlow(SmartPlaybackStatus())
        }
        val outputManager = mockk<AudioOutputManager>(relaxed = true) {
            every { audioDevices } returns MutableStateFlow(emptyList())
        }
        val playbackController = mockk<PlaybackController>(relaxed = true)
        val onlineSearchRepo = mockk<OnlineSearchRepository>(relaxed = true)
        val updateRepo = mockk<AppUpdateRepository>(relaxed = true)

        @Suppress("UNUSED_VARIABLE")
        val vm = OnlineAndSettingsViewModel(
            onlineSearchRepository = onlineSearchRepo,
            downloaderRepository = downloaderRepo,
            libraryRepository = libraryRepo,
            playlistRepository = playlistRepo,
            settingsRepository = settingsRepo,
            appUpdateRepository = updateRepo,
            smartPlaybackMonitor = smartMonitor,
            audioOutputManager = outputManager,
            playbackController = playbackController,
            ioDispatcher = mainDispatcherRule.dispatcher,
            autoLoadInitialChip = false,
        )
        advanceUntilIdle()

        completedFlow.emit(
            DownloadCompletionEvent.BatchCompleted(
                taskId = "task_1",
                totalCount = 2,
                succeededCount = 2,
                failedCount = 0,
                outputUrisOrPaths = listOf("/downloads/track1.m4a", "/downloads/track2.m4a"),
                isCollection = true,
                playlistName = "Roadtrip Mix",
            ),
        )
        advanceUntilIdle()

        coVerify(atLeast = 1) { libraryRepo.scanLibrary(any(), any(), any()) }
        coVerify(exactly = 1) {
            playlistRepo.createPlaylist(
                name = "Roadtrip Mix",
                description = any(),
                trackIds = listOf("tr_1", "tr_2"),
                coverColor = any(),
                coverImageBytes = any(),
            )
        }
    }

    @Test
    fun settingsUpdates_delegateThemeCrossfadeSmartPauseAndUpdateChecks() = runTest {
        val themeFlow = MutableStateFlow(ThemeConfig())
        val smartSettingsFlow = MutableStateFlow(SmartPlaybackSettings())

        val settingsRepo = mockk<SettingsRepository>(relaxed = true) {
            every { appSettings } returns MutableStateFlow(AppSettings())
            every { smartPlaybackSettings } returns smartSettingsFlow
            every { themeConfig } returns themeFlow
            coEvery { updateThemeConfig(any()) } coAnswers {
                val transform = firstArg<(ThemeConfig) -> ThemeConfig>()
                themeFlow.value = transform(themeFlow.value)
            }
        }
        val playbackController = mockk<PlaybackController>(relaxed = true)
        val updateRepo = mockk<AppUpdateRepository>(relaxed = true) {
            coEvery { checkForUpdates(any()) } returns UpdateCheckResult(
                status = UpdateStatus.UPDATE_AVAILABLE,
                currentVersion = "0.1.14",
                latestVersion = "0.2.0",
            )
        }

        val vm = OnlineAndSettingsViewModel(
            onlineSearchRepository = mockk(relaxed = true),
            downloaderRepository = mockk(relaxed = true) {
                every { downloadQueue } returns MutableStateFlow(emptyList())
                every { logs } returns MutableStateFlow(emptyList())
                every { completedDownloads } returns MutableSharedFlow()
            },
            libraryRepository = mockk(relaxed = true) {
                every { tracks } returns MutableStateFlow(emptyList())
                every { isScanning } returns MutableStateFlow(false)
            },
            playlistRepository = mockk(relaxed = true) {
                every { playlists } returns MutableStateFlow(emptyList())
            },
            settingsRepository = settingsRepo,
            appUpdateRepository = updateRepo,
            smartPlaybackMonitor = mockk(relaxed = true) {
                every { status } returns MutableStateFlow(SmartPlaybackStatus())
            },
            audioOutputManager = mockk(relaxed = true) {
                every { audioDevices } returns MutableStateFlow(emptyList())
            },
            playbackController = playbackController,
            ioDispatcher = mainDispatcherRule.dispatcher,
            autoLoadInitialChip = false,
        )
        advanceUntilIdle()

        vm.setThemeAppearance(ThemeAppearance.AURA_GLASS)
        vm.setAccentPreset(AccentPreset.CYAN)
        advanceUntilIdle()
        assertThat(themeFlow.value.appearance).isEqualTo(ThemeAppearance.AURA_GLASS)
        assertThat(themeFlow.value.accentPreset).isEqualTo(AccentPreset.CYAN)

        vm.setCrossfadeSeconds(4.3f) // snaps to 4.5s
        verify { playbackController.setCrossfadeSeconds(4.5f) }

        vm.toggleExcludedUsage("navigation")
        verify {
            playbackController.updateSmartPlaybackSettings(
                match { "navigation" in it.excludedApplications },
            )
        }

        vm.checkForUpdates()
        advanceUntilIdle()
        assertThat(vm.updateCheckResult.value.status).isEqualTo(UpdateStatus.UPDATE_AVAILABLE)
        assertThat(vm.updateCheckResult.value.latestVersion).isEqualTo("0.2.0")
    }

    @Test
    fun playOnlineTrackWithUpgrade_withoutPreview_dispatchesPlayTrackToMainThread() = runTest {
        val env = createMockPlayerEnv()
        val ioExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "CodaTestIoThread") }
        val customIoDispatcher = ioExecutor.asCoroutineDispatcher()
        val mainExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "CodaTestMainThread") }
        val customMainDispatcher = mainExecutor.asCoroutineDispatcher()
        Dispatchers.setMain(customMainDispatcher)

        try {
            val onlineTrack = OnlineTrackResult(
                id = "777",
                trackName = "No Preview Song",
                artistName = "Synthwave Artist",
                albumName = "Night Drive",
                previewUrl = "",
                durationMs = 210_000L,
            )

            var resolveThread: String? = null
            var playTrackThread: String? = null
            val playedLatch = CountDownLatch(1)

            coEvery { env.onlineSearchRepo.resolveFullStreamUrl(onlineTrack) } coAnswers {
                resolveThread = Thread.currentThread().name
                Result.success("https://cdn.example.com/no_preview_full.m4a")
            }
            every { env.playbackController.playTrack(any(), any(), any()) } answers {
                playTrackThread = Thread.currentThread().name
                playedLatch.countDown()
            }

            val vm = PlayerViewModel(
                context = null,
                playbackController = env.playbackController,
                playlistRepository = env.playlistRepo,
                libraryRepository = env.libraryRepo,
                onlineSearchRepository = env.onlineSearchRepo,
                lyricsRepository = env.lyricsRepo,
                ioDispatcher = customIoDispatcher,
            )

            vm.playOnlineTrackWithUpgrade(onlineTrack)
            assertThat(playedLatch.await(3, TimeUnit.SECONDS)).isTrue()
            assertThat(resolveThread).startsWith("CodaTestIoThread")
            assertThat(playTrackThread).startsWith("CodaTestMainThread")
            verify(exactly = 1) {
                env.playbackController.playTrack(
                    match { it.id == "online_777" && it.streamUrl == "https://cdn.example.com/no_preview_full.m4a" },
                    any(),
                    PlayerViewModel.ONLINE_SEARCH_PLAYLIST_ID,
                )
            }
        } finally {
            Dispatchers.setMain(mainDispatcherRule.dispatcher)
            customIoDispatcher.close()
            customMainDispatcher.close()
        }
    }

    @Test
    fun playerAndSettingsViewModels_delegateSpeedCrossfadeThemeAndLyricsOffset() = runTest {
        val env = createMockPlayerEnv()
        val track = Track(
            id = "t_off",
            filePath = "/music/offset.mp3",
            title = "Offset Song",
            artist = "Artist",
            album = "Album",
        )
        val raw = "[00:10.00] Line"
        coEvery { env.lyricsRepo.loadLyrics(track) } returns LyricsDocument(
            isSynced = true,
            lines = listOf(LyricLine(10.0, "Line")),
            rawText = raw,
            source = "lrclib",
        )
        coEvery { env.lyricsRepo.saveLrc(track, any()) } returns Result.success(
            LyricsDocument(
                isSynced = true,
                lines = listOf(LyricLine(10.5, "Line")),
                rawText = "[offset:500]\n$raw",
                source = "lrc_file",
            ),
        )

        val playerVm = PlayerViewModel(
            context = null,
            playbackController = env.playbackController,
            playlistRepository = env.playlistRepo,
            libraryRepository = env.libraryRepo,
            onlineSearchRepository = env.onlineSearchRepo,
            lyricsRepository = env.lyricsRepo,
            ioDispatcher = mainDispatcherRule.dispatcher,
        )

        playerVm.setPlaybackSpeed(1.5f)
        verify { env.playbackController.setPlaybackSpeed(1.5f) }

        playerVm.loadLyrics(track)
        advanceUntilIdle()
        playerVm.adjustLyricsOffset(track, 500)
        advanceUntilIdle()
        coVerify { env.lyricsRepo.saveLrc(track, "[offset:500]\n$raw") }

        val customTheme = ThemeConfig(
            appearance = ThemeAppearance.AURA_GLASS,
            accentPreset = AccentPreset.CYAN,
            dynamicSongAccent = true,
        )
        val settingsRepo = mockk<SettingsRepository>(relaxed = true) {
            every { appSettings } returns MutableStateFlow(AppSettings())
            every { smartPlaybackSettings } returns MutableStateFlow(SmartPlaybackSettings())
            every { themeConfig } returns MutableStateFlow(customTheme)
        }
        val settingsController = mockk<PlaybackController>(relaxed = true) {
            every { playbackState } returns MutableStateFlow(PlaybackUiState())
        }
        val settingsVm = OnlineAndSettingsViewModel(
            onlineSearchRepository = mockk(relaxed = true),
            downloaderRepository = mockk(relaxed = true) {
                every { downloadQueue } returns MutableStateFlow(emptyList())
                every { logs } returns MutableStateFlow(emptyList())
                every { completedDownloads } returns MutableSharedFlow()
            },
            libraryRepository = env.libraryRepo,
            playlistRepository = env.playlistRepo,
            settingsRepository = settingsRepo,
            appUpdateRepository = mockk(relaxed = true),
            smartPlaybackMonitor = mockk(relaxed = true) {
                every { status } returns MutableStateFlow(SmartPlaybackStatus())
            },
            audioOutputManager = mockk(relaxed = true) {
                every { audioDevices } returns MutableStateFlow(emptyList())
            },
            playbackController = settingsController,
            ioDispatcher = mainDispatcherRule.dispatcher,
            autoLoadInitialChip = false,
        )
        advanceUntilIdle()

        assertThat(settingsVm.themeConfig.value).isEqualTo(customTheme)
        settingsVm.setPlaybackSpeed(1.25f)
        settingsVm.setAlbumAwareCrossfade(false)
        verify { settingsController.setPlaybackSpeed(1.25f) }
        verify { settingsController.setAlbumAwareCrossfade(false) }
    }

    @Test
    fun discoveryChipsAndShuffleForYou_reflectLibraryTasteProfileAndFetchRecommendations() = runTest {
        val libraryTracksFlow = MutableStateFlow(
            listOf(
                Track(
                    id = "lib_1",
                    filePath = "/music/ram.m4a",
                    title = "Instant Crush",
                    artist = "Daft Punk",
                    album = "RAM",
                    genre = "Electronic",
                    year = 2013,
                    playCount = 8,
                ),
            ),
        )
        val libraryRepo = mockk<LibraryRepository>(relaxed = true) {
            every { tracks } returns libraryTracksFlow
            every { isScanning } returns MutableStateFlow(false)
        }
        val playlistRepo = mockk<PlaylistRepository>(relaxed = true) {
            every { playlists } returns MutableStateFlow(emptyList())
            every { likedTrackIds } returns MutableStateFlow(setOf("lib_1"))
        }
        val onlineSearchRepo = mockk<OnlineSearchRepository>(relaxed = true) {
            coEvery {
                discoverInterestTracks(
                    relatedTrackSeeds = any(),
                    searchQueries = any(),
                    excludedKeys = any(),
                    dislikedArtists = any(),
                    country = any(),
                    limit = any(),
                    random = any(),
                )
            } returns Result.success(
                listOf(
                    OnlineTrackResult(
                        id = "rec_1",
                        trackName = "Genesis",
                        artistName = "Justice",
                        albumName = "Cross",
                    ),
                ),
            )
        }
        val vm = OnlineAndSettingsViewModel(
            onlineSearchRepository = onlineSearchRepo,
            downloaderRepository = mockk(relaxed = true) {
                every { downloadQueue } returns MutableStateFlow(emptyList())
                every { logs } returns MutableStateFlow(emptyList())
                every { completedDownloads } returns MutableSharedFlow()
            },
            libraryRepository = libraryRepo,
            playlistRepository = playlistRepo,
            settingsRepository = mockk(relaxed = true) {
                every { appSettings } returns MutableStateFlow(AppSettings())
                every { smartPlaybackSettings } returns MutableStateFlow(SmartPlaybackSettings())
                every { themeConfig } returns MutableStateFlow(ThemeConfig())
            },
            appUpdateRepository = mockk(relaxed = true),
            smartPlaybackMonitor = mockk(relaxed = true) {
                every { status } returns MutableStateFlow(SmartPlaybackStatus())
            },
            audioOutputManager = mockk(relaxed = true) {
                every { audioDevices } returns MutableStateFlow(emptyList())
            },
            playbackController = mockk(relaxed = true),
            ioDispatcher = mainDispatcherRule.dispatcher,
            autoLoadInitialChip = false,
        )
        advanceUntilIdle()

        val chipLabels = vm.discoveryChips.value.map { it.label }
        assertThat(chipLabels.first()).isEqualTo(OnlineAndSettingsViewModel.FOR_YOU_CHIP_LABEL)
        assertThat(chipLabels).contains("Daft Punk")
        assertThat(chipLabels).contains("Electronic Mix")

        vm.shuffleForYouDiscovery()
        advanceUntilIdle()

        assertThat(vm.results.value.map { it.trackName }).containsExactly("Genesis")
        assertThat(vm.forYouSummary.value).contains("Daft Punk")
    }

    @Test
    fun autoPlayNextOnlineTrack_upgradesPreviewAndPreResolvesUpcomingOnlineTrack() = runTest {
        val env = createMockPlayerEnv()
        val queueStateFlow = MutableStateFlow(QueueUiState())
        every { env.playbackController.queueState } returns queueStateFlow

        val track1 = OnlineTrackResult(
            id = "101",
            trackName = "Song One",
            artistName = "Artist One",
            albumName = "Album One",
            previewUrl = "https://audio-ssl.itunes.apple.com/preview_1.m4a",
            durationMs = 200_000L,
        )
        val track2 = OnlineTrackResult(
            id = "102",
            trackName = "Song Two",
            artistName = "Artist Two",
            albumName = "Album Two",
            previewUrl = "https://audio-ssl.itunes.apple.com/preview_2.m4a",
            durationMs = 210_000L,
        )
        val track3NoPreview = OnlineTrackResult(
            id = "103",
            trackName = "Song Three",
            artistName = "Artist Three",
            albumName = "Recommended Mix",
            previewUrl = null,
            durationMs = 195_000L,
        )

        val domain1 = track1.toDomainTrack(streamUrlOverride = "https://cdn.example.com/full_1.m4a")
        val domain2Preview = track2.toDomainTrack()
        val domain3NoPreview = track3NoPreview.toDomainTrack()

        coEvery {
            env.onlineSearchRepo.resolveFullStreamUrl(match { it.trackName == "Song Two" })
        } returns Result.success("https://cdn.example.com/full_2.m4a")
        coEvery {
            env.onlineSearchRepo.resolveFullStreamUrl(match { it.trackName == "Song Three" })
        } returns Result.success("https://cdn.example.com/full_3.m4a")
        coEvery { env.playbackController.upgradeActiveStream("https://cdn.example.com/full_2.m4a") } returns true
        coEvery {
            env.playbackController.startResolvedOnlineStreamIfCurrent("online_103", "https://cdn.example.com/full_3.m4a")
        } returns true

        val vm = PlayerViewModel(
            context = null,
            playbackController = env.playbackController,
            playlistRepository = env.playlistRepo,
            libraryRepository = env.libraryRepo,
            onlineSearchRepository = env.onlineSearchRepo,
            lyricsRepository = env.lyricsRepo,
            ioDispatcher = mainDispatcherRule.dispatcher,
        )

        // 1. Pre-resolving upcoming track2 in queueState updates its metadata with full URL
        queueStateFlow.value = QueueUiState(
            currentTrack = domain1,
            contextQueue = listOf(domain1, domain2Preview, domain3NoPreview),
        )
        env.playbackState.value = PlaybackUiState(currentTrack = domain1, isPlaying = true)
        advanceUntilIdle()

        verify {
            env.playbackController.updateTrackMetadata(
                match { it.id == "online_102" && it.streamUrl == "https://cdn.example.com/full_2.m4a" },
            )
        }

        // 2. Auto-advance to track2 when it is still on previewUrl triggers upgradeActiveStream
        env.playbackState.value = PlaybackUiState(currentTrack = domain2Preview, isPlaying = true)
        advanceUntilIdle()

        coVerify(atLeast = 1) {
            env.playbackController.upgradeActiveStream("https://cdn.example.com/full_2.m4a")
        }

        // 3. Auto-advance to previewless track3 triggers startResolvedOnlineStreamIfCurrent
        env.playbackState.value = PlaybackUiState(currentTrack = domain3NoPreview, isPlaying = false)
        advanceUntilIdle()

        coVerify(atLeast = 1) {
            env.playbackController.startResolvedOnlineStreamIfCurrent("online_103", "https://cdn.example.com/full_3.m4a")
        }
    }

    @Test
    fun onlineSearchIndexing_filtersLibraryTracksAndMatchesInLibraryResults() = runTest {
        val localSong = Track(
            id = "lib_blinding",
            filePath = "/music/blinding.m4a",
            title = "Blinding Lights",
            artist = "The Weeknd",
            album = "After Hours",
            lyrics = "I said ooh I'm blinded by the lights",
        )
        val otherSong = Track(
            id = "lib_other",
            filePath = "/music/other.mp3",
            title = "Midnight City",
            artist = "M83",
            album = "Hurry Up",
            lyrics = "Waiting in a car",
        )
        val onlineMatch = OnlineTrackResult(
            id = "it_1",
            trackName = "Blinding Lights (feat. Rosalía)",
            artistName = "The Weeknd",
            albumName = "After Hours",
        )
        val onlineNew = OnlineTrackResult(
            id = "it_2",
            trackName = "Starboy",
            artistName = "The Weeknd",
            albumName = "Starboy",
        )

        val onlineRepo = mockk<OnlineSearchRepository>(relaxed = true) {
            coEvery { search(any(), any(), any()) } returns Result.success(listOf(onlineMatch, onlineNew))
        }
        val vm = OnlineAndSettingsViewModel(
            onlineSearchRepository = onlineRepo,
            downloaderRepository = mockk(relaxed = true) {
                every { downloadQueue } returns MutableStateFlow(emptyList())
                every { logs } returns MutableStateFlow(emptyList())
                every { completedDownloads } returns MutableSharedFlow()
            },
            libraryRepository = mockk(relaxed = true) {
                every { tracks } returns MutableStateFlow(listOf(localSong, otherSong))
                every { isScanning } returns MutableStateFlow(false)
            },
            playlistRepository = mockk(relaxed = true) {
                every { playlists } returns MutableStateFlow(emptyList())
                every { likedTrackIds } returns MutableStateFlow(emptySet())
            },
            settingsRepository = mockk(relaxed = true) {
                every { appSettings } returns MutableStateFlow(AppSettings())
                every { smartPlaybackSettings } returns MutableStateFlow(SmartPlaybackSettings())
                every { themeConfig } returns MutableStateFlow(ThemeConfig())
            },
            appUpdateRepository = mockk(relaxed = true),
            smartPlaybackMonitor = mockk(relaxed = true) {
                every { status } returns MutableStateFlow(SmartPlaybackStatus())
            },
            audioOutputManager = mockk(relaxed = true) {
                every { audioDevices } returns MutableStateFlow(emptyList())
            },
            playbackController = mockk(relaxed = true),
            ioDispatcher = mainDispatcherRule.dispatcher,
            autoLoadInitialChip = false,
        )
        vm.updateSearchQuery("blinded")
        advanceUntilIdle()

        assertThat(vm.findLibraryTrack(onlineMatch)).isEqualTo(localSong)
        assertThat(vm.findLibraryTrack(onlineNew)).isNull()
        assertThat(vm.matchingLibraryTracks.first { it.size == 1 }).containsExactly(localSong)
        assertThat(vm.inLibraryResultIds.first { it.isNotEmpty() }).containsExactly("it_1")
        advanceUntilIdle()
    }

    @Test
    fun listenTogetherGuest_playAndQueueCallsDelegateToCoordinatorInsteadOfPlayingLocally() = runTest {
        val env = createMockPlayerEnv()
        val ltState = MutableStateFlow(ListenTogetherUiState(role = ListenTogetherRole.GUEST, allowGuestControl = true))
        val coordinator = mockk<ListenTogetherCoordinator>(relaxed = true) {
            every { uiState } returns ltState
            every { playTrackForRoom(any(), any()) } returns true
            every { playOnlineTrackForRoom(any(), any()) } returns true
            every { addTracksToRoomQueue(any()) } returns true
        }
        val vm = PlayerViewModel(
            context = null,
            playbackController = env.playbackController,
            playlistRepository = env.playlistRepo,
            libraryRepository = env.libraryRepo,
            onlineSearchRepository = env.onlineSearchRepo,
            lyricsRepository = env.lyricsRepo,
            ioDispatcher = mainDispatcherRule.dispatcher,
            listenTogetherCoordinator = coordinator,
        )

        val localTrack = Track(
            id = "loc_1",
            filePath = "/music/song.mp3",
            title = "Local Hit",
            artist = "Band",
            album = "Album",
        )
        val onlineTrack = OnlineTrackResult(
            id = "yt_55",
            trackName = "Online Hit",
            artistName = "Artist",
            albumName = "Single",
            previewUrl = "https://cdn.example.com/p.m4a",
            durationMs = 190_000L,
        )

        vm.playTrack(localTrack, listOf(localTrack))
        vm.playOnlineTrackWithUpgrade(onlineTrack, listOf(localTrack))
        vm.enqueueAdd(listOf(localTrack))
        vm.playFreshRandom(listOf(localTrack))

        verify(exactly = 0) { env.playbackController.playTrack(any(), any(), any()) }
        verify(exactly = 0) { env.playbackController.enqueueAdd(any()) }
        verify(exactly = 0) { env.playbackController.playFreshRandom(any()) }
        verify(exactly = 2) { coordinator.playTrackForRoom(localTrack, listOf(localTrack)) }
        verify(exactly = 1) { coordinator.playOnlineTrackForRoom(onlineTrack, listOf(localTrack)) }
        verify(exactly = 1) { coordinator.addTracksToRoomQueue(listOf(localTrack)) }
    }
}
