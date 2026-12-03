package com.coda.player.core.library

import com.coda.player.core.database.dao.PlayHistoryDao
import com.coda.player.core.model.PlayEvent
import com.coda.player.core.model.Playlist
import com.coda.player.core.model.TopTracksRange
import com.coda.player.core.model.Track
import com.coda.player.core.model.TrackListeningStats
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * Time-decayed listening affinity engine and playback session recorder
 * matching MusicVault's `affinityEngine.ts` and `db.rs` play-count rules.
 */
@Singleton
class AffinityEngine @Inject constructor(
    private val playHistoryDao: PlayHistoryDao,
) {

    /**
     * Records a playback session when dwell time is at least 2 seconds,
     * incrementing `tracks.play_count` when `durationPlayedSec >= 30.0 || completed` (>= 80%).
     */
    suspend fun recordPlaybackSession(
        trackId: String,
        durationPlayedSec: Double,
        trackDurationSec: Double,
        completed: Boolean = false,
        timestampMs: Long = System.currentTimeMillis(),
    ): Boolean {
        if (durationPlayedSec < MIN_DWELL_SEC) {
            return false
        }

        val isCompleted = completed || (trackDurationSec > 0.0 && (durationPlayedSec / trackDurationSec) >= 0.8)
        val recentHistory = playHistoryDao.getPlayHistory(limit = 50)
        val wasReplay = recentHistory.any { event ->
            event.trackId == trackId &&
                (timestampMs - event.timestampMs) in 1L..REPLAY_WINDOW_MS
        }

        playHistoryDao.recordPlaybackSession(
            trackId = trackId,
            timestampMs = timestampMs,
            durationPlayedSec = durationPlayedSec,
            completed = isCompleted,
            wasReplay = wasReplay,
        )
        return true
    }

    companion object {
        const val MAX_STORED_EVENTS: Int = 5000
        const val ONE_HOUR_MS: Long = 3600L * 1000L
        const val ONE_DAY_MS: Long = 24L * ONE_HOUR_MS
        const val MIN_DWELL_SEC: Double = 2.0
        const val REPLAY_WINDOW_MS: Long = 15L * 60L * 1000L

        fun calculateRecencyWeight(
            eventTimeMs: Long,
            nowMs: Long,
            halfLifeDays: Double,
        ): Double {
            val dtDays = max(0.0, (nowMs - eventTimeMs).toDouble() / ONE_DAY_MS)
            val lambda = ln(2.0) / halfLifeDays
            return exp(-lambda * dtDays)
        }

        fun scoreSingleEvent(event: PlayEvent): Double {
            if (event.durationPlayedSec < 15.0) {
                return -0.35
            }

            var base = 0.5
            if (event.completed) {
                base = 1.0
            } else if (event.trackDurationSec > 0.0) {
                val ratio = event.durationPlayedSec / event.trackDurationSec
                base = when {
                    ratio >= 0.8 -> 1.0
                    ratio >= 0.5 -> 0.8
                    event.durationPlayedSec >= 30.0 -> 0.6
                    else -> 0.25
                }
            } else if (event.durationPlayedSec >= 30.0) {
                base = 0.6
            }

            if (event.wasReplay) {
                base *= 1.75
            }

            return base
        }

        fun calculateTrackStats(
            track: Track,
            events: List<PlayEvent>,
            isLiked: Boolean,
            playlistCount: Int,
            nowMs: Long = System.currentTimeMillis(),
        ): TrackListeningStats {
            var playCount = 0
            var completeCount = 0
            var skipCount = 0
            var partialCount = 0
            var totalListenDuration = 0.0
            var firstPlayedAt = 0L
            var lastPlayedAt = 0L
            var replayCount = 0

            var rawTrendingScore = 0.0
            var rawShortScore = 0.0
            var rawMediumScore = 0.0
            var rawAllTimeScore = 0.0

            var recent7DaysQualified = 0
            var recent7DaysSkips = 0
            var recent14DaysCompletions = 0
            var recent14DaysPlays = 0

            for (ev in events) {
                val ageMs = nowMs - ev.timestampMs
                val isCompleted = ev.completed ||
                    (ev.trackDurationSec > 0.0 && (ev.durationPlayedSec / ev.trackDurationSec) >= 0.8)

                if (ev.durationPlayedSec < 15.0 && !isCompleted) {
                    skipCount++
                    if (ageMs <= 7L * ONE_DAY_MS) {
                        recent7DaysSkips++
                    }
                    val skipPenalty = scoreSingleEvent(ev) // -0.35
                    if (ageMs <= 7L * ONE_DAY_MS) {
                        rawTrendingScore += skipPenalty * calculateRecencyWeight(ev.timestampMs, nowMs, 3.0)
                    }
                    if (ageMs <= 30L * ONE_DAY_MS) {
                        rawShortScore += skipPenalty * calculateRecencyWeight(ev.timestampMs, nowMs, 10.0)
                    }
                    continue
                }

                if (ev.durationPlayedSec >= 30.0 || isCompleted) {
                    playCount++
                } else {
                    partialCount++
                }

                if (isCompleted) {
                    completeCount++
                }

                if (ev.wasReplay) {
                    replayCount++
                }

                totalListenDuration += ev.durationPlayedSec

                if (firstPlayedAt == 0L || ev.timestampMs < firstPlayedAt) {
                    firstPlayedAt = ev.timestampMs
                }
                if (lastPlayedAt == 0L || ev.timestampMs > lastPlayedAt) {
                    lastPlayedAt = ev.timestampMs
                }

                val eventScore = scoreSingleEvent(ev)

                // Trending: 7-day window, 3-day half-life
                if (ageMs <= 7L * ONE_DAY_MS) {
                    val recency = calculateRecencyWeight(ev.timestampMs, nowMs, 3.0)
                    rawTrendingScore += eventScore * recency
                    if (ev.durationPlayedSec >= 30.0 || isCompleted) {
                        recent7DaysQualified++
                    }
                }

                // Short term: 30-day window, 10-day half-life
                if (ageMs <= 30L * ONE_DAY_MS) {
                    val recency = calculateRecencyWeight(ev.timestampMs, nowMs, 10.0)
                    rawShortScore += eventScore * recency

                    if (ageMs <= 14L * ONE_DAY_MS) {
                        recent14DaysPlays++
                        if (isCompleted) {
                            recent14DaysCompletions++
                        }
                    }
                }

                // Medium term: 180-day window, 45-day half-life
                if (ageMs <= 180L * ONE_DAY_MS) {
                    val recency = calculateRecencyWeight(ev.timestampMs, nowMs, 45.0)
                    rawMediumScore += eventScore * recency
                }

                // All time: cumulative with 180-day half-life
                val allTimeRecency = calculateRecencyWeight(ev.timestampMs, nowMs, 180.0)
                rawAllTimeScore += eventScore * allTimeRecency
            }

            val dwellBonus = min(5.0, (totalListenDuration / 3600.0) * 1.5)

            val totalAttempts = playCount + partialCount + skipCount
            val completionRatio = if (totalAttempts > 0) completeCount.toDouble() / totalAttempts else 0.0
            val completionRate = if (totalAttempts > 0) (completionRatio * 100.0).roundToInt() else 0
            val loyaltyBonus = when {
                totalAttempts == 0 -> 0.0
                completionRatio >= 0.8 -> 2.0
                completionRatio >= 0.5 -> 1.0
                else -> -1.0
            }

            val burnoutPenalty = if (recent7DaysSkips >= 3 && recent7DaysSkips > recent7DaysQualified) 4.0 else 0.0
            val explicitBonus = (if (isLiked) 3.5 else 0.0) + min(4.8, playlistCount * 1.2)

            val scoreTrending = if (rawTrendingScore > 0.0) {
                max(
                    0.0,
                    rawTrendingScore * 5.0 +
                        (if (recent7DaysQualified >= 2) 2.5 else 0.0) +
                        (if (isLiked) 1.0 else 0.0) -
                        burnoutPenalty,
                )
            } else {
                0.0
            }

            val scoreShortTerm = if (rawShortScore > 0.0) {
                max(
                    0.0,
                    rawShortScore * 4.0 +
                        (if (isLiked) 1.5 else 0.0) +
                        (if (recent14DaysPlays >= 3) 3.0 else 0.0) +
                        loyaltyBonus * 0.5 -
                        burnoutPenalty,
                )
            } else {
                0.0
            }

            val scoreMediumTerm = if (rawMediumScore > 0.0) {
                max(0.0, rawMediumScore * 2.5 + explicitBonus * 0.8 + dwellBonus + loyaltyBonus * 0.5)
            } else {
                0.0
            }

            val legacyPlays = track.playCount
            val scoreAllTime = if (rawAllTimeScore > 0.0 || legacyPlays > 0) {
                max(
                    if (legacyPlays > 0) 0.5 else 0.0,
                    rawAllTimeScore * 2.0 + legacyPlays * 0.8 + explicitBonus + dwellBonus + loyaltyBonus,
                )
            } else {
                0.0
            }

            val isOnRepeat = recent14DaysPlays >= 3 && recent14DaysCompletions >= 2
            val isTrending = recent7DaysQualified >= 2 && burnoutPenalty == 0.0

            return TrackListeningStats(
                trackId = track.id,
                playCount = playCount,
                completeCount = completeCount,
                skipCount = skipCount,
                partialCount = partialCount,
                totalListenDurationSec = totalListenDuration,
                lastPlayedAt = lastPlayedAt,
                firstPlayedAt = firstPlayedAt,
                replayCount = replayCount,
                completionRate = completionRate,
                scoreTrending = round(scoreTrending * 10.0) / 10.0,
                scoreShortTerm = round(scoreShortTerm * 10.0) / 10.0,
                scoreMediumTerm = round(scoreMediumTerm * 10.0) / 10.0,
                scoreAllTime = round(scoreAllTime * 10.0) / 10.0,
                isOnRepeat = isOnRepeat,
                isTrending = isTrending,
            )
        }

        fun rankTopTracks(
            tracks: List<Track>,
            events: List<PlayEvent>,
            likedTrackIds: Set<String>,
            playlists: List<Playlist>,
            timeRange: TopTracksRange = TopTracksRange.ALL_TIME,
            legacyPlayCounts: Map<String, Int> = emptyMap(),
            nowMs: Long = System.currentTimeMillis(),
        ): List<Track> {
            val eventsByTrack = events.groupBy { it.trackId }
            val playlistCounts = HashMap<String, Int>()
            for (pl in playlists) {
                for (tid in pl.trackIds) {
                    playlistCounts[tid] = (playlistCounts[tid] ?: 0) + 1
                }
            }

            val ranked = mutableListOf<Track>()
            for (track in tracks) {
                val trackEvents = eventsByTrack[track.id].orEmpty()
                val isLiked = track.id in likedTrackIds
                val plCount = playlistCounts[track.id] ?: 0
                val legacyCount = legacyPlayCounts[track.id]
                    ?: legacyPlayCounts["${track.artist} - ${track.title}"]
                    ?: track.playCount

                val trackWithLegacy = track.copy(playCount = maxOf(track.playCount, legacyCount))
                val stats = calculateTrackStats(
                    track = trackWithLegacy,
                    events = trackEvents,
                    isLiked = isLiked,
                    playlistCount = plCount,
                    nowMs = nowMs,
                )

                val activeScore = scoreForRange(stats, timeRange)
                if (activeScore > 0.0 || stats.playCount > 0 || (timeRange == TopTracksRange.ALL_TIME && legacyCount > 0)) {
                    ranked.add(trackWithLegacy.copy(stats = stats))
                }
            }

            return ranked.sortedWith(
                Comparator { a, b ->
                    val statsA = a.stats!!
                    val statsB = b.stats!!
                    val scoreA = scoreForRange(statsA, timeRange)
                    val scoreB = scoreForRange(statsB, timeRange)
                    val scoreCmp = scoreB.compareTo(scoreA)
                    if (scoreCmp != 0) return@Comparator scoreCmp
                    val compCmp = statsB.completeCount.compareTo(statsA.completeCount)
                    if (compCmp != 0) return@Comparator compCmp
                    statsB.totalListenDurationSec.compareTo(statsA.totalListenDurationSec)
                },
            )
        }

        private fun scoreForRange(stats: TrackListeningStats, range: TopTracksRange): Double {
            return when (range) {
                TopTracksRange.TRENDING -> stats.scoreTrending
                TopTracksRange.SHORT_TERM -> stats.scoreShortTerm
                TopTracksRange.MEDIUM_TERM -> stats.scoreMediumTerm
                TopTracksRange.ALL_TIME -> stats.scoreAllTime
            }
        }

        fun mergePlayEvents(localEvents: List<PlayEvent>, dbEvents: List<PlayEvent>): List<PlayEvent> {
            val seen = HashSet<String>()
            val merged = mutableListOf<PlayEvent>()

            for (ev in dbEvents + localEvents) {
                val dedupeKey = "${ev.trackId}_${ev.timestampMs / 2000L}"
                if (ev.id !in seen && dedupeKey !in seen) {
                    seen.add(ev.id)
                    seen.add(dedupeKey)
                    merged.add(ev)
                }
            }

            return pruneEvents(merged)
        }

        fun pruneEvents(events: List<PlayEvent>): List<PlayEvent> {
            if (events.size <= MAX_STORED_EVENTS) return events
            return events.sortedBy { it.timestampMs }.takeLast(MAX_STORED_EVENTS)
        }

        fun formatListeningTime(seconds: Double): String {
            if (!seconds.isFinite() || seconds <= 0.0) return "0 mins"
            val mins = (seconds / 60.0).toInt()
            if (mins < 60) {
                return "$mins min${if (mins == 1) "" else "s"}"
            }
            val hours = mins / 60
            val remainingMins = mins % 60
            val hrLabel = if (hours == 1) "hr" else "hrs"
            val minLabel = if (remainingMins == 1) "min" else "mins"
            return "$hours $hrLabel $remainingMins $minLabel"
        }
    }
}
