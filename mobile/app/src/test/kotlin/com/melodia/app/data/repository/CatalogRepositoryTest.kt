package com.melodia.app.data.repository

import com.melodia.app.data.local.preferences.RecentSearchLocalStore
import com.melodia.app.data.remote.firebase.CatalogDataSource
import com.melodia.app.data.remote.firebase.RawHistoryRecord
import com.melodia.app.domain.model.Album
import com.melodia.app.domain.model.Artist
import com.melodia.app.domain.model.Genre
import com.melodia.app.domain.model.Playlist
import com.melodia.app.domain.model.Song
import com.melodia.app.domain.model.User
import com.melodia.app.domain.repository.AuthRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class FakeAuthRepoForCatalog(initialUser: User? = null) : AuthRepository {
    val userFlow = MutableStateFlow(initialUser)
    override fun getCurrentUser(): Flow<User?> = userFlow.asStateFlow()
    override suspend fun login(email: String, password: String) = Result.failure<User>(NotImplementedError())
    override suspend fun register(username: String, email: String, password: String) = Result.failure<User>(NotImplementedError())
    override suspend fun loginAsGuest(): User = User("guest_1", "guest@melodia.local", "Guest", isGuest = true).also { userFlow.value = it }
    override suspend fun logout() { userFlow.value = null }
    override suspend fun savePreferredGenres(genres: List<String>) {}
}

private class FakeCatalogDataSource : CatalogDataSource {
    val songsFlow = MutableStateFlow(
        listOf(
            Song(
                id = "s_01",
                title = "Midnight Echoes",
                artist = "Aurora Waves",
                artistId = "a_01",
                album = "Neon Odyssey",
                albumId = "al_01",
                durationSec = 222,
                audioUrl = "https://res.cloudinary.com/demo/video/upload/s1.mp3",
                coverUrl = "https://res.cloudinary.com/demo/image/upload/s1.jpg"
            ),
            Song(
                id = "s_02",
                title = "Solar Flares",
                artist = "Aurora Waves",
                artistId = "a_01",
                album = "Neon Odyssey",
                albumId = "al_01",
                durationSec = 210,
                audioUrl = "https://res.cloudinary.com/demo/video/upload/s2.mp3",
                coverUrl = "https://res.cloudinary.com/demo/image/upload/s2.jpg"
            )
        )
    )
    val artistsFlow = MutableStateFlow(
        listOf(
            Artist(
                id = "a_01",
                name = "Aurora Waves",
                bio = "Synthwave duo",
                imageUrl = "https://res.cloudinary.com/demo/image/upload/a1.jpg",
                monthlyListeners = "1.2M"
            )
        )
    )
    val albumsFlow = MutableStateFlow(
        listOf(
            Album(
                id = "al_01",
                title = "Neon Odyssey",
                artist = "Aurora Waves",
                artistId = "a_01",
                coverUrl = "https://res.cloudinary.com/demo/image/upload/al1.jpg",
                releaseYear = 2024,
                trackCount = 2,
                durationSec = 432
            )
        )
    )
    val playlistsFlow = MutableStateFlow(
        listOf(
            Playlist(
                id = "pl_01",
                name = "Synthwave Dreams",
                description = "Retro mix",
                coverUrl = "https://res.cloudinary.com/demo/image/upload/pl1.jpg",
                songCount = 2
            )
        )
    )
    val favoriteIdsFlow = MutableStateFlow<Set<String>>(emptySet())
    val followedArtistIdsFlow = MutableStateFlow<Set<String>>(emptySet())
    val recentSearchesFlow = MutableStateFlow<List<String>>(emptyList())
    val historyRecordsFlow = MutableStateFlow<List<RawHistoryRecord>>(emptyList())
    val genresFlow = MutableStateFlow(
        listOf(
            Genre(
                id = "gen_synth",
                name = "Synthwave",
                description = "Retro synths",
                songIds = listOf("s_01")
            )
        )
    )
    var setFavoriteCalls = 0
    var setFollowArtistCalls = 0
    var saveRecentSearchCalls = 0
    var clearRecentSearchesCalls = 0
    var appendHistoryCalls = 0
    var clearHistoryCalls = 0
    var recordQualifiedPlayCalls = 0
    var refreshCatalogCalls = 0
    var loadMoreSongsCalls = 0
    val submittedReports = mutableListOf<Triple<String, String, String>>()
    var lastQualifiedPlayTriple: Triple<String, String, String>? = null
    val updatedSongIds = mutableListOf<String>()
    val createdSongs = mutableListOf<Song>()
    val deletedSongIds = mutableListOf<String>()
    val deletedAlbumIds = mutableListOf<String>()
    var lastCascadedAlbumSongIds: List<String> = emptyList()
    var lastProfileCascadedSongUpdates: Map<String, Pair<String, List<String>>> = emptyMap()
    var lastProfileCascadedAlbumIds: List<String> = emptyList()

