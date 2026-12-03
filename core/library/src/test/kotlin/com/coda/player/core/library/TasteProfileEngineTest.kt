package com.coda.player.core.library

import com.coda.player.core.model.PlayEvent
import com.coda.player.core.model.Playlist
import com.coda.player.core.model.Track
import com.coda.player.core.model.TrackListeningStats
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.random.Random

class TasteProfileEngineTest {

    @Test
    fun buildProfile_prioritizesLikedAndCompletedArtistsAndExcludesSkipped() {
        val now = 1_700_000_000_000L
        val tracks = listOf(
            Track(
                id = "t1",
                filePath = "/music/1.m4a",
                title = "Instant Crush",
                artist = "Daft Punk, Julian Casablancas",
                album = "RAM",
                genre = "Electronic",
                year = 2013,
                playCount = 10,
            ),
            Track(
                id = "t2",
                filePath = "/music/2.m4a",
                title = "Nightcall",
                artist = "Kavinsky",
                album = "OutRun",
                genre = "Synthwave",
                year = 2010,
                playCount = 5,
            ),
            Track(
                id = "t3",
                filePath = "/music/3.m4a",
                title = "Skipped Song",
                artist = "Skip Artist",
                album = "Misc",
                playCount = 0,
                stats = TrackListeningStats(trackId = "t3", skipCount = 5, completeCount = 0),
            ),
        )
        val events = listOf(
            PlayEvent("e1", "t1", now - 100_000L, 240.0, 240.0, completed = true, wasReplay = false),
            PlayEvent("e2", "t3", now - 80_000L, 4.0, 200.0, completed = false, wasReplay = false),
            PlayEvent("e3", "t3", now - 60_000L, 5.0, 200.0, completed = false, wasReplay = false),
            PlayEvent("e4", "t3", now - 40_000L, 3.0, 200.0, completed = false, wasReplay = false),
        )

        val profile = TasteProfileEngine.buildProfile(
            tracks = tracks,
            likedTrackIds = setOf("t1"),
            playlists = listOf(Playlist(id = "p1", name = "Fav", trackIds = listOf("t1", "t2"))),
            events = events,
            nowMs = now,
        )

        assertThat(profile.topArtists).containsExactly("Daft Punk", "Kavinsky").inOrder()
        assertThat(profile.topGenres).containsExactly("Electronic", "Synthwave").inOrder()
        assertThat(profile.topDecades).containsExactly(2010)
        assertThat(profile.dislikedArtists).contains("skip artist")
        assertThat(profile.topSeedTracks.first()).isEqualTo("Daft Punk - Instant Crush")

        val plan = TasteProfileEngine.buildDiscoveryQueries(profile, seedCount = 3, random = Random(42))
        assertThat(plan.relatedTrackSeeds).isNotEmpty()
        assertThat(plan.searchQueries).isNotEmpty()
        assertThat(plan.basisSummary).contains("Daft Punk")
    }

    @Test
    fun selectWeightedRandomTrack_neverRepeatsCurrentTrackWhenMoreAvailable() {
        val t1 = Track(id = "t1", filePath = "/1.mp3", title = "Fav", artist = "Daft Punk", album = "RAM", genre = "Electronic")
        val t2 = Track(id = "t2", filePath = "/2.mp3", title = "Other", artist = "Random", album = "Pop", genre = "Pop")
        val profile = UserTasteProfile(topArtists = listOf("Daft Punk"), topGenres = listOf("Electronic"))

        val picked = TasteProfileEngine.selectWeightedRandomTrack(
            tracks = listOf(t1, t2),
            profile = profile,
            currentTrackId = "t1",
            random = Random(1),
        )
        assertThat(picked?.id).isEqualTo("t2")
    }
}
