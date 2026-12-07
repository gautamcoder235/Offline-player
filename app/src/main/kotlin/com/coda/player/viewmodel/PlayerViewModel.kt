package com.coda.player.viewmodel

import android.annotation.SuppressLint
import android.content.Context
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import com.coda.player.core.audio.PlaybackController
import com.coda.player.core.audio.timer.SleepTimerState
import com.coda.player.core.library.LibraryRepository
import com.coda.player.core.library.PlaylistRepository
import com.coda.player.core.model.AudioOutputDevice
import com.coda.player.core.model.EqualizerPreset
import com.coda.player.core.model.EqualizerState
import com.coda.player.core.model.ListenTogetherCommandAction
import com.coda.player.core.model.ListenTogetherReactionItem
import com.coda.player.core.model.ListenTogetherRole
import com.coda.player.core.model.ListenTogetherUiState
import com.coda.player.core.model.LyricsDocument
import com.coda.player.core.model.OnlineTrackResult
import com.coda.player.core.model.PlaybackUiState
import com.coda.player.core.model.QueueUiState
import com.coda.player.core.model.RepeatMode
import com.coda.player.core.model.SmartPlaybackStatus
import com.coda.player.core.model.Track
import com.coda.player.core.model.VisualizerFrame
import com.coda.player.core.online.LrcParser
import com.coda.player.core.online.LyricsRepository
import com.coda.player.core.online.OnlineSearchRepository
import com.coda.player.core.online.listentogether.ListenTogetherCrypto
import com.coda.player.core.ui.palette.ArtworkPaletteExtractor
import com.coda.player.core.ui.palette.ExtractedArtworkPalette
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import kotlin.math.roundToLong

/**
 * Primary playback, queue, equalizer, sleep-timer, visualizer, and lyrics ViewModel.
 */
