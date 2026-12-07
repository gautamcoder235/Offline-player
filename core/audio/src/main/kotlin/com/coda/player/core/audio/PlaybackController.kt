package com.coda.player.core.audio

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.coda.player.core.audio.engine.AudioOutputManager
import com.coda.player.core.audio.engine.DeckId
import com.coda.player.core.audio.engine.DualDeckAudioEngine
import com.coda.player.core.audio.queue.QueueManager
import com.coda.player.core.audio.service.CodaMediaLibraryService
import com.coda.player.core.audio.smart.SmartPlaybackMonitor
import com.coda.player.core.audio.smart.SmartPlaybackStateMachine
import com.coda.player.core.audio.timer.SleepTimerController
import com.coda.player.core.database.SettingsRepository
import com.coda.player.core.database.dao.LikedTracksDao
import com.coda.player.core.database.dao.PlayHistoryDao
import com.coda.player.core.model.AudioOutputDevice
import com.coda.player.core.model.EqualizerPreset
import com.coda.player.core.model.EqualizerState
import com.coda.player.core.model.ListenTogetherCommandAction
import com.coda.player.core.model.PlaybackPreferences
import com.coda.player.core.model.PlaybackUiState
import com.coda.player.core.model.QueueUiState
import com.coda.player.core.model.RepeatMode
import com.coda.player.core.model.SmartPlaybackSettings
import com.coda.player.core.model.SmartPlaybackStatus
import com.coda.player.core.model.Track
import com.coda.player.core.model.VisualizerFrame
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.round

/**
 * Telemetry payload emitted when a playback session finishes (dwell >= 2s).
 */
data class PlaybackSessionRecord(
    val trackId: String,
    val timestampMs: Long,
    val durationPlayedSec: Double,
    val trackDurationSec: Double,
    val completed: Boolean,
    val wasReplay: Boolean,
)

/**
 * Central @Singleton audio playback facade implementing CODA's `core:audio` -> `app` contract.
 * Coordinates [DualDeckAudioEngine], [QueueManager], [SleepTimerController],
 * [SmartPlaybackMonitor], [AudioOutputManager], and [CodaMediaLibraryService].
 */
