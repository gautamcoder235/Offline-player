package com.coda.player.core.library

import android.app.RecoverableSecurityException
import android.app.RemoteAction
import android.content.ContentResolver
import android.content.Context
import android.content.IntentSender
import android.database.MatrixCursor
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.coda.player.core.database.CodaDatabase
import com.coda.player.core.database.SettingsRepository
import com.coda.player.core.database.entity.TrackEntity
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LibraryScannerAndMetadataTest {

    private lateinit var context: Context
    private lateinit var db: CodaDatabase
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var metadataExtractor: MetadataExtractor
    private lateinit var scanner: LibraryScanner
    private lateinit var tempRoot: File
    private lateinit var dsScope: CoroutineScope

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CodaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        tempRoot = File(context.cacheDir, "lib_test_${System.nanoTime()}").apply { mkdirs() }
        dsScope = CoroutineScope(SupervisorJob())
        dataStore = PreferenceDataStoreFactory.create(
            scope = dsScope,
            produceFile = { File(tempRoot, "settings.preferences_pb") },
        )
        settingsRepository = SettingsRepository(dataStore)
        metadataExtractor = MetadataExtractor(context)
        scanner = LibraryScanner(
            context = context,
            settingsRepository = settingsRepository,
            libraryDao = db.libraryDao(),
            metadataExtractor = metadataExtractor,
        )
    }

    @After
    fun tearDown() {
        db.close()
        dsScope.cancel()
        tempRoot.deleteRecursively()
        File(context.filesDir, "library_cache.json").delete()
        File(context.filesDir, "covers").deleteRecursively()
    }

    @Test
    fun `parseFilenameFallback strips leading track numbers and splits Artist - Title`() {
        assertThat(MetadataExtractor.parseFilenameFallback("04 - Artist Name - Song Title"))
            .isEqualTo("Artist Name" to "Song Title")
        assertThat(MetadataExtractor.parseFilenameFallback("04. Song Title"))
            .isEqualTo("Unknown Artist" to "Song Title")
        assertThat(MetadataExtractor.parseFilenameFallback("24K Magic"))
            .isEqualTo("Unknown Artist" to "24K Magic")
        assertThat(MetadataExtractor.parseFilenameFallback("7 Years"))
            .isEqualTo("Unknown Artist" to "7 Years")
    }

    @Test
    fun `matchesAlbumFolderGuard enforces album name inside parent folder`() {
        assertThat(MetadataExtractor.matchesAlbumFolderGuard("Random Access Memories", "Random Access Memories")).isTrue()
        assertThat(MetadataExtractor.matchesAlbumFolderGuard("Daft Punk - Random Access Memories (2013)", "Random Access Memories")).isTrue()
        assertThat(MetadataExtractor.matchesAlbumFolderGuard("Downloads", "Random Access Memories")).isFalse()
        assertThat(MetadataExtractor.matchesAlbumFolderGuard("Downloads", "")).isFalse()
    }

    @Test
    fun `extractFromFile discovers adjacent lrc and handles corrupt audio gracefully`() {
        val albumDir = File(tempRoot, "Midnight Album").apply { mkdirs() }
        val corruptMp3 = File(albumDir, "03 - Daft Punk - Giorgio.mp3").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4, 5))
        }
        File(albumDir, "03 - Daft Punk - Giorgio.lrc").writeText("[00:01.00]My name is Giovanni Giorgio")

        val extracted = metadataExtractor.extractFromFile(corruptMp3)
        assertThat(extracted).isNotNull()
        assertThat(extracted!!.artist).isEqualTo("Daft Punk")
        assertThat(extracted.title).isEqualTo("Giorgio")
        assertThat(extracted.album).isEqualTo("Offline Music")
        assertThat(extracted.lyrics).contains("Giovanni Giorgio")
        assertThat(extracted.fileFormat).isEqualTo("mp3")
    }

    @Test
    fun `scanner uses delta cache filters extensions and prunes only active roots`() = runTest {
        val activeDir = File(tempRoot, "active_music").apply { mkdirs() }
        val inactiveDir = File(tempRoot, "external_sd").apply { mkdirs() }

        val trackA = File(activeDir, "01 - Artist One - Song One.mp3").apply { writeBytes(ByteArray(64) { 1 }) }
        val trackB = File(activeDir, "02 - Artist Two - Song Two.flac").apply { writeBytes(ByteArray(64) { 2 }) }
        File(activeDir, "ignored.wma").writeBytes(ByteArray(32))
        File(activeDir, "notes.txt").writeText("ignored")

        // Seed a track from an inactive root (not in directoriesOverride) to verify it is NOT pruned
        val inactiveTrack = File(inactiveDir, "kept.mp3")
        db.libraryDao().upsertTracks(
            listOf(
                TrackEntity(
                    id = deterministicId(inactiveTrack.absolutePath),
                    filePath = inactiveTrack.absolutePath,
                    title = "Kept",
                    artist = "External",
                    album = "SD",
                    durationSec = 100.0,
                    durationStr = "1:40",
                    sizeBytes = 50L,
                    streamUrl = inactiveTrack.absolutePath,
                    dateAdded = 1000L,
                ),
            ),
        )

        settingsRepository.addMusicDirectory(activeDir.absolutePath)

        // First scan extracts both active files and skips wma/txt
        val firstScan = scanner.scanLibrary(includeMediaStore = false)
        assertThat(firstScan.addedOrUpdatedCount).isEqualTo(2)
        assertThat(firstScan.prunedCount).isEqualTo(0)
        assertThat(firstScan.tracks.map { it.title }).containsExactly("Kept", "Song One", "Song Two")

        // Second scan with unchanged mtime & size hits delta cache (0 re-extractions)
        val secondScan = scanner.scanLibrary(includeMediaStore = false)
        assertThat(secondScan.addedOrUpdatedCount).isEqualTo(0)
        assertThat(secondScan.prunedCount).isEqualTo(0)

        // Delete trackB inside activeDir and modify trackA -> trackB pruned, trackA re-extracted, inactiveTrack preserved
        trackB.delete()
        trackA.writeBytes(ByteArray(128) { 9 })
        trackA.setLastModified(System.currentTimeMillis() + 5000L)

        val thirdScan = scanner.scanLibrary(includeMediaStore = false)
        assertThat(thirdScan.addedOrUpdatedCount).isEqualTo(1)
        assertThat(thirdScan.prunedCount).isEqualTo(1)
        assertThat(thirdScan.tracks.map { it.title }).containsExactly("Kept", "Song One")
    }

    @Test
    fun `LibraryRepository removeMusicDirectory prunes folder tracks immediately and deleteTrackFiles handles RecoverableSecurityException`() = runTest {
        val dir1 = File(tempRoot, "folder1").apply { mkdirs() }
        val dir2 = File(tempRoot, "folder2").apply { mkdirs() }
        val f1 = File(dir1, "Artist A - Track A.mp3").apply { writeBytes(ByteArray(32)) }
        val f2 = File(dir2, "Artist B - Track B.mp3").apply { writeBytes(ByteArray(32)) }

        settingsRepository.addMusicDirectory(dir1.absolutePath)
        settingsRepository.addMusicDirectory(dir2.absolutePath)

        val repoScope = CoroutineScope(SupervisorJob())
        val repo = LibraryRepository(
            context = context,
            libraryDao = db.libraryDao(),
            likedTracksDao = db.likedTracksDao(),
            settingsRepository = settingsRepository,
            libraryScanner = scanner,
            metadataExtractor = metadataExtractor,
            tagEditor = TagEditor(context, metadataExtractor),
            coverArtEnricher = CoverArtEnricher(context, OkHttpClient(), db.libraryDao(), throttleMs = 0L),
            scope = repoScope,
        )

        val scanned = repo.scanLibrary(includeMediaStore = false, enrichCovers = false)
        assertThat(scanned).hasSize(2)

        // Remove folder1 -> f1 pruned immediately, f2 remains
        repo.removeMusicDirectory(Uri.fromFile(dir1))
        assertThat(repo.tracks.value.map { it.title }).containsExactly("Track B")

        // Delete f2 permanently from disk
        val f2Id = repo.tracks.value.first().id
        val delResult = repo.deleteTrackFiles(listOf(f2Id))
        assertThat(delResult).isInstanceOf(DeleteFilesResult.Success::class.java)
        assertThat(f2.exists()).isFalse()
        assertThat(repo.tracks.value).isEmpty()

        // Verify RecoverableSecurityException surfaces IntentSender for MediaStore URIs
        val mediaUri = Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, "999")
        val mediaTrackId = deterministicId(mediaUri.toString())
        db.libraryDao().upsertTracks(
            listOf(
                TrackEntity(
                    id = mediaTrackId,
                    filePath = mediaUri.toString(),
                    title = "Protected",
                    artist = "Artist",
                    album = "Album",
                    durationSec = 100.0,
                    durationStr = "1:40",
                    sizeBytes = 100L,
                    streamUrl = mediaUri.toString(),
                    dateAdded = 1000L,
                ),
            ),
        )

        val spyContext = spyk(context)
        val mockResolver = mockk<ContentResolver>()
        every { spyContext.contentResolver } returns mockResolver
        every { spyContext.filesDir } returns context.filesDir
        val mockIntentSender = mockk<IntentSender>()
        val mockPendingIntent = mockk<android.app.PendingIntent> {
            every { intentSender } returns mockIntentSender
        }
        val mockRemoteAction = mockk<RemoteAction> {
            every { actionIntent } returns mockPendingIntent
        }
        every { mockResolver.delete(mediaUri, null, null) } throws RecoverableSecurityException(
            SecurityException("Scoped storage"),
            "Confirm delete",
            mockRemoteAction,
        )

        val spyRepo = LibraryRepository(
            context = spyContext,
            libraryDao = db.libraryDao(),
            likedTracksDao = db.likedTracksDao(),
            settingsRepository = settingsRepository,
            libraryScanner = scanner,
            metadataExtractor = metadataExtractor,
            tagEditor = TagEditor(spyContext, metadataExtractor),
            coverArtEnricher = CoverArtEnricher(spyContext, OkHttpClient(), db.libraryDao(), throttleMs = 0L),
            scope = repoScope,
        )

        val consentResult = spyRepo.deleteTrackFiles(listOf(mediaTrackId))
        assertThat(consentResult).isInstanceOf(DeleteFilesResult.RequiresUserConsent::class.java)
        val requiresConsent = consentResult as DeleteFilesResult.RequiresUserConsent
        assertThat(requiresConsent.intentSender).isSameInstanceAs(mockIntentSender)
        assertThat(requiresConsent.pendingTrackIds).containsExactly(mediaTrackId)

        repoScope.cancel()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `MediaLibraryObserver debounces rapid changes for 900ms`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(dispatcher)
        var scanCount = 0
        val observer = MediaLibraryObserver(
            context = context,
            scope = scope,
            debounceMs = 900L,
            onMediaChanged = { scanCount++ },
        )

        observer.contentObserver.onChange(false)
        advanceTimeBy(400L)
        runCurrent()
        assertThat(scanCount).isEqualTo(0)

        // Another burst resets the 900ms window
        observer.contentObserver.onChange(false)
        advanceTimeBy(800L)
        runCurrent()
        assertThat(scanCount).isEqualTo(0)

        advanceTimeBy(150L)
        runCurrent()
        assertThat(scanCount).isEqualTo(1)

        scope.cancel()
    }

    @Test
    fun `extractFromFile strips trailing null bytes and control chars from WAV RIFF INFO tags`() {
        assertThat(MetadataExtractor.sanitizeTagValue("Neon Pulse Wave\u0000\u0001 ")).isEqualTo("Neon Pulse Wave")
        assertThat(MetadataExtractor.sanitizeTagValue("\u0000\u0000")).isNull()
        assertThat(MetadataExtractor.sanitizeTagValue("Line1\nLine2\u0000", preserveNewlines = true))
            .isEqualTo("Line1\nLine2")

        // Build a minimal valid PCM WAV with a RIFF LIST/INFO chunk containing \u0000-padded strings
        fun fourCc(s: String) = s.toByteArray(Charsets.US_ASCII)
        fun leInt(v: Int) = byteArrayOf(
            (v and 0xFF).toByte(),
            ((v ushr 8) and 0xFF).toByte(),
            ((v ushr 16) and 0xFF).toByte(),
            ((v ushr 24) and 0xFF).toByte(),
        )
        fun leShort(v: Int) = byteArrayOf(
            (v and 0xFF).toByte(),
            ((v ushr 8) and 0xFF).toByte(),
        )
        fun infoSubChunk(id: String, value: String): ByteArray {
            val raw = value.toByteArray(Charsets.UTF_8) + byteArrayOf(0)
            val padded = if (raw.size % 2 != 0) raw + byteArrayOf(0) else raw
            return fourCc(id) + leInt(raw.size) + padded
        }

        val fmtChunk = fourCc("fmt ") + leInt(16) +
            leShort(1) + leShort(1) + leInt(44100) + leInt(88200) + leShort(2) + leShort(16)
        val dataPayload = ByteArray(16)
        val dataChunk = fourCc("data") + leInt(dataPayload.size) + dataPayload
        val infoBody = fourCc("INFO") +
            infoSubChunk("INAM", "Neon Pulse Wave\u0000") +
            infoSubChunk("IART", "Coda Synth\u0000") +
            infoSubChunk("IPRD", "Emulator Sessions\u0000")
        val listChunk = fourCc("LIST") + leInt(infoBody.size) + infoBody
        val riffBody = fourCc("WAVE") + fmtChunk + dataChunk + listChunk
        val wavBytes = fourCc("RIFF") + leInt(riffBody.size) + riffBody

        val wavFile = File(tempRoot, "02_Neon_Pulse_Wave.wav").apply { writeBytes(wavBytes) }
        val track = metadataExtractor.extractFromFile(wavFile)
        assertThat(track).isNotNull()
        assertThat(track!!.title).isEqualTo("Neon Pulse Wave")
        assertThat(track.artist).isEqualTo("Coda Synth")
        assertThat(track.album).isEqualTo("Emulator Sessions")
        assertThat(track.title).doesNotContain("\u0000")
        assertThat(track.artist).doesNotContain("\u0000")
        assertThat(track.album).doesNotContain("\u0000")
    }

    @Test
    fun `scanner resolves SAF primary docId and deduplicates overlapping MediaStore rows`() = runTest {
        val treeUri = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3AMusic")
        val childDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, "primary:Music/Sub/overlap.mp3")
        val resolvedPaths = scanner.resolveSafLocalPaths(childDocUri)
        assertThat(resolvedPaths).contains("/storage/emulated/0/Music/Sub/overlap.mp3")

        val resolver = mockk<ContentResolver>(relaxed = true)
        val spyContext = spyk(context)
        every { spyContext.contentResolver } returns resolver
        every { spyContext.filesDir } returns context.filesDir
        every {
            spyContext.checkCallingOrSelfUriPermission(any(), any())
        } returns android.content.pm.PackageManager.PERMISSION_GRANTED

        fun buildCursor(projection: Array<out String>?, row: Map<String, Any?>): MatrixCursor {
            val cols = projection?.map { it } ?: row.keys.toList()
            return MatrixCursor(cols.toTypedArray()).apply {
                addRow(cols.map { row[it] }.toTypedArray())
            }
        }

        val treeRow = mapOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID to "primary:Music",
            DocumentsContract.Document.COLUMN_DISPLAY_NAME to "Music",
            DocumentsContract.Document.COLUMN_MIME_TYPE to DocumentsContract.Document.MIME_TYPE_DIR,
            DocumentsContract.Document.COLUMN_FLAGS to 0,
        )
        val childRow = mapOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID to "primary:Music/overlap.mp3",
            DocumentsContract.Document.COLUMN_DISPLAY_NAME to "overlap.mp3",
            DocumentsContract.Document.COLUMN_MIME_TYPE to "audio/mpeg",
            DocumentsContract.Document.COLUMN_SIZE to 4096L,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED to 1_700_000_000_000L,
            DocumentsContract.Document.COLUMN_FLAGS to 0,
        )
        val mediaRow = mapOf(
            MediaStore.Audio.Media._ID to 42L,
            MediaStore.Audio.Media.DISPLAY_NAME to "overlap.mp3",
            MediaStore.Audio.Media.DATA to "/storage/emulated/0/Music/overlap.mp3",
            MediaStore.Audio.Media.SIZE to 4096L,
            MediaStore.Audio.Media.DATE_MODIFIED to 1_700_000_000L,
            MediaStore.Audio.Media.IS_MUSIC to 1,
        )

        every { resolver.query(any(), any(), any(), any(), any()) } answers {
            val uriStr = Uri.decode(firstArg<Uri>().toString())
            val proj = secondArg<Array<out String>?>()
            when {
                uriStr.contains("/children") -> buildCursor(proj, childRow)
                uriStr.contains("overlap.mp3") -> buildCursor(proj, childRow)
                uriStr.startsWith("content://com.android.externalstorage.documents/") -> buildCursor(proj, treeRow)
                uriStr.startsWith("content://media/") -> buildCursor(proj, mediaRow)
                else -> null
            }
        }
        every { resolver.openInputStream(any()) } returns java.io.ByteArrayInputStream(ByteArray(32))

        val spyScanner = LibraryScanner(
            context = spyContext,
            settingsRepository = settingsRepository,
            libraryDao = db.libraryDao(),
            metadataExtractor = MetadataExtractor(spyContext),
        )
        settingsRepository.addMusicDirectory(treeUri.toString())

        val result = spyScanner.scanLibrary(includeMediaStore = true)
        assertThat(result.tracks).hasSize(1)
        assertThat(result.tracks.single().filePath).contains("com.android.externalstorage.documents")
    }

    @Test
    fun `scanner automatically includes default CODA download directory when downloadDirectory is blank`() = runTest {
        val defaultDlDir = scanner.defaultDownloadDirectory().apply { mkdirs() }
        val dlTrack = File(defaultDlDir, "Synthwave - Night Drive.mp3").apply {
            writeBytes(ByteArray(64) { 3 })
        }
        try {
            val result = scanner.scanLibrary(includeMediaStore = false)
            assertThat(result.tracks.map { it.filePath }).contains(dlTrack.absolutePath)
        } finally {
            dlTrack.delete()
        }
    }
}
