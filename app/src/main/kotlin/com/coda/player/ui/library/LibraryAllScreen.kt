package com.coda.player.ui.library

import android.Manifest
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.coda.player.core.model.AlbumGroup
import com.coda.player.core.model.ArtistGroup
import com.coda.player.core.model.Playlist
import com.coda.player.core.model.SmartPlaylistRuleType
import com.coda.player.core.model.Track
import com.coda.player.core.ui.components.AnimatedEqualizerBars
import com.coda.player.core.ui.components.CodaPremiumIcons
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.LocalCodaColors
import com.coda.player.navigation.LibrarySubTab
import com.coda.player.viewmodel.LibraryViewModel
import com.coda.player.viewmodel.SmartPlaylistItem

private data class QuickShortcutTile(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val gradientStart: Color,
    val gradientEnd: Color,
    val coverArt: String? = null,
    val playlistCovers: List<String> = emptyList(),
    val isPlaying: Boolean = false,
    val onClick: () -> Unit,
)

private data class MixCardStyle(
    val badge: String,
    val accent: Color,
    val gradStart: Color,
    val gradEnd: Color,
    val icon: ImageVector,
)

/**
 * Spotify-style engaging default hub displayed under Library filter pills when `All` is selected.
 * Surfaces quick-pick tiles, personalized auto-mixes, user playlists, artists/albums, and quick songs.
 */
