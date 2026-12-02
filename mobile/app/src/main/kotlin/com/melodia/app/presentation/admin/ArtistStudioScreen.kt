package com.melodia.app.presentation.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.melodia.app.R
import com.melodia.app.data.remote.firebase.CatalogDataSource
import com.melodia.app.data.remote.firebase.FirestoreCatalogDataSource
import com.melodia.app.domain.model.Album
import com.melodia.app.domain.model.Artist
import com.melodia.app.domain.model.Genre
import com.melodia.app.domain.model.Song
import com.melodia.app.domain.model.User
import com.melodia.app.domain.repository.CatalogRepository
import com.melodia.app.presentation.common.ErrorMessageLocalizer
import com.melodia.app.presentation.common.LanguageTogglePill
import com.melodia.app.presentation.theme.CyanAccent
import com.melodia.app.presentation.theme.HiResGold
import com.melodia.app.presentation.theme.NeonViolet
import kotlinx.coroutines.launch

private enum class ArtistStudioTab {
    SONGS, ALBUMS, PROFILE
}

private enum class StudioPickerMode {
    ALBUM, GENRES
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistStudioScreen(
    currentUser: User?,
    onBack: () -> Unit,
    catalogRepository: CatalogRepository? = null,
    modifier: Modifier = Modifier
) {
    val isArtistRole = currentUser?.role == "artist" && !currentUser.isGuest
    val lockedArtistId = currentUser?.artistId.orEmpty().trim()
    val currentUid = currentUser?.id.orEmpty()

    if (!isArtistRole) {
        ArtistStudioAccessDenied(onBack = onBack, modifier = modifier)
        return
    }

    val fallbackDataSource: CatalogDataSource? = remember(catalogRepository) {
        if (catalogRepository == null) FirestoreCatalogDataSource() else null
    }

    val allSongs by remember(catalogRepository, fallbackDataSource) {
        catalogRepository?.getAllSongs() ?: fallbackDataSource!!.observeSongs()
    }.collectAsState(initial = emptyList())

    val allAlbums by remember(catalogRepository, fallbackDataSource) {
        catalogRepository?.getAllAlbums() ?: fallbackDataSource!!.observeAlbums()
    }.collectAsState(initial = emptyList())

    val allArtists by remember(catalogRepository, fallbackDataSource) {
        catalogRepository?.getPopularArtists() ?: fallbackDataSource!!.observeArtists()
    }.collectAsState(initial = emptyList())

    val allGenres by remember(catalogRepository, fallbackDataSource) {
        catalogRepository?.getGenres() ?: fallbackDataSource!!.observeGenres()
    }.collectAsState(initial = emptyList())

    val linkedArtist = remember(allArtists, lockedArtistId) {
        allArtists.find { it.id == lockedArtistId }
    }
    val artistDisplayName = remember(linkedArtist, currentUser) {
        linkedArtist?.name
            ?: currentUser.requestedArtistName?.takeIf { it.isNotBlank() }
            ?: currentUser.displayName
    }
    val artistSongs = remember(allSongs, lockedArtistId) {
        if (lockedArtistId.isBlank()) emptyList()
        else allSongs.filter { it.artistId == lockedArtistId || it.artistIds.contains(lockedArtistId) }
    }
    val artistAlbums = remember(allAlbums, lockedArtistId) {
        if (lockedArtistId.isBlank()) emptyList()
        else allAlbums.filter { it.artistId == lockedArtistId }
    }

    var selectedTab by remember { mutableStateOf(ArtistStudioTab.SONGS) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.action_close),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = stringResource(R.string.artist_studio_title),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                LanguageTogglePill()
            }

            if (lockedArtistId.isBlank()) {
                Text(
                    text = stringResource(R.string.artist_studio_missing_artist_id),
                    color = CyanAccent,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                )
            }

