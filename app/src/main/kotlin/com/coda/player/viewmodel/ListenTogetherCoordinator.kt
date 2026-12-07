package com.coda.player.viewmodel

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.coda.player.core.audio.PlaybackController
import com.coda.player.core.database.SettingsRepository
import com.coda.player.core.library.LibraryRepository
import com.coda.player.core.model.ListenTogetherCommandAction
import com.coda.player.core.model.ListenTogetherReactionItem
import com.coda.player.core.model.ListenTogetherRole
import com.coda.player.core.model.ListenTogetherStatePayload
import com.coda.player.core.model.ListenTogetherUiState
import com.coda.player.core.model.ListenTogetherWireMessage
import com.coda.player.core.model.OnlineTrackResult
import com.coda.player.core.model.QueueUiState
import com.coda.player.core.model.SyncedQueueItem
import com.coda.player.core.model.SyncedTrackInfo
import com.coda.player.core.model.Track
import com.coda.player.core.online.OnlineSearchRepository
import com.coda.player.core.online.listentogether.ListenTogetherSessionManager
import com.coda.player.core.online.listentogether.ListenTogetherSyncMath
import com.coda.player.viewmodel.PlayerViewModel.Companion.toDomainTrack
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Bridges [ListenTogetherSessionManager] with [PlaybackController], [LibraryRepository],
 * and [OnlineSearchRepository] for host broadcasting, guest drift-corrected playback,
 * shared room queue additions, guest prefetching, Vote-to-Skip, Pass-the-Aux, and reactions.
 */
