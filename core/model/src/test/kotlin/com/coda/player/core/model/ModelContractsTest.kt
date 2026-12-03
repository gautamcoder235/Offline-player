package com.coda.player.core.model

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Test

class ModelContractsTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun equalizerPresets_containAllSevenStudioPresetsPlusCustom() {
        val names = EqualizerPreset.entries.map { it.displayName }
        assertThat(names).containsExactly(
            "Flat",
            "Bass Boost",
            "Vocal",
            "Pop",
            "Rock",
            "Electronic",
            "Acoustic",
            "Custom",
        ).inOrder()

        assertThat(EqualizerPreset.BASS_BOOST.defaultGainsDb).containsExactly(7f, 5f, -1f, 1f, 2f).inOrder()
        assertThat(EqualizerPreset.BAND_FREQUENCIES_HZ).containsExactly(60f, 250f, 1000f, 4000f, 14000f).inOrder()
    }

    @Test
    fun equalizerState_clamped_enforcesHalfDbStepAndBounds() {
        val state = EqualizerState(
            preset = EqualizerPreset.CUSTOM,
            bandGainsDb = listOf(-15.2f, 14.8f, 1.3f, -2.74f, 0.26f),
        ).clamped()

        assertThat(state.bandGainsDb).containsExactly(-12.0f, 12.0f, 1.5f, -2.5f, 0.5f).inOrder()
    }

    @Test
    fun smartPlaybackSettings_normalized_upgradesLegacyLowDuration() {
        val normalized = SmartPlaybackSettings(minAudioDurationMs = 300L, activityThreshold = 0f).normalized()
        assertThat(normalized.minAudioDurationMs).isEqualTo(1200L)
        assertThat(normalized.activityThreshold).isAtLeast(0.001f)
    }

    @Test
    fun repeatMode_cyclesOffAllOne() {
        assertThat(RepeatMode.OFF.next()).isEqualTo(RepeatMode.ALL)
        assertThat(RepeatMode.ALL.next()).isEqualTo(RepeatMode.ONE)
        assertThat(RepeatMode.ONE.next()).isEqualTo(RepeatMode.OFF)
    }

    @Test
    fun trackAndPlaylist_roundTripKotlinxSerialization() {
        val track = Track(
            id = "trk_1",
            filePath = "/music/song.flac",
            title = "Midnight City",
            artist = "M83",
            album = "Hurry Up, We're Dreaming",
            durationSec = 243.5,
            durationStr = "4:03",
            sizeBytes = 42_000_000L,
            replayGainDb = -4.2,
        )
        val encoded = json.encodeToString(track)
        val decoded = json.decodeFromString<Track>(encoded)
        assertThat(decoded).isEqualTo(track)
    }
}
