package com.coda.player.ui.library

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.coda.player.core.model.Playlist
import com.coda.player.core.model.Track
import com.coda.player.core.ui.components.CodaToastHost
import com.coda.player.core.ui.components.rememberCodaToastHostState
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.LocalCodaColors
import com.coda.player.viewmodel.LibrarySortField
import com.coda.player.viewmodel.LibraryViewModel

@Composable
fun SongsScreen(
    modifier: Modifier = Modifier,
    viewModel: LibraryViewModel = hiltViewModel(),
    showSearchBar: Boolean = true,
    onOpenOnlineSearch: (() -> Unit)? = null,
) {
    val allTracks by viewModel.tracks.collectAsStateWithLifecycle()
    val displayedTracks by viewModel.displayedTracks.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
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

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CodaPalette.BgOled),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (showSearchBar) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = viewModel::setSearchQuery,
                    placeholder = {
                        Text(
                            text = "Search songs, artists, albums, or lyrics...",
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
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { viewModel.setSearchQuery("") },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear search",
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
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }

            if (displayedTracks.isEmpty()) {
                LibraryEmptyState(
                    hasSearchFilter = searchQuery.isNotBlank() && allTracks.isNotEmpty(),
                    isScanning = isScanning,
                    onAddFolderClick = { folderPicker.launch(null) },
                    onScanDeviceClick = requestScan,
                    onClearSearchClick = { viewModel.setSearchQuery("") },
                    onOpenOnlineSearch = onOpenOnlineSearch,
                    modifier = Modifier.weight(1f),
                )
            } else {
                TrackListContent(
                    tracks = displayedTracks,
                    viewModel = viewModel,
                    sourcePlaylistId = "all",
                    modifier = Modifier.weight(1f),
                )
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

@Composable
fun TrackListContent(
    tracks: List<Track>,
    viewModel: LibraryViewModel,
    sourcePlaylistId: String? = null,
    modifier: Modifier = Modifier,
    isAlbumView: Boolean = false,
    isTopTracksView: Boolean = false,
    customPlaylist: Playlist? = null,
    useViewModelSort: Boolean = true,
    showActionBar: Boolean = true,
    showInlineReorderArrows: Boolean = false,
    headerContent: (@Composable () -> Unit)? = null,
    emptyContent: (@Composable () -> Unit)? = null,
    showPlayActionsInActionBar: Boolean = (headerContent == null),
) {
    val likedIds by viewModel.likedIds.collectAsStateWithLifecycle()
    val playbackStatus = rememberPlaybackTrackStatus(viewModel)
    val selectedTrackIds by viewModel.selectedTrackIds.collectAsStateWithLifecycle()
    val locateTrackFlashId by viewModel.locateTrackFlashId.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val vmSortField by viewModel.sortField.collectAsStateWithLifecycle()
    val vmSortAscending by viewModel.sortAscending.collectAsStateWithLifecycle()
    val pendingIntentSender by viewModel.pendingIntentSender.collectAsStateWithLifecycle()

    var localSortField by rememberSaveable { mutableStateOf(LibrarySortField.DEFAULT) }
    var localSortAscending by rememberSaveable { mutableStateOf(true) }

    val activeSortField = if (useViewModelSort) vmSortField else localSortField
    val activeSortAscending = if (useViewModelSort) vmSortAscending else localSortAscending

    val displayTracks = remember(tracks, activeSortField, activeSortAscending, useViewModelSort) {
        if (useViewModelSort) {
            tracks
        } else {
            LibraryViewModel.sortTrackList(tracks, activeSortField, activeSortAscending)
        }
    }

    val durationSummary = remember(displayTracks) { formatTotalDuration(displayTracks) }
    val isPlayingCollection = remember(displayTracks, playbackStatus) {
        playbackStatus.isPlaying &&
            playbackStatus.trackId != null &&
            displayTracks.any { it.id == playbackStatus.trackId }
    }

    val listState = rememberLazyListState()
    var contextMenuTrack by remember { mutableStateOf<Track?>(null) }
    var tracksForPlaylistSheet by remember { mutableStateOf<List<Track>>(emptyList()) }
    var tracksToDelete by remember { mutableStateOf<List<Track>>(emptyList()) }

    val shellHandlesConsent = LocalShellHandlesToastsAndConsent.current
    val consentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        viewModel.consumeIntentSenderResult(granted = result.resultCode == Activity.RESULT_OK)
    }

    if (!shellHandlesConsent) {
        LaunchedEffect(pendingIntentSender) {
            val pending = pendingIntentSender ?: return@LaunchedEffect
            val req = IntentSenderRequest.Builder(pending.intentSender)
                .setFillInIntent(Intent())
                .build()
            consentLauncher.launch(req)
        }
    }

    val visibleTrackIds = remember(displayTracks) { displayTracks.map { it.id } }
    val selectedInView = remember(selectedTrackIds, visibleTrackIds) {
        if (selectedTrackIds.isEmpty()) emptySet() else selectedTrackIds.intersect(visibleTrackIds.toSet())
    }
    val allSelected = visibleTrackIds.isNotEmpty() && selectedInView.size == visibleTrackIds.size
    val inSelectionMode = selectedInView.isNotEmpty()
    val canReorder = customPlaylist != null && activeSortField == LibrarySortField.DEFAULT

    LaunchedEffect(locateTrackFlashId, displayTracks, headerContent, showActionBar) {
        val targetId = locateTrackFlashId ?: return@LaunchedEffect
        val idx = displayTracks.indexOfFirst { it.id == targetId }
        if (idx >= 0) {
            val offset = (if (headerContent != null) 1 else 0) +
                (if (showActionBar && displayTracks.isNotEmpty()) 1 else 0)
            listState.animateScrollToItem(idx + offset)
        }
    }

    val handleSortSelect: (LibrarySortField) -> Unit = { field ->
        if (useViewModelSort) {
            if (field == LibrarySortField.DEFAULT) {
                viewModel.resetSort()
            } else {
                viewModel.onSortClick(field)
            }
        } else {
            if (field == LibrarySortField.DEFAULT) {
                localSortField = LibrarySortField.DEFAULT
                localSortAscending = true
            } else if (localSortField == field) {
                localSortAscending = !localSortAscending
            } else {
                localSortField = field
                localSortAscending = true
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CodaPalette.BgOled),
    ) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = if (inSelectionMode) 96.dp else 24.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (headerContent != null) {
                item(key = "header_banner", contentType = "header") {
                    headerContent()
                }
            }

            if (displayTracks.isEmpty()) {
                item(key = "empty_slot", contentType = "empty") {
                    if (emptyContent != null) {
                        emptyContent()
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "No songs in this collection yet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = CodaPalette.TextSecondary,
                            )
                        }
                    }
                }
            } else {
                if (showActionBar) {
                    item(key = "track_action_bar", contentType = "action_bar") {
                        TrackListActionBar(
                            trackCount = displayTracks.size,
                            durationSummary = durationSummary,
                            sortField = activeSortField,
                            sortAscending = activeSortAscending,
                            isPlayingCollection = isPlayingCollection,
                            showPlayActions = showPlayActionsInActionBar,
                            selectedCount = selectedInView.size,
                            allSelected = allSelected,
                            onSelectAllClick = {
                                if (allSelected) {
                                    viewModel.clearSelection()
                                } else {
                                    viewModel.selectAllTracks(visibleTrackIds)
                                }
                            },
                            onClearSelectionClick = { viewModel.clearSelection() },
                            onSortFieldSelect = handleSortSelect,
                            onShuffleClick = {
                                viewModel.playShuffle(displayTracks, sourcePlaylistId)
                            },
                            onPlayClick = {
                                if (isPlayingCollection) {
                                    viewModel.togglePlayPause()
                                } else if (displayTracks.isNotEmpty()) {
                                    viewModel.playTrack(displayTracks.first(), displayTracks, sourcePlaylistId)
                                }
                            },
                        )
                    }
                }

                itemsIndexed(
                    items = displayTracks,
                    key = { _, track -> track.id },
                    contentType = { _, _ -> "track" },
                ) { index, track ->
                    val isCurrent = playbackStatus.trackId == track.id
                    val isLiked = track.id in likedIds
                    val isSelected = track.id in selectedTrackIds
                    val isFlashing = locateTrackFlashId == track.id

                    TrackRowItem(
                        track = track,
                        index = index,
                        isCurrent = isCurrent,
                        isPlaying = playbackStatus.isPlaying,
                        isLiked = isLiked,
                        isSelected = isSelected,
                        inSelectionMode = inSelectionMode,
                        isFlashing = isFlashing,
                        searchQuery = searchQuery,
                        isAlbumView = isAlbumView,
                        isTopTracksView = isTopTracksView,
                        canReorder = canReorder && showInlineReorderArrows,
                        isFirst = index == 0,
                        isLast = index == displayTracks.lastIndex,
                        onMoveUp = customPlaylist?.let { pl ->
                            { viewModel.movePlaylistTrack(pl.id, index, index - 1) }
                        },
                        onMoveDown = customPlaylist?.let { pl ->
                            { viewModel.movePlaylistTrack(pl.id, index, index + 1) }
                        },
                        onClick = {
                            if (isCurrent) {
                                viewModel.togglePlayPause()
                            } else {
                                viewModel.playTrack(track, displayTracks, sourcePlaylistId)
                            }
                        },
                        onLongClick = {
                            viewModel.toggleTrackSelection(track.id)
                        },
                        onToggleSelect = {
                            viewModel.toggleTrackSelection(track.id)
                        },
                        onToggleLike = {
                            viewModel.toggleLike(track.id)
                        },
                        onMoreClick = {
                            contextMenuTrack = track
                        },
                    )
                }
            }
        }

        // Floating Batch Action Bar (visible only when multi-select is active)
        BatchActionBar(
            selectedCount = selectedInView.size,
            onPlaySelected = {
                val orderedSelected = displayTracks.filter { it.id in selectedInView }
                if (orderedSelected.isNotEmpty()) {
                    viewModel.playTrack(orderedSelected.first(), orderedSelected, sourcePlaylistId)
                    viewModel.clearSelection()
                }
            },
            onQueueSelected = {
                val orderedSelected = displayTracks.filter { it.id in selectedInView }
                viewModel.enqueueAdd(orderedSelected)
                viewModel.clearSelection()
            },
            onLikeSelected = {
                viewModel.likeSelectedTracks(selectedInView)
            },
            onAddToPlaylist = {
                tracksForPlaylistSheet = displayTracks.filter { it.id in selectedInView }
            },
            onDeleteSelected = {
                tracksToDelete = displayTracks.filter { it.id in selectedInView }
            },
            onClearSelection = { viewModel.clearSelection() },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    LibraryTrackModalsHost(
        viewModel = viewModel,
        displayTracks = displayTracks,
        sourcePlaylistId = sourcePlaylistId,
        customPlaylist = customPlaylist,
        canReorder = canReorder,
        contextMenuTrack = contextMenuTrack,
        onDismissContextMenu = { contextMenuTrack = null },
        tracksForPlaylistSheet = tracksForPlaylistSheet,
        onUpdateTracksForPlaylistSheet = { tracksForPlaylistSheet = it },
        tracksToDelete = tracksToDelete,
        onUpdateTracksToDelete = { tracksToDelete = it },
    )
}
