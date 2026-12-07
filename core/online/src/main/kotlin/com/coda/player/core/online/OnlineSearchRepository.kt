package com.coda.player.core.online

import com.coda.player.core.model.OnlineTrackResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Resolved audio stream descriptor from YouTube/NewPipeExtractor.
 */
data class ResolvedAudioStream(
    val url: String,
    val formatSuffix: String,
    val mimeType: String,
    val bitrateKbps: Int,
)

/**
 * Related track suggestion returned by YouTube Up-Next / Radio extraction.
 */
data class RelatedYouTubeTrack(
    val title: String,
    val uploaderName: String,
    val url: String,
    val durationSec: Long,
    val thumbnailUrl: String?,
)

/**
 * Abstraction over YouTube stream search & extraction so unit tests can substitute
 * deterministic fakes while production uses NewPipeExtractor.
 */
interface YouTubeStreamSource {
    suspend fun resolveBestAudioStream(
        query: String,
        preferM4a: Boolean = false,
    ): ResolvedAudioStream

    suspend fun fetchRelatedTracks(
        seedQuery: String,
        limit: Int = 12,
    ): List<RelatedYouTubeTrack> = emptyList()
}

/**
 * Pure-JVM NewPipeExtractor implementation querying YouTube for `"{query}"`.
 */
