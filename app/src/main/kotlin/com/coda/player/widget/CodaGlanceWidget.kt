package com.coda.player.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.media3.common.util.UnstableApi
import com.coda.player.MainActivity
import com.coda.player.R
import com.coda.player.core.audio.PlaybackController
import com.coda.player.core.library.LibraryRepository
import com.coda.player.core.library.PlaylistRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/**
 * Responsive Glance Home Screen Widget displaying CODA branding, current track title/artist,
 * artwork thumbnail, Like toggle, transport controls (Prev / Play-Pause / Next),
 * Up Next preview, and quick playback shortcuts in expanded 4x2+ sizes.
 */
class CodaGlanceWidget : GlanceAppWidget() {

    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(COMPACT_SIZE, EXPANDED_SIZE),
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val prefs = currentState<Preferences>()
            val size = LocalSize.current
            val title = prefs[KEY_TRACK_TITLE]?.takeIf { it.isNotBlank() } ?: "No track playing"
            val artist = prefs[KEY_TRACK_ARTIST]?.takeIf { it.isNotBlank() } ?: "Tap to browse CODA"
            val isPlaying = prefs[KEY_IS_PLAYING] ?: false
            val isLiked = prefs[KEY_IS_LIKED] ?: false
            val hasTrack = !prefs[KEY_TRACK_ID].isNullOrBlank()
            val upNextLabel = prefs[KEY_UP_NEXT_LABEL].orEmpty()
            val coverPath = prefs[KEY_COVER_ART]
            val accentHex = prefs[KEY_ACCENT_HEX] ?: DEFAULT_ACCENT_HEX

