package com.coda.player.core.library

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.coda.player.core.database.dao.LibraryDao
import com.coda.player.core.model.Track
import com.google.common.truth.Truth.assertThat
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CoverArtEnricherTest {

    private lateinit var context: Context
    private lateinit var coversDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        coversDir = File(context.filesDir, "covers").apply {
            deleteRecursively()
            mkdirs()
        }
    }

    @After
    fun tearDown() {
        coversDir.deleteRecursively()
    }

    private fun buildResponse(request: Request, code: Int, body: ByteArray, contentType: String): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("OK")
            .body(body.toResponseBody(contentType.toMediaType()))
            .build()
    }

    @Test
    fun `fetchCoverArt upgrades 100x100 to 600x600bb caches on disk and skips repeat calls`() = runTest {
        val libraryDao = mockk<LibraryDao>(relaxed = true)
        val okHttp = mockk<OkHttpClient>()
        val requestedUrls = mutableListOf<String>()

        val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val searchJson = """
            {"resultCount":1,"results":[{"artworkUrl100":"https://is1-ssl.mzstatic.com/image/thumb/100x100bb.jpg"}]}
        """.trimIndent().toByteArray()

        every { okHttp.newCall(any()) } answers {
            val req = firstArg<Request>()
            val url = req.url.toString()
            requestedUrls.add(url)
            val call = mockk<Call>()
            every { call.execute() } returns if (url.contains("itunes.apple.com/search")) {
                buildResponse(req, 200, searchJson, "application/json")
            } else {
                buildResponse(req, 200, fakeJpeg, "image/jpeg")
            }
            call
        }

        val enricher = CoverArtEnricher(
            context = context,
            okHttpClient = okHttp,
            libraryDao = libraryDao,
            throttleMs = 0L,
        )

        val track = Track(
            id = "track_1",
            filePath = "/music/song.mp3",
            title = "Midnight",
            artist = "Coldplay",
            album = "Ghost Stories",
        )

        val firstPath = enricher.fetchCoverArt(track)
        assertThat(firstPath).isNotNull()
        assertThat(File(firstPath!!).exists()).isTrue()
        assertThat(File(coversDir, "track_1.jpg").exists()).isTrue()
        assertThat(requestedUrls).hasSize(2)
        assertThat(requestedUrls[1]).contains("600x600bb.jpg")

        // Second lookup must hit disk cache without making any HTTP calls
        val secondPath = enricher.fetchCoverArt(track)
        assertThat(secondPath).isEqualTo(firstPath)
        assertThat(requestedUrls).hasSize(2)
    }

    @Test
    fun `fetchCoverArt writes none sentinel on miss and avoids repeating failed query`() = runTest {
        val libraryDao = mockk<LibraryDao>(relaxed = true)
        val okHttp = mockk<OkHttpClient>()
        var callCount = 0

        every { okHttp.newCall(any()) } answers {
            val req = firstArg<Request>()
            callCount++
            val call = mockk<Call>()
            every { call.execute() } returns buildResponse(
                req,
                200,
                """{"resultCount":0,"results":[]}""".toByteArray(),
                "application/json",
            )
            call
        }

        val enricher = CoverArtEnricher(
            context = context,
            okHttpClient = okHttp,
            libraryDao = libraryDao,
            throttleMs = 0L,
        )

        val track = Track(
            id = "miss_track",
            filePath = "/music/obscure.mp3",
            title = "Obscure Track",
            artist = "Local Recording",
            album = "Unknown",
        )

        val result1 = enricher.fetchCoverArt(track)
        assertThat(result1).isNull()
        assertThat(File(coversDir, "miss_track.none").exists()).isTrue()
        val callsAfterMiss = callCount
        assertThat(callsAfterMiss).isGreaterThan(0)

        // Second call must short-circuit via .none sentinel with zero HTTP calls
        val result2 = enricher.fetchCoverArt(track)
        assertThat(result2).isNull()
        assertThat(callCount).isEqualTo(callsAfterMiss)
    }

    @Test
    fun `enrichMissingCovers flushes in batches of 10 and updates LibraryDao`() = runTest {
        val libraryDao = mockk<LibraryDao>(relaxed = true)
        val okHttp = mockk<OkHttpClient>()
        val fakePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

        every { okHttp.newCall(any()) } answers {
            val req = firstArg<Request>()
            val url = req.url.toString()
            val call = mockk<Call>()
            every { call.execute() } returns if (url.contains("itunes.apple.com/search")) {
                buildResponse(
                    req,
                    200,
                    """{"results":[{"artworkUrl100":"https://example.com/100x100bb.png"}]}""".toByteArray(),
                    "application/json",
                )
            } else {
                buildResponse(req, 200, fakePng, "image/png")
            }
            call
        }

        val enricher = CoverArtEnricher(
            context = context,
            okHttpClient = okHttp,
            libraryDao = libraryDao,
            throttleMs = 0L,
        )

        val tracks = (1..12).map { i ->
            Track(
                id = "t_$i",
                filePath = "/music/$i.mp3",
                title = "Song $i",
                artist = "Artist $i",
                album = "Album",
            )
        }

        val batchSizes = mutableListOf<Int>()
        val resolved = enricher.enrichMissingCovers(tracks) { batch ->
            batchSizes.add(batch.size)
        }

        assertThat(resolved).hasSize(12)
        assertThat(batchSizes).containsExactly(10, 2).inOrder()
        assertThat(File(coversDir, "t_1.png").exists()).isTrue()
        coVerify(exactly = 12) { libraryDao.updateCoverArt(any(), any()) }
    }

    @Test
    fun `fetchCoverArt does not fall back to title-only or accept mismatched artist when artist is known`() = runTest {
        val libraryDao = mockk<LibraryDao>(relaxed = true)
        val okHttp = mockk<OkHttpClient>()
        val requestedUrls = mutableListOf<String>()

        every { okHttp.newCall(any()) } answers {
            val req = firstArg<Request>()
            requestedUrls.add(req.url.toString())
            val call = mockk<Call>()
            every { call.execute() } returns buildResponse(
                req,
                200,
                """{"resultCount":1,"results":[{"artistName":"Unrelated Pop Star","artworkUrl100":"https://example.com/wrong_100x100bb.jpg"}]}""".toByteArray(),
                "application/json",
            )
            call
        }

        val enricher = CoverArtEnricher(
            context = context,
            okHttpClient = okHttp,
            libraryDao = libraryDao,
            throttleMs = 0L,
        )
        val track = Track(
            id = "synth_track",
            filePath = "/music/01_Midnight_Test_Tone.mp3",
            title = "Midnight Test Tone",
            artist = "Coda Synth",
            album = "Emulator Sessions",
        )

        val result = enricher.fetchCoverArt(track)
        assertThat(result).isNull()
        assertThat(requestedUrls).hasSize(1)
        assertThat(requestedUrls.single()).contains("Coda+Synth")
    }
}
