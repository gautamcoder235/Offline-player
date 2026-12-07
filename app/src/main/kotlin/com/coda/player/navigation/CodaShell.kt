package com.coda.player.navigation

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.coda.player.core.model.Playlist
import com.coda.player.core.model.Track
import com.coda.player.core.ui.components.CodaPremiumIcons
import com.coda.player.core.ui.components.CodaToastHost
import com.coda.player.core.ui.components.rememberCodaToastHostState
import com.coda.player.core.ui.theme.CodaPalette
import com.coda.player.core.ui.theme.LocalCodaColors
import com.coda.player.core.ui.theme.codaLiquidGlassSurface
import com.coda.player.ui.library.AlbumsScreen
import com.coda.player.ui.library.ArtistsScreen
import com.coda.player.ui.library.CreateEditPlaylistDialog
import com.coda.player.ui.library.LibraryAllScreen
import com.coda.player.ui.library.LikedSongsScreen
import com.coda.player.ui.library.LocalShellHandlesToastsAndConsent
import com.coda.player.ui.library.PlaylistDetailScreen
import com.coda.player.ui.library.PlaylistsScreen
import com.coda.player.ui.library.SongsScreen
import com.coda.player.ui.library.TopTracksScreen
import com.coda.player.ui.online.DownloaderScreen
import com.coda.player.ui.online.OnlineSearchScreen
import com.coda.player.ui.player.EqualizerModal
import com.coda.player.ui.player.ListenTogetherModalSheet
import com.coda.player.ui.player.LyricsScreen
import com.coda.player.ui.player.PlayerBar
import com.coda.player.ui.player.QueueDrawer
import com.coda.player.ui.player.TheaterView
import com.coda.player.ui.settings.SettingsScreen
import com.coda.player.viewmodel.LibraryViewModel
import com.coda.player.viewmodel.OnlineAndSettingsViewModel
import com.coda.player.viewmodel.PlayerViewModel

enum class CodaMainTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    LIBRARY("Library", CodaPremiumIcons.LibraryFilled, CodaPremiumIcons.LibraryOutline),
    SEARCH("Search", CodaPremiumIcons.SearchFilled, CodaPremiumIcons.SearchOutline),
    DOWNLOADS("Downloads", CodaPremiumIcons.DownloadFilled, CodaPremiumIcons.DownloadOutline),
    SETTINGS("Settings", CodaPremiumIcons.SettingsFilled, CodaPremiumIcons.SettingsOutline),
}

enum class LibrarySubTab(val label: String) {
    ALL("All"),
    SONGS("Songs"),
    PLAYLISTS("Playlists"),
    ALBUMS("Albums"),
    ARTISTS("Artists"),
    LIKED("Liked"),
    TOP("Top"),
}

