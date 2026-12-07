package com.coda.player.viewmodel

import android.content.IntentSender
import android.net.Uri
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import com.coda.player.core.audio.PlaybackController
import com.coda.player.core.database.SettingsRepository
import com.coda.player.core.database.dao.PlayHistoryDao
import com.coda.player.core.database.mapper.toDomain
import com.coda.player.core.library.AffinityEngine
import com.coda.player.core.library.AlbumUtils
import com.coda.player.core.library.ArtistUtils
import com.coda.player.core.library.DeleteFilesResult
import com.coda.player.core.library.LibraryRepository
import com.coda.player.core.library.ListeningInsights
import com.coda.player.core.library.ListeningInsightsEngine
import com.coda.player.core.library.LyricsSearchEngine
import com.coda.player.core.library.PlaylistRepository
import com.coda.player.core.library.TagWritePermissionRequiredException
import com.coda.player.core.library.TasteProfileEngine
import com.coda.player.core.library.UserTasteProfile
import com.coda.player.core.model.AlbumGroup
import com.coda.player.core.model.ArtistGroup
import com.coda.player.core.model.PlaybackUiState
import com.coda.player.core.model.Playlist
import com.coda.player.core.model.SmartPlaylistRuleType
import com.coda.player.core.model.TagUpdate
import com.coda.player.core.model.TopTracksRange
import com.coda.player.core.model.Track
import com.coda.player.core.ui.components.CodaToastMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Column sort options for library track tables.
 */
enum class LibrarySortField(val label: String) {
    DEFAULT("Default"),
    TITLE("Title"),
    ARTIST("Artist"),
    ALBUM("Album"),
    DURATION("Duration"),
}

/**
 * Smart playlist summary card & drill-down model.
 */
data class SmartPlaylistItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val ruleType: SmartPlaylistRuleType?,
    val tracks: List<Track>,
)

/**
 * Pending Scoped Storage IntentSender requiring Activity user consent.
 */
sealed interface PendingIntentSenderEvent {
    val intentSender: IntentSender

    data class DeleteConsent(
        override val intentSender: IntentSender,
        val pendingTrackIds: List<String>,
        val alreadyDeletedTrackIds: List<String> = emptyList(),
    ) : PendingIntentSenderEvent

    data class TagWriteConsent(
        override val intentSender: IntentSender,
        val trackId: String,
        val pendingUpdate: TagUpdate,
        val pendingCoverBytes: ByteArray?,
    ) : PendingIntentSenderEvent
}

/**
 * Status of an in-progress or failed tag-edit operation.
 */
data class TagEditUiState(
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val savedTrackId: String? = null,
)

/**
 * Central ViewModel for CODA's library views: Songs, Albums, Artists, Top Tracks,
 * Playlists, Liked Songs, multi-select batch actions, M3U import/export, tag editing,
 * and Scoped Storage deletion/consent handling.
 */
