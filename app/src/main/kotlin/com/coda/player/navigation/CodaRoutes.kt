package com.coda.player.navigation

import android.net.Uri

/**
 * Canonical navigation routes for CODA mobile (Visualizer removed).
 */
object CodaRoutes {
    const val SONGS = "songs"
    const val ALBUMS = "albums"
    const val ARTISTS = "artists"
    const val TOP_TRACKS = "top_tracks"
    const val PLAYLISTS = "playlists"
    const val PLAYLIST_DETAIL_PATTERN = "playlist_detail/{id}"
    const val PLAYLIST_DETAIL_PREFIX = "playlist_detail/"
    const val LIKED = "liked"
    const val DOWNLOAD = "download"
    const val LYRICS = "lyrics"
    const val SETTINGS = "settings"
    const val ONLINE_SEARCH = "online_search"

    val ALL_ROUTES: List<String> = listOf(
        SONGS,
        ALBUMS,
        ARTISTS,
        TOP_TRACKS,
        PLAYLISTS,
        PLAYLIST_DETAIL_PATTERN,
        LIKED,
        DOWNLOAD,
        LYRICS,
        SETTINGS,
        ONLINE_SEARCH,
    )

    fun playlistDetail(playlistId: String): String {
        val encoded = Uri.encode(playlistId.trim())
        return "$PLAYLIST_DETAIL_PREFIX$encoded"
    }

    fun resolveRoute(rawRoute: String?): ResolvedCodaRoute {
        val route = rawRoute?.trim().orEmpty()
        return when {
            route == SONGS || route.isEmpty() -> ResolvedCodaRoute.Songs
            route == ALBUMS -> ResolvedCodaRoute.Albums
            route == ARTISTS -> ResolvedCodaRoute.Artists
            route == TOP_TRACKS -> ResolvedCodaRoute.TopTracks
            route == PLAYLISTS -> ResolvedCodaRoute.Playlists
            route.startsWith(PLAYLIST_DETAIL_PREFIX) -> {
                val rawId = route.removePrefix(PLAYLIST_DETAIL_PREFIX)
                val decoded = runCatching { Uri.decode(rawId) }.getOrDefault(rawId).trim()
                if (decoded.isEmpty() || decoded == "{id}") {
                    ResolvedCodaRoute.Playlists
                } else {
                    ResolvedCodaRoute.PlaylistDetail(decoded)
                }
            }
            route == LIKED -> ResolvedCodaRoute.Liked
            route == DOWNLOAD -> ResolvedCodaRoute.Download
            route == LYRICS -> ResolvedCodaRoute.Lyrics
            route == SETTINGS -> ResolvedCodaRoute.Settings
            route == ONLINE_SEARCH -> ResolvedCodaRoute.OnlineSearch
            else -> ResolvedCodaRoute.Songs
        }
    }

    fun routeOrder(rawRoute: String?): Int {
        return when (resolveRoute(rawRoute)) {
            ResolvedCodaRoute.Songs -> 0
            ResolvedCodaRoute.Albums -> 1
            ResolvedCodaRoute.Artists -> 2
            ResolvedCodaRoute.TopTracks -> 3
            ResolvedCodaRoute.Liked -> 4
            ResolvedCodaRoute.Playlists -> 5
            is ResolvedCodaRoute.PlaylistDetail -> 6
            ResolvedCodaRoute.OnlineSearch -> 7
            ResolvedCodaRoute.Download -> 8
            ResolvedCodaRoute.Lyrics -> 9
            ResolvedCodaRoute.Settings -> 10
        }
    }
}

sealed interface ResolvedCodaRoute {
    data object Songs : ResolvedCodaRoute
    data object Albums : ResolvedCodaRoute
    data object Artists : ResolvedCodaRoute
    data object TopTracks : ResolvedCodaRoute
    data object Playlists : ResolvedCodaRoute
    data class PlaylistDetail(val playlistId: String) : ResolvedCodaRoute
    data object Liked : ResolvedCodaRoute
    data object Download : ResolvedCodaRoute
    data object Lyrics : ResolvedCodaRoute
    data object Settings : ResolvedCodaRoute
    data object OnlineSearch : ResolvedCodaRoute
}
