package com.coda.player.core.library

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class LibraryHttpClient

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class LibraryScope

@Module
@InstallIn(SingletonComponent::class)
object LibraryModule {

    @Provides
    @Singleton
    @LibraryHttpClient
    fun provideLibraryOkHttpClient(): OkHttpClient {
        return OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .writeTimeout(4, TimeUnit.SECONDS)
            .build()
    }

    @Provides
    @Singleton
    @LibraryScope
    fun provideLibraryCoroutineScope(): CoroutineScope {
        return CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @Provides
    @Singleton
    fun provideMediaLibraryObserver(
        @ApplicationContext context: Context,
        @LibraryScope scope: CoroutineScope,
        libraryRepository: LibraryRepository,
    ): MediaLibraryObserver {
        return MediaLibraryObserver(
            context = context,
            scope = scope,
            debounceMs = MediaLibraryObserver.DEFAULT_DEBOUNCE_MS,
            onMediaChanged = { libraryRepository.scanLibrary() },
        )
    }
}
