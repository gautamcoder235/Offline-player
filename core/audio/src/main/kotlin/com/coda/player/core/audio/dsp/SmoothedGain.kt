package com.coda.player.core.audio.dsp

import kotlin.math.abs

/**
 * Lock-free linear gain smoother advancing per audio frame to prevent clicks/pops.
 */
internal class SmoothedGain(initialGain: Float = 1.0f) {

    @Volatile
    private var targetGain: Float = initialGain

    @Volatile
    private var currentGain: Float = initialGain

    @Volatile
    private var stepPerFrame: Float = 0f

    @Volatile
    private var remainingFrames: Int = 0

    @Volatile
    private var sampleRateHz: Int = 44100

    fun configureSampleRate(sampleRate: Int) {
        if (sampleRate > 0) {
            sampleRateHz = sampleRate
        }
    }

    fun setTarget(gain: Float, rampMs: Long) {
        val clampedTarget = gain.coerceAtLeast(0f)
        targetGain = clampedTarget
        if (rampMs <= 0L || sampleRateHz <= 0) {
            currentGain = clampedTarget
            stepPerFrame = 0f
            remainingFrames = 0
            return
        }
        val frames = ((rampMs * sampleRateHz) / 1000L).toInt().coerceAtLeast(1)
        val delta = clampedTarget - currentGain
        if (abs(delta) < 1e-6f) {
            currentGain = clampedTarget
            stepPerFrame = 0f
            remainingFrames = 0
        } else {
            stepPerFrame = delta / frames.toFloat()
            remainingFrames = frames
        }
    }

    fun snapTo(gain: Float) = setTarget(gain, 0L)

    fun nextFrameGain(): Float {
        val rem = remainingFrames
        if (rem <= 0) {
            return currentGain
        }
        val next = currentGain + stepPerFrame
        val nextRem = rem - 1
        if (nextRem <= 0) {
            currentGain = targetGain
            remainingFrames = 0
            stepPerFrame = 0f
        } else {
            currentGain = next
            remainingFrames = nextRem
        }
        return currentGain
    }

    fun current(): Float = currentGain

    fun target(): Float = targetGain
}