    override suspend fun refreshCatalog() {
        refreshCatalogCalls++
    }

    override suspend fun loadMoreSongs() {
        loadMoreSongsCalls++
    }

    override suspend fun submitCopyrightReport(
        song: Song,
        reason: String,
        details: String,
        contactEmail: String
    ): Result<Unit> {
        submittedReports.add(Triple(song.id, reason, details))
        return Result.success(Unit)
    }

    override fun observeSongs(): Flow<List<Song>> = songsFlow.asStateFlow()
    override fun observeArtists(): Flow<List<Artist>> = artistsFlow.asStateFlow()
    override fun observeAlbums(): Flow<List<Album>> = albumsFlow.asStateFlow()
    override fun observeCuratedPlaylists(): Flow<List<Playlist>> = playlistsFlow.asStateFlow()
    override fun observeGenres(): Flow<List<Genre>> = genresFlow.asStateFlow()
    override fun observeFavoriteIds(uid: String): Flow<Set<String>> = favoriteIdsFlow.asStateFlow()
    override fun observeFollowedArtistIds(uid: String): Flow<Set<String>> = followedArtistIdsFlow.asStateFlow()
    override fun observeRecentSearches(uid: String): Flow<List<String>> = recentSearchesFlow.asStateFlow()
    override fun observeHistoryRecords(uid: String): Flow<List<RawHistoryRecord>> = historyRecordsFlow.asStateFlow()
    override fun observeHistorySongIds(uid: String): Flow<List<String>> =
        historyRecordsFlow.map { list -> list.map { it.songId }.distinct() }

    override suspend fun setFavorite(uid: String, songId: String, isFavorite: Boolean) {
        setFavoriteCalls++
        favoriteIdsFlow.value = if (isFavorite) {
            favoriteIdsFlow.value + songId
        } else {
            favoriteIdsFlow.value - songId
        }
    }

    override suspend fun setFollowArtist(uid: String, artistId: String, isFollowed: Boolean) {
        setFollowArtistCalls++
        followedArtistIdsFlow.value = if (isFollowed) {
            followedArtistIdsFlow.value + artistId
        } else {
            followedArtistIdsFlow.value - artistId
        }
    }

    override suspend fun saveRecentSearch(uid: String, term: String) {
        saveRecentSearchCalls++
        recentSearchesFlow.value = (listOf(term) + recentSearchesFlow.value.filterNot { it.equals(term, ignoreCase = true) }).take(8)
    }

    override suspend fun clearRecentSearches(uid: String) {
        clearRecentSearchesCalls++
        recentSearchesFlow.value = emptyList()
    }

    override suspend fun appendHistory(uid: String, songId: String) {
        appendHistoryCalls++
        historyRecordsFlow.value = listOf(RawHistoryRecord(songId, System.currentTimeMillis())) + historyRecordsFlow.value
    }

    override suspend fun clearHistory(uid: String) {
        clearHistoryCalls++
        historyRecordsFlow.value = emptyList()
    }

    override suspend fun recordQualifiedPlay(uid: String, songId: String, artistId: String) {
        recordQualifiedPlayCalls++
        lastQualifiedPlayTriple = Triple(uid, songId, artistId)
    }

    override suspend fun createArtistSong(song: Song, ownerUid: String): String {
        createdSongs.add(song)
        return "s_created_${createdSongs.size}"
    }

    override suspend fun updateArtistSong(
        songId: String,
        title: String,
        albumName: String,
        albumId: String,
        durationSec: Int,
        audioUrl: String,
        coverUrl: String,
        lyrics: String?,
        releaseDateMs: Long?,
        genreIds: List<String>,
        genres: List<String>
    ) {
        updatedSongIds.add(songId)
    }

    override suspend fun deleteArtistSong(songId: String) {
        deletedSongIds.add(songId)
    }