@Singleton
class NewPipeYouTubeStreamSource @Inject constructor(
    private val downloader: Downloader,
) : YouTubeStreamSource {

    @Volatile
    private var initialized = false

    private fun ensureInitialized() {
        if (!initialized) {
            synchronized(this) {
                if (!initialized) {
                    if (NewPipe.getDownloader() == null) {
                        NewPipe.init(downloader)
                    }
                    initialized = true
                }
            }
        }
    }

    override suspend fun resolveBestAudioStream(
        query: String,
        preferM4a: Boolean,
    ): ResolvedAudioStream = withContext(Dispatchers.IO) {
        ensureInitialized()
        val service = ServiceList.YouTube
        val queryHandler = service.searchQHFactory.fromQuery(query)
        val searchInfo = SearchInfo.getInfo(service, queryHandler)

        resolveFromSearchItems(
            items = searchInfo.relatedItems,
            query = query,
            preferM4a = preferM4a,
            streamInfoFetcher = { url -> StreamInfo.getInfo(service, url) },
        )
    }

    override suspend fun fetchRelatedTracks(
        seedQuery: String,
        limit: Int,
    ): List<RelatedYouTubeTrack> = withContext(Dispatchers.IO) {
        val cleaned = seedQuery.trim()
        if (cleaned.isEmpty() || limit <= 0) return@withContext emptyList()
        ensureInitialized()
        val service = ServiceList.YouTube
        val queryHandler = service.searchQHFactory.fromQuery(cleaned)
        val searchInfo = SearchInfo.getInfo(service, queryHandler)
        val candidate = searchInfo.relatedItems
            .filterIsInstance<StreamInfoItem>()
            .firstOrNull { item ->
                !item.url.isNullOrBlank() &&
                    SsrfGuard.isSafeRemoteUrl(item.url) &&
                    item.streamType != StreamType.LIVE_STREAM &&
                    item.streamType != StreamType.AUDIO_LIVE_STREAM &&
                    item.duration in 60L..720L
            } ?: return@withContext emptyList()

        val streamInfo = StreamInfo.getInfo(service, candidate.url)
        mapRelatedItems(streamInfo.relatedItems, limit)
    }

    companion object {
        internal const val MAX_CANDIDATES = 5

        internal fun mapRelatedItems(
            items: List<InfoItem>,
            limit: Int = 12,
        ): List<RelatedYouTubeTrack> {
            return items
                .filterIsInstance<StreamInfoItem>()
                .filter { item ->
                    !item.url.isNullOrBlank() &&
                        SsrfGuard.isSafeRemoteUrl(item.url) &&
                        item.streamType != StreamType.LIVE_STREAM &&
                        item.streamType != StreamType.AUDIO_LIVE_STREAM &&
                        item.duration in 60L..600L &&
                        !item.name.isNullOrBlank()
                }
                .take(limit)
                .map { item ->
                    val thumb = item.thumbnails
                        .sortedByDescending { it.height }
                        .firstOrNull { !it.url.isNullOrBlank() && SsrfGuard.isSafeRemoteUrl(it.url) }
                        ?.url
                    RelatedYouTubeTrack(
                        title = item.name.orEmpty(),
                        uploaderName = item.uploaderName.orEmpty(),
                        url = item.url.orEmpty(),
                        durationSec = item.duration,
                        thumbnailUrl = thumb,
                    )
                }
        }

        internal inline fun resolveFromSearchItems(
            items: List<InfoItem>,
            query: String,
            preferM4a: Boolean,
            streamInfoFetcher: (String) -> StreamInfo,
        ): ResolvedAudioStream {
            val candidates = items
                .filterIsInstance<StreamInfoItem>()
                .filter { item ->
                    !item.url.isNullOrBlank() &&
                        SsrfGuard.isSafeRemoteUrl(item.url) &&
                        item.streamType != StreamType.LIVE_STREAM &&
                        item.streamType != StreamType.AUDIO_LIVE_STREAM &&
                        item.duration > 0L
                }
                .take(MAX_CANDIDATES)

            if (candidates.isEmpty()) {
                throw IOException("No non-live YouTube stream results found for query: $query")
            }

            var lastError: Throwable? = null
            for (candidate in candidates) {
                try {
                    val streamInfo = streamInfoFetcher(candidate.url)
                    if (
                        streamInfo.streamType == StreamType.LIVE_STREAM ||
                        streamInfo.streamType == StreamType.AUDIO_LIVE_STREAM
                    ) {
                        continue
                    }
                    val best = selectBestAudioStream(streamInfo.audioStreams, preferM4a)
                    if (best != null) {
                        return best
                    }
                    lastError = IOException("No playable audio-only stream found for: ${candidate.url}")
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    lastError = t
                }
            }

            throw IOException(
                "All ${candidates.size} YouTube candidate(s) failed for query '$query': ${lastError?.message ?: "unknown error"}",
                lastError,
            )
        }
        internal fun selectBestAudioStream(
            streams: List<AudioStream>,
            preferM4a: Boolean,
        ): ResolvedAudioStream? {
            val valid = streams.mapNotNull { stream ->
                val rawUrl = stream.content?.takeIf { it.isNotBlank() } ?: stream.url?.takeIf { it.isNotBlank() }
                if (!stream.isUrl || rawUrl.isNullOrBlank() || !SsrfGuard.isSafeRemoteUrl(rawUrl)) {
                    return@mapNotNull null
                }
                val fmt = stream.format
                val bitrate = stream.averageBitrate.takeIf { it > 0 } ?: stream.bitrate.coerceAtLeast(0)
                stream to ResolvedAudioStream(
                    url = rawUrl,
                    formatSuffix = fmt?.suffix ?: "m4a",
                    mimeType = fmt?.mimeType ?: "audio/mp4",
                    bitrateKbps = bitrate,
                )
            }
            if (valid.isEmpty()) return null

            val sorted = valid.sortedWith(
                compareByDescending<Pair<AudioStream, ResolvedAudioStream>> { (s, _) ->
                    val fmt = s.format
                    if (preferM4a) {
                        when (fmt) {
                            MediaFormat.M4A, MediaFormat.MPEG_4 -> 3
                            MediaFormat.MP3 -> 2
                            MediaFormat.WEBMA_OPUS, MediaFormat.OPUS, MediaFormat.OGG -> 1
                            else -> 0
                        }
                    } else {
                        when (fmt) {
                            MediaFormat.M4A, MediaFormat.WEBMA_OPUS, MediaFormat.OPUS -> 2
                            MediaFormat.WEBMA, MediaFormat.OGG, MediaFormat.MP3 -> 1
                            else -> 0
                        }
                    }
                }.thenByDescending { (_, resolved) -> resolved.bitrateKbps }
                    .thenByDescending { (s, _) ->
                        if (s.format == MediaFormat.M4A) 1 else 0
                    },
            )
            return sorted.first().second
        }
    }
}

