package com.coda.player.core.online.listentogether

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Pure synchronization math for Listen Together: NTP-style RTT & clock offset estimation,
 * expected playback position calculation, and 3-tier drift correction with hysteresis.
 */
object ListenTogetherSyncMath {

    const val IGNORE_DRIFT_MS = 500L
    const val SEEK_DRIFT_MS = 3_500L
    const val NUDGE_RELEASE_HYSTERESIS_MS = 180L
    const val NUDGE_SLOW_MULTIPLIER = 0.98f
    const val NUDGE_FAST_MULTIPLIER = 1.02f

    data class RttClockSample(
        val rttMs: Long,
        val clockOffsetMs: Long,
    )

    sealed interface DriftAction {
        data class Ignore(val restoreHostSpeed: Boolean) : DriftAction
        data class NudgeSpeed(val targetSpeed: Float) : DriftAction
        data class Seek(val targetPositionMs: Long) : DriftAction
    }

    /**
     * Computes RTT and estimated `hostClock - localClock` offset from a 4-timestamp PING/PONG exchange.
     */
    fun computeRttAndOffset(
        clientSentAtMs: Long,
        hostReceivedAtMs: Long,
        hostSentAtMs: Long,
        clientReceivedAtMs: Long,
    ): RttClockSample {
        val rawElapsed = (clientReceivedAtMs - clientSentAtMs).coerceAtLeast(0L)
        val hostProcessing = (hostSentAtMs - hostReceivedAtMs).coerceAtLeast(0L)
        val rttMs = (rawElapsed - hostProcessing).coerceAtLeast(0L)
        val offsetMs = ((hostReceivedAtMs - clientSentAtMs) + (hostSentAtMs - clientReceivedAtMs)) / 2L
        return RttClockSample(rttMs = rttMs, clockOffsetMs = offsetMs)
    }

    /**
     * Smooths RTT and clock offset across samples with an NTP-style min-RTT filter so
     * asymmetric MQTT broker spikes don't jitter the playback clock offset every 4s.
     */
    fun smoothClockEstimate(
        previousRttMs: Long?,
        previousOffsetMs: Long,
        hasPreviousSample: Boolean,
        sample: RttClockSample,
        bestHealthyRttMs: Long = previousRttMs ?: sample.rttMs,
    ): RttClockSample {
        if (!hasPreviousSample || previousRttMs == null) {
            return sample
        }
        val baselineRtt = minOf(previousRttMs, bestHealthyRttMs).coerceAtLeast(20L)
        val weight = when {
            // High-RTT jitter spike (>3x baseline and >500ms, or absolute >1.2s): barely nudge offset
            sample.rttMs > maxOf(500L, baselineRtt * 3L) || sample.rttMs > 1_200L -> 0.05
            // Cleaner/lower-RTT path than prior baseline: trust more strongly (symmetric NTP path)
            sample.rttMs <= baselineRtt + 40L -> 0.45
            else -> 0.25
        }
        val smoothedRtt = ((1.0 - weight) * previousRttMs + weight * sample.rttMs).roundToLong().coerceAtLeast(0L)
        val smoothedOffset = ((1.0 - weight) * previousOffsetMs + weight * sample.clockOffsetMs).roundToLong()
        return RttClockSample(rttMs = smoothedRtt, clockOffsetMs = smoothedOffset)
    }

    /**
     * Computes expected playback position on the guest at [localNowMs].
     *
     * When [hasClockSync] is true, [clockOffsetMs] maps [localNowMs] onto the host's clock.
     * Before the first PONG arrives (`hasClockSync == false`), falls back to
     * `hostPos + (localNowMs - sentAtEpochMs) + rttMs / 2`.
     */
    fun computeExpectedPositionMs(
        hostPositionMs: Long,
        isPlaying: Boolean,
        sentAtEpochMs: Long,
        localNowMs: Long,
        rttMs: Long,
        clockOffsetMs: Long,
        hasClockSync: Boolean,
        playbackSpeed: Float = 1.0f,
        durationMs: Long = 0L,
    ): Long {
        val clampedHostPos = hostPositionMs.coerceAtLeast(0L)
        if (!isPlaying) {
            return if (durationMs > 0L) clampedHostPos.coerceAtMost(durationMs) else clampedHostPos
        }
        val elapsedMs = if (hasClockSync) {
            (localNowMs + clockOffsetMs - sentAtEpochMs).coerceAtLeast(0L)
        } else {
            ((localNowMs - sentAtEpochMs).coerceAtLeast(0L)) + (rttMs.coerceAtLeast(0L) / 2L)
        }
        val effectiveSpeed = playbackSpeed.coerceIn(0.25f, 3.0f)
        val rawExpected = clampedHostPos + (elapsedMs * effectiveSpeed).roundToLong()
        return if (durationMs > 0L) rawExpected.coerceIn(0L, durationMs) else rawExpected.coerceAtLeast(0L)
    }

    /**
     * Evaluates drift between [expectedPositionMs] and [actualPositionMs]:
     * - `< 250ms`: ignore (releasing speed nudge once within hysteresis <= 100ms)
     * - `250ms .. 1500ms`: gently nudge speed (`0.97x` / `1.03x` relative to [hostPlaybackSpeed])
     * - `> 1500ms` or [forceSeek]: hard seek to [expectedPositionMs]
     */
    fun evaluateDrift(
        expectedPositionMs: Long,
        actualPositionMs: Long,
        hostPlaybackSpeed: Float = 1.0f,
        currentlyNudging: Boolean = false,
        forceSeek: Boolean = false,
    ): DriftAction {
        val targetPos = expectedPositionMs.coerceAtLeast(0L)
        if (forceSeek) {
            return DriftAction.Seek(targetPos)
        }
        val driftMs = targetPos - actualPositionMs.coerceAtLeast(0L)
        val absDrift = abs(driftMs)
        val baseSpeed = hostPlaybackSpeed.coerceIn(0.25f, 3.0f)

        return when {
            absDrift > SEEK_DRIFT_MS -> DriftAction.Seek(targetPos)
            absDrift >= IGNORE_DRIFT_MS -> {
                val multiplier = if (driftMs > 0L) NUDGE_FAST_MULTIPLIER else NUDGE_SLOW_MULTIPLIER
                DriftAction.NudgeSpeed((baseSpeed * multiplier).coerceIn(0.25f, 3.0f))
            }
            currentlyNudging && absDrift > NUDGE_RELEASE_HYSTERESIS_MS -> {
                val multiplier = if (driftMs > 0L) NUDGE_FAST_MULTIPLIER else NUDGE_SLOW_MULTIPLIER
                DriftAction.NudgeSpeed((baseSpeed * multiplier).coerceIn(0.25f, 3.0f))
            }
            else -> DriftAction.Ignore(restoreHostSpeed = currentlyNudging)
        }
    }
}
