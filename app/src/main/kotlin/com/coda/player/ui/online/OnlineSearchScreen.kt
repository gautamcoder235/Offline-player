package com.coda.player.ui.online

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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.coda.player.core.model.DownloadStatus
import com.coda.player.core.model.DownloadTaskState
import com.coda.player.core.model.ListenTogetherUiState
import com.coda.player.core.model.OnlineTrackResult
import com.coda.player.core.model.Playlist
import com.coda.player.core.model.Track
import com.coda.player.core.online.OnlineSearchRepository
import com.coda.player.core.ui.components.AnimatedEqualizerBars
import com.coda.player.core.ui.components.CodaPremiumIcons
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.LocalCodaColors
import com.coda.player.ui.library.PlaybackTrackStatus
import com.coda.player.ui.player.CodaMinimalBg
import com.coda.player.ui.player.CodaMinimalCardBg
import com.coda.player.ui.player.CodaMinimalElevatedBg
import com.coda.player.ui.player.CodaMinimalHairline
import com.coda.player.ui.player.CodaMinimalSheetBg
import com.coda.player.ui.player.CodaMinimalTextMuted
import com.coda.player.ui.player.CodaMinimalTextPrimary
import com.coda.player.ui.player.CodaMinimalTextSecondary
import com.coda.player.ui.player.ListenTogetherModalSheet
import com.coda.player.ui.player.ListenTogetherStatusPill
import com.coda.player.ui.player.TrackArtwork
import com.coda.player.ui.player.formatDurationMs
import com.coda.player.viewmodel.DiscoveryChip
import com.coda.player.viewmodel.OnlineAndSettingsViewModel
import com.coda.player.viewmodel.PlayerViewModel
import com.coda.player.viewmodel.PlayerViewModel.Companion.toDomainTrack
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val OnlineCardShape = RoundedCornerShape(12.dp)
private val OnlineThumbShape = RoundedCornerShape(8.dp)

private enum class SearchScope(val label: String) {
    ALL("All"),
    LIBRARY("Library"),
    ONLINE("Online"),
}