    override suspend fun updateArtistAlbumAndCascadeSongs(
        albumId: String,
        title: String,
        coverUrl: String,
        releaseYear: Int,
        recordLabel: String,
        cascadableSongIds: List<String>
    ) {
        lastCascadedAlbumSongIds = cascadableSongIds
    }

    override suspend fun deleteArtistAlbum(albumId: String) {
        deletedAlbumIds.add(albumId)
    }

    override suspend fun updateArtistProfileAndCascade(
        artistId: String,
        name: String,
        bio: String,
        imageUrl: String,
        songArtistUpdates: Map<String, Pair<String, List<String>>>,
        albumIdsToCascade: List<String>,
        newArtistNameForCascade: String?
    ) {
        lastProfileCascadedSongUpdates = songArtistUpdates
        lastProfileCascadedAlbumIds = albumIdsToCascade
    }
}

class CatalogRepositoryTest {

    private lateinit var authRepo: FakeAuthRepoForCatalog
    private lateinit var dataSource: FakeCatalogDataSource
    private lateinit var catalogRepository: CatalogRepositoryImpl

    @Before
    fun setUp() {
        authRepo = FakeAuthRepoForCatalog(
            User(id = "u_1", email = "linh@example.com", displayName = "Linh", isGuest = false)
        )
        dataSource = FakeCatalogDataSource()
        catalogRepository = CatalogRepositoryImpl(dataSource, authRepo)
    }

    @Test
    fun getQuickPicks_returnsFirestoreSongs() = runTest {
        val songs = catalogRepository.getQuickPicks().first()
        assertEquals(2, songs.size)
        assertEquals("Midnight Echoes", songs.first().title)
    }

    @Test
    fun searchSongs_artists_albums_playlists_filterAcrossAllFields() = runTest {
        assertEquals(1, catalogRepository.searchSongs("Solar").first().size)
        assertEquals(1, catalogRepository.searchArtists("Aurora").first().size)
        assertEquals(1, catalogRepository.searchAlbums("Odyssey").first().size)
        assertEquals(1, catalogRepository.searchPlaylists("Synthwave").first().size)
        assertTrue(catalogRepository.searchSongs("NotMatching999").first().isEmpty())
    }

    @Test
    fun getAlbumById_returnsPopulatedAlbumWithSongs() = runTest {
        val album = catalogRepository.getAlbumById("al_01").first()
        assertNotNull(album)
        assertEquals("Neon Odyssey", album!!.title)
        assertEquals(2, album.songs.size)
    }

    @Test
    fun toggleFavorite_forAuthenticatedUser_persistsToDataSourceAndUpdatesFlow() = runTest {
        catalogRepository.toggleFavorite("s_01")
        assertEquals(1, dataSource.setFavoriteCalls)
        assertTrue(catalogRepository.getFavorites().first().any { it.id == "s_01" })

        catalogRepository.toggleFavorite("s_01")
        assertEquals(2, dataSource.setFavoriteCalls)
        assertFalse(catalogRepository.getFavorites().first().any { it.id == "s_01" })
    }

    @Test
    fun toggleFavorite_forGuestUser_doesNotWriteToDataSource() = runTest {
        authRepo.userFlow.value = User("guest_1", "guest@melodia.local", "Guest", isGuest = true)
        catalogRepository.toggleFavorite("s_01")
        assertEquals(0, dataSource.setFavoriteCalls)
    }

    @Test
    fun recordPlayHistory_forAuthenticatedUser_updatesHistoryAndCallsDataSource() = runTest {
        catalogRepository.recordPlayHistory("s_02")
        assertEquals(1, dataSource.appendHistoryCalls)
        val history = catalogRepository.getListeningHistory().first()
        assertEquals("s_02", history.first().id)
    }

    @Test
    fun searchSongs_matchesByLinkedGenreNameAndHydratesFromGenresCollection() = runTest {
        val byGenre = catalogRepository.searchSongs("synthwave").first()
        assertEquals(listOf("s_01"), byGenre.map { it.id })
        assertEquals(listOf("Synthwave"), byGenre.first().genres)
        assertEquals(listOf("gen_synth"), byGenre.first().genreIds)
    }

