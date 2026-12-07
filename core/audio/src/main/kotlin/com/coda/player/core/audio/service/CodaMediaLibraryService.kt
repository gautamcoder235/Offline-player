package com.coda.player.core.audio.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.coda.player.core.audio.PlaybackController
import com.coda.player.core.audio.PlaybackController.Companion.resolvePlaybackUri
import com.coda.player.core.database.dao.LibraryDao
import com.coda.player.core.database.dao.PlaylistDao
import com.coda.player.core.database.mapper.toDomain
import com.coda.player.core.model.ListenTogetherCommandAction
import com.coda.player.core.model.PlaybackUiState
import com.coda.player.core.model.RepeatMode
import com.coda.player.core.model.Track
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.CopyOnWriteArraySet
import javax.inject.Inject

/**
 * Foreground Media3 [MediaLibraryService] exposing system notification controls, lockscreen metadata,
 * Bluetooth/headset AVRCP media button handling, Android Auto browse tree, and custom session actions.
 */
@UnstableApi
@AndroidEntryPoint
class CodaMediaLibraryService : MediaLibraryService() {

    @Inject
    lateinit var playbackController: PlaybackController

    @Inject
    lateinit var libraryDao: LibraryDao

    @Inject
    lateinit var playlistDao: PlaylistDao

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaLibrarySession: MediaLibrarySession? = null
    private var activeControllerPlayer: ControllerAwarePlayer? = null
    private var lastSyncedState: PlaybackUiState? = null
    private var launchPendingIntent: PendingIntent? = null

    @Volatile
    private var foregroundNotificationPosted = false

