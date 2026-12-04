package com.coda.player.core.library

import com.coda.player.core.model.PlayEvent
import com.coda.player.core.model.Track
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class ListeningInsightsEngineTest {

    private val zone: ZoneId = ZoneId.of("UTC")

    private fun msAt(date: LocalDate, hour: Int): Long {
        return ZonedDateTime.of(date.year, date.monthValue, date.dayOfMonth, hour, 0, 0, 0, zone)
            .toInstant()
            .toEpochMilli()
    }

    @Test
    fun compute_aggregatesTotalsStreaksTopListsGenresAndDecades() {
        val today = LocalDate.of(2026, 6, 15)
        val tracks = listOf(
            Track(
                id = "t1",
                filePath = "/music/a.mp3",
                title = "Midnight City",
                artist = "M83",
                album = "Hurry Up",
                genre = "Synthpop",
                year = 2011,
                durationSec = 240.0,
            ),
            Track(
                id = "t2",
                filePath = "/music/b.mp3",
                title = "Instant Crush",
                artist = "Daft Punk feat. Julian Casablancas",
                album = "Random Access Memories",
                genre = "Electronic",
                year = 2013,
                durationSec = 300.0,
            ),
        )
        val events = listOf(
            PlayEvent("e1", "t1", msAt(today, 20), 220.0, 240.0, completed = true, wasReplay = false),
            PlayEvent("e2", "t1", msAt(today.minusDays(1), 21), 200.0, 240.0, completed = true, wasReplay = true),
            PlayEvent("e3", "t2", msAt(today.minusDays(2), 19), 150.0, 300.0, completed = false, wasReplay = false),
        )

        val insights = ListeningInsightsEngine.compute(
            tracks = tracks,
            events = events,
            likedTrackIds = setOf("t1"),
            nowMs = msAt(today, 22),
            zoneId = zone,
        )

        assertThat(insights.hasHistory).isTrue()
        assertThat(insights.totalListeningSec).isWithin(0.01).of(570.0)
        assertThat(insights.totalPlays).isEqualTo(3)
        assertThat(insights.totalCompleted).isEqualTo(2)
        assertThat(insights.totalReplays).isEqualTo(1)
        assertThat(insights.currentStreakDays).isEqualTo(3)
        assertThat(insights.activeDaysLast30).isEqualTo(3)
        assertThat(insights.peakTimeOfDay).isEqualTo("Evening")
        assertThat(insights.topArtists.first().name).isEqualTo("M83")
        assertThat(insights.topTracks.first().track.id).isEqualTo("t1")
        assertThat(insights.topAlbums.first().name).isEqualTo("Hurry Up")
        assertThat(insights.topGenres.map { it.label }).containsExactly("Synthpop", "Electronic").inOrder()
        assertThat(insights.topDecades.single().label).isEqualTo("2010s")
        assertThat(insights.topDecades.single().sharePercent).isEqualTo(100)
    }

    @Test
    fun computeStreakDays_returnsZeroWhenNoRecentActivity() {
        val today = LocalDate.of(2026, 6, 15)
        val streak = ListeningInsightsEngine.computeStreakDays(
            activeDates = setOf(today.minusDays(3), today.minusDays(4)),
            today = today,
        )
        assertThat(streak).isEqualTo(0)
    }
}
