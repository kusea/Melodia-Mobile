package com.melodia.app.data.repository

import com.melodia.app.data.remote.firebase.CatalogDataSource
import com.melodia.app.data.remote.firebase.FirestoreCatalogDataSource
import com.melodia.app.domain.model.Album
import com.melodia.app.domain.model.Artist
import com.melodia.app.domain.model.Genre
import com.melodia.app.domain.model.Playlist
import com.melodia.app.domain.model.Song
import com.melodia.app.domain.repository.AuthRepository
import com.melodia.app.domain.repository.CatalogRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogRepositoryImpl(
    private val catalogDataSource: CatalogDataSource = FirestoreCatalogDataSource(),
    private val authRepository: AuthRepository,
    private val downloadedSongIdsFlow: Flow<Set<String>> = flowOf(emptySet())
) : CatalogRepository {

    private val favoriteIdsFlow: Flow<Set<String>> = authRepository.getCurrentUser()
        .flatMapLatest { user ->
            if (user == null || user.isGuest) flowOf(emptySet())
            else catalogDataSource.observeFavoriteIds(user.id)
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
        albumsFlow
    ) { artists, songs, albums ->
        artists.map { artist ->
            val artistSongs = songs.filter { it.artistId == artist.id }
            val artistAlbums = albums.filter { it.artistId == artist.id }
            artist.copy(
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
            val hydrated = pl.songs.mapNotNull { byId[it.id] ?: it }
            pl.copy(
                songs = if (hydrated.isNotEmpty()) hydrated else songs.take(4),
                songCount = if (hydrated.isNotEmpty()) hydrated.size else pl.songCount
            )
        }
    }

    private val historyFlow: Flow<List<Song>> = authRepository.getCurrentUser()
        .flatMapLatest { user ->
            if (user == null || user.isGuest) flowOf(emptyList())
            else catalogDataSource.observeHistorySongIds(user.id)
        }
        .combine(songsFlow) { historyIds, songs ->
            val byId = songs.associateBy { it.id }
            historyIds.mapNotNull { byId[it] }
        }

    override fun getAllSongs(): Flow<List<Song>> = songsFlow

    override fun getQuickPicks(): Flow<List<Song>> = songsFlow.map { it.take(10) }

    override fun getJumpBackIn(): Flow<List<Song>> = songsFlow.map { list ->
        if (list.size > 2) list.drop(2).take(6) else list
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

    override fun getListeningHistory(): Flow<List<Song>> = historyFlow

    override suspend fun recordPlayHistory(songId: String) {
        val user = authRepository.getCurrentUser().firstOrNull() ?: return
        if (user.isGuest) return
        catalogDataSource.appendHistory(user.id, songId)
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
}
