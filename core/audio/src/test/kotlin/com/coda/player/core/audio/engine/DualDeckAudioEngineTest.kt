package com.coda.player.core.audio.engine

import android.media.AudioDeviceInfo
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.coda.player.core.audio.dsp.CodaAudioPipeline
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
@UnstableApi
class DualDeckAudioEngineTest {

    private class FakeDeckPlayer(
        override val pipeline: CodaAudioPipeline,
    ) : DeckPlayer {
        override val player: Player? = null
        override var currentUri: String? = null
        override var isPlaying: Boolean = false
        override var playWhenReady: Boolean = false
        override var playbackState: Int = Player.STATE_IDLE
        override var currentPositionMs: Long = 0L
        override var durationMs: Long = 200_000L

        var playCalls = 0
        var pauseCalls = 0
        var seekTargets = mutableListOf<Long>()
        var lastSpeed = 1.0f
        var deferReadyOnPrepare = false
        private var eventListener: DeckEventListener? = null

        override fun setMediaUri(uri: String, startPositionMs: Long) {
            currentUri = uri
            currentPositionMs = startPositionMs
            if (startPositionMs > 0L) {
                seekTargets.add(startPositionMs)
            }
        }

        override fun prepare() {
            playbackState = if (deferReadyOnPrepare) Player.STATE_BUFFERING else Player.STATE_READY
        }

        fun markReady() {
            playbackState = Player.STATE_READY
            isPlaying = playWhenReady
            eventListener?.onPlaybackStateChanged(Player.STATE_READY)
            eventListener?.onIsPlayingChanged(isPlaying)
        }

        fun simulateBufferingDip() {
            playbackState = Player.STATE_BUFFERING
            isPlaying = false
            eventListener?.onPlaybackStateChanged(Player.STATE_BUFFERING)
            eventListener?.onIsPlayingChanged(false)
        }

        override fun play() {
            playWhenReady = true
            isPlaying = playbackState != Player.STATE_BUFFERING
            playCalls++
            eventListener?.onIsPlayingChanged(isPlaying)
        }

        override fun pause() {
            playWhenReady = false
            isPlaying = false
            pauseCalls++
            eventListener?.onIsPlayingChanged(false)
        }

        override fun stop() {
            isPlaying = false
            playbackState = Player.STATE_IDLE
        }

        override fun seekTo(positionMs: Long) {
            currentPositionMs = positionMs
            seekTargets.add(positionMs)
        }

        override fun setPreferredAudioDevice(deviceInfo: AudioDeviceInfo?) = Unit

        override fun setPlaybackSpeed(speed: Float) {
            lastSpeed = speed
        }

        override fun setListener(listener: DeckEventListener?) {
            this.eventListener = listener
        }

        override fun release() = Unit
    }

    @Test
    fun `15s gapless preload reuses idle deck without re-preparing`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val decks = mutableMapOf<DeckId, FakeDeckPlayer>()
        val engine = DualDeckAudioEngine(
            deckFactory = { id, pipeline ->
                FakeDeckPlayer(pipeline).also { decks[id] = it }
            },
            mainDispatcher = dispatcher,
        )

        var preloadNeeded = false
        engine.onPreloadNextNeeded = { preloadNeeded = true }

        engine.setCrossfadeSeconds(0f)
        engine.loadAndPlay("t1", "file:///t1.mp3", replayGainDb = null)
        assertThat(engine.activeDeckId.value).isEqualTo(DeckId.A)

        // Advance track A into 15s preload window
        decks[DeckId.A]!!.currentPositionMs = 186_000L
        decks[DeckId.A]!!.durationMs = 200_000L
        advanceTimeBy(150L)
        runCurrent()
        assertThat(preloadNeeded).isTrue()

        engine.preloadNext("file:///t2.mp3", replayGainDb = -3.0)
        assertThat(decks[DeckId.B]!!.currentUri).isEqualTo("file:///t2.mp3")
        assertThat(decks[DeckId.B]!!.playbackState).isEqualTo(Player.STATE_READY)

        // Switching to preloaded track swaps to Deck B immediately
        engine.loadAndPlay("t2", "file:///t2.mp3", replayGainDb = -3.0)
        assertThat(engine.activeDeckId.value).isEqualTo(DeckId.B)
        assertThat(decks[DeckId.A]!!.isPlaying).isFalse()
        assertThat(decks[DeckId.B]!!.isPlaying).isTrue()

