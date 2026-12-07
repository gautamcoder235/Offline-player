package com.coda.player.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.coda.player.core.model.QueueUiState
import com.coda.player.core.model.Track
import com.coda.player.core.ui.components.AnimatedEqualizerBars
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.LocalCodaColors
import com.coda.player.core.ui.theme.codaGlassCardColor
import com.coda.player.core.ui.theme.codaLiquidGlassSurface
import com.coda.player.core.ui.theme.codaSheetContainerColor
import com.coda.player.viewmodel.PlayerViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueDrawer(
    isOpen: Boolean,
    onDismiss: () -> Unit,
    viewModel: PlayerViewModel = hiltViewModel(),
) {
    if (!isOpen) return
    val queueState by viewModel.queueState.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val listenTogetherState by viewModel.listenTogetherState.collectAsStateWithLifecycle()
    val colors = LocalCodaColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = codaSheetContainerColor(colors),
        contentColor = CodaMinimalTextPrimary,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.24f))
        },
    ) {
        QueueDrawerContent(
            queueState = queueState,
            isPlaying = playbackState.isPlaying,
            isListenTogetherActive = listenTogetherState.isActive,
            onPlayQueueTrack = { viewModel.playQueueTrack(it) },
            onPlayContextTrack = { track ->
                viewModel.playTrack(track, queueState.contextQueue)
            },
            onAddToQueue = { track -> viewModel.enqueueAdd(listOf(track)) },
            onAddToRoomQueue = { track -> viewModel.addTrackToRoomQueue(track) },
            onReorderQueue = { from, to -> viewModel.reorderUserQueue(from, to) },
            onRemoveFromQueue = { queueId -> viewModel.removeFromQueue(queueId) },
            onClearQueue = { viewModel.clearUserQueue() },
            onDismiss = onDismiss,
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.84f),
        )
    }
}