@Composable
fun OnlineSearchScreen(
    onlineViewModel: OnlineAndSettingsViewModel = hiltViewModel(),
    playerViewModel: PlayerViewModel = hiltViewModel(),
    onOpenListenTogether: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var localListenTogetherOpen by remember { mutableStateOf(false) }
    val searchQuery by onlineViewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedChip by onlineViewModel.selectedChip.collectAsStateWithLifecycle()
    val discoveryChips by onlineViewModel.discoveryChips.collectAsStateWithLifecycle()
    val forYouSummary by onlineViewModel.forYouSummary.collectAsStateWithLifecycle()
    val results by onlineViewModel.results.collectAsStateWithLifecycle()
    val isSearching by onlineViewModel.isSearching.collectAsStateWithLifecycle()
    val searchError by onlineViewModel.searchError.collectAsStateWithLifecycle()
    val selectedIds by onlineViewModel.selectedIds.collectAsStateWithLifecycle()
    val matchingLibraryTracks by onlineViewModel.matchingLibraryTracks.collectAsStateWithLifecycle()
    val inLibraryResultIds by onlineViewModel.inLibraryResultIds.collectAsStateWithLifecycle()
    val playlists by onlineViewModel.playlists.collectAsStateWithLifecycle()
    val downloadQueue by onlineViewModel.downloadQueue.collectAsStateWithLifecycle()
    val listenTogetherState by playerViewModel.listenTogetherState.collectAsStateWithLifecycle()
    val playbackStatusFlow = remember(playerViewModel) {
        playerViewModel.playbackState
            .map { PlaybackTrackStatus(trackId = it.currentTrack?.id, isPlaying = it.isPlaying) }
            .distinctUntilChanged()
    }
    val initialPlaybackStatus = remember(playerViewModel) {
        val current = playerViewModel.playbackState.value
        PlaybackTrackStatus(trackId = current.currentTrack?.id, isPlaying = current.isPlaying)
    }
    val playbackStatus by playbackStatusFlow.collectAsStateWithLifecycle(initialValue = initialPlaybackStatus)
    val latestResults by rememberUpdatedState(results)

    val findLibraryTrackCallback = remember(onlineViewModel) {
        { item: OnlineTrackResult -> onlineViewModel.findLibraryTrack(item) }
    }
    val onQueryChangeCallback = remember(onlineViewModel) {
        { q: String -> onlineViewModel.updateSearchQuery(q) }
    }
    val onSubmitSearchCallback = remember(onlineViewModel) {
        { q: String -> onlineViewModel.search(q) }
    }
    val onSelectChipCallback = remember(onlineViewModel) {
        { label: String -> onlineViewModel.selectChip(label) }
    }
    val onShuffleForYouCallback = remember(onlineViewModel) {
        { onlineViewModel.shuffleForYouDiscovery() }
    }
    val onPlayOnlineTrackCallback = remember(onlineViewModel, playerViewModel) {
        { onlineTrack: OnlineTrackResult ->
            val currentTrackId = playerViewModel.playbackState.value.currentTrack?.id
            val localMatch = onlineViewModel.findLibraryTrack(onlineTrack)
            val contextTracks = latestResults.map { item ->
                onlineViewModel.findLibraryTrack(item)
                    ?: item.toDomainTrack(streamUrlOverride = onlineViewModel.checkCachedStreamUrl(item))
            }
            if (localMatch != null) {
                if (currentTrackId == localMatch.id) {
                    playerViewModel.togglePlayPause()
                } else {
                    playerViewModel.playTrack(localMatch, contextTracks, PlayerViewModel.ONLINE_SEARCH_PLAYLIST_ID)
                }
            } else {
                val expectedId = "online_${onlineTrack.id}"
                if (currentTrackId == expectedId || currentTrackId == onlineTrack.id) {
                    playerViewModel.togglePlayPause()
                } else {
                    playerViewModel.playOnlineTrackWithUpgrade(onlineTrack, contextTracks)
                }
            }
        }
    }
    val onDownloadTrackCallback = remember(onlineViewModel) {
        { track: OnlineTrackResult -> onlineViewModel.downloadTrack(track) }
    }
    val onToggleSelectionCallback = remember(onlineViewModel) {
        { id: String -> onlineViewModel.toggleSelection(id) }
    }
    val onSelectAllCallback = remember(onlineViewModel) {
        { onlineViewModel.selectAllResults() }
    }
    val onClearSelectionCallback = remember(onlineViewModel) {
        { onlineViewModel.clearSelection() }
    }
    val onBatchDownloadCallback = remember(onlineViewModel) {
        { selected: List<OnlineTrackResult> -> onlineViewModel.batchDownload(selected) }
    }
    val onAddToExistingPlaylistCallback = remember(onlineViewModel) {
        { plId: String, selected: List<OnlineTrackResult> ->
            onlineViewModel.addOnlineTracksToPlaylist(plId, selected)
        }
    }
    val onCreatePlaylistCallback = remember(onlineViewModel) {
        { name: String, desc: String?, color: String?, selected: List<OnlineTrackResult> ->
            onlineViewModel.createPlaylistFromOnlineTracks(name, selected, desc, color)
        }
    }
    val onPlayLibraryTrackCallback = remember(playerViewModel) {
        { track: Track, queue: List<Track> ->
            if (playerViewModel.playbackState.value.currentTrack?.id == track.id) {
                playerViewModel.togglePlayPause()
            } else {
                playerViewModel.playTrack(track, queue)
            }
        }
    }
    val openListenTogetherCallback = remember(onOpenListenTogether) {
        onOpenListenTogether ?: { localListenTogetherOpen = true }
    }
    val onAddOnlineToRoomQueueCallback = remember(playerViewModel) {
        { track: OnlineTrackResult ->
            playerViewModel.addOnlineTrackToRoomQueue(track)
            Unit
        }
    }
    val onAddLibraryToRoomQueueCallback = remember(playerViewModel) {
        { track: Track ->
            playerViewModel.addTrackToRoomQueue(track)
            Unit
        }
    }

    OnlineSearchScreenContent(
        searchQuery = searchQuery,
        selectedChip = selectedChip,
        discoveryChips = discoveryChips,
        forYouSummary = forYouSummary,
        results = results,
        isSearching = isSearching,
        searchError = searchError,
        selectedIds = selectedIds,
        matchingLibraryTracks = matchingLibraryTracks,
        inLibraryResultIds = inLibraryResultIds,
        playlists = playlists,
        downloadQueue = downloadQueue,
        activeTrackId = playbackStatus.trackId,
        isPlaybackPlaying = playbackStatus.isPlaying,
        findLibraryTrack = findLibraryTrackCallback,
        onQueryChange = onQueryChangeCallback,
        onSubmitSearch = onSubmitSearchCallback,
        onSelectChip = onSelectChipCallback,
        onShuffleForYou = onShuffleForYouCallback,
        onPlayOnlineTrack = onPlayOnlineTrackCallback,
        onDownloadTrack = onDownloadTrackCallback,
        onToggleSelection = onToggleSelectionCallback,
        onSelectAll = onSelectAllCallback,
        onClearSelection = onClearSelectionCallback,
        onBatchDownload = onBatchDownloadCallback,
        onAddToExistingPlaylist = onAddToExistingPlaylistCallback,
        onCreatePlaylist = onCreatePlaylistCallback,
        onPlayLibraryTrack = onPlayLibraryTrackCallback,
        listenTogetherState = listenTogetherState,
        onOpenListenTogether = openListenTogetherCallback,
        onAddOnlineToRoomQueue = onAddOnlineToRoomQueueCallback,
        onAddLibraryToRoomQueue = onAddLibraryToRoomQueueCallback,
        modifier = modifier,
    )

    if (onOpenListenTogether == null) {
        ListenTogetherModalSheet(
            isOpen = localListenTogetherOpen,
            onDismiss = { localListenTogetherOpen = false },
            viewModel = playerViewModel,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OnlineSearchScreenContent(
    searchQuery: String,
    selectedChip: String,
    results: List<OnlineTrackResult>,
    isSearching: Boolean,
    searchError: String?,
    selectedIds: Set<String>,
    matchingLibraryTracks: List<Track>,
    inLibraryResultIds: Set<String>,
    playlists: List<Playlist>,
    downloadQueue: List<DownloadTaskState>,
    activeTrackId: String?,
    isPlaybackPlaying: Boolean,
    findLibraryTrack: (OnlineTrackResult) -> Track?,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: (String) -> Unit,
    onSelectChip: (String) -> Unit,
    onPlayOnlineTrack: (OnlineTrackResult) -> Unit,
    onDownloadTrack: (OnlineTrackResult) -> Unit,
    onToggleSelection: (String) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onBatchDownload: (List<OnlineTrackResult>) -> Unit,
    onAddToExistingPlaylist: (String, List<OnlineTrackResult>) -> Unit,
    onCreatePlaylist: (String, String?, String?, List<OnlineTrackResult>) -> Unit,
    onPlayLibraryTrack: ((Track, List<Track>) -> Unit)? = null,
    discoveryChips: List<DiscoveryChip> = OnlineAndSettingsViewModel.DISCOVERY_CHIPS,
    forYouSummary: String = "",
    onShuffleForYou: () -> Unit = {},
    listenTogetherState: ListenTogetherUiState = ListenTogetherUiState(),
    onOpenListenTogether: () -> Unit = {},
    onAddOnlineToRoomQueue: ((OnlineTrackResult) -> Unit)? = null,
    onAddLibraryToRoomQueue: ((Track) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCodaColors.current
    val accentColor = colors.accent
    var scope by rememberSaveable { mutableStateOf(SearchScope.ALL) }
    var playlistMenuOpen by remember { mutableStateOf(false) }
    var showNewPlaylistSheet by remember { mutableStateOf(false) }

    val trimmedQuery = searchQuery.trim()
    val hasSelection = selectedIds.isNotEmpty()

    val selectedTracks = remember(selectedIds, results) {
        if (selectedIds.isEmpty()) emptyList() else results.filter { it.id in selectedIds }
    }

    val (downloadByQuery, downloadByTitleArtist) = remember(downloadQueue) {
        if (downloadQueue.isEmpty()) {
            emptyMap<String, DownloadTaskState>() to emptyMap<String, DownloadTaskState>()
        } else {
            val byQuery = HashMap<String, DownloadTaskState>(downloadQueue.size)
            val byTitleArtist = HashMap<String, DownloadTaskState>(downloadQueue.size)
            for (item in downloadQueue) {
                val q = item.queryOrUrl.trim().lowercase()
                if (q.isNotEmpty()) byQuery[q] = item
                if (item.title.isNotBlank() || item.artist.isNotBlank()) {
                    byTitleArtist["${item.title.trim().lowercase()}|${item.artist.trim().lowercase()}"] = item
                }
            }
            byQuery to byTitleArtist
        }
    }

    fun resolveDownloadState(track: OnlineTrackResult): DownloadTaskState? {
        if (downloadByQuery.isEmpty() && downloadByTitleArtist.isEmpty()) return null
        val keyQuery = "${track.artistName} - ${track.trackName}".trim().lowercase()
        return downloadByQuery[keyQuery]
            ?: downloadByTitleArtist["${track.trackName.trim().lowercase()}|${track.artistName.trim().lowercase()}"]
    }

    fun isOnlineTrackPlaying(track: OnlineTrackResult): Boolean {
        if (!isPlaybackPlaying || activeTrackId == null) return false
        if (activeTrackId == "online_${track.id}" || activeTrackId == track.id) {
            return true
        }
        if (track.id in inLibraryResultIds) {
            val libMatch = findLibraryTrack(track)
            return libMatch != null && libMatch.id == activeTrackId
        }
        return false
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CodaMinimalBg),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Minimal Header + Search Pill + Segmented Toggle + Discovery Chips
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Search",
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.5).sp,
                        ),
                        color = CodaMinimalTextPrimary,
                    )

                    if (listenTogetherState.isActive) {
                        ListenTogetherStatusPill(
                            state = listenTogetherState,
                            onClick = onOpenListenTogether,
                        )
                    } else {
                        Row(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 36.dp)
                                .clip(CircleShape)
                                .background(CodaMinimalSheetBg)
                                .border(0.5.dp, CodaMinimalHairline, CircleShape)
                                .clickable(onClick = onOpenListenTogether)
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Podcasts,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = "Listen Together",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = CodaMinimalTextPrimary,
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = "Songs, artists, albums, or lyrics...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = CodaMinimalTextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = CodaMinimalTextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    onQueryChange("")
                                    onSelectChip(OnlineAndSettingsViewModel.DEFAULT_CHIP_LABEL)
                                },
                                modifier = Modifier.size(44.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear search",
                                    tint = CodaMinimalTextSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmitSearch(searchQuery) }),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = CodaMinimalSheetBg,
                        unfocusedContainerColor = CodaMinimalSheetBg,
                        focusedBorderColor = accentColor.copy(alpha = 0.65f),
                        unfocusedBorderColor = CodaMinimalHairline,
                        focusedTextColor = CodaMinimalTextPrimary,
                        unfocusedTextColor = CodaMinimalTextPrimary,
                        cursorColor = accentColor,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                // Subtle Segmented Scope Toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CodaMinimalSheetBg)
                        .border(0.5.dp, CodaMinimalHairline, RoundedCornerShape(12.dp))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SearchScope.entries.forEach { tab ->
                        val active = scope == tab
                        val countSuffix = if (tab == SearchScope.LIBRARY && trimmedQuery.isNotEmpty()) {
                            " (${matchingLibraryTracks.size})"
                        } else {
                            ""
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 36.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (active) CodaMinimalCardBg else Color.Transparent)
                                .clickable { scope = tab }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "${tab.label}$countSuffix",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = if (active) CodaMinimalTextPrimary else CodaMinimalTextMuted,
                                maxLines = 1,
                            )
                        }
                    }
                }

                // Dynamic Interest & Discovery Chips (shown when browsing All or Online)
                if (scope != SearchScope.LIBRARY) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        discoveryChips.forEach { chip ->
                            val active = selectedChip.equals(chip.label, ignoreCase = true)
                            val isForYouChip = chip.label.equals(OnlineAndSettingsViewModel.FOR_YOU_CHIP_LABEL, ignoreCase = true)
                            Row(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 36.dp)
                                    .clip(CircleShape)
                                    .background(if (active) accentColor else CodaMinimalSheetBg)
                                    .border(
                                        0.5.dp,
                                        if (active) accentColor else CodaMinimalHairline,
                                        CircleShape,
                                    )
                                    .clickable { onSelectChip(chip.label) }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                if (isForYouChip) {
                                    Icon(
                                        imageVector = CodaPremiumIcons.SparkleStar,
                                        contentDescription = null,
                                        tint = if (active) Color.Black else accentColor,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                                Text(
                                    text = chip.label,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    ),
                                    color = if (active) Color.Black else CodaMinimalTextSecondary,
                                )
                            }
                        }
                    }

                    if (
                        selectedChip.equals(OnlineAndSettingsViewModel.FOR_YOU_CHIP_LABEL, ignoreCase = true) &&
                        trimmedQuery.isEmpty()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(CodaMinimalSheetBg)
                                .border(0.5.dp, CodaMinimalHairline, RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = forYouSummary.ifBlank { "Personalized picks based on your listening" },
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                                color = CodaMinimalTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 10.dp),
                            )
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(accentColor.copy(alpha = 0.14f))
                                    .border(0.5.dp, accentColor.copy(alpha = 0.35f), CircleShape)
                                    .clickable(enabled = !isSearching, onClick = onShuffleForYou)
                                    .padding(horizontal = 11.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shuffle,
                                    contentDescription = "Shuffle For You Mix",
                                    tint = accentColor,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "New Mix",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = accentColor,
                                )
                            }
                        }
                    }
                }
            }

            // Results Body
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when (scope) {
                    SearchScope.LIBRARY -> {
                        if (matchingLibraryTracks.isEmpty()) {
                            EmptySearchState(
                                title = if (trimmedQuery.isEmpty()) "Your library is empty" else "No library matches",
                                subtitle = if (trimmedQuery.isEmpty()) {
                                    "Scan your device in Library or download songs online."
                                } else {
                                    "No tracks, artists, albums, or lyrics matched \"$trimmedQuery\"."
                                },
                            )
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                item(key = "lib_only_hdr", contentType = "section_header") {
                                    Text(
                                        text = "YOUR LIBRARY (${matchingLibraryTracks.size})",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            letterSpacing = 0.8.sp,
                                        ),
                                        color = CodaMinimalTextMuted,
                                        modifier = Modifier.padding(bottom = 4.dp),
                                    )
                                }
                                itemsIndexed(
                                    items = matchingLibraryTracks,
                                    key = { _, t -> "lib_only_${t.id}" },
                                    contentType = { _, _ -> "library_track_card" },
                                ) { _, track ->
                                    val isPlayingThis = isPlaybackPlaying && activeTrackId == track.id
                                    LibrarySearchResultCard(
                                        track = track,
                                        isPlayingThis = isPlayingThis,
                                        accentColor = accentColor,
                                        onPlay = {
                                            onPlayLibraryTrack?.invoke(track, matchingLibraryTracks)
                                        },
                                    )
                                }
                            }
                        }
                    }

                    SearchScope.ALL, SearchScope.ONLINE -> {
                        val showLibMatchesInUnified = scope == SearchScope.ALL &&
                            trimmedQuery.isNotEmpty() &&
                            matchingLibraryTracks.isNotEmpty()
                        val unifiedLibPreview = remember(showLibMatchesInUnified, matchingLibraryTracks) {
                            if (showLibMatchesInUnified) matchingLibraryTracks.take(6) else emptyList()
                        }

                        when {
                            isSearching && !showLibMatchesInUnified -> {
                                OnlineSearchSkeleton()
                            }

                            searchError != null && !showLibMatchesInUnified -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = CodaPalette.Danger,
                                        modifier = Modifier.size(40.dp),
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        text = "Search error",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = CodaMinimalTextPrimary,
                                    )
                                    Text(
                                        text = searchError,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = CodaMinimalTextSecondary,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                    Spacer(Modifier.height(16.dp))
                                    Row(
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 44.dp)
                                            .clip(CircleShape)
                                            .background(accentColor)
                                            .clickable {
                                                onSubmitSearch(
                                                    searchQuery.ifBlank { OnlineAndSettingsViewModel.DEFAULT_CHIP_LABEL },
                                                )
                                            }
                                            .padding(horizontal = 20.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            tint = Color.Black,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = "Retry",
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                            color = Color.Black,
                                        )
                                    }
                                }
                            }

                            results.isEmpty() && unifiedLibPreview.isEmpty() -> {
                                EmptySearchState(
                                    title = "No songs found",
                                    subtitle = "Try another song title, artist, or discovery chip.",
                                )
                            }

                            else -> {
                                val resultsListState = rememberLazyListState()
                                var lastScrolledKey by rememberSaveable { mutableStateOf("$trimmedQuery|${scope.name}") }
                                LaunchedEffect(trimmedQuery, scope) {
                                    val nextKey = "$trimmedQuery|${scope.name}"
                                    if (lastScrolledKey != nextKey) {
                                        lastScrolledKey = nextKey
                                        resultsListState.scrollToItem(0)
                                    }
                                }
                                LazyColumn(
                                    state = resultsListState,
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = 4.dp,
                                        bottom = if (selectedIds.isNotEmpty()) 96.dp else 28.dp,
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    // Unified view: matching Your Library tracks first when searching
                                    if (unifiedLibPreview.isNotEmpty()) {
                                        item(key = "unified_lib_hdr", contentType = "section_header") {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 4.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = "YOUR LIBRARY (${matchingLibraryTracks.size})",
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontWeight = FontWeight.SemiBold,
                                                        letterSpacing = 0.8.sp,
                                                    ),
                                                    color = CodaMinimalTextMuted,
                                                )
                                                if (matchingLibraryTracks.size > unifiedLibPreview.size) {
                                                    Text(
                                                        text = "See all",
                                                        style = MaterialTheme.typography.labelLarge.copy(
                                                            fontWeight = FontWeight.SemiBold,
                                                        ),
                                                        color = accentColor,
                                                        modifier = Modifier
                                                            .clip(CircleShape)
                                                            .clickable { scope = SearchScope.LIBRARY }
                                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                                    )
                                                }
                                            }
                                        }

                                        itemsIndexed(
                                            items = unifiedLibPreview,
                                            key = { _, t -> "unified_lib_${t.id}" },
                                            contentType = { _, _ -> "library_track_card" },
                                        ) { _, track ->
                                            val isPlayingThis = isPlaybackPlaying && activeTrackId == track.id
                                            LibrarySearchResultCard(
                                                track = track,
                                                isPlayingThis = isPlayingThis,
                                                accentColor = accentColor,
                                                showRoomQueueAction = listenTogetherState.isActive && onAddLibraryToRoomQueue != null,
                                                onAddToRoomQueue = { onAddLibraryToRoomQueue?.invoke(track) },
                                                onPlay = {
                                                    onPlayLibraryTrack?.invoke(track, matchingLibraryTracks)
                                                },
                                            )
                                        }
                                    }

                                    if (results.isNotEmpty()) {
                                        item(key = "online_results_hdr", contentType = "section_header") {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 4.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = "ONLINE (${results.size})",
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontWeight = FontWeight.SemiBold,
                                                        letterSpacing = 0.8.sp,
                                                    ),
                                                    color = CodaMinimalTextMuted,
                                                )
                                                Text(
                                                    text = if (selectedIds.size == results.size) "Deselect All" else "Select All",
                                                    style = MaterialTheme.typography.labelLarge.copy(
                                                        fontWeight = FontWeight.SemiBold,
                                                    ),
                                                    color = accentColor,
                                                    modifier = Modifier
                                                        .clip(CircleShape)
                                                        .clickable {
                                                            if (selectedIds.size == results.size) {
                                                                onClearSelection()
                                                            } else {
                                                                onSelectAll()
                                                            }
                                                        }
                                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                                )
                                            }
                                        }

                                        itemsIndexed(
                                            items = results,
                                            key = { idx, item -> "online_${item.id}_$idx" },
                                            contentType = { _, _ -> "online_track_card" },
                                        ) { _, track ->
                                            val inLib = track.id in inLibraryResultIds
                                            val dlState = resolveDownloadState(track)
                                            val playingThis = isOnlineTrackPlaying(track)
                                            val isSelected = track.id in selectedIds

                                            OnlineTrackResultCard(
                                                track = track,
                                                isSelected = isSelected,
                                                hasSelection = hasSelection,
                                                isPlayingThis = playingThis,
                                                inLibrary = inLib,
                                                downloadState = dlState,
                                                accentColor = accentColor,
                                                showRoomQueueAction = listenTogetherState.isActive && onAddOnlineToRoomQueue != null,
                                                onAddToRoomQueue = { onAddOnlineToRoomQueue?.invoke(track) },
                                                onPlayOnlineTrack = onPlayOnlineTrack,
                                                onToggleSelection = onToggleSelection,
                                                onDownload = onDownloadTrack,
                                            )
                                        }
                                    } else if (isSearching) {
                                        item(key = "online_loading_inline", contentType = "loading") {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 24.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                CircularProgressIndicator(
                                                    color = accentColor,
                                                    modifier = Modifier.size(26.dp),
                                                    strokeWidth = 2.5.dp,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Floating Batch Action Bar when items multi-selected
        if (selectedIds.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(CodaMinimalElevatedBg)
                    .border(0.5.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "${selectedIds.size} selected",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = CodaMinimalTextPrimary,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )

                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 38.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                        .clickable { onBatchDownload(selectedTracks) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        tint = Color.Black,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Download",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color.Black,
                    )
                }

                Box {
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 38.dp)
                            .clip(CircleShape)
                            .background(CodaMinimalCardBg)
                            .border(0.5.dp, CodaMinimalHairline, CircleShape)
                            .clickable { playlistMenuOpen = true }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlaylistAdd,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Playlist",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = CodaMinimalTextPrimary,
                        )
                    }

                    DropdownMenu(
                        expanded = playlistMenuOpen,
                        onDismissRequest = { playlistMenuOpen = false },
                        modifier = Modifier.background(CodaMinimalElevatedBg),
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "New Playlist with selected",
                                    color = accentColor,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    tint = accentColor,
                                )
                            },
                            onClick = {
                                playlistMenuOpen = false
                                showNewPlaylistSheet = true
                            },
                        )
                        if (playlists.isNotEmpty()) {
                            playlists.forEach { pl ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = "${pl.name} (${pl.trackIds.size})",
                                            color = CodaMinimalTextPrimary,
                                        )
                                    },
                                    onClick = {
                                        playlistMenuOpen = false
                                        onAddToExistingPlaylist(pl.id, selectedTracks)
                                    },
                                )
                            }
                        }
                    }
                }

                IconButton(
                    onClick = onClearSelection,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear selection",
                        tint = CodaMinimalTextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }

    if (showNewPlaylistSheet) {
        CreatePlaylistFromOnlineSheet(
            selectedCount = selectedTracks.size,
            onDismiss = { showNewPlaylistSheet = false },
            onCreate = { name, desc, color ->
                showNewPlaylistSheet = false
                onCreatePlaylist(name, desc, color, selectedTracks)
            },
        )
    }
}

