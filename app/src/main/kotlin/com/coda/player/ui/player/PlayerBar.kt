package com.coda.player.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.coda.player.core.model.ListenTogetherUiState
import com.coda.player.core.model.PlaybackUiState
import com.coda.player.core.model.SmartPlaybackStatus
import com.coda.player.core.model.Track
import com.coda.player.core.ui.components.AnimatedHeart
import com.coda.player.core.ui.theme.LocalCodaColors
import com.coda.player.core.ui.theme.codaLiquidGlassSurface
import com.coda.player.viewmodel.PlayerViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs

@Immutable
private data class PlayerBarTrackSnapshot(
    val currentTrack: Track? = null,
    val isPlaying: Boolean = false,
)

@Composable
fun PlayerBar(
    viewModel: PlayerViewModel = hiltViewModel(),
    onOpenTheater: () -> Unit,
    onLocateTrack: (Track) -> Unit = {},
    onToggleQueue: () -> Unit = {},
    onOpenEqualizer: () -> Unit = {},
    onOpenLyrics: (() -> Unit)? = null,
    onOpenListenTogether: (() -> Unit)? = null,
    isQueueOpen: Boolean = false,
    isLyricsOpen: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var localListenTogetherOpen by remember { mutableStateOf(false) }
    val trackSnapshotFlow = remember(viewModel) {
        viewModel.playbackState
            .map { PlayerBarTrackSnapshot(currentTrack = it.currentTrack, isPlaying = it.isPlaying) }
            .distinctUntilChanged()
    }
    val initialTrackSnapshot = remember(viewModel) {
        val current = viewModel.playbackState.value
        PlayerBarTrackSnapshot(currentTrack = current.currentTrack, isPlaying = current.isPlaying)
    }
    val trackSnapshot by trackSnapshotFlow.collectAsStateWithLifecycle(initialValue = initialTrackSnapshot)

    val progressFlow = remember(viewModel) {
        viewModel.playbackState
            .map { state ->
                val dur = state.durationMs.coerceAtLeast(0L)
                if (dur > 0L) (state.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f
            }
            .distinctUntilChanged()
    }
    val initialProgress = remember(viewModel) {
        val state = viewModel.playbackState.value
        val dur = state.durationMs.coerceAtLeast(0L)
        if (dur > 0L) (state.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f
    }
    val progressState = progressFlow.collectAsStateWithLifecycle(initialValue = initialProgress)

    val queueCountFlow = remember(viewModel) {
        viewModel.queueState.map { it.userQueue.size }.distinctUntilChanged()
    }
    val queueCount by queueCountFlow.collectAsStateWithLifecycle(
        initialValue = viewModel.queueState.value.userQueue.size,
    )
    val likedIds by viewModel.likedIds.collectAsStateWithLifecycle()
    val smartStatus by viewModel.smartPlaybackStatus.collectAsStateWithLifecycle()
    val sleepPreset by viewModel.sleepTimerPreset.collectAsStateWithLifecycle()
    val sleepRemainingMs by viewModel.sleepTimerRemainingMs.collectAsStateWithLifecycle()
    val listenTogetherState by viewModel.listenTogetherState.collectAsStateWithLifecycle()

    val currentTrack = trackSnapshot.currentTrack
    val isLiked = currentTrack != null && currentTrack.id in likedIds
    val trackPlaybackState = remember(trackSnapshot) {
        PlaybackUiState(
            currentTrack = trackSnapshot.currentTrack,
            isPlaying = trackSnapshot.isPlaying,
        )
    }
    val onToggleLike = remember(viewModel) { { viewModel.toggleCurrentTrackLike() } }
    val onTogglePlayPause = remember(viewModel) { { viewModel.togglePlayPause() } }
    val onPrevious = remember(viewModel) { { viewModel.previous() } }
    val onNext = remember(viewModel) { { viewModel.next() } }
    val onSeekTo = remember(viewModel) { { pos: Long -> viewModel.seekTo(pos) } }
    val onToggleShuffle = remember(viewModel) { { viewModel.toggleShuffle() } }
    val onCycleRepeat = remember(viewModel) { { viewModel.cycleRepeat() } }
    val onSelectSleepTimer = remember(viewModel) { { min: Int? -> viewModel.setSleepTimer(min) } }
    val progressProvider = remember(progressState) { { progressState.value } }
    val openListenTogetherCallback = remember(onOpenListenTogether) {
        onOpenListenTogether ?: { localListenTogetherOpen = true }
    }

    PlayerBarContent(
        playbackState = trackPlaybackState,
        queueCount = queueCount,
        isLiked = isLiked,
        smartPlaybackStatus = smartStatus,
        sleepTimerPreset = sleepPreset,
        sleepTimerRemainingMs = sleepRemainingMs,
        listenTogetherState = listenTogetherState,
        isQueueOpen = isQueueOpen,
        isLyricsOpen = isLyricsOpen,
        onOpenTheater = onOpenTheater,
        onLocateTrack = onLocateTrack,
        onToggleLike = onToggleLike,
        onTogglePlayPause = onTogglePlayPause,
        onPrevious = onPrevious,
        onNext = onNext,
        onSeekTo = onSeekTo,
        onToggleShuffle = onToggleShuffle,
        onCycleRepeat = onCycleRepeat,
        onToggleQueue = onToggleQueue,
        onOpenEqualizer = onOpenEqualizer,
        onOpenLyrics = onOpenLyrics,
        onSelectSleepTimer = onSelectSleepTimer,
        onOpenListenTogether = openListenTogetherCallback,
        progressProvider = progressProvider,
        modifier = modifier,
    )

    if (onOpenListenTogether == null) {
        ListenTogetherModalSheet(
            isOpen = localListenTogetherOpen,
            onDismiss = { localListenTogetherOpen = false },
            viewModel = viewModel,
        )
    }
}

@Suppress("UNUSED_PARAMETER")
@Composable
fun PlayerBarContent(
    playbackState: PlaybackUiState,
    queueCount: Int = 0,
    isLiked: Boolean,
    bassEnergy: Float = 0f,
    smartPlaybackStatus: SmartPlaybackStatus = SmartPlaybackStatus(),
    sleepTimerPreset: Int? = null,
    sleepTimerRemainingMs: Long? = null,
    listenTogetherState: ListenTogetherUiState = ListenTogetherUiState(),
    isQueueOpen: Boolean = false,
    isLyricsOpen: Boolean = false,
    onOpenTheater: () -> Unit,
    onLocateTrack: (Track) -> Unit = {},
    onToggleLike: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeekTo: (Long) -> Unit = {},
    onToggleShuffle: () -> Unit = {},
    onCycleRepeat: () -> Unit = {},
    onToggleQueue: () -> Unit = {},
    onOpenEqualizer: () -> Unit = {},
    onOpenLyrics: (() -> Unit)? = null,
    onSelectSleepTimer: (Int?) -> Unit = {},
    onOpenListenTogether: () -> Unit = {},
    progressProvider: (() -> Float)? = null,
    modifier: Modifier = Modifier,
) {
    val currentTrack = playbackState.currentTrack ?: return
    val colors = LocalCodaColors.current
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current

    val durationMs = playbackState.durationMs.coerceAtLeast(0L)
    val liveFraction = if (durationMs > 0L) {
        (playbackState.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val swipeThresholdPx = with(density) { 56.dp.toPx() }
    val maxNudgePx = with(density) { 88.dp.toPx() }
    val swipeOffsetAnim = remember { Animatable(0f) }
    val velocityTracker = remember { VelocityTracker() }

    val latestOnNext by rememberUpdatedState(onNext)
    val latestOnPrevious by rememberUpdatedState(onPrevious)
    val latestFraction by rememberUpdatedState(liveFraction)

    val playInteractionSource = remember { MutableInteractionSource() }
    val isPlayPressed by playInteractionSource.collectIsPressedAsState()
    val playPressScale by animateFloatAsState(
        targetValue = if (isPlayPressed) 0.94f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "miniPlayPressScale",
    )

    val pillShape = RoundedCornerShape(14.dp)
    val accentColor = colors.accent

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AnimatedVisibility(
            visible = listenTogetherState.isActive,
            enter = fadeIn(tween(180)) + slideInVertically { it / 3 },
            exit = fadeOut(tween(140)) + slideOutVertically { it / 3 },
        ) {
            ListenTogetherStatusPill(
                state = listenTogetherState,
                onClick = onOpenListenTogether,
            )
        }

        // Minimal Smart Playback Status Pill when interrupted by external audio
        AnimatedVisibility(
            visible = smartPlaybackStatus.isPausedByExternalAudio,
            enter = fadeIn(tween(180)) + slideInVertically { it / 3 },
            exit = fadeOut(tween(140)) + slideOutVertically { it / 3 },
        ) {
            val countdownMs = smartPlaybackStatus.resumeCountdownMs
            val statusLabel = if (countdownMs != null && countdownMs > 0L) {
                "Resuming in ${"%.1f".format(countdownMs / 1000f)}s"
            } else {
                "Paused for ${smartPlaybackStatus.interruptingApp ?: "External Audio"}"
            }
            Row(
                modifier = Modifier
                    .codaLiquidGlassSurface(
                        shape = CircleShape,
                        elevated = true,
                        tintColor = accentColor,
                    )
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(accentColor),
                )
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = accentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Resume",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        textDecoration = TextDecoration.Underline,
                    ),
                    color = CodaMinimalTextPrimary,
                    modifier = Modifier.clickable(onClick = onTogglePlayPause),
                )
            }
        }

        // Sleek floating rounded mobile mini-player pill
        // Outer stationary Box owns pointerInput so horizontal translation does not oscillate touch coords
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(currentTrack.id) {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            velocityTracker.resetTracking()
                            coroutineScope.launch { swipeOffsetAnim.stop() }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            val rawTarget = swipeOffsetAnim.value + dragAmount
                            // Progressive rubber-band resistance beyond threshold
                            val damped = if (abs(rawTarget) <= swipeThresholdPx) {
                                rawTarget
                            } else {
                                val sign = if (rawTarget >= 0f) 1f else -1f
                                val over = abs(rawTarget) - swipeThresholdPx
                                val extra = (over * maxNudgePx * 0.55f) / (maxNudgePx + 0.55f * over)
                                sign * (swipeThresholdPx + extra)
                            }
                            coroutineScope.launch { swipeOffsetAnim.snapTo(damped) }
                        },
                        onDragEnd = {
                            val velocityX = velocityTracker.calculateVelocity().x
                            val projected = swipeOffsetAnim.value + (velocityX / 1000f) * 0.14f * 1000f
                            val triggeredNext =
                                swipeOffsetAnim.value <= -swipeThresholdPx || projected <= -(swipeThresholdPx * 1.35f)
                            val triggeredPrev =
                                swipeOffsetAnim.value >= swipeThresholdPx || projected >= (swipeThresholdPx * 1.35f)

                            when {
                                triggeredNext -> latestOnNext()
                                triggeredPrev -> latestOnPrevious()
                            }

                            coroutineScope.launch {
                                swipeOffsetAnim.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(
                                        dampingRatio = if (triggeredNext || triggeredPrev) 0.82f else 1.0f,
                                        stiffness = Spring.StiffnessMediumLow,
                                    ),
                                    initialVelocity = velocityX * 0.2f,
                                )
                            }
                        },
                        onDragCancel = {
                            coroutineScope.launch {
                                swipeOffsetAnim.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(
                                        dampingRatio = 1.0f,
                                        stiffness = Spring.StiffnessMedium,
                                    ),
                                )
                            }
                        },
                    )
                },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .graphicsLayer {
                        translationX = swipeOffsetAnim.value
                    }
                    .codaLiquidGlassSurface(
                        shape = pillShape,
                        elevated = true,
                        tintColor = colors.songAccent,
                    )
                    .clickable(onClick = onOpenTheater)
                    .drawBehind {
                        val barHeightPx = 2.dp.toPx()
                        val y = size.height - barHeightPx
                        drawRect(
                            color = Color.White.copy(alpha = 0.10f),
                            topLeft = Offset(0f, y),
                            size = Size(size.width, barHeightPx),
                        )
                        val progressW = (size.width * (progressProvider?.invoke() ?: latestFraction)).coerceIn(0f, size.width)
                        if (progressW > 0f) {
                            drawRect(
                                color = accentColor,
                                topLeft = Offset(0f, y),
                                size = Size(progressW, barHeightPx),
                            )
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 9.dp, end = 4.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TrackArtwork(
                        coverArt = currentTrack.coverArt,
                        title = currentTrack.title,
                        artist = currentTrack.artist,
                        cornerRadius = 8.dp,
                        iconSize = 20.dp,
                        modifier = Modifier.size(44.dp),
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = currentTrack.title,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                lineHeight = 18.sp,
                            ),
                            color = CodaMinimalTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = currentTrack.artist,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                            ),
                            color = CodaMinimalTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    // Only 2 clean 48dp touch buttons: Like + Play/Pause
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable(
                                    role = Role.Checkbox,
                                    onClick = onToggleLike,
                                )
                                .semantics {
                                    contentDescription = if (isLiked) "Unlike" else "Like"
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            AnimatedHeart(
                                isLiked = isLiked,
                                onToggle = null,
                                size = 20.dp,
                                activeColor = accentColor,
                                inactiveColor = CodaMinimalTextSecondary,
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .graphicsLayer {
                                    scaleX = playPressScale
                                    scaleY = playPressScale
                                }
                                .clip(CircleShape)
                                .clickable(
                                    interactionSource = playInteractionSource,
                                    indication = null,
                                    role = Role.Button,
                                    onClick = onTogglePlayPause,
                                )
                                .semantics {
                                    contentDescription = if (playbackState.isPlaying) "Pause" else "Play"
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            AnimatedContent(
                                targetState = playbackState.isPlaying,
                                transitionSpec = {
                                    (fadeIn(tween(140)) + scaleIn(initialScale = 0.90f))
                                        .togetherWith(fadeOut(tween(100)) + scaleOut(targetScale = 0.90f))
                                },
                                label = "miniPlayerPlayPause",
                            ) { playing ->
                                Icon(
                                    imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = CodaMinimalTextPrimary,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