    @Test
    fun recordQualifiedPlay_recordsSongAndArtistForAuthenticatedUser_andSkipsGuest() = runTest {
        val song = dataSource.songsFlow.value.first()
        catalogRepository.recordQualifiedPlay(song)
        assertEquals(1, dataSource.recordQualifiedPlayCalls)
        assertEquals(Triple("u_1", "s_01", "a_01"), dataSource.lastQualifiedPlayTriple)

        authRepo.userFlow.value = User("guest_1", "guest@melodia.local", "Guest", isGuest = true)
        catalogRepository.recordQualifiedPlay(song)
        assertEquals(1, dataSource.recordQualifiedPlayCalls)
    }

    @Test
    fun artistTopSongs_matchesSongsByMultiArtistIds_andEmptyCuratedPlaylistStaysEmpty() = runTest {
        dataSource.artistsFlow.value = dataSource.artistsFlow.value + Artist(
            id = "a_02",
            name = "Synth Kid",
            bio = "Co-artist",
            imageUrl = "",
            monthlyListeners = "500K"
        )
        dataSource.songsFlow.value = dataSource.songsFlow.value + Song(
            id = "s_03",
            title = "Collab Sky",
            artist = "Aurora Waves, Synth Kid",
            artistId = "a_01",
            artistIds = listOf("a_01", "a_02"),
            artists = listOf("Aurora Waves", "Synth Kid"),
            album = "Single",
            albumId = "alb_single",
            durationSec = 195,
            audioUrl = "https://res.cloudinary.com/demo/video/upload/s3.mp3",
            coverUrl = ""
        )
        dataSource.playlistsFlow.value = listOf(
            Playlist(
                id = "pl_empty",
                name = "Empty Curated",
                description = "",
                coverUrl = "",
                songs = emptyList()
            )
        )

        val coArtist = catalogRepository.getArtistById("a_02").first()
        assertNotNull(coArtist)
        assertEquals(listOf("s_03"), coArtist!!.topSongs.map { it.id })

        val mixes = catalogRepository.getCuratedMixes().first()
        assertEquals(1, mixes.size)
        assertTrue(mixes.first().songs.isEmpty())
    }

    @Test
    fun toggleFollowArtist_forAuthenticatedUser_persistsAndUpdatesArtistsFlow_andSkipsGuest() = runTest {
        assertFalse(catalogRepository.getArtistById("a_01").first()!!.isFollowed)

        catalogRepository.toggleFollowArtist("a_01")
        assertEquals(1, dataSource.setFollowArtistCalls)
        assertTrue(catalogRepository.getArtistById("a_01").first()!!.isFollowed)

        catalogRepository.toggleFollowArtist("a_01")
        assertEquals(2, dataSource.setFollowArtistCalls)
        assertFalse(catalogRepository.getArtistById("a_01").first()!!.isFollowed)

        authRepo.userFlow.value = User("guest_1", "guest@melodia.local", "Guest", isGuest = true)
        catalogRepository.toggleFollowArtist("a_01")
        assertEquals(2, dataSource.setFollowArtistCalls)
    }

    @Test
    fun recentSearches_saveAndClearForAuthenticatedUser_andSkipGuestOrShortTerms() = runTest {
        catalogRepository.saveRecentSearch("a")
        assertEquals(0, dataSource.saveRecentSearchCalls)

        catalogRepository.saveRecentSearch("  Midnight Echoes  ")
        assertEquals(1, dataSource.saveRecentSearchCalls)
        assertEquals(listOf("Midnight Echoes"), catalogRepository.getRecentSearches().first())

        catalogRepository.clearRecentSearches()
        assertEquals(1, dataSource.clearRecentSearchesCalls)
        assertTrue(catalogRepository.getRecentSearches().first().isEmpty())

        authRepo.userFlow.value = User("guest_1", "guest@melodia.local", "Guest", isGuest = true)
        catalogRepository.saveRecentSearch("Aurora")
        assertEquals(1, dataSource.saveRecentSearchCalls)
    }