            WidgetContent(
                context = context,
                title = title,
                artist = artist,
                isPlaying = isPlaying,
                isLiked = isLiked,
                hasTrack = hasTrack,
                upNextLabel = upNextLabel,
                coverPath = coverPath,
                accentColor = Color(accentHex),
                isExpanded = size.height >= EXPANDED_HEIGHT_THRESHOLD,
            )
        }
    }

    @Composable
    private fun WidgetContent(
        context: Context,
        title: String,
        artist: String,
        isPlaying: Boolean,
        isLiked: Boolean,
        hasTrack: Boolean,
        upNextLabel: String,
        coverPath: String?,
        accentColor: Color,
        isExpanded: Boolean,
    ) {
        val bgSurface = Color(0xFF101016)
        val bgTile = Color(0xFF1A1A24)
        val textPrimary = Color(0xFFF8FAFC)
        val textSecondary = Color(0xFF94A3B8)

        val artBitmap = remember(coverPath) {
            coverPath?.let { path -> decodeBoundedWidgetBitmap(context, path) }
        }

        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(bgSurface)
                .cornerRadius(18.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Artwork + Track Info (tapping opens MainActivity)
                Row(
                    modifier = GlanceModifier
                        .defaultWeight()
                        .clickable(actionStartActivity<MainActivity>()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = GlanceModifier
                            .size(50.dp)
                            .background(bgTile)
                            .cornerRadius(12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (artBitmap != null) {
                            Image(
                                provider = ImageProvider(artBitmap),
                                contentDescription = title,
                                contentScale = ContentScale.Crop,
                                modifier = GlanceModifier
                                    .fillMaxSize()
                                    .cornerRadius(12.dp),
                            )
                        } else {
                            Image(
                                provider = ImageProvider(R.drawable.ic_coda_music_note),
                                contentDescription = "CODA",
                                modifier = GlanceModifier.size(24.dp),
                            )
                        }
                    }

                    Spacer(modifier = GlanceModifier.width(10.dp))

                    Column(
                        modifier = GlanceModifier.defaultWeight(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "CODA",
                            style = TextStyle(
                                color = ColorProvider(accentColor),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            maxLines = 1,
                        )
                        Spacer(modifier = GlanceModifier.height(1.dp))
                        Text(
                            text = title,
                            style = TextStyle(
                                color = ColorProvider(textPrimary),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            maxLines = 1,
                        )
                        Text(
                            text = artist,
                            style = TextStyle(
                                color = ColorProvider(textSecondary),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Normal,
                            ),
                            maxLines = 1,
                        )
                    }
                }

                Spacer(modifier = GlanceModifier.width(8.dp))

                // Transport buttons: Like / Prev / Play-Pause / Next
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (hasTrack) {
                        Box(
                            modifier = GlanceModifier
                                .size(34.dp)
                                .background(bgTile)
                                .cornerRadius(17.dp)
                                .clickable(actionRunCallback<CodaWidgetToggleLikeAction>()),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                provider = ImageProvider(
                                    if (isLiked) R.drawable.ic_coda_heart_filled else R.drawable.ic_coda_heart_outline,
                                ),
                                contentDescription = if (isLiked) "Unlike" else "Like",
                                colorFilter = ColorFilter.tint(
                                    ColorProvider(if (isLiked) accentColor else textSecondary),
                                ),
                                modifier = GlanceModifier.size(16.dp),
                            )
                        }
                        Spacer(modifier = GlanceModifier.width(5.dp))
                    }

                    Box(
                        modifier = GlanceModifier
                            .size(34.dp)
                            .background(bgTile)
                            .cornerRadius(17.dp)
                            .clickable(actionRunCallback<CodaWidgetPrevAction>()),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            provider = ImageProvider(R.drawable.ic_coda_prev),
                            contentDescription = "Previous",
                            modifier = GlanceModifier.size(17.dp),
                        )
                    }

                    Spacer(modifier = GlanceModifier.width(5.dp))

                    Box(
                        modifier = GlanceModifier
                            .size(40.dp)
                            .background(accentColor)
                            .cornerRadius(20.dp)
                            .clickable(actionRunCallback<CodaWidgetPlayPauseAction>()),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            provider = ImageProvider(
                                if (isPlaying) R.drawable.ic_coda_pause else R.drawable.ic_coda_play,
                            ),
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            modifier = GlanceModifier.size(19.dp),
                        )
                    }

                    Spacer(modifier = GlanceModifier.width(5.dp))

                    Box(
                        modifier = GlanceModifier
                            .size(34.dp)
                            .background(bgTile)
                            .cornerRadius(17.dp)
                            .clickable(actionRunCallback<CodaWidgetNextAction>()),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            provider = ImageProvider(R.drawable.ic_coda_next),
                            contentDescription = "Next",
                            modifier = GlanceModifier.size(17.dp),
                        )
                    }
                }
            }

            if (isExpanded) {
                Spacer(modifier = GlanceModifier.height(8.dp))

                if (upNextLabel.isNotBlank()) {
                    Text(
                        text = upNextLabel,
                        style = TextStyle(
                            color = ColorProvider(textSecondary),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        maxLines = 1,
                        modifier = GlanceModifier.fillMaxWidth(),
                    )
                    Spacer(modifier = GlanceModifier.height(6.dp))
                }

                // Quick Shortcut Chips in Expanded Layout
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WidgetShortcutPill(
                        label = "Shuffle All",
                        iconRes = R.drawable.ic_coda_shuffle,
                        bgColor = bgTile,
                        tint = accentColor,
                        textColor = textPrimary,
                        modifier = GlanceModifier
                            .defaultWeight()
                            .clickable(actionRunCallback<CodaWidgetShuffleAllAction>()),
                    )

                    Spacer(modifier = GlanceModifier.width(8.dp))

                    WidgetShortcutPill(
                        label = "Liked Songs",
                        iconRes = R.drawable.ic_coda_heart_filled,
                        bgColor = bgTile,
                        tint = accentColor,
                        textColor = textPrimary,
                        modifier = GlanceModifier
                            .defaultWeight()
                            .clickable(actionRunCallback<CodaWidgetPlayLikedAction>()),
                    )
                }
            }
        }
    }

    @Composable
    private fun WidgetShortcutPill(
        label: String,
        iconRes: Int,
        bgColor: Color,
        tint: Color,
        textColor: Color,
        modifier: ModifierAlias = GlanceModifier,
    ) {
        Row(
            modifier = modifier
                .background(bgColor)
                .cornerRadius(12.dp)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(
                provider = ImageProvider(iconRes),
                contentDescription = null,
                colorFilter = ColorFilter.tint(ColorProvider(tint)),
                modifier = GlanceModifier.size(14.dp),
            )
            Spacer(modifier = GlanceModifier.width(6.dp))
            Text(
                text = label,
                style = TextStyle(
                    color = ColorProvider(textColor),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
            )
        }
    }

    companion object {
        val COMPACT_SIZE = DpSize(220.dp, 64.dp)
        val EXPANDED_SIZE = DpSize(220.dp, 136.dp)
        private val EXPANDED_HEIGHT_THRESHOLD = 115.dp

        val KEY_TRACK_ID = stringPreferencesKey("coda_widget_track_id")
        val KEY_TRACK_TITLE = stringPreferencesKey("coda_widget_track_title")
        val KEY_TRACK_ARTIST = stringPreferencesKey("coda_widget_track_artist")
        val KEY_COVER_ART = stringPreferencesKey("coda_widget_cover_art")
        val KEY_IS_PLAYING = booleanPreferencesKey("coda_widget_is_playing")
        val KEY_IS_LIKED = booleanPreferencesKey("coda_widget_is_liked")
        val KEY_UP_NEXT_LABEL = stringPreferencesKey("coda_widget_up_next_label")
        val KEY_ACCENT_HEX = longPreferencesKey("coda_widget_accent_hex")
        const val DEFAULT_ACCENT_HEX = 0xFF19E6A0L
    }
}

