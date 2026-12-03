package com.coda.player.core.audio.dsp

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.util.UnstableApi
import com.google.common.collect.ImmutableList
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

@UnstableApi
class ReplayGainAudioProcessorTest {

    @Test
    fun `dbToClampedLinear clamps extreme values between 0_1 and 2_5`() {
        assertThat(ReplayGainAudioProcessor.dbToClampedLinear(null)).isWithin(1e-5f).of(1.0f)
        assertThat(ReplayGainAudioProcessor.dbToClampedLinear(Double.NaN)).isWithin(1e-5f).of(1.0f)
        assertThat(ReplayGainAudioProcessor.dbToClampedLinear(0.0)).isWithin(1e-5f).of(1.0f)
        assertThat(ReplayGainAudioProcessor.dbToClampedLinear(-60.0)).isWithin(1e-5f).of(0.1f)
        assertThat(ReplayGainAudioProcessor.dbToClampedLinear(40.0)).isWithin(1e-5f).of(2.5f)
        assertThat(ReplayGainAudioProcessor.dbToClampedLinear(-6.0206)).isWithin(0.01f).of(0.5f)
        assertThat(ReplayGainAudioProcessor.dbToClampedLinear(6.0206)).isWithin(0.01f).of(2.0f)
    }

    @Test
    fun `processes 16-bit PCM with ReplayGain and clamps saturation`() {
        val processor = ReplayGainAudioProcessor()
        processor.configure(AudioFormat(44100, 1, C.ENCODING_PCM_16BIT))
        processor.flush()
        processor.setReplayGainDb(6.0206, rampMs = 0L) // ~2.0x linear

        val input = ByteBuffer.allocateDirect(4).order(ByteOrder.LITTLE_ENDIAN)
        input.putShort(10000)
        input.putShort(25000) // 25000 * 2.0 -> clamped to 32767
        input.flip()

        processor.queueInput(input)
        val out = processor.getOutput()

        assertThat(out.remaining()).isEqualTo(4)
        val s1 = out.getShort().toInt()
        val s2 = out.getShort().toInt()
        assertThat(s1).isIn(19950..20050)
        assertThat(s2).isEqualTo(Short.MAX_VALUE.toInt())
    }

    @Test
    fun `soft envelope fade ramps smoothly without abrupt jump`() {
        val processor = ReplayGainAudioProcessor()
        processor.configure(AudioFormat(1000, 1, C.ENCODING_PCM_FLOAT))
        processor.flush()
        processor.setEnvelopeGain(0f, rampMs = 0L)
        processor.setEnvelopeGain(1f, rampMs = 100L) // 100 frames at 1000 Hz

        val frames = 100
        val input = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(frames) { input.putFloat(1.0f) }
        input.flip()

        processor.queueInput(input)
        val out = processor.getOutput()
        val samples = FloatArray(frames) { out.getFloat() }

        assertThat(samples.first()).isLessThan(0.05f)
        assertThat(samples[49]).isWithin(0.05f).of(0.5f)
        assertThat(samples.last()).isWithin(0.02f).of(1.0f)
        for (i in 1 until samples.size) {
            assertThat(abs(samples[i] - samples[i - 1])).isLessThan(0.03f)
        }
    }

    @Test
    fun `CodaAudioPipeline configures AudioProcessingPipeline and propagates format to all 4 DSP processors`() {
        val codaPipeline = CodaAudioPipeline()
        val media3Pipeline = AudioProcessingPipeline(ImmutableList.copyOf(codaPipeline.asArray()))
        val configuredFormat = media3Pipeline.configure(AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
        media3Pipeline.flush()

        assertThat(configuredFormat).isNotEqualTo(AudioFormat.NOT_SET)
        assertThat(media3Pipeline.isOperational).isTrue()
        assertThat(codaPipeline.replayGainProcessor.isActive()).isTrue()
        assertThat(codaPipeline.eqProcessor.isActive()).isTrue()
        assertThat(codaPipeline.spectrumTapProcessor.isActive()).isTrue()
        assertThat(codaPipeline.masterGainProcessor.isActive()).isTrue()
    }
}
