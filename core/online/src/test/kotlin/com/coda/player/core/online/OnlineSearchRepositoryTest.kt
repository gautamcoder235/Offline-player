package com.coda.player.core.online

import com.coda.player.core.model.OnlineTrackResult
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.io.IOException
import java.util.concurrent.TimeUnit

class OnlineSearchRepositoryTest {

    @Test
    fun search_parsesItunesJsonUpgradesArtworkTo600x600AndMapsUrls() = runTest {
        var capturedUrl = ""
        val client = fakeOkHttpClient { req ->
            capturedUrl = req.url.toString()
            textResponse(
                request = req,
                body = """
                {
                  "resultCount": 1,
                  "results": [
                    {
                      "trackId": 1440857781,
                      "trackName": "Blinding Lights",
                      "artistName": "The Weeknd",
                      "collectionName": "After Hours",
                      "previewUrl": "https://audio-ssl.itunes.apple.com/preview.m4a",
                      "artworkUrl100": "https://is1-ssl.mzstatic.com/image/thumb/Music/v4/100x100bb.jpg",
                      "trackTimeMillis": 200040,
                      "trackViewUrl": "https://music.apple.com/us/album/blinding-lights/1440857781"
                    }
                  ]
                }
                """.trimIndent(),
            )
        }
        val streamSource = mockk<YouTubeStreamSource>()
        val repo = OnlineSearchRepository(client, streamSource)

        val result = repo.search(query = "Blinding Lights", country = "in", limit = 25)
        assertThat(result.isSuccess).isTrue()

        assertThat(capturedUrl).contains("media=music")
        assertThat(capturedUrl).contains("entity=song")
        assertThat(capturedUrl).contains("country=IN")
        assertThat(capturedUrl).contains("limit=25")

        val track = result.getOrThrow().single()
        assertThat(track.id).isEqualTo("1440857781")
        assertThat(track.trackName).isEqualTo("Blinding Lights")
        assertThat(track.artistName).isEqualTo("The Weeknd")
        assertThat(track.albumName).isEqualTo("After Hours")
        assertThat(track.previewUrl).isEqualTo("https://audio-ssl.itunes.apple.com/preview.m4a")
        assertThat(track.artworkUrl)
            .isEqualTo("https://is1-ssl.mzstatic.com/image/thumb/Music/v4/600x600bb.jpg")
        assertThat(track.durationMs).isEqualTo(200040L)
        assertThat(track.trackUrl)
            .isEqualTo("https://music.apple.com/us/album/blinding-lights/1440857781")
        assertThat(track.spotifySearchUrl)
            .isEqualTo("https://open.spotify.com/search/Blinding%20Lights%20The%20Weeknd")
    }

    @Test
    fun resolveFullStreamUrl_usesCacheUntilExpiredAndBlocksSsrfUrls() = runTest {
        var nowMs = 1_000_000L
        val streamSource = mockk<YouTubeStreamSource>()
        coEvery {
            streamSource.resolveBestAudioStream("The Weeknd - Blinding Lights audio", false)
        } returns ResolvedAudioStream(
            url = "https://rr1---sn.googlevideo.com/videoplayback?id=1",
            formatSuffix = "m4a",
            mimeType = "audio/mp4",
            bitrateKbps = 128,
        )

        val repo = OnlineSearchRepository(fakeOkHttpClient { error("unused") }, streamSource).apply {
            timeProviderMs = { nowMs }
        }
        val track = OnlineTrackResult(
            id = "1",
            trackName = "Blinding Lights",
            artistName = "The Weeknd",
            albumName = "After Hours",
        )

        assertThat(repo.checkCachedStreamUrl(track)).isNull()
        val first = repo.resolveFullStreamUrl(track).getOrThrow()
        assertThat(first).isEqualTo("https://rr1---sn.googlevideo.com/videoplayback?id=1")
        assertThat(repo.checkCachedStreamUrl(track)).isEqualTo(first)

        // Second call within TTL hits cache
        val second = repo.resolveFullStreamUrl(track).getOrThrow()
        assertThat(second).isEqualTo(first)
        coVerify(exactly = 1) {
            streamSource.resolveBestAudioStream("The Weeknd - Blinding Lights audio", false)
        }

        // Advance past 4h TTL -> expires cache and re-resolves
        nowMs += TimeUnit.HOURS.toMillis(5)
        assertThat(repo.checkCachedStreamUrl(track)).isNull()
        repo.resolveFullStreamUrl(track)
        coVerify(exactly = 2) {
            streamSource.resolveBestAudioStream("The Weeknd - Blinding Lights audio", false)
        }
    }

