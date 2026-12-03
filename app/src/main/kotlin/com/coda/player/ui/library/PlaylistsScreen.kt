package com.coda.player.ui.library

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.coda.player.core.model.Playlist
import com.coda.player.core.model.SmartPlaylistRuleType
import com.coda.player.core.model.Track
import com.coda.player.core.ui.components.CodaPremiumIcons
import com.coda.player.core.ui.components.CodaToastHost
import com.coda.player.core.ui.components.rememberCodaToastHostState
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.LocalCodaColors
import com.coda.player.viewmodel.LibraryViewModel
import com.coda.player.viewmodel.SmartPlaylistItem

@Composable
fun PlaylistsScreen(
    modifier: Modifier = Modifier,
    viewModel: LibraryViewModel = hiltViewModel(),
    initialPlaylistId: String? = null,
    onOpenLikedSongs: (() -> Unit)? = null,
    onOpenTopTracks: (() -> Unit)? = null,
    onSelectPlaylist: ((String?) -> Unit)? = null,
) {
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val smartPlaylists by viewModel.smartPlaylists.collectAsStateWithLifecycle()
    val tracks by viewModel.tracks.collectAsStateWithLifecycle()
    val likedIds by viewModel.likedIds.collectAsStateWithLifecycle()
    val topTracks by viewModel.topTracks.collectAsStateWithLifecycle()
    val albums by viewModel.albumGroups.collectAsStateWithLifecycle()
    val artists by viewModel.artistGroups.collectAsStateWithLifecycle()
    val playbackStatus = rememberPlaybackTrackStatus(viewModel)
    val colors = LocalCodaColors.current
    val shellHandlesToasts = LocalShellHandlesToastsAndConsent.current
    val toastHostState = rememberCodaToastHostState()

    var selectedPlaylistId by rememberSaveable(initialPlaylistId) { mutableStateOf(initialPlaylistId) }
    var selectedSmartId by rememberSaveable { mutableStateOf<String?>(null) }
    var showLikedFallback by rememberSaveable { mutableStateOf(false) }
    var showTopFallback by rememberSaveable { mutableStateOf(false) }

    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var playlistToEdit by remember { mutableStateOf<Playlist?>(null) }
    var playlistToDelete by remember { mutableStateOf<Playlist?>(null) }
    var pendingExportPlaylistId by remember { mutableStateOf<String?>(null) }

    val gridState = rememberLazyGridState()
    val smartRowState = rememberLazyListState()

    if (!shellHandlesToasts) {
        LaunchedEffect(viewModel) {
            viewModel.toastEvents.collect { msg ->
                toastHostState.show(msg.title, msg.subtitle, msg.coverArt, msg.durationMs)
            }
        }
    }

    val m3uImporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importM3u(uri)
        }
    }

    val m3uExporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/x-mpegurl"),
    ) { uri: Uri? ->
        val plId = pendingExportPlaylistId
        pendingExportPlaylistId = null
        if (uri != null && plId != null) {
            viewModel.exportM3u(plId, uri)
        }
    }

    val likedTracks = remember(tracks, likedIds) {
        tracks.filter { it.id in likedIds }
    }
    val tracksById = remember(tracks) { tracks.associateBy { it.id } }

    val activeCustomPlaylist = remember(playlists, selectedPlaylistId) {
        selectedPlaylistId?.let { id -> playlists.firstOrNull { it.id == id } }
    }
    val activeSmartPlaylist = remember(smartPlaylists, selectedSmartId) {
        selectedSmartId?.let { id -> smartPlaylists.firstOrNull { it.id == id } }
    }
    val ruleSmartPlaylists = remember(smartPlaylists) {
        smartPlaylists.filter { it.ruleType != null }
    }

    BackHandler(
        enabled = showLikedFallback ||
            showTopFallback ||
            activeSmartPlaylist != null ||
            activeCustomPlaylist != null,
    ) {
        when {
            showLikedFallback -> showLikedFallback = false
            showTopFallback -> showTopFallback = false
            activeSmartPlaylist != null -> selectedSmartId = null
            activeCustomPlaylist != null -> {
                selectedPlaylistId = null
                onSelectPlaylist?.invoke(null)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CodaPalette.BgOled),
    ) {
        when {
            showLikedFallback -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { showLikedFallback = false },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back to Playlists",
                                tint = CodaPalette.TextPrimary,
                            )
                        }
                        Text(
                            text = "Liked Songs",
                            style = MaterialTheme.typography.titleMedium,
                            color = CodaPalette.TextPrimary,
                        )
                    }
                    LikedSongsScreen(viewModel = viewModel, modifier = Modifier.weight(1f))
                }
            }
            showTopFallback -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { showTopFallback = false },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back to Playlists",
                                tint = CodaPalette.TextPrimary,
                            )
                        }
                        Text(
                            text = "Top Played Mix",
                            style = MaterialTheme.typography.titleMedium,
                            color = CodaPalette.TextPrimary,
                        )
                    }
                    TopTracksScreen(viewModel = viewModel, modifier = Modifier.weight(1f))
                }
            }
            activeCustomPlaylist != null -> {
                PlaylistDetailScreen(
                    playlistId = activeCustomPlaylist.id,
                    viewModel = viewModel,
                    onBack = {
                        selectedPlaylistId = null
                        onSelectPlaylist?.invoke(null)
                    },
                )
            }
            activeSmartPlaylist != null -> {
                SmartPlaylistDetailScreen(
                    smartPlaylist = activeSmartPlaylist,
                    viewModel = viewModel,
                    onBack = { selectedSmartId = null },
                )
            }
            else -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Compact utility bar (Library title and + New are in CodaShell's top bar)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "${playlists.size} ${if (playlists.size == 1) "playlist" else "playlists"} • ${smartPlaylists.size} mixes",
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

                        Row(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 32.dp)
                                .clip(CircleShape)
                                .background(CodaPalette.BgSurface)
                                .border(0.5.dp, CodaPalette.BorderSubtle, CircleShape)
                                .clickable {
                                    m3uImporter.launch(
                                        arrayOf(
                                            "audio/x-mpegurl",
                                            "application/vnd.apple.mpegurl",
                                            "audio/mpegurl",
                                            "*/*",
                                        ),
                                    )
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FileUpload,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = "Import M3U",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                                color = CodaPalette.TextPrimary,
                                maxLines = 1,
                            )
                        }
                    }

                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Adaptive(160.dp),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 8.dp,
                            bottom = 24.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        // Hero Cards + Smart Playlists + Section Title
                        item(
                            key = "hero_cards",
                            contentType = "hero_section",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    val likedPlaying = playbackStatus.isPlaying &&
                                        playbackStatus.trackId != null &&
                                        likedTracks.any { it.id == playbackStatus.trackId }
                                    val topPlaying = playbackStatus.isPlaying &&
                                        playbackStatus.trackId != null &&
                                        topTracks.any { it.id == playbackStatus.trackId }

                                    SpecialPlaylistHeroCard(
                                        title = "Liked Songs",
                                        subtitle = "${likedTracks.size} ${if (likedTracks.size == 1) "song" else "songs"}",
                                        icon = Icons.Rounded.Favorite,
                                        accentColor = colors.accent,
                                        isPlaying = likedPlaying,
                                        hasTracks = likedTracks.isNotEmpty(),
                                        onClick = {
                                            if (onOpenLikedSongs != null) {
                                                onOpenLikedSongs()
                                            } else {
                                                showLikedFallback = true
                                            }
                                        },
                                        onPlayClick = {
                                            if (likedPlaying) {
                                                viewModel.togglePlayPause()
                                            } else if (likedTracks.isNotEmpty()) {
                                                viewModel.playTrack(likedTracks.first(), likedTracks, "liked")
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                    )

                                    SpecialPlaylistHeroCard(
                                        title = "Top Played Mix",
                                        subtitle = "${topTracks.size} ranked",
                                        icon = Icons.Rounded.LocalFireDepartment,
                                        accentColor = CodaPalette.Gold,
                                        isPlaying = topPlaying,
                                        hasTracks = topTracks.isNotEmpty(),
                                        onClick = {
                                            if (onOpenTopTracks != null) {
                                                onOpenTopTracks()
                                            } else {
                                                showTopFallback = true
                                            }
                                        },
                                        onPlayClick = {
                                            if (topPlaying) {
                                                viewModel.togglePlayPause()
                                            } else if (topTracks.isNotEmpty()) {
                                                viewModel.playTrack(topTracks.first(), topTracks, "top_tracks")
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                }

                                if (ruleSmartPlaylists.isNotEmpty()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = "SMART PLAYLISTS",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                letterSpacing = 0.9.sp,
                                            ),
                                            color = CodaPalette.TextMuted,
                                        )
                                        LazyRow(
                                            state = smartRowState,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            items(
                                                items = ruleSmartPlaylists,
                                                key = { it.id },
                                                contentType = { "smart_playlist" },
                                            ) { smart ->
                                                SmartPlaylistCard(
                                                    item = smart,
                                                    onClick = { selectedSmartId = smart.id },
                                                    onPlayClick = {
                                                        if (smart.tracks.isNotEmpty()) {
                                                            viewModel.playTrack(
                                                                smart.tracks.first(),
                                                                smart.tracks,
                                                                smart.id,
                                                            )
                                                        }
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }

                                Text(
                                    text = "YOUR PLAYLISTS",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.9.sp,
                                    ),
                                    color = CodaPalette.TextMuted,
                                )
                            }
                        }

                        if (playlists.isEmpty()) {
                            item(
                                key = "empty_playlists",
                                contentType = "empty_state",
                                span = { GridItemSpan(maxLineSpan) },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(CodaPalette.BgSurface)
                                        .border(0.5.dp, CodaPalette.BorderSubtle, RoundedCornerShape(14.dp))
                                        .clickable { showCreateDialog = true }
                                        .padding(horizontal = 16.dp, vertical = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(colors.accentMuted),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Add,
                                            contentDescription = null,
                                            tint = colors.accent,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Create your first playlist",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = CodaPalette.TextPrimary,
                                        )
                                        Text(
                                            text = "Group your favorite local tracks or import an .m3u8 file.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = CodaPalette.TextSecondary,
                                        )
                                    }
                                }
                            }
                        } else {
                            items(
                                items = playlists,
                                key = { it.id },
                                contentType = { "playlist" },
                            ) { playlist ->
                                val plTracks = remember(playlist.trackIds, tracksById) {
                                    playlist.trackIds.mapNotNull { tracksById[it] }
                                }
                                val isPlayingThis = playbackStatus.isPlaying &&
                                    playbackStatus.trackId != null &&
                                    plTracks.any { it.id == playbackStatus.trackId }
                                CustomPlaylistCard(
                                    playlist = playlist,
                                    playlistTracks = plTracks,
                                    isPlaying = isPlayingThis,
                                    onClick = {
                                        if (onSelectPlaylist != null) {
                                            onSelectPlaylist(playlist.id)
                                        } else {
                                            selectedPlaylistId = playlist.id
                                        }
                                    },
                                    onPlayClick = {
                                        if (isPlayingThis) {
                                            viewModel.togglePlayPause()
                                        } else if (plTracks.isNotEmpty()) {
                                            viewModel.playTrack(plTracks.first(), plTracks, playlist.id)
                                        }
                                    },
                                    onEditClick = { playlistToEdit = playlist },
                                    onExportClick = {
                                        pendingExportPlaylistId = playlist.id
                                        m3uExporter.launch("${playlist.name}.m3u8")
                                    },
                                    onDeleteClick = { playlistToDelete = playlist },
                                )
                            }
                        }
                    }
                }
            }
        }

        if (!shellHandlesToasts) {
            CodaToastHost(
                hostState = toastHostState,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp),
            )
        }
    }

    if (showCreateDialog) {
        CreateEditPlaylistDialog(
            playlist = null,
            tracks = tracks,
            albums = albums,
            artists = artists,
            onDismiss = { showCreateDialog = false },
            onCreate = { name, desc, ids, colorHex, coverBytes ->
                viewModel.createPlaylist(
                    name = name,
                    description = desc,
                    trackIds = ids,
                    coverColor = colorHex,
                    coverImageBytes = coverBytes,
                )
            },
            onUpdate = { _, _, _, _, _, _ -> },
        )
    }

    playlistToEdit?.let { target ->
        CreateEditPlaylistDialog(
            playlist = target,
            tracks = tracks,
            onDismiss = { playlistToEdit = null },
            onCreate = { _, _, _, _, _ -> },
            onUpdate = { id, name, desc, colorHex, coverBytes, clearCover ->
                viewModel.updatePlaylist(
                    playlistId = id,
                    name = name,
                    description = desc,
                    coverColor = colorHex,
                    coverImageBytes = coverBytes,
                    clearCoverArt = clearCover,
                )
            },
            onExport = { pl ->
                pendingExportPlaylistId = pl.id
                m3uExporter.launch("${pl.name}.m3u8")
            },
            onDelete = { pl -> playlistToDelete = pl },
        )
    }

    playlistToDelete?.let { target ->
        DeletePlaylistDialog(
            playlist = target,
            tracks = tracks,
            onDismiss = { playlistToDelete = null },
            onConfirm = { pl ->
                viewModel.deletePlaylist(pl.id)
                if (selectedPlaylistId == pl.id) {
                    selectedPlaylistId = null
                    onSelectPlaylist?.invoke(null)
                }
            },
        )
    }
}