            val tabIndex = selectedTab.ordinal
            SecondaryTabRow(
                selectedTabIndex = tabIndex,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = NeonViolet,
                indicator = {
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(tabIndex),
                        color = NeonViolet
                    )
                }
            ) {
                Tab(
                    selected = selectedTab == ArtistStudioTab.SONGS,
                    onClick = {
                        selectedTab = ArtistStudioTab.SONGS
                        statusMessage = null
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    text = { Text(stringResource(R.string.artist_studio_tab_songs)) }
                )
                Tab(
                    selected = selectedTab == ArtistStudioTab.ALBUMS,
                    onClick = {
                        selectedTab = ArtistStudioTab.ALBUMS
                        statusMessage = null
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    text = { Text(stringResource(R.string.artist_studio_tab_albums)) }
                )
                Tab(
                    selected = selectedTab == ArtistStudioTab.PROFILE,
                    onClick = {
                        selectedTab = ArtistStudioTab.PROFILE
                        statusMessage = null
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    text = { Text(stringResource(R.string.artist_studio_tab_profile)) }
                )
            }

            statusMessage?.let { msg ->
                Text(
                    text = ErrorMessageLocalizer.localize(context, msg, R.string.artist_studio_ok),
                    color = CyanAccent,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
            }

            when (selectedTab) {
                ArtistStudioTab.SONGS -> {
                    SongsStudioTab(
                        currentUid = currentUid,
                        lockedArtistId = lockedArtistId,
                        artistDisplayName = artistDisplayName,
                        artistSongs = artistSongs,
                        artistAlbums = artistAlbums,
                        availableGenres = allGenres,
                        isSaving = isSaving,
                        onSetStatus = { statusMessage = it },
                        onSaveSong = { editingSong, title, albumName, albumId, durationSec, releaseDateMs, audioUrl, coverUrl, lyrics, genreIds, genres, onResetForm ->
                            scope.launch {
                                isSaving = true
                                statusMessage = null
                                val result = if (editingSong == null) {
                                    if (catalogRepository != null) {
                                        catalogRepository.createArtistSong(
                                            title = title,
                                            artistName = artistDisplayName,
                                            albumName = albumName,
                                            albumId = albumId,
                                            durationSec = durationSec,
                                            audioUrl = audioUrl,
                                            coverUrl = coverUrl,
                                            lyrics = lyrics,
                                            releaseDateMs = releaseDateMs,
                                            genreIds = genreIds,
                                            genres = genres
                                        )
                                    } else {
                                        runCatching {
                                            val cleanTitle = title.trim()
                                            val resolvedAlbum = albumName.trim().ifBlank { "Single" }
                                            val resolvedAlbumId = albumId.trim().ifBlank {
                                                ArtistStudioValidator.buildAlbumId(resolvedAlbum)
                                            }
                                            fallbackDataSource!!.createArtistSong(
                                                song = Song(
                                                    id = "",
                                                    title = cleanTitle,
                                                    artist = artistDisplayName,
                                                    artistId = lockedArtistId,
                                                    album = resolvedAlbum,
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
                                                    artistIds = listOf(lockedArtistId),
                                                    artists = listOf(artistDisplayName),
                                                    ownerUid = currentUid
                                                ),
                                                ownerUid = currentUid
                                            )
                                        }
                                    }
                                } else {
                                    if (catalogRepository != null) {
                                        catalogRepository.updateArtistSong(
                                            song = editingSong,
                                            title = title,
                                            albumName = albumName,
                                            albumId = albumId,
                                            durationSec = durationSec,
                                            audioUrl = audioUrl,
                                            coverUrl = coverUrl,
                                            lyrics = lyrics,
                                            releaseDateMs = releaseDateMs,
                                            genreIds = genreIds,
                                            genres = genres
                                        ).map { editingSong.id }
                                    } else {
                                        runCatching {
                                            if (!ArtistStudioValidator.canArtistModifySong(editingSong, currentUid, lockedArtistId)) {
                                                throw SecurityException(context.getString(R.string.artist_studio_err_admin_edit))
                                            }
                                            val resolvedAlbum = albumName.trim().ifBlank {
                                                context.getString(R.string.artist_studio_single_default)
                                            }
                                            val resolvedAlbumId = albumId.trim().ifBlank {
                                                ArtistStudioValidator.buildAlbumId(resolvedAlbum)
                                            }
                                            fallbackDataSource!!.updateArtistSong(
                                                songId = editingSong.id,
                                                title = title,
                                                albumName = resolvedAlbum,
                                                albumId = resolvedAlbumId,
                                                durationSec = durationSec,
                                                audioUrl = audioUrl,
                                                coverUrl = coverUrl,
                                                lyrics = lyrics,
                                                releaseDateMs = releaseDateMs,
                                                genreIds = genreIds,
                                                genres = genres
                                            )
                                            editingSong.id
                                        }
                                    }
                                }
                                result.onSuccess { savedId ->
                                    statusMessage = if (editingSong == null) {
                                        context.getString(R.string.artist_studio_status_published, title, savedId)
                                    } else {
                                        context.getString(R.string.artist_studio_status_updated, title)
                                    }
                                    onResetForm()
                                    catalogRepository?.refreshCatalog()
                                }.onFailure { err ->
                                    statusMessage = context.getString(
                                        R.string.artist_studio_status_failed,
                                        err.message.orEmpty()
                                    )
                                }
                                isSaving = false
                            }
                        },
                        onDeleteSong = { song ->
                            scope.launch {
                                isSaving = true
                                statusMessage = null
                                val result = if (catalogRepository != null) {
                                    catalogRepository.deleteArtistSong(song)
                                } else {
                                    runCatching {
                                        if (!ArtistStudioValidator.canArtistModifySong(song, currentUid, lockedArtistId)) {
                                            throw SecurityException(context.getString(R.string.artist_studio_err_admin_delete))
                                        }
                                        fallbackDataSource!!.deleteArtistSong(song.id)
                                    }
                                }
                                result.onSuccess {
                                    statusMessage = context.getString(R.string.artist_studio_status_deleted, song.title)
                                    catalogRepository?.refreshCatalog()
                                }.onFailure { err ->
                                    statusMessage = context.getString(
                                        R.string.artist_studio_status_delete_failed,
                                        err.message.orEmpty()
                                    )
                                }
                                isSaving = false
                            }
                        }
                    )
                }

                ArtistStudioTab.ALBUMS -> {
                    AlbumsStudioTab(
                        lockedArtistId = lockedArtistId,
                        artistDisplayName = artistDisplayName,
                        artistAlbums = artistAlbums,
                        allSongs = allSongs,
                        isSaving = isSaving,
                        onSetStatus = { statusMessage = it },
                        onSaveAlbum = { editingAlbum, title, releaseYear, recordLabel, coverUrl, onResetForm ->
                            scope.launch {
                                isSaving = true
                                statusMessage = null
                                val result = if (editingAlbum == null) {
                                    if (catalogRepository != null) {
                                        catalogRepository.createArtistAlbum(
                                            title = title,
                                            artistName = artistDisplayName,
                                            coverUrl = coverUrl,
                                            releaseYear = releaseYear,
                                            recordLabel = recordLabel
                                        )
                                    } else {
                                        runCatching {
                                            fallbackDataSource!!.createArtistAlbum(
                                                Album(
                                                    id = "",
                                                    title = title.trim(),
                                                    artist = artistDisplayName,
                                                    artistId = lockedArtistId,
                                                    coverUrl = coverUrl.trim(),
                                                    releaseYear = releaseYear,
                                                    trackCount = 0,
                                                    durationSec = 0,
                                                    recordLabel = recordLabel.trim()
                                                )
                                            )
                                        }
                                    }
                                } else {
                                    if (catalogRepository != null) {
                                        catalogRepository.updateArtistAlbum(
                                            album = editingAlbum,
                                            title = title,
                                            coverUrl = coverUrl,
                                            releaseYear = releaseYear,
                                            recordLabel = recordLabel
                                        ).map { editingAlbum.id }
                                    } else {
                                        runCatching {
                                            val cleanTitle = title.trim()
                                            val cascadableIds = if (cleanTitle != editingAlbum.title) {
                                                ArtistStudioValidator.filterCascadableSongs(
                                                    songs = allSongs,
                                                    artistId = lockedArtistId,
                                                    currentUid = currentUid
                                                ).filter { it.albumId == editingAlbum.id }.map { it.id }
                                            } else {
                                                emptyList()
                                            }
                                            fallbackDataSource!!.updateArtistAlbumAndCascadeSongs(
                                                albumId = editingAlbum.id,
                                                title = cleanTitle,
                                                coverUrl = coverUrl,
                                                releaseYear = releaseYear,
                                                recordLabel = recordLabel,
                                                cascadableSongIds = cascadableIds
                                            )
                                            editingAlbum.id
                                        }
                                    }
                                }
                                result.onSuccess {
                                    statusMessage = if (editingAlbum == null) {
                                        context.getString(R.string.artist_studio_status_album_created, title)
                                    } else {
                                        context.getString(R.string.artist_studio_status_album_updated, title)
                                    }
                                    onResetForm()
                                    catalogRepository?.refreshCatalog()
                                }.onFailure { err ->
                                    statusMessage = context.getString(
                                        R.string.artist_studio_status_failed,
                                        err.message.orEmpty()
                                    )
                                }
                                isSaving = false
                            }
                        },
                        onDeleteAlbum = { album ->
                            scope.launch {
                                isSaving = true
                                statusMessage = null
                                val result = if (catalogRepository != null) {
                                    catalogRepository.deleteArtistAlbum(album.id)
                                } else {
                                    runCatching {
                                        if (!ArtistStudioValidator.canDeleteAlbum(album.id, allSongs)) {
                                            throw IllegalStateException(
                                                context.getString(R.string.artist_studio_err_album_not_empty)
                                            )
                                        }
                                        fallbackDataSource!!.deleteArtistAlbum(album.id)
                                    }
                                }
                                result.onSuccess {
                                    statusMessage = context.getString(
                                        R.string.artist_studio_status_album_deleted,
                                        album.title
                                    )
                                    catalogRepository?.refreshCatalog()
                                }.onFailure { err ->
                                    statusMessage = context.getString(
                                        R.string.artist_studio_status_delete_failed,
                                        err.message.orEmpty()
                                    )
                                }
                                isSaving = false
                            }
                        }
                    )
                }

                ArtistStudioTab.PROFILE -> {
                    ProfileStudioTab(
                        lockedArtistId = lockedArtistId,
                        linkedArtist = linkedArtist,
                        fallbackDisplayName = artistDisplayName,
                        isSaving = isSaving,
                        onSetStatus = { statusMessage = it },
                        onSaveProfile = { targetArtist, name, bio, imageUrl ->
                            scope.launch {
                                isSaving = true
                                statusMessage = null
                                val result = if (catalogRepository != null) {
                                    catalogRepository.updateArtistProfile(
                                        artist = targetArtist,
                                        name = name,
                                        bio = bio,
                                        imageUrl = imageUrl
                                    )
                                } else {
                                    runCatching {
                                        val cleanName = name.trim()
                                        val nameChanged = cleanName != targetArtist.name
                                        val songUpdates = if (nameChanged) {
                                            ArtistStudioValidator.filterCascadableSongs(
                                                songs = allSongs,
                                                artistId = lockedArtistId,
                                                currentUid = currentUid
                                            ).associate { song ->
                                                song.id to ArtistStudioValidator.buildCascadedArtistNames(
                                                    song = song,
                                                    artistId = lockedArtistId,
                                                    previousArtistName = targetArtist.name,
                                                    newArtistName = cleanName
                                                )
                                            }
                                        } else {
                                            emptyMap()
                                        }
                                        val albumIds = if (nameChanged) {
                                            artistAlbums.map { it.id }
                                        } else {
                                            emptyList()
                                        }
                                        fallbackDataSource!!.updateArtistProfileAndCascade(
                                            artistId = lockedArtistId,
                                            name = cleanName,
                                            bio = bio,
                                            imageUrl = imageUrl,
                                            songArtistUpdates = songUpdates,
                                            albumIdsToCascade = albumIds,
                                            newArtistNameForCascade = if (nameChanged) cleanName else null
                                        )
                                    }
                                }
                                result.onSuccess {
                                    statusMessage = context.getString(
                                        R.string.artist_studio_status_profile_updated,
                                        name
                                    )
                                    catalogRepository?.refreshCatalog()
                                }.onFailure { err ->
                                    statusMessage = context.getString(
                                        R.string.artist_studio_status_profile_failed,
                                        err.message.orEmpty()
                                    )
                                }
                                isSaving = false
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ArtistStudioAccessDenied(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.action_close),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = stringResource(R.string.artist_studio_title),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                LanguageTogglePill()
            }
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Text(
                    text = stringResource(R.string.artist_studio_access_denied),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }
    }
}

@Composable
private fun SongsStudioTab(
    currentUid: String,
    lockedArtistId: String,
    artistDisplayName: String,
    artistSongs: List<Song>,
    artistAlbums: List<Album>,
    availableGenres: List<Genre>,
    isSaving: Boolean,
    onSetStatus: (String?) -> Unit,
    onSaveSong: (
        editingSong: Song?,
        title: String,
        albumName: String,
        albumId: String,
        durationSec: Int,
        releaseDateMs: Long?,
        audioUrl: String,
        coverUrl: String,
        lyrics: String?,
        genreIds: List<String>,
        genres: List<String>,
        onResetForm: () -> Unit
    ) -> Unit,
    onDeleteSong: (Song) -> Unit
) {
    var editingSong by remember { mutableStateOf<Song?>(null) }
    var title by remember { mutableStateOf("") }
    var album by remember { mutableStateOf("Single") }
    var albumId by remember { mutableStateOf("alb_single") }
    var durationText by remember { mutableStateOf("210") }
    var releaseDateText by remember { mutableStateOf("") }
    var audioUrl by remember { mutableStateOf("") }
    var coverUrl by remember { mutableStateOf("") }
    var lyrics by remember { mutableStateOf("") }
    var selectedGenreIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    var activePicker by remember { mutableStateOf<StudioPickerMode?>(null) }
    var pickerSearchQuery by remember { mutableStateOf("") }
    var pendingDeleteSong by remember { mutableStateOf<Song?>(null) }

    fun resetForm() {
        editingSong = null
        title = ""
        album = "Single"
        albumId = "alb_single"
        durationText = "210"
        releaseDateText = ""
        audioUrl = ""
        coverUrl = ""
        lyrics = ""
        selectedGenreIds = emptySet()
    }

    fun startEdit(song: Song) {
        editingSong = song
        title = song.title
        album = song.album.ifBlank { "Single" }
        albumId = song.albumId.ifBlank { "alb_single" }
        durationText = song.durationSec.toString()
        releaseDateText = ArtistStudioValidator.formatReleaseDateMillis(song.releaseDateMs)
        audioUrl = song.audioUrl
        coverUrl = song.coverUrl
        lyrics = song.lyrics.orEmpty()
        selectedGenreIds = song.genreIds.toSet()
        onSetStatus(null)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (editingSong == null) {
                    stringResource(R.string.artist_studio_publish_song)
                } else {
                    stringResource(R.string.artist_studio_edit_song)
                },
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            if (editingSong != null) {
                TextButton(
                    onClick = { resetForm() },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.artist_studio_cancel_edit), color = CyanAccent)
                }
            }
        }

        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text(stringResource(R.string.artist_studio_song_title)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = artistDisplayName,
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.artist_studio_linked_artist)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = album,
                onValueChange = {
                    album = it
                    val matched = artistAlbums.find { al -> al.title.equals(it.trim(), ignoreCase = true) }
                    albumId = matched?.id ?: ArtistStudioValidator.buildAlbumId(it)
                },
                label = { Text(stringResource(R.string.artist_studio_album_name)) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = {
                    pickerSearchQuery = ""
                    activePicker = StudioPickerMode.ALBUM
                },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text(stringResource(R.string.artist_studio_pick_album))
            }
        }

        OutlinedTextField(
            value = durationText,
            onValueChange = { durationText = it.filter { ch -> ch.isDigit() } },
            label = { Text(stringResource(R.string.artist_studio_duration_sec)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = releaseDateText,
            onValueChange = { releaseDateText = it },
            label = { Text(stringResource(R.string.artist_studio_release_date)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = audioUrl,
            onValueChange = { audioUrl = it },
            label = { Text(stringResource(R.string.artist_studio_audio_url)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = coverUrl,
            onValueChange = { coverUrl = it },
            label = { Text(stringResource(R.string.artist_studio_cover_url)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = lyrics,
            onValueChange = { lyrics = it },
            label = { Text(stringResource(R.string.artist_studio_lyrics)) },
            modifier = Modifier.fillMaxWidth()
        )

        val selectedGenreNames = availableGenres
            .filter { selectedGenreIds.contains(it.id) }
            .joinToString(", ") { it.name }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.artist_studio_genres_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = selectedGenreNames.ifBlank { stringResource(R.string.artist_studio_no_genres) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            OutlinedButton(
                onClick = {
                    pickerSearchQuery = ""
                    activePicker = StudioPickerMode.GENRES
                },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text(stringResource(R.string.artist_studio_choose_genres))
            }
        }

        Button(
            onClick = {
                if (lockedArtistId.isBlank()) {
                    onSetStatus("Missing linked artistId on your account.")
                    return@Button
                }
                val durationSec = durationText.toIntOrNull() ?: 0
                val releaseDateResult = ArtistStudioValidator.parseReleaseDateMillis(releaseDateText)
                if (releaseDateResult.isFailure) {
                    onSetStatus(releaseDateResult.exceptionOrNull()?.message)
                    return@Button
                }
                val resolvedAlbum = album.trim().ifBlank { "Single" }
                val resolvedAlbumId = albumId.trim().ifBlank {
                    ArtistStudioValidator.buildAlbumId(resolvedAlbum)
                }
                val resolvedLyrics = lyrics.trim().ifBlank { null }
                val selectedGenres = availableGenres.filter { selectedGenreIds.contains(it.id) }
                val selectedGenreIdsList = selectedGenres.map { it.id }
                val selectedGenreNamesList = selectedGenres.map { it.name }
                val validationError = ArtistStudioValidator.validateSongInput(
                    title = title,
                    artist = artistDisplayName,
                    durationSec = durationSec,
                    audioUrl = audioUrl,
                    coverUrl = coverUrl,
                    album = resolvedAlbum,
                    albumId = resolvedAlbumId,
                    lyrics = resolvedLyrics,
                    genreIds = selectedGenreIdsList,
                    genres = selectedGenreNamesList
                )
                if (validationError != null) {
                    onSetStatus(validationError)
                    return@Button
                }
                onSaveSong(
                    editingSong,
                    title.trim(),
                    resolvedAlbum,
                    resolvedAlbumId,
                    durationSec,
                    releaseDateResult.getOrNull(),
                    audioUrl.trim(),
                    coverUrl.trim(),
                    resolvedLyrics,
                    selectedGenreIdsList,
                    selectedGenreNamesList,
                    { resetForm() }
                )
            },
            enabled = !isSaving && lockedArtistId.isNotBlank(),
            colors = ButtonDefaults.buttonColors(containerColor = NeonViolet),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
        ) {
            Text(
                text = if (editingSong == null) {
                    stringResource(R.string.artist_studio_publish_btn)
                } else {
                    stringResource(R.string.artist_studio_save_changes_btn)
                },
                fontWeight = FontWeight.Bold
            )
        }

        if (artistSongs.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.artist_studio_my_songs, artistSongs.size),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            artistSongs.forEach { song ->
                val canModify = ArtistStudioValidator.canArtistModifySong(song, currentUid, lockedArtistId)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = song.title,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${song.artist} • ${song.album} • ${song.durationFormatted}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!canModify) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = stringResource(R.string.artist_studio_admin_managed_badge),
                                    color = HiResGold,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .background(
                                            HiResGold.copy(alpha = 0.15f),
                                            RoundedCornerShape(4.dp)
                                        )
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = { startEdit(song) },
                            enabled = canModify && !isSaving
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = stringResource(R.string.artist_studio_edit_action),
                                tint = if (canModify) CyanAccent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                            )
                        }
                        IconButton(
                            onClick = { pendingDeleteSong = song },
                            enabled = canModify && !isSaving
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = stringResource(R.string.artist_studio_delete_action),
                                tint = if (canModify) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(32.dp))
    }

    activePicker?.let { mode ->
        StudioPickerDialog(
            mode = mode,
            searchQuery = pickerSearchQuery,
            onSearchQueryChange = { pickerSearchQuery = it },
            artistAlbums = artistAlbums,
            availableGenres = availableGenres,
            selectedGenreIds = selectedGenreIds,
            onSelectAlbum = { picked ->
                album = picked.title
                albumId = picked.id
                activePicker = null
            },
            onToggleGenre = { genreId, checked ->
                selectedGenreIds = if (checked) selectedGenreIds + genreId else selectedGenreIds - genreId
            },
            onDismiss = { activePicker = null }
        )
    }

    pendingDeleteSong?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteSong = null },
            title = { Text(stringResource(R.string.artist_studio_delete_song_title)) },
            text = { Text(stringResource(R.string.artist_studio_delete_song_confirm, target.title)) },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteSong = null
                        if (editingSong?.id == target.id) resetForm()
                        onDeleteSong(target)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.artist_studio_delete_action))
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { pendingDeleteSong = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun AlbumsStudioTab(
    lockedArtistId: String,
    artistDisplayName: String,
    artistAlbums: List<Album>,
    allSongs: List<Song>,
    isSaving: Boolean,
    onSetStatus: (String?) -> Unit,
    onSaveAlbum: (
        editingAlbum: Album?,
        title: String,
        releaseYear: Int,
        recordLabel: String,
        coverUrl: String,
        onResetForm: () -> Unit
    ) -> Unit,
    onDeleteAlbum: (Album) -> Unit
) {
    var editingAlbum by remember { mutableStateOf<Album?>(null) }
    var albumTitle by remember { mutableStateOf("") }
    var releaseYearText by remember { mutableStateOf("2026") }
    var recordLabel by remember { mutableStateOf("Melodia Records") }
    var coverUrl by remember { mutableStateOf("") }

    var pendingDeleteAlbum by remember { mutableStateOf<Album?>(null) }
    var blockedDeleteAlbum by remember { mutableStateOf<Album?>(null) }

    fun resetForm() {
        editingAlbum = null
        albumTitle = ""
        releaseYearText = "2026"
        recordLabel = "Melodia Records"
        coverUrl = ""
    }

    fun startEdit(target: Album) {
        editingAlbum = target
        albumTitle = target.title
        releaseYearText = target.releaseYear.toString()
        recordLabel = target.recordLabel
        coverUrl = target.coverUrl
        onSetStatus(null)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (editingAlbum == null) {
                    stringResource(R.string.artist_studio_create_album)
                } else {
                    stringResource(R.string.artist_studio_edit_album)
                },
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            if (editingAlbum != null) {
                TextButton(
                    onClick = { resetForm() },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(stringResource(R.string.artist_studio_cancel_edit), color = CyanAccent)
                }
            }
        }

        OutlinedTextField(
            value = albumTitle,
            onValueChange = { albumTitle = it },
            label = { Text(stringResource(R.string.artist_studio_album_title)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = artistDisplayName,
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.artist_studio_linked_artist)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = releaseYearText,
            onValueChange = { releaseYearText = it.filter { ch -> ch.isDigit() }.take(4) },
            label = { Text(stringResource(R.string.artist_studio_release_year)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = recordLabel,
            onValueChange = { recordLabel = it },
            label = { Text(stringResource(R.string.artist_studio_record_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = coverUrl,
            onValueChange = { coverUrl = it },
            label = { Text(stringResource(R.string.artist_studio_cover_url)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Button(
            onClick = {
                if (lockedArtistId.isBlank()) {
                    onSetStatus("Missing linked artistId on your account.")
                    return@Button
                }
                val year = releaseYearText.toIntOrNull() ?: 0
                val err = ArtistStudioValidator.validateAlbumInput(
                    title = albumTitle,
                    releaseYear = year,
                    coverUrl = coverUrl,
                    recordLabel = recordLabel
                )
                if (err != null) {
                    onSetStatus(err)
                    return@Button
                }
                onSaveAlbum(
                    editingAlbum,
                    albumTitle.trim(),
                    year,
                    recordLabel.trim(),
                    coverUrl.trim(),
                    { resetForm() }
                )
            },
            enabled = !isSaving && lockedArtistId.isNotBlank(),
            colors = ButtonDefaults.buttonColors(containerColor = NeonViolet),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
        ) {
            Text(
                text = if (editingAlbum == null) {
                    stringResource(R.string.artist_studio_create_album)
                } else {
                    stringResource(R.string.artist_studio_save_album_btn)
                },
                fontWeight = FontWeight.Bold
            )
        }

        if (artistAlbums.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.artist_studio_my_albums, artistAlbums.size),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            artistAlbums.forEach { album ->
                val liveTrackCount = allSongs.count { it.albumId == album.id }.let { count ->
                    if (count > 0) count else album.trackCount
                }
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = album.title,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(
                                    R.string.artist_studio_album_meta,
                                    album.releaseYear,
                                    album.recordLabel.ifBlank { stringResource(R.string.artist_studio_independent) },
                                    liveTrackCount
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { startEdit(album) },
                            enabled = !isSaving
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = stringResource(R.string.artist_studio_edit_action),
                                tint = CyanAccent
                            )
                        }
                        IconButton(
                            onClick = {
                                if (ArtistStudioValidator.canDeleteAlbum(album.id, allSongs)) {
                                    pendingDeleteAlbum = album
                                } else {
                                    blockedDeleteAlbum = album
                                }
                            },
                            enabled = !isSaving
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = stringResource(R.string.artist_studio_delete_action),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(32.dp))
    }

    pendingDeleteAlbum?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteAlbum = null },
            title = { Text(stringResource(R.string.artist_studio_delete_album_title)) },
            text = { Text(stringResource(R.string.artist_studio_delete_album_confirm, target.title)) },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteAlbum = null
                        if (editingAlbum?.id == target.id) resetForm()
                        onDeleteAlbum(target)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.artist_studio_delete_action))
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { pendingDeleteAlbum = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    blockedDeleteAlbum?.let { target ->
        AlertDialog(
            onDismissRequest = { blockedDeleteAlbum = null },
            title = { Text(stringResource(R.string.artist_studio_delete_album_blocked_title)) },
            text = { Text(stringResource(R.string.artist_studio_delete_album_blocked_msg, target.title)) },
            confirmButton = {
                Button(
                    onClick = { blockedDeleteAlbum = null },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonViolet)
                ) {
                    Text(stringResource(R.string.artist_studio_ok))
                }
            }
        )
    }
}

@Composable
private fun ProfileStudioTab(
    lockedArtistId: String,
    linkedArtist: Artist?,
    fallbackDisplayName: String,
    isSaving: Boolean,
    onSetStatus: (String?) -> Unit,
    onSaveProfile: (Artist, name: String, bio: String, imageUrl: String) -> Unit
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(linkedArtist?.name ?: fallbackDisplayName) }
    var bio by remember { mutableStateOf(linkedArtist?.bio.orEmpty()) }
    var imageUrl by remember { mutableStateOf(linkedArtist?.imageUrl.orEmpty()) }

    LaunchedEffect(linkedArtist?.id, linkedArtist?.name, linkedArtist?.bio, linkedArtist?.imageUrl) {
        if (linkedArtist != null) {
            name = linkedArtist.name
            bio = linkedArtist.bio
            imageUrl = linkedArtist.imageUrl
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(R.string.artist_studio_profile_heading),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )

        if (linkedArtist != null) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (linkedArtist.isVerified) {
                            Icon(
                                imageVector = Icons.Default.Verified,
                                contentDescription = stringResource(R.string.artist_studio_verified_badge),
                                tint = CyanAccent,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Text(
                            text = if (linkedArtist.isVerified) {
                                stringResource(R.string.artist_studio_verified_badge)
                            } else {
                                stringResource(R.string.artist_studio_unverified_badge)
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = stringResource(R.string.monthly_listeners, linkedArtist.monthlyListeners),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(R.string.artist_studio_artist_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = bio,
            onValueChange = { bio = it },
            label = { Text(stringResource(R.string.artist_studio_bio)) },
            minLines = 3,
            maxLines = 6,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = imageUrl,
            onValueChange = { imageUrl = it },
            label = { Text(stringResource(R.string.artist_studio_image_url)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Text(
            text = stringResource(R.string.artist_studio_cascade_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Button(
            onClick = {
                if (lockedArtistId.isBlank() || linkedArtist == null) {
                    onSetStatus(context.getString(R.string.artist_studio_err_missing_profile))
                    return@Button
                }
                val err = ArtistStudioValidator.validateArtistProfileInput(
                    name = name,
                    bio = bio,
                    imageUrl = imageUrl
                )
                if (err != null) {
                    onSetStatus(err)
                    return@Button
                }
                onSaveProfile(linkedArtist, name.trim(), bio.trim(), imageUrl.trim())
            },
            enabled = !isSaving && lockedArtistId.isNotBlank() && linkedArtist != null,
            colors = ButtonDefaults.buttonColors(containerColor = NeonViolet),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
        ) {
            Text(stringResource(R.string.artist_studio_save_profile_btn), fontWeight = FontWeight.Bold)
        }

        Spacer(modifier = Modifier.height(32.dp))
    }
}

@Composable
private fun StudioPickerDialog(
    mode: StudioPickerMode,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    artistAlbums: List<Album>,
    availableGenres: List<Genre>,
    selectedGenreIds: Set<String>,
    onSelectAlbum: (Album) -> Unit,
    onToggleGenre: (String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val q = searchQuery.trim().lowercase()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when (mode) {
                    StudioPickerMode.ALBUM -> stringResource(R.string.artist_studio_pick_album)
                    StudioPickerMode.GENRES -> stringResource(R.string.artist_studio_choose_genres)
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    label = { Text(stringResource(R.string.artist_studio_search_genres)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(modifier = Modifier.heightIn(max = 280.dp)) {
                    when (mode) {
                        StudioPickerMode.ALBUM -> {
                            val filtered = artistAlbums.filter {
                                q.isEmpty() || it.title.lowercase().contains(q)
                            }
                            items(filtered) { item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clickable { onSelectAlbum(item) }
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(item.title, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "${item.artist} (${item.releaseYear})",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        StudioPickerMode.GENRES -> {
                            val filtered = availableGenres.filter {
                                q.isEmpty() || it.name.lowercase().contains(q) || it.id.lowercase().contains(q)
                            }
                            items(filtered) { item ->
                                val checked = selectedGenreIds.contains(item.id)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clickable { onToggleGenre(item.id, !checked) }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { isChecked -> onToggleGenre(item.id, isChecked) }
                                    )
                                    Text(item.name, modifier = Modifier.padding(start = 8.dp))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (mode == StudioPickerMode.GENRES) {
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = NeonViolet)
                ) {
                    Text(stringResource(R.string.artist_studio_ok))
                }
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text(stringResource(if (mode == StudioPickerMode.GENRES) R.string.action_close else R.string.cancel))
            }
        }
    )
}