@UnstableApi
@Singleton
class PlaybackController(
    private val context: Context?,
    private val engine: DualDeckAudioEngine,
    private val queueManager: QueueManager,
    private val settingsRepository: SettingsRepository,
    private val playHistoryDao: PlayHistoryDao,
    private val likedTracksDao: LikedTracksDao,
    private val smartPlaybackMonitor: SmartPlaybackMonitor,
    private val audioOutputManager: AudioOutputManager,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val startServiceAutomatically: Boolean = true,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        engine: DualDeckAudioEngine,
        queueManager: QueueManager,
        settingsRepository: SettingsRepository,
        playHistoryDao: PlayHistoryDao,
        likedTracksDao: LikedTracksDao,
        smartPlaybackMonitor: SmartPlaybackMonitor,
        audioOutputManager: AudioOutputManager,
    ) : this(
        context = context,
        engine = engine,
        queueManager = queueManager,
        settingsRepository = settingsRepository,
        playHistoryDao = playHistoryDao,
        likedTracksDao = likedTracksDao,
        smartPlaybackMonitor = smartPlaybackMonitor,
        audioOutputManager = audioOutputManager,
        mainDispatcher = Dispatchers.Main.immediate,
        ioDispatcher = Dispatchers.IO,
        startServiceAutomatically = true,
    )

    private data class ActiveSession(
        val trackId: String,
        val trackDurationSec: Double,
        var accumulatedSec: Double = 0.0,
        var lastTickMs: Long = System.currentTimeMillis(),
        val wasReplay: Boolean = false,
    )

    private val scope = CoroutineScope(SupervisorJob() + mainDispatcher)

    private val _playbackState = MutableStateFlow(PlaybackUiState())
    val playbackState: StateFlow<PlaybackUiState> = _playbackState.asStateFlow()

    val queueState: StateFlow<QueueUiState> = queueManager.queueState
    val visualizerFrame: StateFlow<VisualizerFrame> = engine.visualizerFrame
    val bassEnergy: StateFlow<Float> = engine.bassEnergy
    val smartPlaybackStatus: StateFlow<SmartPlaybackStatus> = smartPlaybackMonitor.status
    val audioDevices: StateFlow<List<AudioOutputDevice>> = audioOutputManager.audioDevices
    val activeDeckId: StateFlow<DeckId> = engine.activeDeckId

    private val _equalizerState = MutableStateFlow(EqualizerState())
    val equalizerState: StateFlow<EqualizerState> = _equalizerState.asStateFlow()

    private val _isCurrentTrackLiked = MutableStateFlow(false)
    val isCurrentTrackLiked: StateFlow<Boolean> = _isCurrentTrackLiked.asStateFlow()

    private var likedTrackIds: Set<String> = emptySet()
    private var playingPlaylistId: String? = null
    private var activeSession: ActiveSession? = null
    private val recentReplayMap = LinkedHashMap<String, Long>()
    private var onSessionRecordedListener: ((PlaybackSessionRecord) -> Unit)? = null
    var isExternalPlaybackControlled: (() -> Boolean)? = null
    var onExternalMediaCommand: ((ListenTogetherCommandAction, Long?) -> Boolean)? = null
    private var latestPlaybackPreferences: PlaybackPreferences? = null
    private var hasRestoredLastTrack = false
    private var mediaControllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null

    val sleepTimerController = SleepTimerController(
        dispatcher = mainDispatcher,
        onFadeMultiplierChanged = { multiplier ->
            engine.setSleepFadeMultiplier(multiplier)
        },
        onTimerExpired = {
            scope.launch {
                engine.pauseWithFadeOut(120L)
                finalizeSession(completed = false)
                _playbackState.value = _playbackState.value.copy(
                    isPlaying = false,
                    sleepTimerRemainingSec = null,
                    sleepTimerEndOfTrack = false,
                )
            }
        },
    )

    init {
        wireEngineCallbacks()
        wireSmartPlaybackCallbacks()
        observeSettingsAndLikedTracks()
        observeEngineAndTimerFlows()
        audioOutputManager.startMonitoring()
        smartPlaybackMonitor.startMonitoring()
        if (context != null && startServiceAutomatically) {
            connectMediaControllerIfNeeded()
        }
    }

    fun handleExternalMediaCommand(
        action: ListenTogetherCommandAction,
        positionMs: Long? = null,
    ): Boolean = onExternalMediaCommand?.invoke(action, positionMs) ?: false

    fun activeMedia3Player(): Player? = engine.activeMedia3Player()

    fun setOnSessionRecordedListener(listener: ((PlaybackSessionRecord) -> Unit)?) {
        onSessionRecordedListener = listener
    }

    fun playTrack(
        track: Track,
        contextQueue: List<Track>? = null,
        sourcePlaylistId: String? = null,
    ) {
        playTrack(
            track = track,
            contextQueue = contextQueue,
            sourcePlaylistId = sourcePlaylistId,
            startPositionMs = 0L,
            autoPlay = true,
        )
    }

    fun playTrack(
        track: Track,
        contextQueue: List<Track>?,
        sourcePlaylistId: String?,
        startPositionMs: Long,
        autoPlay: Boolean,
    ) {
        if (sourcePlaylistId != null || contextQueue != null) {
            playingPlaylistId = sourcePlaylistId
        }
        finalizeSession(completed = false)
        queueManager.playTrack(track, contextQueue)
        startPlaybackForTrack(
            track = track,
            isCrossfade = false,
            startPositionMs = startPositionMs,
            autoPlay = autoPlay,
        )
    }

    fun playQueueTrack(index: Int) {
        val chosen = queueManager.playQueueTrack(index) ?: return
        finalizeSession(completed = false)
        startPlaybackForTrack(chosen, isCrossfade = false)
    }

    fun togglePlayPause() {
        val curTrack = _playbackState.value.currentTrack
        if (curTrack == null) {
            val fallback = queueState.value.contextQueue.firstOrNull()
            if (fallback != null) {
                playTrack(fallback)
            }
            return
        }
        if (_playbackState.value.isPlaying) {
            pause()
        } else {
            play()
        }
    }

    fun play() {
        val curTrack = _playbackState.value.currentTrack ?: return
        val uri = curTrack.resolvePlaybackUri()
        if (!engine.hasLoadedMedia() && uri.isBlank()) {
            _playbackState.value = _playbackState.value.copy(
                isPlaying = false,
                errorMessage = "No playable audio source for ${curTrack.title}",
            )
            return
        }
        ensureMediaServiceStarted()
        smartPlaybackMonitor.requestAudioFocus()
        smartPlaybackMonitor.reportUserAction(SmartPlaybackStateMachine.UserAction.PLAY)
        activeSession?.lastTickMs = System.currentTimeMillis()
        if (!engine.hasLoadedMedia() && uri.isNotBlank()) {
            // Restore if player has not loaded URI yet
            val startPos = _playbackState.value.positionMs
            engine.loadAndPlay(
                trackKey = curTrack.id,
                streamUrl = uri,
                replayGainDb = curTrack.replayGainDb,
                startPositionMs = startPos,
            )
        } else {
            engine.playWithFadeIn()
        }
        _playbackState.value = _playbackState.value.copy(
            isPlaying = true,
            errorMessage = null,
        )
    }

    fun pause() {
        smartPlaybackMonitor.reportUserAction(SmartPlaybackStateMachine.UserAction.PAUSE)
        sleepTimerController.onUserPaused()
        tickActiveSession()
        scope.launch {
            engine.pauseWithFadeOut()
            persistLastTrackPosition()
        }
        _playbackState.value = _playbackState.value.copy(isPlaying = false)
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        engine.seekTo(clamped)
        _playbackState.value = _playbackState.value.copy(positionMs = clamped)
        persistLastTrackPosition(clamped)
    }

    fun next() {
        smartPlaybackMonitor.reportUserAction(SmartPlaybackStateMachine.UserAction.TRACK_CHANGE)
        advanceToNext(isAutoAdvance = false, isCrossfade = false)
    }

    fun previous() {
        smartPlaybackMonitor.reportUserAction(SmartPlaybackStateMachine.UserAction.TRACK_CHANGE)
        val curPos = _playbackState.value.positionMs
        when (val outcome = queueManager.previous(curPos)) {
            QueueManager.PreviousOutcome.RestartCurrent -> {
                seekTo(0L)
            }
            is QueueManager.PreviousOutcome.PlayTrack -> {
                finalizeSession(completed = false)
                startPlaybackForTrack(outcome.track, isCrossfade = false)
            }
            QueueManager.PreviousOutcome.NoOp -> Unit
        }
    }

    suspend fun upgradeActiveStream(streamUrl: String): Boolean {
        if (streamUrl.isBlank()) return false
        _playbackState.value = _playbackState.value.copy(isUpgradingStream = true)
        return try {
            val ok = engine.upgradeActiveStream(streamUrl)
            if (ok) {
                val updated = _playbackState.value.currentTrack?.copy(streamUrl = streamUrl)
                if (updated != null) {
                    queueManager.updateTrackMetadata(updated)
                    _playbackState.value = _playbackState.value.copy(currentTrack = updated)
                }
            }
            ok
        } finally {
            _playbackState.value = _playbackState.value.copy(isUpgradingStream = false)
        }
    }

    suspend fun startResolvedOnlineStreamIfCurrent(trackId: String, streamUrl: String): Boolean =
        withContext(mainDispatcher) {
            if (streamUrl.isBlank()) return@withContext false
        val cur = _playbackState.value.currentTrack ?: return@withContext false
        if (cur.id != trackId) return@withContext false
        val updated = cur.copy(streamUrl = streamUrl)
        queueManager.updateTrackMetadata(updated)
        if (engine.hasLoadedMediaForTrack(trackId)) {
            upgradeActiveStream(streamUrl)
        } else {
            val curState = _playbackState.value
            startPlaybackForTrack(
                track = updated,
                isCrossfade = false,
                startPositionMs = curState.positionMs.coerceAtLeast(0L),
                autoPlay = curState.isPlaying,
            )
            true
        }
        }

    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        engine.setVolume(clamped)
        val unmute = clamped > 0f && _playbackState.value.isMuted
        if (unmute) {
            engine.setMuted(false)
        }
        _playbackState.value = _playbackState.value.copy(
            volume = clamped,
            isMuted = if (unmute) false else _playbackState.value.isMuted,
        )
        scope.launch(ioDispatcher) {
            settingsRepository.updatePlaybackPreferences {
                it.copy(volume = clamped, isMuted = if (unmute) false else it.isMuted)
            }
        }
    }

    fun toggleMute() {
        val nextMuted = !_playbackState.value.isMuted
        engine.setMuted(nextMuted)
        _playbackState.value = _playbackState.value.copy(isMuted = nextMuted)
        scope.launch(ioDispatcher) {
            settingsRepository.updatePlaybackPreferences { it.copy(isMuted = nextMuted) }
        }
    }

    fun setCrossfadeSeconds(sec: Float) {
        val snapped = (round(sec * 2f) / 2f).coerceIn(0f, DualDeckAudioEngine.MAX_CROSSFADE_SEC)
        engine.setCrossfadeSeconds(snapped)
        _playbackState.value = _playbackState.value.copy(crossfadeSeconds = snapped)
        scope.launch(ioDispatcher) {
            settingsRepository.updatePlaybackPreferences { it.copy(crossfadeSeconds = snapped) }
        }
    }

    fun setAlbumAwareCrossfade(enabled: Boolean) {
        _playbackState.value = _playbackState.value.copy(albumAwareCrossfade = enabled)
        scope.launch(ioDispatcher) {
            settingsRepository.updatePlaybackPreferences { it.copy(albumAwareCrossfade = enabled) }
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 3.0f)
        engine.setPlaybackSpeed(clamped)
        _playbackState.value = _playbackState.value.copy(playbackSpeed = clamped)
        scope.launch(ioDispatcher) {
            settingsRepository.updatePlaybackPreferences { it.copy(playbackSpeed = clamped) }
        }
    }

    /**
     * Applies a temporary playback speed adjustment (e.g. Listen Together drift nudging)
     * without overwriting the user's persisted playback speed preference.
     */
    fun setTransientSyncSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 3.0f)
        if (kotlin.math.abs(_playbackState.value.playbackSpeed - clamped) < 0.001f) return
        engine.setPlaybackSpeed(clamped)
        _playbackState.value = _playbackState.value.copy(playbackSpeed = clamped)
    }

    /**
     * Restores the user's persisted playback speed after Listen Together drift nudging ends.
     */
    fun restorePersistedPlaybackSpeed() {
        val persisted = (latestPlaybackPreferences?.playbackSpeed ?: 1.0f).coerceIn(0.25f, 3.0f)
        engine.setPlaybackSpeed(persisted)
        _playbackState.value = _playbackState.value.copy(playbackSpeed = persisted)
    }

    fun restoreLastTrackIfNeeded(tracks: List<Track>) {
        if (tracks.isEmpty() || _playbackState.value.currentTrack != null || hasRestoredLastTrack) return
        hasRestoredLastTrack = true
        val cachedPrefs = latestPlaybackPreferences
        if (cachedPrefs != null) {
            applyRestoredTrack(tracks, cachedPrefs)
        } else {
            scope.launch {
                val loadedPrefs = runCatching {
                    withContext(ioDispatcher) { settingsRepository.playbackPreferences.first() }
                }.getOrNull() ?: return@launch
                applyRestoredTrack(tracks, loadedPrefs)
            }
        }
    }

    private fun applyRestoredTrack(tracks: List<Track>, prefs: PlaybackPreferences) {
        if (_playbackState.value.currentTrack != null) return
        val lastId = prefs.lastTrackId ?: return
        val target = tracks.firstOrNull { it.id == lastId } ?: return
        if (target.resolvePlaybackUri().isBlank()) return

        val durMs = (target.durationSec * 1000.0).toLong().coerceAtLeast(0L)
        val restoredPos = if (durMs > 0L) {
            prefs.lastPositionMs.coerceIn(0L, durMs)
        } else {
            prefs.lastPositionMs.coerceAtLeast(0L)
        }
        queueManager.setRestoredTrack(target, tracks)
        _playbackState.value = _playbackState.value.copy(
            currentTrack = target,
            isPlaying = false,
            positionMs = restoredPos,
            durationMs = durMs,
            errorMessage = null,
        )
        _isCurrentTrackLiked.value = target.id in likedTrackIds
    }

    fun setEqualizerGains(gains: List<Float>) {
        val next = _equalizerState.value.copy(
            preset = EqualizerPreset.CUSTOM,
            bandGainsDb = gains,
        ).clamped()
        applyEqualizerState(next)
    }

    fun setEqualizerBandGain(bandIndex: Int, gainDb: Float) {
        if (bandIndex !in 0..4) return
        val updated = _equalizerState.value.bandGainsDb.toMutableList()
        while (updated.size < 5) updated.add(0f)
        updated[bandIndex] = gainDb
        val next = _equalizerState.value.copy(
            preset = EqualizerPreset.CUSTOM,
            bandGainsDb = updated,
        ).clamped()
        applyEqualizerState(next)
    }

    fun selectPreset(preset: EqualizerPreset) {
        val gains = if (preset == EqualizerPreset.CUSTOM) {
            _equalizerState.value.bandGainsDb
        } else {
            preset.defaultGainsDb
        }
        val next = _equalizerState.value.copy(preset = preset, bandGainsDb = gains).clamped()
        applyEqualizerState(next)
    }

    fun setEqualizerEnabled(enabled: Boolean) {
        val next = _equalizerState.value.copy(enabled = enabled).clamped()
        applyEqualizerState(next)
    }

    fun setSleepTimer(minutesOrEndOfTrack: Int?) {
        sleepTimerController.setSleepTimer(minutesOrEndOfTrack)
    }

    fun enqueueNext(tracks: List<Track>) {
        queueManager.enqueueNext(tracks)
    }

    fun enqueueAdd(tracks: List<Track>) {
        queueManager.enqueueAdd(tracks)
    }

    fun reorderUserQueue(from: Int, to: Int) {
        queueManager.reorderUserQueue(from, to)
    }

    fun removeFromQueue(queueId: String) {
        queueManager.removeFromQueue(queueId)
    }

    fun clearUserQueue() {
        queueManager.clearUserQueue()
    }

    fun replaceSyncedQueues(
        activeTrack: Track? = _playbackState.value.currentTrack,
        userQueue: List<Track>,
        contextQueue: List<Track>,
    ) {
        queueManager.replaceSyncedQueues(
            activeTrack = activeTrack,
            newUserQueue = userQueue,
            newContextQueue = contextQueue,
        )
    }

    fun toggleShuffle() {
        val nextShuffle = queueManager.toggleShuffle()
        _playbackState.value = _playbackState.value.copy(isShuffle = nextShuffle)
        scope.launch(ioDispatcher) {
            settingsRepository.updatePlaybackPreferences { it.copy(isShuffle = nextShuffle) }
        }
    }

    fun cycleRepeat() {
        val nextRepeat = queueManager.cycleRepeat()
        _playbackState.value = _playbackState.value.copy(repeatMode = nextRepeat)
        scope.launch(ioDispatcher) {
            settingsRepository.updatePlaybackPreferences { it.copy(repeatMode = nextRepeat) }
        }
    }

    fun setRepeatMode(mode: RepeatMode) {
        queueManager.setRepeatMode(mode)
        _playbackState.value = _playbackState.value.copy(repeatMode = mode)
        scope.launch(ioDispatcher) {
            settingsRepository.updatePlaybackPreferences { it.copy(repeatMode = mode) }
        }
    }

    fun playFreshRandom(contextTracks: List<Track>): Track? {
        if (contextTracks.isEmpty()) return null
        val chosen = queueManager.selectFreshRandom(contextTracks) ?: return null
        playTrack(chosen, contextTracks)
        return chosen
    }

    fun selectAudioOutput(deviceId: String?) {
        val deviceInfo = audioOutputManager.selectDevice(deviceId)
        engine.setPreferredAudioDevice(deviceInfo)
        val activeId = audioOutputManager.activeDeviceId.value
        _playbackState.value = _playbackState.value.copy(activeAudioOutputId = activeId)
        scope.launch(ioDispatcher) {
            settingsRepository.updatePlaybackPreferences {
                it.copy(selectedOutputDeviceId = activeId)
            }
        }
    }

    fun setSmartPlaybackEnabled(enabled: Boolean) {
        val updated = smartPlaybackMonitor.currentSettings().copy(enabled = enabled)
        updateSmartPlaybackSettings(updated)
    }

    fun updateSmartPlaybackSettings(settings: SmartPlaybackSettings) {
        val normalized = settings.normalized()
        smartPlaybackMonitor.updateSettings(normalized)
        scope.launch(ioDispatcher) {
            settingsRepository.updateSmartPlaybackSettings(normalized)
        }
    }

    fun toggleCurrentTrackLike() {
        val cur = _playbackState.value.currentTrack ?: return
        scope.launch(ioDispatcher) {
            likedTracksDao.toggleLike(cur.id, System.currentTimeMillis())
        }
    }

    fun updateTrackMetadata(updated: Track) {
        queueManager.updateTrackMetadata(updated)
        if (_playbackState.value.currentTrack?.id == updated.id) {
            _playbackState.value = _playbackState.value.copy(currentTrack = updated)
        }
    }

    fun removeTrackFromQueues(trackId: String) {
        queueManager.removeTrackById(trackId)
        if (_playbackState.value.currentTrack?.id == trackId) {
            next()
        }
    }

    private fun applyEqualizerState(state: EqualizerState) {
        _equalizerState.value = state
        engine.setEqualizerState(state)
        scope.launch(ioDispatcher) {
            settingsRepository.updateEqualizerState(state)
        }
    }

    private fun startPlaybackForTrack(
        track: Track,
        isCrossfade: Boolean,
        startPositionMs: Long = 0L,
        autoPlay: Boolean = true,
    ) {
        val uri = track.resolvePlaybackUri()
        if (uri.isBlank()) {
            _playbackState.value = _playbackState.value.copy(
                currentTrack = track,
                isPlaying = false,
                errorMessage = "No playable audio source for ${track.title}",
            )
            return
        }

        ensureMediaServiceStarted()
        if (autoPlay) {
            smartPlaybackMonitor.requestAudioFocus()
            smartPlaybackMonitor.reportUserAction(SmartPlaybackStateMachine.UserAction.PLAY)
        }
        beginSession(track)

        val fallbackDurationMs = (track.durationSec * 1000.0).toLong().coerceAtLeast(0L)
        val clampedStartPos = startPositionMs.coerceAtLeast(0L)
        _playbackState.value = _playbackState.value.copy(
            currentTrack = track,
            isPlaying = autoPlay,
            positionMs = clampedStartPos,
            durationMs = fallbackDurationMs,
            playingPlaylistId = playingPlaylistId,
            errorMessage = null,
        )
        _isCurrentTrackLiked.value = track.id in likedTrackIds

        if (isCrossfade) {
            engine.transitionTo(
                trackKey = track.id,
                streamUrl = uri,
                replayGainDb = track.replayGainDb,
                crossfadeSec = _playbackState.value.crossfadeSeconds,
            )
        } else if (autoPlay) {
            engine.loadAndPlay(
                trackKey = track.id,
                streamUrl = uri,
                replayGainDb = track.replayGainDb,
                startPositionMs = clampedStartPos,
                fadeInMs = DualDeckAudioEngine.SOFT_RAMP_MS,
            )
        } else {
            engine.loadAndPlay(
                trackKey = track.id,
                streamUrl = uri,
                replayGainDb = track.replayGainDb,
                startPositionMs = clampedStartPos,
                fadeInMs = 0L,
                autoPlay = false,
            )
        }
        persistLastTrackPosition(clampedStartPos)
    }

    private fun advanceToNext(isAutoAdvance: Boolean, isCrossfade: Boolean) {
        when (val outcome = queueManager.next(isAutoAdvance)) {
            is QueueManager.NextOutcome.RepeatCurrent -> {
                finalizeSession(completed = true)
                beginSession(outcome.track)
                engine.seekTo(0L)
                engine.playWithFadeIn()
                _playbackState.value = _playbackState.value.copy(
                    positionMs = 0L,
                    isPlaying = true,
                )
            }
            is QueueManager.NextOutcome.PlayTrack -> {
                finalizeSession(completed = isAutoAdvance)
                startPlaybackForTrack(outcome.track, isCrossfade = isCrossfade)
            }
            QueueManager.NextOutcome.EndOfQueue -> {
                finalizeSession(completed = isAutoAdvance)
                engine.pauseImmediate()
                _playbackState.value = _playbackState.value.copy(
                    isPlaying = false,
                    positionMs = 0L,
                )
            }
        }
    }

    private fun wireEngineCallbacks() {
        engine.onTrackEnded = {
            if (isExternalPlaybackControlled?.invoke() == true) {
                engine.pauseImmediate()
                _playbackState.value = _playbackState.value.copy(isPlaying = false)
            } else if (sleepTimerController.state.value.isEndOfTrack) {
                sleepTimerController.onTrackEnded()
            } else {
                advanceToNext(isAutoAdvance = true, isCrossfade = false)
            }
        }
        engine.onPreloadNextNeeded = {
            val next = queueManager.peekNextTrack()
            val uri = next?.resolvePlaybackUri()
            if (next != null && !uri.isNullOrBlank()) {
                engine.preloadNext(uri, next.replayGainDb)
            }
        }
        engine.onCrossfadeNeeded = {
            if (isExternalPlaybackControlled?.invoke() != true &&
                queueState.value.repeatMode != RepeatMode.ONE &&
                !shouldBypassCrossfadeForNextTrack()
            ) {
                advanceToNext(isAutoAdvance = true, isCrossfade = true)
            }
        }
        engine.shouldBypassCrossfadeForNextTrack = {
            shouldBypassCrossfadeForNextTrack()
        }
        engine.onError = { message ->
            _playbackState.value = _playbackState.value.copy(
                isPlaying = false,
                errorMessage = message,
            )
        }
        engine.onAudioBecomingNoisy = {
            if (_playbackState.value.isPlaying) {
                smartPlaybackMonitor.reportUserAction(SmartPlaybackStateMachine.UserAction.PAUSE)
                sleepTimerController.onUserPaused()
                tickActiveSession()
                persistLastTrackPosition()
                _playbackState.value = _playbackState.value.copy(isPlaying = false)
            }
        }
    }

    private fun wireSmartPlaybackCallbacks() {
        smartPlaybackMonitor.onAutoPauseRequested = { _, _ ->
            scope.launch {
                if (_playbackState.value.isPlaying) {
                    tickActiveSession()
                    engine.pauseWithFadeOut(180L)
                    persistLastTrackPosition()
                    _playbackState.value = _playbackState.value.copy(isPlaying = false)
                }
            }
        }
        smartPlaybackMonitor.onAutoResumeRequested = {
            scope.launch {
                val curTrack = _playbackState.value.currentTrack
                if (!_playbackState.value.isPlaying && curTrack != null) {
                    val uri = curTrack.resolvePlaybackUri()
                    if (engine.hasLoadedMedia() || uri.isNotBlank()) {
                        ensureMediaServiceStarted()
                        activeSession?.lastTickMs = System.currentTimeMillis()
                        if (!engine.hasLoadedMedia()) {
                            engine.loadAndPlay(
                                trackKey = curTrack.id,
                                streamUrl = uri,
                                replayGainDb = curTrack.replayGainDb,
                                startPositionMs = _playbackState.value.positionMs,
                            )
                        } else {
                            engine.playWithFadeIn(300L)
                        }
                        _playbackState.value = _playbackState.value.copy(isPlaying = true)
                    }
                }
            }
        }
        smartPlaybackMonitor.onDuckingChanged = { ducked ->
            scope.launch {
                engine.setDucking(ducked)
            }
        }
    }

    private fun observeSettingsAndLikedTracks() {
        scope.launch {
            settingsRepository.playbackPreferences.collectLatest { prefs ->
                latestPlaybackPreferences = prefs
                engine.setVolume(prefs.volume)
                engine.setMuted(prefs.isMuted)
                engine.setCrossfadeSeconds(prefs.crossfadeSeconds)
                engine.setPlaybackSpeed(prefs.playbackSpeed)
                queueManager.setInitialPreferences(prefs.isShuffle, prefs.repeatMode)
                if (prefs.selectedOutputDeviceId != audioOutputManager.activeDeviceId.value) {
                    val info = audioOutputManager.selectDevice(prefs.selectedOutputDeviceId)
                    engine.setPreferredAudioDevice(info)
                }
                _playbackState.value = _playbackState.value.copy(
                    volume = prefs.volume,
                    isMuted = prefs.isMuted,
                    isShuffle = prefs.isShuffle,
                    repeatMode = prefs.repeatMode,
                    crossfadeSeconds = prefs.crossfadeSeconds,
                    albumAwareCrossfade = prefs.albumAwareCrossfade,
                    playbackSpeed = prefs.playbackSpeed,
                    activeAudioOutputId = audioOutputManager.activeDeviceId.value,
                )
            }
        }
        scope.launch {
            settingsRepository.equalizerState.collectLatest { eq ->
                _equalizerState.value = eq
                engine.setEqualizerState(eq)
            }
        }
        scope.launch {
            settingsRepository.smartPlaybackSettings.collectLatest { smart ->
                smartPlaybackMonitor.updateSettings(smart)
            }
        }
        scope.launch {
            likedTracksDao.observeLikedTrackIds().collectLatest { ids ->
                likedTrackIds = ids.toSet()
                val curId = _playbackState.value.currentTrack?.id
                _isCurrentTrackLiked.value = curId != null && curId in likedTrackIds
            }
        }
    }

    private fun observeEngineAndTimerFlows() {
        scope.launch {
            combine(engine.snapshot, sleepTimerController.state) { snap, timer ->
                snap to timer
            }.collectLatest { (snap, timer) ->
                val curTrack = _playbackState.value.currentTrack
                val metaDurMs = ((curTrack?.durationSec ?: 0.0) * 1000.0).toLong()
                val effectiveDur = maxOf(snap.durationMs, metaDurMs)
                if (snap.isPlaying) {
                    tickActiveSession()
                }
                sleepTimerController.updateTrackProgress(snap.positionMs, effectiveDur)
                val effectivePos = when {
                    !engine.hasLoadedMedia() -> _playbackState.value.positionMs
                    snap.isBuffering && snap.positionMs == 0L && _playbackState.value.positionMs > 0L ->
                        _playbackState.value.positionMs
                    else -> snap.positionMs
                }
                _playbackState.value = _playbackState.value.copy(
                    isPlaying = snap.isPlaying,
                    isBuffering = snap.isBuffering,
                    positionMs = effectivePos,
                    durationMs = effectiveDur,
                    sleepTimerRemainingSec = timer.remainingSec,
                    sleepTimerEndOfTrack = timer.isEndOfTrack,
                )
            }
        }
    }

    private fun beginSession(track: Track) {
        val nowMs = System.currentTimeMillis()
        val lastPlayedAt = recentReplayMap[track.id]
        val wasReplay = lastPlayedAt != null && (nowMs - lastPlayedAt) < REPLAY_WINDOW_MS
        recentReplayMap[track.id] = nowMs
        if (recentReplayMap.size > 50) {
            val oldest = recentReplayMap.keys.firstOrNull()
            if (oldest != null) recentReplayMap.remove(oldest)
        }
        activeSession = ActiveSession(
            trackId = track.id,
            trackDurationSec = track.durationSec,
            accumulatedSec = 0.0,
            lastTickMs = nowMs,
            wasReplay = wasReplay,
        )
    }

    private fun tickActiveSession() {
        val session = activeSession ?: return
        val nowMs = System.currentTimeMillis()
        val deltaSec = (nowMs - session.lastTickMs) / 1000.0
        if (deltaSec > 0.0 && deltaSec < 5.0) {
            session.accumulatedSec += deltaSec
        }
        session.lastTickMs = nowMs
    }

    private fun finalizeSession(completed: Boolean) {
        val session = activeSession ?: return
        tickActiveSession()
        activeSession = null
        val durationPlayedSec = round(session.accumulatedSec)
        if (durationPlayedSec < 2.0) return

        val isCompleted = completed ||
            (session.trackDurationSec > 0.0 && durationPlayedSec / session.trackDurationSec >= 0.8)
        val nowMs = System.currentTimeMillis()
        val record = PlaybackSessionRecord(
            trackId = session.trackId,
            timestampMs = nowMs,
            durationPlayedSec = durationPlayedSec,
            trackDurationSec = session.trackDurationSec,
            completed = isCompleted,
            wasReplay = session.wasReplay,
        )
        onSessionRecordedListener?.invoke(record)
        scope.launch(ioDispatcher) {
            runCatching {
                playHistoryDao.recordPlaybackSession(
                    trackId = record.trackId,
                    timestampMs = record.timestampMs,
                    durationPlayedSec = record.durationPlayedSec,
                    completed = record.completed,
                    wasReplay = record.wasReplay,
                )
            }
        }
    }

    private fun persistLastTrackPosition(positionMs: Long = _playbackState.value.positionMs) {
        val trackId = _playbackState.value.currentTrack?.id ?: return
        scope.launch(ioDispatcher) {
            runCatching {
                settingsRepository.setLastTrack(trackId, positionMs)
            }
        }
    }

    private fun connectMediaControllerIfNeeded() {
        val appContext = context ?: return
        if (!startServiceAutomatically) return
        if (mediaControllerFuture != null && mediaController?.isConnected == true) return
        if (mediaControllerFuture != null && mediaControllerFuture?.isDone == false) return
        runCatching {
            val token = SessionToken(
                appContext,
                ComponentName(appContext, CodaMediaLibraryService::class.java),
            )
            val future = MediaController.Builder(appContext, token).buildAsync()
            mediaControllerFuture = future
            future.addListener(
                {
                    runCatching {
                        mediaController = future.get()
                    }.onFailure {
                        mediaControllerFuture = null
                    }
                },
                ContextCompat.getMainExecutor(appContext),
            )
        }
    }

    private fun ensureMediaServiceStarted() {
        val appContext = context ?: return
        if (!startServiceAutomatically) return
        connectMediaControllerIfNeeded()
        if (!CodaMediaLibraryService.isRunning) {
            runCatching {
                val intent = Intent(appContext, CodaMediaLibraryService::class.java).apply {
                    putExtra(CodaMediaLibraryService.EXTRA_START_FOREGROUND, true)
                }
                ContextCompat.startForegroundService(appContext, intent)
            }
        }
    }

    internal fun shouldBypassCrossfadeForNextTrack(): Boolean {
        if (!_playbackState.value.albumAwareCrossfade) return false
        val qState = queueManager.queueState.value
        if (qState.isShuffle || qState.userQueue.isNotEmpty()) return false
        if (qState.repeatMode == RepeatMode.ONE) return false
        val cur = _playbackState.value.currentTrack ?: return false
        val next = queueManager.peekNextTrack() ?: return false
        return areSameAlbumTracks(cur, next)
    }

    companion object {
        private const val REPLAY_WINDOW_MS = 15L * 60L * 1000L
        private val GENERIC_ALBUM_NAMES = setOf(
            "unknown album",
            "online music",
            "singles & unsorted",
        )

        internal fun areSameAlbumTracks(first: Track, second: Track): Boolean {
            val a1 = first.album.trim()
            val a2 = second.album.trim()
            if (a1.isEmpty() || a2.isEmpty()) return false
            if (a1.lowercase() in GENERIC_ALBUM_NAMES) return false
            if (!a1.equals(a2, ignoreCase = true)) return false
            val aa1 = first.albumArtist?.trim().orEmpty()
            val aa2 = second.albumArtist?.trim().orEmpty()
            if (aa1.isNotEmpty() && aa2.isNotEmpty() && !aa1.equals(aa2, ignoreCase = true)) {
                return false
            }
            return true
        }

        internal fun Track.resolvePlaybackUri(): String {
            return when {
                streamUrl.isNotBlank() -> streamUrl
                filePath.isNotBlank() -> filePath
                !previewUrl.isNullOrBlank() -> previewUrl.orEmpty()
                else -> ""
            }
        }
    }
}