@Composable
private fun SpecialPlaylistHeroCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    isPlaying: Boolean,
    hasTracks: Boolean,
    onClick: () -> Unit,
    onPlayClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .defaultMinSize(minHeight = 124.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        accentColor.copy(alpha = 0.16f),
                        CodaPalette.BgSurface,
                    ),
                ),
            )
            .border(0.5.dp, CodaPalette.BorderSubtle, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(accentColor.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(18.dp),
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 6.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = CodaPalette.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                    color = CodaPalette.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (hasTracks) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                        .clickable(onClick = onPlayClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause $title" else "Play $title",
                        tint = contrastOnColor(accentColor),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SmartPlaylistCard(
    item: SmartPlaylistItem,
    onClick: () -> Unit,
    onPlayClick: () -> Unit,
) {
    val colors = LocalCodaColors.current
    val (icon, tint) = when (item.ruleType) {
        SmartPlaylistRuleType.RECENTLY_ADDED -> CodaPremiumIcons.SparkleStar to colors.accent
        SmartPlaylistRuleType.RECENTLY_PLAYED -> Icons.Rounded.History to CodaPalette.Cyan
        SmartPlaylistRuleType.NEVER_PLAYED -> CodaPremiumIcons.VinylDisc to Color(0xFF9D4EDD)
        SmartPlaylistRuleType.MOST_PLAYED -> CodaPremiumIcons.PulseWave to CodaPalette.Gold
        null -> CodaPremiumIcons.PulseWave to CodaPalette.Gold
    }

    Column(
        modifier = Modifier
            .width(156.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(CodaPalette.BgSurface)
            .border(0.5.dp, CodaPalette.BorderSubtle, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(tint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(17.dp),
                )
            }
            if (item.tracks.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(tint)
                        .clickable(onClick = onPlayClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Play ${item.title}",
                        tint = contrastOnColor(tint),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        Text(
            text = item.title,
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp),
            color = CodaPalette.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "${item.tracks.size} ${if (item.tracks.size == 1) "track" else "tracks"}",
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
            color = CodaPalette.TextSecondary,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CustomPlaylistCard(
    playlist: Playlist,
    playlistTracks: List<Track>,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onPlayClick: () -> Unit,
    onEditClick: () -> Unit,
    onExportClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    val colors = LocalCodaColors.current
    val accent = parseHexColor(playlist.coverColor, colors.accent)
    val covers = remember(playlistTracks) {
        playlistTracks.mapNotNull { it.coverArt?.takeIf(String::isNotBlank) }.distinct()
    }
    var showMenu by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { showMenu = true },
                ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CodaMosaicCoverArt(
                coverArt = playlist.coverArt,
                trackCovers = covers,
                title = playlist.name,
                subtitle = "",
                accentColor = accent,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f),
                cornerRadius = 12.dp,
                iconSize = 36.dp,
            )

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = playlist.name,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = if (isPlaying) colors.accent else CodaPalette.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${playlist.trackIds.size} ${if (playlist.trackIds.size == 1) "song" else "songs"}",
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                    color = CodaPalette.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
            containerColor = CodaPalette.BgSurfaceElevated,
        ) {
            if (playlistTracks.isNotEmpty()) {
                DropdownMenuItem(
                    text = { Text(if (isPlaying) "Pause Playlist" else "Play Playlist", color = CodaPalette.TextPrimary) },
                    onClick = {
                        showMenu = false
                        onPlayClick()
                    },
                )
            }
            DropdownMenuItem(
                text = { Text("Edit Details", color = CodaPalette.TextPrimary) },
                onClick = {
                    showMenu = false
                    onEditClick()
                },
            )
            DropdownMenuItem(
                text = { Text("Export .m3u8", color = CodaPalette.TextPrimary) },
                onClick = {
                    showMenu = false
                    onExportClick()
                },
            )
            DropdownMenuItem(
                text = { Text("Delete Playlist", color = CodaPalette.Danger) },
                onClick = {
                    showMenu = false
                    onDeleteClick()
                },
            )
        }
    }
}

@Composable
fun PlaylistDetailScreen(
    playlistId: String,
    viewModel: LibraryViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val allTracks by viewModel.tracks.collectAsStateWithLifecycle()
    val playbackStatus = rememberPlaybackTrackStatus(viewModel)
    val colors = LocalCodaColors.current

    val playlist = remember(playlists, playlistId) {
        playlists.firstOrNull { it.id == playlistId }
    }

    if (playlist == null) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(CodaPalette.BgOled)
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "Playlist not found",
                style = MaterialTheme.typography.titleMedium,
                color = CodaPalette.TextPrimary,
            )
            Spacer(modifier = Modifier.height(12.dp))
            MinimalQuietPill(label = "Back to Playlists", onClick = onBack)
        }
        return
    }

    val tracksById = remember(allTracks) { allTracks.associateBy { it.id } }
    val playlistTracks = remember(playlist.trackIds, tracksById) {
        playlist.trackIds.mapNotNull { tracksById[it] }
    }
    val covers = remember(playlistTracks) {
        playlistTracks.mapNotNull { it.coverArt?.takeIf(String::isNotBlank) }.distinct()
    }
    val accent = parseHexColor(playlist.coverColor, colors.accent)
    val isThisPlaying = remember(playlistTracks, playbackStatus) {
        playbackStatus.isPlaying &&
            playbackStatus.trackId != null &&
            playlistTracks.any { it.id == playbackStatus.trackId }
    }

    var showEditDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var isReordering by rememberSaveable(playlist.id) { mutableStateOf(false) }

    val m3uExporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/x-mpegurl"),
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.exportM3u(playlist.id, uri)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CodaPalette.BgOled),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back to Playlists",
                    tint = CodaPalette.TextPrimary,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (playlistTracks.size > 1) {
                    IconButton(
                        onClick = { isReordering = !isReordering },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = if (isReordering) Icons.Rounded.Check else Icons.Rounded.SwapVert,
                            contentDescription = if (isReordering) "Done reordering" else "Reorder tracks",
                            tint = if (isReordering) colors.accent else CodaPalette.TextSecondary,
                        )
                    }
                }
                IconButton(
                    onClick = { m3uExporter.launch("${playlist.name}.m3u8") },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FileDownload,
                        contentDescription = "Export .m3u8",
                        tint = CodaPalette.TextSecondary,
                    )
                }
                IconButton(
                    onClick = { showEditDialog = true },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Edit playlist",
                        tint = CodaPalette.TextSecondary,
                    )
                }
                IconButton(
                    onClick = { showDeleteDialog = true },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete playlist",
                        tint = CodaPalette.Danger,
                    )
                }
            }
        }

        TrackListContent(
            tracks = playlistTracks,
            viewModel = viewModel,
            sourcePlaylistId = playlist.id,
            customPlaylist = playlist,
            useViewModelSort = false,
            showPlayActionsInActionBar = false,
            showInlineReorderArrows = isReordering,
            modifier = Modifier.weight(1f),
            headerContent = {
                val durationSummary = remember(playlistTracks) { formatTotalDuration(playlistTracks) }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    accent.copy(alpha = 0.22f),
                                    CodaPalette.BgOled,
                                ),
                            ),
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            CodaMosaicCoverArt(
                                coverArt = playlist.coverArt,
                                trackCovers = covers,
                                title = playlist.name,
                                subtitle = "",
                                accentColor = accent,
                                modifier = Modifier
                                    .size(120.dp)
                                    .clickable { showEditDialog = true },
                                cornerRadius = 12.dp,
                                iconSize = 42.dp,
                            )

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "PLAYLIST",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.8.sp,
                                    ),
                                    color = accent,
                                )
                                Text(
                                    text = playlist.name,
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = CodaPalette.TextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = playlist.description?.takeIf(String::isNotBlank)
                                        ?: buildString {
                                            append("${playlistTracks.size} ${if (playlistTracks.size == 1) "song" else "songs"}")
                                            if (durationSummary.isNotEmpty()) append(" • $durationSummary")
                                        },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = CodaPalette.TextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MinimalPrimaryPillButton(
                                icon = if (isThisPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                label = if (isThisPlaying) "Pause" else "Play",
                                accentColor = colors.accent,
                                onClick = {
                                    if (isThisPlaying) {
                                        viewModel.togglePlayPause()
                                    } else if (playlistTracks.isNotEmpty()) {
                                        viewModel.playTrack(
                                            playlistTracks.first(),
                                            playlistTracks,
                                            playlist.id,
                                        )
                                    }
                                },
                                enabled = playlistTracks.isNotEmpty(),
                            )

                            MinimalOutlinedPillButton(
                                icon = Icons.Rounded.Shuffle,
                                label = "Shuffle",
                                onClick = { viewModel.playShuffle(playlistTracks, playlist.id) },
                                enabled = playlistTracks.isNotEmpty(),
                            )

                            MinimalOutlinedPillButton(
                                icon = Icons.Rounded.FileDownload,
                                label = "Export .m3u8",
                                onClick = { m3uExporter.launch("${playlist.name}.m3u8") },
                                enabled = playlistTracks.isNotEmpty(),
                            )
                        }
                    }
                }
            },
        )
    }

    if (showEditDialog) {
        CreateEditPlaylistDialog(
            playlist = playlist,
            tracks = allTracks,
            onDismiss = { showEditDialog = false },
            onCreate = { _, _, _, _, _ -> },
            onUpdate = { id, name, desc, colorHex, coverBytes, clearCover ->
                viewModel.updatePlaylist(
                    playlistId = id,
                    name = name,
                    description = desc,
                    coverColor = colorHex,
                    coverImageBytes = coverBytes,
                    clearCoverArt = clearCover,
                )
            },
            onExport = { pl -> m3uExporter.launch("${pl.name}.m3u8") },
            onDelete = { showDeleteDialog = true },
        )
    }

    if (showDeleteDialog) {
        DeletePlaylistDialog(
            playlist = playlist,
            tracks = allTracks,
            onDismiss = { showDeleteDialog = false },
            onConfirm = { pl ->
                viewModel.deletePlaylist(pl.id)
                onBack()
            },
        )
    }
}

