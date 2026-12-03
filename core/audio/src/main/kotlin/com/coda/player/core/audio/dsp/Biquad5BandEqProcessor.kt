package com.coda.player.core.audio.dsp

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.coda.player.core.model.EqualizerPreset
import com.coda.player.core.model.EqualizerState
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 5-band parametric Biquad Equalizer AudioProcessor matching Web Audio BiquadFilterNode:
 * 60 Hz lowshelf, 250 Hz peaking (Q=1.0), 1 kHz peaking (Q=1.0),
 * 4 kHz peaking (Q=1.0), 14 kHz highshelf, -12..+12 dB in 0.5 dB steps.
 */
@UnstableApi
class Biquad5BandEqProcessor : BaseAudioProcessor() {

    enum class FilterType {
        LOW_SHELF,
        PEAKING,
        HIGH_SHELF,
    }

    data class BiquadCoefficients(
        val b0: Double,
        val b1: Double,
        val b2: Double,
        val a1: Double,
        val a2: Double,
        val isBypass: Boolean,
    ) {
        companion object {
            val IDENTITY = BiquadCoefficients(
                b0 = 1.0,
                b1 = 0.0,
                b2 = 0.0,
                a1 = 0.0,
                a2 = 0.0,
                isBypass = true,
            )
        }
    }

    private data class EqSnapshot(
        val enabled: Boolean,
        val gainsDb: List<Float>,
        val coeffs: List<BiquadCoefficients>,
        val sampleRate: Int,
    )

    @Volatile
    private var state: EqualizerState = EqualizerState()

    @Volatile
    private var snapshot: EqSnapshot = buildSnapshot(state, DEFAULT_SAMPLE_RATE)

    private var z1: Array<DoubleArray> = Array(BAND_COUNT) { DoubleArray(2) }
    private var z2: Array<DoubleArray> = Array(BAND_COUNT) { DoubleArray(2) }
    private var configuredChannels = 2

    fun applyState(newState: EqualizerState) {
        val clamped = newState.clamped()
        state = clamped
        val sr = if (inputAudioFormat != AudioFormat.NOT_SET) inputAudioFormat.sampleRate else DEFAULT_SAMPLE_RATE
        snapshot = buildSnapshot(clamped, sr)
    }

    fun setPreset(preset: EqualizerPreset) {
        val gains = if (preset == EqualizerPreset.CUSTOM) state.bandGainsDb else preset.defaultGainsDb
        applyState(state.copy(preset = preset, bandGainsDb = gains))
    }

    fun setGains(gainsDb: List<Float>) {
        applyState(state.copy(preset = EqualizerPreset.CUSTOM, bandGainsDb = gainsDb))
    }

    fun setBandGain(bandIndex: Int, gainDb: Float) {
        if (bandIndex !in 0 until BAND_COUNT) return
        val updated = state.bandGainsDb.toMutableList()
        while (updated.size < BAND_COUNT) updated.add(0f)
        updated[bandIndex] = gainDb
        applyState(state.copy(preset = EqualizerPreset.CUSTOM, bandGainsDb = updated))
    }

    fun setEnabled(enabled: Boolean) {
        applyState(state.copy(enabled = enabled))
    }

    fun currentState(): EqualizerState = state

    /**
     * Computes exact combined magnitude response in dB at [frequencyHz] for the current EQ state.
     */
    fun computeMagnitudeResponseDb(frequencyHz: Double, sampleRate: Int = snapshot.sampleRate): Double {
        val activeSnap = if (sampleRate == snapshot.sampleRate) snapshot else buildSnapshot(state, sampleRate)
        if (!activeSnap.enabled) return 0.0

        val w = 2.0 * PI * frequencyHz / sampleRate.toDouble()
        val cosW = cos(w)
        val sinW = sin(w)
        val cos2W = cos(2.0 * w)
        val sin2W = sin(2.0 * w)

        var totalMagnitudeSq = 1.0
        for (c in activeSnap.coeffs) {
            if (c.isBypass) continue
            val numRe = c.b0 + c.b1 * cosW + c.b2 * cos2W
            val numIm = -(c.b1 * sinW + c.b2 * sin2W)
            val denRe = 1.0 + c.a1 * cosW + c.a2 * cos2W
            val denIm = -(c.a1 * sinW + c.a2 * sin2W)
            val numSq = numRe * numRe + numIm * numIm
            val denSq = (denRe * denRe + denIm * denIm).coerceAtLeast(1e-24)
            totalMagnitudeSq *= (numSq / denSq)
        }
        return 10.0 * log10(totalMagnitudeSq.coerceAtLeast(1e-24))
    }