@Composable
private fun LibrarySearchResultCard(
    track: Track,
    isPlayingThis: Boolean,
    accentColor: Color,
    showRoomQueueAction: Boolean = false,
    onAddToRoomQueue: () -> Unit = {},
    onPlay: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 60.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (isPlayingThis) CodaMinimalCardBg else CodaMinimalSheetBg)
            .border(
                0.5.dp,
                if (isPlayingThis) accentColor.copy(alpha = 0.45f) else CodaMinimalHairline,
                RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onPlay)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TrackArtwork(
            coverArt = track.coverArt,
            title = track.title,
            artist = track.artist,
            cornerRadius = 8.dp,
            iconSize = 20.dp,
            modifier = Modifier.size(48.dp),
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = if (isPlayingThis) accentColor else CodaMinimalTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${track.artist} • ${track.durationStr}",
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = CodaMinimalTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (isPlayingThis) {
            AnimatedEqualizerBars(isPlaying = true, barColor = accentColor)
        } else {
            Icon(
                imageVector = Icons.Rounded.LibraryMusic,
                contentDescription = "Local track",
                tint = CodaMinimalTextMuted,
                modifier = Modifier.size(16.dp),
            )
        }

        if (showRoomQueueAction) {
            IconButton(
                onClick = onAddToRoomQueue,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                    contentDescription = "Add to room queue",
                    tint = accentColor,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        IconButton(
            onClick = onPlay,
            modifier = Modifier.size(44.dp),
        ) {
            Icon(
                imageVector = if (isPlayingThis) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlayingThis) "Pause" else "Play",
                tint = if (isPlayingThis) accentColor else CodaMinimalTextPrimary,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun OnlineTrackResultCard(
    track: OnlineTrackResult,
    isSelected: Boolean,
    hasSelection: Boolean,
    isPlayingThis: Boolean,
    inLibrary: Boolean,
    downloadState: DownloadTaskState?,
    accentColor: Color,
    showRoomQueueAction: Boolean = false,
    onAddToRoomQueue: () -> Unit = {},
    onPlayOnlineTrack: (OnlineTrackResult) -> Unit,
    onToggleSelection: (String) -> Unit,
    onDownload: (OnlineTrackResult) -> Unit,
) {
    val onCardClick = remember(track, hasSelection, onPlayOnlineTrack, onToggleSelection) {
        {
            if (hasSelection) {
                onToggleSelection(track.id)
            } else {
                onPlayOnlineTrack(track)
            }
        }
    }
    val onPlayClick = remember(track, onPlayOnlineTrack) {
        { onPlayOnlineTrack(track) }
    }
    val onLongClick = remember(track.id, onToggleSelection) {
        { onToggleSelection(track.id) }
    }
    val onDownloadClick = remember(track, onDownload) {
        { onDownload(track) }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 60.dp)
            .clip(OnlineCardShape)
            .background(
                when {
                    isSelected -> accentColor.copy(alpha = 0.14f)
                    isPlayingThis -> CodaMinimalCardBg
                    else -> CodaMinimalSheetBg
                },
            )
            .border(
                0.5.dp,
                when {
                    isSelected -> accentColor.copy(alpha = 0.50f)
                    isPlayingThis -> accentColor.copy(alpha = 0.45f)
                    else -> CodaMinimalHairline
                },
                OnlineCardShape,
            )
            .combinedClickable(
                onClick = onCardClick,
                onLongClick = onLongClick,
            )
            .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (hasSelection || isSelected) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) accentColor else Color.Transparent)
                    .border(
                        1.5.dp,
                        if (isSelected) accentColor else CodaMinimalTextMuted,
                        CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Selected",
                        tint = Color.Black,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }

        val thumbnailUrl = remember(track.artworkUrl) {
            OnlineSearchRepository.listThumbnailArtworkUrl(track.artworkUrl)
        }
        TrackArtwork(
            coverArt = thumbnailUrl,
            title = track.trackName,
            artist = track.artistName,
            shape = OnlineThumbShape,
            iconSize = 20.dp,
            modifier = Modifier.size(48.dp),
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = track.trackName,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = if (isPlayingThis) accentColor else CodaMinimalTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val dur = remember(track.durationMs) { formatDurationMs(track.durationMs) }
            Text(
                text = "${track.artistName} • $dur",
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = CodaMinimalTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Play, Room Queue & Download Touch Buttons (44dp+ targets with clean spacing)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (showRoomQueueAction) {
                IconButton(
                    onClick = onAddToRoomQueue,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlaylistAdd,
                        contentDescription = "Add to room queue",
                        tint = accentColor,
                        modifier = Modifier.size(21.dp),
                    )
                }
            }
            IconButton(
                onClick = onPlayClick,
                modifier = Modifier.size(44.dp),
            ) {
                if (isPlayingThis) {
                    AnimatedEqualizerBars(isPlaying = true, barColor = accentColor)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Play track",
                        tint = CodaMinimalTextPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            OnlineDownloadIconButton(
                inLibrary = inLibrary,
                downloadState = downloadState,
                accentColor = accentColor,
                onDownload = onDownloadClick,
            )
        }
    }
}

@Composable
private fun OnlineDownloadIconButton(
    inLibrary: Boolean,
    downloadState: DownloadTaskState?,
    accentColor: Color,
    onDownload: () -> Unit,
) {
    val isCompleted = inLibrary || downloadState?.status == DownloadStatus.COMPLETED
    val isInProgress = downloadState != null &&
        (downloadState.status == DownloadStatus.QUEUED ||
            downloadState.status == DownloadStatus.RESOLVING ||
            downloadState.status == DownloadStatus.DOWNLOADING ||
            downloadState.status == DownloadStatus.TAGGING)

    IconButton(
        onClick = { if (!isCompleted && !isInProgress) onDownload() },
        enabled = !isCompleted && !isInProgress,
        modifier = Modifier.size(44.dp),
    ) {
        when {
            isInProgress -> {
                CircularProgressIndicator(
                    color = accentColor,
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                )
            }
            isCompleted -> {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "In Library",
                    tint = accentColor,
                    modifier = Modifier.size(20.dp),
                )
            }
            else -> {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = "Download",
                    tint = CodaMinimalTextSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun EmptySearchState(
    title: String,
    subtitle: String,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.MusicNote,
            contentDescription = null,
            tint = CodaMinimalTextMuted,
            modifier = Modifier.size(42.dp),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = CodaMinimalTextPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = CodaMinimalTextMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun OnlineSearchSkeleton() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        repeat(6) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(CodaMinimalSheetBg),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreatePlaylistFromOnlineSheet(
    selectedCount: Int,
    onDismiss: () -> Unit,
    onCreate: (name: String, description: String?, colorHex: String) -> Unit,
) {
    val colors = LocalCodaColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var selectedColor by remember { mutableStateOf(OnlineAndSettingsViewModel.PRESET_PLAYLIST_COLORS.first()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CodaMinimalSheetBg,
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
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "New Playlist",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = CodaMinimalTextPrimary,
                )
                Text(
                    text = "Includes $selectedCount selected track(s).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CodaMinimalTextSecondary,
                )
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text("Title") },
                placeholder = { Text("My Playlist") },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                singleLine = true,
                label = { Text("Description (Optional)") },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OnlineAndSettingsViewModel.PRESET_PLAYLIST_COLORS.forEach { hex ->
                    val parsed = remember(hex, colors.accent) {
                        runCatching { Color(android.graphics.Color.parseColor(hex)) }
                            .getOrDefault(colors.accent)
                    }
                    val active = selectedColor == hex
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(parsed)
                            .border(
                                width = if (active) 2.5.dp else 0.dp,
                                color = if (active) Color.White else Color.Transparent,
                                shape = CircleShape,
                            )
                            .clickable { selectedColor = hex },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Cancel",
                        style = MaterialTheme.typography.labelLarge,
                        color = CodaMinimalTextSecondary,
                    )
                }
                Spacer(Modifier.width(8.dp))
                val canCreate = name.isNotBlank()
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .clip(CircleShape)
                        .background(if (canCreate) colors.accent else colors.accent.copy(alpha = 0.4f))
                        .clickable(enabled = canCreate) {
                            onCreate(name.trim(), description.trim().ifEmpty { null }, selectedColor)
                        }
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Create",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color.Black,
                    )
                }
            }
        }
    }
}