        engine.release()
    }

    @Test
    fun `upgradeActiveStream seeks to live position and performs 150ms crossfade`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val decks = mutableMapOf<DeckId, FakeDeckPlayer>()
        val engine = DualDeckAudioEngine(
            deckFactory = { id, pipeline ->
                FakeDeckPlayer(pipeline).also { decks[id] = it }
            },
            mainDispatcher = dispatcher,
        )

        engine.loadAndPlay("online1", "https://preview.example/30s.m4a", replayGainDb = 0.0)
        decks[DeckId.A]!!.currentPositionMs = 12_500L

        val upgraded = engine.upgradeActiveStream("https://full.example/stream.m4a")
        assertThat(upgraded).isTrue()
        assertThat(engine.activeDeckId.value).isEqualTo(DeckId.B)
        assertThat(decks[DeckId.B]!!.currentUri).isEqualTo("https://full.example/stream.m4a")
        assertThat(decks[DeckId.B]!!.seekTargets).contains(12_500L)
        assertThat(decks[DeckId.B]!!.isPlaying).isTrue()
        assertThat(decks[DeckId.A]!!.isPlaying).isFalse()

        engine.release()
    }

    @Test
    fun `overlapping crossfade swaps decks and pauses old deck after fade completes`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val decks = mutableMapOf<DeckId, FakeDeckPlayer>()
        val engine = DualDeckAudioEngine(
            deckFactory = { id, pipeline ->
                FakeDeckPlayer(pipeline).also { decks[id] = it }
            },
            mainDispatcher = dispatcher,
        )

        engine.setCrossfadeSeconds(2.0f)
        engine.loadAndPlay("t1", "file:///t1.mp3", replayGainDb = null)
        assertThat(decks[DeckId.A]!!.isPlaying).isTrue()

        engine.transitionTo("t2", "file:///t2.mp3", replayGainDb = null, crossfadeSec = 2.0f)
        assertThat(engine.activeDeckId.value).isEqualTo(DeckId.B)
        assertThat(decks[DeckId.B]!!.isPlaying).isTrue()
        assertThat(decks[DeckId.A]!!.isPlaying).isTrue()

        advanceTimeBy(2_100L)
        runCurrent()
        assertThat(decks[DeckId.A]!!.isPlaying).isFalse()
        assertThat(decks[DeckId.B]!!.isPlaying).isTrue()

        engine.release()
    }

    @Test
    fun `transitionTo waits until nextDeck reaches STATE_READY before ramping crossfade gains`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val decks = mutableMapOf<DeckId, FakeDeckPlayer>()
        val engine = DualDeckAudioEngine(
            deckFactory = { id, pipeline ->
                FakeDeckPlayer(pipeline).also { decks[id] = it }
            },
            mainDispatcher = dispatcher,
        )

        engine.setCrossfadeSeconds(1.0f)
        engine.loadAndPlay("t1", "file:///t1.mp3", replayGainDb = null)

        decks[DeckId.B]!!.deferReadyOnPrepare = true
        engine.transitionTo("t2", "https://stream.example/t2.m4a", replayGainDb = null, crossfadeSec = 1.0f)

        // While Deck B is buffering, Deck A must stay at full deck gain (1.0f)
        advanceTimeBy(400L)
        runCurrent()
        assertThat(decks[DeckId.A]!!.pipeline.replayGainProcessor.currentDeckGain()).isWithin(0.01f).of(1.0f)
        assertThat(decks[DeckId.B]!!.pipeline.replayGainProcessor.currentDeckGain()).isWithin(0.01f).of(0.0f)
        assertThat(decks[DeckId.A]!!.isPlaying).isTrue()

        // Once Deck B reaches STATE_READY, crossfade ramp runs and pauses Deck A
        decks[DeckId.B]!!.markReady()
        advanceTimeBy(1_200L)
        runCurrent()
        assertThat(decks[DeckId.A]!!.isPlaying).isFalse()
        assertThat(decks[DeckId.B]!!.isPlaying).isTrue()

        engine.release()
    }

    @Test
    fun `playback speed and ducking update both decks`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val decks = mutableMapOf<DeckId, FakeDeckPlayer>()
        val engine = DualDeckAudioEngine(
            deckFactory = { id, pipeline ->
                FakeDeckPlayer(pipeline).also { decks[id] = it }
            },
            mainDispatcher = dispatcher,
        )

        engine.setPlaybackSpeed(1.5f)
        engine.setDucking(true)

        assertThat(decks[DeckId.A]!!.lastSpeed).isEqualTo(1.5f)
        assertThat(decks[DeckId.B]!!.lastSpeed).isEqualTo(1.5f)

        engine.release()
    }

    @Test
    fun `shouldBypassCrossfadeForNextTrack triggers gapless preload instead of crossfade`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val decks = mutableMapOf<DeckId, FakeDeckPlayer>()
        val engine = DualDeckAudioEngine(
            deckFactory = { id, pipeline ->
                FakeDeckPlayer(pipeline).also { decks[id] = it }
            },
            mainDispatcher = dispatcher,
        )

        var preloadCount = 0
        var crossfadeCount = 0
        engine.onPreloadNextNeeded = { preloadCount++ }
        engine.onCrossfadeNeeded = { crossfadeCount++ }
        engine.shouldBypassCrossfadeForNextTrack = { true }

        engine.setCrossfadeSeconds(6.0f)
        engine.loadAndPlay("t1", "file:///t1.mp3", replayGainDb = null)
        decks[DeckId.A]!!.currentPositionMs = 195_000L
        decks[DeckId.A]!!.durationMs = 200_000L
        advanceTimeBy(150L)
        runCurrent()

        assertThat(preloadCount).isEqualTo(1)
        assertThat(crossfadeCount).isEqualTo(0)

        engine.release()
    }

    @Test
    fun `upgradeActiveStream resets preload window so upgraded full track still preloads next track`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val decks = mutableMapOf<DeckId, FakeDeckPlayer>()
        val engine = DualDeckAudioEngine(
            deckFactory = { id, pipeline ->
                FakeDeckPlayer(pipeline).also { decks[id] = it }
            },
            mainDispatcher = dispatcher,
        )

        var preloadCount = 0
        engine.onPreloadNextNeeded = { preloadCount++ }
        engine.setCrossfadeSeconds(0f)

        // Start 30s preview and enter its 15s preload window
        engine.loadAndPlay("online1", "https://preview.example/30s.m4a", replayGainDb = 0.0)
        decks[DeckId.A]!!.durationMs = 30_000L
        decks[DeckId.A]!!.currentPositionMs = 16_000L
        advanceTimeBy(150L)
        runCurrent()
        assertThat(preloadCount).isEqualTo(1)

        // Upgrade to full 210s stream on Deck B
        decks[DeckId.B]!!.durationMs = 210_000L
        val upgraded = engine.upgradeActiveStream("https://full.example/stream.m4a")
        assertThat(upgraded).isTrue()
        assertThat(engine.activeDeckId.value).isEqualTo(DeckId.B)

        // Reaching final 15s of the full stream must trigger preload again
        decks[DeckId.B]!!.currentPositionMs = 198_000L
        advanceTimeBy(150L)
        runCurrent()
        assertThat(preloadCount).isEqualTo(2)

        engine.release()
    }

    @Test
    fun `upgradeActiveStream while buffering preserves play state and buffering dip keeps snapshot playing`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val decks = mutableMapOf<DeckId, FakeDeckPlayer>()
        val engine = DualDeckAudioEngine(
            deckFactory = { id, pipeline ->
                FakeDeckPlayer(pipeline).also { decks[id] = it }
            },
            mainDispatcher = dispatcher,
        )

        decks[DeckId.A]!!.deferReadyOnPrepare = true
        engine.loadAndPlay("online1", "https://preview.example/30s.m4a", replayGainDb = 0.0, startPositionMs = 5_000L)
        // Simulate ExoPlayer reporting isPlaying=false while buffering with playWhenReady=true
        decks[DeckId.A]!!.simulateBufferingDip()
        assertThat(engine.snapshot.value.isBuffering).isTrue()
        assertThat(engine.snapshot.value.isPlaying).isTrue()

        // Upgrading stream before Deck A reaches STATE_READY must still start Deck B playing
        val upgraded = engine.upgradeActiveStream("https://full.example/stream.m4a")
        assertThat(upgraded).isTrue()
        assertThat(engine.activeDeckId.value).isEqualTo(DeckId.B)
        assertThat(decks[DeckId.B]!!.playWhenReady).isTrue()
        assertThat(decks[DeckId.B]!!.isPlaying).isTrue()
        assertThat(engine.snapshot.value.isPlaying).isTrue()

        // playWithFadeIn right after pauseWithFadeOut must cancel pending pause fade cleanly
        val pauseJob = launch { engine.pauseWithFadeOut(120L) }
        advanceTimeBy(40L)
        engine.playWithFadeIn(120L)
        advanceTimeBy(200L)
        runCurrent()
        pauseJob.join()
        assertThat(decks[DeckId.B]!!.isPlaying).isTrue()
        assertThat(engine.snapshot.value.isPlaying).isTrue()

        engine.release()
    }
}
