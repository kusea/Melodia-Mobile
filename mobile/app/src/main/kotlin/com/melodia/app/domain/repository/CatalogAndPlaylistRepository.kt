package com.melodia.app.domain.repository

import com.melodia.app.domain.model.Album
import com.melodia.app.domain.model.Artist
import com.melodia.app.domain.model.Genre
import com.melodia.app.domain.model.HistoryEntry
import com.melodia.app.domain.model.Playlist
import com.melodia.app.domain.model.Song
import com.melodia.app.domain.model.SonicChemistryMatch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

enum class AddSongOutcome {
    ADDED,
    DUPLICATE_EXISTS,
    PLAYLIST_FULL,
    GUEST_BLOCKED,
    PLAYLIST_NOT_FOUND
}

data class CatalogSyncStatus(
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val hasMoreSongs: Boolean = false,
    val isLoadingMoreSongs: Boolean = false
)

interface CatalogRepository {
    fun getCatalogSyncStatus(): Flow<CatalogSyncStatus> = flowOf(CatalogSyncStatus(isLoading = false))
    suspend fun refreshCatalog() {}
    suspend fun loadMoreSongs() {}
    suspend fun submitCopyrightReport(
        song: Song,
        reason: String,
        details: String,
        contactEmail: String
    ): Result<Unit> = Result.failure(UnsupportedOperationException("Not implemented"))
    fun getAllSongs(): Flow<List<Song>> = getQuickPicks()
    fun getAllAlbums(): Flow<List<Album>> = flowOf(emptyList())
    fun getQuickPicks(): Flow<List<Song>>
    fun getJumpBackIn(): Flow<List<Song>>
    fun getNewReleases(): Flow<List<Song>> = flowOf(emptyList())
    fun getSonicChemistry(): Flow<SonicChemistryMatch?> = flowOf(null)
    fun getPopularArtists(): Flow<List<Artist>>
    fun getCuratedMixes(): Flow<List<Playlist>>
    fun getGenres(): Flow<List<Genre>> = flowOf(emptyList())
    fun searchSongs(query: String): Flow<List<Song>>
    fun searchArtists(query: String): Flow<List<Artist>>
    fun searchAlbums(query: String): Flow<List<Album>>
    fun searchPlaylists(query: String): Flow<List<Playlist>>
    fun getSongById(id: String): Flow<Song?>
    fun getArtistById(id: String): Flow<Artist?>
    fun getAlbumById(id: String): Flow<Album?>
    fun getFavorites(): Flow<List<Song>>
    suspend fun toggleFavorite(songId: String)
    suspend fun toggleFollowArtist(artistId: String) {}
    fun getRecentSearches(): Flow<List<String>> = flowOf(emptyList())
    suspend fun saveRecentSearch(term: String) {}
    suspend fun clearRecentSearches() {}
    fun getListeningHistory(): Flow<List<Song>>
    fun getListeningHistoryEntries(): Flow<List<HistoryEntry>> = flowOf(emptyList())
    suspend fun recordPlayHistory(songId: String)
    suspend fun clearListeningHistory() {}
    suspend fun recordQualifiedPlay(song: Song) {}

    // Artist Studio CRUD
    suspend fun createArtistSong(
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
    ): Result<String> = Result.failure(UnsupportedOperationException("Not implemented"))

    suspend fun updateArtistSong(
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
    ): Result<Unit> = Result.failure(UnsupportedOperationException("Not implemented"))

    suspend fun deleteArtistSong(song: Song): Result<Unit> =
        Result.failure(UnsupportedOperationException("Not implemented"))

    suspend fun createArtistAlbum(
        title: String,
        artistName: String,
        coverUrl: String,
        releaseYear: Int,
        recordLabel: String
    ): Result<String> = Result.failure(UnsupportedOperationException("Not implemented"))

    suspend fun updateArtistAlbum(
        album: Album,
        title: String,
        coverUrl: String,
        releaseYear: Int,
        recordLabel: String
    ): Result<Unit> = Result.failure(UnsupportedOperationException("Not implemented"))

    suspend fun deleteArtistAlbum(albumId: String): Result<Unit> =
        Result.failure(UnsupportedOperationException("Not implemented"))

    suspend fun updateArtistProfile(
        artist: Artist,
        name: String,
        bio: String,
        imageUrl: String
    ): Result<Unit> = Result.failure(UnsupportedOperationException("Not implemented"))
}

interface PlaylistRepository {
    fun getUserPlaylists(): Flow<List<Playlist>>
    fun getPlaylistById(id: String): Flow<Playlist?>
    suspend fun createPlaylist(
        name: String,
        description: String,
        isPublic: Boolean,
        initialSongIds: List<String> = emptyList()
    ): Playlist
    suspend fun renamePlaylist(playlistId: String, newName: String): Result<Unit>
    suspend fun updatePlaylist(
        playlistId: String,
        name: String,
        description: String,
        isPublic: Boolean
    ): Result<Unit>
    suspend fun reorderPlaylistSongs(
        playlistId: String,
        fromIndex: Int,
        toIndex: Int
    ): Result<Unit>
    suspend fun deletePlaylist(playlistId: String): Result<Unit>
    suspend fun addSongToPlaylist(
        playlistId: String,
        songId: String,
        allowDuplicate: Boolean = false
    ): AddSongOutcome
    suspend fun removeSongFromPlaylist(playlistId: String, songId: String)
    suspend fun removeSongAt(playlistId: String, index: Int) {}
}