/**
 * Online search & full-stream resolution repository matching MusicVault's
 * iTunes Search API + `stream_resolver.py` behavior using pure JVM OkHttp & NewPipeExtractor.
 */
@Singleton
class OnlineSearchRepository @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val streamSource: YouTubeStreamSource,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private data class CachedStreamEntry(
        val stream: ResolvedAudioStream,
        val expiresAtMs: Long,
    )

    private val streamCacheLock = Any()
    private val inFlightLock = Any()
    private val inFlightStreams = HashMap<String, CompletableDeferred<ResolvedAudioStream>>()
    private val streamCache = object : LinkedHashMap<String, CachedStreamEntry>(
        MAX_CACHE_ENTRIES + 1,
        0.75f,
        true,
    ) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedStreamEntry>?): Boolean {
            return size > MAX_CACHE_ENTRIES
        }
    }

    internal var itunesBaseUrl: String = ITUNES_SEARCH_BASE_URL
    internal var timeProviderMs: () -> Long = { System.currentTimeMillis() }

    /**
     * Queries the iTunes Search API (`media=music&entity=song`) and maps results into
     * [OnlineTrackResult] with `600x600bb` artwork URLs and Spotify search links.
     */
    suspend fun search(
        query: String,
        country: String = "US",
        limit: Int = 25,
    ): Result<List<OnlineTrackResult>> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return@withContext Result.success(emptyList())
        }

        val clampedLimit = limit.coerceIn(1, 50)
        try {
            val urlBuilder = itunesBaseUrl.toHttpUrl().newBuilder()
                .addQueryParameter("term", trimmed)
                .addQueryParameter("media", "music")
                .addQueryParameter("entity", "song")
                .addQueryParameter("limit", clampedLimit.toString())

            val cleanCountry = country.trim().uppercase()
            if (cleanCountry.isNotEmpty()) {
                urlBuilder.addQueryParameter("country", cleanCountry)
            }

            val requestUrl = urlBuilder.build().toString()
            if (!SsrfGuard.isSafeRemoteUrl(requestUrl)) {
                return@withContext Result.failure(SecurityException("Blocked unsafe search URL: $requestUrl"))
            }

            val request = Request.Builder()
                .url(requestUrl)
                .get()
                .build()

            val body = okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("iTunes search failed with HTTP ${response.code}")
                }
                response.body?.string() ?: "{}"
            }

            val parsed = json.decodeFromString<ItunesSearchResponse>(body)
            val tracks = parsed.results.mapNotNull { item ->
                val trackName = item.trackName?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val artistName = item.artistName?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val albumName = item.collectionName?.takeIf { it.isNotBlank() } ?: "Unknown Album"
                val rawArt = item.artworkUrl100 ?: item.artworkUrl60 ?: item.artworkUrl30
                val upgradedArt = rawArt?.let(::upgradeItunesArtworkUrl)?.takeIf(SsrfGuard::isSafeRemoteUrl)
                val preview = item.previewUrl?.takeIf { it.isNotBlank() && SsrfGuard.isSafeRemoteUrl(it) }
                val spotifyUrl = buildSpotifySearchUrl(trackName, artistName)
                val trackUrl = item.trackViewUrl?.takeIf { it.isNotBlank() && SsrfGuard.isSafeRemoteUrl(it) }
                    ?: spotifyUrl
                val cached = checkCachedStreamUrl(trackName, artistName)

                OnlineTrackResult(
                    id = item.trackId?.toString()
                        ?: "${artistName.lowercase()}|${trackName.lowercase()}|${albumName.lowercase()}",
                    trackName = trackName,
                    artistName = artistName,
                    albumName = albumName,
                    previewUrl = preview,
                    artworkUrl = upgradedArt,
                    durationMs = item.trackTimeMillis ?: 0L,
                    trackUrl = trackUrl,
                    cachedFullStreamUrl = cached,
                )
            }
            Result.success(tracks)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    /**
     * Checks the in-memory timed LRU cache for a previously resolved stream URL.
     */
    fun checkCachedStreamUrl(title: String, artist: String): String? {
        val key = cacheKey(title = title, artist = artist)
        val now = timeProviderMs()
        synchronized(streamCacheLock) {
            val entry = streamCache[key] ?: return null
            if (now >= entry.expiresAtMs) {
                streamCache.remove(key)
                return null
            }
            return entry.stream.url
        }
    }

    fun checkCachedStreamUrl(track: OnlineTrackResult): String? =
        checkCachedStreamUrl(title = track.trackName, artist = track.artistName)

    /**
     * Resolves a full-length audio-only stream URL for [track] via NewPipeExtractor (`YouTube`),
     * validating the upstream URL against SSRF rules and caching it in the timed LRU cache.
     */
    suspend fun resolveFullStreamUrl(track: OnlineTrackResult): Result<String> =
        resolveAudioStream(
            title = track.trackName,
            artist = track.artistName,
            preferM4a = false,
        ).map { it.url }

    /**
     * Resolves the best audio stream (including format metadata) for streaming or downloading.
     */
    suspend fun resolveAudioStream(
        title: String,
        artist: String,
        preferM4a: Boolean = false,
    ): Result<ResolvedAudioStream> = withContext(Dispatchers.IO) {
        val key = cacheKey(title = title, artist = artist)
        val now = timeProviderMs()

        synchronized(streamCacheLock) {
            val cached = streamCache[key]
            if (cached != null && now < cached.expiresAtMs) {
                if (!preferM4a || cached.stream.formatSuffix.equals("m4a", ignoreCase = true)) {
                    return@withContext Result.success(cached.stream)
                }
            } else if (cached != null) {
                streamCache.remove(key)
            }
        }

        val inFlightKey = "$key|$preferM4a"
        var isOwner = false
        val deferred = synchronized(inFlightLock) {
            val existing = inFlightStreams[inFlightKey]
            if (existing != null && !existing.isCompleted) {
                existing
            } else {
                isOwner = true
                CompletableDeferred<ResolvedAudioStream>().also {
                    inFlightStreams[inFlightKey] = it
                }
            }
        }

        if (!isOwner) {
            return@withContext try {
                Result.success(deferred.await())
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }

        try {
            val searchQuery = if (artist.isNotBlank()) {
                "${artist.trim()} - ${title.trim()} audio"
            } else {
                "${title.trim()} audio"
            }
            val resolved = streamSource.resolveBestAudioStream(searchQuery, preferM4a = preferM4a)
            if (!SsrfGuard.isSafeRemoteUrl(resolved.url)) {
                val err = SecurityException("Resolved stream URL failed SSRF guard: ${resolved.url}")
                deferred.completeExceptionally(err)
                return@withContext Result.failure(err)
            }

            val expiresAt = computeExpiryMs(resolved.url, timeProviderMs())
            synchronized(streamCacheLock) {
                streamCache[key] = CachedStreamEntry(resolved, expiresAt)
            }
            deferred.complete(resolved)
            Result.success(resolved)
        } catch (ce: CancellationException) {
            deferred.cancel(ce)
            throw ce
        } catch (t: Throwable) {
            deferred.completeExceptionally(t)
            Result.failure(t)
        } finally {
            synchronized(inFlightLock) {
                if (inFlightStreams[inFlightKey] === deferred) {
                    inFlightStreams.remove(inFlightKey)
                }
            }
        }
    }

    /**
     * Generates a randomized "For You" mix of unseen songs by combining YouTube Up-Next
     * related tracks from favorite seeds with multi-seed iTunes discovery searches.
     */
    suspend fun discoverInterestTracks(
        relatedTrackSeeds: List<String>,
        searchQueries: List<String>,
        excludedKeys: Set<String> = emptySet(),
        dislikedArtists: Set<String> = emptySet(),
        country: String = "US",
        limit: Int = 35,
        random: Random = Random.Default,
    ): Result<List<OnlineTrackResult>> = withContext(Dispatchers.IO) {
        try {
            val (relatedCandidates, itunesBatches) = coroutineScope {
                val ytDeferred = relatedTrackSeeds
                    .filter { it.isNotBlank() }
                    .take(2)
                    .map { seed ->
                        async {
                            runCatching { streamSource.fetchRelatedTracks(seed, limit = 10) }
                                .getOrDefault(emptyList())
                        }
                    }
                val itunesDeferred = searchQueries
                    .filter { it.isNotBlank() }
                    .take(3)
                    .map { q ->
                        async {
                            search(query = q, country = country, limit = 15).getOrDefault(emptyList())
                        }
                    }
                ytDeferred.awaitAll().flatten() to itunesDeferred.awaitAll().flatten()
            }

            val relatedMapped = relatedCandidates.mapNotNull { rel ->
                mapRelatedToOnlineTrack(rel)
            }

            // Filter owned tracks, disliked artists, and duplicates across YouTube Radio + iTunes
            val seen = HashSet<String>(excludedKeys)
            val relatedFiltered = ArrayList<OnlineTrackResult>()
            for (item in relatedMapped.shuffled(random)) {
                val key = trackDedupeKey(item.artistName, item.trackName)
                if (item.artistName.lowercase(Locale.ROOT) in dislikedArtists) continue
                if (seen.add(key)) {
                    relatedFiltered.add(item)
                }
            }

            val itunesFiltered = ArrayList<OnlineTrackResult>()
            for (item in itunesBatches.shuffled(random)) {
                val key = trackDedupeKey(item.artistName, item.trackName)
                if (item.artistName.lowercase(Locale.ROOT) in dislikedArtists) continue
                if (seen.add(key)) {
                    itunesFiltered.add(item)
                }
            }

            // Interleave related-artist tracks and iTunes seed matches for variety
            val combined = ArrayList<OnlineTrackResult>(limit)
            val maxPairs = maxOf(relatedFiltered.size, itunesFiltered.size)
            for (i in 0 until maxPairs) {
                if (i < relatedFiltered.size) combined.add(relatedFiltered[i])
                if (i < itunesFiltered.size) combined.add(itunesFiltered[i])
                if (combined.size >= limit) break
            }

            Result.success(combined.take(limit))
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private fun mapRelatedToOnlineTrack(rel: RelatedYouTubeTrack): OnlineTrackResult? {
        val cleanedRawTitle = rel.title
            .replace(NOISE_SUFFIX_REGEX, "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (cleanedRawTitle.isBlank()) return null

        val sepIdx = cleanedRawTitle.indexOf(" - ")
        val parsedArtist: String
        val parsedTitle: String
        if (sepIdx > 0 && sepIdx + 3 < cleanedRawTitle.length) {
            parsedArtist = cleanedRawTitle.substring(0, sepIdx).trim()
            parsedTitle = cleanedRawTitle.substring(sepIdx + 3).trim()
        } else {
            parsedArtist = rel.uploaderName
                .replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""VEVO$""", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifBlank { "Recommended" }
            parsedTitle = cleanedRawTitle
        }
        if (parsedTitle.isBlank()) return null

        val art = rel.thumbnailUrl?.takeIf(SsrfGuard::isSafeRemoteUrl)
        return OnlineTrackResult(
            id = "yt_${rel.url.hashCode()}",
            trackName = parsedTitle,
            artistName = parsedArtist,
            albumName = "Recommended Mix",
            previewUrl = null,
            artworkUrl = art,
            durationMs = rel.durationSec.coerceAtLeast(0L) * 1000L,
            trackUrl = buildSpotifySearchUrl(parsedTitle, parsedArtist),
            cachedFullStreamUrl = checkCachedStreamUrl(parsedTitle, parsedArtist),
        )
    }

    private fun trackDedupeKey(artist: String, title: String): String {
        val normArtist = artist.lowercase(Locale.ROOT).trim()
        val normTitle = title.replace(FEAT_CLEAN_REGEX, "").lowercase(Locale.ROOT).trim()
        return "$normArtist|$normTitle"
    }

    private fun computeExpiryMs(url: String, nowMs: Long): Long {
        val defaultExpiry = nowMs + DEFAULT_CACHE_TTL_MS
        val expireSec = Regex("""[?&]expire=(\d+)""").find(url)?.groupValues?.getOrNull(1)?.toLongOrNull()
        if (expireSec != null && expireSec > 0L) {
            val urlExpiryMs = expireSec * 1000L - EXPIRY_SAFETY_BUFFER_MS
            if (urlExpiryMs > nowMs) {
                return minOf(defaultExpiry, urlExpiryMs)
            }
        }
        return defaultExpiry
    }

    @Serializable
    private data class ItunesSearchResponse(
        val resultCount: Int = 0,
        val results: List<ItunesTrackItem> = emptyList(),
    )

    @Serializable
    private data class ItunesTrackItem(
        val trackId: Long? = null,
        val trackName: String? = null,
        val artistName: String? = null,
        val collectionName: String? = null,
        val previewUrl: String? = null,
        val artworkUrl100: String? = null,
        val artworkUrl60: String? = null,
        val artworkUrl30: String? = null,
        val trackTimeMillis: Long? = null,
        val trackViewUrl: String? = null,
    )

    companion object {
        private const val ITUNES_SEARCH_BASE_URL = "https://itunes.apple.com/search"
        private const val MAX_CACHE_ENTRIES = 200
        private val DEFAULT_CACHE_TTL_MS = TimeUnit.HOURS.toMillis(4)
        private val EXPIRY_SAFETY_BUFFER_MS = TimeUnit.MINUTES.toMillis(5)

        private val ARTWORK_SIZE_REGEX = Regex("""\b\d+x\d+(?:bb)?\b""")
        private val NOISE_SUFFIX_REGEX = Regex(
            """\s*[\(\[]\s*(?:official\s*(?:music\s*)?(?:video|audio|visualizer|lyric\s*video)|lyrics?|hd|4k|audio)\s*[\)\]]""",
            RegexOption.IGNORE_CASE,
        )
        private val FEAT_CLEAN_REGEX = Regex("""\s*[\(\[]\s*(?:feat\.?|ft\.?)[^\)\]]*[\)\]]""", RegexOption.IGNORE_CASE)

        /**
         * Upgrades iTunes artwork URLs (e.g. `100x100bb.jpg` or `100x100.jpg`) to `600x600bb`.
         */
        fun upgradeItunesArtworkUrl(url: String): String {
            return if (ARTWORK_SIZE_REGEX.containsMatchIn(url)) {
                url.replace(ARTWORK_SIZE_REGEX, "600x600bb")
            } else {
                url
            }
        }

        /**
         * Returns a lightweight thumbnail artwork URL (`200x200bb`) for list rows when using iTunes CDN.
         */
        fun listThumbnailArtworkUrl(url: String?): String? {
            if (url.isNullOrBlank()) return null
            return if (ARTWORK_SIZE_REGEX.containsMatchIn(url)) {
                url.replace(ARTWORK_SIZE_REGEX, "200x200bb")
            } else {
                url
            }
        }

        /**
         * Builds a Spotify web search URL matching `OnlineSearchView.tsx`.
         */
        fun buildSpotifySearchUrl(trackName: String, artistName: String): String {
            val encoded = URLEncoder.encode("$trackName $artistName".trim(), StandardCharsets.UTF_8.name())
                .replace("+", "%20")
            return "https://open.spotify.com/search/$encoded"
        }

        internal fun cacheKey(title: String, artist: String): String =
            "${artist.trim().lowercase()} - ${title.trim().lowercase()}"
    }
}

/**
 * Convenience Spotify search URL matching MusicVault's OnlineSearchView `Copy Spotify link`.
 */
val OnlineTrackResult.spotifySearchUrl: String
    get() = OnlineSearchRepository.buildSpotifySearchUrl(trackName, artistName)
