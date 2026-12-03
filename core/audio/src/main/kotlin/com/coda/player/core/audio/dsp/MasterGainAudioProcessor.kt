package com.coda.player.core.audio.dsp

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * Final master volume, mute, and sleep-timer attenuation stage positioned after
 * [SpectrumTapAudioProcessor] so visualizer FFT data stays full-amplitude across volume levels.
 */
@UnstableApi
class MasterGainAudioProcessor : BaseAudioProcessor() {

    private val masterGain = SmoothedGain(0.8f)

    @Volatile
    private var volume: Float = 0.8f

    @Volatile
    private var isMuted: Boolean = false

    @Volatile
    private var sleepFadeMultiplier: Float = 1.0f

    @Volatile
    private var duckMultiplier: Float = 1.0f

    fun setVolume(volume: Float, rampMs: Long = 20L) {
        this.volume = volume.coerceIn(0f, 1f)
        updateTarget(rampMs)
    }

    fun setMuted(muted: Boolean, rampMs: Long = 20L) {
        this.isMuted = muted
        updateTarget(rampMs)
    }

    fun setSleepFadeMultiplier(multiplier: Float, rampMs: Long = 50L) {
        this.sleepFadeMultiplier = multiplier.coerceIn(0f, 1f)
        updateTarget(rampMs)
    }

    fun setDuckMultiplier(multiplier: Float, rampMs: Long = 150L) {
        this.duckMultiplier = multiplier.coerceIn(0f, 1f)
        updateTarget(rampMs)
    }

    fun currentEffectiveGain(): Float = masterGain.current()

    private fun updateTarget(rampMs: Long) {
        val target = if (isMuted) 0f else volume * sleepFadeMultiplier * duckMultiplier
        masterGain.setTarget(target, rampMs)
    }

    @Throws(UnhandledAudioFormatException::class)
    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        masterGain.configureSampleRate(inputAudioFormat.sampleRate)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val outBuffer = replaceOutputBuffer(remaining)
        outBuffer.order(inputBuffer.order())

        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> {
                val frames = remaining / (2 * channels)
                for (frame in 0 until frames) {
                    val gain = masterGain.nextFrameGain()
                    for (ch in 0 until channels) {
                        val sample = (inputBuffer.getShort().toFloat() * gain).roundToInt()
                            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        outBuffer.putShort(sample.toShort())
                    }
                }
            }
            C.ENCODING_PCM_FLOAT -> {
                val frames = remaining / (4 * channels)
                for (frame in 0 until frames) {
                    val gain = masterGain.nextFrameGain()
                    for (ch in 0 until channels) {
                        val sample = (inputBuffer.getFloat() * gain).coerceIn(-1.0f, 1.0f)
                        outBuffer.putFloat(sample)
                    }
                }
            }
        }

        outBuffer.flip()
    }
}
