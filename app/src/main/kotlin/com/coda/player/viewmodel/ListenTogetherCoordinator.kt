package com.coda.player.viewmodel

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.coda.player.core.audio.PlaybackController
import com.coda.player.core.database.SettingsRepository
import com.coda.player.core.library.LibraryRepository
import com.coda.player.core.model.ListenTogetherRole
import com.coda.player.core.model.ListenTogetherStatePayload
import com.coda.player.core.model.ListenTogetherUiState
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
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
 * and [OnlineSearchRepository] for host broadcasting and guest drift-corrected playback.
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

    @Volatile
    private var isApplyingRemoteSync: Boolean = false

    @Volatile
    private var latestBrokerUrl: String = ""

    @Volatile
    private var latestHostPayload: ListenTogetherStatePayload? = null

    private var guestTrackResolveJob: Job? = null
    private var lastAppliedHostSeq: Long = 0L

    init {
        observeBrokerSetting()
        observeHostPlaybackChanges()
        observeIncomingHostStates()
        observeHostEndedEvents()
    }

    fun hostRoom(pin: String = ""): String {
        guestTrackResolveJob?.cancel()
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
        latestHostPayload = null
        lastAppliedHostSeq = 0L
        withRemoteSyncGuard {
            playbackController.restorePersistedPlaybackSpeed()
        }
        sessionManager.leaveRoom()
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
        val syncedTrack = pb.currentTrack?.toSyncedTrackInfo()
        val syncedQueue = buildSyncedQueue(q)
        return ListenTogetherStatePayload(
            seq = 0L,
            hostId = sessionManager.localPeerId,
            track = syncedTrack,
            isPlaying = pb.isPlaying,
            positionMs = pb.positionMs.coerceAtLeast(0L),
            sentAtEpochMs = timeProviderMs(),
            playbackSpeed = pb.playbackSpeed,
            queue = syncedQueue,
        )
    }

    private fun observeBrokerSetting() {
        scope.launch {
            settingsRepository.appSettings
                .map { it.listenTogetherBrokerUrl }
                .collectLatest { url ->
                    latestBrokerUrl = url.trim()
                }
        }
    }

    private fun observeHostPlaybackChanges() {
        scope.launch {
            playbackController.playbackState
                .distinctUntilChangedBy { pb ->
                    "${pb.currentTrack?.id.orEmpty()}|${pb.isPlaying}|${pb.playbackSpeed}"
                }
                .collectLatest {
                    if (!isApplyingRemoteSync && sessionManager.uiState.value.role == ListenTogetherRole.HOST) {
                        sessionManager.publishHostState(buildCurrentHostSnapshot())
                    }
                }
        }
        scope.launch {
            playbackController.queueState
                .distinctUntilChangedBy { q ->
                    "${q.currentTrack?.id.orEmpty()}|${q.userQueue.size}|${q.contextQueue.size}|${q.currentContextIndex}"
                }
                .collectLatest {
                    if (!isApplyingRemoteSync && sessionManager.uiState.value.role == ListenTogetherRole.HOST) {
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

    private fun observeHostEndedEvents() {
        scope.launch {
            sessionManager.hostEndedEvents.collect {
                guestTrackResolveJob?.cancel()
                latestHostPayload = null
                withRemoteSyncGuard {
                    playbackController.restorePersistedPlaybackSpeed()
                    if (playbackController.playbackState.value.isPlaying) {
                        playbackController.pause()
                    }
                }
            }
        }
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
            SyncedQueueItem(
                title = track.title,
                artist = track.artist,
                album = track.album,
                onlineId = if (track.isOnline) track.id.removePrefix("online_") else null,
                previewUrl = track.previewUrl,
                artworkUrl = track.coverArt,
                durationMs = (track.durationSec * 1000.0).roundToLong().coerceAtLeast(0L),
            )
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
            ) ?: OnlineTrackResult(
                id = qItem.onlineId ?: "lt_${qItem.artist.hashCode()}_${qItem.title.hashCode()}",
                trackName = qItem.title,
                artistName = qItem.artist,
                albumName = qItem.album.ifBlank { "Listen Together" },
                previewUrl = qItem.previewUrl,
                artworkUrl = qItem.artworkUrl,
                durationMs = qItem.durationMs,
            ).toDomainTrack()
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
    }
}
