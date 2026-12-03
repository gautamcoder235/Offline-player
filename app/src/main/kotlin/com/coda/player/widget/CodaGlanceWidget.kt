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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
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
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/**
 * Glance Home Screen Widget displaying CODA branding, current track title/artist,
 * optional cover art thumbnail, and transport controls (Prev / Play-Pause / Next).
 */
class CodaGlanceWidget : GlanceAppWidget() {

    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val prefs = currentState<Preferences>()
            val title = prefs[KEY_TRACK_TITLE]?.takeIf { it.isNotBlank() } ?: "No track playing"
            val artist = prefs[KEY_TRACK_ARTIST]?.takeIf { it.isNotBlank() } ?: "Tap to browse CODA"
            val isPlaying = prefs[KEY_IS_PLAYING] ?: false
            val coverPath = prefs[KEY_COVER_ART]
            val accentHex = prefs[KEY_ACCENT_HEX] ?: DEFAULT_ACCENT_HEX

            WidgetContent(
                context = context,
                title = title,
                artist = artist,
                isPlaying = isPlaying,
                coverPath = coverPath,
                accentColor = Color(accentHex),
            )
        }
    }

    @Composable
    private fun WidgetContent(
        context: Context,
        title: String,
        artist: String,
        isPlaying: Boolean,
        coverPath: String?,
        accentColor: Color,
    ) {
        val bgSurface = Color(0xFF101016)
        val bgTile = Color(0xFF1A1A24)
        val textPrimary = Color(0xFFF8FAFC)
        val textSecondary = Color(0xFF94A3B8)

        val artBitmap = remember(coverPath) {
            coverPath?.let { path -> decodeBoundedWidgetBitmap(context, path) }
        }

        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(bgSurface)
                .cornerRadius(18.dp)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            contentAlignment = Alignment.CenterStart,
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
                            .size(54.dp)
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
                                modifier = GlanceModifier.size(26.dp),
                            )
                        }
                    }

                    Spacer(modifier = GlanceModifier.width(12.dp))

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
                        Spacer(modifier = GlanceModifier.height(2.dp))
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

                Spacer(modifier = GlanceModifier.width(10.dp))

                // Transport buttons: Prev / Play-Pause / Next
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = GlanceModifier
                            .size(36.dp)
                            .background(bgTile)
                            .cornerRadius(18.dp)
                            .clickable(actionRunCallback<CodaWidgetPrevAction>()),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            provider = ImageProvider(R.drawable.ic_coda_prev),
                            contentDescription = "Previous",
                            modifier = GlanceModifier.size(18.dp),
                        )
                    }

                    Spacer(modifier = GlanceModifier.width(6.dp))

                    Box(
                        modifier = GlanceModifier
                            .size(42.dp)
                            .background(accentColor)
                            .cornerRadius(21.dp)
                            .clickable(actionRunCallback<CodaWidgetPlayPauseAction>()),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            provider = ImageProvider(
                                if (isPlaying) R.drawable.ic_coda_pause else R.drawable.ic_coda_play,
                            ),
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            modifier = GlanceModifier.size(20.dp),
                        )
                    }

                    Spacer(modifier = GlanceModifier.width(6.dp))

                    Box(
                        modifier = GlanceModifier
                            .size(36.dp)
                            .background(bgTile)
                            .cornerRadius(18.dp)
                            .clickable(actionRunCallback<CodaWidgetNextAction>()),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            provider = ImageProvider(R.drawable.ic_coda_next),
                            contentDescription = "Next",
                            modifier = GlanceModifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }

    companion object {
        val KEY_TRACK_ID = stringPreferencesKey("coda_widget_track_id")
        val KEY_TRACK_TITLE = stringPreferencesKey("coda_widget_track_title")
        val KEY_TRACK_ARTIST = stringPreferencesKey("coda_widget_track_artist")
        val KEY_COVER_ART = stringPreferencesKey("coda_widget_cover_art")
        val KEY_IS_PLAYING = booleanPreferencesKey("coda_widget_is_playing")
        val KEY_ACCENT_HEX = longPreferencesKey("coda_widget_accent_hex")
        const val DEFAULT_ACCENT_HEX = 0xFF19E6A0L
    }
}

class CodaGlanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CodaGlanceWidget()
}

@OptIn(UnstableApi::class)
@EntryPoint
@InstallIn(SingletonComponent::class)
interface CodaWidgetEntryPoint {
    fun playbackController(): PlaybackController
    fun libraryRepository(): LibraryRepository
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
            widgetUpdater = entry.widgetUpdater(),
            command = WidgetTransportCommand.NEXT,
        )
    }
}

internal enum class WidgetTransportCommand {
    PLAY_PAUSE,
    PREVIOUS,
    NEXT,
}

@OptIn(UnstableApi::class)
internal suspend fun performWidgetTransportAction(
    context: Context,
    controller: PlaybackController,
    libraryRepo: LibraryRepository,
    widgetUpdater: CodaWidgetUpdater,
    command: WidgetTransportCommand,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) {
    withContext(mainDispatcher) {
        if (controller.playbackState.value.currentTrack == null) {
            val tracks = withContext(ioDispatcher) {
                libraryRepo.tracks.value.ifEmpty { libraryRepo.hydrateCache() }
            }
            if (tracks.isNotEmpty()) {
                when (command) {
                    WidgetTransportCommand.PLAY_PAUSE ->
                        controller.playTrack(tracks.first(), tracks)
                    WidgetTransportCommand.PREVIOUS ->
                        controller.playTrack(tracks.first(), tracks)
                    WidgetTransportCommand.NEXT ->
                        controller.playFreshRandom(tracks) ?: controller.playTrack(tracks.first(), tracks)
                }
            } else {
                val launch = Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(launch)
            }
        } else {
            when (command) {
                WidgetTransportCommand.PLAY_PAUSE -> controller.togglePlayPause()
                WidgetTransportCommand.PREVIOUS -> controller.previous()
                WidgetTransportCommand.NEXT -> controller.next()
            }
        }
    }
    widgetUpdater.syncNow()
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
