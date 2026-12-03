package com.coda.player.core.audio.smart

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.coda.player.core.model.AudioSessionInfo
import com.coda.player.core.model.SmartPlaybackSettings
import com.coda.player.core.model.SmartPlaybackStatus
import dagger.hilt.android.qualifiers.ApplicationContext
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
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Observed external audio session sample evaluated against [SmartPlaybackSettings].
 */
data class ExternalAudioObservation(
    val sessionId: String,
    val label: String,
    val categoryKey: String,
    val peakLevel: Float,
    val isActive: Boolean,
    val isSystemNotification: Boolean = false,
)

/**
 * Monitors external audio playback on Android via [AudioFocusRequest] and
 * [AudioManager.AudioPlaybackCallback] (API 26+), enforcing `minAudioDurationMs >= 800`,
 * configurable `resumeDelayMs`, `activityThreshold`, audio usage exclusions,
 * and `userOverrideActive` via [SmartPlaybackStateMachine].
 */
@Singleton
open class SmartPlaybackMonitor(
    private val context: Context?,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val nowMsProvider: () -> Long = { System.currentTimeMillis() },
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(
        context = context,
        dispatcher = Dispatchers.Default,
        nowMsProvider = { System.currentTimeMillis() },
        mainDispatcher = Dispatchers.Main.immediate,
    )

    private data class TrackedExternalSession(
        val observation: ExternalAudioObservation,
        var firstHeardMs: Long? = null,
        var lastHeardMs: Long? = null,
        var isProducingAudio: Boolean = false,
    )

    private val stateLock = Any()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val callbackScope = CoroutineScope(SupervisorJob() + mainDispatcher)
    private val stateMachine = SmartPlaybackStateMachine(nowMsProvider)
    private val trackedSessions = LinkedHashMap<String, TrackedExternalSession>()

    private var settings = SmartPlaybackSettings().normalized()
    private var lastExternalActive = false
    private var isMonitoring = false
    private var permanentFocusLoss = false
    private var isDucked = false
    private var resumeJob: Job? = null
    private var pollJob: Job? = null
    private var focusRequest: AudioFocusRequest? = null
    private var playbackCallback: AudioManager.AudioPlaybackCallback? = null

    private val _status = MutableStateFlow(SmartPlaybackStatus())
    open val status: StateFlow<SmartPlaybackStatus> = _status.asStateFlow()

    var onAutoPauseRequested: ((reason: String, appName: String) -> Unit)? = null
    var onAutoResumeRequested: (() -> Unit)? = null
    var onDuckingChanged: ((ducked: Boolean) -> Unit)? = null

    private val audioManager: AudioManager? by lazy {
        context?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        handleAudioFocusChange(focusChange)
    }

    internal fun handleAudioFocusChange(focusChange: Int) {
        var decision: SmartPlaybackStateMachine.PlaybackDecision = SmartPlaybackStateMachine.PlaybackDecision.None
        var duckChange: Boolean? = null
        var statusSnapshot: SmartPlaybackStatus
        synchronized(stateLock) {
            when (focusChange) {
                AudioManager.AUDIOFOCUS_LOSS -> {
                    permanentFocusLoss = true
                    if (isDucked) {
                        isDucked = false
                        duckChange = false
                    }
                    val currentKind = stateMachine.stateKind()
                    stateMachine.handleUserAction(
                        SmartPlaybackStateMachine.UserAction.PAUSE,
                        externalAudioActive = lastExternalActive,
                    )
                    if (currentKind == SmartPlaybackStateMachine.StateKind.PLAYING_NORMALLY ||
                        currentKind == SmartPlaybackStateMachine.StateKind.RESUMING
                    ) {
                        decision = SmartPlaybackStateMachine.PlaybackDecision.PauseMusic(
                            reason = "Permanent audio focus loss",
                            appName = "External Audio Focus",
                        )
                    } else {
                        decision = SmartPlaybackStateMachine.PlaybackDecision.CancelResumeTimer
                    }
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                    if (isDucked) {
                        isDucked = false
                        duckChange = false
                    }
                    val activeApp = stateMachine.interruptingApp() ?: "External Audio Focus"
                    decision = stateMachine.handleExternalAudioStarted(
                        appName = activeApp,
                        enabled = settings.enabled,
                        autoPause = settings.autoPause,
                    )
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                    if (!isDucked) {
                        isDucked = true
                        duckChange = true
                    }
                }
                AudioManager.AUDIOFOCUS_GAIN -> {
                    if (isDucked) {
                        isDucked = false
                        duckChange = false
                    }
                    if (!permanentFocusLoss) {
                        decision = stateMachine.handleExternalAudioStopped(
                            enabled = settings.enabled,
                            autoResume = settings.autoResume,
                            resumeDelayMs = settings.resumeDelayMs,
                        )
                    }
                }
            }
            statusSnapshot = snapshotStatusLocked()
        }
        _status.value = statusSnapshot
        duckChange?.let { ducked ->
            callbackScope.launch { onDuckingChanged?.invoke(ducked) }
        }
        applyDecision(decision)
    }

    open fun startMonitoring() {
        synchronized(stateLock) {
            if (isMonitoring) return
            isMonitoring = true
        }
        val manager = audioManager
        if (manager != null) {
            val cb = object : AudioManager.AudioPlaybackCallback() {
                override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
                    evaluateAndroidPlaybackConfigs(configs ?: emptyList())
                }
            }
            playbackCallback = cb
            runCatching {
                manager.registerAudioPlaybackCallback(cb, Handler(Looper.getMainLooper()))
                evaluateAndroidPlaybackConfigs(manager.activePlaybackConfigurations)
            }
        }
        startPollingLoop()
        publishStatus()
    }

    open fun stopMonitoring() {
        synchronized(stateLock) {
            isMonitoring = false
            isDucked = false
        }
        resumeJob?.cancel()
        resumeJob = null
        pollJob?.cancel()
        pollJob = null
        val manager = audioManager
        val cb = playbackCallback
        if (manager != null && cb != null) {
            runCatching { manager.unregisterAudioPlaybackCallback(cb) }
        }
        playbackCallback = null
        abandonAudioFocus()
        publishStatus()
    }

    open fun requestAudioFocus(): Boolean {
        val manager = audioManager ?: return true
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setAcceptsDelayedFocusGain(true)
            .setOnAudioFocusChangeListener(focusChangeListener)
            .build()
        focusRequest = req
        return runCatching {
            manager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }.getOrDefault(true)
    }

    open fun abandonAudioFocus() {
        val manager = audioManager ?: return
        val req = focusRequest ?: return
        runCatching { manager.abandonAudioFocusRequest(req) }
        focusRequest = null
    }

    open fun updateSettings(newSettings: SmartPlaybackSettings) {
        val snapshot = synchronized(stateLock) {
            settings = newSettings.normalized()
            snapshotStatusLocked()
        }
        _status.value = snapshot
    }

    open fun currentSettings(): SmartPlaybackSettings = synchronized(stateLock) { settings }

    open fun reportUserAction(action: SmartPlaybackStateMachine.UserAction) {
        if (action != SmartPlaybackStateMachine.UserAction.PLAY) {
            resumeJob?.cancel()
            resumeJob = null
        }
        val (decision, statusSnapshot) = synchronized(stateLock) {
            if (action == SmartPlaybackStateMachine.UserAction.PLAY) {
                permanentFocusLoss = false
            }
            val dec = stateMachine.handleUserAction(action, externalAudioActive = lastExternalActive)
            dec to snapshotStatusLocked()
        }
        _status.value = statusSnapshot
        applyDecision(decision)
    }

    /**
     * Evaluates a snapshot of external audio sessions against [activityThreshold],
     * [minAudioDurationMs] (>= 800ms), 600ms silence hangover, and exclusion filters.
     */
    fun evaluateObservations(
        observations: List<ExternalAudioObservation>,
        nowMs: Long = nowMsProvider(),
    ) {
        var decision: SmartPlaybackStateMachine.PlaybackDecision = SmartPlaybackStateMachine.PlaybackDecision.None
        val statusSnapshot: SmartPlaybackStatus
        synchronized(stateLock) {
            val activeIds = observations.mapTo(HashSet()) { it.sessionId }
            trackedSessions.keys.retainAll(activeIds)

            for (obs in observations) {
                val existing = trackedSessions[obs.sessionId]
                val tracked = if (existing == null) {
                    TrackedExternalSession(obs).also { trackedSessions[obs.sessionId] = it }
                } else {
                    existing.copy(observation = obs).also { trackedSessions[obs.sessionId] = it }
                }

                if (obs.isSystemNotification || !obs.isActive) {
                    tracked.firstHeardMs = null
                    tracked.isProducingAudio = false
                    continue
                }

                val isAudible = obs.peakLevel >= settings.activityThreshold
                if (isAudible) {
                    if (tracked.firstHeardMs == null) {
                        tracked.firstHeardMs = nowMs
                    }
                    tracked.lastHeardMs = nowMs
                    val continuousMs = nowMs - (tracked.firstHeardMs ?: nowMs)
                    if (continuousMs >= settings.minAudioDurationMs) {
                        tracked.isProducingAudio = true
                    }
                } else {
                    if (tracked.isProducingAudio) {
                        val lastHeard = tracked.lastHeardMs
                        if (lastHeard == null || nowMs - lastHeard > SILENCE_HANGOVER_MS) {
                            tracked.isProducingAudio = false
                            tracked.firstHeardMs = null
                        }
                    } else {
                        // Transient ding shorter than minAudioDurationMs resets immediately
                        tracked.firstHeardMs = null
                    }
                }
            }

            var externalActive = false
            var primaryApp: String? = null
            val sessionInfos = ArrayList<AudioSessionInfo>(trackedSessions.size)

            for ((_, tracked) in trackedSessions) {
                val obs = tracked.observation
                if (obs.isSystemNotification) continue
                val excluded = isCategoryExcluded(obs.categoryKey, obs.label, settings.excludedApplications)
                if (tracked.isProducingAudio && !excluded) {
                    externalActive = true
                    if (primaryApp == null) {
                        primaryApp = obs.label
                    }
                }
                sessionInfos.add(
                    AudioSessionInfo(
                        sessionId = obs.sessionId,
                        pid = 0,
                        processName = obs.categoryKey,
                        displayName = obs.label,
                        state = if (obs.isActive) "Active" else "Inactive",
                        peakLevel = obs.peakLevel,
                        isProducingAudio = tracked.isProducingAudio,
                        isExcluded = excluded,
                        isSelf = false,
                    ),
                )
            }

            sessionInfos.sortWith(
                compareByDescending<AudioSessionInfo> { it.isProducingAudio }
                    .thenBy { it.displayName },
            )

            if (externalActive != lastExternalActive) {
                lastExternalActive = externalActive
                decision = if (externalActive) {
                    stateMachine.handleExternalAudioStarted(
                        appName = primaryApp ?: "External Audio",
                        enabled = settings.enabled,
                        autoPause = settings.autoPause,
                    )
                } else if (!permanentFocusLoss) {
                    stateMachine.handleExternalAudioStopped(
                        enabled = settings.enabled,
                        autoResume = settings.autoResume,
                        resumeDelayMs = settings.resumeDelayMs,
                    )
                } else {
                    SmartPlaybackStateMachine.PlaybackDecision.None
                }
            }

            statusSnapshot = snapshotStatusLocked(sessionInfos)
        }
        _status.value = statusSnapshot
        applyDecision(decision)
    }

    internal fun evaluateAndroidPlaybackConfigs(configs: List<AudioPlaybackConfiguration>) {
        val observations = configs.mapIndexedNotNull { idx, config ->
            val attrs = config.audioAttributes
            val usage = attrs.usage
            // Ignore USAGE_MEDIA in AudioPlaybackConfiguration polling: CODA's own single-deck,
            // dual-deck crossfade (configs.size >= 2), and fade-out AudioTracks all use USAGE_MEDIA
            // without a public UID/sessionId filter; external USAGE_MEDIA apps are caught via AudioFocusRequest.
            if (usage == AudioAttributes.USAGE_MEDIA) {
                return@mapIndexedNotNull null
            }

            val isSysNotif = usage == AudioAttributes.USAGE_NOTIFICATION ||
                usage == AudioAttributes.USAGE_NOTIFICATION_RINGTONE ||
                usage == AudioAttributes.USAGE_NOTIFICATION_EVENT ||
                usage == AudioAttributes.USAGE_ASSISTANCE_SONIFICATION ||
                usage == AudioAttributes.USAGE_ALARM

            val usageKey = usageToCategoryKey(usage)
            val label = usageToDisplayName(usage)

            ExternalAudioObservation(
                sessionId = "android_${usageKey}_$idx",
                label = label,
                categoryKey = usageKey,
                peakLevel = 1.0f, // Android API does not expose external peak meters; active state fallback
                isActive = true,
                isSystemNotification = isSysNotif,
            )
        }
        evaluateObservations(observations)
    }

    private fun applyDecision(decision: SmartPlaybackStateMachine.PlaybackDecision) {
        when (decision) {
            SmartPlaybackStateMachine.PlaybackDecision.None -> Unit
            is SmartPlaybackStateMachine.PlaybackDecision.PauseMusic -> {
                resumeJob?.cancel()
                resumeJob = null
                callbackScope.launch {
                    onAutoPauseRequested?.invoke(decision.reason, decision.appName)
                }
            }
            is SmartPlaybackStateMachine.PlaybackDecision.StartResumeTimer -> {
                resumeJob?.cancel()
                resumeJob = scope.launch {
                    var remaining = decision.delayMs
                    while (remaining > 0L && isActive) {
                        publishStatus()
                        val step = minOf(200L, remaining)
                        delay(step)
                        remaining -= step
                    }
                    if (isActive) {
                        val fired = synchronized(stateLock) {
                            if (permanentFocusLoss) {
                                SmartPlaybackStateMachine.PlaybackDecision.CancelResumeTimer
                            } else {
                                stateMachine.handleResumeTimerFired(lastExternalActive)
                            }
                        }
                        applyDecision(fired)
                        publishStatus()
                    }
                }
            }
            SmartPlaybackStateMachine.PlaybackDecision.ResumeMusic -> {
                resumeJob?.cancel()
                resumeJob = null
                val focusGranted = requestAudioFocus()
                if (!focusGranted) {
                    val reverted = synchronized(stateLock) {
                        if (stateMachine.stateKind() == SmartPlaybackStateMachine.StateKind.PLAYING_NORMALLY) {
                            stateMachine.handleExternalAudioStarted(
                                appName = "External Audio Focus",
                                enabled = true,
                                autoPause = true,
                            )
                        }
                        snapshotStatusLocked()
                    }
                    _status.value = reverted
                    return
                }
                callbackScope.launch {
                    onAutoResumeRequested?.invoke()
                }
            }
            SmartPlaybackStateMachine.PlaybackDecision.CancelResumeTimer -> {
                resumeJob?.cancel()
                resumeJob = null
            }
        }
    }

    private fun startPollingLoop() {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive) {
                val (monitoring, hasSessions, snapshotObservations) = synchronized(stateLock) {
                    Triple(
                        isMonitoring,
                        trackedSessions.isNotEmpty(),
                        trackedSessions.values.map { it.observation },
                    )
                }
                if (!monitoring) break
                val interval = if (hasSessions) 150L else 500L
                delay(interval)
                val manager = audioManager
                if (manager != null) {
                    runCatching {
                        evaluateAndroidPlaybackConfigs(manager.activePlaybackConfigurations)
                    }
                } else if (hasSessions) {
                    evaluateObservations(snapshotObservations)
                }
            }
        }
    }

    private fun publishStatus(sessions: List<AudioSessionInfo>? = null) {
        val snapshot = synchronized(stateLock) {
            snapshotStatusLocked(sessions ?: _status.value.activeSessions)
        }
        _status.value = snapshot
    }

    private fun snapshotStatusLocked(
        sessions: List<AudioSessionInfo> = _status.value.activeSessions,
    ): SmartPlaybackStatus {
        return SmartPlaybackStatus(
            enabled = settings.enabled,
            isMonitoring = isMonitoring,
            isExternalAudioActive = lastExternalActive,
            currentState = stateMachine.stateKind().label,
            isPausedByExternalAudio = stateMachine.isPausedByExternalAudio(),
            interruptingApp = stateMachine.interruptingApp(),
            resumeCountdownMs = stateMachine.resumeCountdownMs(),
            userOverrideActive = stateMachine.userOverrideActive,
            activeSessions = sessions,
        )
    }

    companion object {
        const val MIN_SAFE_DURATION_MS = 800L
        const val SILENCE_HANGOVER_MS = 600L

        fun isCategoryExcluded(
            categoryKey: String,
            displayName: String,
            excludedList: List<String>,
        ): Boolean {
            val lowerKey = categoryKey.lowercase()
            val lowerLabel = displayName.lowercase()
            if (lowerKey in SYSTEM_EXCLUDED_CATEGORIES) return true
            return excludedList.any { raw ->
                val ex = raw.trim().lowercase().removeSuffix(".exe")
                ex.isNotEmpty() && (
                    lowerKey == ex ||
                        lowerLabel == ex ||
                        lowerKey.contains(ex) ||
                        lowerLabel.contains(ex)
                    )
            }
        }

        private val SYSTEM_EXCLUDED_CATEGORIES = setOf(
            "notification",
            "sonification",
            "ringtone",
            "alarm",
            "system",
        )

        fun usageToCategoryKey(usage: Int): String = when (usage) {
            AudioAttributes.USAGE_VOICE_COMMUNICATION,
            AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING,
            -> "voice_call"
            AudioAttributes.USAGE_GAME -> "game"
            AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE -> "navigation"
            AudioAttributes.USAGE_ASSISTANT -> "assistant"
            AudioAttributes.USAGE_MEDIA -> "media"
            AudioAttributes.USAGE_NOTIFICATION,
            AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
            AudioAttributes.USAGE_NOTIFICATION_EVENT,
            -> "notification"
            AudioAttributes.USAGE_ALARM -> "alarm"
            AudioAttributes.USAGE_ASSISTANCE_SONIFICATION -> "sonification"
            else -> "external_audio"
        }

        fun usageToDisplayName(usage: Int): String = when (usage) {
            AudioAttributes.USAGE_VOICE_COMMUNICATION,
            AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING,
            -> "Voice Call"
            AudioAttributes.USAGE_GAME -> "Game Audio"
            AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE -> "Navigation"
            AudioAttributes.USAGE_ASSISTANT -> "Voice Assistant"
            AudioAttributes.USAGE_MEDIA -> "External Media"
            AudioAttributes.USAGE_NOTIFICATION -> "Notification"
            AudioAttributes.USAGE_ALARM -> "Alarm"
            else -> "External Audio"
        }
    }
}
