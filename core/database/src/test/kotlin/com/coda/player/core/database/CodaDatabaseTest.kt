package com.coda.player.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.coda.player.core.database.entity.AppStateKvEntity
import com.coda.player.core.database.entity.PlaylistEntity
import com.coda.player.core.database.entity.TrackEntity
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CodaDatabaseTest {

    private lateinit var db: CodaDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CodaDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(CodaDatabase.WAL_AND_FK_CALLBACK)
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun track(
        id: String,
        title: String,
        dateAdded: Long = 1_700_000_000L,
        playCount: Int = 0,
        lastPlayed: Long? = null,
    ) = TrackEntity(
        id = id,
        filePath = "/music/$id.mp3",
        title = title,
        artist = "Artist $id",
        album = "Album $id",
        durationSec = 200.0,
        durationStr = "3:20",
        sizeBytes = 5_000_000L,
        streamUrl = "content://media/$id",
        dateAdded = dateAdded,
        playCount = playCount,
        lastPlayed = lastPlayed,
    )

    @Test
    fun upsertTracks_preservesPlayCountAndCascadeRelations() = runTest {
        val libraryDao = db.libraryDao()
        val playlistDao = db.playlistDao()
        val historyDao = db.playHistoryDao()

        libraryDao.upsertTracks(listOf(track("t1", "Alpha"), track("t2", "Beta")))
        playlistDao.createPlaylistWithTracks(
            PlaylistEntity(
                id = "pl_1",
                name = "Favorites",
                createdAt = 100L,
                updatedAt = 100L,
            ),
            listOf("t1", "t2"),
        )
        historyDao.recordPlaybackSession(
            trackId = "t1",
            timestampMs = 1_700_001_000_000L,
            durationPlayedSec = 45.0,
            completed = false,
            wasReplay = false,
        )

        // Re-scan updates metadata without wiping play_count or playlist membership
        libraryDao.upsertTracks(listOf(track("t1", "Alpha Remastered")))

        val refreshed = libraryDao.getTrackById("t1")!!
        assertThat(refreshed.title).isEqualTo("Alpha Remastered")
        assertThat(refreshed.playCount).isEqualTo(1)
        assertThat(playlistDao.getPlaylistTracksOrdered("pl_1").map { it.id })
            .containsExactly("t1", "t2").inOrder()
    }

    @Test
    fun smartPlaylistQueries_returnExpectedOrdering() = runTest {
        val libraryDao = db.libraryDao()
        val nowSec = 1_700_100_000L
        libraryDao.upsertTracks(
            listOf(
                track("t1", "Never Played", dateAdded = nowSec - 100, playCount = 0, lastPlayed = null),
                track("t2", "Most Played", dateAdded = nowSec - 2000, playCount = 12, lastPlayed = nowSec - 50),
                track("t3", "Recent Play", dateAdded = nowSec - 5000, playCount = 2, lastPlayed = nowSec - 10),
            ),
        )

        assertThat(libraryDao.getRecentlyAddedTracks(nowSec - 3000, 10).map { it.id })
            .containsExactly("t1", "t2").inOrder()
        assertThat(libraryDao.getRecentlyPlayedTracks(10).map { it.id })
            .containsExactly("t3", "t2").inOrder()
        assertThat(libraryDao.getNeverPlayedTracks(10).map { it.id })
            .containsExactly("t1")
        assertThat(libraryDao.getMostPlayedTracks(10).map { it.id })
            .containsExactly("t2", "t3").inOrder()
    }

    @Test
    fun playlistCascadeDeleteAndRepack_maintainsContiguousPositions() = runTest {
        val libraryDao = db.libraryDao()
        val playlistDao = db.playlistDao()
        libraryDao.upsertTracks(listOf(track("t1", "One"), track("t2", "Two"), track("t3", "Three")))
        playlistDao.createPlaylistWithTracks(
            PlaylistEntity(id = "pl_1", name = "Mix", createdAt = 10L, updatedAt = 10L),
            listOf("t1", "t2", "t3"),
        )

        playlistDao.removeTracksAndRepack("pl_1", setOf("t2"), nowSec = 20L)
        val refs = playlistDao.getPlaylistTrackRefs("pl_1")
        assertThat(refs.map { it.trackId to it.position })
            .containsExactly("t1" to 0, "t3" to 1).inOrder()

        playlistDao.reorderPlaylistTracks("pl_1", listOf("t3", "t1"), nowSec = 30L)
        assertThat(playlistDao.getPlaylistTracksOrdered("pl_1").map { it.id })
            .containsExactly("t3", "t1").inOrder()

        playlistDao.deletePlaylist("pl_1")
        assertThat(playlistDao.getPlaylistTrackRefs("pl_1")).isEmpty()
    }

    @Test
    fun likedTracksAndAppStateKv_persistAndObserve() = runTest {
        val likedDao = db.likedTracksDao()
        val kvDao = db.appStateKvDao()

        assertThat(likedDao.toggleLike("t1", 1000L)).isTrue()
        assertThat(likedDao.observeLikedTrackIds().first()).containsExactly("t1")
        assertThat(likedDao.toggleLike("t1", 2000L)).isFalse()
        assertThat(likedDao.observeLikedTrackIds().first()).isEmpty()

        kvDao.upsertValue(AppStateKvEntity(key = "migrated_v1", value = "true", updatedAt = 123L))
        assertThat(kvDao.getValue("migrated_v1")).isEqualTo("true")
    }

    @Test
    fun playHistory_recordsOnlineTracksWithoutTrackEntityFk() = runTest {
        val historyDao = db.playHistoryDao()
        historyDao.recordPlaybackSession(
            trackId = "online_yt_abc123",
            timestampMs = 1_700_002_000_000L,
            durationPlayedSec = 64.0,
            completed = false,
            wasReplay = false,
        )

        val events = historyDao.getPlayHistory(10)
        assertThat(events).hasSize(1)
        assertThat(events.first().trackId).isEqualTo("online_yt_abc123")
        assertThat(events.first().durationPlayedSec).isEqualTo(64.0)
    }
}