    @Test
    fun resolveFullStreamUrl_rejectsPrivateSsrfStreamUrl() = runTest {
        val streamSource = mockk<YouTubeStreamSource>()
        coEvery { streamSource.resolveBestAudioStream(any(), any()) } returns ResolvedAudioStream(
            url = "http://169.254.169.254/latest/meta-data/",
            formatSuffix = "m4a",
            mimeType = "audio/mp4",
            bitrateKbps = 128,
        )
        val repo = OnlineSearchRepository(fakeOkHttpClient { error("unused") }, streamSource)
        val track = OnlineTrackResult(id = "2", trackName = "Test", artistName = "Artist", albumName = "Alb")

        val result = repo.resolveFullStreamUrl(track)
        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()).isInstanceOf(SecurityException::class.java)
    }

    @Test
    fun selectBestAudioStream_picksHighestBitrateAndRespectsPreferM4a() {
        val unsafeStream = mockk<AudioStream> {
            every { isUrl } returns true
            every { content } returns "http://127.0.0.1/local.m4a"
            every { url } returns "http://127.0.0.1/local.m4a"
            every { format } returns MediaFormat.M4A
            every { averageBitrate } returns 320
            every { bitrate } returns 320
        }
        val m4aStream = mockk<AudioStream> {
            every { isUrl } returns true
            every { content } returns "https://cdn.example.com/audio.m4a"
            every { url } returns "https://cdn.example.com/audio.m4a"
            every { format } returns MediaFormat.M4A
            every { averageBitrate } returns 128
            every { bitrate } returns 128
        }
        val opusStream = mockk<AudioStream> {
            every { isUrl } returns true
            every { content } returns "https://cdn.example.com/audio.opus"
            every { url } returns "https://cdn.example.com/audio.opus"
            every { format } returns MediaFormat.WEBMA_OPUS
            every { averageBitrate } returns 160
            every { bitrate } returns 160
        }

        val bestForStreaming = NewPipeYouTubeStreamSource.selectBestAudioStream(
            listOf(unsafeStream, m4aStream, opusStream),
            preferM4a = false,
        )
        assertThat(bestForStreaming?.url).isEqualTo("https://cdn.example.com/audio.opus")
        assertThat(bestForStreaming?.bitrateKbps).isEqualTo(160)

        val bestForDownload = NewPipeYouTubeStreamSource.selectBestAudioStream(
            listOf(unsafeStream, m4aStream, opusStream),
            preferM4a = true,
        )
        assertThat(bestForDownload?.url).isEqualTo("https://cdn.example.com/audio.m4a")
        assertThat(bestForDownload?.formatSuffix).isEqualTo("m4a")
    }

    @Test
    fun resolveFromSearchItems_filtersLiveStreamsAndFallsBackAcrossTopCandidates() {
        val liveItem = mockk<StreamInfoItem> {
            every { url } returns "https://www.youtube.com/watch?v=live1"
            every { streamType } returns StreamType.LIVE_STREAM
            every { duration } returns 0L
        }
        val zeroDurationItem = mockk<StreamInfoItem> {
            every { url } returns "https://www.youtube.com/watch?v=zero1"
            every { streamType } returns StreamType.VIDEO_STREAM
            every { duration } returns -1L
        }
        val failingCandidate = mockk<StreamInfoItem> {
            every { url } returns "https://www.youtube.com/watch?v=bad1"
            every { streamType } returns StreamType.VIDEO_STREAM
            every { duration } returns 200L
        }
        val workingCandidate = mockk<StreamInfoItem> {
            every { url } returns "https://www.youtube.com/watch?v=good2"
            every { streamType } returns StreamType.VIDEO_STREAM
            every { duration } returns 210L
        }

        val validAudio = mockk<AudioStream> {
            every { isUrl } returns true
            every { content } returns "https://rr2---sn.googlevideo.com/videoplayback?id=good"
            every { url } returns "https://rr2---sn.googlevideo.com/videoplayback?id=good"
            every { format } returns MediaFormat.M4A
            every { averageBitrate } returns 128
            every { bitrate } returns 128
        }
        val goodStreamInfo = mockk<StreamInfo> {
            every { streamType } returns StreamType.VIDEO_STREAM
            every { audioStreams } returns listOf(validAudio)
        }

        val fetchedUrls = mutableListOf<String>()
        val resolved = NewPipeYouTubeStreamSource.resolveFromSearchItems(
            items = listOf(liveItem, zeroDurationItem, failingCandidate, workingCandidate),
            query = "test query",
            preferM4a = true,
            streamInfoFetcher = { url ->
                fetchedUrls.add(url)
                if (url.endsWith("bad1")) {
                    throw IOException("The page needs to be reloaded.")
                }
                goodStreamInfo
            },
        )

        assertThat(fetchedUrls).containsExactly(
            "https://www.youtube.com/watch?v=bad1",
            "https://www.youtube.com/watch?v=good2",
        ).inOrder()
        assertThat(resolved.url).isEqualTo("https://rr2---sn.googlevideo.com/videoplayback?id=good")
    }

    @Test
    fun discoverInterestTracks_combinesRelatedAndItunesWhileFilteringOwnedAndDisliked() = runTest {
        val client = fakeOkHttpClient { req ->
            textResponse(
                req,
                body = """
                {
                  "resultCount": 3,
                  "results": [
                    {
                      "trackId": 101,
                      "trackName": "Owned Song",
                      "artistName": "Daft Punk",
                      "collectionName": "RAM",
                      "artworkUrl100": "https://cdn.example.com/100x100bb.jpg"
                    },
                    {
                      "trackId": 102,
                      "trackName": "Disliked Track",
                      "artistName": "Bad Artist",
                      "collectionName": "Skip",
                      "artworkUrl100": "https://cdn.example.com/100x100bb.jpg"
                    },
                    {
                      "trackId": 103,
                      "trackName": "Genesis",
                      "artistName": "Justice",
                      "collectionName": "Cross",
                      "artworkUrl100": "https://cdn.example.com/100x100bb.jpg"
                    }
                  ]
                }
                """.trimIndent(),
            )
        }
        val source = object : YouTubeStreamSource {
            override suspend fun resolveBestAudioStream(query: String, preferM4a: Boolean): ResolvedAudioStream {
                error("unused")
            }

            override suspend fun fetchRelatedTracks(seedQuery: String, limit: Int): List<RelatedYouTubeTrack> {
                return listOf(
                    RelatedYouTubeTrack(
                        title = "Kavinsky - Pacific Coast Highway (Official Audio)",
                        uploaderName = "Kavinsky",
                        url = "https://www.youtube.com/watch?v=rel1",
                        durationSec = 380L,
                        thumbnailUrl = "https://i.ytimg.com/vi/rel1/hqdefault.jpg",
                    ),
                )
            }
        }

        val repo = OnlineSearchRepository(client, source)
        val result = repo.discoverInterestTracks(
            relatedTrackSeeds = listOf("Daft Punk - Instant Crush"),
            searchQueries = listOf("Electronic"),
            excludedKeys = setOf("daft punk|owned song"),
            dislikedArtists = setOf("bad artist"),
        ).getOrThrow()

        assertThat(result.map { it.trackName }).containsExactly("Pacific Coast Highway", "Genesis")
    }

    @Test
    fun resolveFullStreamUrl_coalescesConcurrentCallsForSameTrack() = runTest {
        val gate = CompletableDeferred<ResolvedAudioStream>()
        var callCount = 0
        val source = object : YouTubeStreamSource {
            override suspend fun resolveBestAudioStream(query: String, preferM4a: Boolean): ResolvedAudioStream {
                callCount++
                return gate.await()
            }
        }
        val repo = OnlineSearchRepository(fakeOkHttpClient { error("unused") }, source)
        val track = OnlineTrackResult(
            id = "42",
            trackName = "Midnight City",
            artistName = "M83",
            albumName = "Hurry Up",
        )

        val d1 = async { repo.resolveFullStreamUrl(track) }
        val d2 = async { repo.resolveFullStreamUrl(track) }
        gate.complete(
            ResolvedAudioStream(
                url = "https://rr1---sn.googlevideo.com/videoplayback?id=42",
                formatSuffix = "m4a",
                mimeType = "audio/mp4",
                bitrateKbps = 128,
            ),
        )

        val results = awaitAll(d1, d2)
        assertThat(callCount).isEqualTo(1)
        assertThat(results.map { it.getOrThrow() }).containsExactly(
            "https://rr1---sn.googlevideo.com/videoplayback?id=42",
            "https://rr1---sn.googlevideo.com/videoplayback?id=42",
        )
    }

    @Test
    fun listThumbnailArtworkUrl_downsizesItunesUrlsAndPreservesOthers() {
        assertThat(
            OnlineSearchRepository.listThumbnailArtworkUrl("https://is1-ssl.mzstatic.com/image/thumb/Music/v4/600x600bb.jpg"),
        ).isEqualTo("https://is1-ssl.mzstatic.com/image/thumb/Music/v4/200x200bb.jpg")
        assertThat(
            OnlineSearchRepository.listThumbnailArtworkUrl("https://i.ytimg.com/vi/rel1/hqdefault.jpg"),
        ).isEqualTo("https://i.ytimg.com/vi/rel1/hqdefault.jpg")
        assertThat(OnlineSearchRepository.listThumbnailArtworkUrl(null)).isNull()
    }
}
