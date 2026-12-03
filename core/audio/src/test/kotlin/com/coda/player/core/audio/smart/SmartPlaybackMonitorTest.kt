package com.coda.player.core.audio.smart

import android.app.Application
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import androidx.test.core.app.ApplicationProvider
import com.coda.player.core.audio.engine.AudioOutputManager
import com.coda.player.core.model.SmartPlaybackSettings
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SmartPlaybackMonitorTest {

    @Test
    fun `enforces minAudioDurationMs clamp at least 800ms`() {
        val raw = SmartPlaybackSettings(minAudioDurationMs = 300L)
        assertThat(raw.normalized().minAudioDurationMs).isEqualTo(1200L)

        val valid = SmartPlaybackSettings(minAudioDurationMs = 900L)
        assertThat(valid.normalized().minAudioDurationMs).isEqualTo(900L)
    }

    @Test
    fun `state machine handles auto-pause, userOverrideActive, trackChange, and auto-resume`() {
        var now = 1000L
        val sm = SmartPlaybackStateMachine { now }

        sm.handleUserAction(SmartPlaybackStateMachine.UserAction.PLAY, externalAudioActive = false)
        assertThat(sm.stateKind()).isEqualTo(SmartPlaybackStateMachine.StateKind.PLAYING_NORMALLY)

        val pauseDec = sm.handleExternalAudioStarted("YouTube", enabled = true, autoPause = true)
        assertThat(pauseDec).isEqualTo(
            SmartPlaybackStateMachine.PlaybackDecision.PauseMusic("External audio started", "YouTube"),
        )
        assertThat(sm.isPausedByExternalAudio()).isTrue()

        // User overrides while external audio is still active
        sm.handleUserAction(SmartPlaybackStateMachine.UserAction.PLAY, externalAudioActive = true)
        assertThat(sm.userOverrideActive).isTrue()
        assertThat(sm.handleExternalAudioStarted("YouTube", enabled = true, autoPause = true))
            .isEqualTo(SmartPlaybackStateMachine.PlaybackDecision.None)

        // External audio stops -> clears userOverrideActive
        sm.handleExternalAudioStopped(enabled = true, autoResume = true, resumeDelayMs = 2000L)
        assertThat(sm.userOverrideActive).isFalse()

        // Pause again, then user changes track while auto-paused -> transitions to PausedByUser
        sm.handleExternalAudioStarted("Podcast", enabled = true, autoPause = true)
        assertThat(sm.isPausedByExternalAudio()).isTrue()
        sm.handleUserAction(SmartPlaybackStateMachine.UserAction.TRACK_CHANGE, externalAudioActive = true)
        assertThat(sm.stateKind()).isEqualTo(SmartPlaybackStateMachine.StateKind.PAUSED_BY_USER)
        assertThat(sm.handleExternalAudioStopped(enabled = true, autoResume = true, resumeDelayMs = 2000L))
            .isEqualTo(SmartPlaybackStateMachine.PlaybackDecision.None)
    }

    @Test
    fun `monitor ignores brief dings under minDuration and auto-pauses and auto-resumes sustained audio`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var now = 10_000L
        var autoPausedCount = 0
        var autoResumedCount = 0

        val monitor = SmartPlaybackMonitor(
            context = null,
            dispatcher = dispatcher,
            nowMsProvider = { now },
        )
        monitor.updateSettings(
            SmartPlaybackSettings(
                enabled = true,
                autoPause = true,
                autoResume = true,
                minAudioDurationMs = 500L, // clamped to 1200ms
                resumeDelayMs = 2000L,
                activityThreshold = 0.05f,
                excludedApplications = listOf("discord"),
            ),
        )
        assertThat(monitor.currentSettings().minAudioDurationMs).isEqualTo(1200L)

        monitor.onAutoPauseRequested = { _, _ -> autoPausedCount++ }
        monitor.onAutoResumeRequested = { autoResumedCount++ }

        monitor.reportUserAction(SmartPlaybackStateMachine.UserAction.PLAY)

        val excludedDiscord = ExternalAudioObservation("s0", "Discord", "discord", 0.9f, true)
        val chrome = ExternalAudioObservation("s1", "Chrome", "media", 0.5f, true)

        // 1. Excluded app does not trigger pause
        monitor.evaluateObservations(listOf(excludedDiscord), now)
        now += 1500L
        monitor.evaluateObservations(listOf(excludedDiscord), now)
        assertThat(autoPausedCount).isEqualTo(0)

        // 2. Short 600ms ding does NOT trigger pause
        monitor.evaluateObservations(listOf(chrome), now)
        now += 600L
        monitor.evaluateObservations(listOf(chrome.copy(peakLevel = 0.0f)), now)
        assertThat(autoPausedCount).isEqualTo(0)

        // 3. Sustained audio >= 1200ms triggers auto-pause
        now += 100L
        monitor.evaluateObservations(listOf(chrome), now)
        now += 1250L
        monitor.evaluateObservations(listOf(chrome), now)
        assertThat(autoPausedCount).isEqualTo(1)
        assertThat(monitor.status.value.isPausedByExternalAudio).isTrue()

        // 4. Audio stops -> stays in 600ms hangover, then clears -> starts 2000ms resume timer
        now += 100L
        monitor.evaluateObservations(listOf(chrome.copy(peakLevel = 0f)), now)
        assertThat(autoResumedCount).isEqualTo(0)

        now += 700L
        monitor.evaluateObservations(listOf(chrome.copy(peakLevel = 0f)), now)
        assertThat(monitor.status.value.currentState).isEqualTo("Resuming")

        advanceTimeBy(2100L)
        runCurrent()
        assertThat(autoResumedCount).isEqualTo(1)
        assertThat(monitor.status.value.currentState).isEqualTo("PlayingNormally")
    }

    @Test
    fun `audio output manager enumerates system default under robolectric`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val outputManager = AudioOutputManager(context)
        outputManager.startMonitoring()

        assertThat(outputManager.audioDevices.value).isNotEmpty()
        assertThat(outputManager.audioDevices.value.first().id).isEqualTo(AudioOutputManager.DEFAULT_DEVICE_ID)
        assertThat(outputManager.audioDevices.value.first().isActive).isTrue()

        outputManager.stopMonitoring()
    }

    @Test
    fun `dual-deck USAGE_MEDIA configs do not trigger self-pause`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var now = 1_000L
        var autoPausedCount = 0
        val monitor = SmartPlaybackMonitor(
            context = null,
            dispatcher = dispatcher,
            nowMsProvider = { now },
        )
        monitor.onAutoPauseRequested = { _, _ -> autoPausedCount++ }
        monitor.reportUserAction(SmartPlaybackStateMachine.UserAction.PLAY)

        val mediaAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val cfg1 = mockk<AudioPlaybackConfiguration> { every { audioAttributes } returns mediaAttrs }
        val cfg2 = mockk<AudioPlaybackConfiguration> { every { audioAttributes } returns mediaAttrs }

        // Simulate dual-deck crossfade (2 active USAGE_MEDIA tracks) over >1.5s
        monitor.evaluateAndroidPlaybackConfigs(listOf(cfg1, cfg2))
        now += 1_500L
        monitor.evaluateAndroidPlaybackConfigs(listOf(cfg1, cfg2))

        assertThat(autoPausedCount).isEqualTo(0)
        assertThat(monitor.status.value.isPausedByExternalAudio).isFalse()
        assertThat(monitor.status.value.currentState).isEqualTo("PlayingNormally")
    }

    @Test
    fun `audio focus handles permanent loss, transient ducking, and focus re-request on auto-resume`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val monitor = object : SmartPlaybackMonitor(
            context = null,
            dispatcher = dispatcher,
            nowMsProvider = { 5_000L },
        ) {
            var focusGranted = true
            var focusRequests = 0
            override fun requestAudioFocus(): Boolean {
                focusRequests++
                return focusGranted
            }
        }
        var pauseCount = 0
        var resumeCount = 0
        val duckEvents = mutableListOf<Boolean>()
        monitor.updateSettings(SmartPlaybackSettings(resumeDelayMs = 0L))
        monitor.onAutoPauseRequested = { _, _ -> pauseCount++ }
        monitor.onAutoResumeRequested = { resumeCount++ }
        monitor.onDuckingChanged = { duckEvents.add(it) }

        monitor.reportUserAction(SmartPlaybackStateMachine.UserAction.PLAY)

        // 1. Ducking should duck and unduck without pausing
        monitor.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        monitor.handleAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertThat(duckEvents).containsExactly(true, false).inOrder()
        assertThat(pauseCount).isEqualTo(0)

        // 2. Transient loss pauses, then GAIN re-requests focus before resuming
        monitor.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertThat(pauseCount).isEqualTo(1)
        monitor.handleAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertThat(monitor.focusRequests).isEqualTo(1)
        assertThat(resumeCount).isEqualTo(1)

        // 3. Permanent loss pauses and suppresses subsequent auto-resume
        monitor.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        assertThat(pauseCount).isEqualTo(2)
        monitor.handleAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertThat(resumeCount).isEqualTo(1)
    }
}