    private val customCommands = listOf(
        SessionCommand(ACTION_TOGGLE_LIKE, Bundle.EMPTY),
        SessionCommand(ACTION_TOGGLE_SHUFFLE, Bundle.EMPTY),
        SessionCommand(ACTION_CYCLE_REPEAT, Bundle.EMPTY),
    )

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        ensureNotificationChannel()

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setNotificationId(NOTIFICATION_ID)
                .setChannelId(NOTIFICATION_CHANNEL_ID)
                .build(),
        )

        val initialPlayer = playbackController.activeMedia3Player()
            ?: throw IllegalStateException("DualDeckAudioEngine active player unavailable")
        val wrappedPlayer = ControllerAwarePlayer(initialPlayer)
        activeControllerPlayer = wrappedPlayer
        lastSyncedState = playbackController.playbackState.value

        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        launchPendingIntent = launchIntent?.let {
            PendingIntent.getActivity(
                this,
                0,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        val builder = MediaLibrarySession.Builder(this, wrappedPlayer, SessionCallback())
            .setId("coda_media_session")
            .setCustomLayout(buildCustomLayout())
        launchPendingIntent?.let { builder.setSessionActivity(it) }
        mediaLibrarySession = builder.build()

        observeDeckAndButtonChanges()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val startedForeground = intent?.getBooleanExtra(EXTRA_START_FOREGROUND, false) == true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            (startedForeground || (!foregroundNotificationPosted && intent?.action == null))
        ) {
            ensureImmediateForegroundNotification()
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        super.onUpdateNotification(session, startInForegroundRequired)
        foregroundNotificationPosted = startInForegroundRequired
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaLibrarySession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val state = playbackController.playbackState.value
        if (!state.isPlaying) {
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        isRunning = false
        foregroundNotificationPosted = false
        serviceScope.cancel()
        mediaLibrarySession?.release()
        mediaLibrarySession = null
        activeControllerPlayer = null
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(NOTIFICATION_CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "Playback",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Media playback controls"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun ensureImmediateForegroundNotification() {
        ensureNotificationChannel()
        val notification = buildBootstrapNotification()
        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgType)
        foregroundNotificationPosted = true
    }

    private fun buildBootstrapNotification(): Notification {
        val track = playbackController.playbackState.value.currentTrack
        val smallIcon = applicationInfo.icon.takeIf { it != 0 } ?: android.R.drawable.ic_media_play
        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(smallIcon)
            .setContentTitle(track?.title?.takeIf { it.isNotBlank() } ?: "CODA")
            .setContentText(track?.artist?.takeIf { it.isNotBlank() } ?: "Playing audio")
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .apply { launchPendingIntent?.let { setContentIntent(it) } }
            .build()
    }

    private fun observeDeckAndButtonChanges() {
        serviceScope.launch {
            playbackController.activeDeckId.collectLatest {
                val active = playbackController.activeMedia3Player() ?: return@collectLatest
                val nextWrapper = ControllerAwarePlayer(active)
                activeControllerPlayer = nextWrapper
                mediaLibrarySession?.player = nextWrapper
                nextWrapper.notifyDeckSwitched(playbackController.playbackState.value)
            }
        }
        serviceScope.launch {
            combine(
                playbackController.playbackState,
                playbackController.isCurrentTrackLiked,
            ) { state, liked ->
                state to liked
            }.collectLatest { (state, liked) ->
                val prev = lastSyncedState
                lastSyncedState = state
                activeControllerPlayer?.notifyStateSync(prev, state)
                mediaLibrarySession?.setCustomLayout(
                    buildCustomLayout(liked, state.isShuffle, state.repeatMode),
                )
            }
        }
    }

    private fun buildCustomLayout(
        isLiked: Boolean = playbackController.isCurrentTrackLiked.value,
        isShuffle: Boolean = playbackController.playbackState.value.isShuffle,
        repeatMode: RepeatMode = playbackController.playbackState.value.repeatMode,
    ): List<CommandButton> {
        val likeButton = CommandButton.Builder(
            if (isLiked) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED,
        )
            .setDisplayName(if (isLiked) "Unlike" else "Like")
            .setSessionCommand(SessionCommand(ACTION_TOGGLE_LIKE, Bundle.EMPTY))
            .build()

        val shuffleButton = CommandButton.Builder(
            if (isShuffle) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF,
        )
            .setDisplayName(if (isShuffle) "Shuffle On" else "Shuffle Off")
            .setSessionCommand(SessionCommand(ACTION_TOGGLE_SHUFFLE, Bundle.EMPTY))
            .build()

        val repeatIcon = when (repeatMode) {
            RepeatMode.OFF -> CommandButton.ICON_REPEAT_OFF
            RepeatMode.ALL -> CommandButton.ICON_REPEAT_ALL
            RepeatMode.ONE -> CommandButton.ICON_REPEAT_ONE
        }
        val repeatButton = CommandButton.Builder(repeatIcon)
            .setDisplayName("Repeat: ${repeatMode.name}")
            .setSessionCommand(SessionCommand(ACTION_CYCLE_REPEAT, Bundle.EMPTY))
            .build()

        return listOf(likeButton, shuffleButton, repeatButton)
    }

    private inner class ControllerAwarePlayer(delegate: Player) : ForwardingPlayer(delegate) {
        private val sessionListeners = CopyOnWriteArraySet<Player.Listener>()

        override fun addListener(listener: Player.Listener) {
            sessionListeners.add(listener)
            super.addListener(listener)
        }

        override fun removeListener(listener: Player.Listener) {
            sessionListeners.remove(listener)
            super.removeListener(listener)
        }

        fun notifyDeckSwitched(state: PlaybackUiState) {
            val item = state.currentTrack?.toMediaItem()
            val meta = state.currentTrack?.toMediaMetadata() ?: MediaMetadata.EMPTY
            val repeat = state.repeatMode.toMedia3RepeatMode()
            val params = PlaybackParameters(state.playbackSpeed, 1.0f)
            for (listener in sessionListeners) {
                listener.onMediaItemTransition(item, Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
                listener.onMediaMetadataChanged(meta)
                listener.onShuffleModeEnabledChanged(state.isShuffle)
                listener.onRepeatModeChanged(repeat)
                listener.onPlaybackParametersChanged(params)
                listener.onIsPlayingChanged(state.isPlaying)
            }
        }

        fun notifyStateSync(prev: PlaybackUiState?, next: PlaybackUiState) {
            if (sessionListeners.isEmpty()) return
            val trackChanged = prev?.currentTrack?.id != next.currentTrack?.id ||
                prev?.currentTrack != next.currentTrack
            if (trackChanged) {
                val item = next.currentTrack?.toMediaItem()
                val meta = next.currentTrack?.toMediaMetadata() ?: MediaMetadata.EMPTY
                for (listener in sessionListeners) {
                    listener.onMediaItemTransition(item, Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
                    listener.onMediaMetadataChanged(meta)
                }
            }
            if (prev?.isShuffle != next.isShuffle) {
                for (listener in sessionListeners) {
                    listener.onShuffleModeEnabledChanged(next.isShuffle)
                }
            }
            if (prev?.repeatMode != next.repeatMode) {
                val repeat = next.repeatMode.toMedia3RepeatMode()
                for (listener in sessionListeners) {
                    listener.onRepeatModeChanged(repeat)
                }
            }
            if (prev?.playbackSpeed != next.playbackSpeed) {
                val params = PlaybackParameters(next.playbackSpeed, 1.0f)
                for (listener in sessionListeners) {
                    listener.onPlaybackParametersChanged(params)
                }
            }
            if (prev?.isPlaying != next.isPlaying) {
                for (listener in sessionListeners) {
                    listener.onIsPlayingChanged(next.isPlaying)
                }
            }
        }

        override fun getAvailableCommands(): Player.Commands {
            return super.getAvailableCommands().buildUpon()
                .addAll(
                    Player.COMMAND_PLAY_PAUSE,
                    Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                    Player.COMMAND_SET_SHUFFLE_MODE,
                    Player.COMMAND_SET_REPEAT_MODE,
                    Player.COMMAND_SET_SPEED_AND_PITCH,
                    Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                    Player.COMMAND_GET_METADATA,
                )
                .build()
        }

        override fun isCommandAvailable(command: Int): Boolean {
            return availableCommands.contains(command)
        }

        override fun play() {
            if (!playbackController.handleExternalMediaCommand(ListenTogetherCommandAction.PLAY)) {
                playbackController.play()
            }
        }

        override fun pause() {
            if (!playbackController.handleExternalMediaCommand(ListenTogetherCommandAction.PAUSE)) {
                playbackController.pause()
            }
        }

        override fun seekTo(positionMs: Long) {
            if (!playbackController.handleExternalMediaCommand(ListenTogetherCommandAction.SEEK, positionMs)) {
                playbackController.seekTo(positionMs)
            }
        }

        override fun seekToNext() {
            if (!playbackController.handleExternalMediaCommand(ListenTogetherCommandAction.NEXT)) {
                playbackController.next()
            }
        }

        override fun seekToNextMediaItem() {
            if (!playbackController.handleExternalMediaCommand(ListenTogetherCommandAction.NEXT)) {
                playbackController.next()
            }
        }

        override fun seekToPrevious() {
            if (!playbackController.handleExternalMediaCommand(ListenTogetherCommandAction.PREVIOUS)) {
                playbackController.previous()
            }
        }

        override fun seekToPreviousMediaItem() {
            if (!playbackController.handleExternalMediaCommand(ListenTogetherCommandAction.PREVIOUS)) {
                playbackController.previous()
            }
        }

        override fun hasNextMediaItem(): Boolean {
            val q = playbackController.queueState.value
            return q.userQueue.isNotEmpty() || q.contextQueue.isNotEmpty()
        }

        override fun hasPreviousMediaItem(): Boolean {
            return playbackController.playbackState.value.currentTrack != null
        }

        override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) {
            if (playbackController.playbackState.value.isShuffle != shuffleModeEnabled) {
                playbackController.toggleShuffle()
            }
        }

        override fun getShuffleModeEnabled(): Boolean {
            return playbackController.playbackState.value.isShuffle
        }

        override fun setRepeatMode(repeatMode: Int) {
            val mapped = when (repeatMode) {
                Player.REPEAT_MODE_ALL -> RepeatMode.ALL
                Player.REPEAT_MODE_ONE -> RepeatMode.ONE
                else -> RepeatMode.OFF
            }
            playbackController.setRepeatMode(mapped)
        }

        override fun getRepeatMode(): Int {
            return playbackController.playbackState.value.repeatMode.toMedia3RepeatMode()
        }

        override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
            playbackController.setPlaybackSpeed(playbackParameters.speed)
        }

        override fun getPlaybackParameters(): PlaybackParameters {
            val state = playbackController.playbackState.value
            return PlaybackParameters(state.playbackSpeed, 1.0f)
        }

        override fun getDuration(): Long {
            val delegateDur = super.getDuration()
            if (delegateDur != androidx.media3.common.C.TIME_UNSET && delegateDur > 0L) {
                return delegateDur
            }
            return playbackController.playbackState.value.durationMs
                .takeIf { it > 0L } ?: androidx.media3.common.C.TIME_UNSET
        }

        override fun getCurrentPosition(): Long {
            val delegatePos = super.getCurrentPosition()
            val statePos = playbackController.playbackState.value.positionMs
            return if (super.getCurrentMediaItem() == null && statePos > 0L) statePos else delegatePos
        }

        override fun getMediaMetadata(): MediaMetadata {
            val track = playbackController.playbackState.value.currentTrack
                ?: return super.getMediaMetadata()
            return track.toMediaMetadata()
        }

        override fun getCurrentMediaItem(): MediaItem? {
            val track = playbackController.playbackState.value.currentTrack
                ?: return super.getCurrentMediaItem()
            return track.toMediaItem()
        }
    }

    private inner class SessionCallback : MediaLibrarySession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                .buildUpon()
                .apply { customCommands.forEach { add(it) } }
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .setCustomLayout(buildCustomLayout())
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                ACTION_TOGGLE_LIKE -> playbackController.toggleCurrentTrackLike()
                ACTION_TOGGLE_SHUFFLE -> playbackController.toggleShuffle()
                ACTION_CYCLE_REPEAT -> playbackController.cycleRepeat()
                else -> return Futures.immediateFuture(
                    SessionResult(SessionError.ERROR_NOT_SUPPORTED),
                )
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val root = MediaItem.Builder()
                .setMediaId(ROOT_ID)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .setTitle("CODA")
                        .build(),
                )
                .build()
            return Futures.immediateFuture(LibraryResult.ofItem(root, params))
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val future = SettableFuture.create<LibraryResult<MediaItem>>()
            serviceScope.launch {
                val item = runCatching { resolveSingleBrowseItem(mediaId) }.getOrNull()
                if (item != null) {
                    future.set(LibraryResult.ofItem(item, null))
                } else {
                    future.set(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
                }
            }
            return future
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            val safePage = page.coerceAtLeast(0)
            val safeSize = pageSize.coerceIn(1, MAX_PAGE_SIZE)
            serviceScope.launch {
                val items = runCatching {
                    loadChildrenForParent(parentId, safePage, safeSize)
                }.getOrDefault(emptyList())
                future.set(LibraryResult.ofItemList(ImmutableList.copyOf(items), params))
            }
            return future
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            val future = SettableFuture.create<MutableList<MediaItem>>()
            serviceScope.launch {
                val resolved = withContext(Dispatchers.IO) {
                    resolveMediaItemsToTracks(mediaItems).second.map { it.toMediaItem() }.toMutableList()
                }
                if (resolved.isEmpty()) {
                    future.set(mediaItems)
                } else {
                    future.set(resolved)
                }
            }
            return future
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            serviceScope.launch {
                val (contextTracks, selectedTracks) = withContext(Dispatchers.IO) {
                    resolveMediaItemsToTracks(mediaItems)
                }
                if (selectedTracks.isNotEmpty()) {
                    val safeIdx = startIndex.coerceIn(0, selectedTracks.lastIndex)
                    val targetTrack = selectedTracks[safeIdx]
                    val queueContext = if (contextTracks.isNotEmpty()) contextTracks else selectedTracks
                    playbackController.playTrack(targetTrack, contextQueue = queueContext)
                    if (startPositionMs > 0L) {
                        playbackController.seekTo(startPositionMs)
                    }
                    val resolvedItems = selectedTracks.map { it.toMediaItem() }
                    future.set(
                        MediaSession.MediaItemsWithStartPosition(
                            resolvedItems,
                            safeIdx,
                            startPositionMs.coerceAtLeast(0L),
                        ),
                    )
                } else {
                    future.set(
                        MediaSession.MediaItemsWithStartPosition(
                            mediaItems,
                            startIndex.coerceAtLeast(0),
                            startPositionMs.coerceAtLeast(0L),
                        ),
                    )
                }
            }
            return future
        }
    }

    private suspend fun resolveSingleBrowseItem(mediaId: String): MediaItem? {
        return when {
            mediaId == ROOT_ID -> MediaItem.Builder()
                .setMediaId(ROOT_ID)
                .setMediaMetadata(
                    MediaMetadata.Builder().setTitle("CODA").setIsBrowsable(true).setIsPlayable(false).build(),
                )
                .build()
            mediaId == NODE_SONGS -> buildFolderItem(NODE_SONGS, "Songs", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
            mediaId == NODE_ALBUMS -> buildFolderItem(NODE_ALBUMS, "Albums", MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS)
            mediaId == NODE_PLAYLISTS -> buildFolderItem(NODE_PLAYLISTS, "Playlists", MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS)
            mediaId.startsWith(ALBUM_PREFIX) -> {
                val albumName = mediaId.removePrefix(ALBUM_PREFIX)
                buildFolderItem(mediaId, albumName, MediaMetadata.MEDIA_TYPE_ALBUM)
            }
            mediaId.startsWith(PLAYLIST_PREFIX) -> withContext(Dispatchers.IO) {
                val pid = mediaId.removePrefix(PLAYLIST_PREFIX)
                val pl = playlistDao.getPlaylistWithTracks(pid)?.playlist ?: return@withContext null
                buildFolderItem(mediaId, pl.name, MediaMetadata.MEDIA_TYPE_PLAYLIST)
            }
            else -> withContext(Dispatchers.IO) {
                findTrackById(mediaId)?.toMediaItem()
            }
        }
    }

    private suspend fun loadChildrenForParent(
        parentId: String,
        page: Int,
        pageSize: Int,
    ): List<MediaItem> {
        val offset = page * pageSize
        return when {
            parentId == ROOT_ID -> {
                listOf(
                    buildFolderItem(NODE_SONGS, "Songs", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
                    buildFolderItem(NODE_ALBUMS, "Albums", MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS),
                    buildFolderItem(NODE_PLAYLISTS, "Playlists", MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS),
                ).drop(offset).take(pageSize)
            }
            parentId == NODE_SONGS -> withContext(Dispatchers.IO) {
                val dbTracks = libraryDao.getAllTracks().map { it.toDomain() }
                val queueFallback = (playbackController.queueState.value.userQueue +
                    playbackController.queueState.value.contextQueue)
                val source = (dbTracks + queueFallback).distinctBy { it.id }
                source.drop(offset).take(pageSize).map { it.toMediaItem() }
            }
            parentId == NODE_ALBUMS -> withContext(Dispatchers.IO) {
                val tracks = libraryDao.getAllTracks().map { it.toDomain() }
                tracks.groupBy { it.album.ifBlank { "Singles & Standalone" } }
                    .entries
                    .sortedBy { it.key.lowercase() }
                    .drop(offset)
                    .take(pageSize)
                    .map { (albumName, albumTracks) ->
                        val rep = albumTracks.first()
                        val art = albumTracks.firstNotNullOfOrNull { it.coverArt?.takeIf(String::isNotBlank) }
                        buildAlbumItem(albumName, rep.albumArtist ?: rep.artist, art)
                    }
            }
            parentId.startsWith(ALBUM_PREFIX) -> withContext(Dispatchers.IO) {
                val albumName = parentId.removePrefix(ALBUM_PREFIX)
                libraryDao.getAllTracks()
                    .map { it.toDomain() }
                    .filter { it.album.ifBlank { "Singles & Standalone" } == albumName }
                    .sortedWith(
                        compareBy<Track>(
                            { it.discNumber ?: 1 },
                            { it.trackNumber ?: Int.MAX_VALUE },
                            { it.title.lowercase() },
                        ),
                    )
                    .drop(offset)
                    .take(pageSize)
                    .map { it.toMediaItem() }
            }
            parentId == NODE_PLAYLISTS -> withContext(Dispatchers.IO) {
                playlistDao.getPlaylistsWithTracks()
                    .drop(offset)
                    .take(pageSize)
                    .map { entry ->
                        buildFolderItem(
                            id = "$PLAYLIST_PREFIX${entry.playlist.id}",
                            title = entry.playlist.name,
                            mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
                        )
                    }
            }
            parentId.startsWith(PLAYLIST_PREFIX) -> withContext(Dispatchers.IO) {
                val playlistId = parentId.removePrefix(PLAYLIST_PREFIX)
                playlistDao.getPlaylistTracksOrdered(playlistId)
                    .map { it.toDomain() }
                    .drop(offset)
                    .take(pageSize)
                    .map { it.toMediaItem() }
            }
            else -> emptyList()
        }
    }

    private suspend fun resolveMediaItemsToTracks(
        mediaItems: List<MediaItem>,
    ): Pair<List<Track>, List<Track>> {
        val resolved = ArrayList<Track>(mediaItems.size)
        var contextTracks: List<Track> = emptyList()

        for (item in mediaItems) {
            val id = item.mediaId
            when {
                id.startsWith(PLAYLIST_PREFIX) -> {
                    val playlistId = id.removePrefix(PLAYLIST_PREFIX)
                    val tracks = playlistDao.getPlaylistTracksOrdered(playlistId).map { it.toDomain() }
                    if (contextTracks.isEmpty()) contextTracks = tracks
                    resolved.addAll(tracks)
                }
                id.startsWith(ALBUM_PREFIX) -> {
                    val albumName = id.removePrefix(ALBUM_PREFIX)
                    val tracks = libraryDao.getAllTracks()
                        .map { it.toDomain() }
                        .filter { it.album.ifBlank { "Singles & Standalone" } == albumName }
                        .sortedWith(
                            compareBy<Track>(
                                { it.discNumber ?: 1 },
                                { it.trackNumber ?: Int.MAX_VALUE },
                                { it.title.lowercase() },
                            ),
                        )
                    if (contextTracks.isEmpty()) contextTracks = tracks
                    resolved.addAll(tracks)
                }
                else -> {
                    val track = findTrackById(id)
                    if (track != null) {
                        resolved.add(track)
                    }
                }
            }
        }
        if (contextTracks.isEmpty() && resolved.size == 1) {
            val dbTracks = libraryDao.getAllTracks().map { it.toDomain() }
            if (dbTracks.any { it.id == resolved.first().id }) {
                contextTracks = dbTracks
            }
        }
        return contextTracks to resolved
    }

    private suspend fun findTrackById(id: String): Track? {
        if (id.isBlank()) return null
        val queue = playbackController.queueState.value
        val cur = playbackController.playbackState.value.currentTrack
        if (cur?.id == id) return cur
        queue.userQueue.firstOrNull { it.id == id }?.let { return it }
        queue.contextQueue.firstOrNull { it.id == id }?.let { return it }
        return libraryDao.getTrackById(id)?.toDomain()
    }

    private fun buildFolderItem(id: String, title: String, mediaType: Int): MediaItem {
        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(mediaType)
                    .build(),
            )
            .build()
    }

    private fun buildAlbumItem(albumName: String, artist: String, coverArt: String?): MediaItem {
        val metaBuilder = MediaMetadata.Builder()
            .setTitle(albumName)
            .setArtist(artist)
            .setAlbumTitle(albumName)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_ALBUM)
        parseArtUri(coverArt)?.let { metaBuilder.setArtworkUri(it) }
        return MediaItem.Builder()
            .setMediaId("$ALBUM_PREFIX$albumName")
            .setMediaMetadata(metaBuilder.build())
            .build()
    }

    companion object {
        const val ROOT_ID = "coda_root"
        const val NODE_SONGS = "coda_songs"
        const val NODE_ALBUMS = "coda_albums"
        const val NODE_PLAYLISTS = "coda_playlists"
        const val ALBUM_PREFIX = "coda_album:"
        const val PLAYLIST_PREFIX = "coda_playlist:"
        const val ACTION_TOGGLE_LIKE = "com.coda.player.ACTION_TOGGLE_LIKE"
        const val ACTION_TOGGLE_SHUFFLE = "com.coda.player.ACTION_TOGGLE_SHUFFLE"
        const val ACTION_CYCLE_REPEAT = "com.coda.player.ACTION_CYCLE_REPEAT"
        const val EXTRA_START_FOREGROUND = "com.coda.player.EXTRA_START_FOREGROUND"
        const val NOTIFICATION_CHANNEL_ID = "coda_playback_channel"
        const val NOTIFICATION_ID = 1001
        private const val MAX_PAGE_SIZE = 200

        @Volatile
        var isRunning: Boolean = false
            private set

        private fun RepeatMode.toMedia3RepeatMode(): Int = when (this) {
            RepeatMode.OFF -> Player.REPEAT_MODE_OFF
            RepeatMode.ALL -> Player.REPEAT_MODE_ALL
            RepeatMode.ONE -> Player.REPEAT_MODE_ONE
        }

        private fun parseArtUri(art: String?): Uri? {
            if (art.isNullOrBlank()) return null
            return runCatching {
                if (art.contains("://") || art.startsWith("content:") || art.startsWith("file:")) {
                    Uri.parse(art)
                } else {
                    Uri.fromFile(java.io.File(art))
                }
            }.getOrNull()
        }

        internal fun Track.toMediaMetadata(): MediaMetadata {
            val builder = MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            parseArtUri(coverArt)?.let { builder.setArtworkUri(it) }
            return builder.build()
        }

        internal fun Track.toMediaItem(): MediaItem {
            val uriString = resolvePlaybackUri()
            val builder = MediaItem.Builder()
                .setMediaId(id)
                .setMediaMetadata(toMediaMetadata())
            if (uriString.isNotBlank()) {
                val parsed = if (uriString.contains("://") ||
                    uriString.startsWith("content:") ||
                    uriString.startsWith("file:")
                ) {
                    Uri.parse(uriString)
                } else {
                    Uri.fromFile(java.io.File(uriString))
                }
                builder.setUri(parsed)
            }
            return builder.build()
        }
    }
}
