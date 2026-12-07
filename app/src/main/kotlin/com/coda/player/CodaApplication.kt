package com.coda.player

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import androidx.hilt.work.HiltWorkerFactory
import androidx.media3.common.util.UnstableApi
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.size.Precision
import com.coda.player.core.audio.PlaybackController
import com.coda.player.core.library.LibraryRepository
import com.coda.player.viewmodel.ListenTogetherCoordinator
import com.coda.player.widget.CodaWidgetUpdater
import dagger.hilt.android.HiltAndroidApp
import okhttp3.OkHttpClient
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
class CodaApplication : Application(), Configuration.Provider, SingletonImageLoader.Factory {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var widgetUpdater: CodaWidgetUpdater

    @Inject
    lateinit var playbackController: PlaybackController

    @Inject
    lateinit var libraryRepository: LibraryRepository

    @Inject
    lateinit var okHttpClient: OkHttpClient

    @Inject
    lateinit var listenTogetherCoordinator: ListenTogetherCoordinator

    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun newImageLoader(context: Context): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                if (::okHttpClient.isInitialized) {
                    add(OkHttpNetworkFetcherFactory(callFactory = { okHttpClient }))
                } else {
                    add(OkHttpNetworkFetcherFactory())
                }
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.25)
                    .build()
            }
            .precision(Precision.INEXACT)
            .build()
    }

    override fun onCreate() {
        super.onCreate()
        applicationScope.launch {
            restoreLastTrackAndStartWidgetUpdater(
                libraryRepository = libraryRepository,
                playbackController = playbackController,
                widgetUpdater = widgetUpdater,
            )
        }
        registerNetworkReconnectCallback()
    }

    private fun registerNetworkReconnectCallback() {
        runCatching {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    listenTogetherCoordinator.onNetworkAvailable()
                }
            }
            cm.registerDefaultNetworkCallback(cb)
            networkCallback = cb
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
