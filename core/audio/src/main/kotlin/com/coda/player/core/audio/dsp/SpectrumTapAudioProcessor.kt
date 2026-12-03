package com.coda.player.core.audio.dsp

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.coda.player.core.model.VisualizerFrame
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Lock-free AudioProcessor tap computing a 512-point radix-2 FFT (256 spectrum bins)
 * with 0.78 exponential smoothing, bass/mid/treble energy, and time-domain waveform samples
 * without requiring RECORD_AUDIO permission.
 */
@UnstableApi
class SpectrumTapAudioProcessor : BaseAudioProcessor() {

    private val _visualizerFrame = MutableStateFlow(VisualizerFrame())
    val visualizerFrame: StateFlow<VisualizerFrame> = _visualizerFrame.asStateFlow()

    private val _bassEnergy = MutableStateFlow(0f)
    val bassEnergy: StateFlow<Float> = _bassEnergy.asStateFlow()

    // Lock-free single-producer ring buffer (power-of-two capacity)
    private val ringBuffer = FloatArray(RING_CAPACITY)
    private val writeCursor = AtomicInteger(0)
    private var samplesSinceLastFft = 0

    // Pre-allocated FFT scratch buffers (used solely on audio thread)
    private val hannWindow = FloatArray(FFT_SIZE) { i ->
        (0.5 * (1.0 - cos(2.0 * PI * i / (FFT_SIZE - 1)))).toFloat()
    }
    private val fftReal = FloatArray(FFT_SIZE)
    private val fftImag = FloatArray(FFT_SIZE)
    private val smoothedBins = FloatArray(SPECTRUM_BINS)
    private val waveformSnapshot = FloatArray(WAVEFORM_SAMPLES)

    @Throws(UnhandledAudioFormatException::class)
    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun onFlush() {
        resetTapState()
    }

    override fun onReset() {
        resetTapState()
    }