    @Test
    fun recentSearches_withLocalStore_persistsImmediatelyAndSupportsGuestAndRemote() = runTest {
        val fakeLocal = object : RecentSearchLocalStore {
            private val backing = MutableStateFlow<Map<String, List<String>>>(emptyMap())
            override fun observeRecentSearches(scopeKey: String): Flow<List<String>> =
                MutableStateFlow(backing.value[scopeKey].orEmpty()).let {
                    kotlinx.coroutines.flow.flow {
                        backing.collect { emit(it[scopeKey].orEmpty()) }
                    }
                }

            override suspend fun saveRecentSearch(scopeKey: String, term: String) {
                val current = backing.value[scopeKey].orEmpty()
                val next = (listOf(term) + current.filterNot { it.equals(term, ignoreCase = true) }).take(8)
                backing.value = backing.value + (scopeKey to next)
            }

            override suspend fun clearRecentSearches(scopeKey: String) {
                backing.value = backing.value - scopeKey
            }
        }
        val repoWithLocal = CatalogRepositoryImpl(dataSource, authRepo, localRecentSearchStore = fakeLocal)

        repoWithLocal.saveRecentSearch("Synthwave")
        repoWithLocal.saveRecentSearch("Aurora Waves")
        assertEquals(listOf("Aurora Waves", "Synthwave"), repoWithLocal.getRecentSearches().first())

        authRepo.userFlow.value = User("guest_1", "guest@melodia.local", "Guest", isGuest = true)
        repoWithLocal.saveRecentSearch("Guest Query")
        assertEquals(listOf("Guest Query"), repoWithLocal.getRecentSearches().first())

        repoWithLocal.clearRecentSearches()
        assertTrue(repoWithLocal.getRecentSearches().first().isEmpty())
    }

    @Test
    fun getListeningHistoryEntries_preservesTimestampsAndClearsHistory() = runTest {
        val t1 = 1_700_000_100_000L
        val t2 = 1_700_000_200_000L
        dataSource.historyRecordsFlow.value = listOf(
            RawHistoryRecord("s_02", t2),
            RawHistoryRecord("s_01", t1)
        )

        val entries = catalogRepository.getListeningHistoryEntries().first()
        assertEquals(2, entries.size)
        assertEquals("s_02", entries[0].song.id)
        assertEquals(t2, entries[0].playedAtEpochMs)
        assertEquals("s_01", entries[1].song.id)
        assertEquals(t1, entries[1].playedAtEpochMs)

        catalogRepository.clearListeningHistory()
        assertEquals(1, dataSource.clearHistoryCalls)
        assertTrue(catalogRepository.getListeningHistoryEntries().first().isEmpty())

        authRepo.userFlow.value = User("guest_1", "guest@melodia.local", "Guest", isGuest = true)
        catalogRepository.clearListeningHistory()
        assertEquals(1, dataSource.clearHistoryCalls)
    }

    @Test
    fun refreshCatalog_delegatesToDataSource() = runTest {
        catalogRepository.refreshCatalog()
        assertEquals(1, dataSource.refreshCatalogCalls)
    }

    @Test
    fun artistStudioCrud_enforcesOwnershipAndCascadesOnlyEditableSongs() = runTest {
        authRepo.userFlow.value = User(
            id = "u_art",
            email = "artist@example.com",
            displayName = "Aurora Waves",
            role = "artist",
            artistId = "a_01"
        )
        val ownedSong = dataSource.songsFlow.value[0].copy(id = "s_01", ownerUid = "u_art")
        val adminOwnedSong = dataSource.songsFlow.value[1].copy(id = "s_02", ownerUid = "u_admin")
        dataSource.songsFlow.value = listOf(ownedSong, adminOwnedSong)

        val editOwned = catalogRepository.updateArtistSong(
            song = ownedSong,
            title = "Midnight Echoes v2",
            albumName = "Neon Odyssey",
            albumId = "al_01",
            durationSec = 225,
            audioUrl = ownedSong.audioUrl,
            coverUrl = ownedSong.coverUrl,
            lyrics = null,
            releaseDateMs = null,
            genreIds = emptyList(),
            genres = emptyList()
        )
        assertTrue(editOwned.isSuccess)
        assertEquals(listOf("s_01"), dataSource.updatedSongIds)

        val editAdminOwned = catalogRepository.updateArtistSong(
            song = adminOwnedSong,
            title = "Hacked",
            albumName = "Neon Odyssey",
            albumId = "al_01",
            durationSec = 210,
            audioUrl = adminOwnedSong.audioUrl,
            coverUrl = adminOwnedSong.coverUrl,
            lyrics = null,
            releaseDateMs = null,
            genreIds = emptyList(),
            genres = emptyList()
        )
        assertTrue(editAdminOwned.isFailure)

        val deleteAdminOwned = catalogRepository.deleteArtistSong(adminOwnedSong)
        assertTrue(deleteAdminOwned.isFailure)
        assertTrue(dataSource.deletedSongIds.isEmpty())

        val album = dataSource.albumsFlow.value.first()
        val albumUpdate = catalogRepository.updateArtistAlbum(
            album = album,
            title = "Neon Odyssey Deluxe",
            coverUrl = album.coverUrl,
            releaseYear = 2025,
            recordLabel = "Melodia Records"
        )
        assertTrue(albumUpdate.isSuccess)
        assertEquals(listOf("s_01"), dataSource.lastCascadedAlbumSongIds)

        val blockedAlbumDelete = catalogRepository.deleteArtistAlbum("al_01")
        assertTrue(blockedAlbumDelete.isFailure)
        assertTrue(dataSource.deletedAlbumIds.isEmpty())

        val artist = dataSource.artistsFlow.value.first()
        val profileUpdate = catalogRepository.updateArtistProfile(
            artist = artist,
            name = "Aurora Prime",
            bio = "Updated bio",
            imageUrl = artist.imageUrl
        )
        assertTrue(profileUpdate.isSuccess)
        assertEquals(setOf("s_01"), dataSource.lastProfileCascadedSongUpdates.keys)
        assertEquals("Aurora Prime", dataSource.lastProfileCascadedSongUpdates["s_01"]?.first)
        assertEquals(listOf("al_01"), dataSource.lastProfileCascadedAlbumIds)
    }

