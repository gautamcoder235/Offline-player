package com.coda.player.core.online

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.coda.player.core.model.LyricLine
import com.coda.player.core.model.Track
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class LrcParserAndLyricsRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun parse_handlesMultiTimestampOffsetAndEnhancedKaraokeWords() {
        val raw = """
            [ti:Test Song]
            [offset:500]
            [00:10.00][01:00.00]Chorus line
            [00:05.00]<00:05.00>Hello <00:05.50>world
        """.trimIndent()

        val doc = LrcParser.parse(raw)
        assertThat(doc.isSynced).isTrue()
        assertThat(doc.source).isEqualTo("karaoke")
        assertThat(doc.lines).hasSize(3)

        // Sorted chronologically with +0.5s offset applied
        assertThat(doc.lines[0].timeSec).isWithin(0.001).of(5.5)
        assertThat(doc.lines[0].text).isEqualTo("Hello world")
        val words = doc.lines[0].words!!
        assertThat(words).hasSize(2)
        assertThat(words[0].text).isEqualTo("Hello")
        assertThat(words[0].timeSec).isWithin(0.001).of(5.5)
        assertThat(words[0].endTimeSec).isWithin(0.001).of(6.0)
        assertThat(words[1].text).isEqualTo("world")
        assertThat(words[1].timeSec).isWithin(0.001).of(6.0)
        assertThat(words[1].endTimeSec).isWithin(0.001).of(10.5)

        // Multi-timestamp expanded & sorted
        assertThat(doc.lines[1].timeSec).isWithin(0.001).of(10.5)
        assertThat(doc.lines[1].text).isEqualTo("Chorus line")
        assertThat(doc.lines[2].timeSec).isWithin(0.001).of(60.5)
        assertThat(doc.lines[2].text).isEqualTo("Chorus line")

        // Binary search check
        assertThat(LrcParser.findActiveLyricIndex(doc.lines, 5.0, leadSec = 0.0)).isEqualTo(-1)
        assertThat(LrcParser.findActiveLyricIndex(doc.lines, 5.5, leadSec = 0.0)).isEqualTo(0)
        assertThat(LrcParser.findActiveLyricIndex(doc.lines, 12.0, leadSec = 0.0)).isEqualTo(1)
        assertThat(LrcParser.findActiveLyricIndex(doc.lines, 65.0, leadSec = 0.0)).isEqualTo(2)
    }

    @Test
    fun parse_negativeOffsetClampsAtZeroAndSynthesizeWordTimingsWorks() {
        val raw = """
            [offset:-2000]
            [00:01.00]First line here
            [00:25.00]After instrumental
        """.trimIndent()

        val doc = LrcParser.parse(raw)
        assertThat(doc.isSynced).isTrue()
        assertThat(doc.source).isEqualTo("synced")
        assertThat(doc.lines[0].timeSec).isWithin(0.001).of(0.0)
        assertThat(doc.lines[0].words).isNull()

        val synthesized = LrcParser.synthesizeWordTimings(doc.lines[0], doc.lines[1].timeSec)
        assertThat(synthesized).hasSize(3)
        assertThat(synthesized.map { it.text }).containsExactly("First", "line", "here").inOrder()
        assertThat(synthesized.first().timeSec).isWithin(0.001).of(0.0)
        // Capped span for >6.5s instrumental gap (< 8s, not 23s)
        assertThat(synthesized.last().endTimeSec!!).isLessThan(8.0)
        assertThat(synthesized[1].timeSec).isWithin(0.001).of(synthesized[0].endTimeSec!!)
    }

    @Test
    fun parse_plainTextFallbackIgnoresMetadataTags() {
        val raw = """
            [ti:Plain Song]
            [ar:Artist]
            Line one
            Line two
        """.trimIndent()
        val doc = LrcParser.parse(raw)
        assertThat(doc.isSynced).isFalse()
        assertThat(doc.source).isEqualTo("plain")
        assertThat(doc.lines.map { it.text }).containsExactly("Line one", "Line two").inOrder()
    }

    @Test
    fun lyricsRepository_prioritizesAdjacentLrcThenEmbeddedThenLrclibAndAutoSaves() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val audioDir = tempFolder.newFolder("music")
        val audioFile = File(audioDir, "track.mp3").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val lrcFile = File(audioDir, "track.lrc").apply {
            writeText("[00:01.00]From adjacent LRC")
        }

        val repo = LyricsRepository(context, fakeOkHttpClient { error("should not hit network") })
        val trackWithLrc = Track(
            id = "t1",
            filePath = audioFile.absolutePath,
            title = "Track",
            artist = "Artist",
            album = "Album",
            lyrics = "[00:02.00]Embedded",
            durationSec = 180.0,
        )

        // 1. Adjacent .lrc wins over embedded & LRCLIB
        val fromFile = repo.loadLyrics(trackWithLrc)!!
        assertThat(fromFile.source).isEqualTo(LyricsRepository.SOURCE_LRC_FILE)
        assertThat(fromFile.lines.single().text).isEqualTo("From adjacent LRC")

        // Delete .lrc -> 2. Embedded wins
        lrcFile.delete()
        val fromEmbedded = repo.loadLyrics(trackWithLrc)!!
        assertThat(fromEmbedded.source).isEqualTo(LyricsRepository.SOURCE_EMBEDDED_TAG)
        assertThat(fromEmbedded.lines.single().text).isEqualTo("Embedded")

        // Clear embedded -> 3. LRCLIB queried and syncedLyrics auto-saved to .lrc
        var capturedUrl = ""
        val lrclibRepo = LyricsRepository(
            context,
            fakeOkHttpClient { req ->
                capturedUrl = req.url.toString()
                textResponse(
                    req,
                    body = """{"syncedLyrics":"[00:03.00]From LRCLIB"}""",
                )
            },
        )
        val noLocalTrack = trackWithLrc.copy(lyrics = null)
        val fromLrcLib = lrclibRepo.loadLyrics(noLocalTrack)!!
        assertThat(capturedUrl).contains("lrclib.net/api/get")
        assertThat(capturedUrl).contains("track_name=Track")
        assertThat(capturedUrl).contains("artist_name=Artist")
        assertThat(capturedUrl).contains("album_name=Album")
        assertThat(capturedUrl).contains("duration=180")
        assertThat(fromLrcLib.source).isEqualTo(LyricsRepository.SOURCE_LRCLIB)
        assertThat(fromLrcLib.lines.single().text).isEqualTo("From LRCLIB")
        assertThat(lrcFile.exists()).isTrue()
        assertThat(lrcFile.readText()).isEqualTo("[00:03.00]From LRCLIB")

        // 4. saveLrc updates file and returns parsed document
        val saved = lrclibRepo.saveLrc(noLocalTrack, "[00:09.00]Edited lyric").getOrThrow()
        assertThat(saved.source).isEqualTo(LyricsRepository.SOURCE_LRC_FILE)
        assertThat(saved.lines.single().text).isEqualTo("Edited lyric")
        assertThat(lrcFile.readText()).isEqualTo("[00:09.00]Edited lyric")
    }

    @Test
    fun lrcParserOffsetHelpers_and_searchLrcLib_workAsExpected() = runTest {
        val base = "[00:10.00]First line"
        val shifted = LrcParser.applyOffsetDelta(base, 500)
        assertThat(LrcParser.extractOffsetMs(shifted)).isEqualTo(500)
        assertThat(shifted).startsWith("[offset:500]")

        val shiftedAgain = LrcParser.applyOffsetDelta(shifted, -500)
        assertThat(LrcParser.extractOffsetMs(shiftedAgain)).isEqualTo(0)
        assertThat(shiftedAgain).doesNotContain("[offset:")

        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = LyricsRepository(
            context,
            fakeOkHttpClient { req ->
                assertThat(req.url.toString()).contains("lrclib.net/api/search")
                textResponse(
                    req,
                    body = """[{"id":42,"trackName":"Echoes","artistName":"Artist","albumName":"Album","duration":180.0,"syncedLyrics":"[00:01.00]Hello"}]""",
                )
            },
        )
        val results = repo.searchLrcLib("Echoes", "Artist").getOrThrow()
        assertThat(results).hasSize(1)
        assertThat(results.single().isSynced).isTrue()
        assertThat(results.single().bestLyrics).isEqualTo("[00:01.00]Hello")
    }
}
