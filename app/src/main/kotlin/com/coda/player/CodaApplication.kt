package com.coda.player

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.media3.common.util.UnstableApi
import androidx.work.Configuration
import com.coda.player.core.audio.PlaybackController
import com.coda.player.core.library.LibraryRepository
import com.coda.player.widget.CodaWidgetUpdater
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

@androidx.annotation.OptIn(UnstableApi::class)
@HiltAndroidApp
class CodaApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var widgetUpdater: CodaWidgetUpdater

    @Inject
    lateinit var playbackController: PlaybackController

    @Inject
    lateinit var libraryRepository: LibraryRepository

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        applicationScope.launch {
            restoreLastTrackAndStartWidgetUpdater(
                libraryRepository = libraryRepository,
                playbackController = playbackController,
                widgetUpdater = widgetUpdater,
            )
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
internal suspend fun restoreLastTrackAndStartWidgetUpdater(
    libraryRepository: LibraryRepository,
    playbackController: PlaybackController,
    widgetUpdater: CodaWidgetUpdater,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) {
    val tracks = withContext(ioDispatcher) {
        runCatching {
            libraryRepository.tracks.value.ifEmpty { libraryRepository.hydrateCache() }
        }.getOrDefault(libraryRepository.tracks.value)
    }
    if (tracks.isNotEmpty() && playbackController.playbackState.value.currentTrack == null) {
        withContext(mainDispatcher) {
            playbackController.restoreLastTrackIfNeeded(tracks)
        }
        // Let async DataStore restoration settle before syncing Glance widgets so cold launch does not flash blank.
        withTimeoutOrNull(350L) {
            playbackController.playbackState.first { it.currentTrack != null }
        }
    }
    widgetUpdater.start()
}
