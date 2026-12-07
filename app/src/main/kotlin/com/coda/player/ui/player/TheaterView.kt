package com.coda.player.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.coda.player.core.audio.timer.SleepTimerController
import com.coda.player.core.model.ListenTogetherReactionItem
import com.coda.player.core.model.ListenTogetherRole
import com.coda.player.core.model.ListenTogetherUiState
import com.coda.player.core.model.LyricsDocument
import com.coda.player.core.model.PlaybackUiState
import com.coda.player.core.model.QueueUiState
import com.coda.player.core.model.RepeatMode as CodaRepeatMode
import com.coda.player.core.model.Track
import com.coda.player.core.model.VisualizerFrame
import com.coda.player.core.ui.components.AnimatedHeart
import com.coda.player.core.ui.palette.ExtractedArtworkPalette
import com.coda.player.core.ui.theme.FluidArtworkGlassBackdrop
import com.coda.player.core.ui.theme.LocalCodaColors
import com.coda.player.core.ui.theme.codaLiquidGlassSurface
import com.coda.player.core.ui.theme.codaSheetContainerColor
import com.coda.player.viewmodel.PlayerViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToLong

private enum class TheaterRightTab {
    LYRICS,
    UP_NEXT,
}

@Composable
fun TheaterView(
    viewModel: PlayerViewModel = hiltViewModel(),
    onClose: () -> Unit,
    onLocateTrack: ((Track) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val queueState by viewModel.queueState.collectAsStateWithLifecycle()
    val lyricsDocument by viewModel.lyricsDocument.collectAsStateWithLifecycle()
    val lyricsLoading by viewModel.lyricsLoading.collectAsStateWithLifecycle()
    val useSynthesizedWordTimings by viewModel.useSynthesizedWordTimings.collectAsStateWithLifecycle()
    val likedIds by viewModel.likedIds.collectAsStateWithLifecycle()
    val artworkPalette by viewModel.artworkPalette.collectAsStateWithLifecycle()
    val sleepPreset by viewModel.sleepTimerPreset.collectAsStateWithLifecycle()
    val sleepRemainingMs by viewModel.sleepTimerRemainingMs.collectAsStateWithLifecycle()
    val listenTogetherState by viewModel.listenTogetherState.collectAsStateWithLifecycle()
    val floatingReactions = remember { mutableStateListOf<ListenTogetherReactionItem>() }
    val context = LocalContext.current

    LaunchedEffect(viewModel) {
        viewModel.listenTogetherReactionEvents.collect { reaction ->
            floatingReactions.add(reaction)
            if (floatingReactions.size > 4) {
                floatingReactions.removeAt(0)
            }
            launch {
                delay(4_200L)
                floatingReactions.removeAll { it.id == reaction.id }
            }
        }
    }

    var showEqualizerSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showListenTogetherSheet by remember { mutableStateOf(false) }

    val currentTrack = playbackState.currentTrack
    val isLiked = currentTrack != null && currentTrack.id in likedIds

    TheaterViewContent(
        playbackState = playbackState,
        queueState = queueState,
        lyricsDocument = lyricsDocument,
        lyricsLoading = lyricsLoading,
        useSynthesizedWordTimings = useSynthesizedWordTimings,
        isLiked = isLiked,
        artworkPalette = artworkPalette,
        onClose = onClose,
        onToggleLike = { viewModel.toggleCurrentTrackLike() },
        onTogglePlayPause = { viewModel.togglePlayPause() },
        onPrevious = { viewModel.previous() },
        onNext = { viewModel.next() },
        onSeekTo = { viewModel.seekTo(it) },
        onSeekSeconds = { viewModel.seekToSeconds(it) },
        onToggleShuffle = { viewModel.toggleShuffle() },
        onCycleRepeat = { viewModel.cycleRepeat() },
        onPlayQueueTrack = { viewModel.playQueueTrack(it) },
        onPlayContextTrack = { track ->
            viewModel.playTrack(track, queueState.contextQueue)
        },
        onSetPlaybackSpeed = { viewModel.setPlaybackSpeed(it) },
        onShareTrack = { track -> CodaShareHelper.shareTrack(context, track) },
        onLocateTrack = onLocateTrack,
        sleepTimerPreset = sleepPreset,
        sleepTimerRemainingMs = sleepRemainingMs,
        onSelectSleepTimer = { viewModel.setSleepTimer(it) },
        onOpenEqualizer = { showEqualizerSheet = true },
        onOpenQueue = { showQueueSheet = true },
        listenTogetherState = listenTogetherState,
        floatingReactions = floatingReactions,
        onSendListenTogetherReaction = { emoji -> viewModel.sendListenTogetherReaction(emoji) },
        onVoteListenTogetherSkip = { viewModel.voteListenTogetherSkip() },
        onOpenListenTogether = { showListenTogetherSheet = true },
        modifier = modifier,
    )

    EqualizerModal(
        isOpen = showEqualizerSheet,
        onDismiss = { showEqualizerSheet = false },
        viewModel = viewModel,
    )

    QueueDrawer(
        isOpen = showQueueSheet,
        onDismiss = { showQueueSheet = false },
        viewModel = viewModel,
    )

    ListenTogetherModalSheet(
        isOpen = showListenTogetherSheet,
        onDismiss = { showListenTogetherSheet = false },
        viewModel = viewModel,
    )
}

@Suppress("UNUSED_PARAMETER")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TheaterViewContent(
    playbackState: PlaybackUiState,
    queueState: QueueUiState,
    visualizerFrame: VisualizerFrame = VisualizerFrame(),
    bassEnergy: Float = 0f,
    lyricsDocument: LyricsDocument?,
    lyricsLoading: Boolean,
    useSynthesizedWordTimings: Boolean,
    isLiked: Boolean,
    artworkPalette: ExtractedArtworkPalette,
    onClose: () -> Unit,
    onToggleLike: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekSeconds: (Double) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onPlayQueueTrack: (Int) -> Unit,
    onPlayContextTrack: (Track) -> Unit,
    onSetPlaybackSpeed: (Float) -> Unit = {},
    onShareTrack: (Track) -> Unit = {},
    onLocateTrack: ((Track) -> Unit)? = null,
    sleepTimerPreset: Int? = null,
    sleepTimerRemainingMs: Long? = null,
    onSelectSleepTimer: (Int?) -> Unit = {},
    onOpenEqualizer: () -> Unit = {},
    onOpenQueue: () -> Unit = {},
    listenTogetherState: ListenTogetherUiState = ListenTogetherUiState(),
    floatingReactions: List<ListenTogetherReactionItem> = emptyList(),
    onSendListenTogetherReaction: (String) -> Unit = {},
    onVoteListenTogetherSkip: () -> Unit = {},
    onOpenListenTogether: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = LocalCodaColors.current
    val currentTrack = playbackState.currentTrack
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()

    var showInlineLyrics by remember { mutableStateOf(false) }
    var wideRightTab by remember { mutableStateOf(TheaterRightTab.LYRICS) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showSleepSheet by remember { mutableStateOf(false) }
    var showActionsSheet by remember { mutableStateOf(false) }

    val animatedTint by animateColorAsState(
        targetValue = artworkPalette.accent,
        animationSpec = tween(durationMillis = 550),
        label = "nowPlayingGradientTint",
    )

    val dismissThresholdPx = with(density) { 140.dp.toPx() }
    val rubberMaxUpPx = with(density) { 42.dp.toPx() }
    val dismissOffsetAnim = remember { Animatable(0f) }
    val velocityTracker = remember { VelocityTracker() }
    val latestOnClose by rememberUpdatedState(onClose)

    val upcomingContext = remember(currentTrack?.id, queueState.contextQueue) {
        if (currentTrack == null || queueState.contextQueue.isEmpty()) {
            emptyList()
        } else {
            val idx = queueState.contextQueue.indexOfFirst { it.id == currentTrack.id }
            if (idx >= 0) {
                queueState.contextQueue.drop(idx + 1).take(24)
            } else {
                queueState.contextQueue.take(24)
            }
        }
    }

    // Outer stationary Box owns vertical drag pointerInput so translationY does not oscillate touch coordinates
    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = {
                        velocityTracker.resetTracking()
                        coroutineScope.launch { dismissOffsetAnim.stop() }
                    },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        val raw = dismissOffsetAnim.value + dragAmount
                        val next = if (raw < 0f) {
                            // Progressive upward rubber-band
                            val over = -raw
                            -((over * rubberMaxUpPx * 0.5f) / (rubberMaxUpPx + 0.5f * over))
                        } else {
                            raw
                        }
                        coroutineScope.launch { dismissOffsetAnim.snapTo(next) }
                    },
                    onDragEnd = {
                        val velocityY = velocityTracker.calculateVelocity().y
                        val projected = dismissOffsetAnim.value + (velocityY / 1000f) * 0.16f * 1000f
                        val shouldDismiss = dismissOffsetAnim.value >= dismissThresholdPx ||
                            (velocityY > 650f && projected >= dismissThresholdPx)

                        coroutineScope.launch {
                            if (shouldDismiss) {
                                dismissOffsetAnim.animateTo(
                                    targetValue = dismissThresholdPx * 4.5f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMedium,
                                    ),
                                    initialVelocity = velocityY.coerceAtLeast(0f),
                                )
                                latestOnClose()
                            } else {
                                dismissOffsetAnim.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMediumLow,
                                    ),
                                    initialVelocity = velocityY,
                                )
                            }
                        }
                    },
                    onDragCancel = {
                        coroutineScope.launch {
                            dismissOffsetAnim.animateTo(
                                targetValue = 0f,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMediumLow,
                                ),
                            )
                        }
                    },
                )
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = dismissOffsetAnim.value
                    alpha = (1f - (dismissOffsetAnim.value / (dismissThresholdPx * 3.0f))).coerceIn(0.6f, 1f)
                },
        ) {
            FluidArtworkGlassBackdrop(
                paletteColors = artworkPalette.colors,
                accentColor = animatedTint,
                luminance = artworkPalette.luminance,
                appearance = colors.appearance,
                reduceEffects = colors.reduceEffects,
                blurRadius = if (showInlineLyrics) 58.dp else 44.dp,
                extraLyricsDim = showInlineLyrics,
                modifier = Modifier.matchParentSize(),
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(horizontal = 20.dp),
            ) {
            // Centered Drag Pill + Top Bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.24f)),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Dismiss Now Playing",
                            tint = CodaMinimalTextPrimary,
                            modifier = Modifier.size(28.dp),
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = if (showInlineLyrics) "LYRICS" else "NOW PLAYING",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 1.2.sp,
                            ),
                            color = CodaMinimalTextSecondary,
                            maxLines = 1,
                        )
                        val sourceLabel = currentTrack?.album?.takeIf { it.isNotBlank() }
                        if (sourceLabel != null) {
                            Text(
                                text = sourceLabel,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = CodaMinimalTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (listenTogetherState.isActive) {
                            Spacer(Modifier.height(4.dp))
                            ListenTogetherStatusPill(
                                state = listenTogetherState,
                                onClick = onOpenListenTogether,
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onOpenListenTogether,
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Podcasts,
                                contentDescription = "Listen Together",
                                tint = if (listenTogetherState.isActive) colors.accent else CodaMinimalTextSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(
                            onClick = { showActionsSheet = true },
                            enabled = currentTrack != null,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "Track actions",
                                tint = if (currentTrack != null) CodaMinimalTextPrimary else CodaMinimalTextMuted,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }

            // Responsive Body
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                val isWide = maxWidth >= 760.dp

                if (isWide) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(32.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(0.46f)
                                .fillMaxHeight(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentAlignment = Alignment.Center,
                            ) {
                                NowPlayingArtworkStage(
                                    track = currentTrack,
                                    isPlaying = playbackState.isPlaying,
                                    accentColor = animatedTint,
                                    modifier = Modifier
                                        .fillMaxHeight(0.88f)
                                        .aspectRatio(1f),
                                )
                                if (listenTogetherState.isActive) {
                                    ListenTogetherArtworkOverlay(
                                        state = listenTogetherState,
                                        floatingReactions = floatingReactions,
                                        accentColor = colors.accent,
                                        onSendReaction = onSendListenTogetherReaction,
                                        onVoteSkip = onVoteListenTogetherSkip,
                                        modifier = Modifier.align(Alignment.BottomCenter),
                                    )
                                }
                            }

                            NowPlayingControlsColumn(
                                track = currentTrack,
                                playbackState = playbackState,
                                isLiked = isLiked,
                                showInlineLyrics = wideRightTab == TheaterRightTab.LYRICS,
                                queueCount = queueState.userQueue.size,
                                sleepTimerPreset = sleepTimerPreset,
                                sleepTimerRemainingMs = sleepTimerRemainingMs,
                                accentColor = colors.accent,
                                onToggleLike = onToggleLike,
                                onLocateTrack = onLocateTrack,
                                onSeekTo = onSeekTo,
                                onToggleShuffle = onToggleShuffle,
                                onPrevious = onPrevious,
                                onTogglePlayPause = onTogglePlayPause,
                                onNext = onNext,
                                onCycleRepeat = onCycleRepeat,
                                onOpenSpeed = { showSpeedSheet = true },
                                onOpenEqualizer = onOpenEqualizer,
                                onToggleLyrics = {
                                    wideRightTab = if (wideRightTab == TheaterRightTab.LYRICS) {
                                        TheaterRightTab.UP_NEXT
                                    } else {
                                        TheaterRightTab.LYRICS
                                    }
                                },
                                onOpenQueue = onOpenQueue,
                                onOpenSleepTimer = { showSleepSheet = true },
                            )
                        }

                        Column(
                            modifier = Modifier
                                .weight(0.54f)
                                .fillMaxHeight(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .padding(bottom = 10.dp)
                                    .codaLiquidGlassSurface(
                                        shape = CircleShape,
                                        elevated = false,
                                        enableRefraction = false,
                                    )
                                    .padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                TheaterRightTogglePill(
                                    label = "Lyrics",
                                    selected = wideRightTab == TheaterRightTab.LYRICS,
                                    onClick = { wideRightTab = TheaterRightTab.LYRICS },
                                )
                                TheaterRightTogglePill(
                                    label = "Up Next",
                                    selected = wideRightTab == TheaterRightTab.UP_NEXT,
                                    onClick = { wideRightTab = TheaterRightTab.UP_NEXT },
                                )
                            }

                            TheaterRightPane(
                                rightTab = wideRightTab,
                                lyricsDocument = lyricsDocument,
                                lyricsLoading = lyricsLoading,
                                positionMs = playbackState.positionMs,
                                useSynthesizedWordTimings = useSynthesizedWordTimings,
                                userQueue = queueState.userQueue,
                                upcomingContext = upcomingContext,
                                onSeekSeconds = onSeekSeconds,
                                onPlayQueueTrack = onPlayQueueTrack,
                                onPlayContextTrack = onPlayContextTrack,
                            )
                        }
                    }
                } else {
                    // Phone Portrait Now Playing
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(bottom = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        // Artwork OR Full Inline Lyrics
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            AnimatedContent(
                                targetState = showInlineLyrics,
                                transitionSpec = {
                                    (fadeIn(tween(220)) + scaleIn(initialScale = 0.96f))
                                        .togetherWith(fadeOut(tween(160)) + scaleOut(targetScale = 0.96f))
                                },
                                label = "theaterArtworkLyricsToggle",
                            ) { lyricsOpen ->
                                if (lyricsOpen) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .then(
                                                if (colors.isAuraGlass) {
                                                    Modifier
                                                        .codaLiquidGlassSurface(
                                                            shape = RoundedCornerShape(18.dp),
                                                            elevated = false,
                                                            tintColor = animatedTint,
                                                            enableRefraction = false,
                                                        )
                                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                                } else {
                                                    Modifier
                                                },
                                            ),
                                    ) {
                                        SyncedLyricsView(
                                            lyricsDocument = lyricsDocument,
                                            isLoading = lyricsLoading,
                                            positionMs = playbackState.positionMs,
                                            useSynthesizedWordTimings = useSynthesizedWordTimings,
                                            onSeekSeconds = onSeekSeconds,
                                            edgeFadeColor = Color.Transparent,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .widthIn(max = 360.dp)
                                            .fillMaxWidth(0.92f)
                                            .aspectRatio(1f),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        NowPlayingArtworkStage(
                                            track = currentTrack,
                                            isPlaying = playbackState.isPlaying,
                                            accentColor = animatedTint,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                        if (listenTogetherState.isActive) {
                                            ListenTogetherArtworkOverlay(
                                                state = listenTogetherState,
                                                floatingReactions = floatingReactions,
                                                accentColor = colors.accent,
                                                onSendReaction = onSendListenTogetherReaction,
                                                onVoteSkip = onVoteListenTogetherSkip,
                                                modifier = Modifier.align(Alignment.BottomCenter),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        NowPlayingControlsColumn(
                            track = currentTrack,
                            playbackState = playbackState,
                            isLiked = isLiked,
                            showInlineLyrics = showInlineLyrics,
                            queueCount = queueState.userQueue.size,
                            sleepTimerPreset = sleepTimerPreset,
                            sleepTimerRemainingMs = sleepTimerRemainingMs,
                            accentColor = colors.accent,
                            onToggleLike = onToggleLike,
                            onLocateTrack = onLocateTrack,
                            onSeekTo = onSeekTo,
                            onToggleShuffle = onToggleShuffle,
                            onPrevious = onPrevious,
                            onTogglePlayPause = onTogglePlayPause,
                            onNext = onNext,
                            onCycleRepeat = onCycleRepeat,
                            onOpenSpeed = { showSpeedSheet = true },
                            onOpenEqualizer = onOpenEqualizer,
                            onToggleLyrics = { showInlineLyrics = !showInlineLyrics },
                            onOpenQueue = onOpenQueue,
                            onOpenSleepTimer = { showSleepSheet = true },
                        )
                    }
                }
            }
            }
        }
    }

    // Track Overflow Actions Bottom Sheet ([⋮])
    if (showActionsSheet && currentTrack != null) {
        val actionsSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showActionsSheet = false },
            sheetState = actionsSheetState,
            containerColor = codaSheetContainerColor(colors),
            contentColor = CodaMinimalTextPrimary,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            dragHandle = {
                BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.24f))
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TrackArtwork(
                        coverArt = currentTrack.coverArt,
                        title = currentTrack.title,
                        artist = currentTrack.artist,
                        cornerRadius = 8.dp,
                        iconSize = 20.dp,
                        modifier = Modifier.size(48.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentTrack.title,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = CodaMinimalTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = currentTrack.artist,
                            style = MaterialTheme.typography.bodyMedium,
                            color = CodaMinimalTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                TheaterActionSheetRow(
                    icon = Icons.Rounded.Podcasts,
                    label = "Listen Together",
                    trailing = if (listenTogetherState.isActive) formatListenTogetherPillLabel(listenTogetherState) else "Off",
                    onClick = {
                        showActionsSheet = false
                        onOpenListenTogether()
                    },
                )
                TheaterActionSheetRow(
                    icon = Icons.Rounded.Share,
                    label = "Share Track",
                    trailing = null,
                    onClick = {
                        showActionsSheet = false
                        onShareTrack(currentTrack)
                    },
                )
                val sleepSummary = when {
                    playbackState.sleepTimerEndOfTrack || sleepTimerPreset == SleepTimerController.END_OF_TRACK -> "End of track"
                    sleepTimerRemainingMs != null -> formatCountdownDetailed(sleepTimerRemainingMs)
                    sleepTimerPreset != null -> "${sleepTimerPreset}m"
                    else -> "Off"
                }
                TheaterActionSheetRow(
                    icon = Icons.Rounded.Bedtime,
                    label = "Sleep Timer",
                    trailing = sleepSummary,
                    onClick = {
                        showActionsSheet = false
                        showSleepSheet = true
                    },
                )
                val speedSummary = formatPlaybackSpeedLabel(playbackState.playbackSpeed)
                TheaterActionSheetRow(
                    icon = Icons.Rounded.Speed,
                    label = "Playback Speed",
                    trailing = speedSummary,
                    onClick = {
                        showActionsSheet = false
                        showSpeedSheet = true
                    },
                )
            }
        }
    }

    // Playback Speed Sheet
    if (showSpeedSheet) {
        val speedSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showSpeedSheet = false },
            sheetState = speedSheetState,
            containerColor = codaSheetContainerColor(colors),
            contentColor = CodaMinimalTextPrimary,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            dragHandle = {
                BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.24f))
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
            ) {
                PlaybackTuningControls(
                    playbackSpeed = playbackState.playbackSpeed,
                    onPlaybackSpeedChange = onSetPlaybackSpeed,
                )
            }
        }
    }

    // Native Material 3 Sleep Timer Sheet
    SleepTimerSheet(
        isOpen = showSleepSheet,
        sleepTimerPreset = sleepTimerPreset,
        sleepTimerRemainingMs = sleepTimerRemainingMs,
        endOfTrack = playbackState.sleepTimerEndOfTrack,
        onSelectSleepTimer = onSelectSleepTimer,
        onDismiss = { showSleepSheet = false },
    )
}