@OptIn(UnstableApi::class)
@HiltViewModel
class PlayerViewModel(
    @field:SuppressLint("StaticFieldLeak")
    private val context: Context?,
    private val playbackController: PlaybackController,
    private val playlistRepository: PlaylistRepository,
    private val libraryRepository: LibraryRepository,
    private val onlineSearchRepository: OnlineSearchRepository,
    private val lyricsRepository: LyricsRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val listenTogetherCoordinator: ListenTogetherCoordinator? = null,
) : ViewModel() {

    @Inject
    constructor(
        @ApplicationContext context: Context,
        playbackController: PlaybackController,
        playlistRepository: PlaylistRepository,
        libraryRepository: LibraryRepository,
        onlineSearchRepository: OnlineSearchRepository,
        lyricsRepository: LyricsRepository,
        listenTogetherCoordinator: ListenTogetherCoordinator,
    ) : this(
        context = context,
        playbackController = playbackController,
        playlistRepository = playlistRepository,
        libraryRepository = libraryRepository,
        onlineSearchRepository = onlineSearchRepository,
        lyricsRepository = lyricsRepository,
        ioDispatcher = Dispatchers.IO,
        listenTogetherCoordinator = listenTogetherCoordinator,
    )

    val playbackState: StateFlow<PlaybackUiState> = playbackController.playbackState
    val queueState: StateFlow<QueueUiState> = playbackController.queueState
    val visualizerFrame: StateFlow<VisualizerFrame> = playbackController.visualizerFrame
    val bassEnergy: StateFlow<Float> = playbackController.bassEnergy
    val smartPlaybackStatus: StateFlow<SmartPlaybackStatus> = playbackController.smartPlaybackStatus
    val audioDevices: StateFlow<List<AudioOutputDevice>> = playbackController.audioDevices
    val equalizerState: StateFlow<EqualizerState> = playbackController.equalizerState
    val listenTogetherState: StateFlow<ListenTogetherUiState> =
        listenTogetherCoordinator?.uiState ?: MutableStateFlow(ListenTogetherUiState()).asStateFlow()
    val listenTogetherReactionEvents: SharedFlow<ListenTogetherReactionItem> =
        listenTogetherCoordinator?.reactionEvents ?: MutableSharedFlow<ListenTogetherReactionItem>().asSharedFlow()
    val listenTogetherStatusToastEvents: SharedFlow<String> =
        listenTogetherCoordinator?.statusToastEvents ?: MutableSharedFlow<String>().asSharedFlow()

    private val _pendingListenTogetherInvite =
        MutableStateFlow<ListenTogetherCrypto.DeepLinkInvite?>(null)
    val pendingListenTogetherInvite: StateFlow<ListenTogetherCrypto.DeepLinkInvite?> =
        _pendingListenTogetherInvite.asStateFlow()

    val sleepTimerRemainingMs: StateFlow<Long?> = playbackController.sleepTimerController.state
        .map { state: SleepTimerState -> state.remainingSec?.let { it * 1000L } }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = playbackController.sleepTimerController.state.value.remainingSec?.let { it * 1000L },
        )

    val sleepTimerPreset: StateFlow<Int?> = playbackController.sleepTimerController.state
        .map { state: SleepTimerState -> state.selectedPresetMinutes }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = playbackController.sleepTimerController.state.value.selectedPresetMinutes,
        )

    val likedIds: StateFlow<Set<String>> = playlistRepository.likedTrackIds
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = emptySet(),
        )

    private val _lyricsDocument = MutableStateFlow<LyricsDocument?>(null)
    val lyricsDocument: StateFlow<LyricsDocument?> = _lyricsDocument.asStateFlow()

    private val _lyricsLoading = MutableStateFlow(false)
    val lyricsLoading: StateFlow<Boolean> = _lyricsLoading.asStateFlow()

    private val _useSynthesizedWordTimings = MutableStateFlow(true)
    val useSynthesizedWordTimings: StateFlow<Boolean> = _useSynthesizedWordTimings.asStateFlow()

    private val _lrcSearchResults = MutableStateFlow<List<LyricsRepository.LrcLibCandidate>>(emptyList())
    val lrcSearchResults: StateFlow<List<LyricsRepository.LrcLibCandidate>> = _lrcSearchResults.asStateFlow()

    private val _lrcSearching = MutableStateFlow(false)
    val lrcSearching: StateFlow<Boolean> = _lrcSearching.asStateFlow()

    private val _lrcSearchError = MutableStateFlow<String?>(null)
    val lrcSearchError: StateFlow<String?> = _lrcSearchError.asStateFlow()

    private val _artworkPalette = MutableStateFlow(ArtworkPaletteExtractor.DEFAULT_PALETTE)
    val artworkPalette: StateFlow<ExtractedArtworkPalette> = _artworkPalette.asStateFlow()

    private var activeOnlineTrack: OnlineTrackResult? = null
    private var activeOnlineTrackId: String? = null
    private var isActiveOnlineUpgraded: Boolean = false
    private var onlineUpgradeJob: Job? = null
    private var nextPreloadJob: Job? = null
    private var preResolvingNextTrackId: String? = null
    private var lyricsLoadJob: Job? = null
    private var lastLyricsTrackId: String? = null

    init {
        observeCurrentTrackChanges()
        observeNextOnlineTrackPreload()
    }

    private fun observeCurrentTrackChanges() {
        viewModelScope.launch {
            var hadNonNullTrack = false
            playbackState
                .map { it.currentTrack }
                .distinctUntilChangedBy { track -> "${track?.id.orEmpty()}|${track?.coverArt.orEmpty()}" }
                .collectLatest { track ->
                    if (track == null) {
                        _artworkPalette.value = ArtworkPaletteExtractor.DEFAULT_PALETTE
                        if (hadNonNullTrack) {
                            _lyricsDocument.value = null
                            lastLyricsTrackId = null
                        }
                        hadNonNullTrack = false
                        clearOnlineUpgradeTracking()
                        return@collectLatest
                    }
                    hadNonNullTrack = true

                    if (track.id != activeOnlineTrackId) {
                        clearOnlineUpgradeTracking()
                        val isLtGuest = listenTogetherCoordinator?.uiState?.value?.role == ListenTogetherRole.GUEST
                        if (track.isOnline && !isLtGuest) {
                            ensureOnlineTrackUpgraded(track)
                        }
                    } else if (track.isOnline && !isActiveOnlineUpgraded && onlineUpgradeJob?.isActive != true && !track.needsFullStreamUpgrade()) {
                        isActiveOnlineUpgraded = true
                    }

                    if (track.id != lastLyricsTrackId) {
                        loadLyrics(track)
                    }

                    val appContext = context
                    if (appContext != null && !track.coverArt.isNullOrBlank()) {
                        _artworkPalette.value = ArtworkPaletteExtractor.extractFromUriOrPath(
                            context = appContext,
                            source = track.coverArt,
                            cacheKey = "${track.id}_${track.coverArt}",
                        )
                    } else {
                        _artworkPalette.value = ArtworkPaletteExtractor.DEFAULT_PALETTE
                    }
                }
        }
    }

    private fun observeNextOnlineTrackPreload() {
        viewModelScope.launch {
            queueState
                .map { queue -> peekNextUpcomingTrack(queue) }
                .distinctUntilChangedBy { track -> "${track?.id.orEmpty()}|${track?.streamUrl.orEmpty()}" }
                .collectLatest { nextTrack ->
                    if (listenTogetherCoordinator?.uiState?.value?.role == ListenTogetherRole.GUEST) {
                        return@collectLatest
                    }
                    if (nextTrack == null || !nextTrack.needsFullStreamUpgrade()) {
                        if (nextTrack == null) {
                            nextPreloadJob?.cancel()
                            preResolvingNextTrackId = null
                        }
                        return@collectLatest
                    }
                    if (nextTrack.id == preResolvingNextTrackId && nextPreloadJob?.isActive == true) {
                        return@collectLatest
                    }
                    nextPreloadJob?.cancel()
                    preResolvingNextTrackId = nextTrack.id
                    nextPreloadJob = viewModelScope.launch(ioDispatcher) {
                        val candidate = nextTrack.toOnlineTrackCandidate()
                        val resolvedUrl = onlineSearchRepository.checkCachedStreamUrl(candidate)
                            ?.takeIf { it.isNotBlank() }
                            ?: onlineSearchRepository.resolveFullStreamUrl(candidate).getOrNull()
                            ?: return@launch
                        val updated = nextTrack.copy(streamUrl = resolvedUrl)
                        playbackController.updateTrackMetadata(updated)
                        if (playbackState.value.currentTrack?.id == nextTrack.id && !isActiveOnlineUpgraded) {
                            applyResolvedStreamForTrack(nextTrack, resolvedUrl)
                        }
                    }
                }
        }
    }

    fun play() {
        if (listenTogetherCoordinator?.interceptGuestControl(ListenTogetherCommandAction.PLAY) == true) {
            return
        }
        playbackController.play()
        listenTogetherCoordinator?.notifyHostPlaybackChanged()
    }

    fun pause() {
        if (listenTogetherCoordinator?.interceptGuestControl(ListenTogetherCommandAction.PAUSE) == true) {
            return
        }
        playbackController.pause()
        listenTogetherCoordinator?.notifyHostPlaybackChanged()
    }

    fun togglePlayPause() {
        if (listenTogetherCoordinator?.interceptGuestControl(ListenTogetherCommandAction.TOGGLE_PLAY_PAUSE) == true) {
            return
        }
        playbackController.togglePlayPause()
        listenTogetherCoordinator?.notifyHostPlaybackChanged()
    }

    fun next() {
        if (listenTogetherCoordinator?.interceptGuestControl(ListenTogetherCommandAction.NEXT) == true) {
            return
        }
        playbackController.next()
        listenTogetherCoordinator?.notifyHostPlaybackChanged()
    }

    fun previous() {
        if (listenTogetherCoordinator?.interceptGuestControl(ListenTogetherCommandAction.PREVIOUS) == true) {
            return
        }
        playbackController.previous()
        listenTogetherCoordinator?.notifyHostPlaybackChanged()
    }

    fun playTrack(
        track: Track,
        contextQueue: List<Track>? = null,
        sourcePlaylistId: String? = null,
    ) {
        if (listenTogetherCoordinator?.uiState?.value?.role == ListenTogetherRole.GUEST) {
            listenTogetherCoordinator.playTrackForRoom(track, contextQueue)
            return
        }
        clearOnlineUpgradeTracking()
        playbackController.playTrack(track, contextQueue, sourcePlaylistId)
        listenTogetherCoordinator?.notifyHostPlaybackChanged()
    }

    fun playQueueTrack(index: Int) {
        if (listenTogetherCoordinator?.uiState?.value?.role == ListenTogetherRole.GUEST) {
            queueState.value.userQueue.getOrNull(index)?.let {
                listenTogetherCoordinator.playTrackForRoom(it)
            }
            return
        }
        clearOnlineUpgradeTracking()
        playbackController.playQueueTrack(index)
        listenTogetherCoordinator?.notifyHostPlaybackChanged()
    }

    fun seekTo(positionMs: Long) {
        if (listenTogetherCoordinator?.interceptGuestControl(
                ListenTogetherCommandAction.SEEK,
                positionMs = positionMs,
            ) == true
        ) {
            return
        }
        playbackController.seekTo(positionMs)
        listenTogetherCoordinator?.notifyHostPlaybackChanged()
        val currentTrack = playbackState.value.currentTrack
        if (positionMs > PREVIEW_UPGRADE_SEEK_THRESHOLD_MS &&
            currentTrack != null &&
            currentTrack.isOnline &&
            !isActiveOnlineUpgraded
        ) {
            triggerOnlineUpgradeForCurrentTrack(currentTrack)
        }
    }

    fun seekToSeconds(seconds: Double) {
        seekTo((seconds * 1000.0).roundToLong().coerceAtLeast(0L))
    }

    fun setVolume(volume: Float) = playbackController.setVolume(volume)

    fun toggleMute() = playbackController.toggleMute()

    fun toggleShuffle() = playbackController.toggleShuffle()

    fun cycleRepeat() = playbackController.cycleRepeat()

    fun setPlaybackSpeed(speed: Float) {
        if (listenTogetherCoordinator?.interceptGuestControl(
                ListenTogetherCommandAction.SET_SPEED,
                speed = speed,
            ) == true
        ) {
            return
        }
        playbackController.setPlaybackSpeed(speed)
        listenTogetherCoordinator?.notifyHostPlaybackChanged()
    }

    fun hostListenTogetherRoom(pin: String = ""): String =
        listenTogetherCoordinator?.hostRoom(pin) ?: ""

    fun joinListenTogetherRoom(roomCode: String, pin: String = ""): Boolean =
        listenTogetherCoordinator?.joinRoom(roomCode, pin) ?: false

    fun leaveListenTogetherRoom() {
        listenTogetherCoordinator?.leaveRoom()
    }

    fun setListenTogetherDisplayName(displayName: String) {
        listenTogetherCoordinator?.setDisplayName(displayName)
    }

    fun setAllowGuestControl(allow: Boolean) {
        listenTogetherCoordinator?.setAllowGuestControl(allow)
    }

    fun setListenTogetherRoomLocked(locked: Boolean) {
        listenTogetherCoordinator?.setRoomLocked(locked)
    }

    fun kickListenTogetherPeer(peerId: String) {
        listenTogetherCoordinator?.kickPeer(peerId)
    }

    fun voteListenTogetherSkip(): Boolean =
        listenTogetherCoordinator?.voteSkip() ?: false

    fun requestPassAux(): Boolean =
        listenTogetherCoordinator?.requestPassAux() ?: false

    fun approvePassAux(peerId: String): Boolean =
        listenTogetherCoordinator?.approvePassAux(peerId) ?: false

    fun declinePassAux(peerId: String) {
        listenTogetherCoordinator?.declinePassAux(peerId)
    }

    fun passHostToPeer(peerId: String): Boolean =
        listenTogetherCoordinator?.passHostToPeer(peerId) ?: false

    fun sendListenTogetherReaction(emoji: String, message: String = ""): Boolean =
        listenTogetherCoordinator?.sendReaction(emoji = emoji, message = message) ?: false

    fun addTrackToRoomQueue(track: Track): Boolean =
        listenTogetherCoordinator?.addTrackToRoomQueue(track) ?: false

    fun addOnlineTrackToRoomQueue(track: OnlineTrackResult): Boolean =
        listenTogetherCoordinator?.addOnlineTrackToRoomQueue(track) ?: false

    fun playRoomSong(result: RoomSongSearchResult): Boolean {
        val local = result.localTrack
        if (local != null) {
            return listenTogetherCoordinator?.playTrackForRoom(local) ?: false
        }
        val online = result.onlineTrack ?: return false
        return listenTogetherCoordinator?.playOnlineTrackForRoom(online) ?: false
    }

    fun queueRoomSong(result: RoomSongSearchResult): Boolean {
        val local = result.localTrack
        if (local != null) {
            return listenTogetherCoordinator?.addTrackToRoomQueue(local) ?: false
        }
        val online = result.onlineTrack ?: return false
        return listenTogetherCoordinator?.addOnlineTrackToRoomQueue(online) ?: false
    }

    suspend fun searchRoomSongs(query: String): List<RoomSongSearchResult> =
        listenTogetherCoordinator?.searchSongsForRoom(query) ?: emptyList()

    fun dismissListenTogetherTrackWarning() {
        listenTogetherCoordinator?.dismissTrackWarning()
    }

    fun handleListenTogetherDeepLink(rawUri: String): Boolean {
        val invite = ListenTogetherCrypto.parseDeepLink(rawUri) ?: return false
        _pendingListenTogetherInvite.value = invite
        if (invite.pin.isNotBlank()) {
            joinListenTogetherRoom(invite.roomCode, invite.pin)
        }
        return true
    }

    fun consumePendingListenTogetherInvite() {
        _pendingListenTogetherInvite.value = null
    }

    fun restoreLastTrackIfNeeded(tracks: List<Track>) =
        playbackController.restoreLastTrackIfNeeded(tracks)

    fun playFreshRandom(contextTracks: List<Track> = emptyList()): Track? {
        val candidates = contextTracks.ifEmpty { libraryRepository.tracks.value }
        if (listenTogetherCoordinator?.uiState?.value?.role == ListenTogetherRole.GUEST) {
            val chosen = candidates.randomOrNull() ?: return null
            return if (listenTogetherCoordinator.playTrackForRoom(chosen, candidates)) chosen else null
        }
        val chosen = playbackController.playFreshRandom(candidates)
        if (chosen != null) {
            listenTogetherCoordinator?.notifyHostPlaybackChanged()
        }
        return chosen
    }

    fun enqueueNext(tracks: List<Track>) {
        if (listenTogetherCoordinator?.uiState?.value?.role == ListenTogetherRole.GUEST) {
            listenTogetherCoordinator.addTracksToRoomQueue(tracks)
            return
        }
        playbackController.enqueueNext(tracks)
        listenTogetherCoordinator?.notifyHostPlaybackChanged()
    }

    fun enqueueAdd(tracks: List<Track>) {
        if (listenTogetherCoordinator?.uiState?.value?.role == ListenTogetherRole.GUEST) {
            listenTogetherCoordinator.addTracksToRoomQueue(tracks)
            return
        }
        playbackController.enqueueAdd(tracks)
        listenTogetherCoordinator?.notifyHostPlaybackChanged()
    }

    fun reorderUserQueue(from: Int, to: Int) {
        if (listenTogetherCoordinator?.uiState?.value?.role == ListenTogetherRole.GUEST) {
            listenTogetherCoordinator.notifyGuestQueueEditUnsupported()
            return
        }
        playbackController.reorderUserQueue(from, to)
        listenTogetherCoordinator?.notifyHostPlaybackChanged()
    }

    fun removeFromQueue(queueId: String) {
        if (listenTogetherCoordinator?.uiState?.value?.role == ListenTogetherRole.GUEST) {
            listenTogetherCoordinator.notifyGuestQueueEditUnsupported()
            return
        }
        playbackController.removeFromQueue(queueId)
        listenTogetherCoordinator?.notifyHostPlaybackChanged()
    }

    fun clearUserQueue() {
        if (listenTogetherCoordinator?.uiState?.value?.role == ListenTogetherRole.GUEST) {
            listenTogetherCoordinator.notifyGuestQueueEditUnsupported()
            return
        }
        playbackController.clearUserQueue()
        listenTogetherCoordinator?.notifyHostPlaybackChanged()
    }

    fun setEqualizerBandGain(bandIndex: Int, gainDb: Float) =
        playbackController.setEqualizerBandGain(bandIndex, gainDb)

    fun setEqualizerGains(gains: List<Float>) = playbackController.setEqualizerGains(gains)

    fun selectEqualizerPreset(preset: EqualizerPreset) = playbackController.selectPreset(preset)

    fun setEqualizerEnabled(enabled: Boolean) = playbackController.setEqualizerEnabled(enabled)

    fun resetEqualizer() = playbackController.selectPreset(EqualizerPreset.FLAT)

    fun setSleepTimer(minutesOrEndOfTrack: Int?) =
        playbackController.setSleepTimer(minutesOrEndOfTrack)

    fun cancelSleepTimer() = playbackController.setSleepTimer(null)

    fun selectAudioOutput(deviceId: String?) = playbackController.selectAudioOutput(deviceId)

    fun toggleCurrentTrackLike() {
        val track = playbackState.value.currentTrack ?: return
        viewModelScope.launch(ioDispatcher) {
            playlistRepository.toggleLike(track.id)
        }
    }

    fun toggleTrackLike(trackId: String) {
        viewModelScope.launch(ioDispatcher) {
            playlistRepository.toggleLike(trackId)
        }
    }

    fun setUseSynthesizedWordTimings(enabled: Boolean) {
        _useSynthesizedWordTimings.value = enabled
    }

    fun toggleSynthesizedWordTimings() {
        _useSynthesizedWordTimings.value = !_useSynthesizedWordTimings.value
    }

    /**
     * Starts instant 30-second iTunes preview playback via [PlaybackController] while concurrently
     * resolving the full-length stream URL via [OnlineSearchRepository.resolveFullStreamUrl] and
     * upgrading the active deck seamlessly via [PlaybackController.upgradeActiveStream].
     */
    fun playOnlineTrackWithUpgrade(
        onlineTrack: OnlineTrackResult,
        contextTracks: List<Track>? = null,
    ) {
        if (listenTogetherCoordinator?.uiState?.value?.role == ListenTogetherRole.GUEST) {
            listenTogetherCoordinator.playOnlineTrackForRoom(onlineTrack, contextTracks)
            return
        }
        onlineUpgradeJob?.cancel()

        val cachedUrl = onlineTrack.cachedFullStreamUrl?.takeIf { it.isNotBlank() }
            ?: onlineSearchRepository.checkCachedStreamUrl(onlineTrack)
        val initialDomainTrack = onlineTrack.toDomainTrack(streamUrlOverride = cachedUrl)

        activeOnlineTrack = onlineTrack
        activeOnlineTrackId = initialDomainTrack.id

        if (!cachedUrl.isNullOrBlank()) {
            isActiveOnlineUpgraded = true
            playbackController.playTrack(
                track = initialDomainTrack,
                contextQueue = contextTracks,
                sourcePlaylistId = ONLINE_SEARCH_PLAYLIST_ID,
            )
            listenTogetherCoordinator?.notifyHostPlaybackChanged()
            return
        }

        val hasPreview = !onlineTrack.previewUrl.isNullOrBlank()
        isActiveOnlineUpgraded = false

        if (hasPreview) {
            playbackController.playTrack(
                track = initialDomainTrack,
                contextQueue = contextTracks,
                sourcePlaylistId = ONLINE_SEARCH_PLAYLIST_ID,
            )
            listenTogetherCoordinator?.notifyHostPlaybackChanged()
            launchBackgroundFullStreamUpgrade(onlineTrack, initialDomainTrack.id)
        } else {
            onlineUpgradeJob = viewModelScope.launch(ioDispatcher) {
                val resolvedUrl = onlineSearchRepository.resolveFullStreamUrl(onlineTrack).getOrNull()
                if (!resolvedUrl.isNullOrBlank()) {
                    val playableTrack = onlineTrack.toDomainTrack(streamUrlOverride = resolvedUrl)
                    withContext(Dispatchers.Main.immediate) {
                        isActiveOnlineUpgraded = true
                        playbackController.playTrack(
                            track = playableTrack,
                            contextQueue = contextTracks,
                            sourcePlaylistId = ONLINE_SEARCH_PLAYLIST_ID,
                        )
                        listenTogetherCoordinator?.notifyHostPlaybackChanged()
                    }
                }
            }
        }
    }

    private fun ensureOnlineTrackUpgraded(track: Track) {
        if (!track.isOnline) return
        val candidate = track.toOnlineTrackCandidate()
        activeOnlineTrack = candidate
        activeOnlineTrackId = track.id

        if (!track.needsFullStreamUpgrade()) {
            isActiveOnlineUpgraded = true
            return
        }

        val cachedUrl = onlineSearchRepository.checkCachedStreamUrl(candidate)
        if (!cachedUrl.isNullOrBlank()) {
            onlineUpgradeJob?.cancel()
            onlineUpgradeJob = viewModelScope.launch(ioDispatcher) {
                applyResolvedStreamForTrack(track, cachedUrl)
            }
            return
        }

        launchBackgroundFullStreamUpgrade(candidate, track.id)
    }

    private fun triggerOnlineUpgradeForCurrentTrack(currentTrack: Track) {
        if (onlineUpgradeJob?.isActive == true || isActiveOnlineUpgraded) return
        val candidate = activeOnlineTrack ?: currentTrack.toOnlineTrackCandidate()
        activeOnlineTrack = candidate
        activeOnlineTrackId = currentTrack.id
        launchBackgroundFullStreamUpgrade(candidate, currentTrack.id)
    }

    private fun launchBackgroundFullStreamUpgrade(
        onlineTrack: OnlineTrackResult,
        expectedTrackId: String,
    ) {
        onlineUpgradeJob?.cancel()
        onlineUpgradeJob = viewModelScope.launch(ioDispatcher) {
            val resolvedUrl = onlineSearchRepository.resolveFullStreamUrl(onlineTrack).getOrNull()
                ?: return@launch
            val current = playbackState.value.currentTrack
            if (current?.id == expectedTrackId && !isActiveOnlineUpgraded) {
                applyResolvedStreamForTrack(current, resolvedUrl)
            }
        }
    }

    private suspend fun applyResolvedStreamForTrack(track: Track, resolvedUrl: String) {
        val upgraded = if (track.streamUrl.isNotBlank()) {
            playbackController.upgradeActiveStream(resolvedUrl)
        } else {
            playbackController.startResolvedOnlineStreamIfCurrent(track.id, resolvedUrl)
        }
        if (upgraded) {
            isActiveOnlineUpgraded = true
        }
    }

    private fun clearOnlineUpgradeTracking() {
        onlineUpgradeJob?.cancel()
        onlineUpgradeJob = null
        activeOnlineTrack = null
        activeOnlineTrackId = null
        isActiveOnlineUpgraded = false
    }

    private fun Track.needsFullStreamUpgrade(): Boolean =
        isOnline && (streamUrl.isBlank() || streamUrl == previewUrl)

    private fun Track.toOnlineTrackCandidate(): OnlineTrackResult {
        val existing = activeOnlineTrack
        if (existing != null && ("online_${existing.id}" == id || existing.id == id)) {
            return existing
        }
        return OnlineTrackResult(
            id = id.removePrefix("online_"),
            trackName = title,
            artistName = artist,
            albumName = album,
            previewUrl = previewUrl,
            artworkUrl = coverArt,
            durationMs = (durationSec * 1000.0).roundToLong(),
        )
    }

    fun loadLyrics(track: Track, forceReload: Boolean = false) {
        if (!forceReload && track.id == lastLyricsTrackId && _lyricsDocument.value != null) {
            return
        }
        lastLyricsTrackId = track.id
        lyricsLoadJob?.cancel()
        lyricsLoadJob = viewModelScope.launch(ioDispatcher) {
            _lyricsLoading.value = true
            try {
                val doc = runCatching { lyricsRepository.loadLyrics(track) }.getOrNull()
                if (lastLyricsTrackId == track.id) {
                    _lyricsDocument.value = doc
                }
            } finally {
                if (lastLyricsTrackId == track.id) {
                    _lyricsLoading.value = false
                }
            }
        }
    }

    fun saveLrc(track: Track, rawLrc: String) {
        viewModelScope.launch(ioDispatcher) {
            val result = lyricsRepository.saveLrc(track, rawLrc)
            result.onSuccess { doc ->
                if (playbackState.value.currentTrack?.id == track.id || lastLyricsTrackId == track.id) {
                    lastLyricsTrackId = track.id
                    _lyricsDocument.value = doc
                }
                if (!track.isOnline) {
                    runCatching { libraryRepository.updateTrackLyrics(track.id, rawLrc) }
                }
                playbackController.updateTrackMetadata(track.copy(lyrics = rawLrc))
            }
        }
    }

    fun searchLyricsCandidates(query: String, artistName: String? = null) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _lrcSearchResults.value = emptyList()
            _lrcSearchError.value = null
            return
        }
        viewModelScope.launch(ioDispatcher) {
            _lrcSearching.value = true
            _lrcSearchError.value = null
            lyricsRepository.searchLrcLib(trimmed, artistName)
                .onSuccess { list ->
                    _lrcSearchResults.value = list
                }
                .onFailure { err ->
                    _lrcSearchResults.value = emptyList()
                    _lrcSearchError.value = err.message ?: "Failed to search LRCLIB"
                }
            _lrcSearching.value = false
        }
    }

    fun clearLyricsSearch() {
        _lrcSearchResults.value = emptyList()
        _lrcSearchError.value = null
        _lrcSearching.value = false
    }

    fun applyLyricsCandidate(track: Track, candidate: LyricsRepository.LrcLibCandidate) {
        val raw = candidate.bestLyrics
        if (raw.isBlank()) return
        saveLrc(track, raw)
    }

    fun adjustLyricsOffset(track: Track, deltaMs: Int) {
        val currentRaw = _lyricsDocument.value?.rawText ?: track.lyrics ?: return
        val updatedRaw = LrcParser.applyOffsetDelta(currentRaw, deltaMs)
        saveLrc(track, updatedRaw)
    }

    fun resetLyricsOffset(track: Track) {
        val currentRaw = _lyricsDocument.value?.rawText ?: track.lyrics ?: return
        val updatedRaw = LrcParser.setOffsetMs(currentRaw, 0)
        saveLrc(track, updatedRaw)
    }

    companion object {
        const val PREVIEW_UPGRADE_SEEK_THRESHOLD_MS = 28_000L
        const val ONLINE_SEARCH_PLAYLIST_ID = "online_search"

        internal fun peekNextUpcomingTrack(queue: QueueUiState): Track? {
            if (queue.repeatMode == RepeatMode.ONE) return null
            queue.userQueue.firstOrNull()?.let { return it }
            val ctx = queue.contextQueue
            if (ctx.isEmpty()) return null
            val curId = queue.currentTrack?.id
            val curIdx = if (curId != null) ctx.indexOfFirst { it.id == curId } else -1
            val nextIdx = curIdx + 1
            return when {
                nextIdx in ctx.indices -> ctx[nextIdx]
                queue.repeatMode == RepeatMode.ALL -> ctx.firstOrNull()
                else -> null
            }
        }

        fun OnlineTrackResult.toDomainTrack(streamUrlOverride: String? = null): Track {
            val resolvedStream = streamUrlOverride?.takeIf { it.isNotBlank() }
                ?: cachedFullStreamUrl?.takeIf { it.isNotBlank() }
                ?: previewUrl.orEmpty()
            val sec = (durationMs / 1000.0).coerceAtLeast(0.0)
            val totalSec = sec.toInt()
            val formatted = if (totalSec > 0) "${totalSec / 60}:${(totalSec % 60).toString().padStart(2, '0')}" else "--:--"
            val trackId = if (id.startsWith("online_")) id else "online_$id"
            return Track(
                id = trackId,
                filePath = "",
                title = trackName,
                artist = artistName,
                album = albumName.ifBlank { "Online Music" },
                durationSec = sec,
                durationStr = formatted,
                coverArt = artworkUrl,
                streamUrl = resolvedStream,
                previewUrl = previewUrl,
                isOnline = true,
            )
        }
    }
}