    @Throws(UnhandledAudioFormatException::class)
    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        configuredChannels = inputAudioFormat.channelCount.coerceAtLeast(1)
        clearFilterStates(configuredChannels)
        snapshot = buildSnapshot(state, inputAudioFormat.sampleRate)
        return inputAudioFormat
    }

    override fun onFlush() {
        clearFilterStates(configuredChannels)
    }

    override fun onReset() {
        clearFilterStates(configuredChannels)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val snap = snapshot
        val outBuffer = replaceOutputBuffer(remaining)
        outBuffer.order(inputBuffer.order())

        val allBypass = !snap.enabled || snap.coeffs.all { it.isBypass }
        if (allBypass) {
            outBuffer.put(inputBuffer)
            outBuffer.flip()
            return
        }

        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        if (z1[0].size != channels) {
            clearFilterStates(channels)
        }

        val coeffs = snap.coeffs
        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> {
                val frames = remaining / (2 * channels)
                for (frame in 0 until frames) {
                    for (ch in 0 until channels) {
                        var sample = inputBuffer.getShort().toDouble() / 32768.0
                        sample = processSample(sample, ch, coeffs)
                        val scaled = (sample * 32768.0).roundToInt()
                            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        outBuffer.putShort(scaled.toShort())
                    }
                }
            }
            C.ENCODING_PCM_FLOAT -> {
                val frames = remaining / (4 * channels)
                for (frame in 0 until frames) {
                    for (ch in 0 until channels) {
                        var sample = inputBuffer.getFloat().toDouble()
                        sample = processSample(sample, ch, coeffs)
                        outBuffer.putFloat(sample.toFloat().coerceIn(-1.0f, 1.0f))
                    }
                }
            }
        }

        outBuffer.flip()
    }

    private fun processSample(
        input: Double,
        channel: Int,
        coeffs: List<BiquadCoefficients>,
    ): Double {
        var x = input
        for (band in 0 until BAND_COUNT) {
            val c = coeffs[band]
            if (c.isBypass) continue
            val y = c.b0 * x + z1[band][channel]
            z1[band][channel] = c.b1 * x - c.a1 * y + z2[band][channel]
            z2[band][channel] = c.b2 * x - c.a2 * y
            x = y
        }
        return x
    }

    private fun clearFilterStates(channels: Int) {
        val chCount = channels.coerceAtLeast(1)
        z1 = Array(BAND_COUNT) { DoubleArray(chCount) }
        z2 = Array(BAND_COUNT) { DoubleArray(chCount) }
    }

    companion object {
        const val BAND_COUNT = 5
        const val DEFAULT_SAMPLE_RATE = 44100
        const val PEAKING_Q = 1.0

        val BAND_TYPES: List<FilterType> = listOf(
            FilterType.LOW_SHELF,
            FilterType.PEAKING,
            FilterType.PEAKING,
            FilterType.PEAKING,
            FilterType.HIGH_SHELF,
        )

        private fun buildSnapshot(state: EqualizerState, sampleRate: Int): EqSnapshot {
            val clamped = state.clamped()
            val coeffs = List(BAND_COUNT) { idx ->
                val gainDb = snapGainDb(clamped.bandGainsDb.getOrElse(idx) { 0f })
                calculateCoefficients(
                    type = BAND_TYPES[idx],
                    centerFreqHz = EqualizerPreset.BAND_FREQUENCIES_HZ[idx].toDouble(),
                    gainDb = gainDb.toDouble(),
                    sampleRate = sampleRate,
                    q = PEAKING_Q,
                )
            }
            return EqSnapshot(
                enabled = clamped.enabled,
                gainsDb = clamped.bandGainsDb,
                coeffs = coeffs,
                sampleRate = sampleRate,
            )
        }

        fun snapGainDb(gainDb: Float): Float {
            val snapped = round(gainDb * 2f) / 2f
            return snapped.coerceIn(EqualizerPreset.MIN_GAIN_DB, EqualizerPreset.MAX_GAIN_DB)
        }

        /**
         * Robert Bristow-Johnson Audio EQ Cookbook / W3C Web Audio BiquadFilterNode coefficients.
         */
        fun calculateCoefficients(
            type: FilterType,
            centerFreqHz: Double,
            gainDb: Double,
            sampleRate: Int,
            q: Double = PEAKING_Q,
        ): BiquadCoefficients {
            if (abs(gainDb) < 1e-4 || sampleRate <= 0) {
                return BiquadCoefficients.IDENTITY
            }
            val safeFreq = centerFreqHz.coerceIn(10.0, sampleRate * 0.45)
            val w0 = 2.0 * PI * safeFreq / sampleRate.toDouble()
            val cosW0 = cos(w0)
            val sinW0 = sin(w0)
            val a = 10.0.pow(gainDb / 40.0)

            val b0: Double
            val b1: Double
            val b2: Double
            val a0: Double
            val a1: Double
            val a2: Double

            when (type) {
                FilterType.PEAKING -> {
                    val alpha = sinW0 / (2.0 * q)
                    b0 = 1.0 + alpha * a
                    b1 = -2.0 * cosW0
                    b2 = 1.0 - alpha * a
                    a0 = 1.0 + alpha / a
                    a1 = -2.0 * cosW0
                    a2 = 1.0 - alpha / a
                }
                FilterType.LOW_SHELF -> {
                    // W3C Web Audio shelf slope S = 1.0 => 2 * sqrt(A) * alpha = sinW0 * sqrt(2 * A)
                    val twoSqrtAAlpha = sinW0 * sqrt(2.0 * a)
                    b0 = a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha)
                    b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)
                    b2 = a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha)
                    a0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha
                    a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW0)
                    a2 = (a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha
                }
                FilterType.HIGH_SHELF -> {
                    val twoSqrtAAlpha = sinW0 * sqrt(2.0 * a)
                    b0 = a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)
                    b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)
                    b2 = a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)
                    a0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
                    a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW0)
                    a2 = (a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha
                }
            }

            return BiquadCoefficients(
                b0 = b0 / a0,
                b1 = b1 / a0,
                b2 = b2 / a0,
                a1 = a1 / a0,
                a2 = a2 / a0,
                isBypass = false,
            )
        }
    }
}