@Composable
private fun NowPlayingArtworkStage(
    track: Track?,
    isPlaying: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val artScale by animateFloatAsState(
        targetValue = if (isPlaying) 1.0f else 0.94f,
        animationSpec = spring(
            dampingRatio = 0.85f,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "artworkPlayScale",
    )

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = artScale
                scaleY = artScale
            }
            .drawBehind {
                val glowAlpha = if (isPlaying) 0.24f else 0.12f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = glowAlpha),
                            accentColor.copy(alpha = glowAlpha * 0.35f),
                            Color.Transparent,
                        ),
                        center = center,
                        radius = size.maxDimension * 0.65f,
                    ),
                    radius = size.maxDimension * 0.65f,
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        TrackArtwork(
            coverArt = track?.coverArt,
            title = track?.title ?: "CODA",
            artist = track?.artist ?: "",
            cornerRadius = 16.dp,
            iconSize = 64.dp,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun NowPlayingControlsColumn(
    track: Track?,
    playbackState: PlaybackUiState,
    isLiked: Boolean,
    showInlineLyrics: Boolean,
    queueCount: Int,
    sleepTimerPreset: Int?,
    sleepTimerRemainingMs: Long?,
    accentColor: Color,
    onToggleLike: () -> Unit,
    onLocateTrack: ((Track) -> Unit)?,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onPrevious: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onCycleRepeat: () -> Unit,
    onOpenSpeed: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onToggleLyrics: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenSleepTimer: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (track != null) {
            // Track Info + Heart Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.3).sp,
                            lineHeight = 28.sp,
                        ),
                        color = CodaMinimalTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                        ),
                        color = CodaMinimalTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = onLocateTrack != null) {
                                onLocateTrack?.invoke(track)
                            },
                    )
                }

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
                        size = 24.dp,
                        activeColor = accentColor,
                        inactiveColor = CodaMinimalTextSecondary,
                    )
                }
            }

            // Minimal Interactive Scrubber (3dp -> 6dp on drag + tabular timestamps)
            MinimalProgressScrubber(
                positionMs = playbackState.positionMs,
                durationMs = playbackState.durationMs,
                onSeekTo = onSeekTo,
            )

            // Bold Transport Row: [Shuffle] · [Prev] · [64dp White Circle Play/Pause] · [Next] · [Repeat]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onToggleShuffle),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = "Shuffle",
                        tint = if (playbackState.isShuffle) accentColor else CodaMinimalTextSecondary,
                        modifier = Modifier.size(22.dp),
                    )
                    if (playbackState.isShuffle) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .offset(y = (-6).dp)
                                .size(4.dp)
                                .clip(CircleShape)
                                .background(accentColor),
                        )
                    }
                }

                PressableTransportButton(
                    icon = Icons.Rounded.SkipPrevious,
                    contentDescription = "Previous",
                    onClick = onPrevious,
                )

                WhiteCirclePlayButton(
                    isPlaying = playbackState.isPlaying,
                    onClick = onTogglePlayPause,
                )

                PressableTransportButton(
                    icon = Icons.Rounded.SkipNext,
                    contentDescription = "Next",
                    onClick = onNext,
                )

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onCycleRepeat),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (playbackState.repeatMode == CodaRepeatMode.ONE) {
                            Icons.Rounded.RepeatOne
                        } else {
                            Icons.Rounded.Repeat
                        },
                        contentDescription = "Repeat",
                        tint = if (playbackState.repeatMode != CodaRepeatMode.OFF) {
                            accentColor
                        } else {
                            CodaMinimalTextSecondary
                        },
                        modifier = Modifier.size(22.dp),
                    )
                    if (playbackState.repeatMode == CodaRepeatMode.ALL) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .offset(y = (-6).dp)
                                .size(4.dp)
                                .clip(CircleShape)
                                .background(accentColor),
                        )
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Play a track to open Now Playing",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CodaMinimalTextMuted,
                    textAlign = TextAlign.Center,
                )
            }
        }

        // Quiet Bottom Utility Strip (5 clean 48dp touch targets)
        val speedActive = abs(playbackState.playbackSpeed - 1.0f) > 0.02f
        val sleepActive = sleepTimerPreset != null || playbackState.sleepTimerEndOfTrack
        val sleepBadge = if (sleepActive) {
            formatCountdownBadge(
                remainingMs = sleepTimerRemainingMs,
                endOfTrack = playbackState.sleepTimerEndOfTrack ||
                    sleepTimerPreset == SleepTimerController.END_OF_TRACK,
            )
        } else {
            ""
        }

        val colors = LocalCodaColors.current
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (colors.isAuraGlass) {
                        Modifier
                            .codaLiquidGlassSurface(
                                shape = CircleShape,
                                elevated = false,
                                tintColor = colors.songAccent,
                            )
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    } else {
                        Modifier
                    },
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 1. Speed
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onOpenSpeed)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = formatPlaybackSpeedLabel(playbackState.playbackSpeed),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = if (speedActive) accentColor else CodaMinimalTextSecondary,
                )
            }

            // 2. Equalizer
            IconButton(
                onClick = onOpenEqualizer,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = "Equalizer",
                    tint = CodaMinimalTextSecondary,
                    modifier = Modifier.size(21.dp),
                )
            }

            // 3. Lyrics
            IconButton(
                onClick = onToggleLyrics,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lyrics,
                    contentDescription = "Lyrics",
                    tint = if (showInlineLyrics) accentColor else CodaMinimalTextSecondary,
                    modifier = Modifier.size(21.dp),
                )
            }

            // 4. Queue
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onOpenQueue),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                    contentDescription = "Queue",
                    tint = CodaMinimalTextSecondary,
                    modifier = Modifier.size(21.dp),
                )
                if (queueCount > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 9.dp, end = 8.dp)
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(accentColor),
                    )
                }
            }

            // 5. Sleep Timer
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onOpenSleepTimer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Bedtime,
                    contentDescription = "Sleep Timer",
                    tint = if (sleepActive) accentColor else CodaMinimalTextSecondary,
                    modifier = Modifier.size(21.dp),
                )
                if (sleepBadge.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 5.dp, end = 4.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = sleepBadge,
                            color = Color.Black,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 9.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PressableTransportButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.90f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "transportScale",
    )

    Box(
        modifier = Modifier
            .size(48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = CodaMinimalTextPrimary,
            modifier = Modifier.size(36.dp),
        )
    }
}