@OptIn(UnstableApi::class)
@Singleton
class ListenTogetherCoordinator(
    private val sessionManager: ListenTogetherSessionManager,
    private val playbackController: PlaybackController,
    private val libraryRepository: LibraryRepository,
    private val onlineSearchRepository: OnlineSearchRepository,
    private val settingsRepository: SettingsRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val timeProviderMs: () -> Long = { System.currentTimeMillis() },
) {
    @Inject
    constructor(
        sessionManager: ListenTogetherSessionManager,
        playbackController: PlaybackController,
        libraryRepository: LibraryRepository,
        onlineSearchRepository: OnlineSearchRepository,
        settingsRepository: SettingsRepository,
    ) : this(
        sessionManager = sessionManager,
        playbackController = playbackController,
        libraryRepository = libraryRepository,
        onlineSearchRepository = onlineSearchRepository,
        settingsRepository = settingsRepository,
        ioDispatcher = Dispatchers.IO,
        mainDispatcher = Dispatchers.Main.immediate,
        timeProviderMs = { System.currentTimeMillis() },
    )

    private val scope = CoroutineScope(SupervisorJob() + mainDispatcher)

    val uiState: StateFlow<ListenTogetherUiState> = sessionManager.uiState
    val reactionEvents: SharedFlow<ListenTogetherReactionItem> = sessionManager.reactionEvents
    val hostEndedEvents: SharedFlow<Unit> = sessionManager.hostEndedEvents
    val kickedEvents: SharedFlow<String> = sessionManager.kickedEvents
    val hostTransferEvents: SharedFlow<ListenTogetherRole> = sessionManager.hostTransferEvents

    private val _statusToastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val statusToastEvents: SharedFlow<String> = _statusToastEvents.asSharedFlow()

    @Volatile
    private var isApplyingRemoteSync: Boolean = false

    @Volatile
    private var latestBrokerUrl: String = ""

    @Volatile
    private var latestHostPayload: ListenTogetherStatePayload? = null

    @Volatile
    private var lastPrefetchedTrackKey: String = ""

    private var guestTrackResolveJob: Job? = null
    private var guestPrefetchJob: Job? = null
    private var hostPreflightJob: Job? = null
    private var lastAppliedHostSeq: Long = 0L
    private var lastHostObservedTrackKey: String = ""

    init {
        sessionManager.registerHostStateProvider { buildCurrentHostSnapshot() }
        observeBrokerAndDisplayNameSettings()
        observeHostPlaybackChanges()
        observeIncomingHostStates()
        observeIncomingControlCommands()
        observeSkipVoteThresholds()
        observeTrackUnavailableEvents()
        observeGuestPrefetch()
        observeHostEndedAndKickEvents()
        observeHostTransferEvents()
    }

    fun hostRoom(pin: String = ""): String {
        guestTrackResolveJob?.cancel()
        guestPrefetchJob?.cancel()
        lastPrefetchedTrackKey = ""
        latestHostPayload = null
        lastAppliedHostSeq = 0L
        return sessionManager.hostRoom(
            pin = pin,
            customBrokerUrl = latestBrokerUrl.takeIf { it.isNotBlank() },
            stateProvider = { buildCurrentHostSnapshot() },
        )
    }

    fun joinRoom(roomCode: String, pin: String = ""): Boolean {
        guestTrackResolveJob?.cancel()
        guestPrefetchJob?.cancel()
        lastPrefetchedTrackKey = ""
        latestHostPayload = null
        lastAppliedHostSeq = 0L
        return sessionManager.joinRoom(
            rawRoomCode = roomCode,
            pin = pin,
            customBrokerUrl = latestBrokerUrl.takeIf { it.isNotBlank() },
        )
    }

    fun leaveRoom() {
        guestTrackResolveJob?.cancel()
        guestTrackResolveJob = null
        guestPrefetchJob?.cancel()
        guestPrefetchJob = null
        hostPreflightJob?.cancel()
        hostPreflightJob = null
        lastPrefetchedTrackKey = ""
        lastHostObservedTrackKey = ""
        latestHostPayload = null
        lastAppliedHostSeq = 0L
        withRemoteSyncGuard {
            playbackController.restorePersistedPlaybackSpeed()
        }
        sessionManager.leaveRoom()
    }

    fun dismissTrackWarning() {
        sessionManager.clearTrackWarning()
    }

    fun setDisplayName(displayName: String) {
        val clean = displayName.trim().take(24)
        sessionManager.setDisplayName(clean)
        scope.launch(ioDispatcher) {
            settingsRepository.setListenTogetherDisplayName(clean)
        }
    }

    fun setAllowGuestControl(allow: Boolean) {
        sessionManager.setAllowGuestControl(allow)
    }

    fun setRoomLocked(locked: Boolean) {
        sessionManager.setRoomLocked(locked)
    }

    fun kickPeer(peerId: String) {
        sessionManager.kickPeer(peerId)
    }

    fun voteSkip(): Boolean = sessionManager.voteSkip()

    fun requestPassAux(): Boolean = sessionManager.requestPassAux()

    fun approvePassAux(peerId: String): Boolean = sessionManager.approvePassAux(peerId)

    fun declinePassAux(peerId: String) {
        sessionManager.declinePassAux(peerId)
    }

    fun passHostToPeer(peerId: String): Boolean = sessionManager.passHostToPeer(peerId)

    fun sendReaction(emoji: String, message: String = ""): Boolean {
        val posMs = playbackController.playbackState.value.positionMs.coerceAtLeast(0L)
        return sessionManager.sendReaction(
            emoji = emoji,
            message = message,
            trackPositionMs = posMs,
        )
    }

    /**
     * Intercepts local playback controls when the local device is a Guest in a Listen Together room.
     * - Returns `false` if local playback should execute directly (NONE or HOST role).
     * - Returns `true` if handled as a room guest (either relayed to Host when guest controls
     *   are allowed, or safely blocked in Host-only mode).
     */
    fun interceptGuestControl(
        action: ListenTogetherCommandAction,
        positionMs: Long? = null,
        speed: Float? = null,
    ): Boolean {
        val cur = sessionManager.uiState.value
        if (cur.role != ListenTogetherRole.GUEST) return false
        if (!cur.allowGuestControl) {
            _statusToastEvents.tryEmit("Controls are Host-only right now")
            return true
        }
        sessionManager.sendControlCommand(
            action = action,
            positionMs = positionMs,
            speed = speed,
        )
        return true
    }

    /**
     * Adds a local or online [Track] to the shared Listen Together Up-Next queue.
     */
    fun addTrackToRoomQueue(track: Track): Boolean {
        val cur = sessionManager.uiState.value
        if (!cur.isActive) return false
        val item = track.toSyncedQueueItem(
            addedByPeerId = sessionManager.localPeerId,
            addedByName = sessionManager.effectiveDisplayName(),
        )
        if (cur.role == ListenTogetherRole.HOST) {
            playbackController.enqueueAdd(listOf(track))
            notifyHostPlaybackChanged()
            _statusToastEvents.tryEmit("Added \"${track.title}\" to room queue")
            if (!track.isOnline) {
                runOfflineTrackStreamPreflight(track, prefixTitle = true)
            }
            return true
        }
        val sent = sessionManager.sendControlCommand(
            action = ListenTogetherCommandAction.ADD_TO_QUEUE,
            queueItem = item,
        )
        if (sent) {
            _statusToastEvents.tryEmit("Sent \"${track.title}\" to room queue")
            if (!track.isOnline && isMetadataMissingOrRawFilename(track)) {
                runOfflineTrackStreamPreflight(track, prefixTitle = true)
            }
        }
        return sent
    }

    /**
     * Adds an online search track to the shared Listen Together Up-Next queue.
     */
    fun addOnlineTrackToRoomQueue(track: OnlineTrackResult): Boolean {
        val domain = track.toDomainTrack()
        return addTrackToRoomQueue(domain)
    }

    fun onNetworkAvailable() {
        if (sessionManager.uiState.value.isActive) {
            sessionManager.reconnectTransport()
        }
    }

    fun notifyHostPlaybackChanged() {
        if (isApplyingRemoteSync) return
        if (sessionManager.uiState.value.role != ListenTogetherRole.HOST) return
        sessionManager.publishHostState(buildCurrentHostSnapshot())
    }

    fun isApplyingRemoteUpdate(): Boolean = isApplyingRemoteSync

    internal fun buildCurrentHostSnapshot(): ListenTogetherStatePayload {
        val pb = playbackController.playbackState.value
        val q = playbackController.queueState.value
        val curUi = sessionManager.uiState.value
        val syncedTrack = pb.currentTrack?.toSyncedTrackInfo()
        val syncedQueue = buildSyncedQueue(q)
        return ListenTogetherStatePayload(
            seq = 0L,
            hostId = sessionManager.localPeerId,
            hostName = sessionManager.effectiveDisplayName(),
            track = syncedTrack,
            isPlaying = pb.isPlaying,
            positionMs = pb.positionMs.coerceAtLeast(0L),
            sentAtEpochMs = timeProviderMs(),
            playbackSpeed = pb.playbackSpeed,
            queue = syncedQueue,
            allowGuestControl = curUi.allowGuestControl,
            isRoomLocked = curUi.isRoomLocked,
            peers = curUi.peers,
            skipVotes = curUi.skipVotes.toList(),
            kickedPeerIds = curUi.kickedPeerIds.toList(),
        )
    }

    private fun observeBrokerAndDisplayNameSettings() {
        scope.launch {
            settingsRepository.appSettings
                .map { it.listenTogetherBrokerUrl to it.listenTogetherDisplayName }
                .collectLatest { (url, displayName) ->
                    latestBrokerUrl = url.trim()
                    if (displayName.trim() != sessionManager.uiState.value.displayName) {
                        sessionManager.setDisplayName(displayName)
                    }
                }
        }
    }

    private fun observeHostPlaybackChanges() {
        scope.launch {
            playbackController.playbackState
                .distinctUntilChangedBy { pb ->
                    "${pb.currentTrack?.id.orEmpty()}|${pb.isPlaying}|${pb.playbackSpeed}"
                }
                .collectLatest { pb ->
                    if (!isApplyingRemoteSync && sessionManager.uiState.value.role == ListenTogetherRole.HOST) {
                        val curTrack = pb.currentTrack
                        val trackKey = curTrack?.id.orEmpty()
                        if (trackKey != lastHostObservedTrackKey) {
                            lastHostObservedTrackKey = trackKey
                            sessionManager.clearTrackWarning()
                            if (curTrack != null && !curTrack.isOnline && isMetadataMissingOrRawFilename(curTrack)) {
                                runOfflineTrackStreamPreflight(curTrack, prefixTitle = false)
                            }
                        }
                        sessionManager.publishHostState(buildCurrentHostSnapshot())
                    }
                }
        }
        scope.launch {
            playbackController.queueState
                .distinctUntilChangedBy { q ->
                    "${q.currentTrack?.id.orEmpty()}|${q.userQueue.size}|${q.contextQueue.size}|${q.currentContextIndex}"
                }
                .collectLatest { pb ->
                    if (!isApplyingRemoteSync && sessionManager.uiState.value.role == ListenTogetherRole.HOST) {
                        val curTrack = pb.currentTrack
                        val trackKey = curTrack?.id.orEmpty()
                        if (trackKey != lastHostObservedTrackKey) {
                            lastHostObservedTrackKey = trackKey
                            sessionManager.clearTrackWarning()
                            if (curTrack != null && !curTrack.isOnline && isMetadataMissingOrRawFilename(curTrack)) {
                                runOfflineTrackStreamPreflight(curTrack, prefixTitle = false)
                            }
                        }
                        sessionManager.publishHostState(buildCurrentHostSnapshot())
                    }
                }
        }
    }

    private fun observeIncomingHostStates() {
        scope.launch {
            sessionManager.incomingStateSyncs.collect { payload ->
                if (sessionManager.uiState.value.role != ListenTogetherRole.GUEST) return@collect
                if (payload.seq <= lastAppliedHostSeq) return@collect
                lastAppliedHostSeq = payload.seq
                latestHostPayload = payload
                applyIncomingHostState(payload)
            }
        }
    }

    private fun observeIncomingControlCommands() {
        scope.launch {
            sessionManager.incomingControlCommands.collect { cmd ->
                if (sessionManager.uiState.value.role != ListenTogetherRole.HOST) return@collect
                handleHostControlCommand(cmd)
            }
        }
    }

    internal suspend fun handleHostControlCommand(cmd: ListenTogetherWireMessage.ControlCommand) {
        if (sessionManager.uiState.value.role != ListenTogetherRole.HOST) return
        when (cmd.action) {
            ListenTogetherCommandAction.PLAY -> {
                playbackController.play()
                notifyHostPlaybackChanged()
            }
            ListenTogetherCommandAction.PAUSE -> {
                playbackController.pause()
                notifyHostPlaybackChanged()
            }
            ListenTogetherCommandAction.TOGGLE_PLAY_PAUSE -> {
                playbackController.togglePlayPause()
                notifyHostPlaybackChanged()
            }
            ListenTogetherCommandAction.SEEK -> {
                cmd.positionMs?.let { pos ->
                    playbackController.seekTo(pos.coerceAtLeast(0L))
                    notifyHostPlaybackChanged()
                }
            }
            ListenTogetherCommandAction.NEXT -> {
                sessionManager.clearSkipVotes()
                playbackController.next()
                notifyHostPlaybackChanged()
            }
            ListenTogetherCommandAction.PREVIOUS -> {
                sessionManager.clearSkipVotes()
                playbackController.previous()
                notifyHostPlaybackChanged()
            }
            ListenTogetherCommandAction.SET_SPEED -> {
                cmd.speed?.let { spd ->
                    playbackController.setPlaybackSpeed(spd.coerceIn(0.25f, 3.0f))
                    notifyHostPlaybackChanged()
                }
            }
            ListenTogetherCommandAction.ADD_TO_QUEUE -> {
                val qItem = cmd.queueItem ?: return
                val who = cmd.displayName.ifBlank { "A listener" }
                val resolvedTrack = withContext(ioDispatcher) {
                    resolveQueueItemForHost(qItem)
                }
                if (resolvedTrack != null) {
                    playbackController.enqueueAdd(listOf(resolvedTrack))
                    notifyHostPlaybackChanged()
                    _statusToastEvents.tryEmit("$who added \"${qItem.title}\" to room queue")
                    if (!resolvedTrack.isOnline && isMetadataMissingOrRawFilename(resolvedTrack)) {
                        runOfflineTrackStreamPreflight(resolvedTrack, prefixTitle = true)
                    }
                } else {
                    val reason = "\"${qItem.title}\" from $who can't be played — offline track couldn't match an online stream"
                    sessionManager.setTrackWarning(
                        trackTitle = qItem.title,
                        message = reason,
                        listenerName = who,
                    )
                    _statusToastEvents.tryEmit(reason)
                }
            }
        }
    }

    private suspend fun resolveQueueItemForHost(item: SyncedQueueItem): Track? {
        val syncedInfo = SyncedTrackInfo(
            title = item.title,
            artist = item.artist,
            album = item.album,
            onlineId = item.onlineId,
            previewUrl = item.previewUrl,
            artworkUrl = item.artworkUrl,
            durationMs = item.durationMs,
        )
        findMatchingLocalTrack(syncedInfo)?.let { return it }

        val candidate = syncedInfo.toOnlineTrackResult()
        val cached = onlineSearchRepository.checkCachedStreamUrl(candidate)
        if (!cached.isNullOrBlank()) {
            return candidate.toDomainTrack(streamUrlOverride = cached)
        }
        val resolvedFull = onlineSearchRepository.resolveFullStreamUrl(candidate).getOrNull()
        if (!resolvedFull.isNullOrBlank()) {
            return candidate.toDomainTrack(streamUrlOverride = resolvedFull)
        }
        return if (!item.previewUrl.isNullOrBlank()) {
            candidate.toDomainTrack()
        } else {
            null
        }
    }

    private fun observeSkipVoteThresholds() {
        scope.launch {
            sessionManager.skipVoteThresholdEvents.collect {
                if (sessionManager.uiState.value.role != ListenTogetherRole.HOST) return@collect
                _statusToastEvents.tryEmit("Vote-to-Skip passed")
                playbackController.next()
                notifyHostPlaybackChanged()
            }
        }
    }

    private fun observeTrackUnavailableEvents() {
        scope.launch {
            sessionManager.trackUnavailableEvents.collect { ev ->
                if (sessionManager.uiState.value.role != ListenTogetherRole.HOST) return@collect
                val who = ev.displayName.ifBlank { "a listener" }
                _statusToastEvents.tryEmit(
                    "\"${ev.trackTitle}\" can't be played on $who's device in Listen Together",
                )
            }
        }
    }

    private fun runOfflineTrackStreamPreflight(
        track: Track,
        prefixTitle: Boolean,
    ) {
        if (track.isOnline) return
        hostPreflightJob?.cancel()
        hostPreflightJob = scope.launch {
            val candidate = OnlineTrackResult(
                id = track.id,
                trackName = track.title,
                artistName = track.artist,
                albumName = track.album,
                previewUrl = track.previewUrl,
                artworkUrl = track.coverArt,
                durationMs = (track.durationSec * 1000.0).roundToLong().coerceAtLeast(0L),
            )
            val resolved = withContext(ioDispatcher) {
                onlineSearchRepository.checkCachedStreamUrl(candidate)
                    ?.takeIf { it.isNotBlank() }
                    ?: onlineSearchRepository.resolveFullStreamUrl(candidate).getOrNull()
            }
            if (!sessionManager.uiState.value.isActive) return@launch
            if (resolved.isNullOrBlank()) {
                val msg = if (prefixTitle) {
                    "\"${track.title}\" is an offline song and can't be streamed for listeners who don't have it locally"
                } else {
                    "This offline song can't be streamed for listeners who don't have it locally"
                }
                sessionManager.setTrackWarning(trackTitle = track.title, message = msg)
                _statusToastEvents.tryEmit(msg)
            }
        }
    }

    private fun observeGuestPrefetch() {
        scope.launch {
            playbackController.playbackState.collect { pb ->
                if (sessionManager.uiState.value.role != ListenTogetherRole.GUEST) return@collect
                if (!pb.isPlaying || pb.durationMs < MIN_DURATION_FOR_PREFETCH_MS) return@collect
                val remainingMs = pb.durationMs - pb.positionMs
                if (remainingMs !in 1_000L..PREFETCH_WINDOW_MS) return@collect
                val nextQueueItem = latestHostPayload?.queue?.firstOrNull() ?: return@collect
                val nextKey = "${nextQueueItem.title}|${nextQueueItem.artist}|${nextQueueItem.onlineId.orEmpty()}"
                if (nextKey == lastPrefetchedTrackKey) return@collect
                lastPrefetchedTrackKey = nextKey

                val localMatch = findMatchingLocalTrack(
                    SyncedTrackInfo(
                        title = nextQueueItem.title,
                        artist = nextQueueItem.artist,
                        album = nextQueueItem.album,
                        onlineId = nextQueueItem.onlineId,
                        previewUrl = nextQueueItem.previewUrl,
                        artworkUrl = nextQueueItem.artworkUrl,
                        durationMs = nextQueueItem.durationMs,
                    ),
                )
                if (localMatch != null) return@collect

                val nextCandidate = nextQueueItem.toOnlineTrackResult()
                if (!onlineSearchRepository.checkCachedStreamUrl(nextCandidate).isNullOrBlank()) return@collect

                guestPrefetchJob?.cancel()
                guestPrefetchJob = scope.launch(ioDispatcher) {
                    onlineSearchRepository.resolveFullStreamUrl(nextCandidate)
                }
            }
        }
    }

    private fun observeHostEndedAndKickEvents() {
        scope.launch {
            sessionManager.hostEndedEvents.collect {
                clearGuestActiveJobs()
                withRemoteSyncGuard {
                    playbackController.restorePersistedPlaybackSpeed()
                    if (playbackController.playbackState.value.isPlaying) {
                        playbackController.pause()
                    }
                }
                _statusToastEvents.tryEmit("Host ended the session")
            }
        }
        scope.launch {
            sessionManager.kickedEvents.collect { reason ->
                clearGuestActiveJobs()
                withRemoteSyncGuard {
                    playbackController.restorePersistedPlaybackSpeed()
                    if (playbackController.playbackState.value.isPlaying) {
                        playbackController.pause()
                    }
                }
                _statusToastEvents.tryEmit(reason)
            }
        }
    }

    private fun observeHostTransferEvents() {
        scope.launch {
            sessionManager.hostTransferEvents.collect { newRole ->
                lastAppliedHostSeq = 0L
                lastPrefetchedTrackKey = ""
                guestTrackResolveJob?.cancel()
                guestPrefetchJob?.cancel()
                if (newRole == ListenTogetherRole.HOST) {
                    _statusToastEvents.tryEmit("You now have the Aux (Host)")
                    notifyHostPlaybackChanged()
                } else {
                    _statusToastEvents.tryEmit("Host handoff complete")
                }
            }
        }
    }

    private fun clearGuestActiveJobs() {
        guestTrackResolveJob?.cancel()
        guestTrackResolveJob = null
        guestPrefetchJob?.cancel()
        guestPrefetchJob = null
        lastPrefetchedTrackKey = ""
        latestHostPayload = null
        lastAppliedHostSeq = 0L
    }

    internal fun applyIncomingHostState(payload: ListenTogetherStatePayload) {
        if (sessionManager.uiState.value.role != ListenTogetherRole.GUEST) return
        latestHostPayload = payload
        val remoteTrack = payload.track
        val currentTrack = playbackController.playbackState.value.currentTrack

        if (remoteTrack == null) {
            guestTrackResolveJob?.cancel()
            sessionManager.setGuestSyncingTrack(false)
            if (playbackController.playbackState.value.isPlaying) {
                withRemoteSyncGuard {
                    playbackController.pause()
                }
            }
            return
        }

        if (!tracksMatch(currentTrack, remoteTrack)) {
            startGuestTrackTransition(payload, remoteTrack)
            return
        }

        if (guestTrackResolveJob?.isActive == true) {
            return
        }

        syncExistingTrack(payload, currentTrack)
    }

    private fun startGuestTrackTransition(
        initialPayload: ListenTogetherStatePayload,
        remoteTrack: SyncedTrackInfo,
    ) {
        guestTrackResolveJob?.cancel()
        lastPrefetchedTrackKey = ""
        sessionManager.setGuestSyncingTrack(true)

        guestTrackResolveJob = scope.launch {
            val localMatch = withContext(ioDispatcher) {
                findMatchingLocalTrack(remoteTrack)
            }
            if (sessionManager.uiState.value.role != ListenTogetherRole.GUEST) return@launch

            if (localMatch != null) {
                val latest = latestHostPayload ?: initialPayload
                val expectedPos = computeExpectedPosition(latest, localMatch.durationSec)
                val queueTracks = buildGuestContextQueue(latest, localMatch)
                withRemoteSyncGuard {
                    playbackController.playTrack(
                        track = localMatch,
                        contextQueue = queueTracks,
                        sourcePlaylistId = LISTEN_TOGETHER_PLAYLIST_ID,
                        startPositionMs = expectedPos,
                        autoPlay = latest.isPlaying,
                    )
                    playbackController.setTransientSyncSpeed(latest.playbackSpeed)
                }
                sessionManager.setGuestSyncingTrack(false)
                return@launch
            }

            val onlineCandidate = remoteTrack.toOnlineTrackResult()
            val cachedUrl = onlineSearchRepository.checkCachedStreamUrl(onlineCandidate)
            val initialExpectedPos = computeExpectedPosition(
                latestHostPayload ?: initialPayload,
                remoteTrack.durationMs / 1000.0,
            )

            if (!cachedUrl.isNullOrBlank()) {
                val fullTrack = onlineCandidate.toDomainTrack(streamUrlOverride = cachedUrl)
                playResolvedGuestOnlineTrack(
                    track = fullTrack,
                    initialPayload = initialPayload,
                    fallbackDurationSec = remoteTrack.durationMs / 1000.0,
                )
                return@launch
            }

            val canUsePreviewFirst = !remoteTrack.previewUrl.isNullOrBlank() &&
                initialExpectedPos < PlayerViewModel.PREVIEW_UPGRADE_SEEK_THRESHOLD_MS

            if (canUsePreviewFirst) {
                val previewTrack = onlineCandidate.toDomainTrack()
                val latestBeforePreview = latestHostPayload ?: initialPayload
                val queueTracks = buildGuestContextQueue(latestBeforePreview, previewTrack)
                withRemoteSyncGuard {
                    playbackController.playTrack(
                        track = previewTrack,
                        contextQueue = queueTracks,
                        sourcePlaylistId = LISTEN_TOGETHER_PLAYLIST_ID,
                        startPositionMs = initialExpectedPos,
                        autoPlay = latestBeforePreview.isPlaying,
                    )
                    playbackController.setTransientSyncSpeed(latestBeforePreview.playbackSpeed)
                }
                val resolvedFull = withContext(ioDispatcher) {
                    onlineSearchRepository.resolveFullStreamUrl(onlineCandidate).getOrNull()
                }
                if (sessionManager.uiState.value.role != ListenTogetherRole.GUEST) return@launch
                if (!resolvedFull.isNullOrBlank()) {
                    withRemoteSyncGuard {
                        playbackController.upgradeActiveStream(resolvedFull)
                    }
                    (latestHostPayload ?: initialPayload).let { latest ->
                        syncExistingTrack(latest, playbackController.playbackState.value.currentTrack)
                    }
                }
                sessionManager.setGuestSyncingTrack(false)
            } else {
                val resolvedFull = withContext(ioDispatcher) {
                    onlineSearchRepository.resolveFullStreamUrl(onlineCandidate).getOrNull()
                }
                if (sessionManager.uiState.value.role != ListenTogetherRole.GUEST) return@launch
                if (!resolvedFull.isNullOrBlank()) {
                    val fullTrack = onlineCandidate.toDomainTrack(streamUrlOverride = resolvedFull)
                    playResolvedGuestOnlineTrack(
                        track = fullTrack,
                        initialPayload = initialPayload,
                        fallbackDurationSec = remoteTrack.durationMs / 1000.0,
                    )
                } else if (!remoteTrack.previewUrl.isNullOrBlank()) {
                    val previewTrack = onlineCandidate.toDomainTrack()
                    playResolvedGuestOnlineTrack(
                        track = previewTrack,
                        initialPayload = initialPayload,
                        fallbackDurationSec = remoteTrack.durationMs / 1000.0,
                    )
                } else {
                    val reason = "\"${remoteTrack.title}\" can't be played — no local copy or online stream match"
                    sessionManager.reportTrackUnavailable(
                        trackTitle = remoteTrack.title,
                        reason = reason,
                    )
                    _statusToastEvents.tryEmit(reason)
                    sessionManager.setGuestSyncingTrack(false)
                }
            }
        }
    }

    private suspend fun playResolvedGuestOnlineTrack(
        track: Track,
        initialPayload: ListenTogetherStatePayload,
        fallbackDurationSec: Double,
    ) {
        val latest = latestHostPayload ?: initialPayload
        val expectedPos = computeExpectedPosition(latest, fallbackDurationSec)
        val queueTracks = buildGuestContextQueue(latest, track)
        withRemoteSyncGuard {
            playbackController.playTrack(
                track = track,
                contextQueue = queueTracks,
                sourcePlaylistId = LISTEN_TOGETHER_PLAYLIST_ID,
                startPositionMs = expectedPos,
                autoPlay = latest.isPlaying,
            )
            playbackController.setTransientSyncSpeed(latest.playbackSpeed)
        }
        // Wait briefly for ExoPlayer to finish initial buffering so drift seek lands accurately.
        withTimeoutOrNull(READY_WAIT_TIMEOUT_MS) {
            playbackController.playbackState.first { !it.isBuffering && it.durationMs > 0L }
        }
        if (sessionManager.uiState.value.role != ListenTogetherRole.GUEST) return
        val afterBufferLatest = latestHostPayload ?: latest
        val postBufferExpected = computeExpectedPosition(afterBufferLatest, fallbackDurationSec)
        val actualPos = playbackController.playbackState.value.positionMs
        if (abs(postBufferExpected - actualPos) > ListenTogetherSyncMath.SEEK_DRIFT_MS / 2L) {
            withRemoteSyncGuard {
                playbackController.seekTo(postBufferExpected)
            }
        }
        sessionManager.setGuestSyncingTrack(false)
    }

    private fun syncExistingTrack(
        payload: ListenTogetherStatePayload,
        currentTrack: Track?,
    ) {
        val pb = playbackController.playbackState.value
        val expectedPos = computeExpectedPosition(payload, currentTrack?.durationSec ?: 0.0)
        val actualPos = pb.positionMs.coerceAtLeast(0L)
        val driftMs = expectedPos - actualPos

        withRemoteSyncGuard {
            if (payload.isPlaying && !pb.isPlaying) {
                playbackController.play()
            } else if (!payload.isPlaying && pb.isPlaying) {
                playbackController.pause()
            }

            if (!payload.isPlaying) {
                if (abs(driftMs) >= ListenTogetherSyncMath.IGNORE_DRIFT_MS) {
                    playbackController.seekTo(expectedPos)
                }
                playbackController.setTransientSyncSpeed(payload.playbackSpeed)
                sessionManager.updateGuestDriftMetrics(driftMs, isNudging = false)
                return@withRemoteSyncGuard
            }

            val currentlyNudging = sessionManager.uiState.value.isSpeedNudging
            when (
                val decision = ListenTogetherSyncMath.evaluateDrift(
                    expectedPositionMs = expectedPos,
                    actualPositionMs = actualPos,
                    hostPlaybackSpeed = payload.playbackSpeed,
                    currentlyNudging = currentlyNudging,
                )
            ) {
                is ListenTogetherSyncMath.DriftAction.Ignore -> {
                    if (decision.restoreHostSpeed) {
                        playbackController.setTransientSyncSpeed(payload.playbackSpeed)
                    }
                    sessionManager.updateGuestDriftMetrics(driftMs, isNudging = false)
                }
                is ListenTogetherSyncMath.DriftAction.NudgeSpeed -> {
                    playbackController.setTransientSyncSpeed(decision.targetSpeed)
                    sessionManager.updateGuestDriftMetrics(driftMs, isNudging = true)
                }
                is ListenTogetherSyncMath.DriftAction.Seek -> {
                    playbackController.seekTo(decision.targetPositionMs)
                    playbackController.setTransientSyncSpeed(payload.playbackSpeed)
                    sessionManager.updateGuestDriftMetrics(driftMs, isNudging = false)
                }
            }
        }
    }

    private fun computeExpectedPosition(
        payload: ListenTogetherStatePayload,
        fallbackDurationSec: Double,
    ): Long {
        val ltState = sessionManager.uiState.value
        val durMs = maxOf(
            payload.track?.durationMs ?: 0L,
            (fallbackDurationSec * 1000.0).roundToLong(),
        )
        return ListenTogetherSyncMath.computeExpectedPositionMs(
            hostPositionMs = payload.positionMs,
            isPlaying = payload.isPlaying,
            sentAtEpochMs = payload.sentAtEpochMs,
            localNowMs = timeProviderMs(),
            rttMs = ltState.rttMs ?: 0L,
            clockOffsetMs = ltState.clockOffsetMs,
            hasClockSync = sessionManager.hasClockSynchronized(),
            playbackSpeed = payload.playbackSpeed,
            durationMs = durMs,
        )
    }

    private fun findMatchingLocalTrack(remote: SyncedTrackInfo): Track? {
        val libTracks = libraryRepository.tracks.value
        if (libTracks.isEmpty()) return null
        val targetTitle = OnlineAndSettingsViewModel.normalizeSearchText(remote.title)
        if (targetTitle.isEmpty()) return null
        val targetArtist = OnlineAndSettingsViewModel.normalizeSearchText(remote.artist)
        libTracks.firstOrNull {
            OnlineAndSettingsViewModel.normalizeSearchText(it.title) == targetTitle &&
                OnlineAndSettingsViewModel.normalizeSearchText(it.artist) == targetArtist
        }?.let { return it }

        return libTracks.firstOrNull { candidate ->
            if (OnlineAndSettingsViewModel.normalizeSearchText(candidate.title) != targetTitle) return@firstOrNull false
            val candArtist = OnlineAndSettingsViewModel.normalizeSearchText(candidate.artist)
            targetArtist.isEmpty() || candArtist.isEmpty() ||
                candArtist.contains(targetArtist) || targetArtist.contains(candArtist)
        }
    }

    private fun buildSyncedQueue(queue: QueueUiState): List<SyncedQueueItem> {
        val upcoming = ArrayList<Track>(MAX_SYNCED_QUEUE_ITEMS)
        upcoming.addAll(queue.userQueue.take(MAX_SYNCED_QUEUE_ITEMS))
        if (upcoming.size < MAX_SYNCED_QUEUE_ITEMS && queue.contextQueue.isNotEmpty()) {
            val idx = queue.currentTrack?.let { cur ->
                queue.contextQueue.indexOfFirst { it.id == cur.id }
            } ?: queue.currentContextIndex
            val remainingSlots = MAX_SYNCED_QUEUE_ITEMS - upcoming.size
            val tail = if (idx >= 0) queue.contextQueue.drop(idx + 1) else queue.contextQueue
            upcoming.addAll(tail.take(remainingSlots))
        }
        return upcoming.map { track ->
            track.toSyncedQueueItem()
        }
    }

    private fun buildGuestContextQueue(
        payload: ListenTogetherStatePayload,
        activeTrack: Track,
    ): List<Track> {
        val items = ArrayList<Track>(1 + payload.queue.size)
        items.add(activeTrack)
        for (qItem in payload.queue) {
            val mapped = findMatchingLocalTrack(
                SyncedTrackInfo(
                    title = qItem.title,
                    artist = qItem.artist,
                    album = qItem.album,
                    onlineId = qItem.onlineId,
                    previewUrl = qItem.previewUrl,
                    artworkUrl = qItem.artworkUrl,
                    durationMs = qItem.durationMs,
                ),
            ) ?: qItem.toOnlineTrackResult().toDomainTrack()
            items.add(mapped)
        }
        return items
    }

    private inline fun <T> withRemoteSyncGuard(block: () -> T): T {
        isApplyingRemoteSync = true
        return try {
            block()
        } finally {
            isApplyingRemoteSync = false
        }
    }

    companion object {
        const val LISTEN_TOGETHER_PLAYLIST_ID = "listen_together"
        private const val MAX_SYNCED_QUEUE_ITEMS = 12
        private const val READY_WAIT_TIMEOUT_MS = 4_000L
        private const val PREFETCH_WINDOW_MS = 15_000L
        private const val MIN_DURATION_FOR_PREFETCH_MS = 20_000L

        private val RAW_FILENAME_EXT_REGEX =
            Regex("""(?i).+\.(mp3|m4a|flac|wav|ogg|aac|opus|wma)$""")
        private val RAW_FILENAME_PATTERN_REGEX =
            Regex("""(?i)^(aud[-_ ]?\d+|rec(ording)?[-_ ]?\d+|track[-_ ]?\d+|whatsapp[-_ ]audio.*|voice[-_ ]?\d+)$""")

        internal fun isMetadataMissingOrRawFilename(track: Track): Boolean {
            val title = track.title.trim()
            val artist = track.artist.trim()
            if (title.isBlank()) return true
            if (artist.isBlank() ||
                artist.equals("Unknown Artist", ignoreCase = true) ||
                artist.equals("<unknown>", ignoreCase = true)
            ) {
                return true
            }
            if (RAW_FILENAME_EXT_REGEX.matches(title)) return true
            if (RAW_FILENAME_PATTERN_REGEX.matches(title)) return true
            return !title.contains(' ') && (title.contains('_') || title.contains('-')) && title.any { it.isDigit() }
        }

        internal fun tracksMatch(local: Track?, remote: SyncedTrackInfo?): Boolean {
            if (local == null && remote == null) return true
            if (local == null || remote == null) return false
            val remoteOnlineId = remote.onlineId?.takeIf { it.isNotBlank() }
            if (remoteOnlineId != null &&
                (local.id == "online_$remoteOnlineId" || local.id == remoteOnlineId)
            ) {
                return true
            }
            val localTitle = OnlineAndSettingsViewModel.normalizeSearchText(local.title)
            val remoteTitle = OnlineAndSettingsViewModel.normalizeSearchText(remote.title)
            if (localTitle.isEmpty() || localTitle != remoteTitle) return false
            val localArtist = OnlineAndSettingsViewModel.normalizeSearchText(local.artist)
            val remoteArtist = OnlineAndSettingsViewModel.normalizeSearchText(remote.artist)
            return localArtist.isEmpty() || remoteArtist.isEmpty() || localArtist == remoteArtist
        }

        private fun Track.toSyncedTrackInfo(): SyncedTrackInfo = SyncedTrackInfo(
            title = title,
            artist = artist,
            album = album,
            onlineId = if (isOnline) id.removePrefix("online_") else null,
            previewUrl = previewUrl,
            artworkUrl = coverArt,
            durationMs = (durationSec * 1000.0).roundToLong().coerceAtLeast(0L),
        )

        private fun Track.toSyncedQueueItem(
            addedByPeerId: String? = null,
            addedByName: String? = null,
        ): SyncedQueueItem = SyncedQueueItem(
            title = title,
            artist = artist,
            album = album,
            onlineId = if (isOnline) id.removePrefix("online_") else null,
            previewUrl = previewUrl,
            artworkUrl = coverArt,
            durationMs = (durationSec * 1000.0).roundToLong().coerceAtLeast(0L),
            addedByPeerId = addedByPeerId,
            addedByName = addedByName,
        )

        private fun SyncedTrackInfo.toOnlineTrackResult(): OnlineTrackResult = OnlineTrackResult(
            id = onlineId?.takeIf { it.isNotBlank() }
                ?: "lt_${artist.lowercase()}_${title.lowercase()}".hashCode().toString(),
            trackName = title,
            artistName = artist,
            albumName = album.ifBlank { "Listen Together" },
            previewUrl = previewUrl,
            artworkUrl = artworkUrl,
            durationMs = durationMs,
        )

        private fun SyncedQueueItem.toOnlineTrackResult(): OnlineTrackResult = OnlineTrackResult(
            id = onlineId?.takeIf { it.isNotBlank() }
                ?: "lt_${artist.lowercase()}_${title.lowercase()}".hashCode().toString(),
            trackName = title,
            artistName = artist,
            albumName = album.ifBlank { "Listen Together" },
            previewUrl = previewUrl,
            artworkUrl = artworkUrl,
            durationMs = durationMs,
        )
    }
}
