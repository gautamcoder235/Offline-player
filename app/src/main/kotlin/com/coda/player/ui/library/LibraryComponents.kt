package com.coda.player.ui.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.coda.player.core.library.LyricsSearchEngine
import com.coda.player.core.model.Track
import com.coda.player.core.ui.components.AnimatedEqualizerBars
import com.coda.player.core.ui.components.TrackArtPlaceholder
import com.coda.player.core.ui.components.getTrackColor
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.LocalCodaColors
import com.coda.player.viewmodel.LibrarySortField
import com.coda.player.viewmodel.LibraryViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.File

val LocalShellHandlesToastsAndConsent = staticCompositionLocalOf { false }

@Immutable
internal data class PlaybackTrackStatus(
    val trackId: String? = null,
    val isPlaying: Boolean = false,
)

/**
 * Observes only the active track ID and play/pause state so list/grid screens
 * do not recompose on 200ms position progress ticks.
 */
@Composable
internal fun rememberPlaybackTrackStatus(viewModel: LibraryViewModel): PlaybackTrackStatus {
    val statusFlow = remember(viewModel) {
        viewModel.playbackState
            .map { PlaybackTrackStatus(trackId = it.currentTrack?.id, isPlaying = it.isPlaying) }
            .distinctUntilChanged()
    }
    val initialStatus = remember(viewModel) {
        val current = viewModel.playbackState.value
        PlaybackTrackStatus(trackId = current.currentTrack?.id, isPlaying = current.isPlaying)
    }
    val status by statusFlow.collectAsStateWithLifecycle(initialValue = initialStatus)
    return status
}

@Composable
fun CodaCoverArt(
    coverArt: String?,
    title: String,
    artist: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = CodaPalette.RadiusMd,
    iconSize: Dp = 20.dp,
    tintOverride: Color? = null,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val model: Any? = remember(coverArt) {
        coverArt?.takeIf { it.isNotBlank() }?.let { raw ->
            if (raw.startsWith("http", ignoreCase = true) ||
                raw.startsWith("content://", ignoreCase = true) ||
                raw.startsWith("file://", ignoreCase = true)
            ) {
                raw
            } else {
                File(raw)
            }
        }
    }

    if (model == null) {
        TrackArtPlaceholder(
            title = title,
            artist = artist,
            modifier = modifier,
            cornerRadius = cornerRadius,
            iconSize = iconSize,
            tintOverride = tintOverride,
        )
    } else {
        val trackColor = remember(title, artist) { getTrackColor(title, artist) }
        Box(
            modifier = modifier
                .clip(shape)
                .background(tintOverride?.copy(alpha = 0.16f) ?: trackColor.bg)
                .border(0.5.dp, CodaPalette.BorderSubtle, shape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Album,
                contentDescription = null,
                tint = tintOverride ?: trackColor.text,
                modifier = Modifier.size(iconSize),
            )
            AsyncImage(
                model = model,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
fun CodaMosaicCoverArt(
    coverArt: String?,
    trackCovers: List<String>,
    title: String,
    subtitle: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = CodaPalette.RadiusLg,
    iconSize: Dp = 36.dp,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val distinctCovers = remember(trackCovers) { trackCovers.distinct().take(4) }

    when {
        !coverArt.isNullOrBlank() -> {
            CodaCoverArt(
                coverArt = coverArt,
                title = title,
                artist = subtitle,
                modifier = modifier,
                cornerRadius = cornerRadius,
                iconSize = iconSize,
                tintOverride = accentColor,
            )
        }
        distinctCovers.size >= 4 -> {
            Column(
                modifier = modifier
                    .clip(shape)
                    .border(0.5.dp, CodaPalette.BorderSubtle, shape),
            ) {
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    CodaCoverArt(
                        coverArt = distinctCovers[0],
                        title = title,
                        artist = subtitle,
                        modifier = Modifier.weight(1f).fillMaxSize(),
                        cornerRadius = 0.dp,
                        iconSize = 14.dp,
                    )
                    CodaCoverArt(
                        coverArt = distinctCovers[1],
                        title = title,
                        artist = subtitle,
                        modifier = Modifier.weight(1f).fillMaxSize(),
                        cornerRadius = 0.dp,
                        iconSize = 14.dp,
                    )
                }
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    CodaCoverArt(
                        coverArt = distinctCovers[2],
                        title = title,
                        artist = subtitle,
                        modifier = Modifier.weight(1f).fillMaxSize(),
                        cornerRadius = 0.dp,
                        iconSize = 14.dp,
                    )
                    CodaCoverArt(
                        coverArt = distinctCovers[3],
                        title = title,
                        artist = subtitle,
                        modifier = Modifier.weight(1f).fillMaxSize(),
                        cornerRadius = 0.dp,
                        iconSize = 14.dp,
                    )
                }
            }
        }
        distinctCovers.isNotEmpty() -> {
            CodaCoverArt(
                coverArt = distinctCovers.first(),
                title = title,
                artist = subtitle,
                modifier = modifier,
                cornerRadius = cornerRadius,
                iconSize = iconSize,
                tintOverride = accentColor,
            )
        }
        else -> {
            Box(
                modifier = modifier
                    .clip(shape)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                accentColor.copy(alpha = 0.20f),
                                CodaPalette.BgSurface,
                            ),
                        ),
                    )
                    .border(0.5.dp, CodaPalette.BorderSubtle, shape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(iconSize),
                )
            }
        }
    }
}

