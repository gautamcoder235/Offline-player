package com.coda.player.core.audio.timer

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class SleepTimerState(
    val selectedPresetMinutes: Int? = null,
    val remainingSec: Int? = null,
    val isEndOfTrack: Boolean = false,
    val isFading: Boolean = false,
)

/**
 * Bedtime Sleep Timer supporting presets `15, 30, 45, 60`, `-1` (End of track), and `null` (Off).
 * Ticks every 1 second, performs a 30-second linear fade-out before pausing playback,
 * and immediately restores pre-fade volume if cancelled or paused mid-fade.
 */
class SleepTimerController(
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val onFadeMultiplierChanged: (Float) -> Unit,
    private val onTimerExpired: () -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private var tickJob: Job? = null
    private var fadeStartWindowSec: Int = FADE_OUT_DURATION_SEC
    private var currentTrackPositionMs: Long = 0L
    private var currentTrackDurationMs: Long = 0L

    private val _state = MutableStateFlow(SleepTimerState())
    val state: StateFlow<SleepTimerState> = _state.asStateFlow()

    fun setSleepTimer(minutesOrEndOfTrack: Int?) {
        tickJob?.cancel()
        tickJob = null

        if (minutesOrEndOfTrack == null) {
            onFadeMultiplierChanged(1.0f)
            _state.value = SleepTimerState()
            return
        }

        if (minutesOrEndOfTrack == END_OF_TRACK) {
            val remSec = max(0, ((currentTrackDurationMs - currentTrackPositionMs) / 1000.0).roundToInt())
            fadeStartWindowSec = min(FADE_OUT_DURATION_SEC, max(1, remSec))
            val fading = remSec in 1..FADE_OUT_DURATION_SEC && currentTrackDurationMs > 0L
            if (fading) {
                onFadeMultiplierChanged(remSec.toFloat() / fadeStartWindowSec.toFloat())
            } else {
                onFadeMultiplierChanged(1.0f)
            }
            _state.value = SleepTimerState(
                selectedPresetMinutes = END_OF_TRACK,
                remainingSec = remSec,
                isEndOfTrack = true,
                isFading = fading,
            )
            startTickLoop()
            return
        }

        val totalSec = (minutesOrEndOfTrack * 60).coerceAtLeast(1)
        fadeStartWindowSec = min(FADE_OUT_DURATION_SEC, totalSec)
        val fading = totalSec <= FADE_OUT_DURATION_SEC
        if (fading) {
            onFadeMultiplierChanged(1.0f)
        } else {
            onFadeMultiplierChanged(1.0f)
        }
        _state.value = SleepTimerState(
            selectedPresetMinutes = minutesOrEndOfTrack,
            remainingSec = totalSec,
            isEndOfTrack = false,
            isFading = fading,
        )
        startTickLoop()
    }

    fun updateTrackProgress(positionMs: Long, durationMs: Long) {
        currentTrackPositionMs = positionMs.coerceAtLeast(0L)
        currentTrackDurationMs = durationMs.coerceAtLeast(0L)
        val cur = _state.value
        if (cur.isEndOfTrack && cur.selectedPresetMinutes == END_OF_TRACK && durationMs > 0L) {
            val remSec = max(0, ((durationMs - positionMs) / 1000.0).roundToInt())
            applyRemainingSeconds(remSec, isEndOfTrack = true)
        }
    }

    /**
     * Cancels an active timer (or mid-fade ramp) and immediately restores full pre-fade volume.
     */
    fun cancelAndRestoreVolume() {
        setSleepTimer(null)
    }

    /**
     * Restores pre-fade volume if the user manually pauses while sleep fade-out is in progress.
     */
    fun onUserPaused() {
        if (_state.value.isFading || _state.value.selectedPresetMinutes != null) {
            cancelAndRestoreVolume()
        }
    }

    /**
     * Notifies the controller when the active track finishes naturally under End-of-Track mode.
     */
    fun onTrackEnded() {
        if (_state.value.isEndOfTrack) {
            expireTimer()
        }
    }

    fun dispose() {
        tickJob?.cancel()
        tickJob = null
    }

    private fun startTickLoop() {
        tickJob = scope.launch {
            while (isActive) {
                delay(1000L)
                val cur = _state.value
                val preset = cur.selectedPresetMinutes ?: break
                if (preset == END_OF_TRACK) {
                    if (currentTrackDurationMs > 0L) {
                        val rem = max(0, ((currentTrackDurationMs - currentTrackPositionMs) / 1000.0).roundToInt())
                        applyRemainingSeconds(rem, isEndOfTrack = true)
                    }
                } else {
                    val nextRem = (cur.remainingSec ?: 0) - 1
                    applyRemainingSeconds(nextRem, isEndOfTrack = false)
                }
            }
        }
    }

    private fun applyRemainingSeconds(remainingSec: Int, isEndOfTrack: Boolean) {
        if (remainingSec <= 0) {
            expireTimer()
            return
        }

        val fading = remainingSec <= FADE_OUT_DURATION_SEC
        if (fading) {
            val denom = fadeStartWindowSec.coerceAtLeast(1).toFloat()
            val multiplier = (remainingSec.toFloat() / denom).coerceIn(0f, 1f)
            onFadeMultiplierChanged(multiplier)
        }

        _state.value = _state.value.copy(
            remainingSec = remainingSec,
            isEndOfTrack = isEndOfTrack,
            isFading = fading,
        )
    }

    private fun expireTimer() {
        tickJob?.cancel()
        tickJob = null
        _state.value = SleepTimerState()
        onTimerExpired()
        onFadeMultiplierChanged(1.0f)
    }

    companion object {
        const val END_OF_TRACK = -1
        const val FADE_OUT_DURATION_SEC = 30
        val SUPPORTED_PRESETS_MINUTES = listOf(15, 30, 45, 60, END_OF_TRACK)
    }
}
