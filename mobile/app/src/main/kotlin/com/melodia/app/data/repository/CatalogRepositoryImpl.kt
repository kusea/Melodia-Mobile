package com.melodia.app.data.repository

import com.melodia.app.data.local.preferences.RecentSearchLocalStore
import com.melodia.app.data.remote.firebase.CatalogDataSource
import com.melodia.app.data.remote.firebase.FirestoreCatalogDataSource
import com.melodia.app.domain.model.Album
import com.melodia.app.domain.model.Artist
import com.melodia.app.domain.model.Genre
import com.melodia.app.domain.model.HistoryEntry
import com.melodia.app.domain.model.Playlist
import com.melodia.app.domain.model.Song
import com.melodia.app.domain.model.SonicChemistryMatch
import com.melodia.app.domain.repository.AuthRepository
import com.melodia.app.domain.repository.CatalogRepository
import com.melodia.app.domain.repository.CatalogSyncStatus
import com.melodia.app.presentation.admin.ArtistStudioValidator
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogRepositoryImpl(
    private val catalogDataSource: CatalogDataSource = FirestoreCatalogDataSource(),
    private val authRepository: AuthRepository,
    private val downloadedSongIdsFlow: Flow<Set<String>> = flowOf(emptySet()),
    private val localRecentSearchStore: RecentSearchLocalStore? = null
) : CatalogRepository {

    private val favoriteIdsFlow: Flow<Set<String>> = authRepository.getCurrentUser()
        .distinctUntilChangedBy { it?.id to it?.isGuest }
        .flatMapLatest { user ->
            if (user == null || user.isGuest) flowOf(emptySet())
            else catalogDataSource.observeFavoriteIds(user.id)
        }

    private val followedArtistIdsFlow: Flow<Set<String>> = authRepository.getCurrentUser()
        .distinctUntilChangedBy { it?.id to it?.isGuest }
        .flatMapLatest { user ->
            if (user == null || user.isGuest) flowOf(emptySet())
            else catalogDataSource.observeFollowedArtistIds(user.id)
        }

    private val recentSearchesFlow: Flow<List<String>> = authRepository.getCurrentUser()
        .distinctUntilChangedBy { it?.id to it?.isGuest }
        .flatMapLatest { user ->
            val scopeKey = if (user == null || user.isGuest) "guest" else user.id
            val localFlow = localRecentSearchStore?.observeRecentSearches(scopeKey) ?: flowOf(emptyList())
            val remoteFlow = if (user == null || user.isGuest) {
                flowOf(emptyList())
            } else {
                catalogDataSource.observeRecentSearches(user.id)
            }
            combine(localFlow, remoteFlow) { local, remote ->
                (local + remote)
                    .map { it.trim() }
                    .filter { it.length >= 2 }
                    .distinctBy { it.lowercase() }
                    .take(8)
            }
        }

    private val genresFlow: Flow<List<Genre>> = catalogDataSource.observeGenres()

    private val songsFlow: Flow<List<Song>> = combine(
        catalogDataSource.observeSongs(),
        genresFlow,
        favoriteIdsFlow,
        downloadedSongIdsFlow
    ) { songs, genres, favIds, downloadedIds ->
        val genreById = genres.associateBy { it.id }
        songs.map { song ->
            val linkedGenres = genres.filter { it.songIds.contains(song.id) }
            val mergedGenreIds = (song.genreIds + linkedGenres.map { it.id }).distinct()
            val mergedGenreNames = (
                song.genres +
                    song.genreIds.mapNotNull { genreById[it]?.name } +
                    linkedGenres.map { it.name }
                ).distinct()
            song.copy(
                isFavorite = favIds.contains(song.id),
                isDownloaded = downloadedIds.contains(song.id),
                genreIds = mergedGenreIds,
                genres = mergedGenreNames
            )
        }
    }

    private val albumsFlow: Flow<List<Album>> = combine(
        catalogDataSource.observeAlbums(),
        songsFlow
    ) { albums, songs ->
        albums.map { album ->
            val albumSongs = songs.filter { it.albumId == album.id }
            album.copy(
                songs = if (albumSongs.isNotEmpty()) albumSongs else album.songs,
                trackCount = if (albumSongs.isNotEmpty()) albumSongs.size else album.trackCount
            )
        }
    }

    private val artistsFlow: Flow<List<Artist>> = combine(
        catalogDataSource.observeArtists(),
        songsFlow,
        albumsFlow,
        followedArtistIdsFlow
    ) { artists, songs, albums, followedIds ->
        artists.map { artist ->
            val artistSongs = songs.filter {
                it.artistId == artist.id || it.artistIds.contains(artist.id)
            }
            val artistAlbums = albums.filter { it.artistId == artist.id }
            artist.copy(
                isFollowed = followedIds.contains(artist.id),
                topSongs = if (artistSongs.isNotEmpty()) artistSongs else artist.topSongs,
                albums = if (artistAlbums.isNotEmpty()) artistAlbums else artist.albums
            )
        }
    }

    private val curatedPlaylistsFlow: Flow<List<Playlist>> = combine(
        catalogDataSource.observeCuratedPlaylists(),
        songsFlow
    ) { playlists, songs ->
        val byId = songs.associateBy { it.id }
        playlists.map { pl ->
            val hydrated = pl.songs.mapNotNull { byId[it.id] }
            pl.copy(
                songs = hydrated,
                songCount = hydrated.size,
                durationSec = hydrated.sumOf { it.durationSec }
            )
        }
    }

    private val historyFlow: Flow<List<Song>> = authRepository.getCurrentUser()
        .distinctUntilChangedBy { it?.id to it?.isGuest }
        .flatMapLatest { user ->
            if (user == null || user.isGuest) flowOf(emptyList())
            else catalogDataSource.observeHistorySongIds(user.id)
        }
        .combine(songsFlow) { historyIds, songs ->
            val byId = songs.associateBy { it.id }
            historyIds.mapNotNull { byId[it] }
        }

    private val historyEntriesFlow: Flow<List<HistoryEntry>> = authRepository.getCurrentUser()
        .distinctUntilChangedBy { it?.id to it?.isGuest }
        .flatMapLatest { user ->
            if (user == null || user.isGuest) flowOf(emptyList())
            else catalogDataSource.observeHistoryRecords(user.id)
        }
        .combine(songsFlow) { records, songs ->
            val byId = songs.associateBy { it.id }
            records.mapNotNull { record ->
                byId[record.songId]?.let { song ->
                    HistoryEntry(song = song, playedAtEpochMs = record.playedAtEpochMs)
                }
            }
        }

    override fun getCatalogSyncStatus(): Flow<CatalogSyncStatus> = catalogDataSource.observeCatalogStatus()

    override suspend fun refreshCatalog() {
        catalogDataSource.refreshCatalog()
    }

    override suspend fun loadMoreSongs() {
        catalogDataSource.loadMoreSongs()
    }

    override suspend fun submitCopyrightReport(
        song: Song,
        reason: String,
        details: String,
        contactEmail: String
    ): Result<Unit> = catalogDataSource.submitCopyrightReport(song, reason, details, contactEmail)

    override fun getAllSongs(): Flow<List<Song>> = songsFlow

    override fun getAllAlbums(): Flow<List<Album>> = albumsFlow

    override fun getQuickPicks(): Flow<List<Song>> = combine(
        songsFlow,
        authRepository.getCurrentUser(),
        historyFlow
    ) { songs, user, history ->
        RecommendationEngine.buildQuickPicks(songs, user?.preferredGenres.orEmpty(), history)
    }

    override fun getJumpBackIn(): Flow<List<Song>> = combine(
        songsFlow,
        authRepository.getCurrentUser(),
        historyFlow
    ) { songs, user, history ->
        RecommendationEngine.buildJumpBackIn(songs, user?.preferredGenres.orEmpty(), history)
    }

    override fun getNewReleases(): Flow<List<Song>> = songsFlow.map { songs ->
        RecommendationEngine.buildNewReleases(songs)
    }

    override fun getSonicChemistry(): Flow<SonicChemistryMatch?> = combine(
        songsFlow,
        authRepository.getCurrentUser(),
        historyFlow
    ) { songs, user, history ->
        RecommendationEngine.buildSonicChemistry(songs, user?.preferredGenres.orEmpty(), history)
    }

    override fun getPopularArtists(): Flow<List<Artist>> = artistsFlow

    override fun getCuratedMixes(): Flow<List<Playlist>> = curatedPlaylistsFlow

    override fun getGenres(): Flow<List<Genre>> = genresFlow

    override fun searchSongs(query: String): Flow<List<Song>> = songsFlow.map { list ->
        val q = query.trim()
        if (q.isBlank()) emptyList()
        else list.filter {
            it.title.contains(q, ignoreCase = true) ||
                it.artist.contains(q, ignoreCase = true) ||
                it.artists.any { a -> a.contains(q, ignoreCase = true) } ||
                it.album.contains(q, ignoreCase = true) ||
                it.genres.any { genre -> genre.contains(q, ignoreCase = true) }
        }
    }

    override fun searchArtists(query: String): Flow<List<Artist>> = artistsFlow.map { list ->
        val q = query.trim()
        if (q.isBlank()) emptyList()
        else list.filter { it.name.contains(q, ignoreCase = true) }
    }

    override fun searchAlbums(query: String): Flow<List<Album>> = albumsFlow.map { list ->
        val q = query.trim()
        if (q.isBlank()) emptyList()
        else list.filter {
            it.title.contains(q, ignoreCase = true) ||
                it.artist.contains(q, ignoreCase = true)
        }
    }

    override fun searchPlaylists(query: String): Flow<List<Playlist>> = curatedPlaylistsFlow.map { list ->
        val q = query.trim()
        if (q.isBlank()) emptyList()
        else list.filter { it.name.contains(q, ignoreCase = true) }
    }

    override fun getSongById(id: String): Flow<Song?> = songsFlow.map { list ->
        list.find { it.id == id }
    }

    override fun getArtistById(id: String): Flow<Artist?> = artistsFlow.map { list ->
        list.find { it.id == id }
    }

    override fun getAlbumById(id: String): Flow<Album?> = albumsFlow.map { list ->
        list.find { it.id == id }
    }

    override fun getFavorites(): Flow<List<Song>> = songsFlow.map { list ->
        list.filter { it.isFavorite }
    }

    override suspend fun toggleFavorite(songId: String) {
        val user = authRepository.getCurrentUser().firstOrNull() ?: return
        if (user.isGuest) return

        val currentlyFav = favoriteIdsFlow.first().contains(songId)
        catalogDataSource.setFavorite(user.id, songId, !currentlyFav)
    }

    override suspend fun toggleFollowArtist(artistId: String) {
        val user = authRepository.getCurrentUser().firstOrNull() ?: return
        if (user.isGuest) return

        val currentlyFollowed = followedArtistIdsFlow.first().contains(artistId)
        catalogDataSource.setFollowArtist(user.id, artistId, !currentlyFollowed)
    }

    override fun getRecentSearches(): Flow<List<String>> = recentSearchesFlow

    override suspend fun saveRecentSearch(term: String) {
        val clean = term.trim().take(100)
        if (clean.length < 2) return
        val user = authRepository.getCurrentUser().firstOrNull()
        val scopeKey = if (user == null || user.isGuest) "guest" else user.id
        localRecentSearchStore?.saveRecentSearch(scopeKey, clean)
        if (user != null && !user.isGuest) {
            runCatching { catalogDataSource.saveRecentSearch(user.id, clean) }
        }
    }

    override suspend fun clearRecentSearches() {
        val user = authRepository.getCurrentUser().firstOrNull()
        val scopeKey = if (user == null || user.isGuest) "guest" else user.id
        localRecentSearchStore?.clearRecentSearches(scopeKey)
        if (user != null && !user.isGuest) {
            runCatching { catalogDataSource.clearRecentSearches(user.id) }
        }
    }

    override fun getListeningHistory(): Flow<List<Song>> = historyFlow

    override fun getListeningHistoryEntries(): Flow<List<HistoryEntry>> = historyEntriesFlow

    override suspend fun recordPlayHistory(songId: String) {
        val user = authRepository.getCurrentUser().firstOrNull() ?: return
        if (user.isGuest) return
        catalogDataSource.appendHistory(user.id, songId)
    }

    override suspend fun clearListeningHistory() {
        val user = authRepository.getCurrentUser().firstOrNull() ?: return
        if (user.isGuest) return
        catalogDataSource.clearHistory(user.id)
    }

    override suspend fun recordQualifiedPlay(song: Song) {
        val user = authRepository.getCurrentUser().firstOrNull() ?: return
        if (user.isGuest) return
        catalogDataSource.recordQualifiedPlay(
            uid = user.id,
            songId = song.id,
            artistId = song.artistId
        )
    }

    private suspend fun requireLinkedArtist(): Pair<String, String> {
        val user = authRepository.getCurrentUser().firstOrNull()
            ?: throw IllegalStateException("Sign in required.")
        if (user.isGuest || user.role != "artist") {
            throw SecurityException("Only artist accounts can modify Artist Studio content.")
        }
        val artistId = user.artistId?.trim().orEmpty()
        if (artistId.isEmpty()) {
            throw IllegalStateException("Your Artist account does not have a linked artistId yet.")
        }
        return user.id to artistId
    }

    override suspend fun createArtistSong(
        title: String,
        artistName: String,
        albumName: String,
        albumId: String,
        durationSec: Int,
        audioUrl: String,
        coverUrl: String,
        lyrics: String?,
        releaseDateMs: Long?,
        genreIds: List<String>,
        genres: List<String>
    ): Result<String> = runCatching {
        val (uid, artistId) = requireLinkedArtist()
        val cleanArtist = artistName.trim()
        val resolvedAlbumName = albumName.trim().ifBlank { "Single" }
        val resolvedAlbumId = albumId.trim().ifBlank {
            ArtistStudioValidator.buildAlbumId(resolvedAlbumName)
        }
        val validationError = ArtistStudioValidator.validateSongInput(
            title = title,
            artist = cleanArtist,
            durationSec = durationSec,
            audioUrl = audioUrl,
            coverUrl = coverUrl,
            album = resolvedAlbumName,
            albumId = resolvedAlbumId,
            lyrics = lyrics,
            genreIds = genreIds,
            genres = genres
        )
        if (validationError != null) {
            throw IllegalArgumentException(validationError)
        }
        val song = Song(
            id = "",
            title = title.trim(),
            artist = cleanArtist,
            artistId = artistId,
            album = resolvedAlbumName,
            albumId = resolvedAlbumId,
            durationSec = durationSec,
            audioUrl = audioUrl.trim(),
            coverUrl = coverUrl.trim(),
            isLossless = false,
            bitrateKbps = 320,
            lyrics = lyrics?.trim()?.ifBlank { null },
            playCount = 0L,
            releaseDateMs = releaseDateMs,
            genreIds = genreIds,
            genres = genres,
            artistIds = listOf(artistId),
            artists = listOf(cleanArtist),
            ownerUid = uid
        )
        catalogDataSource.createArtistSong(song, uid)
    }

    override suspend fun updateArtistSong(
        song: Song,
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
    ): Result<Unit> = runCatching {
        val (uid, artistId) = requireLinkedArtist()
        if (!ArtistStudioValidator.canArtistModifySong(song, uid, artistId)) {
            throw SecurityException("This track is admin-managed and cannot be edited.")
        }
        val resolvedAlbumName = albumName.trim().ifBlank { "Single" }
        val resolvedAlbumId = albumId.trim().ifBlank {
            ArtistStudioValidator.buildAlbumId(resolvedAlbumName)
        }
        val validationError = ArtistStudioValidator.validateSongInput(
            title = title,
            artist = song.artist,
            durationSec = durationSec,
            audioUrl = audioUrl,
            coverUrl = coverUrl,
            album = resolvedAlbumName,
            albumId = resolvedAlbumId,
            lyrics = lyrics,
            genreIds = genreIds,
            genres = genres
        )
        if (validationError != null) {
            throw IllegalArgumentException(validationError)
        }
        catalogDataSource.updateArtistSong(
            songId = song.id,
            title = title.trim(),
            albumName = resolvedAlbumName,
            albumId = resolvedAlbumId,
            durationSec = durationSec,
            audioUrl = audioUrl.trim(),
            coverUrl = coverUrl.trim(),
            lyrics = lyrics,
            releaseDateMs = releaseDateMs,
            genreIds = genreIds,
            genres = genres
        )
    }

    override suspend fun deleteArtistSong(song: Song): Result<Unit> = runCatching {
        val (uid, artistId) = requireLinkedArtist()
        if (!ArtistStudioValidator.canArtistModifySong(song, uid, artistId)) {
            throw SecurityException("This track is admin-managed and cannot be deleted.")
        }
        catalogDataSource.deleteArtistSong(song.id)
    }

    override suspend fun createArtistAlbum(
        title: String,
        artistName: String,
        coverUrl: String,
        releaseYear: Int,
        recordLabel: String
    ): Result<String> = runCatching {
        val (_, artistId) = requireLinkedArtist()
        val album = Album(
            id = "",
            title = title.trim(),
            artist = artistName.trim(),
            artistId = artistId,
            coverUrl = coverUrl.trim(),
            releaseYear = releaseYear,
            trackCount = 0,
            durationSec = 0,
            recordLabel = recordLabel.trim()
        )
        catalogDataSource.createArtistAlbum(album)
    }

    override suspend fun updateArtistAlbum(
        album: Album,
        title: String,
        coverUrl: String,
        releaseYear: Int,
        recordLabel: String
    ): Result<Unit> = runCatching {
        val (uid, artistId) = requireLinkedArtist()
        if (album.artistId != artistId) {
            throw SecurityException("You can only edit your own albums.")
        }
        val cleanTitle = title.trim()
        val cascadableSongIds = if (cleanTitle != album.title) {
            ArtistStudioValidator.filterCascadableSongs(songsFlow.first(), artistId, uid)
                .filter { it.albumId == album.id }
                .map { it.id }
        } else {
            emptyList()
        }
        catalogDataSource.updateArtistAlbumAndCascadeSongs(
            albumId = album.id,
            title = cleanTitle,
            coverUrl = coverUrl.trim(),
            releaseYear = releaseYear,
            recordLabel = recordLabel.trim(),
            cascadableSongIds = cascadableSongIds
        )
    }

    override suspend fun deleteArtistAlbum(albumId: String): Result<Unit> = runCatching {
        val (_, artistId) = requireLinkedArtist()
        val currentAlbums = albumsFlow.first()
        val targetAlbum = currentAlbums.find { it.id == albumId }
        if (targetAlbum != null && targetAlbum.artistId != artistId) {
            throw SecurityException("You can only delete your own albums.")
        }
        val allSongs = songsFlow.first()
        if (!ArtistStudioValidator.canDeleteAlbum(albumId, allSongs)) {
            throw IllegalStateException("Move or delete all tracks in this album before deleting it.")
        }
        catalogDataSource.deleteArtistAlbum(albumId)
    }

    override suspend fun updateArtistProfile(
        artist: Artist,
        name: String,
        bio: String,
        imageUrl: String
    ): Result<Unit> = runCatching {
        val (uid, artistId) = requireLinkedArtist()
        if (artist.id != artistId) {
            throw SecurityException("You can only edit your linked artist profile.")
        }
        val cleanName = name.trim()
        val nameChanged = cleanName != artist.name
        val songUpdates = if (nameChanged) {
            ArtistStudioValidator.filterCascadableSongs(songsFlow.first(), artistId, uid)
                .associate { song ->
                    song.id to ArtistStudioValidator.buildCascadedArtistNames(
                        song = song,
                        artistId = artistId,
                        previousArtistName = artist.name,
                        newArtistName = cleanName
                    )
                }
        } else {
            emptyMap()
        }
        val albumIds = if (nameChanged) {
            albumsFlow.first()
                .filter { it.artistId == artistId }
                .map { it.id }
        } else {
            emptyList()
        }
        catalogDataSource.updateArtistProfileAndCascade(
            artistId = artistId,
            name = cleanName,
            bio = bio.trim(),
            imageUrl = imageUrl.trim(),
            songArtistUpdates = songUpdates,
            albumIdsToCascade = albumIds,
            newArtistNameForCascade = if (nameChanged) cleanName else null
        )
    }
}
