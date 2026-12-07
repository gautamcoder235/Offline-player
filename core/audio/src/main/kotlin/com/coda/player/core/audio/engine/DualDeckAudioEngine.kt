package com.coda.player.core.audio.engine

import android.content.Context
import android.media.AudioDeviceInfo
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.coda.player.core.audio.dsp.CodaAudioPipeline
import com.coda.player.core.model.EqualizerState
import com.coda.player.core.model.VisualizerFrame
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Abstraction over a single ExoPlayer deck so [DualDeckAudioEngine] can be unit-tested
 * deterministically without native AudioTrack hardware.
 */
@UnstableApi
interface DeckPlayer {
    val player: Player?
    val pipeline: CodaAudioPipeline
    var currentUri: String?
    val isPlaying: Boolean
    val playWhenReady: Boolean
    val playbackState: Int
    val currentPositionMs: Long
    val durationMs: Long

    fun setMediaUri(uri: String, startPositionMs: Long = 0L)
    fun prepare()
    fun play()
    fun pause()
    fun stop()
    fun seekTo(positionMs: Long)
    fun setPreferredAudioDevice(deviceInfo: AudioDeviceInfo?)
    fun setPlaybackSpeed(speed: Float)
    fun setListener(listener: DeckEventListener?)
    fun release()
}

interface DeckEventListener {
    fun onPlaybackStateChanged(state: Int)
    fun onIsPlayingChanged(isPlaying: Boolean)
    fun onPlayerError(message: String)
    fun onAudioBecomingNoisy()
}

@UnstableApi
internal class ExoDeckPlayer(
    private val context: Context,
    override val pipeline: CodaAudioPipeline,
) : DeckPlayer {

    private var eventListener: DeckEventListener? = null
    override var currentUri: String? = null
    private var playbackParameters: PlaybackParameters = PlaybackParameters(1.0f, 1.0f)

    private val exoPlayer: ExoPlayer by lazy {
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(pipeline.asArray())
                    .build()
            }
        }
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        ExoPlayer.Builder(context, renderersFactory)
            .setLooper(Looper.getMainLooper())
            .setAudioAttributes(audioAttributes, false)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .apply {
                volume = 1.0f
                playbackParameters = this@ExoDeckPlayer.playbackParameters
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        eventListener?.onPlaybackStateChanged(playbackState)
                    }

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        eventListener?.onIsPlayingChanged(isPlaying)
                    }

                    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                        if (!playWhenReady &&
                            reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY
                        ) {
                            eventListener?.onAudioBecomingNoisy()
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        eventListener?.onPlayerError(error.message ?: "Audio playback error")
                    }
                })
            }
    }

    override val player: Player
        get() = exoPlayer

    override val isPlaying: Boolean
        get() = exoPlayer.isPlaying

    override val playWhenReady: Boolean
        get() = exoPlayer.playWhenReady

    override val playbackState: Int
        get() = exoPlayer.playbackState

    override val currentPositionMs: Long
        get() = exoPlayer.currentPosition.coerceAtLeast(0L)

    override val durationMs: Long
        get() = exoPlayer.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L

    override fun setMediaUri(uri: String, startPositionMs: Long) {
        currentUri = uri
        val parsed = if (uri.contains("://") || uri.startsWith("content:") || uri.startsWith("file:")) {
            Uri.parse(uri)
        } else {
            Uri.fromFile(java.io.File(uri))
        }
        val item = MediaItem.fromUri(parsed)
        if (startPositionMs > 0L) {
            exoPlayer.setMediaItem(item, startPositionMs)
        } else {
            exoPlayer.setMediaItem(item)
        }
    }

    override fun prepare() {
        exoPlayer.prepare()
    }

    override fun play() {
        if (exoPlayer.playbackState == Player.STATE_IDLE && !currentUri.isNullOrBlank()) {
            exoPlayer.prepare()
        } else if (exoPlayer.playbackState == Player.STATE_ENDED) {
            exoPlayer.seekTo(0L)
        }
        exoPlayer.playWhenReady = true
        exoPlayer.play()
    }

    override fun pause() {
        exoPlayer.playWhenReady = false
        exoPlayer.pause()
    }

    override fun stop() {
        exoPlayer.stop()
    }

    override fun seekTo(positionMs: Long) {
        exoPlayer.seekTo(positionMs.coerceAtLeast(0L))
    }

    override fun setPreferredAudioDevice(deviceInfo: AudioDeviceInfo?) {
        exoPlayer.setPreferredAudioDevice(deviceInfo)
    }

    override fun setPlaybackSpeed(speed: Float) {
        val params = PlaybackParameters(speed.coerceIn(0.25f, 3.0f), 1.0f)
        playbackParameters = params
        exoPlayer.playbackParameters = params
    }

    override fun setListener(listener: DeckEventListener?) {
        eventListener = listener
        // Ensure player is instantiated on the calling thread when listener is attached.
        exoPlayer
    }

    override fun release() {
        exoPlayer.release()
    }
}

