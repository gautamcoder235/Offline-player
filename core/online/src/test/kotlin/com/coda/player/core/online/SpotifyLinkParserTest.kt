package com.coda.player.core.online

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test

class SpotifyLinkParserTest {

    @Test
    fun parseInput_supportsSpotifyUrlsUrisAndPlainQueries() {
        val parser = SpotifyLinkParser(fakeOkHttpClient { error("unused") })

        val trackUrl = parser.parseInput("https://open.spotify.com/intl-en/track/4cOdK2wGLETKBW3PvgPWqT?si=abc")
        assertThat(trackUrl.type).isEqualTo(SpotifyEntityType.TRACK)
        assertThat(trackUrl.id).isEqualTo("4cOdK2wGLETKBW3PvgPWqT")

        val albumUri = parser.parseInput("spotify:album:4yP0hdKOZPNshxUOjY0cZj")
        assertThat(albumUri.type).isEqualTo(SpotifyEntityType.ALBUM)
        assertThat(albumUri.id).isEqualTo("4yP0hdKOZPNshxUOjY0cZj")
        assertThat(albumUri.canonicalUrl).isEqualTo("https://open.spotify.com/album/4yP0hdKOZPNshxUOjY0cZj")

        val playlistUrl = parser.parseInput("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M")
        assertThat(playlistUrl.type).isEqualTo(SpotifyEntityType.PLAYLIST)
        assertThat(playlistUrl.id).isEqualTo("37i9dQZF1DXcBWIGoYBM5M")

        val plain = parser.parseInput("Daft Punk - Instant Crush")
        assertThat(plain.type).isEqualTo(SpotifyEntityType.SEARCH_QUERY)
        assertThat(parser.isSpotifyInput("Daft Punk - Instant Crush")).isFalse()
        assertThat(parser.isSpotifyInput("spotify:playlist:123")).isTrue()
    }

    @Test
    fun resolve_playlistEmbedHtmlExtractsCollectionTitleTracksAndDeduplicates() = runTest {
        val embedHtml = """
            <html><body>
            <script id="__NEXT_DATA__" type="application/json">
            {
              "props": {
                "pageProps": {
                  "state": {
                    "data": {
                      "entity": {
                        "name": "Night Drive Synthwave",
                        "coverArt": {
                          "sources": [{"url": "https://i.scdn.co/image/playlistcover"}]
                        },
                        "trackList": [
                          {"title": "Nightcall", "subtitle": "Kavinsky", "duration": 258000},
                          {"title": "Nightcall", "subtitle": "Kavinsky", "duration": 258000},
                          {"title": "Midnight City", "subtitle": "M83", "duration": 243000}
                        ]
                      }
                    }
                  }
                }
              }
            }
            </script>
            </body></html>
        """.trimIndent()

        val client = fakeOkHttpClient { req ->
            when {
                req.url.encodedPath.startsWith("/embed/playlist/") ->
                    textResponse(req, body = embedHtml, contentType = "text/html")
                else -> textResponse(req, code = 404, body = "")
            }
        }
        val parser = SpotifyLinkParser(client)

        val result = parser.resolve("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M")
            .getOrThrow()

        assertThat(result.type).isEqualTo(SpotifyEntityType.PLAYLIST)
        assertThat(result.isCollection).isTrue()
        assertThat(result.collectionTitle).isEqualTo("Night Drive Synthwave")
        assertThat(result.coverUrl).isEqualTo("https://i.scdn.co/image/playlistcover")
        assertThat(result.tracks).hasSize(2)
        assertThat(result.tracks[0].title).isEqualTo("Nightcall")
        assertThat(result.tracks[0].artist).isEqualTo("Kavinsky")
        assertThat(result.tracks[0].coverUrl).isNull()
        assertThat(result.tracks[1].title).isEqualTo("Midnight City")
        assertThat(result.tracks[1].artist).isEqualTo("M83")
        assertThat(result.tracks[1].coverUrl).isNull()
    }

    @Test
    fun resolve_playlistEmbedUsesIndividualTrackCoverArtWhenAvailable() = runTest {
        val embedHtml = """
            <html><body>
            <script id="__NEXT_DATA__" type="application/json">
            {
              "props": {
                "pageProps": {
                  "state": {
                    "data": {
                      "entity": {
                        "name": "Mixed Vibes",
                        "coverArt": {
                          "sources": [{"url": "https://i.scdn.co/image/playlistcover"}]
                        },
                        "trackList": [
                          {
                            "title": "Song One",
                            "subtitle": "Artist One",
                            "duration": 200000,
                            "coverArt": { "sources": [{"url": "https://i.scdn.co/image/trackone"}] }
                          },
                          {
                            "title": "Song Two",
                            "subtitle": "Artist Two",
                            "duration": 210000
                          }
                        ]
                      }
                    }
                  }
                }
              }
            }
            </script>
            </body></html>
        """.trimIndent()

        val client = fakeOkHttpClient { req ->
            textResponse(req, body = embedHtml, contentType = "text/html")
        }
        val parser = SpotifyLinkParser(client)
        val result = parser.resolve("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M")
            .getOrThrow()

        assertThat(result.coverUrl).isEqualTo("https://i.scdn.co/image/playlistcover")
        assertThat(result.tracks[0].coverUrl).isEqualTo("https://i.scdn.co/image/trackone")
        assertThat(result.tracks[1].coverUrl).isNull()
    }

    @Test
    fun resolve_trackFallsBackToOpenGraphAndOEmbedMetadata() = runTest {
        val pageHtml = """
            <html>
              <head>
                <title>Starboy - song and lyrics by The Weeknd, Daft Punk | Spotify</title>
                <meta property="og:title" content="Starboy"/>
                <meta property="og:description" content="The Weeknd · Song · 2016"/>
                <meta property="og:image" content="https://i.scdn.co/image/starboy"/>
              </head>
            </html>
        """.trimIndent()

        val client = fakeOkHttpClient { req ->
            when {
                req.url.encodedPath.startsWith("/embed/") -> textResponse(req, code = 404, body = "")
                req.url.encodedPath.startsWith("/track/") -> textResponse(req, body = pageHtml, contentType = "text/html")
                req.url.encodedPath == "/oembed" -> textResponse(
                    req,
                    body = """{"title":"Starboy","thumbnail_url":"https://i.scdn.co/image/starboy"}""",
                )
                else -> textResponse(req, code = 404, body = "")
            }
        }

        val parser = SpotifyLinkParser(client)
        val result = parser.resolve("spotify:track:7MXVkk9YMctZqd1Srtv4MB").getOrThrow()

        assertThat(result.isCollection).isFalse()
        assertThat(result.collectionTitle).isNull()
        assertThat(result.tracks).hasSize(1)
        assertThat(result.tracks.single().title).isEqualTo("Starboy")
        assertThat(result.tracks.single().artist).isEqualTo("The Weeknd, Daft Punk")
        assertThat(result.tracks.single().coverUrl).isEqualTo("https://i.scdn.co/image/starboy")
    }
}