@Composable
private fun WhiteCirclePlayButton(
    isPlaying: Boolean,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.93f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "whitePlayScale",
    )

    Box(
        modifier = Modifier
            .size(64.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(CodaMinimalTextPrimary)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                contentDescription = if (isPlaying) "Pause" else "Play"
            },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = isPlaying,
            transitionSpec = {
                (fadeIn(tween(130)) + scaleIn(initialScale = 0.90f))
                    .togetherWith(fadeOut(tween(90)) + scaleOut(targetScale = 0.90f))
            },
            label = "whiteCirclePlayGlyph",
        ) { playing ->
            Icon(
                imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = CodaMinimalBg,
                modifier = Modifier.size(34.dp),
            )
        }
    }
}

/**
 * Clean minimal interactive scrubber (3dp track expanding to 6dp while dragging)
 * paired with tabular timestamps. Also exposed via [WaveProgressSlider] for signature compatibility.
 */
@Composable
fun MinimalProgressScrubber(
    positionMs: Long,
    durationMs: Long,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var widthPx by remember { mutableFloatStateOf(1f) }
    var dragRatio by remember { mutableStateOf<Float?>(null) }
    val isDragging = dragRatio != null

    val baseRatio = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val activeRatio = dragRatio ?: baseRatio
    val displayMs = if (dragRatio != null && durationMs > 0L) {
        (dragRatio!! * durationMs).roundToLong()
    } else {
        positionMs
    }

    val trackHeightDp by animateFloatAsState(
        targetValue = if (isDragging) 6f else 3f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "scrubberHeight",
    )
    val thumbRadiusDp by animateFloatAsState(
        targetValue = if (isDragging) 7.5f else 5.5f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "scrubberThumb",
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .pointerInput(durationMs) {
                    if (durationMs <= 0L) return@pointerInput
                    detectTapGestures { offset ->
                        val padX = 6.dp.toPx()
                        val usable = (widthPx - padX * 2f).coerceAtLeast(1f)
                        val ratio = ((offset.x - padX) / usable).coerceIn(0f, 1f)
                        onSeekTo((ratio * durationMs).roundToLong())
                    }
                }
                .pointerInput(durationMs) {
                    if (durationMs <= 0L) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            val padX = 6.dp.toPx()
                            val usable = (widthPx - padX * 2f).coerceAtLeast(1f)
                            dragRatio = ((offset.x - padX) / usable).coerceIn(0f, 1f)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val padX = 6.dp.toPx()
                            val usable = (widthPx - padX * 2f).coerceAtLeast(1f)
                            dragRatio = ((change.position.x - padX) / usable).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            dragRatio?.let { r ->
                                onSeekTo((r * durationMs).roundToLong())
                            }
                            dragRatio = null
                        },
                        onDragCancel = {
                            dragRatio = null
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                widthPx = size.width
                val padX = 6.dp.toPx()
                val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
                val trackH = trackHeightDp.dp.toPx()
                val trackTop = (size.height - trackH) * 0.5f
                val corner = CornerRadius(trackH * 0.5f, trackH * 0.5f)
                val fillW = (usableW * activeRatio.coerceIn(0f, 1f)).coerceAtLeast(0f)

                drawRoundRect(
                    color = Color.White.copy(alpha = 0.22f),
                    topLeft = Offset(padX, trackTop),
                    size = Size(usableW, trackH),
                    cornerRadius = corner,
                )

                if (fillW > 0f) {
                    drawRoundRect(
                        color = CodaMinimalTextPrimary,
                        topLeft = Offset(padX, trackTop),
                        size = Size(fillW, trackH),
                        cornerRadius = corner,
                    )
                }

                drawCircle(
                    color = CodaMinimalTextPrimary,
                    radius = thumbRadiusDp.dp.toPx(),
                    center = Offset((padX + fillW).coerceIn(padX, padX + usableW), size.height * 0.5f),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatDurationMs(displayMs),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 12.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = CodaMinimalTextSecondary,
            )
            Text(
                text = "-${formatDurationMs((durationMs - displayMs).coerceAtLeast(0L))}",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 12.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = CodaMinimalTextSecondary,
            )
        }
    }
}