/**
 * Minimal mobile action bar placed above track lists: shows track count + duration and quiet
 * Sort pill on the left, and Shuffle + Play emerald pills on the right (or selection controls
 * when multi-select is active).
 */
@Composable
fun TrackListActionBar(
    trackCount: Int,
    durationSummary: String,
    sortField: LibrarySortField,
    sortAscending: Boolean,
    isPlayingCollection: Boolean,
    showPlayActions: Boolean,
    selectedCount: Int,
    allSelected: Boolean,
    onSelectAllClick: () -> Unit,
    onClearSelectionClick: () -> Unit,
    onSortFieldSelect: (LibrarySortField) -> Unit,
    onShuffleClick: () -> Unit,
    onPlayClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCodaColors.current
    var sortMenuExpanded by remember { mutableStateOf(false) }

    val countSummary = remember(trackCount, durationSummary) {
        buildString {
            append("$trackCount ${if (trackCount == 1) "song" else "songs"}")
            if (durationSummary.isNotEmpty()) append(" • $durationSummary")
        }
    }

    if (selectedCount > 0) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "$selectedCount selected",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFeatureSettings = "tnum",
                ),
                color = CodaPalette.TextPrimary,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MinimalQuietPill(
                    label = if (allSelected) "Deselect all" else "Select all",
                    onClick = onSelectAllClick,
                )
                MinimalQuietPill(
                    label = "Done",
                    highlighted = true,
                    onClick = onClearSelectionClick,
                )
            }
        }
        return
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        if (showPlayActions) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = countSummary,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    color = CodaPalette.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                SortDropdownPill(
                    sortField = sortField,
                    sortAscending = sortAscending,
                    expanded = sortMenuExpanded,
                    onExpandChange = { sortMenuExpanded = it },
                    onSelectField = onSortFieldSelect,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MinimalOutlinedPillButton(
                    icon = Icons.Rounded.Shuffle,
                    label = "Shuffle",
                    onClick = onShuffleClick,
                    enabled = trackCount > 0,
                )
                MinimalPrimaryPillButton(
                    icon = if (isPlayingCollection) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    label = if (isPlayingCollection) "Pause" else "Play",
                    accentColor = colors.accent,
                    onClick = onPlayClick,
                    enabled = trackCount > 0,
                )
            }
        } else {
            Text(
                text = countSummary,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFeatureSettings = "tnum",
                ),
                color = CodaPalette.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
            )
            SortDropdownPill(
                sortField = sortField,
                sortAscending = sortAscending,
                expanded = sortMenuExpanded,
                onExpandChange = { sortMenuExpanded = it },
                onSelectField = onSortFieldSelect,
            )
        }
    }
}

