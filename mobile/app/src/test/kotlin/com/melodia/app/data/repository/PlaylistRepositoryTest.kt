package com.melodia.app.data.repository

import com.melodia.app.data.remote.firebase.PlaylistDataSource
import com.melodia.app.data.remote.firebase.StoredPlaylist
import com.melodia.app.domain.model.Album
import com.melodia.app.domain.model.Artist
import com.melodia.app.domain.model.Playlist
import com.melodia.app.domain.model.Song
import com.melodia.app.domain.model.User
import com.melodia.app.domain.repository.AddSongOutcome
import com.melodia.app.domain.repository.AuthRepository
import com.melodia.app.domain.repository.CatalogRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class FakeAuthForPlaylist(initialUser: User? = null) : AuthRepository {
    val userFlow = MutableStateFlow(initialUser)
    override fun getCurrentUser(): Flow<User?> = userFlow.asStateFlow()
    override suspend fun login(email: String, password: String) = Result.failure<User>(NotImplementedError())
    override suspend fun register(username: String, email: String, password: String) = Result.failure<User>(NotImplementedError())
    override suspend fun loginAsGuest(): User = User("guest_1", "guest@melodia.local", "Guest", isGuest = true).also { userFlow.value = it }
    override suspend fun logout() { userFlow.value = null }
    override suspend fun savePreferredGenres(genres: List<String>) {}
}

private class FakeCatalogForPlaylist : CatalogRepository {
    val songs = MutableStateFlow(
        listOf(
            Song("s_01", "Track 1", "Artist 1", "a_1", "Album 1", "al_1", 180, "https://res.cloudinary.com/demo/video/upload/1.mp3", ""),
            Song("s_07", "Track 7", "Artist 2", "a_2", "Album 2", "al_2", 200, "https://res.cloudinary.com/demo/video/upload/7.mp3", "")
        )
    )
    override fun getQuickPicks(): Flow<List<Song>> = songs
    override fun getJumpBackIn(): Flow<List<Song>> = songs
    override fun getPopularArtists(): Flow<List<Artist>> = flowOf(emptyList())
    override fun getCuratedMixes(): Flow<List<Playlist>> = flowOf(emptyList())
    override fun searchSongs(query: String): Flow<List<Song>> = flowOf(emptyList())
    override fun searchArtists(query: String): Flow<List<Artist>> = flowOf(emptyList())
    override fun searchAlbums(query: String): Flow<List<Album>> = flowOf(emptyList())
    override fun searchPlaylists(query: String): Flow<List<Playlist>> = flowOf(emptyList())
    override fun getSongById(id: String): Flow<Song?> = flowOf(songs.value.find { it.id == id })
    override fun getArtistById(id: String): Flow<Artist?> = flowOf(null)
    override fun getAlbumById(id: String): Flow<Album?> = flowOf(null)
    override fun getFavorites(): Flow<List<Song>> = flowOf(emptyList())
    override suspend fun toggleFavorite(songId: String) {}
    override fun getListeningHistory(): Flow<List<Song>> = flowOf(emptyList())
    override suspend fun recordPlayHistory(songId: String) {}
}

private class FakePlaylistDataSource : PlaylistDataSource {
    val storedFlow = MutableStateFlow(
        listOf(
            StoredPlaylist(
                id = "pl_01",
                name = "Synthwave Dreams",
                description = "Retro mix",
                coverUrl = "",
                creatorName = "Linh",
                isPublic = true,
                songIds = listOf("s_01")
            )
        )
    )

    override fun observeUserPlaylists(uid: String): Flow<List<StoredPlaylist>> = storedFlow.asStateFlow()

    override suspend fun createPlaylist(uid: String, playlist: StoredPlaylist): StoredPlaylist {
        storedFlow.value = listOf(playlist) + storedFlow.value
        return playlist
    }

    override suspend fun renamePlaylist(uid: String, playlistId: String, newName: String) {
        storedFlow.value = storedFlow.value.map {
            if (it.id == playlistId) it.copy(name = newName) else it
        }
    }

    override suspend fun updatePlaylist(
        uid: String,
        playlistId: String,
        name: String,
        description: String,
        isPublic: Boolean
    ) {
        storedFlow.value = storedFlow.value.map {
            if (it.id == playlistId) {
                it.copy(name = name, description = description, isPublic = isPublic)
            } else {
                it
            }
        }
    }

