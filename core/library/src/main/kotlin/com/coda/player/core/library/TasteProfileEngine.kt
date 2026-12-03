package com.coda.player.core.library

import com.coda.player.core.model.PlayEvent
import com.coda.player.core.model.Playlist
import com.coda.player.core.model.Track
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Aggregated listening taste profile built locally from library tracks, play history,
 * likes, playlists, genres, and release decades.
 */
data class UserTasteProfile(
    val topArtists: List<String> = emptyList(),
    val topGenres: List<String> = emptyList(),
    val topDecades: List<Int> = emptyList(),
    val topSeedTracks: List<String> = emptyList(),
    val dislikedArtists: Set<String> = emptySet(),
    val artistWeights: Map<String, Double> = emptyMap(),
)

/**
 * Seed queries sampled for each "For You" online discovery refresh.
 */
data class DiscoverySeedPlan(
    val relatedTrackSeeds: List<String>,
    val searchQueries: List<String>,
    val basisSummary: String,
)

/**
 * Computes personalized taste signals and generates Spotify-style random interest
 * discovery mixes and weighted offline picks without requiring paid external APIs.
 */
object TasteProfileEngine {

    private val GENERIC_ARTISTS = setOf("unknown artist", "unknown", "various artists", "va")
    private val GENERIC_GENRES = setOf("unknown", "other", "music", "misc", "genre")
    private val ARTIST_SPLIT_REGEX = Regex("""\s*(?:,|&|/|\b(?:featuring|feat|ft)\b\.?)\s*""", RegexOption.IGNORE_CASE)

    fun buildProfile(
        tracks: List<Track>,
        likedTrackIds: Set<String> = emptySet(),
        playlists: List<Playlist> = emptyList(),
        events: List<PlayEvent> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
    ): UserTasteProfile {
        if (tracks.isEmpty()) {
            return UserTasteProfile()
        }

        val trackEvents = events.groupBy { it.trackId }
        val playlistMembership = HashMap<String, Int>()
        for (pl in playlists) {
            for (tid in pl.trackIds) {
                playlistMembership[tid] = (playlistMembership[tid] ?: 0) + 1
            }
        }

        val artistScores = LinkedHashMap<String, Double>()
        val artistDisplayNames = LinkedHashMap<String, String>()
        val artistSkips = HashMap<String, Int>()
        val artistLikesOrCompletes = HashMap<String, Int>()
        val genreScores = LinkedHashMap<String, Double>()
        val genreDisplayNames = LinkedHashMap<String, String>()
        val decadeScores = LinkedHashMap<Int, Double>()
        val trackAffinityList = ArrayList<Pair<Track, Double>>(tracks.size)

        for (track in tracks) {
            val isLiked = track.id in likedTrackIds
            val plCount = playlistMembership[track.id] ?: 0
            val evs = trackEvents[track.id].orEmpty()

            var score = 0.25
            if (isLiked) score += 3.5
            score += min(6.0, track.playCount * 0.45)
            score += min(2.0, plCount * 0.6)

            var trackSkips = track.stats?.skipCount ?: 0
            var trackCompletes = track.stats?.completeCount ?: 0
            for (ev in evs) {
                val evScore = AffinityEngine.scoreSingleEvent(ev)
                val recency = AffinityEngine.calculateRecencyWeight(ev.timestampMs, nowMs, halfLifeDays = 21.0)
                score += evScore * recency * 1.4
                if (ev.durationPlayedSec < 15.0 && !ev.completed) {
                    trackSkips++
                } else if (ev.completed || ev.durationPlayedSec >= 30.0) {
                    trackCompletes++
                }
            }
            if (track.stats != null) {
                score += track.stats!!.scoreShortTerm * 0.4
            }

            trackAffinityList.add(track to score)

            val primaryArtist = extractPrimaryArtist(track.artist)
            if (primaryArtist.isNotBlank() && primaryArtist.lowercase(Locale.ROOT) !in GENERIC_ARTISTS) {
                val key = primaryArtist.lowercase(Locale.ROOT)
                artistDisplayNames.putIfAbsent(key, primaryArtist)
                artistScores[key] = (artistScores[key] ?: 0.0) + score
                artistSkips[key] = (artistSkips[key] ?: 0) + trackSkips
                artistLikesOrCompletes[key] = (artistLikesOrCompletes[key] ?: 0) +
                    trackCompletes + (if (isLiked) 2 else 0)
            }

            val rawGenre = track.genre?.trim().orEmpty()
            if (rawGenre.isNotBlank() && rawGenre.lowercase(Locale.ROOT) !in GENERIC_GENRES) {
                val gKey = rawGenre.lowercase(Locale.ROOT)
                genreDisplayNames.putIfAbsent(gKey, rawGenre)
                genreScores[gKey] = (genreScores[gKey] ?: 0.0) + max(0.2, score)
            }

            val yr = track.year
            if (yr != null && yr in 1950..2035) {
                val decade = (yr / 10) * 10
                decadeScores[decade] = (decadeScores[decade] ?: 0.0) + max(0.2, score)
            }
        }

        val disliked = artistScores.keys.filterTo(HashSet()) { key ->
            val net = artistScores[key] ?: 0.0
            val skips = artistSkips[key] ?: 0
            val pos = artistLikesOrCompletes[key] ?: 0
            net < 0.0 || (skips >= 3 && pos == 0)
        }

        val topArtists = artistScores.entries
            .filter { it.key !in disliked && it.value > 0.0 }
            .sortedByDescending { it.value }
            .take(15)
            .mapNotNull { artistDisplayNames[it.key] }

        val topGenres = genreScores.entries
            .sortedByDescending { it.value }
            .take(8)
            .mapNotNull { genreDisplayNames[it.key] }

        val topDecades = decadeScores.entries
            .sortedByDescending { it.value }
            .take(3)
            .map { it.key }

        val topSeeds = trackAffinityList
            .filter { (t, s) ->
                val aKey = extractPrimaryArtist(t.artist).lowercase(Locale.ROOT)
                s > 0.25 && aKey.isNotBlank() && aKey !in GENERIC_ARTISTS && aKey !in disliked
            }
            .sortedByDescending { it.second }
            .distinctBy { (t, _) -> "${extractPrimaryArtist(t.artist).lowercase(Locale.ROOT)}|${t.title.lowercase(Locale.ROOT)}" }
            .take(20)
            .map { (t, _) -> "${extractPrimaryArtist(t.artist)} - ${t.title}".trim() }

        return UserTasteProfile(
            topArtists = topArtists,
            topGenres = topGenres,
            topDecades = topDecades,
            topSeedTracks = topSeeds,
            dislikedArtists = disliked,
            artistWeights = artistScores.filterKeys { it !in disliked },
        )
    }

