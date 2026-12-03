package com.coda.player.core.audio.di

import android.content.Context
import androidx.media3.common.util.UnstableApi
import com.coda.player.core.audio.engine.DualDeckAudioEngine
import com.coda.player.core.audio.queue.QueueManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AudioModule {

    @Provides
    @Singleton
    @UnstableApi
    fun provideDualDeckAudioEngine(
        @ApplicationContext context: Context,
    ): DualDeckAudioEngine {
        return DualDeckAudioEngine(context)
    }

    @Provides
    @Singleton
    fun provideQueueManager(): QueueManager {
        return QueueManager()
    }
}