@Composable
private fun SortDropdownPill(
    sortField: LibrarySortField,
    sortAscending: Boolean,
    expanded: Boolean,
    onExpandChange: (Boolean) -> Unit,
    onSelectField: (LibrarySortField) -> Unit,
) {
    val colors = LocalCodaColors.current
    val isActive = sortField != LibrarySortField.DEFAULT
    val label = if (!isActive) {
        "Sort"
    } else {
        "${sortField.label} ${if (sortAscending) "↑" else "↓"}"
    }

    Box {
        Row(
            modifier = Modifier
                .defaultMinSize(minHeight = 32.dp)
                .clip(CircleShape)
                .background(if (isActive) colors.accentMuted else CodaPalette.BgSurface)
                .border(
                    width = 0.5.dp,
                    color = if (isActive) colors.accentBorder else CodaPalette.BorderSubtle,
                    shape = CircleShape,
                )
                .clickable { onExpandChange(true) }
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Medium,
                ),
                color = if (isActive) colors.accent else CodaPalette.TextSecondary,
                maxLines = 1,
            )
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = "Sort tracks",
                tint = if (isActive) colors.accent else CodaPalette.TextSecondary,
                modifier = Modifier.size(16.dp),
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandChange(false) },
            containerColor = CodaPalette.BgSurfaceElevated,
        ) {
            LibrarySortField.entries.forEach { field ->
                val selected = field == sortField
                DropdownMenuItem(
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = field.label,
                                color = if (selected) colors.accent else CodaPalette.TextPrimary,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                            if (selected && field != LibrarySortField.DEFAULT) {
                                Icon(
                                    imageVector = if (sortAscending) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                                    contentDescription = if (sortAscending) "Ascending" else "Descending",
                                    tint = colors.accent,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    },
                    onClick = {
                        onSelectField(field)
                        onExpandChange(false)
                    },
                )
            }
        }
    }
}

@Composable
internal fun MinimalQuietPill(
    label: String,
    onClick: () -> Unit,
    highlighted: Boolean = false,
) {
    val colors = LocalCodaColors.current
    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = 36.dp)
            .clip(CircleShape)
            .background(if (highlighted) colors.accentMuted else CodaPalette.BgSurface)
            .border(
                width = 0.5.dp,
                color = if (highlighted) colors.accentBorder else CodaPalette.BorderSubtle,
                shape = CircleShape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = if (highlighted) colors.accent else CodaPalette.TextPrimary,
            maxLines = 1,
        )
    }
}

@Composable
internal fun MinimalPrimaryPillButton(
    icon: ImageVector,
    label: String,
    accentColor: Color,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.97f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "primaryPillScale",
    )
    val contentTint = contrastOnColor(accentColor)

    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.45f
            }
            .defaultMinSize(minHeight = 40.dp)
            .clip(CircleShape)
            .background(accentColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentTint,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = contentTint,
            maxLines = 1,
        )
    }
}

