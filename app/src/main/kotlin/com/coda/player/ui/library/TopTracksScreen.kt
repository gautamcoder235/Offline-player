package com.coda.player.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.coda.player.core.library.AffinityEngine
import com.coda.player.core.model.TopTracksRange
import com.coda.player.core.ui.components.CodaToastHost
import com.coda.player.core.ui.components.rememberCodaToastHostState
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.LocalCodaColors
import com.coda.player.viewmodel.LibraryViewModel

@Composable
fun TopTracksScreen(
    modifier: Modifier = Modifier,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val topTracks by viewModel.topTracks.collectAsStateWithLifecycle()
    val activeRange by viewModel.topTracksRange.collectAsStateWithLifecycle()
    val listeningInsights by viewModel.listeningInsights.collectAsStateWithLifecycle()
    var showInsightsSheet by rememberSaveable { mutableStateOf(false) }
    val playbackStatus = rememberPlaybackTrackStatus(viewModel)
    val colors = LocalCodaColors.current
    val shellHandlesToasts = LocalShellHandlesToastsAndConsent.current
    val toastHostState = rememberCodaToastHostState()

    if (!shellHandlesToasts) {
        LaunchedEffect(viewModel) {
            viewModel.toastEvents.collect { msg ->
                toastHostState.show(msg.title, msg.subtitle, msg.coverArt, msg.durationMs)
            }
        }
    }

    val isPlayingTop = remember(topTracks, playbackStatus) {
        playbackStatus.isPlaying &&
            playbackStatus.trackId != null &&
            topTracks.any { it.id == playbackStatus.trackId }
    }

    val totalListeningSec = remember(topTracks) {
        topTracks.sumOf { it.stats?.totalListenDurationSec ?: 0.0 }
    }
    val totalPlays = remember(topTracks) {
        topTracks.sumOf { it.stats?.playCount ?: it.playCount }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CodaPalette.BgOled),
    ) {
        TrackListContent(
            tracks = topTracks,
            viewModel = viewModel,
            sourcePlaylistId = "top_tracks",
            isTopTracksView = true,
            useViewModelSort = false,
            showPlayActionsInActionBar = false,
            headerContent = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    CodaPalette.Gold.copy(alpha = 0.18f),
                                    CodaPalette.BgOled,
                                ),
                            ),
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        Brush.linearGradient(
                                            colors = listOf(
                                                CodaPalette.Gold.copy(alpha = 0.24f),
                                                CodaPalette.BgSurface,
                                            ),
                                        ),
                                    )
                                    .border(0.5.dp, CodaPalette.BorderSubtle, RoundedCornerShape(14.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LocalFireDepartment,
                                    contentDescription = null,
                                    tint = CodaPalette.Gold,
                                    modifier = Modifier.size(32.dp),
                                )
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "AFFINITY RANKING",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.8.sp,
                                    ),
                                    color = CodaPalette.Gold,
                                )
                                Text(
                                    text = "Top Tracks",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = CodaPalette.TextPrimary,
                                )
                                Text(
                                    text = buildString {
                                        append("${topTracks.size} ranked")
                                        if (totalPlays > 0) append(" • $totalPlays plays")
                                        if (totalListeningSec > 0.0) {
                                            append(" • ${AffinityEngine.formatListeningTime(totalListeningSec)}")
                                        }
                                    },
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = CodaPalette.TextSecondary,
                                )
                            }
                        }

                        // 4 Range Pills
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TopTracksRange.entries.forEach { range ->
                                val selected = range == activeRange
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 34.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) colors.accent else CodaPalette.BgSurface)
                                        .border(
                                            width = 0.5.dp,
                                            color = if (selected) Color.Transparent else CodaPalette.BorderSubtle,
                                            shape = CircleShape,
                                        )
                                        .clickable { viewModel.setTopTracksRange(range) }
                                        .padding(horizontal = 14.dp, vertical = 7.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = range.label,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        ),
                                        color = if (selected) Color.Black else CodaPalette.TextSecondary,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }

                        // Action Row: Play, Shuffle, Queue, Save Playlist
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MinimalPrimaryPillButton(
                                icon = if (isPlayingTop) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                label = if (isPlayingTop) "Pause" else "Play",
                                accentColor = colors.accent,
                                onClick = {
                                    if (isPlayingTop) {
                                        viewModel.togglePlayPause()
                                    } else if (topTracks.isNotEmpty()) {
                                        viewModel.playTrack(topTracks.first(), topTracks, "top_tracks")
                                    }
                                },
                                enabled = topTracks.isNotEmpty(),
                            )

                            MinimalOutlinedPillButton(
                                icon = Icons.Rounded.Shuffle,
                                label = "Shuffle",
                                onClick = { viewModel.playShuffle(topTracks, "top_tracks") },
                                enabled = topTracks.isNotEmpty(),
                            )

                            MinimalOutlinedPillButton(
                                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                                label = "Queue",
                                onClick = { viewModel.enqueueAdd(topTracks) },
                                enabled = topTracks.isNotEmpty(),
                            )

                            if (topTracks.isNotEmpty()) {
                                MinimalOutlinedPillButton(
                                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                    label = "Save Mix",
                                    iconTint = CodaPalette.Gold,
                                    onClick = { viewModel.saveTopTracksAsPlaylist() },
                                )
                            }

                            MinimalOutlinedPillButton(
                                icon = Icons.Rounded.AutoGraph,
                                label = "Sound Capsule",
                                iconTint = colors.accent,
                                onClick = { showInsightsSheet = true },
                            )
                        }
                    }
                }
            },
            emptyContent = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp, vertical = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.EmojiEvents,
                        contentDescription = null,
                        tint = CodaPalette.TextMuted,
                        modifier = Modifier.size(44.dp),
                    )
                    Text(
                        text = "No listening history in ${activeRange.label} yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = CodaPalette.TextPrimary,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "Play tracks in your library to build your personal affinity rankings.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CodaPalette.TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                }
            },
        )

        if (!shellHandlesToasts) {
            CodaToastHost(
                hostState = toastHostState,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp),
            )
        }
    }

    ListeningInsightsSheet(
        isOpen = showInsightsSheet,
        insights = listeningInsights,
        onPlayTrack = { track, list ->
            showInsightsSheet = false
            viewModel.playTrack(track, list, "top_tracks")
        },
        onDismiss = { showInsightsSheet = false },
    )
}