@Composable
fun QueueDrawerContent(
    queueState: QueueUiState,
    isPlaying: Boolean,
    isListenTogetherActive: Boolean = false,
    onPlayQueueTrack: (Int) -> Unit,
    onPlayContextTrack: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAddToRoomQueue: (Track) -> Unit = {},
    onReorderQueue: (Int, Int) -> Unit,
    onRemoveFromQueue: (String) -> Unit,
    onClearQueue: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCodaColors.current
    val currentTrack = queueState.currentTrack
    val userQueue = queueState.userQueue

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

    var draggingIndex by remember { mutableIntStateOf(-1) }
    var draggingQueueItemId by remember { mutableStateOf<String?>(null) }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    val currentUserQueue by rememberUpdatedState(userQueue)
    val rowHeightPx = with(LocalDensity.current) { 64.dp.toPx() }
    val accentColor = colors.accent

    Column(
        modifier = modifier
            .navigationBarsPadding()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Sheet Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Play Queue",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = CodaMinimalTextPrimary,
                )
                if (userQueue.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .codaLiquidGlassSurface(
                                shape = CircleShape,
                                enableRefraction = false,
                            )
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = userQueue.size.toString(),
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = CodaMinimalTextSecondary,
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (userQueue.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .codaLiquidGlassSurface(
                                shape = CircleShape,
                                elevated = true,
                                enableRefraction = false,
                            )
                            .clickable(onClick = onClearQueue)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Clear",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = CodaMinimalTextSecondary,
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close queue",
                        tint = CodaMinimalTextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        // Now Playing Header Card
        if (currentTrack != null) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "NOW PLAYING",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.8.sp,
                    ),
                    color = CodaMinimalTextMuted,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .codaLiquidGlassSurface(
                            shape = RoundedCornerShape(14.dp),
                            elevated = true,
                            tintColor = accentColor,
                        )
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TrackArtwork(
                        coverArt = currentTrack.coverArt,
                        title = currentTrack.title,
                        artist = currentTrack.artist,
                        cornerRadius = 8.dp,
                        iconSize = 18.dp,
                        modifier = Modifier.size(44.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentTrack.title,
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = CodaMinimalTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = currentTrack.artist,
                            style = MaterialTheme.typography.bodyMedium,
                            color = accentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    AnimatedEqualizerBars(isPlaying = isPlaying, barColor = accentColor)
                }
            }
        }

        // Scrollable Queue + Next From Playlist
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item(key = "hdr_user_queue", contentType = "section_header") {
                Text(
                    text = "NEXT IN QUEUE",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.8.sp,
                    ),
                    color = CodaMinimalTextMuted,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }

            if (userQueue.isEmpty()) {
                item(key = "empty_user_queue", contentType = "empty_state") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(CodaMinimalCardBg.copy(alpha = 0.65f))
                            .border(0.5.dp, CodaMinimalHairline, RoundedCornerShape(14.dp))
                            .padding(horizontal = 16.dp, vertical = 20.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Queue is empty",
                            style = MaterialTheme.typography.bodyMedium,
                            color = CodaMinimalTextMuted,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                itemsIndexed(
                    items = userQueue,
                    key = { idx, t -> t.queueId ?: "${t.id}_$idx" },
                    contentType = { _, _ -> "queue_track" },
                ) { idx, track ->
                    val queueItemId = track.queueId ?: "${track.id}_$idx"
                    val isDragging = draggingQueueItemId == queueItemId || draggingIndex == idx

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 60.dp)
                            .zIndex(if (isDragging) 1f else 0f)
                            .graphicsLayer {
                                translationY = if (isDragging) dragOffsetPx else 0f
                                scaleX = if (isDragging) 1.02f else 1f
                                scaleY = if (isDragging) 1.02f else 1f
                            }
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (isDragging) codaGlassCardColor(colors, elevated = true) else codaGlassCardColor(colors),
                            )
                            .border(
                                0.5.dp,
                                if (isDragging) accentColor.copy(alpha = 0.45f) else colors.borderSubtle,
                                RoundedCornerShape(12.dp),
                            )
                            .clickable { onPlayQueueTrack(idx) }
                            .padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .pointerInput(queueItemId) {
                                    detectVerticalDragGestures(
                                        onDragStart = {
                                            val startIdx = currentUserQueue.indexOfFirst { item ->
                                                (item.queueId ?: item.id) == queueItemId ||
                                                    track.queueId == null && item === track
                                            }
                                            if (startIdx >= 0) {
                                                draggingIndex = startIdx
                                                draggingQueueItemId = queueItemId
                                                dragOffsetPx = 0f
                                            }
                                        },
                                        onVerticalDrag = { change, dragAmount ->
                                            change.consume()
                                            val queue = currentUserQueue
                                            val activeIdx = draggingQueueItemId?.let { activeId ->
                                                queue.indexOfFirst { (it.queueId ?: it.id) == activeId }
                                            }?.takeIf { it >= 0 } ?: draggingIndex
                                            if (activeIdx < 0 || queue.isEmpty()) {
                                                return@detectVerticalDragGestures
                                            }
                                            draggingIndex = activeIdx
                                            dragOffsetPx += dragAmount
                                            val deltaSteps = (dragOffsetPx / rowHeightPx).toInt()
                                            if (deltaSteps != 0) {
                                                val target = (activeIdx + deltaSteps)
                                                    .coerceIn(0, queue.lastIndex)
                                                if (target != activeIdx) {
                                                    onReorderQueue(activeIdx, target)
                                                    dragOffsetPx -= (target - activeIdx) * rowHeightPx
                                                    draggingIndex = target
                                                }
                                            }
                                        },
                                        onDragEnd = {
                                            draggingIndex = -1
                                            draggingQueueItemId = null
                                            dragOffsetPx = 0f
                                        },
                                        onDragCancel = {
                                            draggingIndex = -1
                                            draggingQueueItemId = null
                                            dragOffsetPx = 0f
                                        },
                                    )
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DragHandle,
                                contentDescription = "Drag to reorder",
                                tint = if (isDragging) accentColor else CodaMinimalTextMuted,
                                modifier = Modifier.size(18.dp),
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
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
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

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (idx > 0) {
                                IconButton(
                                    onClick = { onReorderQueue(idx, idx - 1) },
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowUp,
                                        contentDescription = "Move up",
                                        tint = CodaMinimalTextSecondary,
                                        modifier = Modifier.size(17.dp),
                                    )
                                }
                            }

                            if (idx < userQueue.lastIndex) {
                                IconButton(
                                    onClick = { onReorderQueue(idx, idx + 1) },
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = "Move down",
                                        tint = CodaMinimalTextSecondary,
                                        modifier = Modifier.size(17.dp),
                                    )
                                }
                            }

                            IconButton(
                                onClick = { onRemoveFromQueue(track.queueId ?: track.id) },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Remove from queue",
                                    tint = CodaPalette.Danger,
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (upcomingContext.isNotEmpty()) {
                item(key = "divider_context", contentType = "section_header") {
                    Text(
                        text = "NEXT FROM PLAYLIST",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.8.sp,
                        ),
                        color = CodaMinimalTextMuted,
                        modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
                    )
                }

                itemsIndexed(
                    items = upcomingContext,
                    key = { idx, t -> "ctx_q_${t.id}_$idx" },
                    contentType = { _, _ -> "context_track" },
                ) { _, track ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 58.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onPlayContextTrack(track) }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TrackArtwork(
                            coverArt = track.coverArt,
                            title = track.title,
                            artist = track.artist,
                            cornerRadius = 8.dp,
                            iconSize = 16.dp,
                            modifier = Modifier.size(42.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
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
                        if (isListenTogetherActive) {
                            IconButton(
                                onClick = { onAddToRoomQueue(track) },
                                modifier = Modifier.size(38.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Podcasts,
                                    contentDescription = "Add to room queue",
                                    tint = accentColor,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        IconButton(
                            onClick = { onAddToQueue(track) },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                contentDescription = "Add to queue",
                                tint = CodaMinimalTextSecondary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
