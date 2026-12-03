package com.coda.player.core.audio.dsp

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.util.UnstableApi
import com.coda.player.core.model.EqualizerPreset
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

@UnstableApi
class Biquad5BandEqProcessorTest {

    @Test
    fun `magnitude response matches configured peaking and shelf gains`() {
        val eq = Biquad5BandEqProcessor()

        eq.setGains(listOf(6f, 0f, 0f, 0f, 0f))
        assertThat(eq.computeMagnitudeResponseDb(20.0, 44100)).isWithin(0.5).of(6.0)

        eq.setGains(listOf(0f, -6f, 0f, 0f, 0f))
        assertThat(eq.computeMagnitudeResponseDb(250.0, 44100)).isWithin(0.2).of(-6.0)

        eq.setGains(listOf(0f, 0f, 12f, 0f, 0f))
        assertThat(eq.computeMagnitudeResponseDb(1000.0, 44100)).isWithin(0.2).of(12.0)

        eq.setGains(listOf(0f, 0f, 0f, 3.5f, 0f))
        assertThat(eq.computeMagnitudeResponseDb(4000.0, 44100)).isWithin(0.2).of(3.5)

        eq.setGains(listOf(0f, 0f, 0f, 0f, -9f))
        assertThat(eq.computeMagnitudeResponseDb(18000.0, 44100)).isWithin(0.8).of(-9.0)
    }

    @Test
    fun `snaps gains to 0_5 dB steps and clamps -12 to +12 dB`() {
        val eq = Biquad5BandEqProcessor()
        eq.setGains(listOf(-20f, 1.24f, 1.26f, 25f, -0.3f))

        val gains = eq.currentState().bandGainsDb
        assertThat(gains).containsExactly(-12f, 1.0f, 1.5f, 12f, -0.5f).inOrder()
        assertThat(eq.currentState().preset).isEqualTo(EqualizerPreset.CUSTOM)
    }

    @Test
    fun `supports all 7 presets and boosts 1kHz PCM sine wave accurately`() {
        for (preset in EqualizerPreset.entries) {
            val eq = Biquad5BandEqProcessor()
            eq.setPreset(preset)
            assertThat(eq.currentState().preset).isEqualTo(preset)
            assertThat(eq.currentState().bandGainsDb).hasSize(5)
        }

        val eq = Biquad5BandEqProcessor()
        eq.configure(AudioFormat(44100, 1, C.ENCODING_PCM_FLOAT))
        eq.flush()
        eq.setBandGain(2, 6.0f) // +6 dB at 1 kHz (~2x amplitude)

        val frames = 4096
        val input = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val s = (0.25 * sin(2.0 * PI * 1000.0 * i / 44100.0)).toFloat()
            input.putFloat(s)
        }
        input.flip()

        eq.queueInput(input)
        val out = eq.getOutput()
        // Measure steady-state RMS in the second half of the buffer
        var sumSq = 0.0
        val count = frames / 2
        out.position((frames / 2) * 4)
        repeat(count) {
            val v = out.getFloat().toDouble()
            sumSq += v * v
        }
        val outRms = sqrt(sumSq / count)
        val inRms = 0.25 / sqrt(2.0)
        assertThat(outRms / inRms).isWithin(0.15).of(2.0)
    }
}
