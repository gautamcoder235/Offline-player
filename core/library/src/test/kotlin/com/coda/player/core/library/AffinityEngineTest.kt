package com.coda.player.core.library

import com.coda.player.core.database.dao.PlayHistoryDao
import com.coda.player.core.database.entity.PlayHistoryEntity
import com.coda.player.core.model.PlayEvent
import com.coda.player.core.model.Playlist
import com.coda.player.core.model.TopTracksRange
import com.coda.player.core.model.Track
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test

class AffinityEngineTest {

    private fun track(id: String, playCount: Int = 0) = Track(
        id = id,
        filePath = "/music/$id.mp3",
        title = "Track $id",
        artist = "Artist",
        album = "Album",
        durationSec = 200.0,
        playCount = playCount,
    )

    @Test
    fun `calculateTrackStats evaluates all 4 time ranges skip penalty burnout guard and replay multiplier`() {
        val now = 1_700_000_000_000L
        val oneDay = AffinityEngine.ONE_DAY_MS

        // Hot track: 3 recent completed plays within 2 days, 1 replay
        val hotEvents = listOf(
            PlayEvent("e1", "hot", now - 1 * oneDay, 190.0, 200.0, completed = true, wasReplay = false),
            PlayEvent("e2", "hot", now - 1 * oneDay + 5000, 195.0, 200.0, completed = true, wasReplay = true),
            PlayEvent("e3", "hot", now - 2 * oneDay, 180.0, 200.0, completed = true, wasReplay = false),
        )

        // Burnout track: 1 qualified play + 4 rapid skips (<15s) in last 7 days
        val burnoutEvents = listOf(
            PlayEvent("b0", "burn", now - 2 * oneDay, 100.0, 200.0, completed = false, wasReplay = false),
            PlayEvent("b1", "burn", now - 1 * oneDay, 5.0, 200.0, completed = false, wasReplay = false),
            PlayEvent("b2", "burn", now - 1 * oneDay + 1000, 8.0, 200.0, completed = false, wasReplay = false),
            PlayEvent("b3", "burn", now - 1 * oneDay + 2000, 10.0, 200.0, completed = false, wasReplay = false),
            PlayEvent("b4", "burn", now - 1 * oneDay + 3000, 12.0, 200.0, completed = false, wasReplay = false),
        )

        // Old classic: played 100 days ago (outside 7d and 30d, inside 180d and all-time)
        val oldEvents = listOf(
            PlayEvent("o1", "old", now - 100 * oneDay, 200.0, 200.0, completed = true, wasReplay = false),
            PlayEvent("o2", "old", now - 101 * oneDay, 200.0, 200.0, completed = true, wasReplay = false),
        )

        val hotStats = AffinityEngine.calculateTrackStats(
            track = track("hot"),
            events = hotEvents,
            isLiked = true,
            playlistCount = 2,
            nowMs = now,
        )
        assertThat(hotStats.isTrending).isTrue()
        assertThat(hotStats.isOnRepeat).isTrue()
        assertThat(hotStats.replayCount).isEqualTo(1)
        assertThat(hotStats.scoreTrending).isGreaterThan(0.0)
        assertThat(hotStats.scoreShortTerm).isGreaterThan(0.0)
        assertThat(hotStats.scoreMediumTerm).isGreaterThan(0.0)
        assertThat(hotStats.scoreAllTime).isGreaterThan(0.0)

        val burnoutStats = AffinityEngine.calculateTrackStats(
            track = track("burn"),
            events = burnoutEvents,
            isLiked = false,
            playlistCount = 0,
            nowMs = now,
        )
        assertThat(burnoutStats.skipCount).isEqualTo(4)
        assertThat(burnoutStats.isTrending).isFalse()
        assertThat(burnoutStats.scoreTrending).isEqualTo(0.0)

        val oldStats = AffinityEngine.calculateTrackStats(
            track = track("old"),
            events = oldEvents,
            isLiked = true,
            playlistCount = 1,
            nowMs = now,
        )
        assertThat(oldStats.scoreTrending).isEqualTo(0.0)
        assertThat(oldStats.scoreShortTerm).isEqualTo(0.0)
        assertThat(oldStats.scoreMediumTerm).isGreaterThan(0.0)
        assertThat(oldStats.scoreAllTime).isGreaterThan(0.0)

        // Verify rankTopTracks respects each range
        val tracks = listOf(track("hot"), track("old"), track("burn"))
        val allEvents = hotEvents + burnoutEvents + oldEvents
        val playlists = listOf(Playlist("p1", "Mix", trackIds = listOf("hot", "old")))

        val trendingRank = AffinityEngine.rankTopTracks(tracks, allEvents, setOf("hot"), playlists, TopTracksRange.TRENDING, nowMs = now)
        assertThat(trendingRank.first().id).isEqualTo("hot")
        assertThat(trendingRank.first().stats!!.scoreTrending).isGreaterThan(0.0)
        assertThat(trendingRank.first { it.id == "burn" }.stats!!.scoreTrending).isEqualTo(0.0)
        assertThat(trendingRank.first { it.id == "old" }.stats!!.scoreTrending).isEqualTo(0.0)

        val shortRank = AffinityEngine.rankTopTracks(tracks, allEvents, setOf("hot", "old"), playlists, TopTracksRange.SHORT_TERM, nowMs = now)
        assertThat(shortRank.first().id).isEqualTo("hot")
        assertThat(shortRank.first { it.id == "old" }.stats!!.scoreShortTerm).isEqualTo(0.0)

        val mediumRank = AffinityEngine.rankTopTracks(tracks, allEvents, setOf("hot", "old"), playlists, TopTracksRange.MEDIUM_TERM, nowMs = now)
        assertThat(mediumRank.map { it.id }).containsExactly("hot", "old", "burn").inOrder()

        val allTimeRank = AffinityEngine.rankTopTracks(tracks, allEvents, setOf("hot", "old"), playlists, TopTracksRange.ALL_TIME, nowMs = now)
        assertThat(allTimeRank.first().id).isEqualTo("hot")
    }

