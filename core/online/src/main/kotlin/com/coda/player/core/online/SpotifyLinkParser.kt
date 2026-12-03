package com.coda.player.core.online

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

enum class SpotifyEntityType {
    TRACK,
    ALBUM,
    PLAYLIST,
    SEARCH_QUERY,
}

data class SpotifyTarget(
    val type: SpotifyEntityType,
    val id: String?,
    val canonicalUrl: String,
    val rawInput: String,
)

data class ResolvedTrackQuery(
    val title: String,
    val artist: String,
    val album: String = "",
    val coverUrl: String? = null,
    val durationMs: Long = 0L,
    val searchQuery: String = if (artist.isNotBlank()) "$artist - $title" else title,
)

data class SpotifyParseResult(
    val type: SpotifyEntityType,
    val isCollection: Boolean,
    val collectionTitle: String?,
    val coverUrl: String?,
    val tracks: List<ResolvedTrackQuery>,
)

/**
 * Parses Spotify track, album, and playlist URLs/URIs (as well as plain search queries)
 * and resolves track metadata + collection titles via Spotify's embed/oEmbed/OG metadata
 * without requiring API secrets or desktop Python.
 */
@Singleton
class SpotifyLinkParser @Inject constructor(
    private val okHttpClient: OkHttpClient,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    internal var openSpotifyBaseUrl: String = OPEN_SPOTIFY_BASE_URL

    /**
     * Synchronously parses a Spotify URL, `spotify:` URI, or plain query string.
     */
    fun parseInput(rawInput: String): SpotifyTarget {
        val cleaned = rawInput.trim().trim('"', '\'')
        if (cleaned.isEmpty()) {
            return SpotifyTarget(
                type = SpotifyEntityType.SEARCH_QUERY,
                id = null,
                canonicalUrl = "",
                rawInput = cleaned,
            )
        }

        // Handle spotify:track:xxx / spotify:album:xxx / spotify:playlist:xxx
        SPOTIFY_URI_REGEX.matchEntire(cleaned)?.let { match ->
            val kind = match.groupValues[1].lowercase()
            val id = match.groupValues[2]
            val entityType = when (kind) {
                "track" -> SpotifyEntityType.TRACK
                "album" -> SpotifyEntityType.ALBUM
                "playlist" -> SpotifyEntityType.PLAYLIST
                else -> SpotifyEntityType.SEARCH_QUERY
            }
            val canonical = "${openSpotifyBaseUrl.trimEnd('/')}/$kind/$id"
            return SpotifyTarget(
                type = entityType,
                id = id,
                canonicalUrl = canonical,
                rawInput = cleaned,
            )
        }

        // Handle https://open.spotify.com/(intl-xx/)?(track|album|playlist)/<id>
        val parsedUrl = cleaned.toHttpUrlOrNull()
        if (parsedUrl != null && isSpotifyHost(parsedUrl.host)) {
            val segments = parsedUrl.pathSegments.filter { it.isNotBlank() }
            val entityIdx = segments.indexOfFirst {
                it.equals("track", ignoreCase = true) ||
                    it.equals("album", ignoreCase = true) ||
                    it.equals("playlist", ignoreCase = true)
            }
            if (entityIdx >= 0 && entityIdx + 1 < segments.size) {
                val kind = segments[entityIdx].lowercase()
                val id = segments[entityIdx + 1]
                val entityType = when (kind) {
                    "track" -> SpotifyEntityType.TRACK
                    "album" -> SpotifyEntityType.ALBUM
                    "playlist" -> SpotifyEntityType.PLAYLIST
                    else -> SpotifyEntityType.SEARCH_QUERY
                }
                val canonical = "${openSpotifyBaseUrl.trimEnd('/')}/$kind/$id"
                return SpotifyTarget(
                    type = entityType,
                    id = id,
                    canonicalUrl = canonical,
                    rawInput = cleaned,
                )
            }
        }

        return SpotifyTarget(
            type = SpotifyEntityType.SEARCH_QUERY,
            id = null,
            canonicalUrl = cleaned,
            rawInput = cleaned,
        )
    }

    /**
     * Returns true when [input] looks like a Spotify URL or `spotify:` URI.
     */
    fun isSpotifyInput(input: String): Boolean {
        val target = parseInput(input)
        if (target.type != SpotifyEntityType.SEARCH_QUERY) return true
        val parsed = input.trim().toHttpUrlOrNull()
        return parsed != null && isShortSpotifyHost(parsed.host)
    }

    /**
     * Resolves metadata and track queries for a Spotify link/URI or plain search string.
     */
    suspend fun resolve(rawInput: String): Result<SpotifyParseResult> = withContext(Dispatchers.IO) {
        try {
            val cleaned = rawInput.trim().trim('"', '\'')
            if (cleaned.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Empty download query or URL"))
            }

            var target = parseInput(cleaned)
            val parsedUrl = cleaned.toHttpUrlOrNull()
            if (target.type == SpotifyEntityType.SEARCH_QUERY &&
                parsedUrl != null &&
                isShortSpotifyHost(parsedUrl.host) &&
                SsrfGuard.isSafeRemoteUrl(cleaned)
            ) {
                val resolvedRedirect = resolveShortUrl(cleaned)
                if (resolvedRedirect != null) {
                    target = parseInput(resolvedRedirect)
                }
            }

            if (target.type == SpotifyEntityType.SEARCH_QUERY || target.id.isNullOrBlank()) {
                val queryTrack = parsePlainQuery(cleaned)
                return@withContext Result.success(
                    SpotifyParseResult(
                        type = SpotifyEntityType.SEARCH_QUERY,
                        isCollection = false,
                        collectionTitle = null,
                        coverUrl = null,
                        tracks = listOf(queryTrack),
                    ),
                )
            }

            val isCollection = target.type == SpotifyEntityType.ALBUM ||
                target.type == SpotifyEntityType.PLAYLIST
            val kindSegment = when (target.type) {
                SpotifyEntityType.TRACK -> "track"
                SpotifyEntityType.ALBUM -> "album"
                SpotifyEntityType.PLAYLIST -> "playlist"
                SpotifyEntityType.SEARCH_QUERY -> ""
            }

            // 1. Try Spotify Embed page (__NEXT_DATA__ JSON contains full trackList for albums/playlists!)
            val embedUrl = "${openSpotifyBaseUrl.trimEnd('/')}/embed/$kindSegment/${target.id}"
            val embedHtml = fetchHtmlSafely(embedUrl)
            val embedParsed = embedHtml?.let { parseEmbedHtml(it, target.type) }

            // 2. Fetch canonical page HTML for og:title / og:description / og:image / title
            val pageHtml = if (embedParsed == null || embedParsed.tracks.isEmpty() || embedParsed.collectionTitle.isNullOrBlank()) {
                fetchHtmlSafely(target.canonicalUrl)
            } else {
                null
            }
            val ogMeta = pageHtml?.let(::parseOpenGraphMetadata)

            // 3. Fetch oEmbed JSON as lightweight fallback
            val needOEmbed = (embedParsed?.collectionTitle.isNullOrBlank() && ogMeta?.title.isNullOrBlank()) ||
                (embedParsed?.tracks.isNullOrEmpty() && target.type == SpotifyEntityType.TRACK)
            val oEmbed = if (needOEmbed) fetchOEmbedSafely(target.canonicalUrl) else null

            val coverUrl = embedParsed?.coverUrl
                ?: ogMeta?.imageUrl?.takeIf(SsrfGuard::isSafeRemoteUrl)
                ?: oEmbed?.thumbnailUrl?.takeIf(SsrfGuard::isSafeRemoteUrl)

            val rawCollectionTitle = when {
                !isCollection -> null
                !embedParsed?.collectionTitle.isNullOrBlank() -> embedParsed?.collectionTitle
                !ogMeta?.title.isNullOrBlank() -> ogMeta?.title
                !oEmbed?.title.isNullOrBlank() -> oEmbed?.title
                target.type == SpotifyEntityType.ALBUM -> "Downloaded Album"
                else -> "Downloaded Playlist"
            }

            val resolvedTracks = when {
                embedParsed != null && embedParsed.tracks.isNotEmpty() -> {
                    val albumFallback = if (target.type == SpotifyEntityType.ALBUM) {
                        rawCollectionTitle.orEmpty()
                    } else {
                        ""
                    }
                    // Never stamp a playlist's main cover onto individual tracks; let per-track
                    // artwork enrichment fetch each song's own album cover instead.
                    val trackCoverFallback = if (target.type == SpotifyEntityType.PLAYLIST) null else coverUrl
                    embedParsed.tracks.map { t ->
                        t.copy(
                            album = t.album.ifBlank { albumFallback },
                            coverUrl = t.coverUrl ?: trackCoverFallback,
                        )
                    }
                }
                target.type == SpotifyEntityType.TRACK -> {
                    val single = extractSingleTrackFromMetadata(
                        og = ogMeta,
                        oEmbed = oEmbed,
                        coverUrl = coverUrl,
                        fallbackId = target.id,
                    )
                    listOfNotNull(single)
                }
                else -> {
                    // Collection page without embed trackList: try OG / oEmbed track list or title query
                    val trackCoverFallback = if (target.type == SpotifyEntityType.PLAYLIST) null else coverUrl
                    val fallbackTracks = ogMeta?.songTitles.orEmpty().map { song ->
                        ResolvedTrackQuery(
                            title = song,
                            artist = "",
                            album = if (target.type == SpotifyEntityType.ALBUM) rawCollectionTitle.orEmpty() else "",
                            coverUrl = trackCoverFallback,
                        )
                    }
                    if (fallbackTracks.isNotEmpty()) {
                        fallbackTracks
                    } else if (!rawCollectionTitle.isNullOrBlank()) {
                        listOf(
                            ResolvedTrackQuery(
                                title = rawCollectionTitle,
                                artist = ogMeta?.artistHint.orEmpty(),
                                album = if (target.type == SpotifyEntityType.ALBUM) rawCollectionTitle else "",
                                coverUrl = trackCoverFallback,
                            ),
                        )
                    } else {
                        emptyList()
                    }
                }
            }

            val deduplicated = deduplicateTracks(resolvedTracks)
            if (deduplicated.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException("No tracks could be resolved from Spotify link: ${target.canonicalUrl}"),
                )
            }

            Result.success(
                SpotifyParseResult(
                    type = target.type,
                    isCollection = isCollection,
                    collectionTitle = rawCollectionTitle,
                    coverUrl = coverUrl,
                    tracks = deduplicated,
                ),
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    internal fun parseEmbedHtml(html: String, type: SpotifyEntityType): SpotifyParseResult? {
        val nextDataMatch = NEXT_DATA_REGEX.find(html) ?: return null
        val jsonPayload = nextDataMatch.groupValues[1].trim()
        if (jsonPayload.isEmpty()) return null

        return runCatching {
            val root = json.parseToJsonElement(jsonPayload).jsonObject
            val entity = root["props"]?.jsonObject
                ?.get("pageProps")?.jsonObject
                ?.get("state")?.jsonObject
                ?.get("data")?.jsonObject
                ?.get("entity")?.jsonObject
                ?: return@runCatching null

            val entityTitle = entity["name"]?.jsonPrimitive?.contentOrNull
                ?: entity["title"]?.jsonPrimitive?.contentOrNull
            val subtitle = entity["subtitle"]?.jsonPrimitive?.contentOrNull
                ?: extractArtistList(entity["artists"])
            val coverUrl = extractCoverArtUrl(entity)
                ?.takeIf(SsrfGuard::isSafeRemoteUrl)

            val trackList = entity["trackList"] as? JsonArray
            val parsedTracks = if (trackList != null && trackList.isNotEmpty()) {
                trackList.mapNotNull { item ->
                    val obj = item as? JsonObject ?: return@mapNotNull null
                    val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim()
                        ?: obj["name"]?.jsonPrimitive?.contentOrNull?.trim()
                        ?: return@mapNotNull null
                    val artist = obj["subtitle"]?.jsonPrimitive?.contentOrNull?.trim()
                        ?: extractArtistList(obj["artists"])
                        ?: ""
                    val durationMs = obj["duration"]?.jsonPrimitive?.longOrNull ?: 0L
                    val itemCoverUrl = extractCoverArtUrl(obj)?.takeIf(SsrfGuard::isSafeRemoteUrl)
                        ?: if (type == SpotifyEntityType.PLAYLIST) null else coverUrl
                    ResolvedTrackQuery(
                        title = cleanTitle(title),
                        artist = cleanArtist(artist),
                        album = if (type == SpotifyEntityType.ALBUM) entityTitle.orEmpty() else "",
                        coverUrl = itemCoverUrl,
                        durationMs = durationMs,
                    )
                }
            } else if (type == SpotifyEntityType.TRACK && !entityTitle.isNullOrBlank()) {
                val durationMs = entity["duration"]?.jsonPrimitive?.longOrNull ?: 0L
                listOf(
                    ResolvedTrackQuery(
                        title = cleanTitle(entityTitle),
                        artist = cleanArtist(subtitle.orEmpty()),
                        coverUrl = coverUrl,
                        durationMs = durationMs,
                    ),
                )
            } else {
                emptyList()
            }

            SpotifyParseResult(
                type = type,
                isCollection = type == SpotifyEntityType.ALBUM || type == SpotifyEntityType.PLAYLIST,
                collectionTitle = entityTitle?.let(::decodeHtmlEntities),
                coverUrl = coverUrl,
                tracks = parsedTracks,
            )
        }.getOrNull()
    }

    internal fun parseOpenGraphMetadata(html: String): OpenGraphMetadata {
        val ogTitle = OG_TITLE_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?.let(::decodeHtmlEntities)?.trim()
        val ogDesc = OG_DESC_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?.let(::decodeHtmlEntities)?.trim()
        val ogImage = OG_IMAGE_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?.let(::decodeHtmlEntities)?.trim()
        val htmlTitle = HTML_TITLE_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?.let(::decodeHtmlEntities)?.trim()

        // Spotify track <title> often looks like: "Blinding Lights - song and lyrics by The Weeknd | Spotify"
        var parsedTitle = ogTitle
        var parsedArtist: String? = null
        if (!htmlTitle.isNullOrBlank()) {
            val cleanedTitleTag = htmlTitle.substringBefore("| Spotify").trim()
            val songByMatch = SPOTIFY_TITLE_BY_REGEX.find(cleanedTitleTag)
            if (songByMatch != null) {
                if (parsedTitle.isNullOrBlank()) {
                    parsedTitle = songByMatch.groupValues[1].trim()
                }
                parsedArtist = songByMatch.groupValues[2].trim()
            } else if (parsedTitle.isNullOrBlank()) {
                parsedTitle = cleanedTitleTag
            }
        }

        // og:description for a track is often "Artist · Song · 2020" or "Listen to X on Spotify. Artist · Song · 2020."
        if (parsedArtist.isNullOrBlank() && !ogDesc.isNullOrBlank()) {
            val firstSegment = ogDesc.substringAfter("on Spotify.", ogDesc)
                .split("·")
                .firstOrNull()
                ?.trim()
            if (!firstSegment.isNullOrBlank() &&
                !firstSegment.equals(parsedTitle, ignoreCase = true) &&
                !firstSegment.startsWith("Listen to ", ignoreCase = true)
            ) {
                parsedArtist = firstSegment
            }
        }

        val songs = MUSIC_SONG_META_REGEX.findAll(html)
            .mapNotNull { it.groupValues.getOrNull(1)?.let(::decodeHtmlEntities)?.trim() }
            .filter { it.isNotBlank() }
            .toList()

        return OpenGraphMetadata(
            title = parsedTitle,
            artistHint = parsedArtist,
            imageUrl = ogImage,
            songTitles = songs,
        )
    }

    private fun extractSingleTrackFromMetadata(
        og: OpenGraphMetadata?,
        oEmbed: OEmbedResponse?,
        coverUrl: String?,
        fallbackId: String,
    ): ResolvedTrackQuery? {
        val rawTitle = og?.title?.takeIf { it.isNotBlank() }
            ?: oEmbed?.title?.takeIf { it.isNotBlank() }
            ?: return ResolvedTrackQuery(title = fallbackId, artist = "", coverUrl = coverUrl)
        val artist = og?.artistHint?.takeIf { it.isNotBlank() }.orEmpty()
        return if (artist.isNotBlank()) {
            ResolvedTrackQuery(
                title = cleanTitle(rawTitle),
                artist = cleanArtist(artist),
                coverUrl = coverUrl,
            )
        } else {
            parsePlainQuery(rawTitle).copy(coverUrl = coverUrl)
        }
    }

    private fun extractArtistList(element: kotlinx.serialization.json.JsonElement?): String? {
        val array = element as? JsonArray ?: return null
        val names = array.mapNotNull { item ->
            (item as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?.trim()
                ?: item.jsonPrimitive.contentOrNull?.trim()
        }.filter { it.isNotBlank() }
        return if (names.isNotEmpty()) names.joinToString(", ") else null
    }

    private fun extractCoverArtUrl(entity: JsonObject): String? {
        val sources = entity["coverArt"]?.jsonObject?.get("sources") as? JsonArray
        if (sources != null && sources.isNotEmpty()) {
            val firstUrl = (sources.firstOrNull() as? JsonObject)?.get("url")?.jsonPrimitive?.contentOrNull
            if (!firstUrl.isNullOrBlank()) return firstUrl
        }
        val visualImages = entity["visualIdentity"]?.jsonObject?.get("image") as? JsonArray
        if (visualImages != null && visualImages.isNotEmpty()) {
            val url = (visualImages.firstOrNull() as? JsonObject)?.get("url")?.jsonPrimitive?.contentOrNull
            if (!url.isNullOrBlank()) return url
        }
        return null
    }

    private fun fetchHtmlSafely(url: String): String? {
        if (!SsrfGuard.isSafeRemoteUrl(url)) return null
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", OkHttpNewPipeDownloader.DEFAULT_USER_AGENT)
            .header("Accept-Language", "en-US,en;q=0.9")
            .get()
            .build()
        return runCatching {
            okHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull()
    }

    private fun fetchOEmbedSafely(canonicalUrl: String): OEmbedResponse? {
        val oembedUrl = openSpotifyBaseUrl.toHttpUrl().newBuilder()
            .addPathSegment("oembed")
            .addQueryParameter("url", canonicalUrl)
            .build()
            .toString()
        if (!SsrfGuard.isSafeRemoteUrl(oembedUrl)) return null
        val request = Request.Builder()
            .url(oembedUrl)
            .header("User-Agent", OkHttpNewPipeDownloader.DEFAULT_USER_AGENT)
            .get()
            .build()
        return runCatching {
            okHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string() ?: return@use null
                json.decodeFromString<OEmbedResponse>(body)
            }
        }.getOrNull()
    }

    private fun resolveShortUrl(shortUrl: String): String? {
        val request = Request.Builder()
            .url(shortUrl)
            .header("User-Agent", OkHttpNewPipeDownloader.DEFAULT_USER_AGENT)
            .get()
            .build()
        return runCatching {
            okHttpClient.newCall(request).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                finalUrl.takeIf { SsrfGuard.isSafeRemoteUrl(it) }
            }
        }.getOrNull()
    }

    @Serializable
    internal data class OEmbedResponse(
        val title: String? = null,
        @kotlinx.serialization.SerialName("thumbnail_url")
        val thumbnailUrl: String? = null,
    )

    internal data class OpenGraphMetadata(
        val title: String?,
        val artistHint: String?,
        val imageUrl: String?,
        val songTitles: List<String>,
    )

    companion object {
        private const val OPEN_SPOTIFY_BASE_URL = "https://open.spotify.com"

        private val SPOTIFY_URI_REGEX =
            Regex("""^spotify:(track|album|playlist):([A-Za-z0-9]+)$""", RegexOption.IGNORE_CASE)
        private val NEXT_DATA_REGEX =
            Regex("""<script\s+id="__NEXT_DATA__"[^>]*>(.*?)</script>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        private val OG_TITLE_REGEX =
            Regex("""<meta\s+[^>]*property=["']og:title["'][^>]*content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        private val OG_DESC_REGEX =
            Regex("""<meta\s+[^>]*property=["']og:description["'][^>]*content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        private val OG_IMAGE_REGEX =
            Regex("""<meta\s+[^>]*property=["']og:image["'][^>]*content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        private val HTML_TITLE_REGEX =
            Regex("""<title[^>]*>([^<]+)</title>""", RegexOption.IGNORE_CASE)
        private val MUSIC_SONG_META_REGEX =
            Regex("""<meta\s+[^>]*name=["']music:song["'][^>]*content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        private val SPOTIFY_TITLE_BY_REGEX =
            Regex("""^(.+?)\s*-\s*(?:song(?:\s+and\s+lyrics)?|album|playlist)\s+by\s+(.+)$""", RegexOption.IGNORE_CASE)

        internal fun isSpotifyHost(host: String): Boolean {
            val h = host.lowercase()
            return h == "open.spotify.com" || h == "play.spotify.com" || h == "spotify.com"
        }

        internal fun isShortSpotifyHost(host: String): Boolean {
            val h = host.lowercase()
            return h == "spotify.link" || h == "spoti.fi"
        }

        internal fun parsePlainQuery(query: String): ResolvedTrackQuery {
            val trimmed = query.trim()
            val sepIdx = trimmed.indexOf(" - ")
            return if (sepIdx > 0 && sepIdx + 3 < trimmed.length) {
                val artist = trimmed.substring(0, sepIdx).trim()
                val title = trimmed.substring(sepIdx + 3).trim()
                ResolvedTrackQuery(
                    title = title,
                    artist = artist,
                    searchQuery = trimmed,
                )
            } else {
                ResolvedTrackQuery(
                    title = trimmed,
                    artist = "",
                    searchQuery = trimmed,
                )
            }
        }

        internal fun deduplicateTracks(tracks: List<ResolvedTrackQuery>): List<ResolvedTrackQuery> {
            val seen = HashSet<Pair<String, String>>()
            val out = ArrayList<ResolvedTrackQuery>(tracks.size)
            for (track in tracks) {
                val primaryArtist = track.artist.split(',', '&').firstOrNull()?.trim()?.lowercase().orEmpty()
                val key = primaryArtist to track.title.trim().lowercase()
                if (seen.add(key)) {
                    out.add(track)
                }
            }
            return out
        }

        private fun cleanTitle(raw: String): String = decodeHtmlEntities(raw).trim()

        private fun cleanArtist(raw: String): String =
            decodeHtmlEntities(raw).replace('\u00A0', ' ').trim()

        internal fun decodeHtmlEntities(input: String): String {
            return input
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&#x27;", "'")
                .replace("&apos;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
        }
    }
}