enum class DeckId { A, B }

data class DeckPlaybackSnapshot(
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val activeDeck: DeckId = DeckId.A,
)

/**
 * Dual-deck ExoPlayer coordinator (Deck A & Deck B) supporting:
 * - Separate DSP chains (ReplayGain, 5-Band EQ, FFT Tap, Master Gain)
 * - 0..12s (0.5s step) equal-power crossfade
 * - 15s-before-EOF preload & zero-stall gapless switching when crossfade == 0
 * - Soft play/pause fade ramps (~120ms)
 * - Live 30s-preview-to-full-stream hot swap ([upgradeActiveStream]) with 150ms crossfade
 */
@OptIn(ExperimentalCoroutinesApi::class)
@UnstableApi
open class DualDeckAudioEngine(
    private val deckFactory: (DeckId, CodaAudioPipeline) -> DeckPlayer,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) {
    constructor(context: Context) : this(
        deckFactory = { _, pipeline -> ExoDeckPlayer(context, pipeline) },
        mainDispatcher = Dispatchers.Main.immediate,
    )

    private val scope = CoroutineScope(SupervisorJob() + mainDispatcher)

    val pipelineA = CodaAudioPipeline()
    val pipelineB = CodaAudioPipeline()

    private val deckA: DeckPlayer = deckFactory(DeckId.A, pipelineA)
    private val deckB: DeckPlayer = deckFactory(DeckId.B, pipelineB)

    private val _activeDeckId = MutableStateFlow(DeckId.A)
    val activeDeckId: StateFlow<DeckId> = _activeDeckId.asStateFlow()

    private val _snapshot = MutableStateFlow(DeckPlaybackSnapshot())
    val snapshot: StateFlow<DeckPlaybackSnapshot> = _snapshot.asStateFlow()

    val visualizerFrame: StateFlow<VisualizerFrame> = _activeDeckId
        .flatMapLatest { id -> if (id == DeckId.A) pipelineA.spectrumTapProcessor.visualizerFrame else pipelineB.spectrumTapProcessor.visualizerFrame }
        .stateIn(scope, SharingStarted.Eagerly, VisualizerFrame())

    val bassEnergy: StateFlow<Float> = _activeDeckId
        .flatMapLatest { id -> if (id == DeckId.A) pipelineA.spectrumTapProcessor.bassEnergy else pipelineB.spectrumTapProcessor.bassEnergy }
        .stateIn(scope, SharingStarted.Eagerly, 0f)

    private val transitionCounter = AtomicLong(0L)
    private val upgradeMutex = Mutex()
    private var crossfadeJob: Job? = null
    private var progressJob: Job? = null
    private var pendingCrossfadeCompletion = false
    @Volatile
    private var desiredPlaying: Boolean = false
    private var preloadedTrackKey: String? = null
    private var crossfadeTriggeredForTrackKey: String? = null
    private var currentTrackKey: String? = null
    private var crossfadeSeconds: Float = 0f
    private var playbackSpeed: Float = 1.0f

    var onTrackEnded: (() -> Unit)? = null
    var onPreloadNextNeeded: (() -> Unit)? = null
    var onCrossfadeNeeded: (() -> Unit)? = null
    var shouldBypassCrossfadeForNextTrack: (() -> Boolean)? = null
    var onError: ((String) -> Unit)? = null
    var onAudioBecomingNoisy: (() -> Unit)? = null

    init {
        attachDeckListener(DeckId.A, deckA)
        attachDeckListener(DeckId.B, deckB)
        pipelineA.replayGainProcessor.setDeckGain(1.0f, 0L)
        pipelineB.replayGainProcessor.setDeckGain(0.0f, 0L)
        startProgressLoop()
    }

    private fun attachDeckListener(id: DeckId, deck: DeckPlayer) {
        deck.setListener(object : DeckEventListener {
            override fun onPlaybackStateChanged(state: Int) {
                if (_activeDeckId.value != id) return
                if (state == Player.STATE_ENDED && !pendingCrossfadeCompletion) {
                    desiredPlaying = false
                }
                val playingFlag = when {
                    state == Player.STATE_BUFFERING && desiredPlaying && deck.playWhenReady -> true
                    state == Player.STATE_ENDED -> false
                    else -> null
                }
                updateSnapshot(playingOverride = playingFlag, stateOverride = state)
                if (state == Player.STATE_ENDED) {
                    if (!pendingCrossfadeCompletion) {
                        onTrackEnded?.invoke()
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (_activeDeckId.value != id) return
                // ExoPlayer emits isPlaying=false whenever playbackState == STATE_BUFFERING even
                // when playWhenReady is true; preserve intended playing state while buffering so UI
                // and Listen Together don't flicker into a false pause state mid-song-change.
                if (!isPlaying && deck.playbackState == Player.STATE_BUFFERING && desiredPlaying && deck.playWhenReady) {
                    updateSnapshot(playingOverride = true, stateOverride = Player.STATE_BUFFERING)
                    return
                }
                if (isPlaying) {
                    desiredPlaying = true
                }
                updateSnapshot(playingOverride = isPlaying)
            }

            override fun onPlayerError(message: String) {
                if (_activeDeckId.value != id) return
                desiredPlaying = false
                updateSnapshot(playingOverride = false)
                onError?.invoke(message)
            }

            override fun onAudioBecomingNoisy() {
                if (_activeDeckId.value != id) return
                desiredPlaying = false
                updateSnapshot(playingOverride = false)
                onAudioBecomingNoisy?.invoke()
            }
        })
    }

    private fun activeDeck(): DeckPlayer = if (_activeDeckId.value == DeckId.A) deckA else deckB
    private fun idleDeck(): DeckPlayer = if (_activeDeckId.value == DeckId.A) deckB else deckA

    fun activeMedia3Player(): Player? = activeDeck().player

    fun hasLoadedMedia(): Boolean = activeDeck().currentUri != null

    fun hasLoadedMediaForTrack(trackKey: String): Boolean =
        hasLoadedMedia() && currentTrackKey == trackKey

    fun setCrossfadeSeconds(seconds: Float) {
        val snapped = (kotlin.math.round(seconds * 2f) / 2f).coerceIn(0f, MAX_CROSSFADE_SEC)
        crossfadeSeconds = snapped
    }

    fun setEqualizerState(state: EqualizerState) {
        pipelineA.eqProcessor.applyState(state)
        pipelineB.eqProcessor.applyState(state)
    }

    fun setVolume(volume: Float) {
        pipelineA.masterGainProcessor.setVolume(volume)
        pipelineB.masterGainProcessor.setVolume(volume)
    }

    fun setMuted(muted: Boolean) {
        pipelineA.masterGainProcessor.setMuted(muted)
        pipelineB.masterGainProcessor.setMuted(muted)
    }

    fun setSleepFadeMultiplier(multiplier: Float) {
        pipelineA.masterGainProcessor.setSleepFadeMultiplier(multiplier)
        pipelineB.masterGainProcessor.setSleepFadeMultiplier(multiplier)
    }

    fun setDucking(ducked: Boolean) {
        val target = if (ducked) DUCK_GAIN_MULTIPLIER else 1.0f
        pipelineA.masterGainProcessor.setDuckMultiplier(target)
        pipelineB.masterGainProcessor.setDuckMultiplier(target)
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 3.0f)
        if (kotlin.math.abs(playbackSpeed - clamped) < 0.001f) return
        playbackSpeed = clamped
        deckA.setPlaybackSpeed(playbackSpeed)
        deckB.setPlaybackSpeed(playbackSpeed)
    }

    fun setPreferredAudioDevice(deviceInfo: AudioDeviceInfo?) {
        deckA.setPreferredAudioDevice(deviceInfo)
        deckB.setPreferredAudioDevice(deviceInfo)
    }

    fun loadAndPlay(
        trackKey: String,
        streamUrl: String,
        replayGainDb: Double?,
        startPositionMs: Long = 0L,
        fadeInMs: Long = SOFT_RAMP_MS,
    ) {
        loadAndPlayInternal(
            trackKey = trackKey,
            streamUrl = streamUrl,
            replayGainDb = replayGainDb,
            startPositionMs = startPositionMs,
            fadeInMs = fadeInMs,
            autoPlay = true,
        )
    }

    fun loadAndPlay(
        trackKey: String,
        streamUrl: String,
        replayGainDb: Double?,
        startPositionMs: Long,
        fadeInMs: Long,
        autoPlay: Boolean,
    ) {
        loadAndPlayInternal(
            trackKey = trackKey,
            streamUrl = streamUrl,
            replayGainDb = replayGainDb,
            startPositionMs = startPositionMs,
            fadeInMs = fadeInMs,
            autoPlay = autoPlay,
        )
    }

    private fun loadAndPlayInternal(
        trackKey: String,
        streamUrl: String,
        replayGainDb: Double?,
        startPositionMs: Long,
        fadeInMs: Long,
        autoPlay: Boolean,
    ) {
        val opId = transitionCounter.incrementAndGet()
        crossfadeJob?.cancel()
        pendingCrossfadeCompletion = false
        desiredPlaying = autoPlay
        currentTrackKey = trackKey
        preloadedTrackKey = null
        crossfadeTriggeredForTrackKey = null

        val active = activeDeck()
        val idle = idleDeck()

        // Zero-stall reuse if idle deck already pre-buffered this URI
        if (startPositionMs == 0L &&
            idle.currentUri == streamUrl &&
            idle.playbackState == Player.STATE_READY
        ) {
            active.pause()
            active.pipeline.replayGainProcessor.setDeckGain(0f, 0L)
            switchToDeck(idle, replayGainDb, fadeInMs, startPositionMs, autoPlay)
            return
        }

        idle.pause()
        idle.pipeline.replayGainProcessor.setDeckGain(0f, 0L)

        active.pipeline.replayGainProcessor.setReplayGainDb(replayGainDb)
        active.pipeline.replayGainProcessor.setDeckGain(1.0f, 0L)
        if (autoPlay) {
            active.pipeline.replayGainProcessor.setEnvelopeGain(0.0f, 0L)
        } else {
            active.pipeline.replayGainProcessor.setEnvelopeGain(1.0f, 0L)
        }
        active.setMediaUri(streamUrl, startPositionMs)
        active.prepare()
        if (transitionCounter.get() == opId) {
            if (autoPlay) {
                active.pipeline.replayGainProcessor.setEnvelopeGain(1.0f, fadeInMs)
                active.play()
                updateSnapshot(playingOverride = true, positionOverride = startPositionMs)
            } else {
                active.pause()
                updateSnapshot(playingOverride = false, positionOverride = startPositionMs)
            }
        }
    }

    fun preloadNext(streamUrl: String, replayGainDb: Double?) {
        if (streamUrl.isBlank()) return
        val idle = idleDeck()
        if (idle.currentUri != streamUrl || idle.playbackState == Player.STATE_IDLE) {
            idle.pause()
            idle.pipeline.replayGainProcessor.setDeckGain(0f, 0L)
            idle.pipeline.replayGainProcessor.setReplayGainDb(replayGainDb)
            idle.pipeline.replayGainProcessor.setEnvelopeGain(1f, 0L)
            idle.setMediaUri(streamUrl)
            idle.prepare()
        }
    }

    fun transitionTo(
        trackKey: String,
        streamUrl: String,
        replayGainDb: Double?,
        crossfadeSec: Float = crossfadeSeconds,
    ) {
        val opId = transitionCounter.incrementAndGet()
        crossfadeJob?.cancel()
        desiredPlaying = true
        currentTrackKey = trackKey
        preloadedTrackKey = null
        crossfadeTriggeredForTrackKey = null

        val oldDeck = activeDeck()
        val nextDeck = idleDeck()
        val nextId = if (_activeDeckId.value == DeckId.A) DeckId.B else DeckId.A

        if (nextDeck.currentUri != streamUrl || nextDeck.playbackState == Player.STATE_IDLE) {
            nextDeck.pause()
            nextDeck.setMediaUri(streamUrl)
            nextDeck.prepare()
        } else if (nextDeck.currentPositionMs > 50L) {
            nextDeck.seekTo(0L)
        }
        nextDeck.pipeline.replayGainProcessor.setReplayGainDb(replayGainDb)
        nextDeck.pipeline.replayGainProcessor.setEnvelopeGain(1.0f, 0L)

        val fadeDurationMs = (crossfadeSec.coerceIn(0f, MAX_CROSSFADE_SEC) * 1000f).toLong()
        if (fadeDurationMs <= 50L) {
            // Gapless switch
            pendingCrossfadeCompletion = false
            nextDeck.pipeline.replayGainProcessor.setDeckGain(1.0f, 0L)
            oldDeck.pipeline.replayGainProcessor.setDeckGain(0.0f, 0L)
            _activeDeckId.value = nextId
            oldDeck.pause()
            nextDeck.play()
            updateSnapshot(playingOverride = true)
            return
        }

        // Equal-power overlapping crossfade: hold oldDeck at full gain while nextDeck buffers to STATE_READY.
        pendingCrossfadeCompletion = true
        nextDeck.pipeline.replayGainProcessor.setDeckGain(0.0f, 0L)
        _activeDeckId.value = nextId
        nextDeck.play()
        updateSnapshot(playingOverride = true)

        crossfadeJob = scope.launch {
            val waitStartMs = System.currentTimeMillis()
            while ((nextDeck.playbackState == Player.STATE_BUFFERING || nextDeck.playbackState == Player.STATE_IDLE) &&
                transitionCounter.get() == opId &&
                System.currentTimeMillis() - waitStartMs <= UPGRADE_TIMEOUT_MS
            ) {
                delay(CROSSFADE_STEP_MS)
            }
            if (transitionCounter.get() != opId) return@launch
            if (nextDeck.playbackState == Player.STATE_ENDED) {
                oldDeck.pause()
                oldDeck.pipeline.replayGainProcessor.setDeckGain(0.0f, 0L)
                pendingCrossfadeCompletion = false
                return@launch
            }
            runEqualPowerCrossfade(
                opId = opId,
                fadeOutDeck = oldDeck,
                fadeInDeck = nextDeck,
                durationMs = fadeDurationMs,
            )
            if (transitionCounter.get() == opId) {
                oldDeck.pause()
                oldDeck.pipeline.replayGainProcessor.setDeckGain(0.0f, 0L)
                pendingCrossfadeCompletion = false
            }
        }
    }

    /**
     * Seamlessly upgrades the active deck from a 30s online preview to a resolved full stream
     * at the live playback timestamp with a 150ms equal-power crossfade.
     */
    suspend fun upgradeActiveStream(newStreamUrl: String): Boolean = withContext(mainDispatcher) {
        if (newStreamUrl.isBlank()) return@withContext false
        upgradeMutex.withLock {
            val currentDeck = activeDeck()
            if (currentDeck.currentUri == newStreamUrl) return@withLock true

            val opId = transitionCounter.get()
            val targetDeck = idleDeck()
            val targetId = if (_activeDeckId.value == DeckId.A) DeckId.B else DeckId.A

            targetDeck.pause()
            targetDeck.pipeline.replayGainProcessor.setDeckGain(0f, 0L)
            // Preserve exact linear replayGain from current deck
            val currentReplayDb = kotlin.math.log10(
                currentDeck.pipeline.replayGainProcessor.currentReplayGainLinear.toDouble().coerceAtLeast(0.01),
            ) * 20.0
            targetDeck.pipeline.replayGainProcessor.setReplayGainDb(currentReplayDb, 0L)
            targetDeck.pipeline.replayGainProcessor.setEnvelopeGain(1f, 0L)

            val initialPosMs = maxOf(currentDeck.currentPositionMs, _snapshot.value.positionMs)
            targetDeck.setMediaUri(newStreamUrl, initialPosMs)
            targetDeck.prepare()

            // Wait until ready or timeout (9s matching audioEngine.ts)
            val startWait = System.currentTimeMillis()
            while (targetDeck.playbackState == Player.STATE_BUFFERING || targetDeck.playbackState == Player.STATE_IDLE) {
                if (transitionCounter.get() != opId) return@withLock false
                if (System.currentTimeMillis() - startWait > UPGRADE_TIMEOUT_MS) return@withLock false
                delay(25L)
            }
            if (targetDeck.playbackState == Player.STATE_ENDED) return@withLock false
            if (transitionCounter.get() != opId) return@withLock false

            val livePosMs = maxOf(currentDeck.currentPositionMs, _snapshot.value.positionMs)
            if (livePosMs > 50L && kotlin.math.abs(targetDeck.currentPositionMs - livePosMs) > 250L) {
                targetDeck.seekTo(livePosMs)
            }

            // Use intended playback state so upgrading while the preview is still buffering keeps playing!
            val shouldBePlaying = desiredPlaying || currentDeck.playWhenReady || currentDeck.isPlaying
            if (shouldBePlaying && currentDeck.isPlaying) {
                _activeDeckId.value = targetId
                preloadedTrackKey = null
                crossfadeTriggeredForTrackKey = null
                targetDeck.play()
                updateSnapshot(playingOverride = true)
                runEqualPowerCrossfade(
                    opId = opId,
                    fadeOutDeck = currentDeck,
                    fadeInDeck = targetDeck,
                    durationMs = STREAM_UPGRADE_CROSSFADE_MS,
                )
                if (transitionCounter.get() == opId) {
                    currentDeck.pause()
                    currentDeck.pipeline.replayGainProcessor.setDeckGain(0f, 0L)
                }
            } else if (shouldBePlaying) {
                // Active preview was still buffering (or playWhenReady == true): promote & play full deck directly.
                targetDeck.pipeline.replayGainProcessor.setDeckGain(1f, 0L)
                currentDeck.pipeline.replayGainProcessor.setDeckGain(0f, 0L)
                _activeDeckId.value = targetId
                preloadedTrackKey = null
                crossfadeTriggeredForTrackKey = null
                currentDeck.pause()
                targetDeck.play()
                updateSnapshot(playingOverride = true)
            } else {
                targetDeck.pipeline.replayGainProcessor.setDeckGain(1f, 0L)
                currentDeck.pipeline.replayGainProcessor.setDeckGain(0f, 0L)
                _activeDeckId.value = targetId
                preloadedTrackKey = null
                crossfadeTriggeredForTrackKey = null
                currentDeck.pause()
                targetDeck.pause()
                updateSnapshot(playingOverride = false)
            }
            true
        }
    }

    fun playWithFadeIn(durationMs: Long = SOFT_RAMP_MS) {
        transitionCounter.incrementAndGet()
        crossfadeJob?.cancel()
        pendingCrossfadeCompletion = false
        desiredPlaying = true
        val active = activeDeck()
        active.pipeline.replayGainProcessor.setDeckGain(1.0f, 0L)
        active.pipeline.replayGainProcessor.setEnvelopeGain(0.0f, 0L)
        active.pipeline.replayGainProcessor.setEnvelopeGain(1.0f, durationMs)
        active.play()
        updateSnapshot(playingOverride = true)
    }

    suspend fun pauseWithFadeOut(durationMs: Long = SOFT_RAMP_MS) = withContext(mainDispatcher) {
        val opId = transitionCounter.incrementAndGet()
        crossfadeJob?.cancel()
        pendingCrossfadeCompletion = false
        desiredPlaying = false
        val active = activeDeck()
        if (active.isPlaying && durationMs > 0L) {
            active.pipeline.replayGainProcessor.setEnvelopeGain(0.0f, durationMs)
            delay(durationMs)
        }
        if (transitionCounter.get() == opId) {
            deckA.pause()
            deckB.pause()
            active.pipeline.replayGainProcessor.setEnvelopeGain(1.0f, 0L)
            updateSnapshot(playingOverride = false)
        }
    }

    fun pauseImmediate() {
        transitionCounter.incrementAndGet()
        crossfadeJob?.cancel()
        pendingCrossfadeCompletion = false
        desiredPlaying = false
        deckA.pause()
        deckB.pause()
        activeDeck().pipeline.replayGainProcessor.setEnvelopeGain(1.0f, 0L)
        updateSnapshot(playingOverride = false)
    }

    fun seekTo(positionMs: Long) {
        val deck = activeDeck()
        val dur = deck.durationMs
        val clamped = if (dur > 0L) {
            positionMs.coerceIn(0L, (dur - 100L).coerceAtLeast(0L))
        } else {
            positionMs.coerceAtLeast(0L)
        }
        deck.seekTo(clamped)
        updateSnapshot(positionOverride = clamped)
    }

    fun release() {
        progressJob?.cancel()
        crossfadeJob?.cancel()
        deckA.release()
        deckB.release()
    }

    private fun switchToDeck(
        deck: DeckPlayer,
        replayGainDb: Double?,
        fadeInMs: Long,
        startPositionMs: Long,
        autoPlay: Boolean = true,
    ) {
        val targetId = if (deck === deckA) DeckId.A else DeckId.B
        deck.pipeline.replayGainProcessor.setReplayGainDb(replayGainDb)
        deck.pipeline.replayGainProcessor.setDeckGain(1.0f, 0L)
        deck.pipeline.replayGainProcessor.setEnvelopeGain(if (autoPlay) 0.0f else 1.0f, 0L)
        if (startPositionMs > 0L) {
            deck.seekTo(startPositionMs)
        } else if (deck.currentPositionMs > 50L) {
            deck.seekTo(0L)
        }
        _activeDeckId.value = targetId
        if (autoPlay) {
            deck.pipeline.replayGainProcessor.setEnvelopeGain(1.0f, fadeInMs)
            deck.play()
            updateSnapshot(playingOverride = true, positionOverride = startPositionMs)
        } else {
            deck.pause()
            updateSnapshot(playingOverride = false, positionOverride = startPositionMs)
        }
    }

    private suspend fun runEqualPowerCrossfade(
        opId: Long,
        fadeOutDeck: DeckPlayer,
        fadeInDeck: DeckPlayer,
        durationMs: Long,
    ) {
        val steps = (durationMs / CROSSFADE_STEP_MS).toInt().coerceAtLeast(1)
        val stepDelay = durationMs / steps
        for (step in 1..steps) {
            if (transitionCounter.get() != opId) return
            val t = (step.toDouble() / steps.toDouble()).coerceIn(0.0, 1.0)
            val inGain = sin(t * PI / 2.0).toFloat()
            val outGain = cos(t * PI / 2.0).toFloat()
            fadeInDeck.pipeline.replayGainProcessor.setDeckGain(inGain, stepDelay)
            fadeOutDeck.pipeline.replayGainProcessor.setDeckGain(outGain, stepDelay)
            delay(stepDelay)
        }
    }

    private fun startProgressLoop() {
        progressJob = scope.launch {
            while (isActive) {
                val deck = activeDeck()
                if (deck.isPlaying || deck.playbackState == Player.STATE_BUFFERING) {
                    updateSnapshot()
                    checkTransitionTriggers(deck)
                }
                delay(PROGRESS_POLL_MS)
            }
        }
    }

    private fun checkTransitionTriggers(deck: DeckPlayer) {
        val dur = deck.durationMs
        val pos = deck.currentPositionMs
        val key = currentTrackKey ?: return
        if (!deck.isPlaying || dur <= 0L) return
        val remainingMs = (dur - pos).coerceAtLeast(0L)

        val effectiveCrossfadeSec = if (crossfadeSeconds > 0.05f &&
            shouldBypassCrossfadeForNextTrack?.invoke() != true
        ) {
            crossfadeSeconds
        } else {
            0f
        }

        if (effectiveCrossfadeSec <= 0.05f) {
            if (dur > GAPLESS_PRELOAD_WINDOW_MS &&
                remainingMs <= GAPLESS_PRELOAD_WINDOW_MS &&
                preloadedTrackKey != key
            ) {
                preloadedTrackKey = key
                onPreloadNextNeeded?.invoke()
            }
        } else {
            val xfadeMs = (effectiveCrossfadeSec * 1000f).toLong()
            if (dur > MIN_TRACK_DURATION_FOR_CROSSFADE_MS &&
                remainingMs <= xfadeMs &&
                crossfadeTriggeredForTrackKey != key
            ) {
                crossfadeTriggeredForTrackKey = key
                onCrossfadeNeeded?.invoke()
            }
        }
    }

    private fun updateSnapshot(
        playingOverride: Boolean? = null,
        stateOverride: Int? = null,
        positionOverride: Long? = null,
    ) {
        val deck = activeDeck()
        val state = stateOverride ?: deck.playbackState
        val resolvedPlaying = playingOverride ?: if (
            state == Player.STATE_BUFFERING &&
            desiredPlaying &&
            deck.playWhenReady
        ) {
            true
        } else {
            deck.isPlaying
        }
        _snapshot.value = DeckPlaybackSnapshot(
            isPlaying = resolvedPlaying,
            isBuffering = state == Player.STATE_BUFFERING,
            positionMs = positionOverride ?: deck.currentPositionMs,
            durationMs = deck.durationMs,
            activeDeck = _activeDeckId.value,
        )
    }

    companion object {
        const val MAX_CROSSFADE_SEC = 12f
        const val SOFT_RAMP_MS = 120L
        const val STREAM_UPGRADE_CROSSFADE_MS = 150L
        const val GAPLESS_PRELOAD_WINDOW_MS = 15_000L
        const val MIN_TRACK_DURATION_FOR_CROSSFADE_MS = 12_000L
        private const val CROSSFADE_STEP_MS = 25L
        private const val PROGRESS_POLL_MS = 100L
        private const val UPGRADE_TIMEOUT_MS = 9_000L
        private const val DUCK_GAIN_MULTIPLIER = 0.25f
    }
}
