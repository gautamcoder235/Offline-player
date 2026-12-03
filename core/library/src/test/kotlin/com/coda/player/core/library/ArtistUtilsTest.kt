package com.coda.player.core.library

import com.coda.player.core.model.Track
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ArtistUtilsTest {

    private fun track(
        id: String,
        title: String = "Song $id",
        artist: String,
        album: String = "Album",
    ) = Track(
        id = id,
        filePath = "/music/$id.mp3",
        title = title,
        artist = artist,
        album = album,
    )

    @Test
    fun `splitArtistString preserves protected compound artist names`() {
        assertThat(ArtistUtils.splitArtistString("AC/DC")).containsExactly("AC/DC")
        assertThat(ArtistUtils.splitArtistString("Earth, Wind & Fire")).containsExactly("Earth, Wind & Fire")
        assertThat(ArtistUtils.splitArtistString("Tyler, The Creator feat. Frank Ocean"))
            .containsExactly("Tyler, The Creator", "Frank Ocean").inOrder()
        assertThat(ArtistUtils.splitArtistString("Simon & Garfunkel")).containsExactly("Simon & Garfunkel")
        assertThat(ArtistUtils.splitArtistString("Florence + The Machine")).containsExactly("Florence + The Machine")
    }

    @Test
    fun `splitArtistString splits unspaced slashes and delimiters`() {
        assertThat(ArtistUtils.splitArtistString("Kishore Kumar/R. D. Burman"))
            .containsExactly("Kishore Kumar", "R. D. Burman").inOrder()
        assertThat(ArtistUtils.splitArtistString("Daft Punk, Pharrell Williams & Nile Rodgers"))
            .containsExactly("Daft Punk", "Pharrell Williams", "Nile Rodgers").inOrder()
    }

    @Test
    fun `normalizeArtistKey unifies dots dashes and unicode`() {
        assertThat(ArtistUtils.normalizeArtistKey("A.R. Rahman"))
            .isEqualTo(ArtistUtils.normalizeArtistKey("A. R. Rahman"))
        assertThat(ArtistUtils.normalizeArtistKey("Sachin-Jigar"))
            .isEqualTo(ArtistUtils.normalizeArtistKey("Sachin Jigar"))
        assertThat(ArtistUtils.normalizeArtistKey("Laxmikant–Pyarelal"))
            .isEqualTo("laxmikant pyarelal")
    }

    @Test
    fun `isChannelOrLabelName detects labels and channels`() {
        assertThat(ArtistUtils.isChannelOrLabelName("T-Series")).isTrue()
        assertThat(ArtistUtils.isChannelOrLabelName("SonyMusicIndiaVEVO")).isTrue()
        assertThat(ArtistUtils.isChannelOrLabelName("Speed Records")).isTrue()
        assertThat(ArtistUtils.isChannelOrLabelName("Arijit Singh")).isFalse()
    }

    @Test
    fun `groupTracksByArtist separates lead vs features and suppresses 1-track collab spam`() {
        val tracks = listOf(
            track("1", title = "Starboy", artist = "The Weeknd feat. Daft Punk"),
            track("2", title = "I Feel It Coming", artist = "The Weeknd & Daft Punk"),
            track("3", title = "Closer (feat. Halsey)", artist = "The Chainsmokers"),
            track("4", title = "One Time (feat. Rare Producer)", artist = "The Weeknd"),
            track("5", title = "The Weeknd - Blinding Lights (Official Video)", artist = "T-Series"),
        )

        val groups = ArtistUtils.groupTracksByArtist(tracks)
        val weeknd = groups.first { it.name == "The Weeknd" }
        assertThat(weeknd.leadTracks.map { it.id }).containsExactly("1", "2", "4")
        assertThat(weeknd.collabTracks.map { it.id }).containsExactly("5")

        val daftPunk = groups.firstOrNull { it.name == "Daft Punk" }
        assertThat(daftPunk).isNotNull()
        assertThat(daftPunk!!.collabTracks.map { it.id }).containsExactly("1", "2")

        // 1-track collab-only artists are suppressed
        assertThat(groups.none { it.name == "Halsey" }).isTrue()
        assertThat(groups.none { it.name == "Rare Producer" }).isTrue()

        val label = groups.first { it.name == "T-Series" }
        assertThat(label.isChannelOrLabel).isTrue()
    }
}