private typealias ModifierAlias = GlanceModifier

class CodaGlanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CodaGlanceWidget()
}

@OptIn(UnstableApi::class)
@EntryPoint
@InstallIn(SingletonComponent::class)
interface CodaWidgetEntryPoint {
    fun playbackController(): PlaybackController
    fun libraryRepository(): LibraryRepository
    fun playlistRepository(): PlaylistRepository
    fun widgetUpdater(): CodaWidgetUpdater
}

@OptIn(UnstableApi::class)
class CodaWidgetPlayPauseAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val entry = EntryPointAccessors.fromApplication(
            context.applicationContext,
            CodaWidgetEntryPoint::class.java,
        )
        performWidgetTransportAction(
            context = context,
            controller = entry.playbackController(),
            libraryRepo = entry.libraryRepository(),
            playlistRepo = entry.playlistRepository(),
            widgetUpdater = entry.widgetUpdater(),
            command = WidgetTransportCommand.PLAY_PAUSE,
        )
    }
}

@OptIn(UnstableApi::class)
class CodaWidgetPrevAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val entry = EntryPointAccessors.fromApplication(
            context.applicationContext,
            CodaWidgetEntryPoint::class.java,
        )
        performWidgetTransportAction(
            context = context,
            controller = entry.playbackController(),
            libraryRepo = entry.libraryRepository(),
            playlistRepo = entry.playlistRepository(),
            widgetUpdater = entry.widgetUpdater(),
            command = WidgetTransportCommand.PREVIOUS,
        )
    }
}

@OptIn(UnstableApi::class)
class CodaWidgetNextAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val entry = EntryPointAccessors.fromApplication(
            context.applicationContext,
            CodaWidgetEntryPoint::class.java,
        )
        performWidgetTransportAction(
            context = context,
            controller = entry.playbackController(),
            libraryRepo = entry.libraryRepository(),
            playlistRepo = entry.playlistRepository(),
            widgetUpdater = entry.widgetUpdater(),
            command = WidgetTransportCommand.NEXT,
        )
    }
}

@OptIn(UnstableApi::class)
class CodaWidgetToggleLikeAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val entry = EntryPointAccessors.fromApplication(
            context.applicationContext,
            CodaWidgetEntryPoint::class.java,
        )
        performWidgetTransportAction(
            context = context,
            controller = entry.playbackController(),
            libraryRepo = entry.libraryRepository(),
            playlistRepo = entry.playlistRepository(),
            widgetUpdater = entry.widgetUpdater(),
            command = WidgetTransportCommand.TOGGLE_LIKE,
        )
    }
}

@OptIn(UnstableApi::class)
class CodaWidgetShuffleAllAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val entry = EntryPointAccessors.fromApplication(
            context.applicationContext,
            CodaWidgetEntryPoint::class.java,
        )
        performWidgetTransportAction(
            context = context,
            controller = entry.playbackController(),
            libraryRepo = entry.libraryRepository(),
            playlistRepo = entry.playlistRepository(),
            widgetUpdater = entry.widgetUpdater(),
            command = WidgetTransportCommand.SHUFFLE_ALL,
        )
    }
}

@OptIn(UnstableApi::class)
class CodaWidgetPlayLikedAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val entry = EntryPointAccessors.fromApplication(
            context.applicationContext,
            CodaWidgetEntryPoint::class.java,
        )
        performWidgetTransportAction(
            context = context,
            controller = entry.playbackController(),
            libraryRepo = entry.libraryRepository(),
            playlistRepo = entry.playlistRepository(),
            widgetUpdater = entry.widgetUpdater(),
            command = WidgetTransportCommand.PLAY_LIKED,
        )
    }
}