    @Test
    fun artistSongCreateAndUpdate_boundAlbumIdAndRejectOverLimitInputs() = runTest {
        authRepo.userFlow.value = User(
            id = "u_art",
            email = "artist@example.com",
            displayName = "Aurora Waves",
            role = "artist",
            artistId = "a_01"
        )
        val longAlbum = "Long Custom Album Name ".repeat(6).trim() // ~137 chars <= 200
        val created = catalogRepository.createArtistSong(
            title = "Bounded Track",
            artistName = "Aurora Waves",
            albumName = longAlbum,
            albumId = "",
            durationSec = 200,
            audioUrl = "https://res.cloudinary.com/demo/video/upload/bounded.mp3",
            coverUrl = "",
            lyrics = "a".repeat(20_000),
            releaseDateMs = null,
            genreIds = (1..20).map { "g$it" },
            genres = (1..20).map { "Genre $it" }
        )
        assertTrue(created.isSuccess)
        val createdSong = dataSource.createdSongs.single()
        assertTrue(createdSong.albumId.startsWith("alb_"))
        assertTrue(createdSong.albumId.length <= 100)

        val tooLongLyrics = catalogRepository.createArtistSong(
            title = "Too Many Lyrics",
            artistName = "Aurora Waves",
            albumName = "Single",
            albumId = "",
            durationSec = 200,
            audioUrl = "https://res.cloudinary.com/demo/video/upload/bounded.mp3",
            coverUrl = "",
            lyrics = "a".repeat(20_001),
            releaseDateMs = null,
            genreIds = emptyList(),
            genres = emptyList()
        )
        assertTrue(tooLongLyrics.isFailure)

        val tooManyGenres = catalogRepository.createArtistSong(
            title = "Too Many Genres",
            artistName = "Aurora Waves",
            albumName = "Single",
            albumId = "",
            durationSec = 200,
            audioUrl = "https://res.cloudinary.com/demo/video/upload/bounded.mp3",
            coverUrl = "",
            lyrics = null,
            releaseDateMs = null,
            genreIds = (1..21).map { "g$it" },
            genres = (1..21).map { "Genre $it" }
        )
        assertTrue(tooManyGenres.isFailure)
        assertEquals(1, dataSource.createdSongs.size)
    }

    @Test
    fun loadMoreSongsAndCopyrightReport_delegateToDataSource() = runTest {
        val song = dataSource.songsFlow.value.first()
        catalogRepository.loadMoreSongs()
        val reportResult = catalogRepository.submitCopyrightReport(
            song = song,
            reason = "copyright_infringement",
            details = "Original track belongs to our label.",
            contactEmail = "legal@example.com"
        )

        assertEquals(1, dataSource.loadMoreSongsCalls)
        assertTrue(reportResult.isSuccess)
        assertEquals(
            listOf(Triple("s_01", "copyright_infringement", "Original track belongs to our label.")),
            dataSource.submittedReports
        )
    }
}