    @Test
    fun `pruneEvents caps stored events at MAX_STORED_EVENTS keeping newest`() {
        val events = (1..5050).map { i ->
            PlayEvent("e$i", "t1", i.toLong() * 1000L, 60.0, 200.0, completed = false, wasReplay = false)
        }
        val pruned = AffinityEngine.pruneEvents(events)
        assertThat(pruned).hasSize(AffinityEngine.MAX_STORED_EVENTS)
        assertThat(pruned.first().id).isEqualTo("e51")
        assertThat(pruned.last().id).isEqualTo("e5050")
    }

    @Test
    fun `recordPlaybackSession enforces 2s dwell and detects 15min replay`() = runTest {
        val dao = mockk<PlayHistoryDao>(relaxed = true)
        val now = 1_700_000_000_000L
        coEvery { dao.getPlayHistory(limit = 50) } returns listOf(
            PlayHistoryEntity(
                id = "t1_${now - 60_000L}",
                trackId = "t1",
                timestampMs = now - 60_000L,
                durationPlayedSec = 180.0,
                completed = true,
                wasReplay = false,
            ),
        )

        val engine = AffinityEngine(dao)

        // Dwell < 2s should be ignored
        val skipped = engine.recordPlaybackSession("t1", durationPlayedSec = 1.5, trackDurationSec = 200.0, timestampMs = now)
        assertThat(skipped).isFalse()
        coVerify(exactly = 0) { dao.recordPlaybackSession(any(), any(), any(), any(), any()) }

        // >= 80% duration -> completed=true, within 15min -> wasReplay=true
        val recorded = engine.recordPlaybackSession("t1", durationPlayedSec = 165.0, trackDurationSec = 200.0, timestampMs = now)
        assertThat(recorded).isTrue()
        coVerify(exactly = 1) {
            dao.recordPlaybackSession(
                trackId = "t1",
                timestampMs = now,
                durationPlayedSec = 165.0,
                completed = true,
                wasReplay = true,
            )
        }
    }
}
