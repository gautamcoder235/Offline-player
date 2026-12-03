package com.coda.player.core.audio.timer

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SleepTimerControllerTest {

    @Test
    fun `performs 30s linear fade-out before expiring and restores volume`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fadeValues = mutableListOf<Float>()
        var expiredCount = 0

        val controller = SleepTimerController(
            dispatcher = dispatcher,
            onFadeMultiplierChanged = { fadeValues.add(it) },
            onTimerExpired = { expiredCount++ },
        )

        controller.setSleepTimer(1) // 60 seconds
        runCurrent()
        assertThat(controller.state.value.remainingSec).isEqualTo(60)
        assertThat(controller.state.value.isFading).isFalse()

        // Advance 30 seconds -> enters 30s fade window (remainingSec == 30)
        advanceTimeBy(30_000L)
        runCurrent()
        assertThat(controller.state.value.remainingSec).isEqualTo(30)
        assertThat(controller.state.value.isFading).isTrue()
        assertThat(fadeValues.last()).isWithin(0.01f).of(1.0f)

        // Advance 15 seconds -> halfway through 30s fade (0.5)
        advanceTimeBy(15_000L)
        runCurrent()
        assertThat(controller.state.value.remainingSec).isEqualTo(15)
        assertThat(fadeValues.last()).isWithin(0.02f).of(0.5f)

        // Advance final 15 seconds -> expires, pauses, and restores pre-fade volume (1.0f)
        advanceTimeBy(15_000L)
        runCurrent()
        assertThat(expiredCount).isEqualTo(1)
        assertThat(controller.state.value.selectedPresetMinutes).isNull()
        assertThat(fadeValues.last()).isWithin(1e-5f).of(1.0f)

        controller.dispose()
    }

    @Test
    fun `cancelling mid-fade immediately restores pre-fade volume`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var latestMultiplier = 1.0f
        var expiredCount = 0

        val controller = SleepTimerController(
            dispatcher = dispatcher,
            onFadeMultiplierChanged = { latestMultiplier = it },
            onTimerExpired = { expiredCount++ },
        )

        controller.setSleepTimer(1)
        advanceTimeBy(45_000L) // 15s left -> ~0.5f volume
        runCurrent()
        assertThat(latestMultiplier).isWithin(0.05f).of(0.5f)

        controller.cancelAndRestoreVolume()
        runCurrent()
        assertThat(latestMultiplier).isWithin(1e-5f).of(1.0f)
        assertThat(controller.state.value.selectedPresetMinutes).isNull()

        advanceTimeBy(30_000L)
        runCurrent()
        assertThat(expiredCount).isEqualTo(0)

        controller.dispose()
    }

    @Test
    fun `end of track mode expires when track ends`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var expired = false
        val controller = SleepTimerController(
            dispatcher = dispatcher,
            onFadeMultiplierChanged = {},
            onTimerExpired = { expired = true },
        )

        controller.updateTrackProgress(positionMs = 10_000L, durationMs = 50_000L)
        controller.setSleepTimer(SleepTimerController.END_OF_TRACK)
        runCurrent()
        assertThat(controller.state.value.isEndOfTrack).isTrue()
        assertThat(controller.state.value.remainingSec).isEqualTo(40)

        controller.onTrackEnded()
        assertThat(expired).isTrue()
        assertThat(controller.state.value.selectedPresetMinutes).isNull()

        controller.dispose()
    }
}
