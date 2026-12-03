package com.coda.player.core.audio.dsp

import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi

/**
 * Per-deck Media3 AudioProcessor DSP chain:
 * ReplayGain + Deck/PlayPause Envelope -> 5-Band Parametric Biquad EQ -> FFT Spectrum Tap -> Master Gain.
 */
@UnstableApi
class CodaAudioPipeline(
    val replayGainProcessor: ReplayGainAudioProcessor = ReplayGainAudioProcessor(),
    val eqProcessor: Biquad5BandEqProcessor = Biquad5BandEqProcessor(),
    val spectrumTapProcessor: SpectrumTapAudioProcessor = SpectrumTapAudioProcessor(),
    val masterGainProcessor: MasterGainAudioProcessor = MasterGainAudioProcessor(),
) {
    fun asArray(): Array<AudioProcessor> = arrayOf(
        replayGainProcessor,
        eqProcessor,
        spectrumTapProcessor,
        masterGainProcessor,
    )
}