    /**
     * Generates a fresh randomized batch of YouTube-related track seeds and iTunes search queries
     * weighted toward the user's top affinity artists, genres, and decades.
     */
    fun buildDiscoveryQueries(
        profile: UserTasteProfile,
        seedCount: Int = 3,
        random: Random = Random.Default,
    ): DiscoverySeedPlan {
        if (profile.topArtists.isEmpty() && profile.topGenres.isEmpty() && profile.topSeedTracks.isEmpty()) {
            val coldSeeds = listOf("Top Hits", "Electronic Dance", "Lo-Fi Chill", "Indie Pop", "Synthwave")
                .shuffled(random)
                .take(seedCount.coerceAtLeast(1))
            return DiscoverySeedPlan(
                relatedTrackSeeds = emptyList(),
                searchQueries = coldSeeds,
                basisSummary = "Trending & curated picks",
            )
        }

        val relatedSeeds = if (profile.topSeedTracks.isNotEmpty()) {
            profile.topSeedTracks.take(12).shuffled(random).take(2)
        } else {
            emptyList()
        }

        val candidatePool = ArrayList<String>()
        // Bias toward top 5 artists (higher chance) while rotating from top 15
        val primaryArtists = profile.topArtists.take(4).shuffled(random)
        val secondaryArtists = profile.topArtists.drop(4).shuffled(random)
        candidatePool.addAll(primaryArtists.take(2))
        candidatePool.addAll(secondaryArtists.take(1))
        candidatePool.addAll(profile.topGenres.take(4).shuffled(random).take(2))
        if (profile.topDecades.isNotEmpty()) {
            val dec = profile.topDecades.first()
            candidatePool.add("${dec}s hits")
        }

        val chosenQueries = candidatePool
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .shuffled(random)
            .take(seedCount.coerceAtLeast(1))

        val summary = when {
            profile.topArtists.isNotEmpty() && profile.topGenres.isNotEmpty() ->
                "Based on ${profile.topArtists.take(2).joinToString(" & ")} + ${profile.topGenres.first()}"
            profile.topArtists.isNotEmpty() ->
                "Based on ${profile.topArtists.take(2).joinToString(" & ")}"
            else ->
                "Based on your ${profile.topGenres.first()} taste"
        }

        return DiscoverySeedPlan(
            relatedTrackSeeds = relatedSeeds,
            searchQueries = chosenQueries,
            basisSummary = summary,
        )
    }

    /**
     * Picks an offline track weighted toward higher-affinity artists, genres, and less-skipped songs.
     */
    fun selectWeightedRandomTrack(
        tracks: List<Track>,
        profile: UserTasteProfile,
        currentTrackId: String? = null,
        random: Random = Random.Default,
    ): Track? {
        if (tracks.isEmpty()) return null
        val pool = if (tracks.size > 1 && currentTrackId != null) {
            tracks.filterNot { it.id == currentTrackId }
        } else {
            tracks
        }
        if (pool.size == 1) return pool.first()

        val topArtistSet = profile.topArtists.take(8).mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
        val topGenreSet = profile.topGenres.take(4).mapTo(HashSet()) { it.lowercase(Locale.ROOT) }

        val weights = DoubleArray(pool.size)
        var totalWeight = 0.0
        for (i in pool.indices) {
            val t = pool[i]
            val aKey = extractPrimaryArtist(t.artist).lowercase(Locale.ROOT)
            val gKey = t.genre?.trim()?.lowercase(Locale.ROOT).orEmpty()
            var w = 1.0
            if (aKey in topArtistSet) w += 2.2
            if (gKey in topGenreSet) w += 1.2
            if ((t.stats?.skipCount ?: 0) > (t.stats?.completeCount ?: 0) + 1) w *= 0.25
            if (t.playCount == 0) w += 0.6 // slight fresh-gem boost within taste
            weights[i] = w
            totalWeight += w
        }

        if (totalWeight <= 0.0) return pool.random(random)
        var target = random.nextDouble() * totalWeight
        for (i in pool.indices) {
            target -= weights[i]
            if (target <= 0.0) return pool[i]
        }
        return pool.last()
    }

    fun extractPrimaryArtist(rawArtist: String): String {
        if (rawArtist.isBlank()) return ""
        return rawArtist.split(ARTIST_SPLIT_REGEX).firstOrNull()?.trim().orEmpty()
    }
}
