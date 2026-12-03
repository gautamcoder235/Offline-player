package com.coda.player.core.audio.dsp

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Media3 AudioProcessor applying per-track ReplayGain pre-amp normalization
 * clamped to [0.1f, 2.5f] linear gain, deck crossfade gain, and soft play/pause
 * fade envelopes (~80-150ms) without clicks or pops.
 */
@UnstableApi
class ReplayGainAudioProcessor : BaseAudioProcessor() {

    private val replayGain = SmoothedGain(1.0f)
    private val deckGain = SmoothedGain(1.0f)
    private val envelopeGain = SmoothedGain(1.0f)

    @Volatile
    var currentReplayGainLinear: Float = 1.0f
        private set

    fun setReplayGainDb(gainDb: Double?, rampMs: Long = DEFAULT_REPLAY_GAIN_RAMP_MS) {
        val linear = dbToClampedLinear(gainDb)
        currentReplayGainLinear = linear
        replayGain.setTarget(linear, rampMs)
    }

    fun resetReplayGain(rampMs: Long = DEFAULT_REPLAY_GAIN_RAMP_MS) {
        currentReplayGainLinear = 1.0f
        replayGain.setTarget(1.0f, rampMs)
    }

    fun setDeckGain(gain: Float, rampMs: Long = 0L) {
        deckGain.setTarget(gain.coerceIn(0f, 1f), rampMs)
    }

    fun setEnvelopeGain(gain: Float, rampMs: Long = DEFAULT_PLAY_PAUSE_RAMP_MS) {
        envelopeGain.setTarget(gain.coerceIn(0f, 1f), rampMs)
    }

    fun currentDeckGain(): Float = deckGain.current()

    fun currentEnvelopeGain(): Float = envelopeGain.current()

    fun effectiveGain(): Float = replayGain.current() * deckGain.current() * envelopeGain.current()

    @Throws(UnhandledAudioFormatException::class)
    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        replayGain.configureSampleRate(inputAudioFormat.sampleRate)
        deckGain.configureSampleRate(inputAudioFormat.sampleRate)
        envelopeGain.configureSampleRate(inputAudioFormat.sampleRate)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val encoding = inputAudioFormat.encoding
        val outBuffer = replaceOutputBuffer(remaining)
        outBuffer.order(inputBuffer.order())

        when (encoding) {
            C.ENCODING_PCM_16BIT -> {
                val frames = remaining / (2 * channels)
                for (frame in 0 until frames) {
                    val gain = nextCombinedGain()
                    for (ch in 0 until channels) {
                        val sample = inputBuffer.getShort().toFloat() * gain
                        val clamped = sample.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        outBuffer.putShort(clamped.toShort())
                    }
                }
            }
            C.ENCODING_PCM_FLOAT -> {
                val frames = remaining / (4 * channels)
                for (frame in 0 until frames) {
                    val gain = nextCombinedGain()
                    for (ch in 0 until channels) {
                        val sample = inputBuffer.getFloat() * gain
                        outBuffer.putFloat(sample.coerceIn(-1.0f, 1.0f))
                    }
                }
            }
        }

        outBuffer.flip()
    }

    private fun nextCombinedGain(): Float {
        return replayGain.nextFrameGain() * deckGain.nextFrameGain() * envelopeGain.nextFrameGain()
    }

    companion object {
        const val MIN_LINEAR_GAIN = 0.1f
        const val MAX_LINEAR_GAIN = 2.5f
        const val DEFAULT_REPLAY_GAIN_RAMP_MS = 100L
        const val DEFAULT_PLAY_PAUSE_RAMP_MS = 120L

        fun dbToClampedLinear(gainDb: Double?): Float {
            if (gainDb == null || gainDb.isNaN() || gainDb.isInfinite()) {
                return 1.0f
            }
            val linear = 10.0.pow(gainDb / 20.0).toFloat()
            return linear.coerceIn(MIN_LINEAR_GAIN, MAX_LINEAR_GAIN)
        }
    }
}
