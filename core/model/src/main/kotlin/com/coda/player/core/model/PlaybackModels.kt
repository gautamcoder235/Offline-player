package com.coda.player.core.model

import kotlinx.serialization.Serializable

/**
 * Queue repeat cycling modes: off -> all -> one.
 */
@Serializable
enum class RepeatMode {
    OFF,
    ALL,
    ONE,
    ;

    fun next(): RepeatMode = when (this) {
        OFF -> ALL
        ALL -> ONE
        ONE -> OFF
    }
}

/**
 * Available 60fps visualizer render modes.
 */
@Serializable
enum class VisualizerMode(val id: String, val label: String) {
    PARTICLE_ORB("radial", "Particle Orb"),
    SPECTRUM("spectrum", "Spectrum"),
    LIQUID_WAVES("waves", "Liquid Waves"),
}

/**
 * Snapshot of active playback transport state consumed by UI and widgets.
 */
@Serializable
data class PlaybackUiState(
    val currentTrack: Track? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val volume: Float = 0.8f,
    val isMuted: Boolean = false,
    val isShuffle: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val crossfadeSeconds: Float = 0f,
    val playbackSpeed: Float = 1.0f,
    val playbackPitch: Float = 1.0f,
    val skipSilenceEnabled: Boolean = false,
    val sleepTimerRemainingSec: Int? = null,
    val sleepTimerEndOfTrack: Boolean = false,
    val activeAudioOutputId: String? = null,
    val playingPlaylistId: String? = null,
    val isUpgradingStream: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * Snapshot of the active playback queue and history stack.
 */
@Serializable
data class QueueUiState(
    val currentTrack: Track? = null,
    val userQueue: List<Track> = emptyList(),
    val contextQueue: List<Track> = emptyList(),
    val currentContextIndex: Int = -1,
    val isShuffle: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val historyCount: Int = 0,
)

/**
 * Real-time audio FFT and waveform tap frame emitted by the DSP processor.
 */
@Serializable
data class VisualizerFrame(
    val spectrum: List<Float> = emptyList(),
    val waveform: List<Float> = emptyList(),
    val bassEnergy: Float = 0f,
    val midEnergy: Float = 0f,
    val trebleEnergy: Float = 0f,
    val timestampMs: Long = 0L,
)

/**
 * Available Android audio output route (speaker, wired, Bluetooth, USB).
 */
@Serializable
data class AudioOutputDevice(
    val id: String,
    val name: String,
    val type: String,
    val isActive: Boolean = false,
)

/**
 * Persisted playback preferences stored in Jetpack DataStore.
 */
@Serializable
data class PlaybackPreferences(
    val volume: Float = 0.8f,
    val isMuted: Boolean = false,
    val isShuffle: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val crossfadeSeconds: Float = 0f,
    val playbackSpeed: Float = 1.0f,
    val playbackPitch: Float = 1.0f,
    val skipSilenceEnabled: Boolean = false,
    val lastTrackId: String? = null,
    val lastPositionMs: Long = 0L,
    val selectedOutputDeviceId: String? = null,
)
