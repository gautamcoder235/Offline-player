package com.coda.player.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.coda.player.core.model.AlbumGroup
import com.coda.player.core.model.AlbumType
import com.coda.player.core.ui.components.CodaToastHost
import com.coda.player.core.ui.components.getTrackColor
import com.coda.player.core.ui.components.rememberCodaToastHostState
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.LocalCodaColors
import com.coda.player.viewmodel.LibraryViewModel

enum class AlbumSortOption(val label: String) {
    TITLE("Title (A–Z)"),
    YEAR_DESC("Release Year"),
    TRACKS_DESC("Most Tracks"),
    PLAYS_DESC("Most Played"),
    RECENT_DESC("Recently Added"),
}

enum class AlbumFilterOption(val label: String) {
    ALL("All"),
    ALBUMS("Albums"),
    EPS("EPs"),
    SINGLES("Singles"),
    COMPILATIONS("Compilations"),
}

@Composable
fun AlbumsScreen(
    modifier: Modifier = Modifier,
    viewModel: LibraryViewModel = hiltViewModel(),
    initialAlbumKey: String? = null,
    onAlbumNavConsumed: (() -> Unit)? = null,
    onOpenPlaylist: ((String) -> Unit)? = null,
) {
    val albums by viewModel.albumGroups.collectAsStateWithLifecycle()
    val playbackStatus = rememberPlaybackTrackStatus(viewModel)
    val colors = LocalCodaColors.current
    val shellHandlesToasts = LocalShellHandlesToastsAndConsent.current
    val toastHostState = rememberCodaToastHostState()

    var selectedAlbumKey by rememberSaveable(initialAlbumKey) { mutableStateOf(initialAlbumKey) }
    LaunchedEffect(initialAlbumKey) {
        if (!initialAlbumKey.isNullOrBlank()) {
            selectedAlbumKey = initialAlbumKey
            onAlbumNavConsumed?.invoke()
        }
    }
    var filterQuery by rememberSaveable { mutableStateOf("") }
    var showSearchField by rememberSaveable { mutableStateOf(false) }
    var filterOption by rememberSaveable { mutableStateOf(AlbumFilterOption.ALL) }
    var sortOption by rememberSaveable { mutableStateOf(AlbumSortOption.TITLE) }
    var sortMenuExpanded by remember { mutableStateOf(false) }

    val gridState = rememberLazyGridState()

    if (!shellHandlesToasts) {
        LaunchedEffect(viewModel) {
            viewModel.toastEvents.collect { msg ->
                toastHostState.show(msg.title, msg.subtitle, msg.coverArt, msg.durationMs)
            }
        }
    }

    val selectedAlbum = remember(albums, selectedAlbumKey) {
        selectedAlbumKey?.let { key -> albums.firstOrNull { it.key == key } }
    }

    BackHandler(enabled = selectedAlbum != null) {
        selectedAlbumKey = null
    }

    val filteredAlbums = remember(albums, filterQuery, filterOption, sortOption) {
        val q = filterQuery.trim().lowercase()
        val filtered = albums.filter { album ->
            val typeOk = when (filterOption) {
                AlbumFilterOption.ALL -> true
                AlbumFilterOption.ALBUMS -> album.trackCount >= 2 && album.releaseType != AlbumType.SINGLE
                AlbumFilterOption.EPS -> album.releaseType == AlbumType.EP
                AlbumFilterOption.SINGLES -> album.releaseType == AlbumType.SINGLE
                AlbumFilterOption.COMPILATIONS -> album.isCompilation
            }
            if (!typeOk) return@filter false
            if (q.isEmpty()) return@filter true
            album.name.lowercase().contains(q) ||
                album.artist.lowercase().contains(q) ||
                (album.year?.toString()?.contains(q) == true)
        }

        when (sortOption) {
            AlbumSortOption.TITLE -> filtered.sortedBy { it.name.lowercase() }
            AlbumSortOption.YEAR_DESC -> filtered.sortedWith(
                compareByDescending<AlbumGroup> { it.year ?: 0 }.thenBy { it.name.lowercase() },
            )
            AlbumSortOption.TRACKS_DESC -> filtered.sortedWith(
                compareByDescending<AlbumGroup> { it.trackCount }.thenBy { it.name.lowercase() },
            )
            AlbumSortOption.PLAYS_DESC -> filtered.sortedWith(
                compareByDescending<AlbumGroup> { it.playCount }.thenBy { it.name.lowercase() },
            )
            AlbumSortOption.RECENT_DESC -> filtered.sortedWith(
                compareByDescending<AlbumGroup> { it.dateAdded }.thenBy { it.name.lowercase() },
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CodaPalette.BgOled),
    ) {
        if (selectedAlbum != null) {
            AlbumDetailScreen(
                album = selectedAlbum,
                viewModel = viewModel,
                onBack = { selectedAlbumKey = null },
                onPlaylistCreated = onOpenPlaylist,
            )
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "${filteredAlbums.size} ${if (filteredAlbums.size == 1) "album" else "albums"}",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontFeatureSettings = "tnum",
                            ),
                            color = CodaPalette.TextSecondary,
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            IconButton(
                                onClick = {
                                    if (showSearchField) {
                                        filterQuery = ""
                                        showSearchField = false
                                    } else {
                                        showSearchField = true
                                    }
                                },
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    imageVector = if (showSearchField) Icons.Rounded.Close else Icons.Rounded.Search,
                                    contentDescription = if (showSearchField) "Close filter" else "Filter albums",
                                    tint = if (showSearchField || filterQuery.isNotEmpty()) colors.accent else CodaPalette.TextSecondary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }

                            Box {
                                Row(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 32.dp)
                                        .clip(CircleShape)
                                        .background(CodaPalette.BgSurface)
                                        .border(0.5.dp, CodaPalette.BorderSubtle, CircleShape)
                                        .clickable { sortMenuExpanded = true }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = sortOption.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = CodaPalette.TextSecondary,
                                        maxLines = 1,
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = "Sort albums",
                                        tint = CodaPalette.TextSecondary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                DropdownMenu(
                                    expanded = sortMenuExpanded,
                                    onDismissRequest = { sortMenuExpanded = false },
                                    containerColor = CodaPalette.BgSurfaceElevated,
                                ) {
                                    AlbumSortOption.entries.forEach { opt ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = opt.label,
                                                    color = if (opt == sortOption) colors.accent else CodaPalette.TextPrimary,
                                                    fontWeight = if (opt == sortOption) FontWeight.SemiBold else FontWeight.Normal,
                                                )
                                            },
                                            onClick = {
                                                sortOption = opt
                                                sortMenuExpanded = false
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    AnimatedVisibility(visible = showSearchField || filterQuery.isNotEmpty()) {
                        OutlinedTextField(
                            value = filterQuery,
                            onValueChange = { filterQuery = it },
                            placeholder = {
                                Text(
                                    text = "Filter albums, artists, or years...",
                                    color = CodaPalette.TextMuted,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = CodaPalette.TextMuted,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            trailingIcon = {
                                if (filterQuery.isNotEmpty()) {
                                    IconButton(
                                        onClick = { filterQuery = "" },
                                        modifier = Modifier.size(48.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Clear filter",
                                            tint = CodaPalette.TextSecondary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            },
                            singleLine = true,
                            shape = CircleShape,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = colors.accent,
                                unfocusedBorderColor = CodaPalette.BorderSubtle,
                                focusedContainerColor = CodaPalette.BgSurface,
                                unfocusedContainerColor = CodaPalette.BgSurface,
                                focusedTextColor = CodaPalette.TextPrimary,
                                unfocusedTextColor = CodaPalette.TextPrimary,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AlbumFilterOption.entries.forEach { option ->
                            val selected = filterOption == option
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 32.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) colors.accent else CodaPalette.BgSurface)
                                    .border(
                                        width = 0.5.dp,
                                        color = if (selected) Color.Transparent else CodaPalette.BorderSubtle,
                                        shape = CircleShape,
                                    )
                                    .clickable { filterOption = option }
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = option.label,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    ),
                                    color = if (selected) Color.Black else CodaPalette.TextSecondary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                if (filteredAlbums.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Album,
                            contentDescription = null,
                            tint = CodaPalette.TextMuted,
                            modifier = Modifier.size(44.dp),
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "No albums found",
                            style = MaterialTheme.typography.titleMedium,
                            color = CodaPalette.TextPrimary,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (albums.isEmpty()) {
                                "Scan a music folder to see your albums here."
                            } else {
                                "Try adjusting your search or release filter."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = CodaPalette.TextSecondary,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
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
                        items(
                            items = filteredAlbums,
                            key = { it.key },
                            contentType = { "album" },
                        ) { album ->
                            val isPlayingThis = playbackStatus.isPlaying &&
                                playbackStatus.trackId != null &&
                                album.tracks.any { it.id == playbackStatus.trackId }
                            AlbumGridCard(
                                album = album,
                                isPlaying = isPlayingThis,
                                onClick = { selectedAlbumKey = album.key },
                                onPlayClick = {
                                    if (isPlayingThis) {
                                        viewModel.togglePlayPause()
                                    } else if (album.tracks.isNotEmpty()) {
                                        viewModel.playTrack(
                                            album.tracks.first(),
                                            album.tracks,
                                            "album_${album.key}",
                                        )
                                    }
                                },
                                onQueueClick = { viewModel.enqueueAdd(album.tracks) },
                                onSavePlaylistClick = {
                                    viewModel.saveAlbumAsPlaylist(album) { pl ->
                                        onOpenPlaylist?.invoke(pl.id)
                                    }
                                },
                            )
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
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumGridCard(
    album: AlbumGroup,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onPlayClick: () -> Unit,
    onQueueClick: () -> Unit,
    onSavePlaylistClick: () -> Unit,
) {
    val colors = LocalCodaColors.current
    var showMenu by remember { mutableStateOf(false) }

    val subtitle = remember(album.artist, album.year) {
        buildString {
            append(album.artist)
            if (album.year != null) append(" • ${album.year}")
        }
    }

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
            CodaCoverArt(
                coverArt = album.coverArt,
                title = album.name,
                artist = album.artist,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f),
                cornerRadius = 12.dp,
                iconSize = 36.dp,
            )

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = album.name,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = if (isPlaying) colors.accent else CodaPalette.TextPrimary,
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
        }

        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
            containerColor = CodaPalette.BgSurfaceElevated,
        ) {
            DropdownMenuItem(
                text = { Text(if (isPlaying) "Pause Album" else "Play Album", color = CodaPalette.TextPrimary) },
                onClick = {
                    showMenu = false
                    onPlayClick()
                },
            )
            DropdownMenuItem(
                text = { Text("Add to Queue", color = CodaPalette.TextPrimary) },
                onClick = {
                    showMenu = false
                    onQueueClick()
                },
            )
            DropdownMenuItem(
                text = { Text("Save as Playlist", color = CodaPalette.TextPrimary) },
                onClick = {
                    showMenu = false
                    onSavePlaylistClick()
                },
            )
        }
    }
}

@Composable
fun AlbumDetailScreen(
    album: AlbumGroup,
    viewModel: LibraryViewModel,
    onBack: () -> Unit,
    onPlaylistCreated: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val playbackStatus = rememberPlaybackTrackStatus(viewModel)
    val colors = LocalCodaColors.current
    val albumAccent = remember(album.name, album.artist) {
        getTrackColor(album.name, album.artist).text
    }
    var savedFeedback by remember(album.key) { mutableStateOf(false) }

    val isThisAlbumPlaying = remember(album.tracks, playbackStatus) {
        playbackStatus.isPlaying &&
            playbackStatus.trackId != null &&
            album.tracks.any { it.id == playbackStatus.trackId }
    }

    val durationSummary = remember(album.tracks) { formatTotalDuration(album.tracks) }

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
                    contentDescription = "Back to Albums",
                    tint = CodaPalette.TextPrimary,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { viewModel.enqueueAdd(album.tracks) },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = "Add album to queue",
                        tint = CodaPalette.TextSecondary,
                    )
                }
                IconButton(
                    onClick = {
                        viewModel.saveAlbumAsPlaylist(album) { pl ->
                            savedFeedback = true
                            onPlaylistCreated?.invoke(pl.id)
                        }
                    },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = if (savedFeedback) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.PlaylistAdd,
                        contentDescription = "Save as playlist",
                        tint = if (savedFeedback) colors.accent else CodaPalette.TextSecondary,
                    )
                }
            }
        }

        TrackListContent(
            tracks = album.tracks,
            viewModel = viewModel,
            sourcePlaylistId = "album_${album.key}",
            isAlbumView = true,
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
                                    albumAccent.copy(alpha = 0.20f),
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
                            CodaCoverArt(
                                coverArt = album.coverArt,
                                title = album.name,
                                artist = album.artist,
                                modifier = Modifier.size(124.dp),
                                cornerRadius = 12.dp,
                                iconSize = 42.dp,
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = if (album.isCompilation) "COMPILATION" else album.releaseType.label.uppercase(),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.8.sp,
                                    ),
                                    color = colors.accent,
                                )
                                Text(
                                    text = album.name,
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = CodaPalette.TextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = buildString {
                                        append(album.artist)
                                        if (album.year != null) append(" • ${album.year}")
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
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MinimalPrimaryPillButton(
                                icon = if (isThisAlbumPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                label = if (isThisAlbumPlaying) "Pause" else "Play",
                                accentColor = colors.accent,
                                onClick = {
                                    if (isThisAlbumPlaying) {
                                        viewModel.togglePlayPause()
                                    } else if (album.tracks.isNotEmpty()) {
                                        viewModel.playTrack(
                                            album.tracks.first(),
                                            album.tracks,
                                            "album_${album.key}",
                                        )
                                    }
                                },
                                enabled = album.tracks.isNotEmpty(),
                            )

                            MinimalOutlinedPillButton(
                                icon = Icons.Rounded.Shuffle,
                                label = "Shuffle",
                                onClick = {
                                    viewModel.playShuffle(album.tracks, "album_${album.key}")
                                },
                                enabled = album.tracks.isNotEmpty(),
                            )
                        }
                    }
                }
            },
        )
    }
}