internal enum class WidgetTransportCommand {
    PLAY_PAUSE,
    PREVIOUS,
    NEXT,
    TOGGLE_LIKE,
    SHUFFLE_ALL,
    PLAY_LIKED,
}

@OptIn(UnstableApi::class)
internal suspend fun performWidgetTransportAction(
    context: Context,
    controller: PlaybackController,
    libraryRepo: LibraryRepository,
    widgetUpdater: CodaWidgetUpdater,
    command: WidgetTransportCommand,
    playlistRepo: PlaylistRepository? = null,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) {
    val needsLibraryTracks = command == WidgetTransportCommand.SHUFFLE_ALL ||
        command == WidgetTransportCommand.PLAY_LIKED ||
        controller.playbackState.value.currentTrack == null
    val tracks = if (needsLibraryTracks) {
        withContext(ioDispatcher) {
            libraryRepo.tracks.value.ifEmpty { libraryRepo.hydrateCache() }
        }
    } else {
        emptyList()
    }
    val likedIds = if (command == WidgetTransportCommand.PLAY_LIKED && playlistRepo != null) {
        withContext(ioDispatcher) {
            runCatching { playlistRepo.likedTrackIds.first() }.getOrDefault(emptySet())
        }
    } else {
        emptySet()
    }

    withContext(mainDispatcher) {
        when (command) {
            WidgetTransportCommand.SHUFFLE_ALL -> {
                if (tracks.isNotEmpty()) {
                    if (!controller.playbackState.value.isShuffle) {
                        controller.toggleShuffle()
                    }
                    controller.playFreshRandom(tracks) ?: controller.playTrack(tracks.first(), tracks)
                } else {
                    launchAppActivity(context)
                }
            }
            WidgetTransportCommand.PLAY_LIKED -> {
                val likedTracks = tracks.filter { it.id in likedIds }
                val queue = likedTracks.ifEmpty { tracks }
                if (queue.isNotEmpty()) {
                    controller.playTrack(queue.first(), queue, "liked")
                } else {
                    launchAppActivity(context)
                }
            }
            WidgetTransportCommand.TOGGLE_LIKE -> {
                if (controller.playbackState.value.currentTrack == null && tracks.isNotEmpty()) {
                    controller.restoreLastTrackIfNeeded(tracks)
                }
                if (controller.playbackState.value.currentTrack != null) {
                    controller.toggleCurrentTrackLike()
                }
            }
            WidgetTransportCommand.PLAY_PAUSE,
            WidgetTransportCommand.PREVIOUS,
            WidgetTransportCommand.NEXT -> {
                if (controller.playbackState.value.currentTrack == null) {
                    if (tracks.isNotEmpty()) {
                        controller.restoreLastTrackIfNeeded(tracks)
                        val restored = controller.playbackState.value.currentTrack != null
                        when (command) {
                            WidgetTransportCommand.PLAY_PAUSE -> {
                                if (restored) {
                                    controller.play()
                                } else {
                                    controller.playTrack(tracks.first(), tracks)
                                }
                            }
                            WidgetTransportCommand.PREVIOUS -> {
                                if (restored) {
                                    controller.previous()
                                } else {
                                    controller.playTrack(tracks.first(), tracks)
                                }
                            }
                            WidgetTransportCommand.NEXT ->
                                controller.playFreshRandom(tracks) ?: controller.playTrack(tracks.first(), tracks)
                            else -> Unit
                        }
                    } else {
                        launchAppActivity(context)
                    }
                } else {
                    when (command) {
                        WidgetTransportCommand.PLAY_PAUSE -> controller.togglePlayPause()
                        WidgetTransportCommand.PREVIOUS -> controller.previous()
                        WidgetTransportCommand.NEXT -> controller.next()
                        else -> Unit
                    }
                }
            }
        }
    }
    widgetUpdater.syncNow()
}

private fun launchAppActivity(context: Context) {
    val launch = Intent(context, MainActivity::class.java).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(launch)
}

private fun decodeBoundedWidgetBitmap(context: Context, path: String): Bitmap? = runCatching {
    val maxPx = CodaWidgetUpdater.MAX_WIDGET_ART_PX
    if (path.startsWith("content://", ignoreCase = true)) {
        val uri = Uri.parse(path)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        var sampleSize = 1
        while (max(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > maxPx) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        }
    } else {
        val file = File(path.removePrefix("file://"))
        if (!file.exists() || file.length() <= 0L) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sampleSize = 1
        while (max(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > maxPx) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        BitmapFactory.decodeFile(file.absolutePath, opts)
    }
}.getOrNull()
