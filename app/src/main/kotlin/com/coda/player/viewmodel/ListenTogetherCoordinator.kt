package com.coda.player.viewmodel

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.coda.player.core.audio.PlaybackController
import com.coda.player.core.database.SettingsRepository
import com.coda.player.core.library.LibraryRepository
import com.coda.player.core.model.ListenTogetherCommandAction
import com.coda.player.core.model.ListenTogetherReactionItem
import com.coda.player.core.model.ListenTogetherReactionKind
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

    @Volatile
    private var lastAppliedGuestQueueSig: String = ""

    private var guestTrackResolveJob: Job? = null
    @Volatile
    private var resolvingTrackSignature: String = ""
    private var guestPrefetchJob: Job? = null
    private var hostPreflightJob: Job? = null
    private var lastAppliedHostSeq: Long = 0L
    private var lastHostObservedTrackKey: String = ""
    private var prevHostSeqPosMs: Long = -1L
    private var prevHostSeqSentAtMs: Long = 0L
    private var prevHostWasPlaying: Boolean = false
    private var prevHostTrackKey: String = ""
    private var lastGuestSeekExecutedAtMs: Long = 0L
    private var consecutiveMacroDriftHits: Int = 0

    init {
        playbackController.isExternalPlaybackControlled = {
            sessionManager.uiState.value.role == ListenTogetherRole.GUEST
        }
        playbackController.onExternalMediaCommand = { action, pos ->
            interceptGuestControl(action, positionMs = pos)
        }
        sessionManager.registerHostStateProvider { buildCurrentHostSnapshot() }
        observeBrokerAndDisplayNameSettings()
        observeHostPlaybackChanges()
        observeIncomingHostStates()
        observeIncomingControlCommands()
        observeSkipVoteThresholds()
        observeTrackUnavailableEvents()
        observeGuestPrefetch()
        observeGuestPostBufferSync()
        observeHostEndedAndKickEvents()
        observeHostTransferEvents()
    }

    fun hostRoom(pin: String = ""): String {
        guestTrackResolveJob?.cancel()
        guestPrefetchJob?.cancel()
        lastPrefetchedTrackKey = ""
        lastAppliedGuestQueueSig = ""
        latestHostPayload = null
        lastAppliedHostSeq = 0L
        resetGuestSyncAnchors()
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
        lastAppliedGuestQueueSig = ""
        latestHostPayload = null
        lastAppliedHostSeq = 0L
        resetGuestSyncAnchors()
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
        lastAppliedGuestQueueSig = ""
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
            sessionManager.recordSystemChatEvent(
                text = "+ ${sessionManager.effectiveDisplayName()} queued \"${track.title}\"",
                kind = ListenTogetherReactionKind.SYSTEM_TRACK,
                broadcast = true,
            )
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
     * Adds multiple tracks (e.g. from album/playlist "+ Queue") to the shared room queue.
     */
    fun addTracksToRoomQueue(tracks: List<Track>): Boolean {
        if (tracks.isEmpty()) return false
        if (tracks.size == 1) return addTrackToRoomQueue(tracks.first())
        val cur = sessionManager.uiState.value
        if (!cur.isActive) return false
        val batch = tracks.take(MAX_SYNCED_QUEUE_ITEMS)
        if (cur.role == ListenTogetherRole.HOST) {
            playbackController.enqueueAdd(batch)
            notifyHostPlaybackChanged()
            _statusToastEvents.tryEmit("Added ${batch.size} songs to room queue")
            return true
        }
        var sentCount = 0
        for (track in batch) {
            val item = track.toSyncedQueueItem(
                addedByPeerId = sessionManager.localPeerId,
                addedByName = sessionManager.effectiveDisplayName(),
            )
            if (sessionManager.sendControlCommand(action = ListenTogetherCommandAction.ADD_TO_QUEUE, queueItem = item)) {
                sentCount++
            }
        }
        if (sentCount > 0) {
            _statusToastEvents.tryEmit("Sent $sentCount songs to room queue")
        }
        return sentCount > 0
    }

    fun notifyGuestQueueEditUnsupported() {
        _statusToastEvents.tryEmit("Queue order follows Host in Listen Together")
    }

    /**
     * Adds an online search track to the shared Listen Together Up-Next queue.
     */
    fun addOnlineTrackToRoomQueue(track: OnlineTrackResult): Boolean {
        val domain = track.toDomainTrack()
        return addTrackToRoomQueue(domain)
    }

    /**
     * Instantly switches the room's active track (used by `/play` AND when Guests tap songs
     * in Songs / Search / Albums / Playlists / Queue).
     * - Host: starts playback immediately (resolving full online stream if online).
     * - Guest: relays `PLAY_TRACK` to Host when `allowGuestControl == true`; notifies otherwise.
     */
    fun playTrackForRoom(
        track: Track,
        contextTracks: List<Track>? = null,
    ): Boolean {
        val cur = sessionManager.uiState.value
        if (!cur.isActive) return false
        val item = track.toSyncedQueueItem(
            addedByPeerId = sessionManager.localPeerId,
            addedByName = sessionManager.effectiveDisplayName(),
        )
        if (cur.role == ListenTogetherRole.HOST) {
            playResolvedOrOnlineOnHost(track, contextTracks)
            sessionManager.recordSystemChatEvent(
                text = "▶ ${sessionManager.effectiveDisplayName()} played \"${track.title}\"",
                kind = ListenTogetherReactionKind.SYSTEM_TRACK,
                broadcast = true,
            )
            return true
        }
        if (!cur.allowGuestControl) {
            _statusToastEvents.tryEmit("Controls are Host-only • Ask Host to allow Guest Controls (or + Queue)")
            return false
        }
        val contextItems = buildSyncedCommandContext(track, contextTracks)
        val sent = sessionManager.sendControlCommand(
            action = ListenTogetherCommandAction.PLAY_TRACK,
            queueItem = item,
            contextQueue = contextItems,
        )
        if (sent) {
            _statusToastEvents.tryEmit("Playing \"${track.title}\" for room…")
        }
        return sent
    }

    fun playOnlineTrackForRoom(
        track: OnlineTrackResult,
        contextTracks: List<Track>? = null,
    ): Boolean = playTrackForRoom(track.toDomainTrack(), contextTracks)

    private fun buildSyncedCommandContext(
        anchor: Track,
        contextTracks: List<Track>?,
    ): List<SyncedQueueItem> {
        if (contextTracks.isNullOrEmpty()) return emptyList()
        val idx = contextTracks.indexOfFirst { it.id == anchor.id }
        val ordered = if (idx >= 0) {
            contextTracks.drop(idx).take(MAX_SYNCED_QUEUE_ITEMS)
        } else {
            listOf(anchor) + contextTracks.filterNot { it.id == anchor.id }.take(MAX_SYNCED_QUEUE_ITEMS - 1)
        }
        return ordered.map { it.toSyncedQueueItem() }
    }

    /**
     * Unified room song search combining local library matches + live iTunes/YouTube catalog search
     * for `/play <song>` inside Chat.
     */
    suspend fun searchSongsForRoom(query: String): List<RoomSongSearchResult> {
        val trimmed = query.trim()
        val libTracks = libraryRepository.tracks.value
        val localMatches = if (trimmed.isEmpty()) {
            libTracks.take(6)
        } else {
            val tokens = OnlineAndSettingsViewModel.normalizeSearchText(trimmed)
                .split(' ')
                .filter { it.isNotBlank() }
            libTracks.filter { candidate ->
                val haystack = OnlineAndSettingsViewModel.normalizeSearchText(
                    "${candidate.title} ${candidate.artist} ${candidate.album}",
                )
                tokens.all { token -> haystack.contains(token) }
            }.take(6)
        }

        val onlineResults = if (trimmed.length >= 2) {
            withContext(ioDispatcher) {
                onlineSearchRepository.search(query = trimmed, limit = 10).getOrNull().orEmpty()
            }
        } else {
            emptyList()
        }

        val seenSignatures = HashSet<String>(localMatches.size + onlineResults.size)
        val merged = ArrayList<RoomSongSearchResult>(localMatches.size + onlineResults.size)
        for (local in localMatches) {
            val sig = "${OnlineAndSettingsViewModel.normalizeSearchText(local.title)}|${OnlineAndSettingsViewModel.normalizeSearchText(local.artist)}"
            if (seenSignatures.add(sig)) {
                merged.add(
                    RoomSongSearchResult(
                        id = "local_${local.id}",
                        title = local.title,
                        artist = local.artist,
                        durationStr = local.durationStr,
                        coverArt = local.coverArt,
                        isLocal = true,
                        localTrack = local,
                    ),
                )
            }
        }
        for (online in onlineResults) {
            val sig = "${OnlineAndSettingsViewModel.normalizeSearchText(online.trackName)}|${OnlineAndSettingsViewModel.normalizeSearchText(online.artistName)}"
            if (seenSignatures.add(sig)) {
                merged.add(
                    RoomSongSearchResult(
                        id = "online_${online.id}",
                        title = online.trackName,
                        artist = online.artistName,
                        durationStr = formatDurationShort(online.durationMs),
                        coverArt = online.artworkUrl,
                        isLocal = false,
                        onlineTrack = online,
                    ),
                )
            }
        }
        return merged.take(12)
    }

    private fun playResolvedOrOnlineOnHost(
        track: Track,
        contextTracks: List<Track>? = null,
    ) {
        if (!track.isOnline) {
            playbackController.playTrack(
                track = track,
                contextQueue = contextTracks,
                sourcePlaylistId = LISTEN_TOGETHER_PLAYLIST_ID,
                startPositionMs = 0L,
                autoPlay = true,
            )
            notifyHostPlaybackChanged()
            if (isMetadataMissingOrRawFilename(track)) {
                runOfflineTrackStreamPreflight(track, prefixTitle = true)
            }
            return
        }
        playbackController.playTrack(
            track = track,
            contextQueue = contextTracks,
            sourcePlaylistId = LISTEN_TOGETHER_PLAYLIST_ID,
            startPositionMs = 0L,
            autoPlay = true,
        )
        notifyHostPlaybackChanged()
        scope.launch {
            val candidate = OnlineTrackResult(
                id = track.id.removePrefix("online_"),
                trackName = track.title,
                artistName = track.artist,
                albumName = track.album,
                previewUrl = track.previewUrl,
                artworkUrl = track.coverArt,
                durationMs = (track.durationSec * 1000.0).roundToLong().coerceAtLeast(0L),
            )
            val fullUrl = withContext(ioDispatcher) {
                onlineSearchRepository.checkCachedStreamUrl(candidate)
                    ?.takeIf { it.isNotBlank() }
                    ?: onlineSearchRepository.resolveFullStreamUrl(candidate).getOrNull()
            }
            if (!fullUrl.isNullOrBlank() &&
                playbackController.playbackState.value.currentTrack?.id == track.id
            ) {
                playbackController.upgradeActiveStream(fullUrl)
            }
        }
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
                    sessionManager.recordSystemChatEvent(
                        text = "+ $who queued \"${qItem.title}\"",
                        kind = ListenTogetherReactionKind.SYSTEM_TRACK,
                        broadcast = true,
                    )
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
            ListenTogetherCommandAction.PLAY_TRACK -> {
                val qItem = cmd.queueItem ?: return
                val who = cmd.displayName.ifBlank { "A listener" }
                val resolvedTrack = withContext(ioDispatcher) {
                    resolveQueueItemForHost(qItem, allowFastPreview = true)
                }
                if (resolvedTrack != null) {
                    val resolvedContext = if (cmd.contextQueue.isNotEmpty()) {
                        cmd.contextQueue.map { cItem ->
                            if (cItem.title == qItem.title && cItem.artist == qItem.artist) {
                                resolvedTrack
                            } else {
                                mapSyncedItemToTrack(cItem)
                            }
                        }
                    } else {
                        null
                    }
                    sessionManager.clearSkipVotes()
                    if (resolvedTrack.isOnline && resolvedTrack.streamUrl == resolvedTrack.previewUrl) {
                        // Start instant preview + broadcast StateSync immediately, upgrade full stream asynchronously
                        playResolvedOrOnlineOnHost(resolvedTrack, resolvedContext)
                    } else {
                        playbackController.playTrack(
                            track = resolvedTrack,
                            contextQueue = resolvedContext,
                            sourcePlaylistId = LISTEN_TOGETHER_PLAYLIST_ID,
                            startPositionMs = 0L,
                            autoPlay = true,
                        )
                        notifyHostPlaybackChanged()
                    }
                    sessionManager.recordSystemChatEvent(
                        text = "▶ $who played \"${resolvedTrack.title}\"",
                        kind = ListenTogetherReactionKind.SYSTEM_TRACK,
                        broadcast = true,
                    )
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

    private suspend fun resolveQueueItemForHost(
        item: SyncedQueueItem,
        allowFastPreview: Boolean = false,
    ): Track? {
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
        if (allowFastPreview && !item.previewUrl.isNullOrBlank()) {
            return candidate.toDomainTrack()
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

    private fun observeGuestPostBufferSync() {
        scope.launch {
            var prevBuffering = false
            var prevTrackId = ""
            playbackController.playbackState.collect { pb ->
                val curId = pb.currentTrack?.id.orEmpty()
                if (curId != prevTrackId) {
                    prevTrackId = curId
                    prevBuffering = pb.isBuffering
                    return@collect
                }
                val finishedBuffering = prevBuffering && !pb.isBuffering
                prevBuffering = pb.isBuffering
                if (!finishedBuffering) return@collect
                if (sessionManager.uiState.value.role != ListenTogetherRole.GUEST) return@collect
                if (guestTrackResolveJob?.isActive == true) return@collect
                val latest = latestHostPayload ?: return@collect
                if (tracksMatch(pb.currentTrack, latest.track)) {
                    syncExistingTrack(latest, pb.currentTrack)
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
                resetGuestSyncAnchors()
                if (newRole == ListenTogetherRole.HOST) {
                    _statusToastEvents.tryEmit("You now have the Aux (Host)")
                    notifyHostPlaybackChanged()
                } else {
                    _statusToastEvents.tryEmit("Host handoff complete")
                }
            }
        }
    }

    private fun resetGuestSyncAnchors() {
        prevHostSeqPosMs = -1L
        prevHostSeqSentAtMs = 0L
        prevHostWasPlaying = false
        prevHostTrackKey = ""
        lastGuestSeekExecutedAtMs = 0L
        consecutiveMacroDriftHits = 0
    }

    private fun clearGuestActiveJobs() {
        guestTrackResolveJob?.cancel()
        guestTrackResolveJob = null
        resolvingTrackSignature = ""
        guestPrefetchJob?.cancel()
        guestPrefetchJob = null
        lastPrefetchedTrackKey = ""
        lastAppliedGuestQueueSig = ""
        latestHostPayload = null
        lastAppliedHostSeq = 0L
        resetGuestSyncAnchors()
    }

    internal fun applyIncomingHostState(payload: ListenTogetherStatePayload) {
        if (sessionManager.uiState.value.role != ListenTogetherRole.GUEST) return
        latestHostPayload = payload
        val remoteTrack = payload.track
        val currentTrack = playbackController.playbackState.value.currentTrack

        if (remoteTrack == null) {
            guestTrackResolveJob?.cancel()
            resolvingTrackSignature = ""
            sessionManager.setGuestSyncingTrack(false)
            syncGuestQueueFromPayload(payload, resolvedActiveTrack = null)
            if (playbackController.playbackState.value.isPlaying) {
                withRemoteSyncGuard {
                    playbackController.pause()
                }
            }
            return
        }

        val remoteSig = trackSignature(remoteTrack)
        if (!tracksMatch(currentTrack, remoteTrack)) {
            if (guestTrackResolveJob?.isActive == true && resolvingTrackSignature == remoteSig) {
                return
            }
            startGuestTrackTransition(payload, remoteTrack)
            return
        }

        syncGuestQueueFromPayload(payload, resolvedActiveTrack = currentTrack)

        if (guestTrackResolveJob?.isActive == true) {
            if (resolvingTrackSignature != remoteSig) {
                // Host switched back to currentTrack while another transition was resolving
                guestTrackResolveJob?.cancel()
                resolvingTrackSignature = ""
                sessionManager.setGuestSyncingTrack(false)
            } else {
                return
            }
        }

        syncExistingTrack(payload, currentTrack)
    }

    private fun trackSignature(info: SyncedTrackInfo?): String {
        if (info == null) return ""
        return "${info.onlineId.orEmpty()}|${OnlineAndSettingsViewModel.normalizeSearchText(info.title)}|${OnlineAndSettingsViewModel.normalizeSearchText(info.artist)}"
    }

    private fun reconcileGuestAfterTransition(fallbackPayload: ListenTogetherStatePayload) {
        if (sessionManager.uiState.value.role != ListenTogetherRole.GUEST) return
        val latest = latestHostPayload ?: fallbackPayload
        val cur = playbackController.playbackState.value.currentTrack
        if (!tracksMatch(cur, latest.track)) {
            applyIncomingHostState(latest)
        } else {
            syncExistingTrack(latest, cur)
        }
    }

    private fun startGuestTrackTransition(
        initialPayload: ListenTogetherStatePayload,
        remoteTrack: SyncedTrackInfo,
    ) {
        guestTrackResolveJob?.cancel()
        val targetSig = trackSignature(remoteTrack)
        resolvingTrackSignature = targetSig
        lastPrefetchedTrackKey = ""
        resetGuestSyncAnchors()
        sessionManager.setGuestSyncingTrack(true)

        guestTrackResolveJob = scope.launch {
            try {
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
                    lastAppliedGuestQueueSig = ""
                    syncGuestQueueFromPayload(latest, resolvedActiveTrack = localMatch)
                    reconcileGuestAfterTransition(latest)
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
                    lastAppliedGuestQueueSig = ""
                    syncGuestQueueFromPayload(latestBeforePreview, resolvedActiveTrack = previewTrack)
                    val resolvedFull = withContext(ioDispatcher) {
                        onlineSearchRepository.resolveFullStreamUrl(onlineCandidate).getOrNull()
                    }
                    if (sessionManager.uiState.value.role != ListenTogetherRole.GUEST) return@launch
                    if (!resolvedFull.isNullOrBlank()) {
                        withRemoteSyncGuard {
                            playbackController.upgradeActiveStream(resolvedFull)
                        }
                    }
                    reconcileGuestAfterTransition(latestBeforePreview)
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
                    }
                }
            } finally {
                if (resolvingTrackSignature == targetSig) {
                    resolvingTrackSignature = ""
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
        lastAppliedGuestQueueSig = ""
        syncGuestQueueFromPayload(latest, resolvedActiveTrack = track)
        // Wait briefly for ExoPlayer to finish initial buffering so drift seek lands accurately.
        withTimeoutOrNull(READY_WAIT_TIMEOUT_MS) {
            playbackController.playbackState.first { !it.isBuffering && it.durationMs > 0L }
        }
        if (sessionManager.uiState.value.role != ListenTogetherRole.GUEST) return
        val afterBufferLatest = latestHostPayload ?: latest
        val postBufferExpected = computeExpectedPosition(afterBufferLatest, fallbackDurationSec)
        val actualPos = playbackController.playbackState.value.positionMs
        if (abs(postBufferExpected - actualPos) > ListenTogetherSyncMath.SEEK_DRIFT_MS) {
            withRemoteSyncGuard {
                playbackController.seekTo(postBufferExpected)
            }
            lastGuestSeekExecutedAtMs = timeProviderMs()
        }
        reconcileGuestAfterTransition(afterBufferLatest)
    }

    private fun syncExistingTrack(
        payload: ListenTogetherStatePayload,
        currentTrack: Track?,
    ) {
        val pb = playbackController.playbackState.value
        val expectedPos = computeExpectedPosition(payload, currentTrack?.durationSec ?: 0.0)
        val actualPos = pb.positionMs.coerceAtLeast(0L)
        val driftMs = expectedPos - actualPos
        val trackKey = trackSignature(payload.track)

        // Distinguish explicit Host scrubs / resumes from steady background 5s keepalive heartbeats.
        val hostDiscontinuityMs = if (
            prevHostSeqPosMs >= 0L &&
            prevHostTrackKey == trackKey &&
            prevHostWasPlaying &&
            payload.isPlaying
        ) {
            val elapsedWall = (payload.sentAtEpochMs - prevHostSeqSentAtMs).coerceAtLeast(0L)
            val projectedHostPos = prevHostSeqPosMs + (elapsedWall * payload.playbackSpeed).roundToLong()
            abs(payload.positionMs - projectedHostPos)
        } else {
            0L
        }
        val isExplicitHostScrub =
            (!payload.isKeepalive && hostDiscontinuityMs > 1_200L) || hostDiscontinuityMs > 2_500L

        prevHostSeqPosMs = payload.positionMs
        prevHostSeqSentAtMs = payload.sentAtEpochMs
        prevHostWasPlaying = payload.isPlaying
        prevHostTrackKey = trackKey

        withRemoteSyncGuard {
            if (payload.isPlaying && !pb.isPlaying) {
                playbackController.play()
            } else if (!payload.isPlaying && pb.isPlaying) {
                playbackController.pause()
            }

            if (!payload.isPlaying) {
                consecutiveMacroDriftHits = 0
                if (abs(driftMs) >= ListenTogetherSyncMath.IGNORE_DRIFT_MS) {
                    playbackController.seekTo(expectedPos)
                    lastGuestSeekExecutedAtMs = timeProviderMs()
                }
                playbackController.setTransientSyncSpeed(payload.playbackSpeed)
                sessionManager.updateGuestDriftMetrics(driftMs, isNudging = false)
                return@withRemoteSyncGuard
            }

            // Do not repeatedly flush ExoPlayer's network buffer with seeks while buffering;
            // observeGuestPostBufferSync() reconciles cleanly once STATE_READY arrives (unless
            // Host performed a large manual scrub > 8s).
            if (pb.isBuffering && abs(driftMs) <= BUFFERING_MAJOR_SEEK_THRESHOLD_MS) {
                playbackController.setTransientSyncSpeed(payload.playbackSpeed)
                sessionManager.updateGuestDriftMetrics(driftMs, isNudging = false)
                return@withRemoteSyncGuard
            }

            val nowMs = timeProviderMs()
            val msSinceSeek = if (lastGuestSeekExecutedAtMs > 0L) {
                (nowMs - lastGuestSeekExecutedAtMs).coerceAtLeast(0L)
            } else {
                Long.MAX_VALUE
            }
            if (!isExplicitHostScrub && msSinceSeek < SEEK_SETTLE_GRACE_MS) {
                // Allow ExoPlayer to settle smoothly immediately after a seek without oscillating
                sessionManager.updateGuestDriftMetrics(driftMs, isNudging = false)
                return@withRemoteSyncGuard
            }

            val currentlyNudging = sessionManager.uiState.value.isSpeedNudging
            val decision = ListenTogetherSyncMath.evaluateDrift(
                expectedPositionMs = expectedPos,
                actualPositionMs = actualPos,
                hostPlaybackSpeed = payload.playbackSpeed,
                currentlyNudging = currentlyNudging,
                forceSeek = isExplicitHostScrub,
            )
            when (decision) {
                is ListenTogetherSyncMath.DriftAction.Ignore -> {
                    consecutiveMacroDriftHits = 0
                    if (decision.restoreHostSpeed) {
                        playbackController.setTransientSyncSpeed(payload.playbackSpeed)
                    }
                    sessionManager.updateGuestDriftMetrics(driftMs, isNudging = false)
                }
                is ListenTogetherSyncMath.DriftAction.NudgeSpeed -> {
                    consecutiveMacroDriftHits = 0
                    playbackController.setTransientSyncSpeed(decision.targetSpeed)
                    sessionManager.updateGuestDriftMetrics(driftMs, isNudging = true)
                }
                is ListenTogetherSyncMath.DriftAction.Seek -> {
                    val cooldownActive = msSinceSeek < DRIFT_SEEK_COOLDOWN_MS
                    val isCatastrophicDesync = abs(driftMs) >= CATASTROPHIC_DRIFT_SEEK_MS
                    if (isExplicitHostScrub || (!cooldownActive && isCatastrophicDesync)) {
                        consecutiveMacroDriftHits = 0
                        lastGuestSeekExecutedAtMs = nowMs
                        playbackController.seekTo(decision.targetPositionMs)
                        playbackController.setTransientSyncSpeed(payload.playbackSpeed)
                        sessionManager.updateGuestDriftMetrics(driftMs, isNudging = false)
                    } else {
                        consecutiveMacroDriftHits++
                        if (!cooldownActive && consecutiveMacroDriftHits >= CONSECUTIVE_MACRO_DRIFT_CONFIRMATIONS) {
                            consecutiveMacroDriftHits = 0
                            lastGuestSeekExecutedAtMs = nowMs
                            playbackController.seekTo(decision.targetPositionMs)
                            playbackController.setTransientSyncSpeed(payload.playbackSpeed)
                            sessionManager.updateGuestDriftMetrics(driftMs, isNudging = false)
                        } else {
                            // Prefer silent varispeed catch-up over buffer-flushing seek on single jitter spikes/cooldown
                            val nudgeSpeed = (
                                payload.playbackSpeed.coerceIn(0.25f, 3.0f) *
                                    if (driftMs > 0L) ListenTogetherSyncMath.NUDGE_FAST_MULTIPLIER else ListenTogetherSyncMath.NUDGE_SLOW_MULTIPLIER
                                ).coerceIn(0.25f, 3.0f)
                            playbackController.setTransientSyncSpeed(nudgeSpeed)
                            sessionManager.updateGuestDriftMetrics(driftMs, isNudging = true)
                        }
                    }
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
        val upcoming = ArrayList<SyncedQueueItem>(MAX_SYNCED_QUEUE_ITEMS)
        for (userTrack in queue.userQueue.take(MAX_SYNCED_QUEUE_ITEMS)) {
            upcoming.add(userTrack.toSyncedQueueItem(isUserQueued = true))
        }
        if (upcoming.size < MAX_SYNCED_QUEUE_ITEMS && queue.contextQueue.isNotEmpty()) {
            val idx = queue.currentTrack?.let { cur ->
                queue.contextQueue.indexOfFirst { it.id == cur.id }
            } ?: queue.currentContextIndex
            val remainingSlots = MAX_SYNCED_QUEUE_ITEMS - upcoming.size
            val tail = if (idx >= 0) queue.contextQueue.drop(idx + 1) else queue.contextQueue
            for (ctxTrack in tail.take(remainingSlots)) {
                upcoming.add(ctxTrack.toSyncedQueueItem(isUserQueued = false))
            }
        }
        return upcoming
    }

    private fun mapSyncedItemToTrack(qItem: SyncedQueueItem): Track {
        return findMatchingLocalTrack(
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
    }

    private fun buildQueueSignature(
        track: SyncedTrackInfo?,
        queue: List<SyncedQueueItem>,
    ): String {
        val activeKey = trackSignature(track)
        val queuePart = queue.joinToString(";") { q ->
            "${if (q.isUserQueued) 'U' else 'C'}:${q.onlineId.orEmpty()}:${q.title}:${q.artist}"
        }
        return "$activeKey||$queuePart"
    }

    private fun syncGuestQueueFromPayload(
        payload: ListenTogetherStatePayload,
        resolvedActiveTrack: Track? = null,
    ) {
        if (sessionManager.uiState.value.role != ListenTogetherRole.GUEST) return
        val sig = buildQueueSignature(payload.track, payload.queue)
        if (sig == lastAppliedGuestQueueSig) return
        lastAppliedGuestQueueSig = sig

        val userTracks = payload.queue
            .filter { it.isUserQueued }
            .map { mapSyncedItemToTrack(it) }
        val contextTail = payload.queue
            .filterNot { it.isUserQueued }
            .map { mapSyncedItemToTrack(it) }
        val active = resolvedActiveTrack ?: playbackController.playbackState.value.currentTrack
        val fullContext = buildList {
            if (active != null) add(active)
            addAll(contextTail)
        }
        withRemoteSyncGuard {
            playbackController.replaceSyncedQueues(
                activeTrack = active,
                userQueue = userTracks,
                contextQueue = fullContext,
            )
        }
    }

    private fun buildGuestContextQueue(
        payload: ListenTogetherStatePayload,
        activeTrack: Track,
    ): List<Track> {
        val items = ArrayList<Track>(1 + payload.queue.size)
        items.add(activeTrack)
        for (qItem in payload.queue.filterNot { it.isUserQueued }) {
            items.add(mapSyncedItemToTrack(qItem))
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
        private const val BUFFERING_MAJOR_SEEK_THRESHOLD_MS = 8_000L
        private const val CATASTROPHIC_DRIFT_SEEK_MS = 6_000L
        private const val DRIFT_SEEK_COOLDOWN_MS = 10_000L
        private const val SEEK_SETTLE_GRACE_MS = 2_500L
        private const val CONSECUTIVE_MACRO_DRIFT_CONFIRMATIONS = 2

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
            isUserQueued: Boolean = false,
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
            isUserQueued = isUserQueued,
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

        private fun formatDurationShort(durationMs: Long): String {
            val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
            return "%d:%02d".format(totalSec / 60L, totalSec % 60L)
        }
    }
}

data class RoomSongSearchResult(
    val id: String,
    val title: String,
    val artist: String,
    val durationStr: String,
    val coverArt: String?,
    val isLocal: Boolean,
    val localTrack: Track? = null,
    val onlineTrack: OnlineTrackResult? = null,
)
