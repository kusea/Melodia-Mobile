package com.melodia.app.data.repository

import androidx.work.NetworkType
import com.melodia.app.data.local.downloads.DownloadGuardPolicy
import com.melodia.app.data.local.downloads.DownloadedSongRecord
import com.melodia.app.data.local.downloads.ExportAudioSource
import com.melodia.app.data.local.downloads.LocalDownloadStore
import com.melodia.app.data.local.downloads.Mp3ExportPolicy
import com.melodia.app.data.local.downloads.PausedDownloadRecord
import com.melodia.app.domain.repository.DownloadEnqueueOutcome
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DownloadPolicyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun saveAndReadDownloadedRecord_persistsAcrossStoreInstances() {
        val dir = tempFolder.newFolder("melodia_dl")
        val encFile = File(dir, "s_01.enc").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }

        val store1 = LocalDownloadStore(dir)
        val record = DownloadedSongRecord(
            songId = "s_01",
            title = "Midnight Echoes",
            artist = "Aurora Waves",
            artistId = "a_01",
            album = "Neon Odyssey",
            albumId = "al_01",
            durationSec = 222,
            audioUrl = "https://res.cloudinary.com/demo/video/upload/s_01.mp3",
            coverUrl = "https://res.cloudinary.com/demo/image/upload/s_01.jpg",
            isLossless = false,
            bitrateKbps = 320,
            lyrics = null,
            playCount = 100L,
            encryptedFilePath = encFile.absolutePath,
            sizeBytes = 4L,
            downloadedAtEpochMs = 1700000000000L
        )
        store1.saveRecord(record)

        val store2 = LocalDownloadStore(dir)
        val loaded = store2.getAllRecords()
        assertEquals(1, loaded.size)
        assertEquals("s_01", loaded.first().songId)
        assertEquals(encFile.absolutePath, store2.getLocalFilePath("s_01"))
    }

    @Test
    fun deleteDownloadedRecord_removesIndexEntryAndFile() {
        val dir = tempFolder.newFolder("melodia_dl_del")
        val encFile = File(dir, "s_02.enc").apply { writeBytes(byteArrayOf(5, 6, 7)) }

        val store = LocalDownloadStore(dir)
        store.saveRecord(
            DownloadedSongRecord(
                songId = "s_02",
                title = "Solar Flares",
                artist = "Aurora Waves",
                artistId = "a_01",
                album = "Neon Odyssey",
                albumId = "al_01",
                durationSec = 210,
                audioUrl = "https://res.cloudinary.com/demo/video/upload/s_02.mp3",
                coverUrl = "",
                isLossless = false,
                bitrateKbps = 320,
                lyrics = null,
                playCount = 0L,
                encryptedFilePath = encFile.absolutePath,
                sizeBytes = 3L,
                downloadedAtEpochMs = 1700000000000L
            )
        )
        assertTrue(encFile.exists())

        store.deleteRecord("s_02")

        assertTrue(store.getAllRecords().isEmpty())
        assertNull(store.getLocalFilePath("s_02"))
        assertFalse(encFile.exists())
    }

    @Test
    fun checkStorageGuard_rejectsWhenFreeBytesBelow200Mb() {
        val below200Mb = 150L * 1024L * 1024L
        val above200Mb = 250L * 1024L * 1024L
        assertFalse(DownloadGuardPolicy.hasSufficientStorage(below200Mb))
        assertTrue(DownloadGuardPolicy.hasSufficientStorage(above200Mb))
    }

    @Test
    fun checkNetworkGuard_requiresUnmeteredConstraintWhenWifiOnlyTrue() {
        assertEquals(NetworkType.UNMETERED, DownloadGuardPolicy.requiredNetworkType(isWifiOnly = true))
        assertEquals(NetworkType.CONNECTED, DownloadGuardPolicy.requiredNetworkType(isWifiOnly = false))
    }

    @Test
    fun checkGuestGuard_rejectsDownloadForGuestUser() {
        assertFalse(DownloadGuardPolicy.canUserDownload(isAuthenticated = false, isGuest = false))
        assertFalse(DownloadGuardPolicy.canUserDownload(isAuthenticated = true, isGuest = true))
        assertTrue(DownloadGuardPolicy.canUserDownload(isAuthenticated = true, isGuest = false))
    }

    @Test
    fun getInstance_returnsSharedSingletonAndSharesLiveUpdates() = runTest {
        val dir = tempFolder.newFolder("melodia_singleton")
        val encFile = File(dir, "s_99.enc").apply { writeBytes(byteArrayOf(9, 8, 7)) }
        val storeA = LocalDownloadStore.getInstance(dir)
        val storeB = LocalDownloadStore.getInstance(dir)
        assertSame(storeA, storeB)

        storeB.saveRecord(
            DownloadedSongRecord(
                songId = "s_99",
                title = "Shared Track",
                artist = "Artist",
                artistId = "a_1",
                album = "Album",
                albumId = "al_1",
                durationSec = 180,
                audioUrl = "https://res.cloudinary.com/demo/video/upload/s_99.mp3",
                coverUrl = "",
                isLossless = false,
                bitrateKbps = 320,
                lyrics = null,
                playCount = 0L,
                encryptedFilePath = encFile.absolutePath,
                sizeBytes = 3L,
                downloadedAtEpochMs = 1700000000000L
            )
        )
        assertEquals(listOf("s_99"), storeA.recordsFlow.first().map { it.songId })
    }

    @Test
    fun determineEnqueueOutcome_coversAllGuards() {
        val okFree = 500L * 1024L * 1024L
        assertEquals(
            DownloadEnqueueOutcome.GUEST_BLOCKED,
            DownloadGuardPolicy.determineEnqueueOutcome(
                isAuthenticated = true, isGuest = true, alreadyDownloaded = false,
                freeBytes = okFree, isWifiOnly = false, isOnUnmeteredNetwork = true
            )
        )
        assertEquals(
            DownloadEnqueueOutcome.ALREADY_DOWNLOADED,
            DownloadGuardPolicy.determineEnqueueOutcome(
                isAuthenticated = true, isGuest = false, alreadyDownloaded = true,
                freeBytes = okFree, isWifiOnly = false, isOnUnmeteredNetwork = true
            )
        )
        assertEquals(
            DownloadEnqueueOutcome.INSUFFICIENT_STORAGE,
            DownloadGuardPolicy.determineEnqueueOutcome(
                isAuthenticated = true, isGuest = false, alreadyDownloaded = false,
                freeBytes = 50L * 1024L * 1024L, isWifiOnly = false, isOnUnmeteredNetwork = true
            )
        )
        assertEquals(
            DownloadEnqueueOutcome.WAITING_FOR_WIFI,
            DownloadGuardPolicy.determineEnqueueOutcome(
                isAuthenticated = true, isGuest = false, alreadyDownloaded = false,
                freeBytes = okFree, isWifiOnly = true, isOnUnmeteredNetwork = false
            )
        )
        assertEquals(
            DownloadEnqueueOutcome.QUEUED,
            DownloadGuardPolicy.determineEnqueueOutcome(
                isAuthenticated = true, isGuest = false, alreadyDownloaded = false,
                freeBytes = okFree, isWifiOnly = true, isOnUnmeteredNetwork = true
            )
        )
    }

    @Test
    fun clearAll_deletesAllEncryptedFilesPartFilesAndIndex() = runTest {
        val dir = tempFolder.newFolder("melodia_clear_all")
        val store = LocalDownloadStore(dir)
        val encFile = File(store.downloadsDir(), "s_10.enc").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val partFile = File(store.downloadsDir(), "s_11.raw.part").apply { writeBytes(byteArrayOf(4, 5)) }
        store.saveRecord(
            DownloadedSongRecord(
                songId = "s_10",
                title = "Clear Track",
                artist = "Artist",
                artistId = "a_10",
                album = "Album",
                albumId = "al_10",
                durationSec = 200,
                audioUrl = "https://res.cloudinary.com/demo/video/upload/s_10.mp3",
                coverUrl = "",
                isLossless = false,
                bitrateKbps = 320,
                lyrics = null,
                playCount = 0L,
                encryptedFilePath = encFile.absolutePath,
                sizeBytes = 3L,
                downloadedAtEpochMs = 1700000000000L
            )
        )
        val indexFile = File(dir, "downloads_index.json")
        assertTrue(encFile.exists())
        assertTrue(partFile.exists())
        assertTrue(indexFile.exists())

        store.clearAll()

        assertTrue(store.getAllRecords().isEmpty())
        assertTrue(store.recordsFlow.first().isEmpty())
        assertFalse(encFile.exists())
        assertFalse(partFile.exists())
        assertFalse(indexFile.exists())
    }

    @Test
    fun determineEnqueueOutcome_allowsCellularWhenOverrideTrue() {
        val okFree = 500L * 1024L * 1024L
        assertEquals(
            DownloadEnqueueOutcome.QUEUED,
            DownloadGuardPolicy.determineEnqueueOutcome(
                isAuthenticated = true,
                isGuest = false,
                alreadyDownloaded = false,
                freeBytes = okFree,
                isWifiOnly = true,
                isOnUnmeteredNetwork = false,
                allowCellularOnce = true
            )
        )
    }

    @Test
    fun shouldAppendRangeResponse_returnsTrueOnlyFor206WithExistingBytes() {
        assertTrue(DownloadGuardPolicy.shouldAppendRangeResponse(206, 1024L))
        assertFalse(DownloadGuardPolicy.shouldAppendRangeResponse(200, 1024L))
        assertFalse(DownloadGuardPolicy.shouldAppendRangeResponse(206, 0L))
    }

    @Test
    fun pausedDownloadRecord_persistsAndClearsWithoutDeletingRawPartUntilDeleted() = runTest {
        val dir = tempFolder.newFolder("melodia_paused")
        val store1 = LocalDownloadStore(dir)
        val rawPart = File(store1.downloadsDir(), "s_20.raw.part").apply { writeBytes(byteArrayOf(10, 20, 30, 40)) }
        val encFile = File(store1.downloadsDir(), "s_20.enc").apply { writeBytes(byteArrayOf(1, 2, 3)) }

        val paused = PausedDownloadRecord(
            songId = "s_20",
            title = "Paused Track",
            artist = "Artist",
            coverUrl = "https://example.com/cover.jpg",
            rawPartPath = rawPart.absolutePath,
            downloadedBytes = 4L,
            totalBytes = 100L
        )
        store1.savePausedTask(paused)

        // Survives reload
        val store2 = LocalDownloadStore(dir)
        val loadedPaused = store2.getPausedTasks()
        assertEquals(1, loadedPaused.size)
        assertEquals("s_20", loadedPaused.first().songId)
        assertEquals(4L, loadedPaused.first().downloadedBytes)
        assertTrue(rawPart.exists())

        // Clearing paused metadata does NOT delete .raw.part
        store2.removePausedTask("s_20")
        assertTrue(store2.getPausedTasks().isEmpty())
        assertTrue(rawPart.exists())

        // Re-save paused and encrypted record, then deleteRecord removes both .enc and .raw.part
        store2.savePausedTask(paused)
        store2.saveRecord(
            DownloadedSongRecord(
                songId = "s_20",
                title = "Paused Track",
                artist = "Artist",
                artistId = "a_20",
                album = "Album",
                albumId = "al_20",
                durationSec = 180,
                audioUrl = "https://example.com/audio.mp3",
                coverUrl = "",
                isLossless = false,
                bitrateKbps = 320,
                lyrics = null,
                playCount = 0L,
                encryptedFilePath = encFile.absolutePath,
                sizeBytes = 3L,
                downloadedAtEpochMs = 1700000000000L
            )
        )
        store2.deleteRecord("s_20")

        assertTrue(store2.getAllRecords().isEmpty())
        assertTrue(store2.getPausedTasks().isEmpty())
        assertFalse(encFile.exists())
        assertFalse(rawPart.exists())
    }

    @Test
    fun clearAll_deletesPausedMetadataAndResetsPausedFlow() = runTest {
        val dir = tempFolder.newFolder("melodia_clear_paused")
        val store = LocalDownloadStore(dir)
        val rawPart = File(store.downloadsDir(), "s_21.raw.part").apply { writeBytes(byteArrayOf(7, 8, 9)) }
        store.savePausedTask(
            PausedDownloadRecord(
                songId = "s_21",
                title = "Track 21",
                artist = "Artist",
                coverUrl = "",
                rawPartPath = rawPart.absolutePath,
                downloadedBytes = 3L,
                totalBytes = 50L
            )
        )
        val pausedIndex = File(dir, "downloads_paused.json")
        assertTrue(pausedIndex.exists())

        store.clearAll()

        assertTrue(store.getPausedTasks().isEmpty())
        assertTrue(store.pausedRecordsFlow.first().isEmpty())
        assertFalse(rawPart.exists())
        assertFalse(pausedIndex.exists())
    }

    @Test
    fun saveRecordIfActive_rejectsDeletedOrStaleGenerationAndClearsPausedWhenSaved() = runTest {
        val dir = tempFolder.newFolder("melodia_atomic_save")
        val store = LocalDownloadStore(dir)
        val gen0 = store.currentGeneration()
        val encFile = File(store.downloadsDir(), "s_30.enc").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val rawPart = File(store.downloadsDir(), "s_30.raw.part").apply { writeBytes(byteArrayOf(4, 5)) }

        store.savePausedTask(
            PausedDownloadRecord(
                songId = "s_30",
                title = "Track 30",
                artist = "Artist",
                rawPartPath = rawPart.absolutePath,
                downloadedBytes = 2L,
                totalBytes = 10L
            )
        )

        val record = DownloadedSongRecord(
            songId = "s_30",
            title = "Track 30",
            artist = "Artist",
            artistId = "a1",
            album = "Album",
            albumId = "alb1",
            durationSec = 120,
            audioUrl = "https://example.com/30.mp3",
            coverUrl = "",
            isLossless = false,
            bitrateKbps = 320,
            lyrics = null,
            playCount = 0L,
            encryptedFilePath = encFile.absolutePath,
            sizeBytes = 3L,
            downloadedAtEpochMs = 1700000000000L
        )

        store.markDeleted("s_30")
        assertFalse(store.saveRecordIfActive(record, gen0))
        assertTrue(store.getAllRecords().isEmpty())

        store.clearDeletedMark("s_30")
        store.clearAll()
        assertFalse(store.saveRecordIfActive(record, gen0))
        assertTrue(store.getAllRecords().isEmpty())

        val gen1 = store.currentGeneration()
        store.savePausedTask(
            PausedDownloadRecord(
                songId = "s_30",
                title = "Track 30",
                artist = "Artist",
                rawPartPath = rawPart.absolutePath,
                downloadedBytes = 2L,
                totalBytes = 10L
            )
        )
        assertTrue(store.saveRecordIfActive(record, gen1))
        assertEquals(1, store.getAllRecords().size)
        assertTrue(store.getPausedTasks().isEmpty())
    }

    @Test
    fun userScoped_isolatesDownloadsPerUser_andRestoresWhenSigningBackIn() = runTest {
        val dir = tempFolder.newFolder("melodia_user_scoped")
        val store = LocalDownloadStore(dir, userScoped = true, initialUserId = "user_a")

        val userADir = store.downloadsDirForUser("user_a")!!
        val encA = File(userADir, "s_a1.enc").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        store.saveRecord(
            DownloadedSongRecord(
                songId = "s_a1",
                title = "User A Track",
                artist = "Artist A",
                artistId = "a1",
                album = "Album A",
                albumId = "al1",
                durationSec = 180,
                audioUrl = "https://example.com/a1.mp3",
                coverUrl = "",
                isLossless = false,
                bitrateKbps = 320,
                lyrics = null,
                playCount = 0L,
                encryptedFilePath = encA.absolutePath,
                sizeBytes = 4L,
                downloadedAtEpochMs = 1700000000000L
            )
        )
        assertEquals(listOf("s_a1"), store.getAllRecords().map { it.songId })

        // Sign out: hidden from live state/flows, files stay on disk for user_a
        store.setActiveUser(null)
        assertTrue(store.getAllRecords().isEmpty())
        assertTrue(store.recordsFlow.first().isEmpty())
        assertNull(store.getLocalFilePath("s_a1"))
        assertTrue(encA.exists())

        // Sign in as User B: cannot see User A's song
        store.setActiveUser("user_b")
        assertTrue(store.getAllRecords().isEmpty())
        assertNull(store.getLocalFilePath("s_a1"))

        val userBDir = store.downloadsDirForUser("user_b")!!
        val encB = File(userBDir, "s_b1.enc").apply { writeBytes(byteArrayOf(5, 6)) }
        store.saveRecord(
            DownloadedSongRecord(
                songId = "s_b1",
                title = "User B Track",
                artist = "Artist B",
                artistId = "b1",
                album = "Album B",
                albumId = "bl1",
                durationSec = 200,
                audioUrl = "https://example.com/b1.mp3",
                coverUrl = "",
                isLossless = false,
                bitrateKbps = 320,
                lyrics = null,
                playCount = 0L,
                encryptedFilePath = encB.absolutePath,
                sizeBytes = 2L,
                downloadedAtEpochMs = 1700000000001L
            )
        )
        assertEquals(listOf("s_b1"), store.getAllRecords().map { it.songId })

        // Re-login as User A: User A's offline track is restored
        store.setActiveUser("user_a")
        assertEquals(listOf("s_a1"), store.getAllRecords().map { it.songId })
        assertEquals(encA.absolutePath, store.getLocalFilePath("s_a1"))
        assertNull(store.getLocalFilePath("s_b1"))
    }

    @Test
    fun clearTransientForUser_deletesPartAndPaused_keepsCompletedEncAndIndex_andBlocksStaleWorker() = runTest {
        val dir = tempFolder.newFolder("melodia_logout_transient")
        val store = LocalDownloadStore(dir, userScoped = true, initialUserId = "user_a")
        val userADir = store.downloadsDirForUser("user_a")!!
        val scopeDir = File(File(dir, "users"), "user_a")

        val completedEnc = File(userADir, "s_done.enc").apply { writeBytes(byteArrayOf(9, 9, 9)) }
        val wipPart = store.rawPartFile("s_wip", "user_a").apply { writeBytes(byteArrayOf(1, 2)) }
        val encTmp = File(userADir, "s_wip.enc.tmp").apply { writeBytes(byteArrayOf(3, 4)) }

        store.saveRecord(
            DownloadedSongRecord(
                songId = "s_done",
                title = "Completed Track",
                artist = "Artist",
                artistId = "a1",
                album = "Album",
                albumId = "al1",
                durationSec = 210,
                audioUrl = "https://example.com/done.mp3",
                coverUrl = "",
                isLossless = false,
                bitrateKbps = 320,
                lyrics = null,
                playCount = 0L,
                encryptedFilePath = completedEnc.absolutePath,
                sizeBytes = 3L,
                downloadedAtEpochMs = 1700000000000L
            )
        )
        store.savePausedTask(
            PausedDownloadRecord(
                songId = "s_wip",
                title = "WIP Track",
                artist = "Artist",
                rawPartPath = wipPart.absolutePath,
                downloadedBytes = 2L,
                totalBytes = 100L
            ),
            userId = "user_a"
        )
        val genBeforeLogout = store.currentGeneration("user_a")

        // Simulate logout cleanup + hide active scope
        store.clearTransientForUser("user_a")
        store.setActiveUser(null)

        assertFalse(wipPart.exists())
        assertFalse(encTmp.exists())
        assertFalse(File(scopeDir, "downloads_paused.json").exists())
        assertTrue(completedEnc.exists())
        assertTrue(File(scopeDir, "downloads_index.json").exists())

        // Stale worker finishing after logout must be rejected
        val staleRecord = DownloadedSongRecord(
            songId = "s_wip",
            title = "WIP Track",
            artist = "Artist",
            artistId = "a1",
            album = "Album",
            albumId = "al1",
            durationSec = 180,
            audioUrl = "https://example.com/wip.mp3",
            coverUrl = "",
            isLossless = false,
            bitrateKbps = 320,
            lyrics = null,
            playCount = 0L,
            encryptedFilePath = File(userADir, "s_wip.enc").absolutePath,
            sizeBytes = 2L,
            downloadedAtEpochMs = 1700000000005L
        )
        assertFalse(store.saveRecordIfActive(staleRecord, genBeforeLogout, userId = "user_a"))

        // Re-login as user_a: completed track is still there, paused tasks are gone
        store.setActiveUser("user_a")
        assertEquals(listOf("s_done"), store.getAllRecords().map { it.songId })
        assertEquals(completedEnc.absolutePath, store.getLocalFilePath("s_done"))
        assertTrue(store.getPausedTasks().isEmpty())
    }

    @Test
    fun userScoped_migratesLegacyRootDownloadsOnceToFirstSignedInUser() = runTest {
        val dir = tempFolder.newFolder("melodia_legacy_migrate")
        val legacyStore = LocalDownloadStore(dir, userScoped = false)
        val legacyEnc = File(legacyStore.downloadsDir(), "s_leg.enc").apply { writeBytes(byteArrayOf(7, 8, 9)) }
        legacyStore.saveRecord(
            DownloadedSongRecord(
                songId = "s_leg",
                title = "Legacy Track",
                artist = "Artist",
                artistId = "a1",
                album = "Album",
                albumId = "al1",
                durationSec = 190,
                audioUrl = "https://example.com/leg.mp3",
                coverUrl = "",
                isLossless = false,
                bitrateKbps = 320,
                lyrics = null,
                playCount = 0L,
                encryptedFilePath = legacyEnc.absolutePath,
                sizeBytes = 3L,
                downloadedAtEpochMs = 1700000000000L
            )
        )

        val scopedStore = LocalDownloadStore(dir, userScoped = true, initialUserId = "user_a")
        val migratedPath = scopedStore.getLocalFilePath("s_leg")
        assertTrue(migratedPath != null && migratedPath.contains("user_a"))
        assertTrue(File(migratedPath!!).exists())
        assertFalse(File(dir, "downloads_index.json").exists())

        // Second user does NOT inherit migrated legacy files
        scopedStore.setActiveUser("user_b")
        assertTrue(scopedStore.getAllRecords().isEmpty())
    }

    @Test
    fun mp3ExportPolicy_buildMp3FileName_sanitizesIllegalCharsAndFallbacks() {
        assertEquals(
            "Midnight Echoes - Aurora Waves.mp3",
            Mp3ExportPolicy.buildMp3FileName("Midnight Echoes", "Aurora Waves")
        )
        assertEquals(
            "A B C - Artist D.mp3",
            Mp3ExportPolicy.buildMp3FileName("A/B:C*?", "Artist|D")
        )
        assertEquals(
            "Solo Track.mp3",
            Mp3ExportPolicy.buildMp3FileName("Solo Track", "")
        )
        assertEquals(
            "melodia_track.mp3",
            Mp3ExportPolicy.buildMp3FileName("...", "///")
        )
    }

    @Test
    fun mp3ExportPolicy_resolveAudioSource_prefersLocalEncryptedEvenOffline() {
        val localSource = Mp3ExportPolicy.resolveAudioSource(
            localEncryptedPath = "/data/user/0/com.melodia.app/files/s_1.enc",
            audioUrl = "https://example.com/s_1.mp3",
            isOnline = false
        )
        assertEquals(
            ExportAudioSource.EncryptedLocal("/data/user/0/com.melodia.app/files/s_1.enc"),
            localSource
        )

        val remoteSource = Mp3ExportPolicy.resolveAudioSource(
            localEncryptedPath = null,
            audioUrl = "https://example.com/s_2.mp3",
            isOnline = true
        )
        assertEquals(
            ExportAudioSource.RemoteUrl("https://example.com/s_2.mp3"),
            remoteSource
        )
    }

    @Test
    fun mp3ExportPolicy_resolveAudioSource_rejectsOfflineRemoteAndInvalidUrls() {
        val offlineError = try {
            Mp3ExportPolicy.resolveAudioSource(
                localEncryptedPath = null,
                audioUrl = "https://example.com/s_3.mp3",
                isOnline = false
            )
            null
        } catch (e: IllegalStateException) {
            e
        }
        assertTrue(offlineError != null)

        val invalidUrlError = try {
            Mp3ExportPolicy.resolveAudioSource(
                localEncryptedPath = null,
                audioUrl = "ftp://example.com/s_3.mp3",
                isOnline = true
            )
            null
        } catch (e: IllegalArgumentException) {
            e
        }
        assertTrue(invalidUrlError != null)
    }

    @Test
    fun mp3ExportPolicy_allocateUniqueLegacyFile_avoidsCollisions() {
        val dir = tempFolder.newFolder("melodia_mp3_collision")
        val first = Mp3ExportPolicy.allocateUniqueLegacyFile(dir, "Song - Artist.mp3")
        assertEquals("Song - Artist.mp3", first.name)
        first.writeBytes(byteArrayOf(1, 2))

        val second = Mp3ExportPolicy.allocateUniqueLegacyFile(dir, "Song - Artist.mp3")
        assertEquals("Song - Artist (1).mp3", second.name)
        second.writeBytes(byteArrayOf(3, 4))

        val third = Mp3ExportPolicy.allocateUniqueLegacyFile(dir, "Song - Artist.mp3")
        assertEquals("Song - Artist (2).mp3", third.name)
    }
}