@OptIn(UnstableApi::class)
@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val playlistRepository: PlaylistRepository,
    private val playbackController: PlaybackController,
    private val playHistoryDao: PlayHistoryDao,
    private val settingsRepository: SettingsRepository,
    private val listenTogetherCoordinator: ListenTogetherCoordinator?,
) : ViewModel() {

    constructor(
        libraryRepository: LibraryRepository,
        playlistRepository: PlaylistRepository,
        playbackController: PlaybackController,
        playHistoryDao: PlayHistoryDao,
        settingsRepository: SettingsRepository,
    ) : this(
        libraryRepository = libraryRepository,
        playlistRepository = playlistRepository,
        playbackController = playbackController,
        playHistoryDao = playHistoryDao,
        settingsRepository = settingsRepository,
        listenTogetherCoordinator = null,
    )

    val tracks: StateFlow<List<Track>> = libraryRepository.tracks

    val isListenTogetherActive: StateFlow<Boolean> =
        listenTogetherCoordinator?.uiState
            ?.map { it.isActive }
            ?.stateIn(viewModelScope, SharingStarted.Eagerly, false)
            ?: MutableStateFlow(false).asStateFlow()

    val isScanning: StateFlow<Boolean> = libraryRepository.isScanning

    val playbackState: StateFlow<PlaybackUiState> = playbackController.playbackState

    val playlists: StateFlow<List<Playlist>> = playlistRepository.playlists
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val likedIds: StateFlow<Set<String>> = playlistRepository.likedTrackIds
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val musicDirectories: StateFlow<List<String>> = settingsRepository.appSettings
        .map { it.musicDirectories }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _sortField = MutableStateFlow(LibrarySortField.DEFAULT)
    val sortField: StateFlow<LibrarySortField> = _sortField.asStateFlow()

    private val _sortAscending = MutableStateFlow(true)
    val sortAscending: StateFlow<Boolean> = _sortAscending.asStateFlow()

    private val _topTracksRange = MutableStateFlow(TopTracksRange.ALL_TIME)
    val topTracksRange: StateFlow<TopTracksRange> = _topTracksRange.asStateFlow()

    private val _selectedTrackIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedTrackIds: StateFlow<Set<String>> = _selectedTrackIds.asStateFlow()

    private val _locateTrackFlashId = MutableStateFlow<String?>(null)
    val locateTrackFlashId: StateFlow<String?> = _locateTrackFlashId.asStateFlow()

    private val _pendingIntentSender = MutableStateFlow<PendingIntentSenderEvent?>(null)
    val pendingIntentSender: StateFlow<PendingIntentSenderEvent?> = _pendingIntentSender.asStateFlow()

    private val _tagEditState = MutableStateFlow(TagEditUiState())
    val tagEditState: StateFlow<TagEditUiState> = _tagEditState.asStateFlow()

    private val _toastEvents = MutableSharedFlow<CodaToastMessage>(extraBufferCapacity = 16)
    val toastEvents: SharedFlow<CodaToastMessage> = _toastEvents.asSharedFlow()

    val displayedTracks: StateFlow<List<Track>> = combine(
        tracks,
        searchQuery,
        sortField,
        sortAscending,
    ) { allTracks, query, field, ascending ->
        val filtered = if (query.isBlank()) {
            allTracks
        } else {
            LyricsSearchEngine.searchTracks(allTracks, query).map { it.track }
        }
        sortTrackList(filtered, field, ascending)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val albumGroups: StateFlow<List<AlbumGroup>> = tracks
        .map { AlbumUtils.groupTracksIntoAlbums(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val artistGroups: StateFlow<List<ArtistGroup>> = tracks
        .map { ArtistUtils.groupTracksByArtist(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val topTracks: StateFlow<List<Track>> = combine(
        tracks,
        playHistoryDao.observePlayHistory(),
        likedIds,
        playlists,
        topTracksRange,
    ) { allTracks, historyEntities, liked, allPlaylists, range ->
        val trackDurations = allTracks.associate { it.id to it.durationSec }
        val events = historyEntities.map { entity ->
            entity.toDomain().copy(
                trackDurationSec = trackDurations[entity.trackId] ?: 0.0,
            )
        }
        AffinityEngine.rankTopTracks(
            tracks = allTracks,
            events = events,
            likedTrackIds = liked,
            playlists = allPlaylists,
            timeRange = range,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val smartPlaylists: StateFlow<List<SmartPlaylistItem>> = combine(
        tracks,
        topTracks,
        playHistoryDao.observePlayHistory(),
    ) { _, topRanked, _ ->
        buildSmartPlaylists(topRanked)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val dailyMixes: StateFlow<List<SmartPlaylistItem>> = combine(
        tracks,
        artistGroups,
        topTracks,
    ) { allTracks, artists, topRanked ->
        buildDailyMixes(allTracks, artists, topRanked)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val tasteProfile: StateFlow<UserTasteProfile> = combine(
        tracks,
        likedIds,
        playlists,
        playHistoryDao.observePlayHistory(),
    ) { allTracks, liked, allPlaylists, historyEntities ->
        val events = historyEntities.map { it.toDomain() }
        TasteProfileEngine.buildProfile(
            tracks = allTracks,
            likedTrackIds = liked,
            playlists = allPlaylists,
            events = events,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, UserTasteProfile())

    val listeningInsights: StateFlow<ListeningInsights> = combine(
        tracks,
        likedIds,
        playHistoryDao.observePlayHistory(),
    ) { allTracks, liked, historyEntities ->
        val trackDurations = allTracks.associate { it.id to it.durationSec }
        val events = historyEntities.map { entity ->
            entity.toDomain().copy(
                trackDurationSec = trackDurations[entity.trackId] ?: 0.0,
            )
        }
        ListeningInsightsEngine.compute(
            tracks = allTracks,
            events = events,
            likedTrackIds = liked,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ListeningInsights())

    private var locateFlashJob: Job? = null

    init {
        viewModelScope.launch {
            runCatching { libraryRepository.hydrateCache() }
        }
    }

    fun scanLibrary() {
        viewModelScope.launch {
            val scanned = runCatching { libraryRepository.scanLibrary() }.getOrElse { emptyList() }
            emitToast(
                title = "Library Scan Complete",
                subtitle = "${scanned.size} tracks indexed",
            )
        }
    }

    fun addMusicDirectory(uri: Uri) {
        viewModelScope.launch {
            runCatching { libraryRepository.addMusicDirectory(uri, rescan = true) }
                .onSuccess {
                    emitToast(
                        title = "Music Folder Added",
                        subtitle = uri.lastPathSegment ?: uri.toString(),
                    )
                }
                .onFailure { err ->
                    emitToast(
                        title = "Could Not Add Folder",
                        subtitle = err.message ?: "Unknown error",
                    )
                }
        }
    }

    fun removeMusicDirectory(uri: Uri) {
        viewModelScope.launch {
            runCatching { libraryRepository.removeMusicDirectory(uri) }
                .onSuccess {
                    emitToast(
                        title = "Music Folder Removed",
                        subtitle = uri.lastPathSegment ?: uri.toString(),
                    )
                }
        }
    }

    fun importExternalAudio(uri: Uri, autoPlay: Boolean = false) {
        viewModelScope.launch {
            val imported = runCatching { libraryRepository.importExternalAudio(uri) }.getOrNull()
            if (imported != null) {
                if (autoPlay) {
                    playbackController.playTrack(imported, listOf(imported))
                }
                emitToast(
                    title = if (autoPlay) "Playing Imported Track" else "Imported Track",
                    subtitle = "${imported.title} • ${imported.artist}",
                    coverArt = imported.coverArt,
                )
            } else {
                emitToast(
                    title = "Import Failed",
                    subtitle = "Unsupported or unreadable audio file",
                )
            }
        }
    }

    fun importExternalAudioBatch(uris: List<Uri>, autoPlayFirst: Boolean = true) {
        if (uris.isEmpty()) return
        if (uris.size == 1) {
            importExternalAudio(uris.first(), autoPlay = autoPlayFirst)
            return
        }
        viewModelScope.launch {
            val importedTracks = uris.mapNotNull { uri ->
                runCatching { libraryRepository.importExternalAudio(uri) }.getOrNull()
            }
            if (importedTracks.isNotEmpty()) {
                val first = importedTracks.first()
                if (autoPlayFirst) {
                    playbackController.playTrack(first, importedTracks)
                }
                emitToast(
                    title = if (autoPlayFirst) "Playing ${first.title}" else "Imported ${importedTracks.size} Tracks",
                    subtitle = "${importedTracks.size} audio files added to library",
                    coverArt = first.coverArt,
                )
            } else {
                emitToast(
                    title = "Import Failed",
                    subtitle = "No supported audio files found",
                )
            }
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun onSortClick(field: LibrarySortField) {
        if (field == LibrarySortField.DEFAULT) {
            resetSort()
            return
        }
        if (_sortField.value == field) {
            if (_sortAscending.value) {
                _sortAscending.value = false
            } else {
                _sortField.value = LibrarySortField.DEFAULT
                _sortAscending.value = true
            }
        } else {
            _sortField.value = field
            _sortAscending.value = true
        }
    }

    fun setSort(field: LibrarySortField, ascending: Boolean) {
        _sortField.value = field
        _sortAscending.value = ascending
    }

    fun resetSort() {
        _sortField.value = LibrarySortField.DEFAULT
        _sortAscending.value = true
    }

    fun setTopTracksRange(range: TopTracksRange) {
        _topTracksRange.value = range
    }

    fun toggleTrackSelection(trackId: String) {
        _selectedTrackIds.value = _selectedTrackIds.value.toMutableSet().apply {
            if (!add(trackId)) remove(trackId)
        }
    }

    fun selectRangeTo(anchorId: String, targetId: String, orderedTrackIds: List<String>) {
        val anchorIdx = orderedTrackIds.indexOf(anchorId)
        val targetIdx = orderedTrackIds.indexOf(targetId)
        if (anchorIdx == -1 || targetIdx == -1) {
            toggleTrackSelection(targetId)
            return
        }
        val start = minOf(anchorIdx, targetIdx)
        val end = maxOf(anchorIdx, targetIdx)
        val next = _selectedTrackIds.value.toMutableSet()
        for (i in start..end) {
            next.add(orderedTrackIds[i])
        }
        _selectedTrackIds.value = next
    }

    fun selectAllTracks(trackIds: List<String>) {
        _selectedTrackIds.value = trackIds.toSet()
    }

    fun clearSelection() {
        _selectedTrackIds.value = emptySet()
    }

    fun toggleLike(trackId: String) {
        viewModelScope.launch {
            playlistRepository.toggleLike(trackId)
        }
    }

    fun likeSelectedTracks(trackIds: Collection<String>) {
        if (trackIds.isEmpty()) return
        viewModelScope.launch {
            val currentLiked = likedIds.value
            val allAlreadyLiked = trackIds.all { it in currentLiked }
            for (id in trackIds) {
                val isLiked = id in currentLiked
                if (allAlreadyLiked && isLiked) {
                    playlistRepository.toggleLike(id)
                } else if (!allAlreadyLiked && !isLiked) {
                    playlistRepository.toggleLike(id)
                }
            }
            emitToast(
                title = if (allAlreadyLiked) "Removed from Liked Songs" else "Added to Liked Songs",
                subtitle = "${trackIds.size} ${if (trackIds.size == 1) "song" else "songs"}",
            )
        }
    }

    fun createPlaylist(
        name: String,
        description: String? = null,
        trackIds: List<String> = emptyList(),
        coverColor: String? = null,
        coverImageBytes: ByteArray? = null,
        onCreated: ((Playlist) -> Unit)? = null,
    ) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return
        viewModelScope.launch {
            val created = playlistRepository.createPlaylist(
                name = trimmedName,
                description = description,
                trackIds = trackIds,
                coverColor = coverColor,
                coverImageBytes = coverImageBytes,
            )
            emitToast(
                title = "Playlist Created",
                subtitle = "${created.name} • ${created.trackIds.size} tracks",
            )
            onCreated?.invoke(created)
        }
    }

    fun updatePlaylist(
        playlistId: String,
        name: String? = null,
        description: String? = null,
        coverColor: String? = null,
        coverImageBytes: ByteArray? = null,
        clearCoverArt: Boolean = false,
    ) {
        viewModelScope.launch {
            val updated = playlistRepository.updatePlaylist(
                playlistId = playlistId,
                name = name,
                description = description,
                coverColor = coverColor,
                coverImageBytes = coverImageBytes,
                clearCoverArt = clearCoverArt,
            )
            if (updated != null) {
                emitToast(
                    title = "Playlist Updated",
                    subtitle = updated.name,
                    coverArt = updated.coverArt,
                )
            }
        }
    }

    fun deletePlaylist(playlistId: String) {
        viewModelScope.launch {
            playlistRepository.deletePlaylist(playlistId)
            emitToast(title = "Playlist Deleted")
        }
    }

    fun addTracksToPlaylist(playlistId: String, trackIds: List<String>) {
        if (trackIds.isEmpty()) return
        viewModelScope.launch {
            playlistRepository.addTracksToPlaylist(playlistId, trackIds)
            val playlistName = playlists.value.firstOrNull { it.id == playlistId }?.name ?: "Playlist"
            emitToast(
                title = "Added to $playlistName",
                subtitle = "${trackIds.size} ${if (trackIds.size == 1) "track" else "tracks"}",
            )
        }
    }

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        viewModelScope.launch {
            playlistRepository.removeTracksFromPlaylist(playlistId, listOf(trackId))
            emitToast(title = "Removed from Playlist")
        }
    }

    fun removeTracksFromPlaylist(playlistId: String, trackIds: Collection<String>) {
        if (trackIds.isEmpty()) return
        viewModelScope.launch {
            playlistRepository.removeTracksFromPlaylist(playlistId, trackIds)
            emitToast(
                title = "Removed from Playlist",
                subtitle = "${trackIds.size} ${if (trackIds.size == 1) "track" else "tracks"}",
            )
        }
    }

    fun reorderPlaylistTracks(playlistId: String, orderedIds: List<String>) {
        viewModelScope.launch {
            playlistRepository.reorderTracks(playlistId, orderedIds)
        }
    }

    fun movePlaylistTrack(playlistId: String, fromIndex: Int, toIndex: Int) {
        val playlist = playlists.value.firstOrNull { it.id == playlistId } ?: return
        val ids = playlist.trackIds.toMutableList()
        if (fromIndex !in ids.indices || toIndex !in ids.indices || fromIndex == toIndex) return
        val moved = ids.removeAt(fromIndex)
        ids.add(toIndex, moved)
        reorderPlaylistTracks(playlistId, ids)
    }

    fun importM3u(uri: Uri) {
        viewModelScope.launch {
            playlistRepository.importM3u(uri)
                .onSuccess { result ->
                    if (result.playlist != null) {
                        emitToast(
                            title = "Imported ${result.playlistName}",
                            subtitle = "${result.matchedCount} of ${result.totalInFile} tracks matched",
                        )
                    } else {
                        emitToast(
                            title = "No Tracks Matched",
                            subtitle = "0 of ${result.totalInFile} entries found in library",
                        )
                    }
                }
                .onFailure { err ->
                    emitToast(
                        title = "Import Failed",
                        subtitle = err.message ?: "Unable to parse M3U file",
                    )
                }
        }
    }

    fun exportM3u(playlistId: String, outputUri: Uri) {
        viewModelScope.launch {
            playlistRepository.exportM3u(playlistId, outputUri)
                .onSuccess { count ->
                    val name = playlists.value.firstOrNull { it.id == playlistId }?.name ?: "Playlist"
                    emitToast(
                        title = "Exported $name",
                        subtitle = "$count ${if (count == 1) "track" else "tracks"} written to M3U8",
                    )
                }
                .onFailure { err ->
                    emitToast(
                        title = "Export Failed",
                        subtitle = err.message ?: "Unable to write M3U8 file",
                    )
                }
        }
    }

    fun saveTopTracksAsPlaylist(name: String? = null) {
        val ranked = topTracks.value
        if (ranked.isEmpty()) return
        val rangeLabel = _topTracksRange.value.label
        val resolvedName = name?.trim()?.takeIf { it.isNotEmpty() } ?: "Top Tracks ($rangeLabel)"
        val ids = ranked.map { it.id }
        createPlaylist(
            name = resolvedName,
            description = "Your personal $rangeLabel listening affinity mix • ${ids.size} tracks",
            trackIds = ids,
            coverColor = "#E5B869",
        )
    }

    fun saveAlbumAsPlaylist(album: AlbumGroup, onCreatedOrFound: ((Playlist) -> Unit)? = null) {
        val ids = album.tracks.map { it.id }
        val existing = playlists.value.firstOrNull { pl ->
            pl.name.equals(album.name, ignoreCase = true) &&
                pl.trackIds.size == ids.size &&
                ids.all { it in pl.trackIds }
        }
        if (existing != null) {
            onCreatedOrFound?.invoke(existing)
            return
        }
        createPlaylist(
            name = album.name,
            description = "${album.releaseType.label} by ${album.artist} • ${ids.size} tracks",
            trackIds = ids,
            coverColor = "#19E6A0",
            onCreated = onCreatedOrFound,
        )
    }

    fun saveArtistAsPlaylist(artist: ArtistGroup, onCreatedOrFound: ((Playlist) -> Unit)? = null) {
        val ids = artist.tracks.map { it.id }
        val existing = playlists.value.firstOrNull { pl ->
            pl.name.equals(artist.name, ignoreCase = true) &&
                pl.trackIds.size == ids.size &&
                ids.all { it in pl.trackIds }
        }
        if (existing != null) {
            onCreatedOrFound?.invoke(existing)
            return
        }
        createPlaylist(
            name = artist.name,
            description = "Complete collection of ${ids.size} songs including ${artist.name}",
            trackIds = ids,
            coverColor = "#00C2FF",
            onCreated = onCreatedOrFound,
        )
    }

    fun clearTagEditState() {
        _tagEditState.value = TagEditUiState()
    }

    fun updateTrackTags(
        trackId: String,
        update: TagUpdate,
        coverBytes: ByteArray? = null,
    ) {
        viewModelScope.launch {
            _tagEditState.value = TagEditUiState(isSaving = true)
            val result = libraryRepository.updateTrackTags(trackId, update, coverBytes)
            result.fold(
                onSuccess = { updatedTrack ->
                    playbackController.updateTrackMetadata(updatedTrack)
                    _tagEditState.value = TagEditUiState(
                        isSaving = false,
                        savedTrackId = updatedTrack.id,
                    )
                    emitToast(
                        title = "Track Tags Updated",
                        subtitle = "${updatedTrack.title} • ${updatedTrack.artist}",
                        coverArt = updatedTrack.coverArt,
                    )
                },
                onFailure = { error ->
                    if (error is TagWritePermissionRequiredException) {
                        _tagEditState.value = TagEditUiState(isSaving = false)
                        _pendingIntentSender.value = PendingIntentSenderEvent.TagWriteConsent(
                            intentSender = error.intentSender,
                            trackId = trackId,
                            pendingUpdate = update,
                            pendingCoverBytes = coverBytes,
                        )
                    } else {
                        _tagEditState.value = TagEditUiState(
                            isSaving = false,
                            errorMessage = error.message ?: "Failed to update track tags",
                        )
                    }
                },
            )
        }
    }

    fun removeTracksFromLibrary(ids: List<String>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            cleanupTrackReferences(ids)
            libraryRepository.removeTracksFromLibrary(ids)
            _selectedTrackIds.value = _selectedTrackIds.value - ids.toSet()
            emitToast(
                title = "Removed from Library",
                subtitle = "${ids.size} ${if (ids.size == 1) "track" else "tracks"} removed",
            )
        }
    }

    fun deleteTrackFiles(ids: List<String>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            for (id in ids) {
                playbackController.removeTrackFromQueues(id)
            }
            when (val res = libraryRepository.deleteTrackFiles(ids)) {
                is DeleteFilesResult.Success -> {
                    cleanupPlaylistsForDeletedTracks(res.deletedTrackIds)
                    _selectedTrackIds.value = _selectedTrackIds.value - res.deletedTrackIds.toSet()
                    emitToast(
                        title = "Deleted Permanently",
                        subtitle = "${res.deletedTrackIds.size} ${if (res.deletedTrackIds.size == 1) "file" else "files"} removed from device",
                    )
                }
                is DeleteFilesResult.RequiresUserConsent -> {
                    if (res.alreadyDeletedTrackIds.isNotEmpty()) {
                        cleanupPlaylistsForDeletedTracks(res.alreadyDeletedTrackIds)
                        _selectedTrackIds.value = _selectedTrackIds.value - res.alreadyDeletedTrackIds.toSet()
                    }
                    _pendingIntentSender.value = PendingIntentSenderEvent.DeleteConsent(
                        intentSender = res.intentSender,
                        pendingTrackIds = res.pendingTrackIds,
                        alreadyDeletedTrackIds = res.alreadyDeletedTrackIds,
                    )
                }
                is DeleteFilesResult.PartialFailure -> {
                    if (res.deletedTrackIds.isNotEmpty()) {
                        cleanupPlaylistsForDeletedTracks(res.deletedTrackIds)
                        _selectedTrackIds.value = _selectedTrackIds.value - res.deletedTrackIds.toSet()
                    }
                    val firstErr = res.errors.values.firstOrNull() ?: "Some files could not be deleted"
                    emitToast(
                        title = "Delete Partial Failure",
                        subtitle = firstErr,
                    )
                }
            }
        }
    }

    fun consumeIntentSenderResult(granted: Boolean = true) {
        val pending = _pendingIntentSender.value ?: return
        _pendingIntentSender.value = null

        if (!granted) {
            emitToast(
                title = "Permission Cancelled",
                subtitle = "Storage consent was not granted",
            )
            return
        }

        when (pending) {
            is PendingIntentSenderEvent.DeleteConsent -> {
                viewModelScope.launch {
                    libraryRepository.completePendingFileDeletion(pending.pendingTrackIds)
                    cleanupPlaylistsForDeletedTracks(pending.pendingTrackIds)
                    _selectedTrackIds.value = _selectedTrackIds.value - pending.pendingTrackIds.toSet()
                    val total = pending.alreadyDeletedTrackIds.size + pending.pendingTrackIds.size
                    emitToast(
                        title = "Deleted Permanently",
                        subtitle = "$total ${if (total == 1) "file" else "files"} deleted",
                    )
                }
            }
            is PendingIntentSenderEvent.TagWriteConsent -> {
                updateTrackTags(
                    trackId = pending.trackId,
                    update = pending.pendingUpdate,
                    coverBytes = pending.pendingCoverBytes,
                )
            }
        }
    }

    fun onLocateTrack(trackId: String) {
        if (trackId.isBlank()) return
        val visible = displayedTracks.value.any { it.id == trackId }
        if (!visible && _searchQuery.value.isNotBlank()) {
            _searchQuery.value = ""
        }
        _locateTrackFlashId.value = trackId
        locateFlashJob?.cancel()
        locateFlashJob = viewModelScope.launch {
            delay(1800L)
            if (_locateTrackFlashId.value == trackId) {
                _locateTrackFlashId.value = null
            }
        }
    }

    fun clearLocateTrackFlash() {
        locateFlashJob?.cancel()
        _locateTrackFlashId.value = null
    }

    fun playTrack(
        track: Track,
        contextQueue: List<Track>? = null,
        sourcePlaylistId: String? = null,
    ) {
        playbackController.playTrack(track, contextQueue, sourcePlaylistId)
    }

    fun togglePlayPause() {
        playbackController.togglePlayPause()
    }

    fun playShuffle(contextTracks: List<Track>, sourcePlaylistId: String? = null) {
        if (contextTracks.isEmpty()) return
        if (!playbackController.playbackState.value.isShuffle) {
            playbackController.toggleShuffle()
        }
        playFreshPick(contextTracks, sourcePlaylistId)
    }

    fun playRandom(contextTracks: List<Track>, sourcePlaylistId: String? = null) {
        if (contextTracks.isEmpty()) return
        val chosen = playFreshPick(contextTracks, sourcePlaylistId)
        if (chosen != null) {
            emitToast(
                title = "Playing Random Track",
                subtitle = "${chosen.title} • ${chosen.artist}",
                coverArt = chosen.coverArt,
            )
        }
    }

    fun playTasteWeightedRandom(sourcePlaylistId: String = "for_you_mix") {
        val allTracks = tracks.value
        if (allTracks.isEmpty()) return
        val currentId = playbackController.playbackState.value.currentTrack?.id
        val chosen = TasteProfileEngine.selectWeightedRandomTrack(
            tracks = allTracks,
            profile = tasteProfile.value,
            currentTrackId = currentId,
        ) ?: return
        val orderedRest = allTracks.filterNot { it.id == chosen.id }.shuffled()
        playbackController.playTrack(chosen, listOf(chosen) + orderedRest, sourcePlaylistId)
        emitToast(
            title = "Picked For Your Taste",
            subtitle = "${chosen.title} • ${chosen.artist}",
            coverArt = chosen.coverArt,
        )
    }

    private fun playFreshPick(contextTracks: List<Track>, sourcePlaylistId: String?): Track? {
        if (sourcePlaylistId == null) {
            return playbackController.playFreshRandom(contextTracks)
        }
        val currentId = playbackController.playbackState.value.currentTrack?.id
        val pool = if (contextTracks.size > 1 && currentId != null) {
            contextTracks.filterNot { it.id == currentId }
        } else {
            contextTracks
        }
        val chosen = pool.randomOrNull() ?: return null
        playbackController.playTrack(chosen, contextTracks, sourcePlaylistId)
        return chosen
    }

    fun enqueueAdd(tracksToAdd: List<Track>) {
        if (tracksToAdd.isEmpty()) return
        playbackController.enqueueAdd(tracksToAdd)
        listenTogetherCoordinator?.notifyHostPlaybackChanged()
        emitToast(
            title = "Added to Queue",
            subtitle = if (tracksToAdd.size == 1) {
                "${tracksToAdd[0].title} • ${tracksToAdd[0].artist}"
            } else {
                "${tracksToAdd.size} tracks queued"
            },
            coverArt = tracksToAdd.firstOrNull()?.coverArt,
        )
    }

    fun addToRoomQueue(track: Track) {
        if (listenTogetherCoordinator?.addTrackToRoomQueue(track) == true) {
            emitToast(
                title = "Added to Room Queue",
                subtitle = track.title,
                coverArt = track.coverArt,
            )
        }
    }

    fun enqueueNext(tracksToPlayNext: List<Track>) {
        if (tracksToPlayNext.isEmpty()) return
        playbackController.enqueueNext(tracksToPlayNext)
        listenTogetherCoordinator?.notifyHostPlaybackChanged()
        emitToast(
            title = "Playing Next",
            subtitle = if (tracksToPlayNext.size == 1) {
                tracksToPlayNext[0].title
            } else {
                "${tracksToPlayNext.size} tracks added next"
            },
            coverArt = tracksToPlayNext.firstOrNull()?.coverArt,
        )
    }

    private suspend fun buildSmartPlaylists(topRanked: List<Track>): List<SmartPlaylistItem> {
        val recentAdded = runCatching {
            playlistRepository.evaluateSmartPlaylist(SmartPlaylistRuleType.RECENTLY_ADDED)
        }.getOrDefault(emptyList())
        val recentPlayed = runCatching {
            playlistRepository.evaluateSmartPlaylist(SmartPlaylistRuleType.RECENTLY_PLAYED)
        }.getOrDefault(emptyList())
        val neverPlayed = runCatching {
            playlistRepository.evaluateSmartPlaylist(SmartPlaylistRuleType.NEVER_PLAYED)
        }.getOrDefault(emptyList())
        val mostPlayed = runCatching {
            playlistRepository.evaluateSmartPlaylist(SmartPlaylistRuleType.MOST_PLAYED)
        }.getOrDefault(emptyList())

        return listOf(
            SmartPlaylistItem(
                id = "smart:${SmartPlaylistRuleType.RECENTLY_ADDED.wireValue}",
                title = SmartPlaylistRuleType.RECENTLY_ADDED.defaultTitle,
                subtitle = "Added in the last 30 days",
                ruleType = SmartPlaylistRuleType.RECENTLY_ADDED,
                tracks = recentAdded,
            ),
            SmartPlaylistItem(
                id = "smart:${SmartPlaylistRuleType.RECENTLY_PLAYED.wireValue}",
                title = SmartPlaylistRuleType.RECENTLY_PLAYED.defaultTitle,
                subtitle = "Your latest playback history",
                ruleType = SmartPlaylistRuleType.RECENTLY_PLAYED,
                tracks = recentPlayed,
            ),
            SmartPlaylistItem(
                id = "smart:${SmartPlaylistRuleType.NEVER_PLAYED.wireValue}",
                title = SmartPlaylistRuleType.NEVER_PLAYED.defaultTitle,
                subtitle = "Unheard tracks waiting to be discovered",
                ruleType = SmartPlaylistRuleType.NEVER_PLAYED,
                tracks = neverPlayed,
            ),
            SmartPlaylistItem(
                id = "smart:${SmartPlaylistRuleType.MOST_PLAYED.wireValue}",
                title = SmartPlaylistRuleType.MOST_PLAYED.defaultTitle,
                subtitle = "Highest play counts in your library",
                ruleType = SmartPlaylistRuleType.MOST_PLAYED,
                tracks = mostPlayed,
            ),
            SmartPlaylistItem(
                id = "smart:top_played_mix",
                title = "Top Played Mix",
                subtitle = "Affinity-ranked favorites",
                ruleType = null,
                tracks = topRanked,
            ),
        )
    }

    private fun buildDailyMixes(
        allTracks: List<Track>,
        artists: List<ArtistGroup>,
        topRanked: List<Track>,
    ): List<SmartPlaylistItem> {
        if (allTracks.isEmpty()) return emptyList()

        val eligibleArtists = artists
            .filter { it.tracks.isNotEmpty() && !it.isChannelOrLabel }
            .sortedWith(compareByDescending<ArtistGroup> { it.tracks.size }.thenBy { it.name.lowercase() })
            .ifEmpty {
                artists.filter { it.tracks.isNotEmpty() }
                    .sortedByDescending { it.tracks.size }
            }

        val mixes = mutableListOf<SmartPlaylistItem>()
        val topPool = (topRanked + allTracks).distinctBy { it.id }

        // Daily Mix 1: anchor around primary artists or top-ranked rotation
        if (eligibleArtists.isNotEmpty()) {
            val primaryArtists = eligibleArtists.take(2)
            val mix1Tracks = primaryArtists.flatMap { it.tracks }.distinctBy { it.id }.take(25)
            val artistNames = primaryArtists.joinToString(", ") { it.name }
            mixes += SmartPlaylistItem(
                id = "mix:daily_1",
                title = "Daily Mix 1",
                subtitle = "$artistNames & favorites",
                ruleType = null,
                tracks = mix1Tracks,
            )
        }

        // Daily Mix 2: secondary artist cluster for variety
        if (eligibleArtists.size >= 3) {
            val nextArtists = eligibleArtists.drop(2).take(3)
            val mix2Tracks = nextArtists.flatMap { it.tracks }.distinctBy { it.id }.take(25)
            val artistNames = nextArtists.joinToString(", ") { it.name }
            mixes += SmartPlaylistItem(
                id = "mix:daily_2",
                title = "Daily Mix 2",
                subtitle = "$artistNames & more",
                ruleType = null,
                tracks = mix2Tracks,
            )
        }

        // Late Night / Extended Mix: longer tracks (>= 3.5 min) or fallback top discovery
        val chillTracks = topPool
            .filter { it.durationSec >= 210.0 }
            .ifEmpty { topPool }
            .take(25)
        if (chillTracks.isNotEmpty()) {
            val chillArtists = chillTracks
                .map { it.artist }
                .filter { it.isNotBlank() && it != "Unknown Artist" }
                .distinct()
                .take(3)
                .joinToString(", ")
                .ifBlank { "Curated from your library" }
            mixes += SmartPlaylistItem(
                id = "mix:late_night",
                title = "Late Night Mix",
                subtitle = chillArtists,
                ruleType = null,
                tracks = chillTracks,
            )
        }

        return mixes
    }

    private suspend fun cleanupTrackReferences(ids: List<String>) {
        for (id in ids) {
            playbackController.removeTrackFromQueues(id)
        }
        cleanupPlaylistsForDeletedTracks(ids)
    }

    private suspend fun cleanupPlaylistsForDeletedTracks(ids: List<String>) {
        if (ids.isEmpty()) return
        val idSet = ids.toSet()
        val allPlaylists = runCatching { playlistRepository.getAllPlaylists() }.getOrDefault(playlists.value)
        for (pl in allPlaylists) {
            if (pl.trackIds.any { it in idSet }) {
                playlistRepository.removeTracksFromPlaylist(pl.id, idSet)
            }
        }
    }

    private fun emitToast(
        title: String,
        subtitle: String = "",
        coverArt: String? = null,
    ) {
        _toastEvents.tryEmit(
            CodaToastMessage(
                title = title,
                subtitle = subtitle,
                coverArt = coverArt,
            ),
        )
    }

    companion object {
        fun sortTrackList(
            tracks: List<Track>,
            sortField: LibrarySortField,
            ascending: Boolean,
        ): List<Track> {
            if (sortField == LibrarySortField.DEFAULT) return tracks
            val comparator = when (sortField) {
                LibrarySortField.DEFAULT -> return tracks
                LibrarySortField.TITLE -> compareBy<Track>(
                    { it.title.lowercase() },
                    { it.artist.lowercase() },
                )
                LibrarySortField.ARTIST -> compareBy<Track>(
                    { it.artist.lowercase() },
                    { it.title.lowercase() },
                )
                LibrarySortField.ALBUM -> compareBy<Track>(
                    { it.album.lowercase() },
                    { it.discNumber ?: 1 },
                    { it.trackNumber ?: Int.MAX_VALUE },
                    { it.title.lowercase() },
                )
                LibrarySortField.DURATION -> compareBy<Track>(
                    { it.durationSec },
                    { it.title.lowercase() },
                )
            }
            return tracks.sortedWith(if (ascending) comparator else comparator.reversed())
        }
    }
}