    override suspend fun deletePlaylist(uid: String, playlistId: String) {
        storedFlow.value = storedFlow.value.filterNot { it.id == playlistId }
    }

    override suspend fun updatePlaylistSongs(uid: String, playlistId: String, songIds: List<String>) {
        storedFlow.value = storedFlow.value.map {
            if (it.id == playlistId) it.copy(songIds = songIds) else it
        }
    }
}

class PlaylistRepositoryTest {

    private lateinit var authRepo: FakeAuthForPlaylist
    private lateinit var catalogRepo: FakeCatalogForPlaylist
    private lateinit var dataSource: FakePlaylistDataSource
    private lateinit var playlistRepository: PlaylistRepositoryImpl

    @Before
    fun setUp() {
        authRepo = FakeAuthForPlaylist(
            User(id = "u_1", email = "linh@example.com", displayName = "Linh", isGuest = false)
        )
        catalogRepo = FakeCatalogForPlaylist()
        dataSource = FakePlaylistDataSource()
        playlistRepository = PlaylistRepositoryImpl(dataSource, authRepo, catalogRepo)
    }

    @Test
    fun createPlaylist_validatesNonEmptyMax100CharsAndPersistsForUser() = runTest {
        val created = playlistRepository.createPlaylist(
            name = "Late Night Hyperdrive",
            description = "High tempo synth",
            isPublic = true
        )
        assertNotNull(created.id)
        assertEquals("Late Night Hyperdrive", created.name)

        val playlists = playlistRepository.getUserPlaylists().first()
        assertEquals(created.id, playlists.first().id)
    }

    @Test
    fun createPlaylist_withInitialSongIds_persistsSongsAtomically() = runTest {
        val created = playlistRepository.createPlaylist(
            name = "Road Trip",
            description = "Highway mix",
            isPublic = true,
            initialSongIds = listOf("s_01", "s_07")
        )

        assertEquals(2, created.songCount)
        assertEquals(listOf("s_01", "s_07"), created.songs.map { it.id })
        assertEquals(380, created.durationSec)

        assertEquals(listOf("s_01", "s_07"), dataSource.storedFlow.value.first().songIds)
        val observed = playlistRepository.getPlaylistById(created.id).first()
        assertEquals(listOf("s_01", "s_07"), observed?.songs?.map { it.id })
    }

    @Test(expected = IllegalArgumentException::class)
    fun createPlaylist_withBlankName_throwsValidationException() = runTest {
        playlistRepository.createPlaylist(name = "   ", description = "", isPublic = true)
    }

    @Test(expected = IllegalArgumentException::class)
    fun createPlaylist_withOver100Chars_throwsValidationException() = runTest {
        val tooLong = "a".repeat(101)
        playlistRepository.createPlaylist(name = tooLong, description = "", isPublic = true)
    }

    @Test
    fun renamePlaylist_updatesNameInFlowAndDataSource() = runTest {
        val result = playlistRepository.renamePlaylist("pl_01", "Night Drive 2026")
        assertTrue(result.isSuccess)
        val updated = playlistRepository.getPlaylistById("pl_01").first()
        assertEquals("Night Drive 2026", updated?.name)
    }

    @Test
    fun deletePlaylist_removesPlaylistFromFlowAndDataSource() = runTest {
        val result = playlistRepository.deletePlaylist("pl_01")
        assertTrue(result.isSuccess)
        assertNull(playlistRepository.getPlaylistById("pl_01").first())
    }

    @Test
    fun addSongToPlaylist_returnsDuplicateExistsWhenAlreadyPresentAndAllowDuplicateFalse() = runTest {
        val outcome = playlistRepository.addSongToPlaylist("pl_01", "s_01", allowDuplicate = false)
        assertEquals(AddSongOutcome.DUPLICATE_EXISTS, outcome)
        val pl = playlistRepository.getPlaylistById("pl_01").first()
        assertEquals(1, pl?.songCount)
    }

    @Test
    fun addSongToPlaylist_addsWhenAllowDuplicateTrue() = runTest {
        val outcome = playlistRepository.addSongToPlaylist("pl_01", "s_01", allowDuplicate = true)
        assertEquals(AddSongOutcome.ADDED, outcome)
        val pl = playlistRepository.getPlaylistById("pl_01").first()
        assertEquals(2, pl?.songCount)
    }

