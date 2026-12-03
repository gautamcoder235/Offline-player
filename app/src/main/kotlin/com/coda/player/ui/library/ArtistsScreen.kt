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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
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
import com.coda.player.core.model.ArtistGroup
import com.coda.player.core.ui.components.CodaToastHost
import com.coda.player.core.ui.components.getTrackColor
import com.coda.player.core.ui.components.rememberCodaToastHostState
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.LocalCodaColors
import com.coda.player.viewmodel.LibraryViewModel

enum class ArtistCategoryFilter(val label: String) {
    ARTISTS("Artists"),
    MULTI("2+ Songs"),
    CHANNELS("Channels"),
    ALL("All"),
}

enum class ArtistSortOption(val label: String) {
    TRACKS_DESC("Most Songs"),
    NAME("Name (A–Z)"),
    ALBUMS_DESC("Most Albums"),
}

enum class ArtistCreditTab(val label: String) {
    ALL("All"),
    LEAD("Lead"),
    FEATURES("Features"),
}

@Composable
fun ArtistsScreen(
    modifier: Modifier = Modifier,
    viewModel: LibraryViewModel = hiltViewModel(),
    initialArtistKey: String? = null,
    onArtistNavConsumed: (() -> Unit)? = null,
    onOpenPlaylist: ((String) -> Unit)? = null,
) {
    val artists by viewModel.artistGroups.collectAsStateWithLifecycle()
    val playbackStatus = rememberPlaybackTrackStatus(viewModel)
    val colors = LocalCodaColors.current
    val shellHandlesToasts = LocalShellHandlesToastsAndConsent.current
    val toastHostState = rememberCodaToastHostState()

    var selectedArtistKey by rememberSaveable(initialArtistKey) { mutableStateOf(initialArtistKey) }
    LaunchedEffect(initialArtistKey) {
        if (!initialArtistKey.isNullOrBlank()) {
            selectedArtistKey = initialArtistKey
            onArtistNavConsumed?.invoke()
        }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var showSearchField by rememberSaveable { mutableStateOf(false) }
    var categoryFilter by rememberSaveable { mutableStateOf(ArtistCategoryFilter.ARTISTS) }
    var sortOption by rememberSaveable { mutableStateOf(ArtistSortOption.TRACKS_DESC) }
    var sortMenuExpanded by remember { mutableStateOf(false) }

    val gridState = rememberLazyGridState()

    if (!shellHandlesToasts) {
        LaunchedEffect(viewModel) {
            viewModel.toastEvents.collect { msg ->
                toastHostState.show(msg.title, msg.subtitle, msg.coverArt, msg.durationMs)
            }
        }
    }

    val selectedArtist = remember(artists, selectedArtistKey) {
        selectedArtistKey?.let { key -> artists.firstOrNull { it.normalizedKey == key } }
    }

    BackHandler(enabled = selectedArtist != null) {
        selectedArtistKey = null
    }

    val filteredArtists = remember(artists, query, categoryFilter, sortOption) {
        val q = query.trim().lowercase()
        val filtered = artists.filter { artist ->
            val catOk = when (categoryFilter) {
                ArtistCategoryFilter.ARTISTS -> !artist.isChannelOrLabel
                ArtistCategoryFilter.MULTI -> !artist.isChannelOrLabel && artist.tracks.size >= 2
                ArtistCategoryFilter.CHANNELS -> artist.isChannelOrLabel
                ArtistCategoryFilter.ALL -> true
            }
            if (!catOk) return@filter false
            if (q.isEmpty()) return@filter true
            artist.name.lowercase().contains(q)
        }

        when (sortOption) {
            ArtistSortOption.TRACKS_DESC -> filtered.sortedWith(
                compareByDescending<ArtistGroup> { it.tracks.size }.thenBy { it.name.lowercase() },
            )
            ArtistSortOption.ALBUMS_DESC -> filtered.sortedWith(
                compareByDescending<ArtistGroup> { it.albumCount }.thenByDescending { it.tracks.size },
            )
            ArtistSortOption.NAME -> filtered.sortedBy { it.name.lowercase() }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CodaPalette.BgOled),
    ) {
        if (selectedArtist != null) {
            ArtistDetailScreen(
                artist = selectedArtist,
                viewModel = viewModel,
                onBack = { selectedArtistKey = null },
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
                            text = "${filteredArtists.size} ${if (filteredArtists.size == 1) "artist" else "artists"}",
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
                                        query = ""
                                        showSearchField = false
                                    } else {
                                        showSearchField = true
                                    }
                                },
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    imageVector = if (showSearchField) Icons.Rounded.Close else Icons.Rounded.Search,
                                    contentDescription = if (showSearchField) "Close filter" else "Filter artists",
                                    tint = if (showSearchField || query.isNotEmpty()) colors.accent else CodaPalette.TextSecondary,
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
                                        contentDescription = "Sort artists",
                                        tint = CodaPalette.TextSecondary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                DropdownMenu(
                                    expanded = sortMenuExpanded,
                                    onDismissRequest = { sortMenuExpanded = false },
                                    containerColor = CodaPalette.BgSurfaceElevated,
                                ) {
                                    ArtistSortOption.entries.forEach { opt ->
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

                    AnimatedVisibility(visible = showSearchField || query.isNotEmpty()) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = {
                                Text(
                                    text = "Filter artists...",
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
                                if (query.isNotEmpty()) {
                                    IconButton(
                                        onClick = { query = "" },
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
                        ArtistCategoryFilter.entries.forEach { cat ->
                            val selected = categoryFilter == cat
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
                                    .clickable { categoryFilter = cat }
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = cat.label,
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

                if (filteredArtists.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Person,
                            contentDescription = null,
                            tint = CodaPalette.TextMuted,
                            modifier = Modifier.size(44.dp),
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "No artists found",
                            style = MaterialTheme.typography.titleMedium,
                            color = CodaPalette.TextPrimary,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Try switching the category filter or clearing your search.",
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
                            items = filteredArtists,
                            key = { it.normalizedKey },
                            contentType = { "artist" },
                        ) { artist ->
                            val isPlayingThis = playbackStatus.isPlaying &&
                                playbackStatus.trackId != null &&
                                artist.tracks.any { it.id == playbackStatus.trackId }
                            ArtistGridCard(
                                artist = artist,
                                isPlaying = isPlayingThis,
                                onClick = { selectedArtistKey = artist.normalizedKey },
                                onPlayClick = {
                                    if (isPlayingThis) {
                                        viewModel.togglePlayPause()
                                    } else if (artist.tracks.isNotEmpty()) {
                                        viewModel.playTrack(
                                            artist.tracks.first(),
                                            artist.tracks,
                                            "artist_${artist.normalizedKey}",
                                        )
                                    }
                                },
                                onQueueClick = { viewModel.enqueueAdd(artist.tracks) },
                                onSavePlaylistClick = {
                                    viewModel.saveArtistAsPlaylist(artist) { pl ->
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
private fun ArtistGridCard(
    artist: ArtistGroup,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onPlayClick: () -> Unit,
    onQueueClick: () -> Unit,
    onSavePlaylistClick: () -> Unit,
) {
    val colors = LocalCodaColors.current
    var showMenu by remember { mutableStateOf(false) }

    val subtitle = remember(artist.tracks.size, artist.albumCount) {
        "${artist.tracks.size} ${if (artist.tracks.size == 1) "song" else "songs"} • ${artist.albumCount} ${if (artist.albumCount == 1) "album" else "albums"}"
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { showMenu = true },
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CodaCoverArt(
                coverArt = artist.coverArt,
                title = artist.name,
                artist = "Artist",
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f),
                cornerRadius = 12.dp,
                iconSize = 36.dp,
            )

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = artist.name,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = if (isPlaying) colors.accent else CodaPalette.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                    color = CodaPalette.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }

        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
            containerColor = CodaPalette.BgSurfaceElevated,
        ) {
            DropdownMenuItem(
                text = { Text(if (isPlaying) "Pause Artist" else "Play Artist", color = CodaPalette.TextPrimary) },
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
fun ArtistDetailScreen(
    artist: ArtistGroup,
    viewModel: LibraryViewModel,
    onBack: () -> Unit,
    onPlaylistCreated: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val playbackStatus = rememberPlaybackTrackStatus(viewModel)
    val colors = LocalCodaColors.current
    val artistAccent = remember(artist.name) { getTrackColor(artist.name, "Artist").text }

    var selectedTab by rememberSaveable(artist.normalizedKey) { mutableStateOf(ArtistCreditTab.ALL) }
    var savedFeedback by remember(artist.normalizedKey) { mutableStateOf(false) }

    val displayedTracks = remember(artist, selectedTab) {
        when (selectedTab) {
            ArtistCreditTab.ALL -> artist.tracks
            ArtistCreditTab.LEAD -> artist.leadTracks
            ArtistCreditTab.FEATURES -> artist.collabTracks
        }
    }

    val isThisArtistPlaying = remember(artist.tracks, playbackStatus) {
        playbackStatus.isPlaying &&
            playbackStatus.trackId != null &&
            artist.tracks.any { it.id == playbackStatus.trackId }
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
                    contentDescription = "Back to Artists",
                    tint = CodaPalette.TextPrimary,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { viewModel.enqueueAdd(displayedTracks) },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = "Add to queue",
                        tint = CodaPalette.TextSecondary,
                    )
                }
                IconButton(
                    onClick = {
                        viewModel.saveArtistAsPlaylist(artist) { pl ->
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
            tracks = displayedTracks,
            viewModel = viewModel,
            sourcePlaylistId = "artist_${artist.normalizedKey}",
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
                                    artistAccent.copy(alpha = 0.20f),
                                    CodaPalette.BgOled,
                                ),
                            ),
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            CodaCoverArt(
                                coverArt = artist.coverArt,
                                title = artist.name,
                                artist = "Artist",
                                modifier = Modifier.size(104.dp),
                                cornerRadius = 12.dp,
                                iconSize = 40.dp,
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = if (artist.isChannelOrLabel) "CHANNEL" else "ARTIST",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.8.sp,
                                    ),
                                    color = colors.accent,
                                )
                                Text(
                                    text = artist.name,
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = CodaPalette.TextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${artist.tracks.size} songs • ${artist.albumCount} albums",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = CodaPalette.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        if (artist.collabTracks.isNotEmpty()) {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val counts = mapOf(
                                    ArtistCreditTab.ALL to artist.tracks.size,
                                    ArtistCreditTab.LEAD to artist.leadTracks.size,
                                    ArtistCreditTab.FEATURES to artist.collabTracks.size,
                                )
                                ArtistCreditTab.entries.forEach { tab ->
                                    val selected = selectedTab == tab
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
                                            .clickable { selectedTab = tab }
                                            .padding(horizontal = 14.dp, vertical = 6.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "${tab.label} (${counts[tab] ?: 0})",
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

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MinimalPrimaryPillButton(
                                icon = if (isThisArtistPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                label = if (isThisArtistPlaying) "Pause" else "Play",
                                accentColor = colors.accent,
                                onClick = {
                                    if (isThisArtistPlaying) {
                                        viewModel.togglePlayPause()
                                    } else if (displayedTracks.isNotEmpty()) {
                                        viewModel.playTrack(
                                            displayedTracks.first(),
                                            displayedTracks,
                                            "artist_${artist.normalizedKey}",
                                        )
                                    }
                                },
                                enabled = displayedTracks.isNotEmpty(),
                            )

                            MinimalOutlinedPillButton(
                                icon = Icons.Rounded.Shuffle,
                                label = "Shuffle",
                                onClick = {
                                    viewModel.playShuffle(displayedTracks, "artist_${artist.normalizedKey}")
                                },
                                enabled = displayedTracks.isNotEmpty(),
                            )
                        }
                    }
                }
            },
        )
    }
}