@Composable
internal fun MinimalOutlinedPillButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    iconTint: Color = CodaPalette.TextPrimary,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.97f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "outlinedPillScale",
    )

    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.45f
            }
            .defaultMinSize(minHeight = 40.dp)
            .clip(CircleShape)
            .background(CodaPalette.BgSurface)
            .border(0.5.dp, CodaPalette.BorderElevated, CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = CodaPalette.TextPrimary,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRowItem(
    track: Track,
    index: Int,
    isCurrent: Boolean,
    isPlaying: Boolean,
    @Suppress("UNUSED_PARAMETER")
    isLiked: Boolean,
    isSelected: Boolean,
    inSelectionMode: Boolean,
    isFlashing: Boolean,
    searchQuery: String,
    isAlbumView: Boolean = false,
    isTopTracksView: Boolean = false,
    canReorder: Boolean = false,
    isFirst: Boolean = false,
    isLast: Boolean = false,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleSelect: () -> Unit,
    @Suppress("UNUSED_PARAMETER")
    onToggleLike: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCodaColors.current
    val bgColor by animateColorAsState(
        targetValue = when {
            isFlashing -> colors.accent.copy(alpha = 0.16f)
            isSelected -> colors.accent.copy(alpha = 0.10f)
            else -> Color.Transparent
        },
        animationSpec = tween(200),
        label = "rowBg",
    )

    val showDiscBadge = isAlbumView && (track.discNumber ?: 0) > 1
    val lyricSnippet = remember(track.id, track.lyrics, track.matchingLyricSnippet, searchQuery) {
        track.matchingLyricSnippet
            ?: if (searchQuery.trim().length >= 3 || LyricsSearchEngine.isCjkText(searchQuery)) {
                LyricsSearchEngine.getMatchingLyricSnippet(track.id, track.lyrics, searchQuery)?.snippet
            } else {
                null
            }
    }

    val subtitleText = remember(track.artist, track.album, track.trackNumber, track.stats, index, isAlbumView, isTopTracksView) {
        when {
            isTopTracksView && track.stats != null -> {
                val stats = track.stats!!
                buildString {
                    append("#${index + 1} • ${track.artist}")
                    append(" • ${stats.playCount} ${if (stats.playCount == 1) "play" else "plays"}")
                }
            }
            isTopTracksView -> "#${index + 1} • ${track.artist}"
            isAlbumView -> {
                val trackPrefix = track.trackNumber?.takeIf { it > 0 }?.let { "$it • " } ?: ""
                "$trackPrefix${track.artist}"
            }
            track.album.isNotBlank() -> "${track.artist} • ${track.album}"
            else -> track.artist
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .background(bgColor)
            .combinedClickable(
                onClick = if (inSelectionMode) onToggleSelect else onClick,
                onLongClick = onLongClick,
            )
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedVisibility(
            visible = inSelectionMode,
            enter = fadeIn(tween(150)) + expandHorizontally(tween(150)),
            exit = fadeOut(tween(120)) + shrinkHorizontally(tween(120)),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) colors.accent else Color.Transparent)
                        .border(
                            width = 1.5.dp,
                            color = if (isSelected) colors.accent else CodaPalette.TextMuted,
                            shape = CircleShape,
                        )
                        .clickable(onClick = onToggleSelect),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Selected",
                            tint = Color.Black,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
            }
        }

        // 48.dp rounded-square cover art with subtle active indicator
        Box(
            modifier = Modifier.size(48.dp),
            contentAlignment = Alignment.Center,
        ) {
            CodaCoverArt(
                coverArt = track.coverArt,
                title = track.title,
                artist = track.artist,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = CodaPalette.RadiusMd,
                iconSize = 20.dp,
            )
            if (isCurrent) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(CodaPalette.RadiusMd))
                        .background(Color.Black.copy(alpha = 0.54f)),
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedEqualizerBars(
                        isPlaying = isPlaying,
                        barColor = colors.accent,
                        height = 16.dp,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        // Title + Artist • Album subtitle + optional D# badge / lyric snippet
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 20.sp,
                ),
                color = if (isCurrent) colors.accent else CodaPalette.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (showDiscBadge) {
                    DiscBadge(discNumber = track.discNumber ?: 1)
                }
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    ),
                    color = CodaPalette.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }

            if (!lyricSnippet.isNullOrBlank()) {
                HighlightedLyricPill(
                    snippet = lyricSnippet,
                    query = searchQuery,
                )
            }
        }

        if (canReorder && !inSelectionMode) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { onMoveUp?.invoke() },
                    enabled = !isFirst,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowUp,
                        contentDescription = "Move track up",
                        tint = if (isFirst) CodaPalette.TextMuted.copy(alpha = 0.35f) else CodaPalette.TextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(
                    onClick = { onMoveDown?.invoke() },
                    enabled = !isLast,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Move track down",
                        tint = if (isLast) CodaPalette.TextMuted.copy(alpha = 0.35f) else CodaPalette.TextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        // Single clean 48.dp More button
        IconButton(
            onClick = onMoreClick,
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = "Track options",
                tint = CodaPalette.TextSecondary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun DiscBadge(discNumber: Int) {
    Text(
        text = "D$discNumber",
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        color = CodaPalette.TextSecondary,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(CodaPalette.BgSurfaceElevated)
            .border(0.5.dp, CodaPalette.BorderSubtle, RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

@Composable
fun HighlightedLyricPill(
    snippet: String,
    query: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCodaColors.current
    val ranges = remember(snippet, query) {
        LyricsSearchEngine.findHighlightRanges(snippet, query)
    }
    val annotated = remember(snippet, ranges, colors.accent, colors.accentMuted) {
        buildAnnotatedString {
            var cursor = 0
            for (range in ranges) {
                val start = range.first.coerceIn(0, snippet.length)
                val end = (range.last + 1).coerceIn(start, snippet.length)
                if (start > cursor) {
                    append(snippet.substring(cursor, start))
                }
                if (end > start) {
                    withStyle(
                        SpanStyle(
                            color = colors.accent,
                            fontWeight = FontWeight.Bold,
                            background = colors.accentMuted,
                        ),
                    ) {
                        append(snippet.substring(start, end))
                    }
                }
                cursor = end
            }
            if (cursor < snippet.length) {
                append(snippet.substring(cursor))
            }
        }
    }

    Row(
        modifier = modifier.padding(top = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(colors.accentMuted)
                .border(0.5.dp, colors.accentBorder, RoundedCornerShape(6.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Mic,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(10.dp),
            )
            Text(
                text = "Lyrics",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                color = colors.accent,
            )
        }
        Text(
            text = annotated,
            style = MaterialTheme.typography.labelSmall.copy(fontStyle = FontStyle.Italic),
            color = CodaPalette.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun BatchActionBar(
    selectedCount: Int,
    onPlaySelected: () -> Unit,
    onQueueSelected: () -> Unit,
    onLikeSelected: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDeleteSelected: () -> Unit,
    onClearSelection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCodaColors.current
    AnimatedVisibility(
        visible = selectedCount > 0,
        enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { it / 2 },
        exit = fadeOut(tween(150)) + slideOutVertically(tween(150)) { it / 2 },
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(CodaPalette.BgSurfaceElevated)
                .border(0.5.dp, CodaPalette.BorderElevated, RoundedCornerShape(18.dp))
                .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.accent)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = "$selectedCount",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = Color.Black,
                )
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BatchChipButton(
                    icon = Icons.Rounded.PlayArrow,
                    label = "Play",
                    tint = colors.accent,
                    onClick = onPlaySelected,
                )
                BatchChipButton(
                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                    label = "Queue",
                    tint = CodaPalette.TextPrimary,
                    onClick = onQueueSelected,
                )
                BatchChipButton(
                    icon = Icons.Rounded.Favorite,
                    label = "Like",
                    tint = CodaPalette.Gold,
                    onClick = onLikeSelected,
                )
                BatchChipButton(
                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                    label = "Playlist",
                    tint = CodaPalette.TextPrimary,
                    onClick = onAddToPlaylist,
                )
                BatchChipButton(
                    icon = Icons.Rounded.DeleteOutline,
                    label = "Delete",
                    tint = CodaPalette.Danger,
                    onClick = onDeleteSelected,
                )
            }

            IconButton(
                onClick = onClearSelection,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Clear selection",
                    tint = CodaPalette.TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun BatchChipButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = 36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(CodaPalette.BgSurface)
            .border(0.5.dp, CodaPalette.BorderSubtle, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = tint,
            maxLines = 1,
        )
    }
}

@Composable
fun LibraryEmptyState(
    hasSearchFilter: Boolean,
    isScanning: Boolean,
    onAddFolderClick: (() -> Unit)? = null,
    onScanDeviceClick: (() -> Unit)? = null,
    onClearSearchClick: (() -> Unit)? = null,
    onOpenOnlineSearch: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCodaColors.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(CodaPalette.BgSurface)
                .border(0.5.dp, CodaPalette.BorderElevated, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Album,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(30.dp),
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = if (hasSearchFilter) "No matching tracks" else "Your library is empty",
            style = MaterialTheme.typography.titleLarge,
            color = CodaPalette.TextPrimary,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = if (hasSearchFilter) {
                "Try adjusting your search query or clearing filters."
            } else {
                "Scan your device audio or choose a music folder to start listening."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = CodaPalette.TextSecondary,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(20.dp))

        if (hasSearchFilter) {
            if (onClearSearchClick != null) {
                Button(
                    onClick = onClearSearchClick,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = Color.Black,
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                ) {
                    Text("Clear Search", fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (onScanDeviceClick != null) {
                    Button(
                        onClick = onScanDeviceClick,
                        enabled = !isScanning,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accent,
                            contentColor = Color.Black,
                        ),
                        modifier = Modifier.defaultMinSize(minHeight = 46.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isScanning) "Scanning..." else "Scan Device Audio",
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                if (onAddFolderClick != null) {
                    OutlinedButton(
                        onClick = onAddFolderClick,
                        shape = CircleShape,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = CodaPalette.TextPrimary,
                        ),
                        modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CreateNewFolder,
                            contentDescription = null,
                            tint = CodaPalette.TextSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Add Music Folder")
                    }
                }
                if (onOpenOnlineSearch != null) {
                    TextButton(
                        onClick = onOpenOnlineSearch,
                        modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                    ) {
                        Text(
                            text = "Search Online",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.accent,
                        )
                    }
                }
            }
        }
    }
}