    @Test
    fun addAndRemoveSongInPlaylist_updatesSongListAndDurationCorrectly() = runTest {
        val outcome = playlistRepository.addSongToPlaylist("pl_01", "s_07", allowDuplicate = false)
        assertEquals(AddSongOutcome.ADDED, outcome)
        val updated = playlistRepository.getPlaylistById("pl_01").first()
        assertEquals(2, updated!!.songCount)
        assertEquals(380, updated.durationSec)

        playlistRepository.removeSongFromPlaylist("pl_01", "s_07")
        val finalPlaylist = playlistRepository.getPlaylistById("pl_01").first()
        assertEquals(1, finalPlaylist!!.songCount)
        assertEquals(180, finalPlaylist.durationSec)
    }

    @Test
    fun addSongToPlaylist_returnsPlaylistFullWhenAt500Songs() = runTest {
        val fullIds = (1..500).map { "s_$it" }
        dataSource.storedFlow.value = listOf(
            StoredPlaylist("pl_full", "Full", "", "", "Linh", true, fullIds)
        )
        val outcome = playlistRepository.addSongToPlaylist("pl_full", "s_501", allowDuplicate = false)
        assertEquals(AddSongOutcome.PLAYLIST_FULL, outcome)
    }

    @Test
    fun updatePlaylist_updatesNameDescriptionAndVisibility_andRejectsBlankName() = runTest {
        val result = playlistRepository.updatePlaylist(
            playlistId = "pl_01",
            name = "  Midnight Synth  ",
            description = "  Darkwave & chill  ",
            isPublic = false
        )
        assertTrue(result.isSuccess)
        val updated = playlistRepository.getPlaylistById("pl_01").first()
        assertEquals("Midnight Synth", updated?.name)
        assertEquals("Darkwave & chill", updated?.description)
        assertEquals(false, updated?.isPublic)

        val blankResult = playlistRepository.updatePlaylist("pl_01", "   ", "Desc", true)
        assertTrue(blankResult.isFailure)

        val overNameResult = playlistRepository.updatePlaylist("pl_01", "a".repeat(101), "Desc", true)
        assertTrue(overNameResult.isFailure)

        val overDescResult = playlistRepository.updatePlaylist("pl_01", "Valid", "d".repeat(1001), true)
        assertTrue(overDescResult.isFailure)
    }

    @Test
    fun reorderPlaylistSongs_movesSongPositionAndPreservesDuplicates() = runTest {
        dataSource.storedFlow.value = listOf(
            StoredPlaylist("pl_01", "Synthwave Dreams", "Retro mix", "", "Linh", true, listOf("s_01", "s_07", "s_01"))
        )

        val result = playlistRepository.reorderPlaylistSongs("pl_01", fromIndex = 2, toIndex = 0)
        assertTrue(result.isSuccess)
        assertEquals(listOf("s_01", "s_01", "s_07"), dataSource.storedFlow.value.first().songIds)

        val resolved = playlistRepository.getPlaylistById("pl_01").first()
        assertEquals(listOf("s_01", "s_01", "s_07"), resolved?.songs?.map { it.id })

        val badFrom = playlistRepository.reorderPlaylistSongs("pl_01", fromIndex = -1, toIndex = 0)
        assertTrue(badFrom.isFailure)
        val badTo = playlistRepository.reorderPlaylistSongs("pl_01", fromIndex = 0, toIndex = 5)
        assertTrue(badTo.isFailure)
        assertEquals(listOf("s_01", "s_01", "s_07"), dataSource.storedFlow.value.first().songIds)
    }

    @Test
    fun removeSongFromPlaylist_byIndexOrId_preservesOtherDuplicateEntry() = runTest {
        dataSource.storedFlow.value = listOf(
            StoredPlaylist("pl_01", "Synthwave Dreams", "Retro mix", "", "Linh", true, listOf("s_01", "s_07", "s_01"))
        )

        playlistRepository.removeSongFromPlaylist("pl_01", "s_01")
        assertEquals(listOf("s_07", "s_01"), dataSource.storedFlow.value.first().songIds)

        dataSource.storedFlow.value = listOf(
            StoredPlaylist("pl_01", "Synthwave Dreams", "Retro mix", "", "Linh", true, listOf("s_01", "s_07", "s_01"))
        )
        playlistRepository.removeSongAt("pl_01", 2)
        assertEquals(listOf("s_01", "s_07"), dataSource.storedFlow.value.first().songIds)
    }
}
