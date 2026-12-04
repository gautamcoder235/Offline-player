package com.coda.player.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coda.player.core.library.AffinityEngine
import com.coda.player.core.library.InsightBucket
import com.coda.player.core.library.ListeningInsights
import com.coda.player.core.model.Track
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.LocalCodaColors
import com.coda.player.ui.player.TrackArtwork

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListeningInsightsSheet(
    isOpen: Boolean,
    insights: ListeningInsights,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!isOpen) return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CodaPalette.BgSurface,
        contentColor = CodaPalette.TextPrimary,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.24f))
        },
    ) {
        ListeningInsightsContent(
            insights = insights,
            onPlayTrack = onPlayTrack,
            onDismiss = onDismiss,
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f),
        )
    }
}

@Composable
fun ListeningInsightsContent(
    insights: ListeningInsights,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCodaColors.current

    Column(
        modifier = modifier
            .navigationBarsPadding()
            .padding(horizontal = 20.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            Brush.linearGradient(
                                colors = listOf(colors.accent.copy(alpha = 0.26f), CodaPalette.BgSurfaceElevated),
                            ),
                        )
                        .border(0.5.dp, colors.accentBorder, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoGraph,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column {
                    Text(
                        text = "Sound Capsule",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = CodaPalette.TextPrimary,
                    )
                    Text(
                        text = "Your local listening insights",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CodaPalette.TextSecondary,
                    )
                }
            }

            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(44.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close insights",
                    tint = CodaPalette.TextSecondary,
                )
            }
        }

        if (!insights.hasHistory) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 48.dp, horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = null,
                    tint = CodaPalette.TextMuted,
                    modifier = Modifier.size(42.dp),
                )
                Text(
                    text = "No listening insights yet",
                    style = MaterialTheme.typography.titleMedium,
                    color = CodaPalette.TextPrimary,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "Play music in CODA to unlock your Sound Capsule stats, streaks, and genre breakdown.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CodaPalette.TextSecondary,
                    textAlign = TextAlign.Center,
                )
            }
            return
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item(key = "kpi_grid") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        InsightKpiCard(
                            label = "TIME LISTENED",
                            value = AffinityEngine.formatListeningTime(insights.totalListeningSec),
                            subtitle = "${insights.uniqueTracksPlayed} songs • ${insights.uniqueArtistsPlayed} artists",
                            accentColor = colors.accent,
                            modifier = Modifier.weight(1f),
                        )
                        InsightKpiCard(
                            label = "STREAK",
                            value = "${insights.currentStreakDays}d",
                            subtitle = "${insights.activeDaysLast30} active days (30d)",
                            accentColor = CodaPalette.Gold,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        InsightKpiCard(
                            label = "PLAYS",
                            value = insights.totalPlays.toString(),
                            subtitle = "${insights.totalCompleted} completed • ${insights.totalReplays} replays",
                            accentColor = colors.accent,
                            modifier = Modifier.weight(1f),
                        )
                        InsightKpiCard(
                            label = "PEAK WINDOW",
                            value = insights.peakTimeOfDay,
                            subtitle = "${insights.likedCount} liked • ${insights.libraryCount} in library",
                            accentColor = CodaPalette.Cyan,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            if (insights.topArtists.isNotEmpty()) {
                item(key = "top_artists") {
                    InsightSectionCard(title = "Top Artists") {
                        insights.topArtists.forEachIndexed { idx, entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text = "#${idx + 1}",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = if (idx == 0) CodaPalette.Gold else CodaPalette.TextMuted,
                                    modifier = Modifier.width(24.dp),
                                )
                                TrackArtwork(
                                    coverArt = entry.coverArt,
                                    title = entry.name,
                                    artist = entry.name,
                                    cornerRadius = 22.dp,
                                    iconSize = 18.dp,
                                    modifier = Modifier.size(42.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.name,
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = CodaPalette.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${entry.playCount} plays • ${AffinityEngine.formatListeningTime(entry.listenDurationSec)}",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                        color = CodaPalette.TextSecondary,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (insights.topTracks.isNotEmpty()) {
                item(key = "top_tracks") {
                    val playableList = insights.topTracks.map { it.track }
                    InsightSectionCard(title = "Most Listened Songs") {
                        insights.topTracks.forEachIndexed { idx, entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 52.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onPlayTrack(entry.track, playableList) }
                                    .padding(vertical = 6.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = "#${idx + 1}",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = if (idx == 0) colors.accent else CodaPalette.TextMuted,
                                    modifier = Modifier.width(24.dp),
                                )
                                TrackArtwork(
                                    coverArt = entry.track.coverArt,
                                    title = entry.track.title,
                                    artist = entry.track.artist,
                                    cornerRadius = 8.dp,
                                    iconSize = 18.dp,
                                    modifier = Modifier.size(42.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.track.title,
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = CodaPalette.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${entry.track.artist} • ${AffinityEngine.formatListeningTime(entry.listenDurationSec)}",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                        color = CodaPalette.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = "Play ${entry.track.title}",
                                    tint = colors.accent,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (insights.topAlbums.isNotEmpty()) {
                item(key = "top_albums") {
                    InsightSectionCard(title = "Top Albums") {
                        insights.topAlbums.forEachIndexed { idx, album ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text = "#${idx + 1}",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = CodaPalette.TextMuted,
                                    modifier = Modifier.width(24.dp),
                                )
                                TrackArtwork(
                                    coverArt = album.coverArt,
                                    title = album.name,
                                    artist = album.artist,
                                    cornerRadius = 8.dp,
                                    iconSize = 18.dp,
                                    modifier = Modifier.size(42.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = album.name,
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = CodaPalette.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${album.artist} • ${AffinityEngine.formatListeningTime(album.listenDurationSec)}",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                        color = CodaPalette.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (insights.topGenres.isNotEmpty()) {
                item(key = "top_genres") {
                    InsightBucketCard(
                        title = "Genre Breakdown",
                        buckets = insights.topGenres,
                        accentColor = colors.accent,
                    )
                }
            }

            if (insights.topDecades.isNotEmpty()) {
                item(key = "top_decades") {
                    InsightBucketCard(
                        title = "Eras & Decades",
                        buckets = insights.topDecades,
                        accentColor = CodaPalette.Gold,
                    )
                }
            }
        }
    }
}

@Composable
private fun InsightKpiCard(
    label: String,
    value: String,
    subtitle: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(CodaPalette.BgSurfaceElevated)
            .border(0.5.dp, CodaPalette.BorderSubtle, RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp,
            ),
            color = CodaPalette.TextMuted,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.headlineMedium.copy(
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum",
            ),
            color = accentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = CodaPalette.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun InsightSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CodaPalette.BgSurfaceElevated)
            .border(0.5.dp, CodaPalette.BorderSubtle, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(bottom = 2.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.LocalFireDepartment,
                contentDescription = null,
                tint = CodaPalette.Gold,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = CodaPalette.TextPrimary,
            )
        }
        content()
    }
}

@Composable
private fun InsightBucketCard(
    title: String,
    buckets: List<InsightBucket>,
    accentColor: Color,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CodaPalette.BgSurfaceElevated)
            .border(0.5.dp, CodaPalette.BorderSubtle, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = CodaPalette.TextPrimary,
        )
        buckets.forEach { bucket ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = bucket.label,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = CodaPalette.TextPrimary,
                    )
                    Text(
                        text = "${bucket.sharePercent}% • ${AffinityEngine.formatListeningTime(bucket.listenDurationSec)}",
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        color = CodaPalette.TextSecondary,
                    )
                }
                LinearProgressIndicator(
                    progress = { (bucket.sharePercent / 100f).coerceIn(0f, 1f) },
                    color = accentColor,
                    trackColor = Color.White.copy(alpha = 0.08f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(CircleShape),
                )
            }
        }
    }
}
