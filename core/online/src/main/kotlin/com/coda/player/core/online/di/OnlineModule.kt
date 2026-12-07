package com.coda.player.core.online.di

import android.content.Context
import androidx.work.WorkManager
import com.coda.player.core.online.AndroidDownloadStorage
import com.coda.player.core.online.DownloadStorage
import com.coda.player.core.online.DownloadWorkScheduler
import com.coda.player.core.online.NewPipeYouTubeStreamSource
import com.coda.player.core.online.OkHttpNewPipeDownloader
import com.coda.player.core.online.WorkManagerDownloadScheduler
import com.coda.player.core.online.YouTubeStreamSource
import com.coda.player.core.online.listentogether.ListenTogetherTransport
import com.coda.player.core.online.listentogether.MqttWebSocketTransport
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

/**
 * Hilt DI module for `:core:online` providing OkHttp, NewPipeExtractor initialization,
 * download storage/scheduling bindings, and online repositories.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class OnlineModule {

    @Binds
    @Singleton
    abstract fun bindYouTubeStreamSource(impl: NewPipeYouTubeStreamSource): YouTubeStreamSource

    @Binds
    @Singleton
    abstract fun bindDownloadStorage(impl: AndroidDownloadStorage): DownloadStorage

    @Binds
    @Singleton
    abstract fun bindDownloadWorkScheduler(impl: WorkManagerDownloadScheduler): DownloadWorkScheduler

    @Binds
    @Singleton
    abstract fun bindListenTogetherTransport(impl: MqttWebSocketTransport): ListenTogetherTransport

    companion object {
        @Provides
        @Singleton
        fun provideOkHttpClient(): OkHttpClient {
            // Prefer IPv4 addresses first so broken dual-stack IPv6 routes do not stall connects,
            // while still retaining IPv6 addresses for IPv6-only networks.
            val ipv4PreferredDns = object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    val addresses = Dns.SYSTEM.lookup(hostname)
                    return addresses.sortedBy { if (it is Inet4Address) 0 else 1 }
                }
            }
            return OkHttpClient.Builder()
                .dns(ipv4PreferredDns)
                .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
        }

        @Provides
        @Singleton
        fun provideNewPipeDownloader(okHttpClient: OkHttpClient): Downloader {
            val downloader = OkHttpNewPipeDownloader(okHttpClient)
            NewPipe.init(downloader)
            return downloader
        }

        @Provides
        @Singleton
        fun provideWorkManager(@ApplicationContext context: Context): WorkManager {
            return WorkManager.getInstance(context)
        }
    }
}
