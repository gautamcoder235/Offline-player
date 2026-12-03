package com.coda.player.core.online

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import com.coda.player.core.database.dao.AppStateKvDao
import com.coda.player.core.model.DownloadStatus
import com.coda.player.core.model.DownloadTaskState
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
class DownloaderRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun buildMinimalValidMp3Bytes(): ByteArray {
        // 4 valid MPEG-1 Layer 3 128kbps 44.1kHz frames (417 bytes each) so jaudiotagger reads & tags it cleanly
        val frame = ByteArray(417)
        frame[0] = 0xFF.toByte()
        frame[1] = 0xFB.toByte()
        frame[2] = 0x90.toByte()
        frame[3] = 0x00.toByte()
        return frame + frame + frame + frame
    }

    private fun buildMinimalPngBytes(): ByteArray {
        return byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D,
        )
    }

    private fun createRepo(
        streamSource: YouTubeStreamSource,
        okHttpClient: okhttp3.OkHttpClient,
        scheduler: DownloadWorkScheduler = object : DownloadWorkScheduler {
            override fun enqueue(taskId: String, inputUrlOrQuery: String, downloadDirUri: String?) {}
            override fun cancelAll() {}
        },
    ): DownloaderRepository {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val kvDao = mockk<AppStateKvDao>(relaxed = true)
        coEvery { kvDao.getValue(any()) } returns null
        val searchRepo = OnlineSearchRepository(okHttpClient, streamSource)
        val spotifyParser = SpotifyLinkParser(okHttpClient)
        val storage = AndroidDownloadStorage(context)
        val tagWriter = AudioTagWriter()
        return DownloaderRepository(
            okHttpClient = okHttpClient,
            onlineSearchRepository = searchRepo,
            spotifyLinkParser = spotifyParser,
            storage = storage,
            tagWriter = tagWriter,
            workScheduler = scheduler,
            appStateKvDao = kvDao,
        )
    }

    @Test
    fun executeTask_downloadsTagsAudioAndCoverArtViaJaudiotagger() = runTest {
        val outDir = tempFolder.newFolder("downloads")
        val mp3Bytes = buildMinimalValidMp3Bytes()
        val pngBytes = buildMinimalPngBytes()

        val client = fakeOkHttpClient { req ->
            val url = req.url.toString()
            when {
                url.contains("itunes.apple.com") -> textResponse(
                    req,
                    body = """
                    {
                      "resultCount": 1,
                      "results": [{
                        "trackId": 99,
                        "trackName": "Instant Crush",
                        "artistName": "Daft Punk",
                        "collectionName": "Random Access Memories",
                        "artworkUrl100": "https://cdn.example.com/100x100bb.jpg"
                      }]
                    }
                    """.trimIndent(),
                )
                url.contains("cdn.example.com/600x600bb.jpg") ->
                    bytesResponse(req, bytes = pngBytes, contentType = "image/png")
                url.contains("media.example.com/stream.mp3") ->
                    bytesResponse(req, bytes = mp3Bytes, contentType = "audio/mpeg")
                else -> textResponse(req, code = 404, body = "")
            }
        }

        val streamSource = mockk<YouTubeStreamSource>()
        coEvery { streamSource.resolveBestAudioStream(any(), true) } returns ResolvedAudioStream(
            url = "https://media.example.com/stream.mp3",
            formatSuffix = "mp3",
            mimeType = "audio/mpeg",
            bitrateKbps = 320,
        )

        val repo = createRepo(streamSource, client)
        val eventsDeferred = async { repo.completedDownloads.take(2).toList() }

        val taskId = repo.enqueueDownload("Daft Punk - Instant Crush", outDir.absolutePath)
        val finalState = repo.executeTask(taskId, "Daft Punk - Instant Crush", outDir.absolutePath)

        assertThat(finalState.status).isEqualTo(DownloadStatus.COMPLETED)
        assertThat(finalState.progressPercent).isEqualTo(100)

        val outputFile = File(finalState.outputFilePath!!)
        assertThat(outputFile.exists()).isTrue()

        // Verify jaudiotagger embedded ID3 tags & artwork
        val tagged = AudioFileIO.read(outputFile)
        assertThat(tagged.tag.getFirst(FieldKey.TITLE)).isEqualTo("Instant Crush")
        assertThat(tagged.tag.getFirst(FieldKey.ARTIST)).isEqualTo("Daft Punk")
        assertThat(tagged.tag.getFirst(FieldKey.ALBUM)).isEqualTo("Random Access Memories")
        assertThat(tagged.tag.firstArtwork.binaryData).isEqualTo(pngBytes)

        val events = eventsDeferred.await()
        assertThat(events[0]).isInstanceOf(DownloadCompletionEvent.TrackCompleted::class.java)
        val trackDone = events[0] as DownloadCompletionEvent.TrackCompleted
        assertThat(trackDone.alreadyExisted).isFalse()
        assertThat(events[1]).isInstanceOf(DownloadCompletionEvent.BatchCompleted::class.java)
    }

    @Test
    fun executeTask_skipsExistingFileOver500KbAndEmitsCollectionPlaylist() = runTest {
        val outDir = tempFolder.newFolder("downloads_skip")
        val existingFile = File(outDir, "Kavinsky - Nightcall.m4a")
        existingFile.writeBytes(ByteArray(500_001) { 1 })

        val embedHtml = """
            <html><body><script id="__NEXT_DATA__" type="application/json">
            {
              "props": {"pageProps": {"state": {"data": {"entity": {
                "name": "Drive OST",
                "trackList": [
                  {"title": "Nightcall", "subtitle": "Kavinsky", "duration": 258000}
                ]
              }}}}}
            }
            </script></body></html>
        """.trimIndent()

        val client = fakeOkHttpClient { req ->
            when {
                req.url.encodedPath.startsWith("/embed/album/") ->
                    textResponse(req, body = embedHtml, contentType = "text/html")
                req.url.host == "itunes.apple.com" ->
                    textResponse(req, body = """{"resultCount":0,"results":[]}""")
                else -> textResponse(req, code = 404, body = "")
            }
        }
        val streamSource = mockk<YouTubeStreamSource>() // Must NOT be called since file > 500KB exists!
        val repo = createRepo(streamSource, client)

        val eventsDeferred = async { repo.completedDownloads.take(2).toList() }
        val url = "https://open.spotify.com/album/4yP0hdKOZPNshxUOjY0cZj"
        val taskId = repo.enqueueDownload(url, outDir.absolutePath)
        val result = repo.executeTask(taskId, url, outDir.absolutePath)

        assertThat(result.status).isEqualTo(DownloadStatus.COMPLETED)
        assertThat(result.isCollection).isTrue()
        assertThat(result.playlistName).isEqualTo("Drive OST")
        assertThat(result.outputFilePath).isEqualTo(existingFile.absolutePath)

        val events = eventsDeferred.await()
        val trackDone = events[0] as DownloadCompletionEvent.TrackCompleted
        assertThat(trackDone.alreadyExisted).isTrue()
        val batchDone = events[1] as DownloadCompletionEvent.BatchCompleted
        assertThat(batchDone.isCollection).isTrue()
        assertThat(batchDone.playlistName).isEqualTo("Drive OST")
        assertThat(batchDone.outputUrisOrPaths).containsExactly(existingFile.absolutePath)
    }

    @Test
    fun cancelAllAndRetryTask_updatesQueueAndReEnqueues() = runTest {
        val enqueued = mutableListOf<String>()
        var cancelled = false
        val scheduler = object : DownloadWorkScheduler {
            override fun enqueue(taskId: String, inputUrlOrQuery: String, downloadDirUri: String?) {
                enqueued.add(taskId)
            }

            override fun cancelAll() {
                cancelled = true
            }
        }
        val repo = createRepo(mockk(), fakeOkHttpClient { error("unused") }, scheduler)

        val taskId = repo.enqueueDownload("Some Query", null)
        assertThat(repo.downloadQueue.first().single().status).isEqualTo(DownloadStatus.QUEUED)

        repo.cancelAll()
        assertThat(cancelled).isTrue()
        assertThat(repo.downloadQueue.first().single().status).isEqualTo(DownloadStatus.CANCELLED)

        repo.retryTask(taskId)
        assertThat(repo.downloadQueue.first().single().status).isEqualTo(DownloadStatus.QUEUED)
        assertThat(enqueued).containsExactly(taskId, taskId)
    }

    @Test
    fun normalizeAudioMimeType_stripsCodecParametersAndDefaultsCleanly() {
        assertThat(
            DownloaderRepository.normalizeAudioMimeType("m4a", """audio/mp4; codecs="mp4a.40.2""""),
        ).isEqualTo("audio/mp4")
        assertThat(
            DownloaderRepository.normalizeAudioMimeType("webm", "audio/webm; codecs=\"opus\""),
        ).isEqualTo("audio/webm")
        assertThat(
            DownloaderRepository.normalizeAudioMimeType("mp3", "; codecs=\"mp3\""),
        ).isEqualTo("audio/mpeg")
        assertThat(
            AndroidDownloadStorage.sanitizeMimeType("AUDIO/MP4; codecs=mp4a"),
        ).isEqualTo("audio/mp4")
    }

    @Test
    fun restorePersistedQueue_restoresDownloadDirUriForRetryAndMergesWithNewEnqueue() = runTest {
        val persistedTasks = listOf(
            DownloadTaskState(
                id = "old-1",
                queryOrUrl = "Old Song",
                title = "Old Song",
                status = DownloadStatus.FAILED,
                errorMessage = "Network lost",
            ),
        )
        val persistedDirs = mapOf("old-1" to "content://com.android.externalstorage.documents/tree/primary%3AMusic")
        val kvDao = mockk<AppStateKvDao>(relaxed = true)
        coEvery { kvDao.getValue("downloader_queue_v1") } returns Json.encodeToString(persistedTasks)
        coEvery { kvDao.getValue("downloader_task_dirs_v1") } returns Json.encodeToString(persistedDirs)

        val retriedArgs = mutableListOf<Triple<String, String, String?>>()
        val scheduler = object : DownloadWorkScheduler {
            override fun enqueue(taskId: String, inputUrlOrQuery: String, downloadDirUri: String?) {
                retriedArgs.add(Triple(taskId, inputUrlOrQuery, downloadDirUri))
            }

            override fun cancelAll() {}
        }

        val context = ApplicationProvider.getApplicationContext<Context>()
        val client = fakeOkHttpClient { error("unused") }
        val repo = DownloaderRepository(
            okHttpClient = client,
            onlineSearchRepository = OnlineSearchRepository(client, mockk()),
            spotifyLinkParser = SpotifyLinkParser(client),
            storage = AndroidDownloadStorage(context),
            tagWriter = AudioTagWriter(),
            workScheduler = scheduler,
            appStateKvDao = kvDao,
        )

        // Enqueue immediately before/around restore completes and ensure old task is preserved
        val newId = repo.enqueueDownload("New Song", "/tmp/new")
        repo.awaitRestored()

        val queueIds = repo.downloadQueue.value.map { it.id }
        assertThat(queueIds).containsExactly("old-1", newId).inOrder()

        repo.retryTask("old-1")
        val retryCall = retriedArgs.last { it.first == "old-1" }
        assertThat(retryCall.third).isEqualTo("content://com.android.externalstorage.documents/tree/primary%3AMusic")
    }

    @Test
    fun writeTaggedAudio_safFallsBackToWriteModeWhenWtRejected() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val spyContext = spyk(context)
        val resolver = mockk<ContentResolver>(relaxed = true)
        every { spyContext.contentResolver } returns resolver

        val treeUri = Uri.parse("content://com.example.provider/tree/music")
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, "music/test.m4a")
        fun buildCursor(projection: Array<out String>?, row: Map<String, Any?>): android.database.MatrixCursor {
            val cols = projection?.map { it } ?: row.keys.toList()
            return android.database.MatrixCursor(cols.toTypedArray()).apply {
                addRow(cols.map { row[it] }.toTypedArray())
            }
        }
        val childRow = mapOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID to "music/test.m4a",
            DocumentsContract.Document.COLUMN_DISPLAY_NAME to "test.m4a",
            DocumentsContract.Document.COLUMN_MIME_TYPE to "audio/mp4",
        )
        val selfRow = mapOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID to "music",
            DocumentsContract.Document.COLUMN_DISPLAY_NAME to "music",
            DocumentsContract.Document.COLUMN_MIME_TYPE to DocumentsContract.Document.MIME_TYPE_DIR,
        )
        every { resolver.query(any(), any(), any(), any(), any()) } answers {
            val u = Uri.decode(firstArg<Uri>().toString())
            val proj = secondArg<Array<out String>?>()
            when {
                u.contains("/children") -> buildCursor(proj, childRow)
                u.contains("test.m4a") -> buildCursor(proj, childRow)
                else -> buildCursor(proj, selfRow)
            }
        }

        val outBytes = ByteArrayOutputStream()
        every { resolver.openOutputStream(docUri, "wt") } throws IllegalArgumentException("Unsupported mode wt")
        every { resolver.openOutputStream(docUri, "w") } returns outBytes

        val tempFile = tempFolder.newFile("payload.m4a").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4))
        }
        val storage = AndroidDownloadStorage(spyContext)
        val savedUri = storage.writeTaggedAudio(
            downloadDirUri = treeUri.toString(),
            fileName = "test.m4a",
            mimeType = "audio/mp4; codecs=\"mp4a.40.2\"",
            tempFile = tempFile,
        )

        assertThat(savedUri).isEqualTo(docUri.toString())
        assertThat(outBytes.toByteArray()).isEqualTo(byteArrayOf(1, 2, 3, 4))
    }

    @Test
    fun executeTask_downloadsMultiChunkPartialContentAccurately() = runTest {
        val outDir = tempFolder.newFolder("downloads_chunked")
        val totalSize = (1_200_000)
        val fullPayload = ByteArray(totalSize) { idx -> ((idx * 31 + 7) and 0xFF).toByte() }
        val rangeHeaders = java.util.Collections.synchronizedList(mutableListOf<String>())

        val client = fakeOkHttpClient { req ->
            val url = req.url.toString()
            when {
                url.contains("itunes.apple.com") -> textResponse(
                    req,
                    body = """{"resultCount":0,"results":[]}""",
                )
                url.contains("cdn.example.com/chunked.m4a") -> {
                    val rangeHeader = req.header("Range")
                    if (rangeHeader != null) {
                        rangeHeaders.add(rangeHeader)
                        val match = Regex("""bytes=(\d+)-(\d+)""").find(rangeHeader)
                        val start = match!!.groupValues[1].toInt()
                        val end = minOf(totalSize - 1, match.groupValues[2].toInt())
                        val slice = fullPayload.copyOfRange(start, end + 1)
                        bytesResponse(req, code = 206, bytes = slice, contentType = "audio/mp4")
                            .newBuilder()
                            .message("Partial Content")
                            .header("Content-Range", "bytes $start-$end/$totalSize")
                            .build()
                    } else {
                        bytesResponse(req, bytes = fullPayload, contentType = "audio/mp4")
                    }
                }
                else -> textResponse(req, code = 404, body = "")
            }
        }

        val streamSource = mockk<YouTubeStreamSource>()
        coEvery { streamSource.resolveBestAudioStream(any(), true) } returns ResolvedAudioStream(
            url = "https://cdn.example.com/chunked.m4a",
            formatSuffix = "m4a",
            mimeType = "audio/mp4",
            bitrateKbps = 128,
        )

        val repo = createRepo(streamSource, client)
        val taskId = repo.enqueueDownload("Chunked Test Artist - Parallel Song", outDir.absolutePath)
        val result = repo.executeTask(taskId, "Chunked Test Artist - Parallel Song", outDir.absolutePath)

        assertThat(result.status).isEqualTo(DownloadStatus.COMPLETED)
        assertThat(result.progressPercent).isEqualTo(100)
        // 1.2 MB requires 3 chunks at 512 KB chunk size
        assertThat(rangeHeaders.size).isEqualTo(3)
        val savedBytes = File(result.outputFilePath!!).readBytes()
        assertThat(savedBytes).isEqualTo(fullPayload)
    }

    @Test
    fun executeTask_fallsBackToPlainGetWhenRangeReturns416() = runTest {
        val outDir = tempFolder.newFolder("downloads_416")
        val payload = buildMinimalValidMp3Bytes()

        val client = fakeOkHttpClient { req ->
            val url = req.url.toString()
            when {
                url.contains("itunes.apple.com") -> textResponse(
                    req,
                    body = """{"resultCount":0,"results":[]}""",
                )
                url.contains("cdn.example.com/fallback.mp3") -> {
                    if (req.header("Range") != null) {
                        textResponse(req, code = 416, body = "")
                    } else {
                        bytesResponse(req, bytes = payload, contentType = "audio/mpeg")
                    }
                }
                else -> textResponse(req, code = 404, body = "")
            }
        }

        val streamSource = mockk<YouTubeStreamSource>()
        coEvery { streamSource.resolveBestAudioStream(any(), true) } returns ResolvedAudioStream(
            url = "https://cdn.example.com/fallback.mp3",
            formatSuffix = "mp3",
            mimeType = "audio/mpeg",
            bitrateKbps = 128,
        )

        val repo = createRepo(streamSource, client)
        val taskId = repo.enqueueDownload("Fallback Artist - Fallback Track", outDir.absolutePath)
        val result = repo.executeTask(taskId, "Fallback Artist - Fallback Track", outDir.absolutePath)

        assertThat(result.status).isEqualTo(DownloadStatus.COMPLETED)
        val tagged = AudioFileIO.read(File(result.outputFilePath!!))
        assertThat(tagged.tag.getFirst(FieldKey.TITLE)).isEqualTo("Fallback Track")
    }

    @Test
    fun executeTask_spotifyPlaylistFetchesPerTrackArtworkInsteadOfPlaylistCover() = runTest {
        val outDir = tempFolder.newFolder("downloads_playlist_art")
        val mp3Bytes = buildMinimalValidMp3Bytes()
        val kavinskyArt = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x11, 0x22)
        val m83Art = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x33, 0x44)
        val playlistArt = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x77, 0x88.toByte())

        val embedHtml = """
            <html><body><script id="__NEXT_DATA__" type="application/json">
            {
              "props": {"pageProps": {"state": {"data": {"entity": {
                "name": "Night Mix",
                "coverArt": {"sources": [{"url": "https://cdn.example.com/playlist-cover.png"}]},
                "trackList": [
                  {"title": "Nightcall", "subtitle": "Kavinsky", "duration": 258000},
                  {"title": "Midnight City", "subtitle": "M83", "duration": 243000}
                ]
              }}}}}
            }
            </script></body></html>
        """.trimIndent()

        val client = fakeOkHttpClient { req ->
            val url = req.url.toString()
            val term = req.url.queryParameter("term").orEmpty().lowercase()
            when {
                req.url.encodedPath.startsWith("/embed/playlist/") ->
                    textResponse(req, body = embedHtml, contentType = "text/html")
                req.url.host == "itunes.apple.com" && term.contains("nightcall") -> textResponse(
                    req,
                    body = """
                    {"resultCount":1,"results":[{
                      "trackId": 1,
                      "trackName": "Nightcall",
                      "artistName": "Kavinsky",
                      "collectionName": "OutRun",
                      "artworkUrl100": "https://cdn.example.com/kavinsky-100x100bb.png"
                    }]}
                    """.trimIndent(),
                )
                req.url.host == "itunes.apple.com" && term.contains("midnight city") -> textResponse(
                    req,
                    body = """
                    {"resultCount":1,"results":[{
                      "trackId": 2,
                      "trackName": "Midnight City",
                      "artistName": "M83",
                      "collectionName": "Hurry Up, We're Dreaming",
                      "artworkUrl100": "https://cdn.example.com/m83-100x100bb.png"
                    }]}
                    """.trimIndent(),
                )
                url.contains("kavinsky-600x600bb.png") ->
                    bytesResponse(req, bytes = kavinskyArt, contentType = "image/png")
                url.contains("m83-600x600bb.png") ->
                    bytesResponse(req, bytes = m83Art, contentType = "image/png")
                url.contains("playlist-cover.png") ->
                    bytesResponse(req, bytes = playlistArt, contentType = "image/png")
                url.contains("media.example.com/") ->
                    bytesResponse(req, bytes = mp3Bytes, contentType = "audio/mpeg")
                else -> textResponse(req, code = 404, body = "")
            }
        }

        val streamSource = mockk<YouTubeStreamSource>()
        coEvery { streamSource.resolveBestAudioStream(any(), true) } returns ResolvedAudioStream(
            url = "https://media.example.com/song.mp3",
            formatSuffix = "mp3",
            mimeType = "audio/mpeg",
            bitrateKbps = 192,
        )

        val repo = createRepo(streamSource, client)
        val url = "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"
        val taskId = repo.enqueueDownload(url, outDir.absolutePath)
        val finalState = repo.executeTask(taskId, url, outDir.absolutePath)

        assertThat(finalState.status).isEqualTo(DownloadStatus.COMPLETED)
        val nightcallTags = AudioFileIO.read(File(outDir, "Kavinsky - Nightcall.mp3"))
        val midnightTags = AudioFileIO.read(File(outDir, "M83 - Midnight City.mp3"))

        assertThat(nightcallTags.tag.getFirst(FieldKey.ALBUM)).isEqualTo("OutRun")
        assertThat(nightcallTags.tag.firstArtwork.binaryData).isEqualTo(kavinskyArt)

        assertThat(midnightTags.tag.getFirst(FieldKey.ALBUM)).isEqualTo("Hurry Up, We're Dreaming")
        assertThat(midnightTags.tag.firstArtwork.binaryData).isEqualTo(m83Art)
    }
}
