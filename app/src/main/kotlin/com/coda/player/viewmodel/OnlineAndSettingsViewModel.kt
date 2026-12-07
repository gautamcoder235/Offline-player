package com.coda.player.viewmodel

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import com.coda.player.core.audio.PlaybackController
import com.coda.player.core.audio.engine.AudioOutputManager
import com.coda.player.core.audio.smart.SmartPlaybackMonitor
import com.coda.player.core.database.SettingsRepository
import com.coda.player.core.database.dao.PlayHistoryDao
import com.coda.player.core.database.mapper.toDomain
import com.coda.player.core.library.LibraryRepository
import com.coda.player.core.library.PlaylistRepository
import com.coda.player.core.library.TasteProfileEngine
import com.coda.player.core.library.UserTasteProfile
import com.coda.player.core.model.AccentPreset
import com.coda.player.core.model.AppSettings
import com.coda.player.core.model.AudioOutputDevice
import com.coda.player.core.model.DownloadTaskState
import com.coda.player.core.model.OnlineTrackResult
import com.coda.player.core.model.PlaybackUiState
import com.coda.player.core.model.PlayEvent
import com.coda.player.core.model.Playlist
import com.coda.player.core.model.SmartPlaybackSettings
import com.coda.player.core.model.SmartPlaybackStatus
import com.coda.player.core.model.ThemeAppearance
import com.coda.player.core.model.ThemeConfig
import com.coda.player.core.model.Track
import com.coda.player.core.model.UpdateCheckResult
import com.coda.player.core.model.UpdateStatus
import com.coda.player.core.online.AppUpdateRepository
import com.coda.player.core.online.DownloadCompletionEvent
import com.coda.player.core.online.DownloaderRepository
import com.coda.player.core.online.LyricsRepository
import com.coda.player.core.online.OnlineSearchRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject
import kotlin.math.round

data class DiscoveryChip(
    val label: String,
    val query: String,
)

data class BatchMetadataState(
    val isFetchingArtwork: Boolean = false,
    val isFetchingLyrics: Boolean = false,
    val progressText: String? = null,
    val lastSummary: String? = null,
)

/**
 * ViewModel backing Online Search, In-App Downloader, and Settings screens.
 */
