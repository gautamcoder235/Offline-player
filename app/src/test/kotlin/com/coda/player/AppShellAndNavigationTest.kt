package com.coda.player

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import com.coda.player.navigation.CodaMainTab
import com.coda.player.navigation.CodaRoutes
import com.coda.player.navigation.IntentAudioExtractor
import com.coda.player.navigation.LibrarySubTab
import com.coda.player.navigation.ResolvedCodaRoute
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppShellAndNavigationTest {

    @Test
    fun allElevenRoutesAreDefinedAndResolveCleanly() {
        assertThat(CodaRoutes.ALL_ROUTES).containsExactly(
            "songs",
            "albums",
            "artists",
            "top_tracks",
            "playlists",
            "playlist_detail/{id}",
            "liked",
            "download",
            "lyrics",
            "settings",
            "online_search",
        ).inOrder()
        assertThat(CodaRoutes.ALL_ROUTES).doesNotContain("visualizer")

        assertThat(CodaRoutes.resolveRoute(CodaRoutes.SONGS)).isEqualTo(ResolvedCodaRoute.Songs)
        assertThat(CodaRoutes.resolveRoute(CodaRoutes.ALBUMS)).isEqualTo(ResolvedCodaRoute.Albums)
        assertThat(CodaRoutes.resolveRoute(CodaRoutes.ARTISTS)).isEqualTo(ResolvedCodaRoute.Artists)
        assertThat(CodaRoutes.resolveRoute(CodaRoutes.TOP_TRACKS)).isEqualTo(ResolvedCodaRoute.TopTracks)
        assertThat(CodaRoutes.resolveRoute(CodaRoutes.PLAYLISTS)).isEqualTo(ResolvedCodaRoute.Playlists)
        assertThat(CodaRoutes.resolveRoute(CodaRoutes.LIKED)).isEqualTo(ResolvedCodaRoute.Liked)
        assertThat(CodaRoutes.resolveRoute(CodaRoutes.DOWNLOAD)).isEqualTo(ResolvedCodaRoute.Download)
        assertThat(CodaRoutes.resolveRoute(CodaRoutes.LYRICS)).isEqualTo(ResolvedCodaRoute.Lyrics)
        assertThat(CodaRoutes.resolveRoute(CodaRoutes.SETTINGS)).isEqualTo(ResolvedCodaRoute.Settings)
        assertThat(CodaRoutes.resolveRoute(CodaRoutes.ONLINE_SEARCH)).isEqualTo(ResolvedCodaRoute.OnlineSearch)

        val encoded = CodaRoutes.playlistDetail("road trip/1")
        assertThat(CodaRoutes.resolveRoute(encoded))
            .isEqualTo(ResolvedCodaRoute.PlaylistDetail("road trip/1"))
    }

    @Test
    fun routeOrdersAreDistinctAcrossAllElevenRoutes() {
        val sampleRoutes = listOf(
            CodaRoutes.SONGS,
            CodaRoutes.ALBUMS,
            CodaRoutes.ARTISTS,
            CodaRoutes.TOP_TRACKS,
            CodaRoutes.LIKED,
            CodaRoutes.PLAYLISTS,
            CodaRoutes.playlistDetail("pl_42"),
            CodaRoutes.ONLINE_SEARCH,
            CodaRoutes.DOWNLOAD,
            CodaRoutes.LYRICS,
            CodaRoutes.SETTINGS,
        )
        val orders = sampleRoutes.map { CodaRoutes.routeOrder(it) }
        assertThat(orders).containsExactly(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10).inOrder()
    }

    @Test
    fun invalidRemovedAndEmptyRoutesFallbackSafely() {
        assertThat(CodaRoutes.resolveRoute(null)).isEqualTo(ResolvedCodaRoute.Songs)
        assertThat(CodaRoutes.resolveRoute("")).isEqualTo(ResolvedCodaRoute.Songs)
        assertThat(CodaRoutes.resolveRoute("visualizer")).isEqualTo(ResolvedCodaRoute.Songs)
        assertThat(CodaRoutes.resolveRoute("nonexistent_route")).isEqualTo(ResolvedCodaRoute.Songs)
        assertThat(CodaRoutes.resolveRoute("playlist_detail/")).isEqualTo(ResolvedCodaRoute.Playlists)
        assertThat(CodaRoutes.resolveRoute("playlist_detail/{id}")).isEqualTo(ResolvedCodaRoute.Playlists)
    }

    @Test
    fun minimalPhoneShellExposesFourMainTabsAndSixLibrarySubTabs() {
        assertThat(CodaMainTab.entries).containsExactly(
            CodaMainTab.LIBRARY,
            CodaMainTab.SEARCH,
            CodaMainTab.DOWNLOADS,
            CodaMainTab.SETTINGS,
        ).inOrder()
        assertThat(CodaMainTab.entries.map { it.label }).containsExactly(
            "Library",
            "Search",
            "Downloads",
            "Settings",
        ).inOrder()

        assertThat(LibrarySubTab.entries).containsExactly(
            LibrarySubTab.ALL,
            LibrarySubTab.SONGS,
            LibrarySubTab.PLAYLISTS,
            LibrarySubTab.ALBUMS,
            LibrarySubTab.ARTISTS,
            LibrarySubTab.LIKED,
            LibrarySubTab.TOP,
        ).inOrder()
        assertThat(LibrarySubTab.entries.map { it.label }).containsExactly(
            "All",
            "Songs",
            "Playlists",
            "Albums",
            "Artists",
            "Liked",
            "Top",
        ).inOrder()
    }

    @Test
    fun intentAudioExtractorHandlesViewSendAndSendMultiple() {
        val uri1 = Uri.parse("content://media/external/audio/media/101")
        val uri2 = Uri.parse("file:///sdcard/Music/demo.flac")

        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri1, "audio/mpeg")
        }
        assertThat(IntentAudioExtractor.extractAudioUris(viewIntent)).containsExactly(uri1)

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "audio/*"
            putExtra(Intent.EXTRA_STREAM, uri1)
            clipData = ClipData.newRawUri("audio", uri1)
        }
        assertThat(IntentAudioExtractor.extractAudioUris(sendIntent)).containsExactly(uri1)

        val sendMultipleIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "audio/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(uri1, uri2))
            clipData = ClipData.newRawUri("audio", uri2)
        }
        assertThat(IntentAudioExtractor.extractAudioUris(sendMultipleIntent))
            .containsExactly(uri1, uri2)
            .inOrder()

        assertThat(IntentAudioExtractor.extractAudioUris(null)).isEmpty()
        assertThat(IntentAudioExtractor.extractAudioUris(Intent(Intent.ACTION_MAIN))).isEmpty()
    }
}