@OptIn(UnstableApi::class)
@Composable
fun CodaShell(
    libraryViewModel: LibraryViewModel = hiltViewModel(),
    playerViewModel: PlayerViewModel = hiltViewModel(),
    onlineAndSettingsViewModel: OnlineAndSettingsViewModel = hiltViewModel(),
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    val tracks by libraryViewModel.tracks.collectAsStateWithLifecycle()
    val albumGroups by libraryViewModel.albumGroups.collectAsStateWithLifecycle()
    val artistGroups by libraryViewModel.artistGroups.collectAsStateWithLifecycle()
    val playlists by libraryViewModel.playlists.collectAsStateWithLifecycle()
    val isScanning by libraryViewModel.isScanning.collectAsStateWithLifecycle()
    val pendingIntentSender by libraryViewModel.pendingIntentSender.collectAsStateWithLifecycle()
    val locateTrackFlashId by libraryViewModel.locateTrackFlashId.collectAsStateWithLifecycle()

    val hasActiveTrackFlow = remember(playerViewModel) {
        playerViewModel.playbackState
            .map { it.currentTrack != null }
            .distinctUntilChanged()
    }
    val hasActiveTrack by hasActiveTrackFlow.collectAsStateWithLifecycle(
        initialValue = playerViewModel.playbackState.value.currentTrack != null,
    )

    var activeMainTab by rememberSaveable { mutableStateOf(CodaMainTab.LIBRARY) }
    var librarySubTab by rememberSaveable { mutableStateOf(LibrarySubTab.ALL) }
    var activePlaylistId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingAlbumKey by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingArtistKey by rememberSaveable { mutableStateOf<String?>(null) }

    var isTheaterOpen by rememberSaveable { mutableStateOf(false) }
    var isLyricsOpen by rememberSaveable { mutableStateOf(false) }
    var isEqualizerOpen by rememberSaveable { mutableStateOf(false) }
    var isQueueOpen by rememberSaveable { mutableStateOf(false) }
    var isListenTogetherOpen by rememberSaveable { mutableStateOf(false) }
    var showCreatePlaylistDialog by rememberSaveable { mutableStateOf(false) }

    val saveableStateHolder = rememberSaveableStateHolder()
    val toastHostState = rememberCodaToastHostState()
    val rootFocusRequester = remember { FocusRequester() }

    LaunchedEffect(libraryViewModel) {
        libraryViewModel.toastEvents.collect { msg ->
            toastHostState.show(msg.title, msg.subtitle, msg.coverArt, msg.durationMs)
        }
    }

    LaunchedEffect(playerViewModel) {
        playerViewModel.listenTogetherStatusToastEvents.collect { msg ->
            toastHostState.show(title = "Listen Together", subtitle = msg, durationMs = 2600L)
        }
    }

    val pendingListenTogetherInvite by playerViewModel.pendingListenTogetherInvite.collectAsStateWithLifecycle()
    LaunchedEffect(pendingListenTogetherInvite) {
        if (pendingListenTogetherInvite != null) {
            isListenTogetherOpen = true
        }
    }

    LaunchedEffect(tracks) {
        if (tracks.isNotEmpty() && playerViewModel.playbackState.value.currentTrack == null) {
            playerViewModel.restoreLastTrackIfNeeded(tracks)
        }
    }

    LaunchedEffect(playlists, activePlaylistId) {
        val id = activePlaylistId
        if (id != null && playlists.none { it.id == id }) {
            activePlaylistId = null
        }
    }

    LaunchedEffect(locateTrackFlashId) {
        if (locateTrackFlashId != null) {
            activePlaylistId = null
            activeMainTab = CodaMainTab.LIBRARY
            librarySubTab = LibrarySubTab.SONGS
            isLyricsOpen = false
            isTheaterOpen = false
        }
    }

    // Scoped Storage IntentSender consent launcher
    val consentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        libraryViewModel.consumeIntentSenderResult(granted = result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(pendingIntentSender) {
        val pending = pendingIntentSender ?: return@LaunchedEffect
        val req = IntentSenderRequest.Builder(pending.intentSender)
            .setFillInIntent(Intent())
            .build()
        consentLauncher.launch(req)
    }

    // Runtime permissions helper (READ_MEDIA_AUDIO / READ_EXTERNAL_STORAGE + POST_NOTIFICATIONS)
    val audioPermission = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    var pendingScanAfterPermission by remember { mutableStateOf(false) }
    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        val audioGranted = results[audioPermission] == true ||
            ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
        if (audioGranted && (pendingScanAfterPermission || tracks.isEmpty())) {
            pendingScanAfterPermission = false
            libraryViewModel.scanLibrary()
        } else if (!audioGranted && pendingScanAfterPermission) {
            pendingScanAfterPermission = false
            toastHostState.show(
                title = "Storage Permission Needed",
                subtitle = "Grant audio permission to scan local music",
            )
        }
    }

    var hasCheckedStartupPermissions by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!hasCheckedStartupPermissions) {
            hasCheckedStartupPermissions = true
            val missing = mutableListOf<String>()
            val hasAudio = ContextCompat.checkSelfPermission(
                context,
                audioPermission,
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasAudio) {
                missing.add(audioPermission)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val hasNotif = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
                if (!hasNotif) {
                    missing.add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            if (missing.isNotEmpty()) {
                pendingScanAfterPermission = true
                permissionsLauncher.launch(missing.toTypedArray())
            } else if (tracks.isEmpty()) {
                libraryViewModel.scanLibrary()
            }
        }
    }

    val triggerLibraryScan: () -> Unit = {
        val hasAudio = ContextCompat.checkSelfPermission(
            context,
            audioPermission,
        ) == PackageManager.PERMISSION_GRANTED
        if (hasAudio) {
            libraryViewModel.scanLibrary()
        } else {
            pendingScanAfterPermission = true
            val req = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                arrayOf(audioPermission, Manifest.permission.POST_NOTIFICATIONS)
            } else {
                arrayOf(audioPermission)
            }
            permissionsLauncher.launch(req)
        }
    }

    val openPlaylistDetail: (String) -> Unit = { plId ->
        if (plId.isNotBlank()) {
            activeMainTab = CodaMainTab.LIBRARY
            librarySubTab = LibrarySubTab.PLAYLISTS
            activePlaylistId = plId
        }
    }

    val locateTrack: (Track) -> Unit = { track ->
        val existsLocally = tracks.any { it.id == track.id }
        if (track.isOnline && !existsLocally) {
            activeMainTab = CodaMainTab.SEARCH
            toastHostState.show(
                title = "Playing Online Stream",
                subtitle = "${track.title} • ${track.artist}",
                coverArt = track.coverArt,
            )
        } else {
            activePlaylistId = null
            activeMainTab = CodaMainTab.LIBRARY
            librarySubTab = LibrarySubTab.SONGS
            libraryViewModel.onLocateTrack(track.id)
        }
        isLyricsOpen = false
        isTheaterOpen = false
    }

    BackHandler(
        enabled = isQueueOpen ||
            isEqualizerOpen ||
            isLyricsOpen ||
            isTheaterOpen ||
            (activeMainTab == CodaMainTab.LIBRARY && activePlaylistId != null) ||
            activeMainTab != CodaMainTab.LIBRARY,
    ) {
        when {
            isQueueOpen -> isQueueOpen = false
            isEqualizerOpen -> isEqualizerOpen = false
            isLyricsOpen -> isLyricsOpen = false
            isTheaterOpen -> isTheaterOpen = false
            activeMainTab == CodaMainTab.LIBRARY && activePlaylistId != null -> activePlaylistId = null
            activeMainTab != CodaMainTab.LIBRARY -> activeMainTab = CodaMainTab.LIBRARY
        }
    }

    val selectLibrarySubTab = remember {
        { sub: LibrarySubTab ->
            activePlaylistId = null
            librarySubTab = sub
        }
    }
    val selectPlaylist = remember { { plId: String? -> activePlaylistId = plId } }
    val openAlbum = remember {
        { albumKey: String ->
            pendingAlbumKey = albumKey
            activePlaylistId = null
            librarySubTab = LibrarySubTab.ALBUMS
        }
    }
    val openArtist = remember {
        { artistKey: String ->
            pendingArtistKey = artistKey
            activePlaylistId = null
            librarySubTab = LibrarySubTab.ARTISTS
        }
    }
    val consumeAlbumNav = remember { { pendingAlbumKey = null } }
    val consumeArtistNav = remember { { pendingArtistKey = null } }
    val openSearchTab = remember { { activeMainTab = CodaMainTab.SEARCH } }
    val openDiscoverRadio = remember(onlineAndSettingsViewModel) {
        {
            activeMainTab = CodaMainTab.SEARCH
            onlineAndSettingsViewModel.shuffleForYouDiscovery()
        }
    }
    val openCreatePlaylist = remember { { showCreatePlaylistDialog = true } }
    val openTheater = remember { { isTheaterOpen = true } }
    val toggleQueue = remember { { isQueueOpen = !isQueueOpen } }
    val openEqualizer = remember { { isEqualizerOpen = true } }
    val openLyrics = remember { { isLyricsOpen = true } }
    val openListenTogether = remember { { isListenTogetherOpen = true } }

    val codaColors = LocalCodaColors.current

    CompositionLocalProvider(LocalShellHandlesToastsAndConsent provides true) {
        BoxWithConstraints(
            modifier = modifier
                .fillMaxSize()
                .background(codaColors.bgOled)
                .focusRequester(rootFocusRequester)
                .focusTarget()
                .onPreviewKeyEvent { keyEvent ->
                    if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when {
                        keyEvent.isCtrlPressed && keyEvent.key == Key.M -> {
                            isTheaterOpen = !isTheaterOpen
                            true
                        }
                        keyEvent.isCtrlPressed && keyEvent.key == Key.DirectionLeft -> {
                            playerViewModel.previous()
                            true
                        }
                        keyEvent.isCtrlPressed && keyEvent.key == Key.DirectionRight -> {
                            playerViewModel.next()
                            true
                        }
                        keyEvent.key == Key.Escape -> {
                            when {
                                isQueueOpen -> {
                                    isQueueOpen = false
                                    true
                                }
                                isEqualizerOpen -> {
                                    isEqualizerOpen = false
                                    true
                                }
                                isLyricsOpen -> {
                                    isLyricsOpen = false
                                    true
                                }
                                isTheaterOpen -> {
                                    isTheaterOpen = false
                                    true
                                }
                                else -> false
                            }
                        }
                        else -> false
                    }
                }
                .onKeyEvent { keyEvent ->
                    if (keyEvent.type != KeyEventType.KeyDown || keyEvent.isCtrlPressed) {
                        return@onKeyEvent false
                    }
                    when (keyEvent.key) {
                        Key.Spacebar -> {
                            playerViewModel.togglePlayPause()
                            true
                        }
                        Key.DirectionLeft -> {
                            val snap = playerViewModel.playbackState.value
                            playerViewModel.seekTo((snap.positionMs - 5_000L).coerceAtLeast(0L))
                            true
                        }
                        Key.DirectionRight -> {
                            val snap = playerViewModel.playbackState.value
                            val maxDur = snap.durationMs.coerceAtLeast(0L)
                            val target = (snap.positionMs + 5_000L).let {
                                if (maxDur > 0L) it.coerceAtMost(maxDur) else it
                            }
                            playerViewModel.seekTo(target)
                            true
                        }
                        Key.DirectionUp -> {
                            val snap = playerViewModel.playbackState.value
                            playerViewModel.setVolume((snap.volume + 0.05f).coerceIn(0f, 1f))
                            true
                        }
                        Key.DirectionDown -> {
                            val snap = playerViewModel.playbackState.value
                            playerViewModel.setVolume((snap.volume - 0.05f).coerceIn(0f, 1f))
                            true
                        }
                        Key.M -> {
                            playerViewModel.toggleMute()
                            true
                        }
                        Key.L -> {
                            isLyricsOpen = !isLyricsOpen
                            true
                        }
                        else -> false
                    }
                },
        ) {
            val isWideLayout = maxWidth >= 840.dp

            if (isWideLayout) {
                // ── Tablet / Foldable / Desktop Adaptive Shell (>=840dp) ─────────────
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(CodaPalette.BgOled),
                ) {
                    CodaCompactRail(
                        activeTab = activeMainTab,
                        onSelectTab = { tab ->
                            if (tab == CodaMainTab.LIBRARY && activeMainTab == CodaMainTab.LIBRARY) {
                                activePlaylistId = null
                            }
                            activeMainTab = tab
                        },
                    )

                    Scaffold(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        containerColor = CodaPalette.BgOled,
                        contentColor = CodaPalette.TextPrimary,
                        contentWindowInsets = WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.End,
                        ),
                        bottomBar = {
                            AnimatedVisibility(
                                visible = hasActiveTrack,
                                enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { it / 2 },
                                exit = fadeOut(tween(150)) + slideOutVertically(tween(160)) { it / 2 },
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .navigationBarsPadding()
                                        .padding(bottom = 8.dp),
                                ) {
                                    PlayerBar(
                                        viewModel = playerViewModel,
                                        onOpenTheater = openTheater,
                                        onLocateTrack = locateTrack,
                                        onToggleQueue = toggleQueue,
                                        onOpenEqualizer = openEqualizer,
                                        onOpenLyrics = openLyrics,
                                        onOpenListenTogether = openListenTogether,
                                        isQueueOpen = isQueueOpen,
                                        isLyricsOpen = isLyricsOpen,
                                    )
                                }
                            }
                        },
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                                .consumeWindowInsets(innerPadding)
                                .clipToBounds(),
                        ) {
                            CodaMainTabContent(
                                activeMainTab = activeMainTab,
                                librarySubTab = librarySubTab,
                                activePlaylistId = activePlaylistId,
                                pendingAlbumKey = pendingAlbumKey,
                                pendingArtistKey = pendingArtistKey,
                                playlists = playlists,
                                isScanning = isScanning,
                                saveableStateHolder = saveableStateHolder,
                                libraryViewModel = libraryViewModel,
                                playerViewModel = playerViewModel,
                                onlineAndSettingsViewModel = onlineAndSettingsViewModel,
                                onSelectLibrarySubTab = selectLibrarySubTab,
                                onSelectPlaylist = selectPlaylist,
                                onOpenPlaylist = openPlaylistDetail,
                                onOpenAlbum = openAlbum,
                                onOpenArtist = openArtist,
                                onAlbumNavConsumed = consumeAlbumNav,
                                onArtistNavConsumed = consumeArtistNav,
                                onOpenSearchTab = openSearchTab,
                                onOpenDiscoverRadio = openDiscoverRadio,
                                onRescanLibrary = triggerLibraryScan,
                                onOpenCreatePlaylist = openCreatePlaylist,
                                onOpenListenTogether = openListenTogether,
                            )
                        }
                    }
                }
            } else {
                // ── Phone Minimal Shell (<840dp) ──────────────────────────────────────
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = CodaPalette.BgOled,
                    contentColor = CodaPalette.TextPrimary,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    bottomBar = {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            AnimatedVisibility(
                                visible = hasActiveTrack,
                                enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { it / 2 },
                                exit = fadeOut(tween(150)) + slideOutVertically(tween(160)) { it / 2 },
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 8.dp),
                                ) {
                                    PlayerBar(
                                        viewModel = playerViewModel,
                                        onOpenTheater = openTheater,
                                        onLocateTrack = locateTrack,
                                        onToggleQueue = toggleQueue,
                                        onOpenEqualizer = openEqualizer,
                                        onOpenLyrics = openLyrics,
                                        onOpenListenTogether = openListenTogether,
                                        isQueueOpen = isQueueOpen,
                                        isLyricsOpen = isLyricsOpen,
                                    )
                                }
                            }

                            CodaPhoneBottomNavBar(
                                activeTab = activeMainTab,
                                onSelectTab = { tab ->
                                    if (tab == CodaMainTab.LIBRARY && activeMainTab == CodaMainTab.LIBRARY) {
                                        activePlaylistId = null
                                    }
                                    activeMainTab = tab
                                },
                            )
                        }
                    },
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .consumeWindowInsets(innerPadding)
                            .clipToBounds(),
                    ) {
                        CodaMainTabContent(
                            activeMainTab = activeMainTab,
                            librarySubTab = librarySubTab,
                            activePlaylistId = activePlaylistId,
                            pendingAlbumKey = pendingAlbumKey,
                            pendingArtistKey = pendingArtistKey,
                            playlists = playlists,
                            isScanning = isScanning,
                            saveableStateHolder = saveableStateHolder,
                            libraryViewModel = libraryViewModel,
                            playerViewModel = playerViewModel,
                            onlineAndSettingsViewModel = onlineAndSettingsViewModel,
                            onSelectLibrarySubTab = selectLibrarySubTab,
                            onSelectPlaylist = selectPlaylist,
                            onOpenPlaylist = openPlaylistDetail,
                            onOpenAlbum = openAlbum,
                            onOpenArtist = openArtist,
                            onAlbumNavConsumed = consumeAlbumNav,
                            onArtistNavConsumed = consumeArtistNav,
                            onOpenSearchTab = openSearchTab,
                            onOpenDiscoverRadio = openDiscoverRadio,
                            onRescanLibrary = triggerLibraryScan,
                            onOpenCreatePlaylist = openCreatePlaylist,
                            onOpenListenTogether = openListenTogether,
                        )
                    }
                }
            }

            // Global Floating Toast Host
            val toastBottomPadding = when {
                isWideLayout && hasActiveTrack -> 88.dp
                isWideLayout -> 20.dp
                hasActiveTrack -> 156.dp
                else -> 92.dp
            }
            CodaToastHost(
                hostState = toastHostState,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .safeDrawingPadding()
                    .padding(end = 16.dp, bottom = toastBottomPadding),
            )

            // Full-Screen Lyrics Overlay (when opened from PlayerBar or L shortcut)
            AnimatedVisibility(
                visible = isLyricsOpen,
                enter = fadeIn(tween(180)) + slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it / 6 },
                exit = fadeOut(tween(150)) + slideOutVertically(tween(180)) { it / 6 },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(CodaPalette.BgOled)
                        .statusBarsPadding()
                        .navigationBarsPadding(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { isLyricsOpen = false },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Close lyrics",
                                tint = CodaPalette.TextPrimary,
                            )
                        }
                        Text(
                            text = "Lyrics",
                            style = MaterialTheme.typography.titleLarge,
                            color = CodaPalette.TextPrimary,
                        )
                    }
                    LyricsScreen(
                        viewModel = playerViewModel,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                }
            }

            // Full-Screen Now Playing Sheet Overlay
            AnimatedVisibility(
                visible = isTheaterOpen,
                enter = fadeIn(tween(200)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 5 },
                exit = fadeOut(tween(160)) + slideOutVertically(tween(190)) { it / 5 },
            ) {
                TheaterView(
                    viewModel = playerViewModel,
                    onClose = { isTheaterOpen = false },
                    onLocateTrack = locateTrack,
                )
            }

            // Equalizer Bottom Sheet
            EqualizerModal(
                isOpen = isEqualizerOpen,
                onDismiss = { isEqualizerOpen = false },
                viewModel = playerViewModel,
            )

            // Up Next Queue Bottom Sheet
            QueueDrawer(
                isOpen = isQueueOpen,
                onDismiss = { isQueueOpen = false },
                viewModel = playerViewModel,
            )

            // Listen Together Session Bottom Sheet
            ListenTogetherModalSheet(
                isOpen = isListenTogetherOpen,
                onDismiss = { isListenTogetherOpen = false },
                viewModel = playerViewModel,
            )

            // New Playlist Dialog (triggered from Library top-bar + icon on Playlists pill)
            if (showCreatePlaylistDialog) {
                CreateEditPlaylistDialog(
                    playlist = null,
                    tracks = tracks,
                    albums = albumGroups,
                    artists = artistGroups,
                    onDismiss = { showCreatePlaylistDialog = false },
                    onCreate = { name, desc, ids, colorHex, coverBytes ->
                        libraryViewModel.createPlaylist(
                            name = name,
                            description = desc,
                            trackIds = ids,
                            coverColor = colorHex,
                            coverImageBytes = coverBytes,
                            onCreated = { created ->
                                activePlaylistId = created.id
                                librarySubTab = LibrarySubTab.PLAYLISTS
                            },
                        )
                    },
                    onUpdate = { _, _, _, _, _, _ -> },
                )
            }
        }
    }
}

