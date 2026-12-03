package com.melodia.app.data.repository

import com.melodia.app.data.remote.firebase.FirestorePlaylistDataSource
import com.melodia.app.data.remote.firebase.PlaylistDataSource
import com.melodia.app.data.remote.firebase.StoredPlaylist
import com.melodia.app.domain.model.Playlist
import com.melodia.app.domain.repository.AddSongOutcome
import com.melodia.app.domain.repository.AuthRepository
import com.melodia.app.domain.repository.CatalogRepository
import com.melodia.app.domain.repository.PlaylistRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistRepositoryImpl(
    private val playlistDataSource: PlaylistDataSource = FirestorePlaylistDataSource(),
    private val authRepository: AuthRepository,
    private val catalogRepository: CatalogRepository
) : PlaylistRepository {

    private val storedPlaylistsFlow: Flow<List<StoredPlaylist>> = authRepository.getCurrentUser()
        .distinctUntilChangedBy { it?.id to it?.isGuest }
        .flatMapLatest { user ->
            if (user == null || user.isGuest) flowOf(emptyList())
            else playlistDataSource.observeUserPlaylists(user.id)
        }

    private val playlistsFlow: Flow<List<Playlist>> = combine(
        storedPlaylistsFlow,
        catalogRepository.getAllSongs()
    ) { stored, allSongs ->
        val byId = allSongs.associateBy { it.id }
        stored.map { sp ->
            val resolvedSongs = sp.songIds.mapNotNull { byId[it] }
            Playlist(
                id = sp.id,
                name = sp.name,
                description = sp.description,
                coverUrl = sp.coverUrl.ifBlank {
                    resolvedSongs.firstOrNull()?.coverUrl.orEmpty()
                },
                creatorName = sp.creatorName,
                isPublic = sp.isPublic,
                isAutoSync = true,
                songCount = resolvedSongs.size,
                durationSec = resolvedSongs.sumOf { it.durationSec },
                songs = resolvedSongs
            )
        }
    }

    override fun getUserPlaylists(): Flow<List<Playlist>> = playlistsFlow

    override fun getPlaylistById(id: String): Flow<Playlist?> = playlistsFlow.map { list ->
        list.find { it.id == id }
    }

    override suspend fun createPlaylist(
        name: String,
        description: String,
        isPublic: Boolean,
        initialSongIds: List<String>
    ): Playlist {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty() && cleanName.length <= 100) {
            "Playlist name must be between 1 and 100 characters"
        }
        val cleanDescription = description.trim()
        require(cleanDescription.length <= 1000) {
            "Playlist description must be 1000 characters or less"
        }
        val cleanSongIds = initialSongIds.filter { it.isNotBlank() }
        require(cleanSongIds.size <= 500) {
            "Playlist cannot exceed 500 tracks"
        }
        val user = authRepository.getCurrentUser().firstOrNull()
        require(user != null && !user.isGuest) {
            "Sign in required to create playlists"
        }

        val resolvedSongs = if (cleanSongIds.isEmpty()) {
            emptyList()
        } else {
            val byId = catalogRepository.getAllSongs().firstOrNull().orEmpty().associateBy { it.id }
            cleanSongIds.mapNotNull { byId[it] }
        }

        val stored = StoredPlaylist(
            id = "pl_${UUID.randomUUID().toString().take(8)}",
            name = cleanName,
            description = cleanDescription,
            coverUrl = "",
            creatorName = user.displayName.ifBlank { "You" },
            isPublic = isPublic,
            songIds = cleanSongIds
        )
        playlistDataSource.createPlaylist(user.id, stored)
        return Playlist(
            id = stored.id,
            name = stored.name,
            description = stored.description,
            coverUrl = resolvedSongs.firstOrNull()?.coverUrl.orEmpty(),
            creatorName = stored.creatorName,
            isPublic = stored.isPublic,
            isAutoSync = true,
            songCount = resolvedSongs.size,
            durationSec = resolvedSongs.sumOf { it.durationSec },
            songs = resolvedSongs
        )
    }

    override suspend fun renamePlaylist(playlistId: String, newName: String): Result<Unit> {
        val cleanName = newName.trim()
        if (cleanName.isEmpty() || cleanName.length > 100) {
            return Result.failure(IllegalArgumentException("Playlist name must be between 1 and 100 characters"))
        }
        val user = authRepository.getCurrentUser().firstOrNull()
        if (user == null || user.isGuest) {
            return Result.failure(IllegalStateException("Sign in required to rename playlists"))
        }
        return runCatching {
            playlistDataSource.renamePlaylist(user.id, playlistId, cleanName)
        }
    }

    override suspend fun updatePlaylist(
        playlistId: String,
        name: String,
        description: String,
        isPublic: Boolean
    ): Result<Unit> {
        val cleanName = name.trim()
        if (cleanName.isEmpty() || cleanName.length > 100) {
            return Result.failure(IllegalArgumentException("Playlist name must be between 1 and 100 characters"))
        }
        val cleanDescription = description.trim()
        if (cleanDescription.length > 1000) {
            return Result.failure(IllegalArgumentException("Playlist description must be 1000 characters or less"))
        }
        val user = authRepository.getCurrentUser().firstOrNull()
        if (user == null || user.isGuest) {
            return Result.failure(IllegalStateException("Sign in required to update playlists"))
        }
        return runCatching {
            playlistDataSource.updatePlaylist(user.id, playlistId, cleanName, cleanDescription, isPublic)
        }
    }

    override suspend fun reorderPlaylistSongs(
        playlistId: String,
        fromIndex: Int,
        toIndex: Int
    ): Result<Unit> {
        val user = authRepository.getCurrentUser().firstOrNull()
        if (user == null || user.isGuest) {
            return Result.failure(IllegalStateException("Sign in required to reorder playlists"))
        }
        val target = storedPlaylistsFlow.first().find { it.id == playlistId }
            ?: return Result.failure(NoSuchElementException("Playlist not found"))
        if (fromIndex !in target.songIds.indices || toIndex !in target.songIds.indices) {
            return Result.failure(
                IndexOutOfBoundsException("Invalid reorder index: from=$fromIndex, to=$toIndex, size=${target.songIds.size}")
            )
        }
        if (fromIndex == toIndex) {
            return Result.success(Unit)
        }
        val mutable = target.songIds.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        return runCatching {
            playlistDataSource.updatePlaylistSongs(user.id, playlistId, mutable)
        }
    }

    override suspend fun deletePlaylist(playlistId: String): Result<Unit> {
        val user = authRepository.getCurrentUser().firstOrNull()
        if (user == null || user.isGuest) {
            return Result.failure(IllegalStateException("Sign in required to delete playlists"))
        }
        return runCatching {
            playlistDataSource.deletePlaylist(user.id, playlistId)
        }
    }

    override suspend fun addSongToPlaylist(
        playlistId: String,
        songId: String,
        allowDuplicate: Boolean
    ): AddSongOutcome {
        val user = authRepository.getCurrentUser().firstOrNull()
        if (user == null || user.isGuest) return AddSongOutcome.GUEST_BLOCKED

        val target = storedPlaylistsFlow.first().find { it.id == playlistId }
            ?: return AddSongOutcome.PLAYLIST_NOT_FOUND

        if (target.songIds.size >= 500) {
            return AddSongOutcome.PLAYLIST_FULL
        }

        if (!allowDuplicate && target.songIds.contains(songId)) {
            return AddSongOutcome.DUPLICATE_EXISTS
        }

        val updatedIds = target.songIds + songId
        playlistDataSource.updatePlaylistSongs(user.id, playlistId, updatedIds)
        return AddSongOutcome.ADDED
    }

    override suspend fun removeSongFromPlaylist(playlistId: String, songId: String) {
        val user = authRepository.getCurrentUser().firstOrNull() ?: return
        if (user.isGuest) return
        val target = storedPlaylistsFlow.first().find { it.id == playlistId } ?: return
        val index = target.songIds.indexOfFirst { it == songId }
        if (index == -1) return
        val mutable = target.songIds.toMutableList()
        mutable.removeAt(index)
        playlistDataSource.updatePlaylistSongs(user.id, playlistId, mutable)
    }

    override suspend fun removeSongAt(playlistId: String, index: Int) {
        val user = authRepository.getCurrentUser().firstOrNull() ?: return
        if (user.isGuest) return
        val target = storedPlaylistsFlow.first().find { it.id == playlistId } ?: return
        if (index !in target.songIds.indices) return
        val mutable = target.songIds.toMutableList()
        mutable.removeAt(index)
        playlistDataSource.updatePlaylistSongs(user.id, playlistId, mutable)
    }
}
