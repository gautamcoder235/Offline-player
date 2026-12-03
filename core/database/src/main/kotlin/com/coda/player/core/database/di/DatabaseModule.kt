package com.coda.player.core.database.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import androidx.room.RoomDatabase
import com.coda.player.core.database.CodaDatabase
import com.coda.player.core.database.dao.AppStateKvDao
import com.coda.player.core.database.dao.LibraryDao
import com.coda.player.core.database.dao.LikedTracksDao
import com.coda.player.core.database.dao.PlayHistoryDao
import com.coda.player.core.database.dao.PlaylistDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideCodaDatabase(@ApplicationContext context: Context): CodaDatabase {
        return Room.databaseBuilder(
            context,
            CodaDatabase::class.java,
            CodaDatabase.DATABASE_NAME,
        )
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .addCallback(CodaDatabase.WAL_AND_FK_CALLBACK)
            .addMigrations(CodaDatabase.MIGRATION_1_2)
            .fallbackToDestructiveMigration()
            .build()
    }

    @Provides
    fun provideLibraryDao(db: CodaDatabase): LibraryDao = db.libraryDao()

    @Provides
    fun providePlaylistDao(db: CodaDatabase): PlaylistDao = db.playlistDao()

    @Provides
    fun providePlayHistoryDao(db: CodaDatabase): PlayHistoryDao = db.playHistoryDao()

    @Provides
    fun provideLikedTracksDao(db: CodaDatabase): LikedTracksDao = db.likedTracksDao()

    @Provides
    fun provideAppStateKvDao(db: CodaDatabase): AppStateKvDao = db.appStateKvDao()

    @Provides
    @Singleton
    fun providePreferencesDataStore(@ApplicationContext context: Context): DataStore<Preferences> {
        return PreferenceDataStoreFactory.create(
            produceFile = { context.preferencesDataStoreFile("coda_settings") },
        )
    }
}
