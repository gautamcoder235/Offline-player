package com.coda.player.core.library

import com.coda.player.core.model.Track
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test

class LyricsSearchEngineTest {

    @Before
    fun setUp() {
        LyricsSearchEngine.clearCache()
    }

    private fun track(
        id: String,
        title: String,
        artist: String,
        album: String = "Album",
        lyrics: String? = null,
    ) = Track(
        id = id,
        filePath = "/music/$id.mp3",
        title = title,
        artist = artist,
        album = album,
        lyrics = lyrics,
    )

    @Test
    fun `normalizeSearchText handles NFD accents and apostrophes`() {
        assertThat(LyricsSearchEngine.normalizeSearchText("Café Tití")).isEqualTo("cafe titi")
        assertThat(LyricsSearchEngine.normalizeSearchText("I don't & won’t")).isEqualTo("i dont wont")
    }

    @Test
    fun `matchTrackWithLyrics prioritizes weights and shows snippet only on lyrics-only match`() {
        val exactTitle = track("1", title = "Midnight", artist = "Coldplay")
        val startsTitle = track("2", title = "Midnight City", artist = "M83")
        val lyricOnly = track(
            id = "3",
            title = "Something Else",
            artist = "Another Artist",
            lyrics = """
                [ti:Something Else]
                [00:10.00]Walking in the midnight rain
                [00:15.00]Waiting for the sun
            """.trimIndent(),
        )

        val results = LyricsSearchEngine.searchTracks(
            listOf(lyricOnly, startsTitle, exactTitle),
            "midnight",
        )

        assertThat(results.map { it.track.id }).containsExactly("1", "2", "3").inOrder()
        assertThat(results[0].score).isEqualTo(160)
        assertThat(results[0].lyricsSnippet).isNull()

        assertThat(results[1].score).isEqualTo(130)

        assertThat(results[2].isLyricsOnlyMatch).isTrue()
        assertThat(results[2].score).isEqualTo(55)
        assertThat(results[2].lyricsSnippet).contains("midnight")
    }

    @Test
    fun `getMatchingLyricSnippet enforces CJK 1-char and Latin 3-char thresholds`() {
        val cjkTrack = track(
            id = "cjk",
            title = "Sakura",
            artist = "Artist",
            lyrics = "[00:05.00]<00:05.10>桜の花が咲く季節",
        )

        // Latin < 3 chars is ignored for lyrics
        assertThat(LyricsSearchEngine.getMatchingLyricSnippet("cjk", cjkTrack.lyrics, "ab")).isNull()

        // CJK >= 1 char matches
        val cjkHit = LyricsSearchEngine.getMatchingLyricSnippet("cjk", cjkTrack.lyrics, "桜")
        assertThat(cjkHit).isNotNull()
        assertThat(cjkHit!!.score).isEqualTo(55)
        assertThat(cjkHit.snippet).contains("桜")
    }

    @Test
    fun `getMatchingLyricSnippet scores multi-word and partial word matches`() {
        val lyrics = "[00:12.00]Dancing through the neon city lights tonight\n[00:16.00]Chasing anotherword down the street"

        val allWords = LyricsSearchEngine.getMatchingLyricSnippet("t1", lyrics, "dancing lights")
        assertThat(allWords).isNotNull()
        assertThat(allWords!!.score).isEqualTo(42)

        val majoritySignificant = LyricsSearchEngine.getMatchingLyricSnippet("t1", lyrics, "dancing neon anotherword")
        assertThat(majoritySignificant).isNotNull()
        assertThat(majoritySignificant!!.score).isEqualTo(28)

        val singleWord = LyricsSearchEngine.getMatchingLyricSnippet("t1", lyrics, "tonight")
        assertThat(singleWord).isNotNull()
        assertThat(singleWord!!.score).isEqualTo(55) // exact phrase in line
    }

    @Test
    fun `lyrics LRU cache evicts entries once MAX_CACHE_SIZE is reached`() {
        for (i in 0 until LyricsSearchEngine.MAX_CACHE_SIZE + 10) {
            LyricsSearchEngine.getMatchingLyricSnippet("id_$i", "[00:01.00]hello world $i", "hello")
        }
        assertThat(LyricsSearchEngine.cacheSize()).isAtMost(LyricsSearchEngine.MAX_CACHE_SIZE)
    }
}
