package com.coda.player.core.audio.smart

/**
 * Deterministic Smart Pause / Auto-Resume finite state machine matching
 * MusicVault's `src-tauri/src/playback_state.rs`.
 */
class SmartPlaybackStateMachine(
    private val nowMsProvider: () -> Long = { System.currentTimeMillis() },
) {
    enum class StateKind(val label: String) {
        PLAYING_NORMALLY("PlayingNormally"),
        PAUSED_BY_EXTERNAL_AUDIO("PausedByExternalAudio"),
        PAUSED_BY_USER("PausedByUser"),
        STOPPED("Stopped"),
        RESUMING("Resuming"),
    }

    sealed interface State {
        val kind: StateKind

        data object PlayingNormally : State {
            override val kind = StateKind.PLAYING_NORMALLY
        }

        data class PausedByExternalAudio(
            val interruptingApp: String,
            val pausedAtMs: Long,
        ) : State {
            override val kind = StateKind.PAUSED_BY_EXTERNAL_AUDIO
        }

        data object PausedByUser : State {
            override val kind = StateKind.PAUSED_BY_USER
        }

        data object Stopped : State {
            override val kind = StateKind.STOPPED
        }

        data class Resuming(
            val resumeAtMs: Long,
            val interruptingApp: String?,
        ) : State {
            override val kind = StateKind.RESUMING
        }
    }

    enum class UserAction {
        PLAY,
        PAUSE,
        STOP,
        TRACK_CHANGE,
    }

    sealed interface PlaybackDecision {
        data object None : PlaybackDecision
        data class PauseMusic(val reason: String, val appName: String) : PlaybackDecision
        data class StartResumeTimer(val delayMs: Long) : PlaybackDecision
        data object ResumeMusic : PlaybackDecision
        data object CancelResumeTimer : PlaybackDecision
    }

    var currentState: State = State.Stopped
        private set

    var userOverrideActive: Boolean = false
        private set

    fun stateKind(): StateKind = currentState.kind

    fun isPausedByExternalAudio(): Boolean {
        return currentState is State.PausedByExternalAudio || currentState is State.Resuming
    }

    fun interruptingApp(): String? {
        return when (val s = currentState) {
            is State.PausedByExternalAudio -> s.interruptingApp
            is State.Resuming -> s.interruptingApp
            else -> null
        }
    }

    fun resumeCountdownMs(): Long? {
        val s = currentState as? State.Resuming ?: return null
        return (s.resumeAtMs - nowMsProvider()).coerceAtLeast(0L)
    }

    fun handleUserAction(action: UserAction, externalAudioActive: Boolean): PlaybackDecision {
        return when (action) {
            UserAction.PLAY -> {
                userOverrideActive = externalAudioActive
                currentState = State.PlayingNormally
                PlaybackDecision.None
            }
            UserAction.PAUSE -> {
                userOverrideActive = false
                currentState = State.PausedByUser
                PlaybackDecision.None
            }
            UserAction.STOP -> {
                userOverrideActive = false
                currentState = State.Stopped
                PlaybackDecision.None
            }
            UserAction.TRACK_CHANGE -> {
                if (currentState is State.PausedByExternalAudio || currentState is State.Resuming) {
                    currentState = State.PausedByUser
                }
                PlaybackDecision.None
            }
        }
    }

    fun handleExternalAudioStarted(
        appName: String,
        enabled: Boolean,
        autoPause: Boolean,
    ): PlaybackDecision {
        if (!enabled || !autoPause) return PlaybackDecision.None
        if (userOverrideActive) return PlaybackDecision.None

        return when (currentState) {
            State.PlayingNormally -> {
                currentState = State.PausedByExternalAudio(
                    interruptingApp = appName,
                    pausedAtMs = nowMsProvider(),
                )
                PlaybackDecision.PauseMusic(
                    reason = "External audio started",
                    appName = appName,
                )
            }
            is State.Resuming -> {
                currentState = State.PausedByExternalAudio(
                    interruptingApp = appName,
                    pausedAtMs = nowMsProvider(),
                )
                PlaybackDecision.CancelResumeTimer
            }
            State.PausedByUser, State.Stopped, is State.PausedByExternalAudio -> PlaybackDecision.None
        }
    }

    fun handleExternalAudioStopped(
        enabled: Boolean,
        autoResume: Boolean,
        resumeDelayMs: Long,
    ): PlaybackDecision {
        userOverrideActive = false
        if (!enabled || !autoResume) return PlaybackDecision.None

        val paused = currentState as? State.PausedByExternalAudio ?: return PlaybackDecision.None
        return if (resumeDelayMs <= 0L) {
            currentState = State.PlayingNormally
            PlaybackDecision.ResumeMusic
        } else {
            val resumeAt = nowMsProvider() + resumeDelayMs
            currentState = State.Resuming(
                resumeAtMs = resumeAt,
                interruptingApp = paused.interruptingApp,
            )
            PlaybackDecision.StartResumeTimer(resumeDelayMs)
        }
    }

    fun handleResumeTimerFired(externalAudioActive: Boolean): PlaybackDecision {
        if (currentState !is State.Resuming) return PlaybackDecision.None
        return if (externalAudioActive) {
            currentState = State.PausedByExternalAudio(
                interruptingApp = "External Application",
                pausedAtMs = nowMsProvider(),
            )
            PlaybackDecision.CancelResumeTimer
        } else {
            currentState = State.PlayingNormally
            PlaybackDecision.ResumeMusic
        }
    }
}
