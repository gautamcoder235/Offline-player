package com.coda.player.core.audio.dsp

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.util.UnstableApi
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

@UnstableApi
class SpectrumTapAudioProcessorTest {

    @Test
    fun `low frequency sine produces strong bassEnergy and 256 spectrum bins`() {
        val tap = SpectrumTapAudioProcessor()
        tap.configure(AudioFormat(44100, 1, C.ENCODING_PCM_FLOAT))
        tap.flush()

        feedSine(tap, freqHz = 120.0, frames = 2048)

        val frame = tap.visualizerFrame.value
        assertThat(frame.spectrum).hasSize(SpectrumTapAudioProcessor.SPECTRUM_BINS)
        assertThat(frame.waveform).hasSize(SpectrumTapAudioProcessor.WAVEFORM_SAMPLES)
        assertThat(frame.bassEnergy).isGreaterThan(0.1f)
        assertThat(frame.bassEnergy).isGreaterThan(frame.trebleEnergy)
        assertThat(tap.bassEnergy.value).isEqualTo(frame.bassEnergy)
    }

    @Test
    fun `high frequency sine produces trebleEnergy greater than bassEnergy`() {
        val tap = SpectrumTapAudioProcessor()
        tap.configure(AudioFormat(44100, 1, C.ENCODING_PCM_FLOAT))
        tap.flush()

        feedSine(tap, freqHz = 10000.0, frames = 4096)

        val frame = tap.visualizerFrame.value
        assertThat(frame.trebleEnergy).isGreaterThan(0.05f)
        assertThat(frame.trebleEnergy).isGreaterThan(frame.bassEnergy)
    }

    @Test
    fun `clear resets visualizer frame and bassEnergy to idle`() {
        val tap = SpectrumTapAudioProcessor()
        tap.configure(AudioFormat(44100, 1, C.ENCODING_PCM_16BIT))
        tap.flush()
        val buf = ByteBuffer.allocateDirect(1024 * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 1024) {
            buf.putShort((16000.0 * sin(2.0 * PI * 100.0 * i / 44100.0)).toInt().toShort())
        }
        buf.flip()
        tap.queueInput(buf)
        assertThat(tap.bassEnergy.value).isGreaterThan(0f)

        tap.clear()
        assertThat(tap.bassEnergy.value).isEqualTo(0f)
        assertThat(tap.visualizerFrame.value.spectrum).isEmpty()
    }

    private fun feedSine(tap: SpectrumTapAudioProcessor, freqHz: Double, frames: Int) {
        val input = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            input.putFloat((0.8 * sin(2.0 * PI * freqHz * i / 44100.0)).toFloat())
        }
        input.flip()
        tap.queueInput(input)
        // Consume output buffer so BaseAudioProcessor state remains clean
        tap.getOutput()
    }
}
