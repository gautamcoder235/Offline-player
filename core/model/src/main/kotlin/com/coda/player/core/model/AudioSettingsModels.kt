package com.coda.player.core.model

import kotlinx.serialization.Serializable

/**
 * General application settings mirrored to DataStore.
 */
@Serializable
data class AppSettings(
    val musicDirectories: List<String> = emptyList(),
    val downloadDirectory: String = "",
    val volume: Float = 0.8f,
    val equalizerPreset: EqualizerPreset = EqualizerPreset.FLAT,
    val crossfadeDurationSec: Float = 0f,
    val albumAwareCrossfade: Boolean = true,
    val listenTogetherBrokerUrl: String = "",
    val listenTogetherDisplayName: String = "",
)

/**
 * Configuration for Smart Pause / Auto-Resume external audio monitoring.
 */
@Serializable
data class SmartPlaybackSettings(
    val enabled: Boolean = true,
    val autoPause: Boolean = true,
    val autoResume: Boolean = true,
    val resumeDelayMs: Long = 2000L,
    val minAudioDurationMs: Long = 1200L,
    val activityThreshold: Float = 0.005f,
    val excludedApplications: List<String> = listOf("discord"),
) {
    /**
     * Enforces minimum duration safety clamp (>= 800ms) matching desktop parity.
     */
    fun normalized(): SmartPlaybackSettings = copy(
        minAudioDurationMs = if (minAudioDurationMs < 800L) 1200L else minAudioDurationMs,
        resumeDelayMs = resumeDelayMs.coerceAtLeast(0L),
        activityThreshold = activityThreshold.coerceIn(0.001f, 1.0f),
    )
}

/**
 * Active external audio session observed on the device.
 */
@Serializable
data class AudioSessionInfo(
    val sessionId: String,
    val pid: Int = 0,
    val processName: String = "",
    val displayName: String = "",
    val state: String = "Active",
    val peakLevel: Float = 0f,
    val isProducingAudio: Boolean = false,
    val isExcluded: Boolean = false,
    val isSelf: Boolean = false,
)

/**
 * Live state machine snapshot for Smart Playback monitoring.
 */
@Serializable
data class SmartPlaybackStatus(
    val enabled: Boolean = true,
    val isMonitoring: Boolean = false,
    val isExternalAudioActive: Boolean = false,
    val currentState: String = "Idle",
    val isPausedByExternalAudio: Boolean = false,
    val interruptingApp: String? = null,
    val resumeCountdownMs: Long? = null,
    val userOverrideActive: Boolean = false,
    val activeSessions: List<AudioSessionInfo> = emptyList(),
)

/**
 * 5-band parametric equalizer presets matching MusicVault (60Hz, 250Hz, 1kHz, 4kHz, 14kHz).
 */
@Serializable
enum class EqualizerPreset(
    val displayName: String,
    val defaultGainsDb: List<Float>,
) {
    FLAT("Flat", listOf(0f, 0f, 0f, 0f, 0f)),
    BASS_BOOST("Bass Boost", listOf(7f, 5f, -1f, 1f, 2f)),
    VOCAL("Vocal", listOf(-3f, 1f, 6f, 4f, 1f)),
    POP("Pop", listOf(-1f, 2f, 5f, 3f, -1f)),
    ROCK("Rock", listOf(5f, 3f, -2f, 4f, 6f)),
    ELECTRONIC("Electronic", listOf(6f, 4f, 0f, 3f, 5f)),
    ACOUSTIC("Acoustic", listOf(3f, 2f, 2f, 4f, 3f)),
    CUSTOM("Custom", listOf(0f, 0f, 0f, 0f, 0f)),
    ;

    companion object {
        val BAND_FREQUENCIES_HZ: List<Float> = listOf(60f, 250f, 1000f, 4000f, 14000f)
        val BAND_LABELS: List<String> = listOf("60Hz", "250Hz", "1kHz", "4kHz", "14kHz")
        const val MIN_GAIN_DB: Float = -12f
        const val MAX_GAIN_DB: Float = 12f
        const val STEP_DB: Float = 0.5f

        fun fromDisplayName(name: String?): EqualizerPreset {
            return entries.firstOrNull {
                it.displayName.equals(name, ignoreCase = true) ||
                    it.name.equals(name, ignoreCase = true)
            } ?: FLAT
        }
    }
}

/**
 * Persisted 5-band parametric equalizer state.
 */
@Serializable
data class EqualizerState(
    val preset: EqualizerPreset = EqualizerPreset.FLAT,
    val bandGainsDb: List<Float> = EqualizerPreset.FLAT.defaultGainsDb,
    val enabled: Boolean = true,
) {
    fun clamped(): EqualizerState = copy(
        bandGainsDb = bandGainsDb
            .take(5)
            .let { list ->
                if (list.size < 5) list + List(5 - list.size) { 0f } else list
            }
            .map { gain ->
                val snapped = kotlin.math.round(gain * 2f) / 2f
                snapped.coerceIn(EqualizerPreset.MIN_GAIN_DB, EqualizerPreset.MAX_GAIN_DB)
            },
    )
}
