package com.coda.player.core.library

import com.coda.player.core.model.AlbumType
import com.coda.player.core.model.Track
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AlbumUtilsTest {

    private fun track(
        id: String,
        title: String = "Track $id",
        artist: String = "Artist A",
        album: String = "Test Album",
        albumArtist: String? = null,
        filePath: String = "/music/$id.mp3",
        trackNumber: Int? = null,
        discNumber: Int? = null,
        year: Int? = 2024,
        durationSec: Double = 180.0,
    ) = Track(
        id = id,
        filePath = filePath,
        title = title,
        artist = artist,
        album = album,
        albumArtist = albumArtist,
        trackNumber = trackNumber,
        discNumber = discNumber,
        year = year,
        durationSec = durationSec,
    )

    @Test
    fun `isJunkAlbumName filters emojis blanks and placeholder names`() {
        assertThat(AlbumUtils.isJunkAlbumName(null)).isTrue()
        assertThat(AlbumUtils.isJunkAlbumName("   ")).isTrue()
        assertThat(AlbumUtils.isJunkAlbumName("🫡🎵")).isTrue()
        assertThat(AlbumUtils.isJunkAlbumName("Unknown Album")).isTrue()
        assertThat(AlbumUtils.isJunkAlbumName("Offline Music")).isTrue()
        assertThat(AlbumUtils.isJunkAlbumName("Downloads")).isTrue()
        assertThat(AlbumUtils.isJunkAlbumName("Random Access Memories")).isFalse()
    }

    @Test
    fun `groupTracksIntoAlbums falls back to parent folder when 2+ junk-tagged tracks share it`() {
        val tracks = listOf(
            track(id = "1", album = "Unknown", filePath = "/storage/Music/Synthwave Night/01 - A.mp3"),
            track(id = "2", album = "🫡", filePath = "/storage/Music/Synthwave Night/02 - B.mp3"),
            track(id = "3", album = "Unknown", filePath = "/storage/Music/SoloFolder/lone.mp3"),
            track(id = "4", album = "Unknown", filePath = "/storage/Music/Downloads/dl.mp3"),
        )

        val groups = AlbumUtils.groupTracksIntoAlbums(tracks)
        val synthwave = groups.firstOrNull { it.name == "Synthwave Night" }
        val singles = groups.firstOrNull { it.name == "Singles & Standalone" }

        assertThat(synthwave).isNotNull()
        assertThat(synthwave!!.trackCount).isEqualTo(2)
        assertThat(synthwave.releaseType).isEqualTo(AlbumType.EP)

        assertThat(singles).isNotNull()
        assertThat(singles!!.tracks.map { it.id }).containsExactly("3", "4")
        assertThat(singles.releaseType).isEqualTo(AlbumType.SINGLE)
    }

    @Test
    fun `groupTracksIntoAlbums merges multi-disc editions and sorts by disc then track number`() {
        val tracks = listOf(
            track(id = "d2t1", title = "Disc2 First", album = "Stadium Arcadium (Disc 2)", discNumber = 2, trackNumber = 1),
            track(id = "d1t2", title = "Disc1 Second", album = "Stadium Arcadium [CD 1]", discNumber = 1, filePath = "/music/02 - Second.mp3"),
            track(id = "d1t1", title = "Disc1 First", album = "Stadium Arcadium - Disc 1", discNumber = 1, trackNumber = 1),
        )

        val groups = AlbumUtils.groupTracksIntoAlbums(tracks)
        assertThat(groups).hasSize(1)
        val album = groups.first()
        assertThat(album.name).isEqualTo("Stadium Arcadium")
        assertThat(album.tracks.map { it.id }).containsExactly("d1t1", "d1t2", "d2t1").inOrder()
    }

    @Test
    fun `groupTracksIntoAlbums detects compilations and soundtracks and classifies EP vs Album`() {
        val ostTracks = (1..7).map { idx ->
            track(
                id = "ost$idx",
                title = "Score $idx",
                artist = "Composer $idx",
                album = "Cyberpunk OST",
                trackNumber = idx,
            )
        }
        val genericHits = listOf(
            track(id = "gh1", artist = "Queen", album = "Greatest Hits", trackNumber = 1),
            track(id = "gh2", artist = "Queen", album = "Greatest Hits", trackNumber = 2),
            track(id = "gh3", artist = "ABBA", album = "Greatest Hits", trackNumber = 1),
            track(id = "gh4", artist = "ABBA", album = "Greatest Hits", trackNumber = 2),
        )

        val groups = AlbumUtils.groupTracksIntoAlbums(ostTracks + genericHits)
        val ost = groups.first { it.name == "Cyberpunk OST" }
        assertThat(ost.isCompilation).isTrue()
        assertThat(ost.artist).isEqualTo("Original Soundtrack")
        assertThat(ost.releaseType).isEqualTo(AlbumType.ALBUM)

        val queenHits = groups.filter { it.name == "Greatest Hits" }
        assertThat(queenHits).hasSize(2)
        assertThat(queenHits.map { it.artist }).containsExactly("ABBA", "Queen")
    }
}