@Composable
private fun CodaMainTabContent(
    activeMainTab: CodaMainTab,
    librarySubTab: LibrarySubTab,
    activePlaylistId: String?,
    pendingAlbumKey: String?,
    pendingArtistKey: String?,
    playlists: List<Playlist>,
    isScanning: Boolean,
    saveableStateHolder: SaveableStateHolder,
    libraryViewModel: LibraryViewModel,
    playerViewModel: PlayerViewModel,
    onlineAndSettingsViewModel: OnlineAndSettingsViewModel,
    onSelectLibrarySubTab: (LibrarySubTab) -> Unit,
    onSelectPlaylist: (String?) -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onAlbumNavConsumed: () -> Unit,
    onArtistNavConsumed: () -> Unit,
    onOpenSearchTab: () -> Unit,
    onOpenDiscoverRadio: () -> Unit,
    onRescanLibrary: () -> Unit,
    onOpenCreatePlaylist: () -> Unit,
    onOpenListenTogether: () -> Unit,
) {
    AnimatedContent(
        targetState = activeMainTab,
        transitionSpec = {
            fadeIn(tween(160, easing = FastOutSlowInEasing)) togetherWith
                fadeOut(tween(120))
        },
        label = "mainTabTransition",
    ) { tab ->
        saveableStateHolder.SaveableStateProvider(key = "main_tab_${tab.name}") {
            when (tab) {
                CodaMainTab.LIBRARY -> {
                    LibraryTabStage(
                        librarySubTab = librarySubTab,
                        activePlaylistId = activePlaylistId,
                        pendingAlbumKey = pendingAlbumKey,
                        pendingArtistKey = pendingArtistKey,
                        playlists = playlists,
                        isScanning = isScanning,
                        saveableStateHolder = saveableStateHolder,
                        libraryViewModel = libraryViewModel,
                        onSelectSubTab = onSelectLibrarySubTab,
                        onSelectPlaylist = onSelectPlaylist,
                        onOpenPlaylist = onOpenPlaylist,
                        onOpenAlbum = onOpenAlbum,
                        onOpenArtist = onOpenArtist,
                        onAlbumNavConsumed = onAlbumNavConsumed,
                        onArtistNavConsumed = onArtistNavConsumed,
                        onOpenSearchTab = onOpenSearchTab,
                        onOpenDiscoverRadio = onOpenDiscoverRadio,
                        onRescanLibrary = onRescanLibrary,
                        onOpenCreatePlaylist = onOpenCreatePlaylist,
                    )
                }

                CodaMainTab.SEARCH -> {
                    OnlineSearchScreen(
                        onlineViewModel = onlineAndSettingsViewModel,
                        playerViewModel = playerViewModel,
                        onOpenListenTogether = onOpenListenTogether,
                    )
                }

                CodaMainTab.DOWNLOADS -> {
                    DownloaderScreen(
                        onlineViewModel = onlineAndSettingsViewModel,
                        playerViewModel = playerViewModel,
                    )
                }

                CodaMainTab.SETTINGS -> {
                    SettingsScreen(
                        viewModel = onlineAndSettingsViewModel,
                    )
                }
            }
        }
    }
}