@Suppress("UNUSED_PARAMETER")
@Composable
fun WaveProgressSlider(
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    visualizerFrame: VisualizerFrame = VisualizerFrame(),
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    MinimalProgressScrubber(
        positionMs = positionMs,
        durationMs = durationMs,
        onSeekTo = onSeekTo,
        modifier = modifier,
    )
}

@Composable
private fun TheaterActionSheetRow(
    icon: ImageVector,
    label: String,
    trailing: String?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = CodaMinimalTextSecondary,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            color = CodaMinimalTextPrimary,
            modifier = Modifier.weight(1f),
        )
        if (!trailing.isNullOrBlank()) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                color = CodaMinimalTextSecondary,
            )
        }
    }
}

@Composable
private fun TheaterRightTogglePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalCodaColors.current
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) CodaMinimalElevatedBg else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (selected) colors.accent else CodaMinimalTextSecondary,
        )
    }
}

@Composable
private fun TheaterRightPane(
    rightTab: TheaterRightTab,
    lyricsDocument: LyricsDocument?,
    lyricsLoading: Boolean,
    positionMs: Long,
    useSynthesizedWordTimings: Boolean,
    userQueue: List<Track>,
    upcomingContext: List<Track>,
    onSeekSeconds: (Double) -> Unit,
    onPlayQueueTrack: (Int) -> Unit,
    onPlayContextTrack: (Track) -> Unit,
) {
    val colors = LocalCodaColors.current
    when (rightTab) {
        TheaterRightTab.LYRICS -> {
            SyncedLyricsView(
                lyricsDocument = lyricsDocument,
                isLoading = lyricsLoading,
                positionMs = positionMs,
                useSynthesizedWordTimings = useSynthesizedWordTimings,
                onSeekSeconds = onSeekSeconds,
                edgeFadeColor = Color.Transparent,
                modifier = Modifier.fillMaxSize(),
            )
        }

        TheaterRightTab.UP_NEXT -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (userQueue.isNotEmpty()) {
                    item(key = "hdr_queued", contentType = "section_header") {
                        Text(
                            text = "QUEUED NEXT (${userQueue.size})",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = colors.accent,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                        )
                    }
                    itemsIndexed(
                        items = userQueue,
                        key = { idx, t -> t.queueId ?: "${t.id}_$idx" },
                        contentType = { _, _ -> "queue_track" },
                    ) { idx, track ->
                        TheaterQueueRow(
                            track = track,
                            indexLabel = "${idx + 1}",
                            highlighted = true,
                            accentColor = colors.accent,
                            onClick = { onPlayQueueTrack(idx) },
                        )
                    }
                    item(key = "spacer_queued", contentType = "spacer") {
                        Spacer(Modifier.height(8.dp))
                    }
                }

                item(key = "hdr_context", contentType = "section_header") {
                    Text(
                        text = "UP NEXT",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = CodaMinimalTextMuted,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }

                if (upcomingContext.isEmpty()) {
                    item(key = "empty_context", contentType = "empty_state") {
                        Text(
                            text = "No upcoming tracks.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = CodaMinimalTextMuted,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 16.dp),
                        )
                    }
                } else {
                    itemsIndexed(
                        items = upcomingContext,
                        key = { idx, t -> "ctx_${t.id}_$idx" },
                        contentType = { _, _ -> "context_track" },
                    ) { _, track ->
                        TheaterQueueRow(
                            track = track,
                            indexLabel = null,
                            highlighted = false,
                            accentColor = colors.accent,
                            onClick = { onPlayContextTrack(track) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TheaterQueueRow(
    track: Track,
    indexLabel: String?,
    highlighted: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (highlighted) CodaMinimalCardBg else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (indexLabel != null) {
            Text(
                text = indexLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = accentColor,
                modifier = Modifier.width(18.dp),
            )
        }
        TrackArtwork(
            coverArt = track.coverArt,
            title = track.title,
            artist = track.artist,
            cornerRadius = 8.dp,
            iconSize = 16.dp,
            modifier = Modifier.size(40.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = CodaMinimalTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = track.artist,
                style = MaterialTheme.typography.labelSmall,
                color = CodaMinimalTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = track.durationStr,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = CodaMinimalTextMuted,
        )
    }
}

@Composable
private fun ListenTogetherArtworkOverlay(
    state: ListenTogetherUiState,
    floatingReactions: List<ListenTogetherReactionItem>,
    accentColor: Color,
    onSendReaction: (String) -> Unit,
    onVoteSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AnimatedVisibility(
            visible = floatingReactions.isNotEmpty(),
            enter = fadeIn(tween(180)) + slideInVertically { it / 2 },
            exit = fadeOut(tween(240)) + slideOutVertically { -it / 3 },
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                floatingReactions.takeLast(3).forEach { reaction ->
                    val label = if (reaction.message.isNotBlank()) {
                        "${reaction.emoji} ${reaction.displayName}: ${reaction.message}"
                    } else {
                        "${reaction.emoji} ${reaction.displayName}"
                    }
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .codaLiquidGlassSurface(
                                shape = CircleShape,
                                elevated = true,
                                tintColor = accentColor,
                                enableRefraction = false,
                            )
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = CodaMinimalTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .clip(CircleShape)
                .codaLiquidGlassSurface(
                    shape = CircleShape,
                    elevated = true,
                    enableRefraction = false,
                )
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf("🔥", "❤️", "👏", "🎵").forEach { emoji ->
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { onSendReaction(emoji) }
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                ) {
                    Text(text = emoji, fontSize = 15.sp)
                }
            }
            if (state.role == ListenTogetherRole.GUEST) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (state.hasVotedSkip) accentColor.copy(alpha = 0.24f) else Color.Transparent,
                        )
                        .clickable(onClick = onVoteSkip)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "Skip ${state.skipVotes.size}/${state.requiredSkipVotes}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = if (state.hasVotedSkip) accentColor else CodaMinimalTextPrimary,
                    )
                }
            }
        }
    }
}
