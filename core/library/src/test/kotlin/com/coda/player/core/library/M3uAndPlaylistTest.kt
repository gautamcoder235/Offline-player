package com.coda.player.core.library

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.coda.player.core.database.CodaDatabase
import com.coda.player.core.database.entity.TrackEntity
import com.coda.player.core.model.SmartPlaylistRuleType
import com.coda.player.core.model.Track
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class M3uAndPlaylistTest {

    private lateinit var context: Context
    private lateinit var db: CodaDatabase
    private lateinit var repository: PlaylistRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CodaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = PlaylistRepository(
            context = context,
            database = db,
            playlistDao = db.playlistDao(),
            likedTracksDao = db.likedTracksDao(),
            libraryDao = db.libraryDao(),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun seedTrack(
        id: String,
        title: String,
        artist: String,
        filePath: String,
        dateAddedSec: Long,
        playCount: Int,
        lastPlayedSec: Long? = null,
    ) = TrackEntity(
        id = id,
        filePath = filePath,
        title = title,
        artist = artist,
        album = "Test Album",
        durationSec = 205.0,
        durationStr = "3:25",
        sizeBytes = 1024L,
        streamUrl = filePath,
        dateAdded = dateAddedSec,
        playCount = playCount,
        lastPlayed = lastPlayedSec,
    )

    @Test
    fun `M3U8 export and import round-trip matches by path filename and artist-title`() = runTest {
        val nowSec = System.currentTimeMillis() / 1000L
        val t1 = seedTrack("t1", "Midnight", "Coldplay", "/music/coldplay/midnight.mp3", nowSec, 2, nowSec - 10)
        val t2 = seedTrack("t2", "Starlight", "Muse", "/storage/alt/starlight.flac", nowSec, 0, null)
        val t3 = seedTrack("t3", "Time", "Hans Zimmer", "/music/scores/inception_time.mp3", nowSec, 5, nowSec - 5)
        db.libraryDao().upsertTracks(listOf(t1, t2, t3))

        val created = repository.createPlaylist(
            name = "Night Drive",
            description = "Late night mix",
            trackIds = listOf("t1", "t2"),
            coverColor = "#19E6A0",
        )

        val exportFile = File(context.cacheDir, "night_drive.m3u8")
        val exportResult = repository.exportM3u(created.id, Uri.fromFile(exportFile))
        assertThat(exportResult.isSuccess).isTrue()
        assertThat(exportResult.getOrNull()).isEqualTo(2)

        val exportedText = exportFile.readText(Charsets.UTF_8)
        assertThat(exportedText).contains("#EXTM3U")
        assertThat(exportedText).contains("#PLAYLIST:Night Drive")
        assertThat(exportedText).contains("#EXTINF:205,Coldplay - Midnight")

        // Now test import with:
        // 1) exact path for t1
        // 2) moved directory but same filename for t2
        // 3) moved filename & path but matching "Artist - Title" for t3
        // 4) missing track that shouldn't crash import
        val importFile = File(context.cacheDir, "import_mix.m3u8")
        importFile.writeText(
            """
            #EXTM3U
            #PLAYLIST:Imported Mix
            #EXTINF:205,Coldplay - Midnight
            /music/coldplay/midnight.mp3
            #EXTINF:205,Muse - Starlight
            D:\OtherDrive\starlight.flac
            #EXTINF:205,Hans Zimmer - Time
            /completely/different/path/track03.mp3
            #EXTINF:120,Unknown - Nonexistent
            /missing/nope.mp3
            """.trimIndent(),
            Charsets.UTF_8,
        )

        val importResult = repository.importM3u(Uri.fromFile(importFile)).getOrThrow()
        assertThat(importResult.playlistName).isEqualTo("Imported Mix")
        assertThat(importResult.totalInFile).isEqualTo(4)
        assertThat(importResult.matchedCount).isEqualTo(3)
        assertThat(importResult.playlist).isNotNull()
        assertThat(importResult.playlist!!.trackIds).containsExactly("t1", "t2", "t3").inOrder()
    }

    @Test
    fun `custom playlist CRUD cover compression reordering and toggleLike work`() = runTest {
        val nowSec = System.currentTimeMillis() / 1000L
        db.libraryDao().upsertTracks(
            listOf(
                seedTrack("a", "Alpha", "Artist", "/m/a.mp3", nowSec, 0),
                seedTrack("b", "Beta", "Artist", "/m/b.mp3", nowSec, 0),
                seedTrack("c", "Gamma", "Artist", "/m/c.mp3", nowSec, 0),
            ),
        )

        val bmp = Bitmap.createBitmap(800, 800, Bitmap.Config.ARGB_8888)
        val rawPng = ByteArrayOutputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            bmp.recycle()
            out.toByteArray()
        }

        val pl = repository.createPlaylist(
            name = "Favorites",
            trackIds = listOf("a", "b"),
            coverColor = "#E5B869",
            coverImageBytes = rawPng,
        )
        assertThat(pl.coverArt).isNotNull()
        assertThat(File(pl.coverArt!!).exists()).isTrue()

        repository.addTracksToPlaylist(pl.id, listOf("b", "c"))
        repository.reorderTracks(pl.id, listOf("c", "a", "b"))
        val reordered = repository.getPlaylistById(pl.id)
        assertThat(reordered!!.trackIds).containsExactly("c", "a", "b").inOrder()

        repository.removeTracksFromPlaylist(pl.id, listOf("a"))
        assertThat(repository.getPlaylistById(pl.id)!!.trackIds).containsExactly("c", "b").inOrder()

        assertThat(repository.toggleLike("a")).isTrue()
        assertThat(repository.isLiked("a")).isTrue()
        assertThat(repository.likedTrackIds.first()).containsExactly("a")
        assertThat(repository.toggleLike("a")).isFalse()
        assertThat(repository.likedTrackIds.first()).isEmpty()

        repository.deletePlaylist(pl.id)
        assertThat(repository.getPlaylistById(pl.id)).isNull()
    }

    @Test
    fun `evaluateSmartPlaylist evaluates all 4 SQL rule types`() = runTest {
        val nowSec = System.currentTimeMillis() / 1000L
        db.libraryDao().upsertTracks(
            listOf(
                seedTrack("recent_unplayed", "New Unplayed", "A", "/m/1.mp3", nowSec - 100, playCount = 0, lastPlayedSec = null),
                seedTrack("old_unplayed", "Old Unplayed", "A", "/m/2.mp3", nowSec - 60 * 86_400L, playCount = 0, lastPlayedSec = null),
                seedTrack("most_played", "Hit", "A", "/m/3.mp3", nowSec - 200, playCount = 25, lastPlayedSec = nowSec - 500),
                seedTrack("recent_played", "Recent", "A", "/m/4.mp3", nowSec - 300, playCount = 3, lastPlayedSec = nowSec - 50),
            ),
        )

        val recentlyAdded = repository.evaluateSmartPlaylist(SmartPlaylistRuleType.RECENTLY_ADDED, windowDays = 30)
        assertThat(recentlyAdded.map { it.id })
            .containsExactly("recent_unplayed", "most_played", "recent_played")
            .inOrder()

        val recentlyPlayed = repository.evaluateSmartPlaylist(SmartPlaylistRuleType.RECENTLY_PLAYED)
        assertThat(recentlyPlayed.map { it.id }).containsExactly("recent_played", "most_played").inOrder()

        val neverPlayed = repository.evaluateSmartPlaylist(SmartPlaylistRuleType.NEVER_PLAYED)
        assertThat(neverPlayed.map { it.id }).containsExactly("recent_unplayed", "old_unplayed").inOrder()

        val mostPlayed = repository.evaluateSmartPlaylist(SmartPlaylistRuleType.MOST_PLAYED)
        assertThat(mostPlayed.map { it.id }).containsExactly("most_played", "recent_played").inOrder()
    }

    @Test
    fun `updatePlaylist updates metadata transactionally without emitting empty transient state`() = runTest {
        val nowSec = System.currentTimeMillis() / 1000L
        db.libraryDao().upsertTracks(
            listOf(
                seedTrack("t1", "Song 1", "Artist", "/m/1.mp3", nowSec, 0),
                seedTrack("t2", "Song 2", "Artist", "/m/2.mp3", nowSec, 0),
            ),
        )
        val created = repository.createPlaylist(name = "Original", trackIds = listOf("t1", "t2"))

        val emissions = mutableListOf<List<com.coda.player.core.model.Playlist>>()
        val job = launch {
            repository.playlists.take(2).collect { emissions.add(it) }
        }
        // Let initial emission settle
        kotlinx.coroutines.yield()

        val updated = repository.updatePlaylist(
            playlistId = created.id,
            name = "Renamed",
            description = "Updated description",
        )
        assertThat(updated).isNotNull()
        assertThat(updated!!.name).isEqualTo("Renamed")
        assertThat(updated.trackIds).containsExactly("t1", "t2").inOrder()

        job.join()
        assertThat(emissions).isNotEmpty()
        assertThat(emissions.all { list -> list.size == 1 && list.first().trackIds == listOf("t1", "t2") }).isTrue()
    }
}