@OptIn(UnstableApi::class)
@HiltViewModel
class OnlineAndSettingsViewModel(
    private val onlineSearchRepository: OnlineSearchRepository,
    private val downloaderRepository: DownloaderRepository,
    private val libraryRepository: LibraryRepository,
    private val playlistRepository: PlaylistRepository,
    private val settingsRepository: SettingsRepository,
    private val appUpdateRepository: AppUpdateRepository,
    private val smartPlaybackMonitor: SmartPlaybackMonitor,
    private val audioOutputManager: AudioOutputManager,
    private val playbackController: PlaybackController,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    autoLoadInitialChip: Boolean = true,
    playHistoryDao: PlayHistoryDao? = null,
    private val lyricsRepository: LyricsRepository? = null,
) : ViewModel() {

    @Inject
    constructor(
        onlineSearchRepository: OnlineSearchRepository,
        downloaderRepository: DownloaderRepository,
        libraryRepository: LibraryRepository,
        playlistRepository: PlaylistRepository,
        settingsRepository: SettingsRepository,
        appUpdateRepository: AppUpdateRepository,
        smartPlaybackMonitor: SmartPlaybackMonitor,
        audioOutputManager: AudioOutputManager,
        playbackController: PlaybackController,
        playHistoryDao: PlayHistoryDao,
        lyricsRepository: LyricsRepository,
    ) : this(
        onlineSearchRepository = onlineSearchRepository,
        downloaderRepository = downloaderRepository,
        libraryRepository = libraryRepository,
        playlistRepository = playlistRepository,
        settingsRepository = settingsRepository,
        appUpdateRepository = appUpdateRepository,
        smartPlaybackMonitor = smartPlaybackMonitor,
        audioOutputManager = audioOutputManager,
        playbackController = playbackController,
        ioDispatcher = Dispatchers.IO,
        autoLoadInitialChip = true,
        playHistoryDao = playHistoryDao,
        lyricsRepository = lyricsRepository,
    )

    // ── Online Search State ──────────────────────────────────────────────────────

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedChip = MutableStateFlow(DEFAULT_CHIP_LABEL)
    val selectedChip: StateFlow<String> = _selectedChip.asStateFlow()

    private val _results = MutableStateFlow<List<OnlineTrackResult>>(emptyList())
    val results: StateFlow<List<OnlineTrackResult>> = _results.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _searchError = MutableStateFlow<String?>(null)
    val searchError: StateFlow<String?> = _searchError.asStateFlow()

    private val _selectedIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedIds: StateFlow<Set<String>> = _selectedIds.asStateFlow()

    val libraryTracks: StateFlow<List<Track>> = libraryRepository.tracks
    val isScanningLibrary: StateFlow<Boolean> = libraryRepository.isScanning
    val playlists: StateFlow<List<Playlist>> = playlistRepository.playlists
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

@kotlin.OptIn(FlowPreview::class)
    val matchingLibraryTracks: StateFlow<List<Track>> = combine(
        libraryTracks,
        _searchQuery
            .map { it.trim() }
            .distinctUntilChanged()
            .debounce { if (it.isEmpty()) 0L else LIBRARY_FILTER_DEBOUNCE_MS },
    ) { tracks, trimmedQuery ->
        if (trimmedQuery.isEmpty()) {
            tracks
        } else {
            tracks.filter { track ->
                track.title.contains(trimmedQuery, ignoreCase = true) ||
                    track.artist.contains(trimmedQuery, ignoreCase = true) ||
                    track.album.contains(trimmedQuery, ignoreCase = true) ||
                    (track.lyrics?.contains(trimmedQuery, ignoreCase = true) == true)
            }
        }
    }
        .flowOn(ioDispatcher)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), libraryTracks.value)

    private data class IndexedLibraryTrack(
        val track: Track,
        val normalizedArtist: String,
        val artistTokens: List<String>,
    )

    private class LibraryTrackIndex(
        val sourceTracks: List<Track>,
        val byNormalizedTitle: Map<String, List<IndexedLibraryTrack>>,
    )

    private val libraryIndex: StateFlow<LibraryTrackIndex> = libraryTracks
        .map { tracks -> buildLibraryIndex(tracks) }
        .flowOn(ioDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = LibraryTrackIndex(emptyList(), emptyMap()),
        )

    private val playEventsFlow: Flow<List<PlayEvent>> = playHistoryDao
        ?.observePlayHistory()
        ?.map { entities -> entities.map { it.toDomain() } }
        ?: flowOf(emptyList())

    private val likedIdsFlow: Flow<Set<String>> =
        runCatching { playlistRepository.likedTrackIds }.getOrNull() ?: flowOf(emptySet())

    val tasteProfile: StateFlow<UserTasteProfile> = combine(
        libraryTracks,
        likedIdsFlow,
        playlists,
        playEventsFlow,
    ) { tracks, liked, allPlaylists, events ->
        TasteProfileEngine.buildProfile(
            tracks = tracks,
            likedTrackIds = liked,
            playlists = allPlaylists,
            events = events,
        )
    }
        .flowOn(ioDispatcher)
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserTasteProfile())

    val discoveryChips: StateFlow<List<DiscoveryChip>> = tasteProfile
        .map { buildPersonalizedDiscoveryChips(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, listOf(DiscoveryChip(FOR_YOU_CHIP_LABEL, FOR_YOU_QUERY)) + DISCOVERY_CHIPS)

    private val _forYouSummary = MutableStateFlow("Personalized picks based on your listening")
    val forYouSummary: StateFlow<String> = _forYouSummary.asStateFlow()

    // ── Downloader State ─────────────────────────────────────────────────────────

    val downloadQueue: StateFlow<List<DownloadTaskState>> = downloaderRepository.downloadQueue
    val logs: StateFlow<List<String>> = downloaderRepository.logs

    private val _inputUrlOrQuery = MutableStateFlow("")
    val inputUrlOrQuery: StateFlow<String> = _inputUrlOrQuery.asStateFlow()

    // ── Settings & System State ──────────────────────────────────────────────────

    val appSettings: StateFlow<AppSettings> = settingsRepository.appSettings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val downloadDirectoryUri: StateFlow<String> = appSettings
        .map { it.downloadDirectory }
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    val smartPlaybackSettings: StateFlow<SmartPlaybackSettings> = settingsRepository.smartPlaybackSettings
        .stateIn(viewModelScope, SharingStarted.Eagerly, SmartPlaybackSettings())

    val themeConfig: StateFlow<ThemeConfig> = settingsRepository.themeConfig
        .stateIn(viewModelScope, SharingStarted.Eagerly, ThemeConfig())

    private val _batchMetadataState = MutableStateFlow(BatchMetadataState())
    val batchMetadataState: StateFlow<BatchMetadataState> = _batchMetadataState.asStateFlow()

    val audioDevices: StateFlow<List<AudioOutputDevice>> = audioOutputManager.audioDevices
    val smartPlaybackStatus: StateFlow<SmartPlaybackStatus> = smartPlaybackMonitor.status
    val playbackState: StateFlow<PlaybackUiState> = playbackController.playbackState

    private val _updateCheckResult = MutableStateFlow(UpdateCheckResult(status = UpdateStatus.IDLE))
    val updateCheckResult: StateFlow<UpdateCheckResult> = _updateCheckResult.asStateFlow()

    private var searchDebounceJob: Job? = null
    private var activeSearchJob: Job? = null
    private var defaultTopHitsCache: List<OnlineTrackResult>? = null
    private var forYouRadioCache: List<OnlineTrackResult>? = null
    private val pendingPlaylistTaskIds = LinkedHashMap<String, String>() // taskId -> playlistId

    init {
        observeDownloadCompletions()
        if (autoLoadInitialChip) {
            selectChip(DEFAULT_CHIP_LABEL)
        }
    }

    // ── Online Search Actions ────────────────────────────────────────────────────

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
        searchDebounceJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            selectChip(DEFAULT_CHIP_LABEL)
            return
        }
        _selectedChip.value = ""
        searchDebounceJob = viewModelScope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            search(trimmed)
        }
    }

    fun selectChip(chipLabel: String) {
        val chips = discoveryChips.value
        val chip = chips.firstOrNull { it.label.equals(chipLabel, ignoreCase = true) }
            ?: chips.firstOrNull()
            ?: DiscoveryChip(FOR_YOU_CHIP_LABEL, FOR_YOU_QUERY)
        _selectedChip.value = chip.label
        searchDebounceJob?.cancel()
        if (chip.label.equals(FOR_YOU_CHIP_LABEL, ignoreCase = true)) {
            _searchQuery.value = ""
            loadForYouDiscovery(forceRefresh = false)
            return
        }
        if (chip.label == FALLBACK_TOP_HITS_LABEL) {
            _searchQuery.value = ""
            val cached = defaultTopHitsCache
            if (!cached.isNullOrEmpty()) {
                _results.value = cached
                _searchError.value = null
                _selectedIds.value = emptySet()
                return
            }
        } else {
            _searchQuery.value = chip.query
        }
        search(chip.query, cacheAsTopHits = chip.label == FALLBACK_TOP_HITS_LABEL)
    }

    fun shuffleForYouDiscovery() {
        _selectedChip.value = FOR_YOU_CHIP_LABEL
        _searchQuery.value = ""
        searchDebounceJob?.cancel()
        loadForYouDiscovery(forceRefresh = true)
    }

    private fun loadForYouDiscovery(forceRefresh: Boolean) {
        val cached = forYouRadioCache
        if (!forceRefresh && !cached.isNullOrEmpty()) {
            _results.value = cached
            _searchError.value = null
            _selectedIds.value = emptySet()
            return
        }

        activeSearchJob?.cancel()
        activeSearchJob = viewModelScope.launch(ioDispatcher) {
            _isSearching.value = true
            _searchError.value = null

            val seedPlan = TasteProfileEngine.buildDiscoveryQueries(
                profile = tasteProfile.value,
                seedCount = 3,
            )
            _forYouSummary.value = seedPlan.basisSummary

            val ownedKeys = libraryTracks.value.mapTo(HashSet()) { track ->
                val normArtist = normalizeSearchText(TasteProfileEngine.extractPrimaryArtist(track.artist))
                val normTitle = normalizeSearchText(track.title)
                "$normArtist|$normTitle"
            }

            val result = onlineSearchRepository.discoverInterestTracks(
                relatedTrackSeeds = seedPlan.relatedTrackSeeds,
                searchQueries = seedPlan.searchQueries,
                excludedKeys = ownedKeys,
                dislikedArtists = tasteProfile.value.dislikedArtists,
                country = resolveUserCountry(),
                limit = 35,
            )
            result.onSuccess { items ->
                if (items.isNotEmpty()) {
                    forYouRadioCache = items
                }
                _results.value = items
                _selectedIds.value = emptySet()
                warmTopResultsStreams(items)
            }.onFailure { err ->
                _results.value = emptyList()
                _searchError.value = err.message ?: "Could not load personalized picks"
            }
            _isSearching.value = false
        }
    }

    fun search(query: String, cacheAsTopHits: Boolean = false) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _results.value = defaultTopHitsCache ?: emptyList()
            _searchError.value = null
            _selectedIds.value = emptySet()
            return
        }
        activeSearchJob?.cancel()
        activeSearchJob = viewModelScope.launch(ioDispatcher) {
            _isSearching.value = true
            _searchError.value = null
            val country = resolveUserCountry()
            val result = onlineSearchRepository.search(query = trimmed, country = country, limit = 40)
            result.onSuccess { items ->
                if (cacheAsTopHits && items.isNotEmpty()) {
                    defaultTopHitsCache = items
                }
                _results.value = items
                _selectedIds.value = emptySet()
                warmTopResultsStreams(items)
            }.onFailure { err ->
                _results.value = emptyList()
                _searchError.value = err.message ?: "Search failed"
            }
            _isSearching.value = false
        }
    }

    fun prefetchStream(track: OnlineTrackResult) {
        if (onlineSearchRepository.checkCachedStreamUrl(track) != null) return
        viewModelScope.launch(ioDispatcher) {
            runCatching { onlineSearchRepository.resolveFullStreamUrl(track) }
        }
    }

    fun checkCachedStreamUrl(track: OnlineTrackResult): String? =
        onlineSearchRepository.checkCachedStreamUrl(track)

    private var warmStreamsJob: Job? = null

    private fun warmTopResultsStreams(items: List<OnlineTrackResult>) {
        warmStreamsJob?.cancel()
        val topTrack = items.firstOrNull() ?: return
        warmStreamsJob = viewModelScope.launch(ioDispatcher) {
            delay(WARM_STREAM_DELAY_MS)
            if (onlineSearchRepository.checkCachedStreamUrl(topTrack) == null) {
                runCatching { onlineSearchRepository.resolveFullStreamUrl(topTrack) }
            }
        }
    }

    fun toggleSelection(trackId: String) {
        _selectedIds.update { current ->
            if (trackId in current) current - trackId else current + trackId
        }
    }

    fun selectAllResults() {
        _selectedIds.value = _results.value.map { it.id }.toSet()
    }

    fun clearSelection() {
        _selectedIds.value = emptySet()
    }

    fun downloadTrack(track: OnlineTrackResult) {
        val dir = downloadDirectoryUri.value.takeIf { it.isNotBlank() }
        downloaderRepository.enqueueTrackDownload(track, dir)
    }

    fun batchDownload(tracks: List<OnlineTrackResult>) {
        if (tracks.isEmpty()) return
        val dir = downloadDirectoryUri.value.takeIf { it.isNotBlank() }
        tracks.forEach { track ->
            if (findLibraryTrack(track) == null) {
                downloaderRepository.enqueueTrackDownload(track, dir)
            }
        }
        clearSelection()
    }

    fun createPlaylistFromOnlineTracks(
        name: String,
        tracks: List<OnlineTrackResult>,
        description: String? = null,
        coverColor: String? = null,
    ) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return

        viewModelScope.launch(ioDispatcher) {
            val matchedIds = mutableListOf<String>()
            val toDownload = mutableListOf<OnlineTrackResult>()

            for (online in tracks) {
                val local = findLibraryTrack(online)
                if (local != null) {
                    matchedIds.add(local.id)
                } else {
                    toDownload.add(online)
                }
            }

            val created = playlistRepository.createPlaylist(
                name = trimmedName,
                description = description?.trim()?.takeIf { it.isNotEmpty() },
                trackIds = matchedIds,
                coverColor = coverColor,
            )

            val dir = downloadDirectoryUri.value.takeIf { it.isNotBlank() }
            toDownload.forEach { online ->
                val taskId = downloaderRepository.enqueueTrackDownload(online, dir)
                pendingPlaylistTaskIds[taskId] = created.id
            }
            clearSelection()
        }
    }

    fun addOnlineTracksToPlaylist(
        playlistId: String,
        tracks: List<OnlineTrackResult>,
    ) {
        if (tracks.isEmpty()) return
        viewModelScope.launch(ioDispatcher) {
            val matchedIds = mutableListOf<String>()
            val toDownload = mutableListOf<OnlineTrackResult>()

            for (online in tracks) {
                val local = findLibraryTrack(online)
                if (local != null) {
                    matchedIds.add(local.id)
                } else {
                    toDownload.add(online)
                }
            }

            if (matchedIds.isNotEmpty()) {
                playlistRepository.addTracksToPlaylist(playlistId, matchedIds)
            }
            val dir = downloadDirectoryUri.value.takeIf { it.isNotBlank() }
            toDownload.forEach { online ->
                val taskId = downloaderRepository.enqueueTrackDownload(online, dir)
                pendingPlaylistTaskIds[taskId] = playlistId
            }
            clearSelection()
        }
    }

    fun findLibraryTrack(onlineTrack: OnlineTrackResult): Track? {
        val libTracks = libraryTracks.value
        if (libTracks.isEmpty()) return null
        val targetTitle = normalizeSearchText(onlineTrack.trackName)
        if (targetTitle.isEmpty()) return null
        val targetArtist = normalizeSearchText(onlineTrack.artistName)

        val currentIndex = libraryIndex.value
        if (currentIndex.sourceTracks === libTracks) {
            val candidates = currentIndex.byNormalizedTitle[targetTitle] ?: return null
            candidates.firstOrNull { it.normalizedArtist == targetArtist }?.let { return it.track }
            val targetTokens = splitArtistTokens(onlineTrack.artistName)
            return candidates.firstOrNull { candidate ->
                val candArtist = candidate.normalizedArtist
                if (targetArtist.isEmpty() || candArtist.isEmpty()) return@firstOrNull true
                candidate.artistTokens.any { it in targetArtist } || targetTokens.any { it in candArtist }
            }?.track
        }

        libTracks.firstOrNull {
            normalizeSearchText(it.title) == targetTitle &&
                normalizeSearchText(it.artist) == targetArtist
        }?.let { return it }

        val targetTokens = splitArtistTokens(onlineTrack.artistName)
        return libTracks.firstOrNull { candidate ->
            if (normalizeSearchText(candidate.title) != targetTitle) return@firstOrNull false
            val candArtist = normalizeSearchText(candidate.artist)
            if (targetArtist.isEmpty() || candArtist.isEmpty()) return@firstOrNull true
            val candTokens = splitArtistTokens(candidate.artist)
            candTokens.any { it in targetArtist } || targetTokens.any { it in candArtist }
        }
    }

    val inLibraryResultIds: StateFlow<Set<String>> = combine(
        _results,
        libraryIndex,
    ) { items, _ ->
        if (items.isEmpty()) {
            emptySet()
        } else {
            items.mapNotNullTo(HashSet(items.size)) { item ->
                if (findLibraryTrack(item) != null) item.id else null
            }
        }
    }
        .flowOn(ioDispatcher)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptySet())

    private fun buildLibraryIndex(tracks: List<Track>): LibraryTrackIndex {
        if (tracks.isEmpty()) return LibraryTrackIndex(tracks, emptyMap())
        val map = HashMap<String, MutableList<IndexedLibraryTrack>>(tracks.size)
        for (track in tracks) {
            val normTitle = normalizeSearchText(track.title)
            if (normTitle.isEmpty()) continue
            val normArtist = normalizeSearchText(track.artist)
            val entry = IndexedLibraryTrack(
                track = track,
                normalizedArtist = normArtist,
                artistTokens = splitArtistTokens(track.artist),
            )
            map.getOrPut(normTitle) { ArrayList(2) }.add(entry)
        }
        return LibraryTrackIndex(tracks, map)
    }

    // ── Downloader Actions ───────────────────────────────────────────────────────

    fun updateInputUrlOrQuery(value: String) {
        _inputUrlOrQuery.value = value
    }

    fun enqueueDownload(overrideInput: String? = null) {
        val target = (overrideInput ?: _inputUrlOrQuery.value).trim().trim('"', '\'')
        if (target.isEmpty()) return
        val dir = downloadDirectoryUri.value.takeIf { it.isNotBlank() }
        downloaderRepository.enqueueDownload(target, dir)
        if (overrideInput == null) {
            _inputUrlOrQuery.value = ""
        }
    }

    fun cancelAll() {
        downloaderRepository.cancelAll()
    }

    fun retryTask(id: String) {
        downloaderRepository.retryTask(id)
    }

    private fun observeDownloadCompletions() {
        viewModelScope.launch(ioDispatcher) {
            downloaderRepository.completedDownloads.collect { event ->
                when (event) {
                    is DownloadCompletionEvent.TrackCompleted -> {
                        val scanned = libraryRepository.scanLibrary()
                        val targetPlaylistId = pendingPlaylistTaskIds.remove(event.taskId)
                        if (targetPlaylistId != null) {
                            val matched = matchTrackForCompletion(
                                candidates = scanned.ifEmpty { libraryTracks.value },
                                fileUriOrPath = event.fileUriOrPath,
                                title = event.title,
                                artist = event.artist,
                            )
                            if (matched != null) {
                                playlistRepository.addTracksToPlaylist(targetPlaylistId, listOf(matched.id))
                            }
                        }
                    }
                    is DownloadCompletionEvent.BatchCompleted -> {
                        val scanned = libraryRepository.scanLibrary()
                        val pool = scanned.ifEmpty { libraryTracks.value }
                        if (event.isCollection && event.outputUrisOrPaths.isNotEmpty()) {
                            val pathSet = event.outputUrisOrPaths.map { it.lowercase() }.toSet()
                            val matchedIds = pool
                                .filter { it.filePath.lowercase() in pathSet }
                                .map { it.id }
                                .distinct()
                            val playlistName = event.playlistName?.takeIf { it.isNotBlank() }
                                ?: "Downloaded Playlist"
                            playlistRepository.createPlaylist(
                                name = playlistName,
                                description = "Downloaded collection (${event.succeededCount} tracks)",
                                trackIds = matchedIds,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun matchTrackForCompletion(
        candidates: List<Track>,
        fileUriOrPath: String,
        title: String,
        artist: String,
    ): Track? {
        if (fileUriOrPath.isNotBlank()) {
            candidates.firstOrNull { it.filePath.equals(fileUriOrPath, ignoreCase = true) }?.let { return it }
        }
        val normTitle = normalizeSearchText(title)
        val normArtist = normalizeSearchText(artist)
        return candidates.firstOrNull {
            normalizeSearchText(it.title) == normTitle &&
                (normArtist.isEmpty() || normalizeSearchText(it.artist) == normArtist)
        }
    }

    // ── Settings Actions ─────────────────────────────────────────────────────────

    fun addMusicDirectory(uri: Uri) {
        viewModelScope.launch(ioDispatcher) {
            libraryRepository.addMusicDirectory(uri, rescan = true)
        }
    }

    fun addMusicDirectoryPath(path: String) {
        val trimmed = path.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.addMusicDirectory(trimmed)
            libraryRepository.scanLibrary()
        }
    }

    fun removeMusicDirectory(uri: Uri) {
        viewModelScope.launch(ioDispatcher) {
            libraryRepository.removeMusicDirectory(uri)
        }
    }

    fun removeMusicDirectoryPath(path: String) {
        viewModelScope.launch(ioDispatcher) {
            val parsed = runCatching { Uri.parse(path) }.getOrNull()
            if (parsed != null && !parsed.scheme.isNullOrBlank()) {
                libraryRepository.removeMusicDirectory(parsed)
            } else {
                settingsRepository.removeMusicDirectory(path)
                libraryRepository.scanLibrary()
            }
        }
    }

    fun rescanLibrary() {
        viewModelScope.launch(ioDispatcher) {
            libraryRepository.scanLibrary()
        }
    }

    fun setDownloadDirectory(uri: Uri) {
        setDownloadDirectoryPath(uri.toString())
    }

    fun setDownloadDirectoryPath(uriOrPath: String) {
        val trimmed = uriOrPath.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.setDownloadDirectory(trimmed)
        }
    }

    fun setThemeAppearance(appearance: ThemeAppearance) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.updateThemeConfig { it.copy(appearance = appearance) }
        }
    }

    fun setAccentPreset(preset: AccentPreset) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.updateThemeConfig { it.copy(accentPreset = preset) }
        }
    }

    fun setReduceEffects(reduce: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.updateThemeConfig { it.copy(reduceEffects = reduce) }
        }
    }

    fun setDynamicSongAccent(enabled: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.updateThemeConfig { it.copy(dynamicSongAccent = enabled) }
        }
    }

    fun setCrossfadeSeconds(seconds: Float) {
        val snapped = (round(seconds * 2f) / 2f).coerceIn(0f, 12f)
        playbackController.setCrossfadeSeconds(snapped)
    }

    fun setAlbumAwareCrossfade(enabled: Boolean) {
        playbackController.setAlbumAwareCrossfade(enabled)
    }

    fun setPlaybackSpeed(speed: Float) {
        playbackController.setPlaybackSpeed(speed)
    }

    fun setListenTogetherBrokerUrl(url: String) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.setListenTogetherBrokerUrl(url)
        }
    }

    fun setListenTogetherDisplayName(displayName: String) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepository.setListenTogetherDisplayName(displayName)
        }
    }

    fun fetchMissingArtwork() {
        val cur = _batchMetadataState.value
        if (cur.isFetchingArtwork || cur.isFetchingLyrics) return
        viewModelScope.launch(ioDispatcher) {
            val missingCount = libraryTracks.value.count { it.coverArt.isNullOrBlank() }
            if (missingCount == 0) {
                _batchMetadataState.value = BatchMetadataState(lastSummary = "All tracks already have artwork")
                return@launch
            }
            _batchMetadataState.value = BatchMetadataState(
                isFetchingArtwork = true,
                progressText = "Checking $missingCount tracks for cover art...",
            )
            val resolved = runCatching { libraryRepository.enrichMissingCovers() }.getOrDefault(emptyMap())
            _batchMetadataState.value = BatchMetadataState(
                lastSummary = if (resolved.isEmpty()) {
                    "No new cover art found across $missingCount tracks"
                } else {
                    "Fetched cover art for ${resolved.size} track(s)"
                },
            )
        }
    }

    fun fetchMissingLyrics() {
        val repo = lyricsRepository ?: return
        val cur = _batchMetadataState.value
        if (cur.isFetchingArtwork || cur.isFetchingLyrics) return
        viewModelScope.launch(ioDispatcher) {
            val allTracks = libraryTracks.value
            val missingCount = allTracks.count { !it.isOnline && it.lyrics.isNullOrBlank() }
            if (missingCount == 0) {
                _batchMetadataState.value = BatchMetadataState(lastSummary = "All local tracks already have lyrics")
                return@launch
            }
            _batchMetadataState.value = BatchMetadataState(
                isFetchingLyrics = true,
                progressText = "Fetching lyrics (0/$missingCount)...",
            )
            val fetched = runCatching {
                repo.batchFetchMissingLyrics(
                    tracks = allTracks,
                    onProgress = { completed, total, found ->
                        _batchMetadataState.value = _batchMetadataState.value.copy(
                            progressText = if (total > 0) "Fetching lyrics ($completed/$total) • $found found" else null,
                        )
                    },
                    onTrackLyricsFetched = { track, content ->
                        libraryRepository.updateTrackLyrics(track.id, content)
                    },
                )
            }.getOrDefault(emptyMap())
            _batchMetadataState.value = BatchMetadataState(
                lastSummary = if (fetched.isEmpty()) {
                    "No new lyrics found on LRCLIB"
                } else {
                    "Fetched lyrics for ${fetched.size} track(s)"
                },
            )
        }
    }

    fun selectAudioOutput(deviceId: String?) {
        playbackController.selectAudioOutput(deviceId)
    }

    fun setSmartPlaybackEnabled(enabled: Boolean) {
        playbackController.setSmartPlaybackEnabled(enabled)
    }

    fun updateSmartPlaybackSettings(settings: SmartPlaybackSettings) {
        playbackController.updateSmartPlaybackSettings(settings)
    }

    fun toggleExcludedUsage(usageOrApp: String) {
        val current = smartPlaybackSettings.value
        val clean = usageOrApp.trim().lowercase()
        if (clean.isEmpty()) return
        val stem = clean.removeSuffix(".exe")
        val exists = current.excludedApplications.any {
            it.trim().lowercase().removeSuffix(".exe") == stem
        }
        val nextList = if (exists) {
            current.excludedApplications.filterNot {
                it.trim().lowercase().removeSuffix(".exe") == stem
            }
        } else {
            current.excludedApplications + usageOrApp.trim()
        }
        updateSmartPlaybackSettings(current.copy(excludedApplications = nextList))
    }

    fun addExcludedUsage(usageOrApp: String) {
        val clean = usageOrApp.trim()
        if (clean.isEmpty()) return
        val current = smartPlaybackSettings.value
        val stem = clean.lowercase().removeSuffix(".exe")
        if (current.excludedApplications.none { it.trim().lowercase().removeSuffix(".exe") == stem }) {
            updateSmartPlaybackSettings(
                current.copy(excludedApplications = current.excludedApplications + clean),
            )
        }
    }

    fun removeExcludedUsage(usageOrApp: String) {
        val current = smartPlaybackSettings.value
        val stem = usageOrApp.trim().lowercase().removeSuffix(".exe")
        val updated = current.excludedApplications.filterNot {
            it.trim().lowercase().removeSuffix(".exe") == stem
        }
        updateSmartPlaybackSettings(current.copy(excludedApplications = updated))
    }

    fun refreshSmartPlaybackStatus() {
        audioOutputManager.refreshDevices()
    }

    fun checkForUpdates() {
        if (_updateCheckResult.value.status == UpdateStatus.CHECKING) return
        viewModelScope.launch(ioDispatcher) {
            _updateCheckResult.value = _updateCheckResult.value.copy(
                status = UpdateStatus.CHECKING,
                errorMessage = null,
            )
            _updateCheckResult.value = appUpdateRepository.checkForUpdates()
        }
    }

    companion object {
        const val FOR_YOU_CHIP_LABEL = "For You"
        const val FOR_YOU_QUERY = "__coda_for_you__"
        const val FALLBACK_TOP_HITS_LABEL = "Top Hits"
        const val DEFAULT_CHIP_LABEL = FOR_YOU_CHIP_LABEL
        private const val SEARCH_DEBOUNCE_MS = 350L
        private const val LIBRARY_FILTER_DEBOUNCE_MS = 100L
        private const val WARM_STREAM_DELAY_MS = 900L

        val DISCOVERY_CHIPS: List<DiscoveryChip> = listOf(
            DiscoveryChip("Top Hits", "Top Hits"),
            DiscoveryChip("The Weeknd", "The Weeknd"),
            DiscoveryChip("Billie Eilish", "Billie Eilish"),
            DiscoveryChip("Taylor Swift", "Taylor Swift"),
            DiscoveryChip("Lo-Fi Chill", "Lofi hip hop beats"),
            DiscoveryChip("Electronic", "Electronic Dance"),
            DiscoveryChip("Rock Classics", "Rock classics"),
            DiscoveryChip("Hip-Hop", "Hip Hop Billboard"),
        )

        internal fun buildPersonalizedDiscoveryChips(profile: UserTasteProfile): List<DiscoveryChip> {
            val chips = ArrayList<DiscoveryChip>(8)
            val seenLabels = HashSet<String>()

            fun addChip(label: String, query: String) {
                val clean = label.trim()
                if (clean.isNotEmpty() && seenLabels.add(clean.lowercase(Locale.ROOT))) {
                    chips.add(DiscoveryChip(clean, query))
                }
            }

            addChip(FOR_YOU_CHIP_LABEL, FOR_YOU_QUERY)

            profile.topArtists.take(3).forEach { artist ->
                addChip(artist, artist)
            }
            profile.topGenres.take(2).forEach { genre ->
                addChip("$genre Mix", genre)
            }
            profile.topDecades.take(1).forEach { decade ->
                addChip("${decade}s Hits", "${decade}s hits")
            }
            DISCOVERY_CHIPS.forEach { fallback ->
                if (chips.size < 8) {
                    addChip(fallback.label, fallback.query)
                }
            }
            return chips.take(8)
        }

        val QUICK_EXCLUDED_USAGES: List<String> = listOf(
            "discord",
            "voice_call",
            "navigation",
            "game",
            "assistant",
            "whatsapp",
        )

        val PRESET_PLAYLIST_COLORS: List<String> = listOf(
            "#19E6A0",
            "#00F2FE",
            "#FF007F",
            "#9D4EDD",
            "#E8C77A",
            "#FF7A00",
        )

        private fun resolveUserCountry(): String {
            val country = Locale.getDefault().country.uppercase(Locale.ROOT)
            return if (country.length == 2) country else "US"
        }

        private val FEAT_PAREN_REGEX = Regex("""\(\s*(?:feat\.?|ft\.?)[^)]*\)""", RegexOption.IGNORE_CASE)
        private val FEAT_BRACKET_REGEX = Regex("""\[\s*(?:feat\.?|ft\.?)[^]]*]""", RegexOption.IGNORE_CASE)
        private val NON_ALNUM_REGEX = Regex("""[^\p{L}\p{N}\s]""")
        private val WHITESPACE_REGEX = Regex("""\s+""")
        private val ARTIST_SPLIT_REGEX = Regex("""\s*(?:,|&|/|feat\.?|ft\.?)\s*""", RegexOption.IGNORE_CASE)

        internal fun normalizeSearchText(raw: String): String {
            if (raw.isBlank()) return ""
            return raw.lowercase(Locale.ROOT)
                .replace(FEAT_PAREN_REGEX, "")
                .replace(FEAT_BRACKET_REGEX, "")
                .replace(NON_ALNUM_REGEX, "")
                .replace(WHITESPACE_REGEX, " ")
                .trim()
        }

        private fun splitArtistTokens(artist: String): List<String> {
            return artist.split(ARTIST_SPLIT_REGEX)
                .map(::normalizeSearchText)
                .filter { it.isNotEmpty() }
        }

        fun persistTreeUriPermission(context: Context, uri: Uri) {
            if (!uri.scheme.equals("content", ignoreCase = true)) return
            val rwFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, rwFlags)
            }.recoverCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
    }
}