@Composable
fun LibraryAllScreen(
    modifier: Modifier = Modifier,
    viewModel: LibraryViewModel = hiltViewModel(),
    onOpenSubTab: (LibrarySubTab) -> Unit,
    onSelectPlaylist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onCreatePlaylist: () -> Unit,
    onOpenOnlineSearch: (() -> Unit)? = null,
    onOpenDiscoverRadio: (() -> Unit)? = null,
) {
    val tracks by viewModel.tracks.collectAsStateWithLifecycle()
    val displayedTracks by viewModel.displayedTracks.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val smartPlaylists by viewModel.smartPlaylists.collectAsStateWithLifecycle()
    val dailyMixes by viewModel.dailyMixes.collectAsStateWithLifecycle()
    val likedIds by viewModel.likedIds.collectAsStateWithLifecycle()
    val topTracks by viewModel.topTracks.collectAsStateWithLifecycle()
    val albums by viewModel.albumGroups.collectAsStateWithLifecycle()
    val artists by viewModel.artistGroups.collectAsStateWithLifecycle()
    val listeningInsights by viewModel.listeningInsights.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val playbackStatus = rememberPlaybackTrackStatus(viewModel)
    val colors = LocalCodaColors.current

    var selectedMixId by rememberSaveable { mutableStateOf<String?>(null) }
    var showInsightsSheet by rememberSaveable { mutableStateOf(false) }
    var contextMenuTrack by remember { mutableStateOf<Track?>(null) }
    var tracksForPlaylistSheet by remember { mutableStateOf<List<Track>>(emptyList()) }
    var tracksToDelete by remember { mutableStateOf<List<Track>>(emptyList()) }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.addMusicDirectory(uri)
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            viewModel.scanLibrary()
        }
    }

    val requestScan: () -> Unit = {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        audioPermissionLauncher.launch(permission)
    }

    val tracksById = remember(tracks) { tracks.associateBy { it.id } }
    val likedTracks = remember(tracks, likedIds) { tracks.filter { it.id in likedIds } }
    val madeForYouMixes = remember(dailyMixes, smartPlaylists) {
        val nonEmptySmart = smartPlaylists.filter { it.tracks.isNotEmpty() }
        (dailyMixes + nonEmptySmart).distinctBy { it.id }
    }
    val activeMix = remember(madeForYouMixes, selectedMixId) {
        selectedMixId?.let { id -> madeForYouMixes.firstOrNull { it.id == id } }
    }

    BackHandler(enabled = activeMix != null) {
        selectedMixId = null
    }

    if (activeMix != null) {
        SmartPlaylistDetailScreen(
            smartPlaylist = activeMix,
            viewModel = viewModel,
            onBack = { selectedMixId = null },
        )
        return
    }

    if (tracks.isEmpty() && playlists.isEmpty()) {
        LibraryEmptyState(
            hasSearchFilter = false,
            isScanning = isScanning,
            onAddFolderClick = { folderPicker.launch(null) },
            onScanDeviceClick = requestScan,
            onClearSearchClick = {},
            onOpenOnlineSearch = onOpenOnlineSearch,
            modifier = modifier.fillMaxSize(),
        )
        return
    }

    val featuredArtists = remember(artists) {
        artists.filter { !it.isChannelOrLabel }.ifEmpty { artists }.take(10)
    }
    val featuredAlbums = remember(albums) {
        albums.sortedByDescending { it.dateAdded }.take(10)
    }
    val quickPickSongs = remember(displayedTracks, tracks) {
        (displayedTracks.ifEmpty { tracks }).take(4)
    }

    val shortcutTiles = remember(
        likedTracks,
        topTracks,
        smartPlaylists,
        playlists,
        tracksById,
        featuredAlbums,
        playbackStatus,
        colors.accent,
    ) {
        buildShortcutTiles(
            likedTracks = likedTracks,
            topTracks = topTracks,
            smartPlaylists = smartPlaylists,
            playlists = playlists,
            tracksById = tracksById,
            albums = featuredAlbums,
            playbackStatus = playbackStatus,
            accentColor = colors.accent,
            onOpenSubTab = onOpenSubTab,
            onSelectPlaylist = onSelectPlaylist,
            onOpenMix = { mixId -> selectedMixId = mixId },
            onOpenAlbum = onOpenAlbum,
        )
    }

    val listState = rememberLazyListState()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(CodaPalette.BgOled),
    ) {
        val shortcutColumns = if (maxWidth >= 600.dp) 3 else 2

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // 1. Spotify-style Quick-Access Shortcut Grid
            if (shortcutTiles.isNotEmpty()) {
                item(key = "quick_shortcuts_grid", contentType = "shortcut_grid") {
                    QuickShortcutsGrid(
                        tiles = shortcutTiles,
                        columns = shortcutColumns,
                    )
                }
            }

            if (listeningInsights.hasHistory) {
                item(key = "sound_capsule_banner", contentType = "insights_banner") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        colors.accent.copy(alpha = 0.16f),
                                        CodaPalette.BgSurfaceElevated,
                                    ),
                                ),
                            )
                            .border(0.5.dp, colors.accentBorder, RoundedCornerShape(14.dp))
                            .clickable { showInsightsSheet = true }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.accent.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoGraph,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Sound Capsule",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = CodaPalette.TextPrimary,
                            )
                            Text(
                                text = "${com.coda.player.core.library.AffinityEngine.formatListeningTime(listeningInsights.totalListeningSec)} • ${listeningInsights.currentStreakDays}d streak • ${listeningInsights.peakTimeOfDay}",
                                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                color = CodaPalette.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = "Open Sound Capsule",
                            tint = colors.accent,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            // 2. Made For You (Daily Mixes + Smart Auto-Mixes)
            if (madeForYouMixes.isNotEmpty()) {
                item(key = "made_for_you_section", contentType = "mix_carousel") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionHeaderRow(
                            title = "Made For You",
                            subtitle = "Curated mixes from your local library",
                            actionLabel = "See all",
                            onActionClick = { onOpenSubTab(LibrarySubTab.PLAYLISTS) },
                        )

                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (onOpenDiscoverRadio != null) {
                                item(key = "discover_radio_card", contentType = "discover_card") {
                                    DiscoverRadioCard(onClick = onOpenDiscoverRadio)
                                }
                            }

                            itemsIndexed(
                                items = madeForYouMixes,
                                key = { _, mix -> mix.id },
                                contentType = { _, _ -> "mix_card" },
                            ) { index, mix ->
                                val isPlayingThis = playbackStatus.isPlaying &&
                                    playbackStatus.trackId != null &&
                                    mix.tracks.any { it.id == playbackStatus.trackId }

                                MadeForYouMixCard(
                                    item = mix,
                                    index = index,
                                    isPlaying = isPlayingThis,
                                    onClick = { selectedMixId = mix.id },
                                    onPlayClick = {
                                        if (isPlayingThis) {
                                            viewModel.togglePlayPause()
                                        } else if (mix.tracks.isNotEmpty()) {
                                            viewModel.playTrack(mix.tracks.first(), mix.tracks, mix.id)
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // 3. Your Playlists Mosaic Carousel
            item(key = "your_playlists_section", contentType = "playlists_carousel") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeaderRow(
                        title = "Your Playlists",
                        subtitle = if (playlists.isEmpty()) "Build your first mix" else "${playlists.size} ${if (playlists.size == 1) "playlist" else "playlists"}",
                        actionLabel = if (playlists.isNotEmpty()) "Manage" else "Create",
                        onActionClick = {
                            if (playlists.isNotEmpty()) onOpenSubTab(LibrarySubTab.PLAYLISTS) else onCreatePlaylist()
                        },
                    )

                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(
                            items = playlists,
                            key = { "pl_${it.id}" },
                            contentType = { "playlist_card" },
                        ) { playlist ->
                            val plTracks = remember(playlist.trackIds, tracksById) {
                                playlist.trackIds.mapNotNull { tracksById[it] }
                            }
                            val covers = remember(plTracks) {
                                plTracks.mapNotNull { it.coverArt?.takeIf(String::isNotBlank) }.distinct()
                            }
                            val isPlayingThis = playbackStatus.isPlaying &&
                                playbackStatus.trackId != null &&
                                plTracks.any { it.id == playbackStatus.trackId }

                            PlaylistCarouselCard(
                                playlist = playlist,
                                trackCovers = covers,
                                isPlaying = isPlayingThis,
                                hasTracks = plTracks.isNotEmpty(),
                                onClick = { onSelectPlaylist(playlist.id) },
                                onPlayClick = {
                                    if (isPlayingThis) {
                                        viewModel.togglePlayPause()
                                    } else if (plTracks.isNotEmpty()) {
                                        viewModel.playTrack(plTracks.first(), plTracks, playlist.id)
                                    }
                                },
                            )
                        }

                        item(key = "create_playlist_card", contentType = "create_playlist") {
                            CreatePlaylistCarouselCard(onClick = onCreatePlaylist)
                        }
                    }
                }
            }

            // 4. Jump Back In — Artists
            if (featuredArtists.isNotEmpty()) {
                item(key = "jump_artists_section", contentType = "artists_carousel") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionHeaderRow(
                            title = "Jump Back In",
                            subtitle = "Artists from your collection",
                            actionLabel = "Artists",
                            onActionClick = { onOpenSubTab(LibrarySubTab.ARTISTS) },
                        )

                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            items(
                                items = featuredArtists,
                                key = { "art_${it.normalizedKey}" },
                                contentType = { "artist_circle" },
                            ) { artist ->
                                val isPlayingArtist = playbackStatus.isPlaying &&
                                    playbackStatus.trackId != null &&
                                    artist.tracks.any { it.id == playbackStatus.trackId }

                                ArtistAvatarCard(
                                    artist = artist,
                                    isPlaying = isPlayingArtist,
                                    onClick = { onOpenArtist(artist.normalizedKey) },
                                )
                            }
                        }
                    }
                }
            }

            // 5. Albums Shelf
            if (featuredAlbums.isNotEmpty()) {
                item(key = "featured_albums_section", contentType = "albums_carousel") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionHeaderRow(
                            title = "Albums",
                            subtitle = "${albums.size} ${if (albums.size == 1) "release" else "releases"}",
                            actionLabel = "Albums",
                            onActionClick = { onOpenSubTab(LibrarySubTab.ALBUMS) },
                        )

                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(
                                items = featuredAlbums,
                                key = { "alb_${it.key}" },
                                contentType = { "album_card" },
                            ) { album ->
                                val isPlayingAlbum = playbackStatus.isPlaying &&
                                    playbackStatus.trackId != null &&
                                    album.tracks.any { it.id == playbackStatus.trackId }

                                AlbumCarouselCard(
                                    album = album,
                                    isPlaying = isPlayingAlbum,
                                    onClick = { onOpenAlbum(album.key) },
                                    onPlayClick = {
                                        if (isPlayingAlbum) {
                                            viewModel.togglePlayPause()
                                        } else if (album.tracks.isNotEmpty()) {
                                            viewModel.playTrack(album.tracks.first(), album.tracks, "album:${album.key}")
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // 6. Quick Pick Songs
            if (quickPickSongs.isNotEmpty()) {
                item(key = "quick_songs_header", contentType = "section_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "Your Songs",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = CodaPalette.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${tracks.size} tracks in library",
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                                color = CodaPalette.TextSecondary,
                                maxLines = 1,
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(colors.accent.copy(alpha = 0.14f))
                                    .border(0.5.dp, colors.accent.copy(alpha = 0.35f), CircleShape)
                                    .clickable { viewModel.playTasteWeightedRandom() }
                                    .padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shuffle,
                                    contentDescription = "Play random for your taste",
                                    tint = colors.accent,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "For You",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = colors.accent,
                                )
                            }

                            Text(
                                text = "All ${tracks.size}",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.accent,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { onOpenSubTab(LibrarySubTab.SONGS) }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                itemsIndexed(
                    items = quickPickSongs,
                    key = { _, track -> "quick_song_${track.id}" },
                    contentType = { _, _ -> "track" },
                ) { index, track ->
                    val isCurrent = playbackStatus.trackId == track.id
                    val fullQueue = displayedTracks.ifEmpty { tracks }
                    TrackRowItem(
                        track = track,
                        index = index,
                        isCurrent = isCurrent,
                        isPlaying = playbackStatus.isPlaying,
                        isLiked = track.id in likedIds,
                        isSelected = false,
                        inSelectionMode = false,
                        isFlashing = false,
                        searchQuery = "",
                        onClick = {
                            if (isCurrent) {
                                viewModel.togglePlayPause()
                            } else {
                                viewModel.playTrack(track, fullQueue, "all")
                            }
                        },
                        onLongClick = { contextMenuTrack = track },
                        onToggleSelect = {},
                        onToggleLike = { viewModel.toggleLike(track.id) },
                        onMoreClick = { contextMenuTrack = track },
                    )
                }

                if (tracks.size > quickPickSongs.size) {
                    item(key = "see_all_songs_footer", contentType = "see_all_button") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.Start,
                        ) {
                            Row(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 40.dp)
                                    .clip(CircleShape)
                                    .background(CodaPalette.BgSurface)
                                    .border(0.5.dp, CodaPalette.BorderSubtle, CircleShape)
                                    .clickable { onOpenSubTab(LibrarySubTab.SONGS) }
                                    .padding(horizontal = 16.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "Browse all ${tracks.size} songs",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = CodaPalette.TextPrimary,
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val activeQueue = displayedTracks.ifEmpty { tracks }
    LibraryTrackModalsHost(
        viewModel = viewModel,
        displayTracks = activeQueue,
        sourcePlaylistId = "all",
        customPlaylist = null,
        canReorder = false,
        contextMenuTrack = contextMenuTrack,
        onDismissContextMenu = { contextMenuTrack = null },
        tracksForPlaylistSheet = tracksForPlaylistSheet,
        onUpdateTracksForPlaylistSheet = { tracksForPlaylistSheet = it },
        tracksToDelete = tracksToDelete,
        onUpdateTracksToDelete = { tracksToDelete = it },
    )

    ListeningInsightsSheet(
        isOpen = showInsightsSheet,
        insights = listeningInsights,
        onPlayTrack = { track, list ->
            showInsightsSheet = false
            viewModel.playTrack(track, list, "sound_capsule")
        },
        onDismiss = { showInsightsSheet = false },
    )
}

@Composable
private fun SectionHeaderRow(
    title: String,
    subtitle: String? = null,
    actionLabel: String? = null,
    highlightAction: Boolean = false,
    onActionClick: (() -> Unit)? = null,
) {
    val colors = LocalCodaColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = CodaPalette.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                    color = CodaPalette.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (!actionLabel.isNullOrBlank() && onActionClick != null) {
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = if (highlightAction) colors.accent else CodaPalette.TextSecondary,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onActionClick)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun QuickShortcutsGrid(
    tiles: List<QuickShortcutTile>,
    columns: Int,
) {
    val rows = remember(tiles, columns) { tiles.chunked(columns.coerceAtLeast(1)) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        rows.forEach { rowTiles ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowTiles.forEach { tile ->
                    QuickShortcutCard(
                        tile = tile,
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat((columns - rowTiles.size).coerceAtLeast(0)) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun QuickShortcutCard(
    tile: QuickShortcutTile,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCodaColors.current
    Row(
        modifier = modifier
            .height(58.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(CodaPalette.BgSurfaceElevated)
            .border(
                width = 0.5.dp,
                color = if (tile.isPlaying) colors.accent.copy(alpha = 0.45f) else CodaPalette.BorderSubtle,
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(onClick = tile.onClick)
            .padding(end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when {
            tile.playlistCovers.size >= 4 || !tile.coverArt.isNullOrBlank() -> {
                CodaMosaicCoverArt(
                    coverArt = tile.coverArt,
                    trackCovers = tile.playlistCovers,
                    title = tile.title,
                    subtitle = tile.subtitle,
                    accentColor = tile.gradientStart,
                    modifier = Modifier.size(58.dp),
                    cornerRadius = 0.dp,
                    iconSize = 20.dp,
                )
            }
            else -> {
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .background(
                            Brush.linearGradient(
                                colors = listOf(tile.gradientStart, tile.gradientEnd),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = tile.icon,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = tile.title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = if (tile.isPlaying) colors.accent else CodaPalette.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = tile.subtitle,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 12.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = CodaPalette.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (tile.isPlaying) {
            AnimatedEqualizerBars(
                isPlaying = true,
                barColor = colors.accent,
                height = 14.dp,
            )
        }
    }
}

@Composable
private fun DiscoverRadioCard(
    onClick: () -> Unit,
) {
    val colors = LocalCodaColors.current
    Column(
        modifier = Modifier
            .width(152.dp)
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(152.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            Color(0xFF1ED760),
                            Color(0xFF0E7490),
                            Color(0xFF1E1B4B),
                        ),
                    ),
                )
                .border(0.5.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(14.dp)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "ONLINE RADIO",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp,
                        ),
                        color = Color.White,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.Black.copy(alpha = 0.42f))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                    Icon(
                        imageVector = CodaPremiumIcons.SparkleStar,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }

                Column(
                    modifier = Modifier.padding(end = 36.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "Discover Mix",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 19.sp,
                        ),
                        color = Color.White,
                        maxLines = 2,
                    )
                    Text(
                        text = "Unheard picks",
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                        color = Color.White.copy(alpha = 0.85f),
                        maxLines = 1,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(colors.accent),
            )

            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 10.dp, bottom = 12.dp)
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(colors.accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shuffle,
                    contentDescription = "Open Discover Mix",
                    tint = Color.Black,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Text(
            text = "Fresh random tracks based on your taste",
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 12.sp,
                lineHeight = 16.sp,
            ),
            color = CodaPalette.TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MadeForYouMixCard(
    item: SmartPlaylistItem,
    index: Int,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onPlayClick: () -> Unit,
) {
    val colors = LocalCodaColors.current
    val style = remember(item.id, item.ruleType, index, colors.accent) {
        resolveMixStyle(item, index, colors.accent)
    }
    val sampleCover = remember(item.tracks) {
        item.tracks.firstOrNull { !it.coverArt.isNullOrBlank() }?.coverArt
    }

    Column(
        modifier = Modifier
            .width(152.dp)
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(152.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(
                    Brush.linearGradient(
                        colors = listOf(style.gradStart, style.gradEnd, CodaPalette.BgSurface),
                    ),
                )
                .border(0.5.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(14.dp)),
        ) {
            if (!sampleCover.isNullOrBlank()) {
                CodaCoverArt(
                    coverArt = sampleCover,
                    title = item.title,
                    artist = item.subtitle,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 14.dp,
                    iconSize = 28.dp,
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    style.gradStart.copy(alpha = 0.78f),
                                    CodaPalette.BgOled.copy(alpha = 0.88f),
                                ),
                            ),
                        ),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = style.badge,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp,
                        ),
                        color = Color.White,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.Black.copy(alpha = 0.45f))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                    Icon(
                        imageVector = style.icon,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(16.dp),
                    )
                }

                Column(
                    modifier = Modifier.padding(end = 38.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 19.sp,
                        ),
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${item.tracks.size} ${if (item.tracks.size == 1) "track" else "tracks"}",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 12.sp,
                            fontFeatureSettings = "tnum",
                        ),
                        color = Color.White.copy(alpha = 0.82f),
                        maxLines = 1,
                    )
                }
            }

            // Bottom accent bar like Spotify Daily Mix
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(style.accent),
            )

            // Instant Play / Pause pill
            if (item.tracks.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 10.dp, bottom = 12.dp)
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(style.accent)
                        .clickable(onClick = onPlayClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause ${item.title}" else "Play ${item.title}",
                        tint = contrastOnColor(style.accent),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        Text(
            text = item.subtitle,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 12.sp,
                lineHeight = 16.sp,
            ),
            color = CodaPalette.TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PlaylistCarouselCard(
    playlist: Playlist,
    trackCovers: List<String>,
    isPlaying: Boolean,
    hasTracks: Boolean,
    onClick: () -> Unit,
    onPlayClick: () -> Unit,
) {
    val colors = LocalCodaColors.current
    val accent = parseHexColor(playlist.coverColor, colors.accent)

    Column(
        modifier = Modifier
            .width(146.dp)
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(modifier = Modifier.size(146.dp)) {
            CodaMosaicCoverArt(
                coverArt = playlist.coverArt,
                trackCovers = trackCovers,
                title = playlist.name,
                subtitle = "",
                accentColor = accent,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 12.dp,
                iconSize = 32.dp,
            )
            if (hasTracks) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(colors.accent)
                        .clickable(onClick = onPlayClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause ${playlist.name}" else "Play ${playlist.name}",
                        tint = Color.Black,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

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
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 12.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = CodaPalette.TextSecondary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun CreatePlaylistCarouselCard(onClick: () -> Unit) {
    val colors = LocalCodaColors.current
    Column(
        modifier = Modifier
            .width(146.dp)
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(146.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(CodaPalette.BgSurface)
                .border(0.8.dp, CodaPalette.BorderSubtle, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(colors.accentMuted),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Create playlist",
                    tint = colors.accent,
                    modifier = Modifier.size(26.dp),
                )
            }
        }
        Text(
            text = "Create Playlist",
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = CodaPalette.TextPrimary,
            maxLines = 1,
        )
        Text(
            text = "Group tracks your way",
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
            color = CodaPalette.TextSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun ArtistAvatarCard(
    artist: ArtistGroup,
    isPlaying: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalCodaColors.current
    val coverArt = remember(artist.tracks) {
        artist.tracks.firstOrNull { !it.coverArt.isNullOrBlank() }?.coverArt
    }

    Column(
        modifier = Modifier
            .width(96.dp)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CodaCoverArt(
            coverArt = coverArt,
            title = artist.name,
            artist = artist.name,
            modifier = Modifier
                .size(88.dp)
                .clip(CircleShape)
                .border(
                    width = if (isPlaying) 2.dp else 0.5.dp,
                    color = if (isPlaying) colors.accent else CodaPalette.BorderSubtle,
                    shape = CircleShape,
                ),
            cornerRadius = 44.dp,
            iconSize = 26.dp,
        )

        Text(
            text = artist.name,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = if (isPlaying) colors.accent else CodaPalette.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        Text(
            text = "${artist.tracks.size} ${if (artist.tracks.size == 1) "song" else "songs"}",
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
            color = CodaPalette.TextSecondary,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun AlbumCarouselCard(
    album: AlbumGroup,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onPlayClick: () -> Unit,
) {
    val colors = LocalCodaColors.current
    Column(
        modifier = Modifier
            .width(138.dp)
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(modifier = Modifier.size(138.dp)) {
            CodaCoverArt(
                coverArt = album.coverArt,
                title = album.name,
                artist = album.artist,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 12.dp,
                iconSize = 30.dp,
            )
            if (album.tracks.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(colors.accent)
                        .clickable(onClick = onPlayClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause ${album.name}" else "Play ${album.name}",
                        tint = Color.Black,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
        }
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
            text = album.artist,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
            color = CodaPalette.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun buildShortcutTiles(
    likedTracks: List<Track>,
    topTracks: List<Track>,
    smartPlaylists: List<SmartPlaylistItem>,
    playlists: List<Playlist>,
    tracksById: Map<String, Track>,
    albums: List<AlbumGroup>,
    playbackStatus: PlaybackTrackStatus,
    accentColor: Color,
    onOpenSubTab: (LibrarySubTab) -> Unit,
    onSelectPlaylist: (String) -> Unit,
    onOpenMix: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
): List<QuickShortcutTile> {
    val result = mutableListOf<QuickShortcutTile>()

    val likedPlaying = playbackStatus.isPlaying &&
        playbackStatus.trackId != null &&
        likedTracks.any { it.id == playbackStatus.trackId }
    result += QuickShortcutTile(
        id = "shortcut_liked",
        title = "Liked Songs",
        subtitle = "${likedTracks.size} ${if (likedTracks.size == 1) "song" else "songs"}",
        icon = Icons.Rounded.Favorite,
        gradientStart = Color(0xFF5B3DF5),
        gradientEnd = Color(0xFF3A7BD5),
        isPlaying = likedPlaying,
        onClick = { onOpenSubTab(LibrarySubTab.LIKED) },
    )

    val topPlaying = playbackStatus.isPlaying &&
        playbackStatus.trackId != null &&
        topTracks.any { it.id == playbackStatus.trackId }
    result += QuickShortcutTile(
        id = "shortcut_top",
        title = "Top Played",
        subtitle = "${topTracks.size} ranked",
        icon = CodaPremiumIcons.PulseWave,
        gradientStart = Color(0xFFF59E0B),
        gradientEnd = Color(0xFFB45309),
        isPlaying = topPlaying,
        onClick = { onOpenSubTab(LibrarySubTab.TOP) },
    )

    for (pl in playlists.take(2)) {
        val plTracks = pl.trackIds.mapNotNull { tracksById[it] }
        val covers = plTracks.mapNotNull { it.coverArt?.takeIf(String::isNotBlank) }.distinct()
        val plPlaying = playbackStatus.isPlaying &&
            playbackStatus.trackId != null &&
            plTracks.any { it.id == playbackStatus.trackId }
        val accent = parseHexColor(pl.coverColor, accentColor)
        result += QuickShortcutTile(
            id = "shortcut_pl_${pl.id}",
            title = pl.name,
            subtitle = "${pl.trackIds.size} songs",
            icon = CodaPremiumIcons.LibraryFilled,
            gradientStart = accent,
            gradientEnd = CodaPalette.BgSurface,
            coverArt = pl.coverArt,
            playlistCovers = covers,
            isPlaying = plPlaying,
            onClick = { onSelectPlaylist(pl.id) },
        )
    }

    val smartOrder = listOf(
        SmartPlaylistRuleType.RECENTLY_PLAYED to Triple(Icons.Rounded.History, Color(0xFF10B981), Color(0xFF0F766E)),
        SmartPlaylistRuleType.RECENTLY_ADDED to Triple(CodaPremiumIcons.SparkleStar, Color(0xFF06B6D4), Color(0xFF1D4ED8)),
        SmartPlaylistRuleType.NEVER_PLAYED to Triple(CodaPremiumIcons.VinylDisc, Color(0xFF9333EA), Color(0xFFBE185D)),
    )
    for ((rule, visuals) in smartOrder) {
        if (result.size >= 6) break
        val mix = smartPlaylists.firstOrNull { it.ruleType == rule } ?: continue
        if (mix.tracks.isEmpty()) continue
        val mixPlaying = playbackStatus.isPlaying &&
            playbackStatus.trackId != null &&
            mix.tracks.any { it.id == playbackStatus.trackId }
        result += QuickShortcutTile(
            id = "shortcut_${mix.id}",
            title = mix.title,
            subtitle = "${mix.tracks.size} tracks",
            icon = visuals.first,
            gradientStart = visuals.second,
            gradientEnd = visuals.third,
            isPlaying = mixPlaying,
            onClick = { onOpenMix(mix.id) },
        )
    }

    for (album in albums) {
        if (result.size >= 6) break
        val albumPlaying = playbackStatus.isPlaying &&
            playbackStatus.trackId != null &&
            album.tracks.any { it.id == playbackStatus.trackId }
        result += QuickShortcutTile(
            id = "shortcut_album_${album.key}",
            title = album.name,
            subtitle = album.artist,
            icon = CodaPremiumIcons.VinylDisc,
            gradientStart = accentColor,
            gradientEnd = CodaPalette.BgSurface,
            coverArt = album.coverArt,
            isPlaying = albumPlaying,
            onClick = { onOpenAlbum(album.key) },
        )
    }

    return result.take(6)
}

private fun resolveMixStyle(
    item: SmartPlaylistItem,
    index: Int,
    primaryAccent: Color,
): MixCardStyle {
    return when {
        item.id == "mix:daily_1" -> MixCardStyle(
            badge = "DAILY MIX 1",
            accent = primaryAccent,
            gradStart = Color(0xFF059669),
            gradEnd = Color(0xFF064E3B),
            icon = CodaPremiumIcons.SparkleStar,
        )
        item.id == "mix:daily_2" -> MixCardStyle(
            badge = "DAILY MIX 2",
            accent = Color(0xFF38BDF8),
            gradStart = Color(0xFF0284C7),
            gradEnd = Color(0xFF1E3A8A),
            icon = CodaPremiumIcons.SparkleStar,
        )
        item.id == "mix:late_night" -> MixCardStyle(
            badge = "CHILL MIX",
            accent = Color(0xFFA78BFA),
            gradStart = Color(0xFF6D28D9),
            gradEnd = Color(0xFF31105A),
            icon = CodaPremiumIcons.VinylDisc,
        )
        item.ruleType == SmartPlaylistRuleType.RECENTLY_ADDED -> MixCardStyle(
            badge = "RECENTLY ADDED",
            accent = primaryAccent,
            gradStart = Color(0xFF0D9488),
            gradEnd = Color(0xFF134E4A),
            icon = CodaPremiumIcons.SparkleStar,
        )
        item.ruleType == SmartPlaylistRuleType.RECENTLY_PLAYED -> MixCardStyle(
            badge = "RECENTLY PLAYED",
            accent = Color(0xFF22D3EE),
            gradStart = Color(0xFF0891B2),
            gradEnd = Color(0xFF164E63),
            icon = Icons.Rounded.History,
        )
        item.ruleType == SmartPlaylistRuleType.NEVER_PLAYED -> MixCardStyle(
            badge = "DISCOVERY",
            accent = Color(0xFFE879F9),
            gradStart = Color(0xFF9333EA),
            gradEnd = Color(0xFF701A75),
            icon = CodaPremiumIcons.VinylDisc,
        )
        item.ruleType == SmartPlaylistRuleType.MOST_PLAYED -> MixCardStyle(
            badge = "HEAVY ROTATION",
            accent = CodaPalette.Gold,
            gradStart = Color(0xFFD97706),
            gradEnd = Color(0xFF78350F),
            icon = CodaPremiumIcons.PulseWave,
        )
        else -> {
            val fallbackAccents = listOf(CodaPalette.Gold, primaryAccent, Color(0xFF38BDF8), Color(0xFFE879F9))
            val accent = fallbackAccents[index % fallbackAccents.size]
            MixCardStyle(
                badge = "TOP PLAYED",
                accent = accent,
                gradStart = Color(0xFFB45309),
                gradEnd = Color(0xFF451A03),
                icon = CodaPremiumIcons.PulseWave,
            )
        }
    }
}