    fun clear() {
        resetTapState()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val startPos = inputBuffer.position()
        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)

        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> {
                val frames = remaining / (2 * channels)
                for (frame in 0 until frames) {
                    var mono = 0f
                    for (ch in 0 until channels) {
                        mono += inputBuffer.getShort().toFloat() / 32768f
                    }
                    pushMonoSample((mono / channels).coerceIn(-1f, 1f))
                }
            }
            C.ENCODING_PCM_FLOAT -> {
                val frames = remaining / (4 * channels)
                for (frame in 0 until frames) {
                    var mono = 0f
                    for (ch in 0 until channels) {
                        mono += inputBuffer.getFloat()
                    }
                    pushMonoSample((mono / channels).coerceIn(-1f, 1f))
                }
            }
        }

        // Pass audio through completely unmodified
        inputBuffer.position(startPos)
        val outBuffer = replaceOutputBuffer(remaining)
        outBuffer.order(inputBuffer.order())
        outBuffer.put(inputBuffer)
        outBuffer.flip()
    }

    private fun pushMonoSample(sample: Float) {
        val idx = writeCursor.getAndIncrement() and RING_MASK
        ringBuffer[idx] = sample
        samplesSinceLastFft++
        if (samplesSinceLastFft >= FFT_SIZE) {
            samplesSinceLastFft = 0
            computeAndPublishFrame()
        }
    }

    private fun computeAndPublishFrame() {
        val endIdx = writeCursor.get()
        val startIdx = endIdx - FFT_SIZE
        for (i in 0 until FFT_SIZE) {
            val s = ringBuffer[(startIdx + i) and RING_MASK]
            fftReal[i] = s * hannWindow[i]
            fftImag[i] = 0f
        }

        val step = FFT_SIZE / WAVEFORM_SAMPLES
        for (i in 0 until WAVEFORM_SAMPLES) {
            waveformSnapshot[i] = ringBuffer[(startIdx + i * step) and RING_MASK]
        }

        radix2Fft(fftReal, fftImag)

        // Convert to Web Audio AnalyserNode-equivalent normalized magnitude [0..1]
        // Reference range: [-100 dB, -30 dB] -> [0.0, 1.0] with smoothing = 0.78
        val invN = 1.0f / FFT_SIZE
        val spectrumOut = ArrayList<Float>(SPECTRUM_BINS)
        for (i in 0 until SPECTRUM_BINS) {
            val re = fftReal[i]
            val im = fftImag[i]
            val mag = sqrt(re * re + im * im) * invN * 2f
            val db = 20f * log10(mag.coerceAtLeast(1e-7f))
            val normalized = ((db - MIN_DECIBELS) / (MAX_DECIBELS - MIN_DECIBELS)).coerceIn(0f, 1f)
            val smoothed = SMOOTHING_TIME_CONSTANT * smoothedBins[i] +
                (1f - SMOOTHING_TIME_CONSTANT) * normalized
            smoothedBins[i] = smoothed
            spectrumOut.add(smoothed)
        }

        val bass = (bandAverage(smoothedBins, 0, 14) * 1.5f).coerceIn(0f, 1f)
        val mid = (bandAverage(smoothedBins, 14, 70) * 1.4f).coerceIn(0f, 1f)
        val treble = (bandAverage(smoothedBins, 70, 190) * 1.6f).coerceIn(0f, 1f)

        val frame = VisualizerFrame(
            spectrum = spectrumOut,
            waveform = waveformSnapshot.toList(),
            bassEnergy = bass,
            midEnergy = mid,
            trebleEnergy = treble,
            timestampMs = System.currentTimeMillis(),
        )
        _visualizerFrame.value = frame
        _bassEnergy.value = bass
    }

    private fun resetTapState() {
        ringBuffer.fill(0f)
        smoothedBins.fill(0f)
        waveformSnapshot.fill(0f)
        writeCursor.set(0)
        samplesSinceLastFft = 0
        _visualizerFrame.value = VisualizerFrame()
        _bassEnergy.value = 0f
    }

    companion object {
        const val FFT_SIZE = 512
        const val SPECTRUM_BINS = FFT_SIZE / 2
        const val WAVEFORM_SAMPLES = 256
        const val SMOOTHING_TIME_CONSTANT = 0.78f
        private const val MIN_DECIBELS = -100f
        private const val MAX_DECIBELS = -30f
        private const val RING_CAPACITY = 2048
        private const val RING_MASK = RING_CAPACITY - 1

        private fun bandAverage(bins: FloatArray, startInclusive: Int, endExclusive: Int): Float {
            if (endExclusive <= startInclusive) return 0f
            var sum = 0f
            for (i in startInclusive until endExclusive) {
                sum += bins[i]
            }
            return sum / (endExclusive - startInclusive).toFloat()
        }

        /**
         * In-place iterative Cooley-Tukey radix-2 FFT. [real.size] must be a power of 2.
         */
        internal fun radix2Fft(real: FloatArray, imag: FloatArray) {
            val n = real.size
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while (j and bit != 0) {
                    j = j xor bit
                    bit = bit shr 1
                }
                j = j xor bit
                if (i < j) {
                    val tr = real[i]
                    real[i] = real[j]
                    real[j] = tr
                    val ti = imag[i]
                    imag[i] = imag[j]
                    imag[j] = ti
                }
            }

            var len = 2
            while (len <= n) {
                val halfLen = len shr 1
                val angle = -2.0 * PI / len
                val wLenCos = cos(angle).toFloat()
                val wLenSin = sin(angle).toFloat()
                var i = 0
                while (i < n) {
                    var wCos = 1f
                    var wSin = 0f
                    for (k in 0 until halfLen) {
                        val evenIdx = i + k
                        val oddIdx = evenIdx + halfLen
                        val oddRe = real[oddIdx] * wCos - imag[oddIdx] * wSin
                        val oddIm = real[oddIdx] * wSin + imag[oddIdx] * wCos
                        real[oddIdx] = real[evenIdx] - oddRe
                        imag[oddIdx] = imag[evenIdx] - oddIm
                        real[evenIdx] += oddRe
                        imag[evenIdx] += oddIm
                        val nextCos = wCos * wLenCos - wSin * wLenSin
                        wSin = wCos * wLenSin + wSin * wLenCos
                        wCos = nextCos
                    }
                    i += len
                }
                len = len shl 1
            }
        }
    }
}