@Composable
internal fun SmartPlaylistDetailScreen(
    smartPlaylist: SmartPlaylistItem,
    viewModel: LibraryViewModel,
    onBack: () -> Unit,
) {
    val playbackStatus = rememberPlaybackTrackStatus(viewModel)
    val colors = LocalCodaColors.current
    val isThisPlaying = remember(smartPlaylist.tracks, playbackStatus) {
        playbackStatus.isPlaying &&
            playbackStatus.trackId != null &&
            smartPlaylist.tracks.any { it.id == playbackStatus.trackId }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CodaPalette.BgOled),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back to Playlists",
                    tint = CodaPalette.TextPrimary,
                )
            }
            Text(
                text = smartPlaylist.title,
                style = MaterialTheme.typography.titleMedium,
                color = CodaPalette.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        TrackListContent(
            tracks = smartPlaylist.tracks,
            viewModel = viewModel,
            sourcePlaylistId = smartPlaylist.id,
            useViewModelSort = false,
            showPlayActionsInActionBar = false,
            modifier = Modifier.weight(1f),
            headerContent = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    colors.accent.copy(alpha = 0.18f),
                                    CodaPalette.BgOled,
                                ),
                            ),
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "SMART MIX",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                            ),
                            color = colors.accent,
                        )
                        Text(
                            text = smartPlaylist.title,
                            style = MaterialTheme.typography.headlineMedium,
                            color = CodaPalette.TextPrimary,
                        )
                        Text(
                            text = "${smartPlaylist.subtitle} • ${smartPlaylist.tracks.size} tracks",
                            style = MaterialTheme.typography.bodyMedium,
                            color = CodaPalette.TextSecondary,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(top = 4.dp),
                        ) {
                            MinimalPrimaryPillButton(
                                icon = if (isThisPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                label = if (isThisPlaying) "Pause" else "Play",
                                accentColor = colors.accent,
                                onClick = {
                                    if (isThisPlaying) {
                                        viewModel.togglePlayPause()
                                    } else if (smartPlaylist.tracks.isNotEmpty()) {
                                        viewModel.playTrack(
                                            smartPlaylist.tracks.first(),
                                            smartPlaylist.tracks,
                                            smartPlaylist.id,
                                        )
                                    }
                                },
                                enabled = smartPlaylist.tracks.isNotEmpty(),
                            )
                            MinimalOutlinedPillButton(
                                icon = Icons.Rounded.Shuffle,
                                label = "Shuffle",
                                onClick = { viewModel.playShuffle(smartPlaylist.tracks, smartPlaylist.id) },
                                enabled = smartPlaylist.tracks.isNotEmpty(),
                            )
                        }
                    }
                }
            },
        )
    }
}
