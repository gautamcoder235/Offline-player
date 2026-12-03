package com.coda.player.ui.library

import android.content.IntentSender
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import com.coda.player.core.audio.PlaybackController
import com.coda.player.core.database.SettingsRepository
import com.coda.player.core.database.dao.PlayHistoryDao
import com.coda.player.core.database.entity.PlayHistoryEntity
import com.coda.player.core.library.DeleteFilesResult
import com.coda.player.core.library.LibraryRepository
import com.coda.player.core.library.M3uImportResult
import com.coda.player.core.library.PlaylistRepository
import com.coda.player.core.library.TagWritePermissionRequiredException
import com.coda.player.core.model.AppSettings
import com.coda.player.core.model.PlaybackUiState
import com.coda.player.core.model.Playlist
import com.coda.player.core.model.SmartPlaylistRuleType
import com.coda.player.core.model.TagUpdate
import com.coda.player.core.model.TopTracksRange
import com.coda.player.core.model.Track
import com.coda.player.viewmodel.LibrarySortField
import com.coda.player.viewmodel.LibraryViewModel
import com.coda.player.viewmodel.PendingIntentSenderEvent
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    val dispatcher: TestDispatcher = UnconfinedTestDispatcher(),
) : TestWatcher() {
    override fun starting(description: Description) {
        Dispatchers.setMain(dispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}

@OptIn(ExperimentalCoroutinesApi::class, UnstableApi::class)
class LibraryViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val trackA = Track(
        id = "t1",
        filePath = "/music/zebra.mp3",
        title = "Zebra",
        artist = "Beta Artist",
        album = "Midnight Sun",
        durationSec = 240.0,
        durationStr = "4:00",
        discNumber = 1,
        trackNumber = 2,
        lyrics = "[00:05.00]Walking through obsidian neon streets",
    )

    private val trackB = Track(
        id = "t2",
        filePath = "/music/alpha.mp3",
        title = "Alpha",
        artist = "Aaron",
        album = "Dawn",
        durationSec = 120.0,
        durationStr = "2:00",
        discNumber = 1,
        trackNumber = 1,
        playCount = 12,
    )

    private val trackC = Track(
        id = "t3",
        filePath = "/music/mid.mp3",
        title = "Midway",
        artist = "Charlie",
        album = "Midnight Sun",
        durationSec = 180.0,
        durationStr = "3:00",
        discNumber = 2,
        trackNumber = 1,
    )

    private val samplePlaylist = Playlist(
        id = "pl1",
        name = "Roadtrip",
        trackIds = listOf("t1", "t2", "t3"),
        coverColor = "#19E6A0",
    )

    private fun createFixture(
        initialTracks: List<Track> = listOf(trackA, trackB, trackC),
        initialPlaylists: List<Playlist> = listOf(samplePlaylist),
        initialLiked: Set<String> = setOf("t2"),
        initialHistory: List<PlayHistoryEntity> = emptyList(),
    ): Fixture {
        val tracksFlow = MutableStateFlow(initialTracks)
        val scanningFlow = MutableStateFlow(false)
        val playlistsFlow = MutableStateFlow(initialPlaylists)
        val likedFlow = MutableStateFlow(initialLiked)
        val historyFlow = MutableStateFlow(initialHistory)
        val playbackFlow = MutableStateFlow(PlaybackUiState())
        val settingsFlow = MutableStateFlow(AppSettings())

        val libraryRepo = mockk<LibraryRepository>(relaxed = true) {
            every { tracks } returns tracksFlow
            every { isScanning } returns scanningFlow
            coEvery { hydrateCache() } returns initialTracks
            coEvery { scanLibrary(any(), any(), any()) } returns initialTracks
        }
        val playlistRepo = mockk<PlaylistRepository>(relaxed = true) {
            every { playlists } returns playlistsFlow
            every { likedTrackIds } returns likedFlow
            coEvery { getAllPlaylists() } answers { playlistsFlow.value }
            coEvery { evaluateSmartPlaylist(any(), any(), any()) } returns listOf(trackA)
            coEvery { createPlaylist(any(), any(), any(), any(), any()) } answers {
                Playlist(
                    id = "pl_new",
                    name = firstArg(),
                    description = secondArg(),
                    trackIds = thirdArg(),
                    coverColor = arg(3),
                )
            }
        }
        val playbackController = mockk<PlaybackController>(relaxed = true) {
            every { playbackState } returns playbackFlow
        }
        val playHistoryDao = mockk<PlayHistoryDao>(relaxed = true) {
            every { observePlayHistory(any()) } returns historyFlow
        }
        val settingsRepo = mockk<SettingsRepository>(relaxed = true) {
            every { appSettings } returns settingsFlow
        }

        val viewModel = LibraryViewModel(
            libraryRepository = libraryRepo,
            playlistRepository = playlistRepo,
            playbackController = playbackController,
            playHistoryDao = playHistoryDao,
            settingsRepository = settingsRepo,
        )
        return Fixture(
            viewModel = viewModel,
            libraryRepo = libraryRepo,
            playlistRepo = playlistRepo,
            playbackController = playbackController,
            tracksFlow = tracksFlow,
            playlistsFlow = playlistsFlow,
            likedFlow = likedFlow,
            historyFlow = historyFlow,
        )
    }

    private data class Fixture(
        val viewModel: LibraryViewModel,
        val libraryRepo: LibraryRepository,
        val playlistRepo: PlaylistRepository,
        val playbackController: PlaybackController,
        val tracksFlow: MutableStateFlow<List<Track>>,
        val playlistsFlow: MutableStateFlow<List<Playlist>>,
        val likedFlow: MutableStateFlow<Set<String>>,
        val historyFlow: MutableStateFlow<List<PlayHistoryEntity>>,
    )

    @Test
    fun `sorting cycles ascending, descending, and resets to default`() = runTest {
        val fx = createFixture()
        val job = backgroundScope.launch { fx.viewModel.displayedTracks.collect() }

        assertThat(fx.viewModel.displayedTracks.value.map { it.id }).containsExactly("t1", "t2", "t3").inOrder()

        fx.viewModel.onSortClick(LibrarySortField.TITLE)
        assertThat(fx.viewModel.sortField.value).isEqualTo(LibrarySortField.TITLE)
        assertThat(fx.viewModel.sortAscending.value).isTrue()
        assertThat(fx.viewModel.displayedTracks.value.map { it.title }).containsExactly("Alpha", "Midway", "Zebra").inOrder()

        fx.viewModel.onSortClick(LibrarySortField.TITLE)
        assertThat(fx.viewModel.sortField.value).isEqualTo(LibrarySortField.TITLE)
        assertThat(fx.viewModel.sortAscending.value).isFalse()
        assertThat(fx.viewModel.displayedTracks.value.map { it.title }).containsExactly("Zebra", "Midway", "Alpha").inOrder()

        fx.viewModel.onSortClick(LibrarySortField.TITLE)
        assertThat(fx.viewModel.sortField.value).isEqualTo(LibrarySortField.DEFAULT)
        assertThat(fx.viewModel.sortAscending.value).isTrue()
        assertThat(fx.viewModel.displayedTracks.value.map { it.id }).containsExactly("t1", "t2", "t3").inOrder()

        fx.viewModel.onSortClick(LibrarySortField.DURATION)
        assertThat(fx.viewModel.displayedTracks.value.map { it.id }).containsExactly("t2", "t3", "t1").inOrder()

        job.cancel()
    }

    @Test
    fun `hybrid search matches lyrics snippet and locate track clears hidden filter`() = runTest {
        val fx = createFixture()
        val job = backgroundScope.launch { fx.viewModel.displayedTracks.collect() }

        fx.viewModel.setSearchQuery("obsidian")
        assertThat(fx.viewModel.displayedTracks.value.map { it.id }).containsExactly("t1")
        assertThat(fx.viewModel.displayedTracks.value.first().matchingLyricSnippet).contains("obsidian")

        // Locating t2 while filtered out clears searchQuery and sets locateTrackFlashId
        fx.viewModel.onLocateTrack("t2")
        assertThat(fx.viewModel.searchQuery.value).isEmpty()
        assertThat(fx.viewModel.locateTrackFlashId.value).isEqualTo("t2")
        assertThat(fx.viewModel.displayedTracks.value).hasSize(3)

        // Auto-clears flash after 1800ms
        advanceTimeBy(1850L)
        assertThat(fx.viewModel.locateTrackFlashId.value).isNull()

        job.cancel()
    }

    @Test
    fun `multi-select range, batch like, and remove from library update repositories and queues`() = runTest {
        val fx = createFixture()
        val jobLiked = backgroundScope.launch { fx.viewModel.likedIds.collect() }

        fx.viewModel.toggleTrackSelection("t1")
        fx.viewModel.selectRangeTo("t1", "t3", listOf("t1", "t2", "t3"))
        assertThat(fx.viewModel.selectedTrackIds.value).containsExactly("t1", "t2", "t3")

        // t2 is already liked, t1 and t3 are not -> likeSelectedTracks likes t1 and t3 only
        fx.viewModel.likeSelectedTracks(fx.viewModel.selectedTrackIds.value)
        coVerify(exactly = 1) { fx.playlistRepo.toggleLike("t1") }
        coVerify(exactly = 0) { fx.playlistRepo.toggleLike("t2") }
        coVerify(exactly = 1) { fx.playlistRepo.toggleLike("t3") }

        fx.viewModel.removeTracksFromLibrary(listOf("t1", "t3"))
        verify { fx.playbackController.removeTrackFromQueues("t1") }
        verify { fx.playbackController.removeTrackFromQueues("t3") }
        coVerify { fx.playlistRepo.removeTracksFromPlaylist("pl1", setOf("t1", "t3")) }
        coVerify { fx.libraryRepo.removeTracksFromLibrary(listOf("t1", "t3")) }
        assertThat(fx.viewModel.selectedTrackIds.value).containsExactly("t2")
        fx.viewModel.clearSelection()
        assertThat(fx.viewModel.selectedTrackIds.value).isEmpty()

        jobLiked.cancel()
    }

    @Test
    fun `topTracks switches ranges and saves ranked playlist`() = runTest {
        val now = System.currentTimeMillis()
        val recentHistory = listOf(
            PlayHistoryEntity(
                id = "e1",
                trackId = "t1",
                timestampMs = now - 60_000L,
                durationPlayedSec = 200.0,
                completed = true,
                wasReplay = true,
            ),
            PlayHistoryEntity(
                id = "e2",
                trackId = "t1",
                timestampMs = now - 30_000L,
                durationPlayedSec = 180.0,
                completed = true,
                wasReplay = false,
            ),
        )
        val fx = createFixture(initialHistory = recentHistory)
        val jobTop = backgroundScope.launch { fx.viewModel.topTracks.collect() }

        // ALL_TIME includes t1 (recent plays) and t2 (legacy playCount = 12)
        assertThat(fx.viewModel.topTracksRange.value).isEqualTo(TopTracksRange.ALL_TIME)
        assertThat(fx.viewModel.topTracks.value.map { it.id }).containsAtLeast("t1", "t2")

        // TRENDING filters to 7-day window so only t1 ranks
        fx.viewModel.setTopTracksRange(TopTracksRange.TRENDING)
        assertThat(fx.viewModel.topTracksRange.value).isEqualTo(TopTracksRange.TRENDING)
        assertThat(fx.viewModel.topTracks.value.map { it.id }).containsExactly("t1")

        fx.viewModel.saveTopTracksAsPlaylist()
        coVerify {
            fx.playlistRepo.createPlaylist(
                name = "Top Tracks (Hot Now)",
                description = any(),
                trackIds = listOf("t1"),
                coverColor = "#E5B869",
                coverImageBytes = null,
            )
        }

        jobTop.cancel()
    }

    @Test
    fun `playlist reorder, move, and M3U import export delegate to repository`() = runTest {
        val fx = createFixture()
        val jobPl = backgroundScope.launch { fx.viewModel.playlists.collect() }

        val importUri = mockk<Uri>(relaxed = true)
        val exportUri = mockk<Uri>(relaxed = true)
        coEvery { fx.playlistRepo.importM3u(importUri, any()) } returns Result.success(
            M3uImportResult(
                playlist = samplePlaylist,
                playlistName = "Roadtrip",
                totalInFile = 3,
                matchedCount = 3,
            ),
        )
        coEvery { fx.playlistRepo.exportM3u("pl1", exportUri) } returns Result.success(3)

        fx.viewModel.movePlaylistTrack("pl1", fromIndex = 0, toIndex = 2)
        coVerify { fx.playlistRepo.reorderTracks("pl1", listOf("t2", "t3", "t1")) }

        fx.viewModel.reorderPlaylistTracks("pl1", listOf("t3", "t1", "t2"))
        coVerify { fx.playlistRepo.reorderTracks("pl1", listOf("t3", "t1", "t2")) }

        fx.viewModel.importM3u(importUri)
        coVerify { fx.playlistRepo.importM3u(importUri, null) }

        fx.viewModel.exportM3u("pl1", exportUri)
        coVerify { fx.playlistRepo.exportM3u("pl1", exportUri) }

        fx.viewModel.removeTrackFromPlaylist("pl1", "t2")
        coVerify { fx.playlistRepo.removeTracksFromPlaylist("pl1", listOf("t2")) }

        jobPl.cancel()
    }

    @Test
    fun `deleteTrackFiles and updateTrackTags handle Scoped Storage IntentSender consent`() = runTest {
        val fx = createFixture()
        val deleteSender = mockk<IntentSender>(relaxed = true)
        val writeSender = mockk<IntentSender>(relaxed = true)

        coEvery { fx.libraryRepo.deleteTrackFiles(listOf("t1")) } returns DeleteFilesResult.RequiresUserConsent(
            intentSender = deleteSender,
            pendingTrackIds = listOf("t1"),
            alreadyDeletedTrackIds = emptyList(),
        )

        fx.viewModel.deleteTrackFiles(listOf("t1"))
        val pendingDelete = fx.viewModel.pendingIntentSender.value
        assertThat(pendingDelete).isInstanceOf(PendingIntentSenderEvent.DeleteConsent::class.java)

        fx.viewModel.consumeIntentSenderResult(granted = true)
        advanceUntilIdle()
        assertThat(fx.viewModel.pendingIntentSender.value).isNull()
        coVerify { fx.libraryRepo.completePendingFileDeletion(listOf("t1")) }

        val update = TagUpdate(title = "New Title", artist = "Beta Artist", album = "Midnight Sun")
        val updatedTrack = trackA.copy(title = "New Title")
        coEvery { fx.libraryRepo.updateTrackTags("t1", update, null) } returnsMany listOf(
            Result.failure(TagWritePermissionRequiredException(writeSender, "t1")),
            Result.success(updatedTrack),
        )

        fx.viewModel.updateTrackTags("t1", update, null)
        val pendingWrite = fx.viewModel.pendingIntentSender.value
        assertThat(pendingWrite).isInstanceOf(PendingIntentSenderEvent.TagWriteConsent::class.java)

        fx.viewModel.consumeIntentSenderResult(granted = true)
        advanceUntilIdle()
        assertThat(fx.viewModel.pendingIntentSender.value).isNull()
        verify { fx.playbackController.updateTrackMetadata(updatedTrack) }
    }

    @Test
    fun `smartPlaylists exposes all 4 SQL rules plus Top Played Mix`() = runTest {
        val fx = createFixture()
        val jobSmart = backgroundScope.launch { fx.viewModel.smartPlaylists.collect() }

        val items = fx.viewModel.smartPlaylists.value
        assertThat(items).hasSize(5)
        assertThat(items.mapNotNull { it.ruleType }).containsExactly(
            SmartPlaylistRuleType.RECENTLY_ADDED,
            SmartPlaylistRuleType.RECENTLY_PLAYED,
            SmartPlaylistRuleType.NEVER_PLAYED,
            SmartPlaylistRuleType.MOST_PLAYED,
        )
        assertThat(items.last().title).isEqualTo("Top Played Mix")

        jobSmart.cancel()
    }

    @Test
    fun `dailyMixes generates Daily Mix and Late Night Mix from library tracks`() = runTest {
        val fx = createFixture()
        val jobDaily = backgroundScope.launch { fx.viewModel.dailyMixes.collect() }

        val mixes = fx.viewModel.dailyMixes.value
        assertThat(mixes).isNotEmpty()
        assertThat(mixes.map { it.title }).containsAtLeast("Daily Mix 1", "Late Night Mix")
        assertThat(mixes.first { it.id == "mix:daily_1" }.tracks).isNotEmpty()
        assertThat(mixes.first { it.id == "mix:late_night" }.tracks).contains(trackA)

        jobDaily.cancel()
    }
}