@Composable
private fun LibraryTabStage(
    librarySubTab: LibrarySubTab,
    activePlaylistId: String?,
    pendingAlbumKey: String?,
    pendingArtistKey: String?,
    playlists: List<Playlist>,
    isScanning: Boolean,
    saveableStateHolder: SaveableStateHolder,
    libraryViewModel: LibraryViewModel,
    onSelectSubTab: (LibrarySubTab) -> Unit,
    onSelectPlaylist: (String?) -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onAlbumNavConsumed: () -> Unit,
    onArtistNavConsumed: () -> Unit,
    onOpenSearchTab: () -> Unit,
    onOpenDiscoverRadio: () -> Unit,
    onRescanLibrary: () -> Unit,
    onOpenCreatePlaylist: () -> Unit,
) {
    val activePlaylist = remember(playlists, activePlaylistId) {
        activePlaylistId?.let { id -> playlists.firstOrNull { it.id == id } }
    }

    AnimatedContent(
        targetState = activePlaylist?.id,
        transitionSpec = {
            if (targetState != null) {
                (slideInHorizontally(tween(220, easing = FastOutSlowInEasing)) { it / 4 } + fadeIn(tween(180)))
                    .togetherWith(slideOutHorizontally(tween(180)) { -it / 8 } + fadeOut(tween(140)))
            } else {
                (slideInHorizontally(tween(200, easing = FastOutSlowInEasing)) { -it / 8 } + fadeIn(tween(180)))
                    .togetherWith(slideOutHorizontally(tween(180)) { it / 4 } + fadeOut(tween(140)))
            }
        },
        label = "libraryDetailPush",
    ) { playlistId ->
        if (playlistId != null) {
            PlaylistDetailScreen(
                playlistId = playlistId,
                viewModel = libraryViewModel,
                onBack = { onSelectPlaylist(null) },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                LibraryHeaderBar(
                    showNewPlaylist = librarySubTab == LibrarySubTab.PLAYLISTS ||
                        librarySubTab == LibrarySubTab.ALL,
                    isScanning = isScanning,
                    onCreatePlaylist = onOpenCreatePlaylist,
                    onRescanLibrary = onRescanLibrary,
                )

                LibraryFilterPillBar(
                    selectedSubTab = librarySubTab,
                    onSelectSubTab = onSelectSubTab,
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clipToBounds(),
                ) {
                    AnimatedContent(
                        targetState = librarySubTab,
                        transitionSpec = {
                            val forward = targetState.ordinal >= initialState.ordinal
                            val enter = slideInHorizontally(tween(180, easing = FastOutSlowInEasing)) { w ->
                                if (forward) w / 16 else -w / 16
                            } + fadeIn(tween(160))
                            val exit = slideOutHorizontally(tween(140)) { w ->
                                if (forward) -w / 20 else w / 20
                            } + fadeOut(tween(120))
                            enter togetherWith exit
                        },
                        label = "librarySubTabTransition",
                    ) { subTab ->
                        saveableStateHolder.SaveableStateProvider(key = "library_sub_${subTab.name}") {
                            when (subTab) {
                                LibrarySubTab.ALL -> LibraryAllScreen(
                                    viewModel = libraryViewModel,
                                    onOpenSubTab = onSelectSubTab,
                                    onSelectPlaylist = { plId -> onSelectPlaylist(plId) },
                                    onOpenAlbum = onOpenAlbum,
                                    onOpenArtist = onOpenArtist,
                                    onCreatePlaylist = onOpenCreatePlaylist,
                                    onOpenOnlineSearch = onOpenSearchTab,
                                    onOpenDiscoverRadio = onOpenDiscoverRadio,
                                )

                                LibrarySubTab.SONGS -> SongsScreen(
                                    viewModel = libraryViewModel,
                                    showSearchBar = false,
                                    onOpenOnlineSearch = onOpenSearchTab,
                                )

                                LibrarySubTab.PLAYLISTS -> PlaylistsScreen(
                                    viewModel = libraryViewModel,
                                    onOpenLikedSongs = { onSelectSubTab(LibrarySubTab.LIKED) },
                                    onOpenTopTracks = { onSelectSubTab(LibrarySubTab.TOP) },
                                    onSelectPlaylist = { plId ->
                                        if (!plId.isNullOrBlank()) {
                                            onSelectPlaylist(plId)
                                        }
                                    },
                                )

                                LibrarySubTab.ALBUMS -> AlbumsScreen(
                                    viewModel = libraryViewModel,
                                    initialAlbumKey = pendingAlbumKey,
                                    onAlbumNavConsumed = onAlbumNavConsumed,
                                    onOpenPlaylist = onOpenPlaylist,
                                )

                                LibrarySubTab.ARTISTS -> ArtistsScreen(
                                    viewModel = libraryViewModel,
                                    initialArtistKey = pendingArtistKey,
                                    onArtistNavConsumed = onArtistNavConsumed,
                                    onOpenPlaylist = onOpenPlaylist,
                                )

                                LibrarySubTab.LIKED -> LikedSongsScreen(
                                    viewModel = libraryViewModel,
                                )

                                LibrarySubTab.TOP -> TopTracksScreen(
                                    viewModel = libraryViewModel,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryHeaderBar(
    showNewPlaylist: Boolean,
    isScanning: Boolean,
    onCreatePlaylist: () -> Unit,
    onRescanLibrary: () -> Unit,
) {
    val colors = LocalCodaColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(start = 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "Library",
            style = MaterialTheme.typography.headlineMedium,
            color = CodaPalette.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(end = 10.dp),
        ) {
            if (showNewPlaylist) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .codaLiquidGlassSurface(
                            shape = CircleShape,
                            elevated = true,
                            tintColor = colors.accent,
                            enableRefraction = false,
                        )
                        .clickable(role = Role.Button, onClick = onCreatePlaylist),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        contentDescription = "New playlist",
                        tint = colors.accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(38.dp)
                    .codaLiquidGlassSurface(
                        shape = CircleShape,
                        elevated = true,
                        enableRefraction = false,
                    )
                    .clickable(enabled = !isScanning, role = Role.Button, onClick = onRescanLibrary),
                contentAlignment = Alignment.Center,
            ) {
                if (isScanning) {
                    CircularProgressIndicator(
                        color = colors.accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(17.dp),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Sync,
                        contentDescription = "Rescan library",
                        tint = CodaPalette.TextSecondary,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun LibraryFilterPillBar(
    selectedSubTab: LibrarySubTab,
    onSelectSubTab: (LibrarySubTab) -> Unit,
) {
    val colors = LocalCodaColors.current
    val scrollState = rememberScrollState()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LibrarySubTab.entries.forEach { tab ->
            val selected = tab == selectedSubTab
            val interactionSource = remember { MutableInteractionSource() }
            val pressed by interactionSource.collectIsPressedAsState()
            val pressScale by animateFloatAsState(
                targetValue = if (pressed) 0.96f else 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
                label = "pillScale",
            )

            val pillShape = RoundedCornerShape(50)
            val chipModifier = if (selected) {
                Modifier
                    .scale(pressScale)
                    .defaultMinSize(minHeight = 36.dp)
                    .clip(pillShape)
                    .background(colors.accent)
                    .border(
                        width = if (colors.isAuraGlass) 0.75.dp else 0.5.dp,
                        color = if (colors.isAuraGlass) Color.White.copy(alpha = 0.28f) else Color.Transparent,
                        shape = pillShape,
                    )
            } else {
                Modifier
                    .scale(pressScale)
                    .defaultMinSize(minHeight = 36.dp)
                    .codaLiquidGlassSurface(
                        shape = pillShape,
                        elevated = true,
                        enableRefraction = false,
                    )
            }

            Box(
                modifier = chipModifier
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.Tab,
                    ) { onSelectSubTab(tab) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = tab.label,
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

@Composable
private fun CodaPhoneBottomNavBar(
    activeTab: CodaMainTab,
    onSelectTab: (CodaMainTab) -> Unit,
) {
    val colors = LocalCodaColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        NavigationBar(
            containerColor = CodaPalette.BgOled,
            contentColor = CodaPalette.TextPrimary,
            tonalElevation = 0.dp,
            windowInsets = NavigationBarDefaults.windowInsets,
        ) {
            CodaMainTab.entries.forEach { tab ->
                val selected = tab == activeTab
                NavigationBarItem(
                    selected = selected,
                    onClick = { onSelectTab(tab) },
                    icon = {
                        Icon(
                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                            contentDescription = tab.label,
                            modifier = Modifier.size(22.dp),
                        )
                    },
                    label = {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = colors.accent,
                        selectedTextColor = colors.accent,
                        unselectedIconColor = CodaPalette.TextMuted,
                        unselectedTextColor = CodaPalette.TextMuted,
                        indicatorColor = Color.Transparent,
                    ),
                )
            }
        }
    }
}

@Composable
private fun CodaCompactRail(
    activeTab: CodaMainTab,
    onSelectTab: (CodaMainTab) -> Unit,
) {
    val colors = LocalCodaColors.current
    Row(modifier = Modifier.fillMaxHeight()) {
        NavigationRail(
            containerColor = CodaPalette.BgOled,
            contentColor = CodaPalette.TextPrimary,
            header = {
                Box(
                    modifier = Modifier
                        .padding(top = 12.dp, bottom = 16.dp)
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(colors.accent),
                )
            },
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            CodaMainTab.entries.forEach { tab ->
                val selected = tab == activeTab
                NavigationRailItem(
                    selected = selected,
                    onClick = { onSelectTab(tab) },
                    icon = {
                        Icon(
                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                            contentDescription = tab.label,
                            modifier = Modifier.size(22.dp),
                        )
                    },
                    label = {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            maxLines = 1,
                        )
                    },
                    colors = NavigationRailItemDefaults.colors(
                        selectedIconColor = colors.accent,
                        selectedTextColor = colors.accent,
                        unselectedIconColor = CodaPalette.TextMuted,
                        unselectedTextColor = CodaPalette.TextMuted,
                        indicatorColor = Color.Transparent,
                    ),
                )
            }
        }
        VerticalDivider(thickness = 0.5.dp, color = CodaPalette.BorderSubtle)
    }
}
