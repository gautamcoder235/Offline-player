package com.coda.player.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.coda.player.core.ui.components.CodaToastHost
import com.coda.player.core.ui.components.rememberCodaToastHostState
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.LocalCodaColors
import com.coda.player.viewmodel.LibraryViewModel

@Composable
fun LikedSongsScreen(
    modifier: Modifier = Modifier,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val tracks by viewModel.tracks.collectAsStateWithLifecycle()
    val likedIds by viewModel.likedIds.collectAsStateWithLifecycle()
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

    val likedTracks = remember(tracks, likedIds) {
        tracks.filter { it.id in likedIds }
    }
    val totalDuration = remember(likedTracks) { formatTotalDuration(likedTracks) }
    val isPlayingLiked = remember(likedTracks, playbackStatus) {
        playbackStatus.isPlaying &&
            playbackStatus.trackId != null &&
            likedTracks.any { it.id == playbackStatus.trackId }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CodaPalette.BgOled),
    ) {
        TrackListContent(
            tracks = likedTracks,
            viewModel = viewModel,
            sourcePlaylistId = "liked",
            useViewModelSort = false,
            showPlayActionsInActionBar = false,
            headerContent = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    colors.accent.copy(alpha = 0.20f),
                                    CodaPalette.BgOled,
                                ),
                            ),
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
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
                                                colors.accent.copy(alpha = 0.24f),
                                                CodaPalette.BgSurface,
                                            ),
                                        ),
                                    )
                                    .border(0.5.dp, CodaPalette.BorderSubtle, RoundedCornerShape(14.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Favorite,
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(32.dp),
                                )
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "COLLECTION",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.8.sp,
                                    ),
                                    color = colors.accent,
                                )
                                Text(
                                    text = "Liked Songs",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = CodaPalette.TextPrimary,
                                )
                                Text(
                                    text = buildString {
                                        append("${likedTracks.size} ${if (likedTracks.size == 1) "song" else "songs"}")
                                        if (totalDuration.isNotEmpty()) append(" • $totalDuration")
                                    },
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = CodaPalette.TextSecondary,
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MinimalPrimaryPillButton(
                                icon = if (isPlayingLiked) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                label = if (isPlayingLiked) "Pause" else "Play",
                                accentColor = colors.accent,
                                onClick = {
                                    if (isPlayingLiked) {
                                        viewModel.togglePlayPause()
                                    } else if (likedTracks.isNotEmpty()) {
                                        viewModel.playTrack(likedTracks.first(), likedTracks, "liked")
                                    }
                                },
                                enabled = likedTracks.isNotEmpty(),
                            )

                            MinimalOutlinedPillButton(
                                icon = Icons.Rounded.Shuffle,
                                label = "Shuffle",
                                onClick = { viewModel.playShuffle(likedTracks, "liked") },
                                enabled = likedTracks.isNotEmpty(),
                            )

                            MinimalOutlinedPillButton(
                                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                                label = "Queue",
                                onClick = { viewModel.enqueueAdd(likedTracks) },
                                enabled = likedTracks.isNotEmpty(),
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
                        imageVector = Icons.Rounded.FavoriteBorder,
                        contentDescription = null,
                        tint = CodaPalette.TextMuted,
                        modifier = Modifier.size(44.dp),
                    )
                    Text(
                        text = "No liked songs yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = CodaPalette.TextPrimary,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "Tap the heart in Now Playing or open track options to save songs here.",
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
}
