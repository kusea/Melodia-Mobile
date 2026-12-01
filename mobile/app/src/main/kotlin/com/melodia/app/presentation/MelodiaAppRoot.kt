package com.melodia.app.presentation

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.unit.dp
import com.melodia.app.R
import com.melodia.app.di.AppContainer
import com.melodia.app.domain.model.Album
import com.melodia.app.domain.model.Artist
import com.melodia.app.domain.model.Playlist
import com.melodia.app.domain.model.Song
import com.melodia.app.domain.repository.AddSongOutcome
import com.melodia.app.domain.repository.CatalogSyncStatus
import com.melodia.app.domain.repository.DownloadEnqueueOutcome
import com.melodia.app.presentation.admin.ArtistStudioScreen
import com.melodia.app.presentation.artist.AlbumDetailScreen
import com.melodia.app.presentation.artist.ArtistDetailScreen
import com.melodia.app.presentation.auth.AuthScreen
import com.melodia.app.presentation.auth.OnboardingScreen
import com.melodia.app.presentation.auth.SplashScreen
import com.melodia.app.presentation.common.MiniPlayer
import com.melodia.app.presentation.common.SongActionSheet
import com.melodia.app.presentation.common.SongCreditsSheet
import com.melodia.app.presentation.downloads.DownloadsScreen
import com.melodia.app.presentation.home.HomeScreen
import com.melodia.app.presentation.library.FavoritesScreen
import com.melodia.app.presentation.library.HistoryGrouper
import com.melodia.app.presentation.library.HistoryScreen
import com.melodia.app.presentation.library.LibraryScreen
import com.melodia.app.presentation.library.PlaylistDetailScreen
import com.melodia.app.presentation.player.LyricsSheet
import com.melodia.app.presentation.player.NowPlayingScreen
import com.melodia.app.presentation.player.QueueSheet
import com.melodia.app.presentation.player.SleepTimerSheet
import com.melodia.app.presentation.search.SearchScreen
import com.melodia.app.presentation.settings.SettingsScreen
import com.melodia.app.presentation.theme.NeonViolet
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch

sealed class Screen {
    object Splash : Screen()
    object Onboarding : Screen()
    object Home : Screen()
    object Search : Screen()
    object Library : Screen()
    object Downloads : Screen()
    object OfflineDownloads : Screen()
    data class PlaylistDetail(val playlistId: String) : Screen()
    data class ArtistDetail(val artistId: String) : Screen()
    data class AlbumDetail(val albumId: String) : Screen()
    object Favorites : Screen()
    object History : Screen()
    object Settings : Screen()
    object ArtistStudio : Screen()
    object Auth : Screen()
}

@Composable
fun MelodiaAppRoot(container: AppContainer) {
    val scope = rememberCoroutineScope()

    val backStack = remember { NavigationBackStack<Screen>(Screen.Splash) }
    val currentScreen = backStack.current
    var isNowPlayingExpanded by remember { mutableStateOf(false) }
    var authLoading by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }

    // Sheets & Dialogs
    var actionSheetSong by remember { mutableStateOf<Song?>(null) }
    var creditsSheetSong by remember { mutableStateOf<Song?>(null) }
    var playlistPickerSongId by remember { mutableStateOf<String?>(null) }
    var duplicateConfirmTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var cellularConfirmSongs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var showLyricsSheet by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    // State from Repositories
    val currentSong by container.playerRepository.currentSong.collectAsState()
    val isPlaying by container.playerRepository.isPlaying.collectAsState()
    val currentPositionMs by container.playerRepository.currentPositionMs.collectAsState()
    val durationMs by container.playerRepository.durationMs.collectAsState()
    val isShuffle by container.playerRepository.isShuffleEnabled.collectAsState()
    val repeatMode by container.playerRepository.repeatMode.collectAsState()
    val isBuffering by container.playerRepository.isBuffering.collectAsState()
    val currentQueue by container.playerRepository.currentQueue.collectAsState()
    val sleepTimerConfig by container.playerRepository.sleepTimerConfig.collectAsState()
    val guestPreviewReached by container.playerRepository.guestPreviewReached.collectAsState()
    val playbackError by container.playerRepository.playbackError.collectAsState()

    LaunchedEffect(playbackError) {
        val errorMsg = playbackError ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(errorMsg)
        container.playerRepository.dismissPlaybackError()
    }

    val context = LocalContext.current
    var askedNotificationPermission by remember { mutableStateOf(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    val allSongs by container.catalogRepository.getAllSongs().collectAsState(initial = emptyList())
    val allGenres by container.catalogRepository.getGenres().collectAsState(initial = emptyList())
    val quickPicks by container.catalogRepository.getQuickPicks().collectAsState(initial = emptyList())
    val jumpBackIn by container.catalogRepository.getJumpBackIn().collectAsState(initial = emptyList())
    val newReleases by container.catalogRepository.getNewReleases().collectAsState(initial = emptyList())
    val sonicChemistry by container.catalogRepository.getSonicChemistry().collectAsState(initial = null)
    val popularArtists by container.catalogRepository.getPopularArtists().collectAsState(initial = emptyList())
    val curatedPlaylists by container.catalogRepository.getCuratedMixes().collectAsState(initial = emptyList())
    val favoriteSongs by container.catalogRepository.getFavorites().collectAsState(initial = emptyList())
    val listeningHistoryEntries by container.catalogRepository.getListeningHistoryEntries().collectAsState(initial = emptyList())
    val recentSearches by container.catalogRepository.getRecentSearches().collectAsState(initial = emptyList())
    val allAlbums = remember(popularArtists) {
        popularArtists.flatMap { it.albums }.distinctBy { it.id }
    }

    val userPlaylists by container.playlistRepository.getUserPlaylists().collectAsState(initial = emptyList())
    val downloadedSongs by container.downloadRepository.getDownloadedSongs().collectAsState(initial = emptyList())
    val activeTasks by container.downloadRepository.getActiveTasks().collectAsState(initial = emptyList())
    LaunchedEffect(currentSong, activeTasks.isNotEmpty()) {
        if ((currentSong != null || activeTasks.isNotEmpty()) && !askedNotificationPermission &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        ) {
            askedNotificationPermission = true
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
    val storageInfo by container.downloadRepository.getStorageInfo().collectAsState(
        initial = com.melodia.app.domain.repository.StorageInfo(0, 0, 0)
    )
    val currentUser by container.authRepository.getCurrentUser().collectAsState(initial = null)
    val isSessionRestoring by container.authRepository.isSessionRestoring.collectAsState()
    val onboardingCompleted by container.settingsDataStore.onboardingCompleted.collectAsState(initial = null)
    val themeMode by container.settingsDataStore.themeMode.collectAsState(initial = "DARK")
    val audioQuality by container.settingsDataStore.audioQuality.collectAsState(initial = "320 kbps")
    val isWifiOnly by container.settingsDataStore.isWifiOnly.collectAsState(initial = true)
    val isOfflineModeOnly by container.settingsDataStore.isOfflineModeOnly.collectAsState(initial = false)
    val isTextScalingEnabled by container.settingsDataStore.isTextScalingEnabled.collectAsState(initial = false)
    val isOnline by container.networkMonitor.isOnline.collectAsState()
    val catalogSyncStatus by container.catalogRepository.getCatalogSyncStatus().collectAsState(
        initial = CatalogSyncStatus()
    )
    val activeSong = currentSong?.let { cur -> allSongs.find { it.id == cur.id } ?: cur }

    val runIfPlayable: (Song, () -> Unit) -> Unit = { song, onPlayable ->
        val isAvailableOffline = song.isDownloaded || downloadedSongs.any { it.id == song.id }
        if ((isOfflineModeOnly || !isOnline) && !isAvailableOffline) {
            scope.launch {
                snackbarHostState.showSnackbar(
                    if (isOfflineModeOnly) {
                        "Offline mode is enabled. Play a downloaded song or disable Offline Mode in Settings."
                    } else {
                        "No internet connection. Play a downloaded song or reconnect to stream."
                    }
                )
            }
        } else {
            onPlayable()
        }
    }

    val playWithOfflineGuard: (Song, List<Song>) -> Unit = { song, queue ->
        runIfPlayable(song) {
            container.playerRepository.playSong(song, queue)
        }
    }

    val addSongToPlaylistWithFeedback: (String, String, String) -> Unit = { playlistId, playlistName, songId ->
        scope.launch {
            runCatching { container.playlistRepository.addSongToPlaylist(playlistId, songId) }
                .onSuccess { outcome ->
                    when (outcome) {
                        AddSongOutcome.ADDED ->
                            snackbarHostState.showSnackbar("Added to \"$playlistName\"")
                        AddSongOutcome.DUPLICATE_EXISTS ->
                            duplicateConfirmTarget = playlistId to songId
                        AddSongOutcome.PLAYLIST_FULL ->
                            snackbarHostState.showSnackbar("Playlist is full (500 tracks max)")
                        AddSongOutcome.GUEST_BLOCKED ->
                            snackbarHostState.showSnackbar("Sign in to edit playlists")
                        AddSongOutcome.PLAYLIST_NOT_FOUND ->
                            snackbarHostState.showSnackbar("Playlist no longer exists")
                    }
                }
                .onFailure { snackbarHostState.showSnackbar(it.message ?: "Could not add song") }
        }
    }

    LaunchedEffect(isSessionRestoring, onboardingCompleted, currentUser) {
        if (isSessionRestoring || onboardingCompleted == null) return@LaunchedEffect
        if (backStack.current == Screen.Splash) {
            val isSignedIn = currentUser != null || container.tokenStore.userId != null
            when {
                onboardingCompleted == false && !isSignedIn -> backStack.replaceAll(Screen.Onboarding)
                isSignedIn -> backStack.replaceAll(Screen.Home)
                else -> backStack.replaceAll(Screen.Auth)
            }
        }
    }

    LaunchedEffect(currentUser) {
        if (currentUser != null && !currentUser!!.isGuest && backStack.current == Screen.Auth && !authLoading) {
            backStack.replaceAll(Screen.Home)
        }
    }

    BackHandler(enabled = isNowPlayingExpanded || backStack.canPop) {
        if (isNowPlayingExpanded) {
            isNowPlayingExpanded = false
        } else {
            backStack.pop()
        }
    }

    val isMainTab = currentScreen in listOf(Screen.Home, Screen.Search, Screen.Library, Screen.Downloads)
    val showMiniPlayer = isMainTab || currentScreen == Screen.OfflineDownloads

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            if (showMiniPlayer) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.background)
                        .navigationBarsPadding()
                ) {
                    // Floating MiniPlayer (76dp)
                    MiniPlayer(
                        song = activeSong,
                        isPlaying = isPlaying,
                        progressMs = currentPositionMs,
                        durationMs = durationMs,
                        onTogglePlayPause = { container.playerRepository.togglePlayPause() },
                        onSkipNext = { container.playerRepository.skipToNext() },
                        onExpandNowPlaying = { isNowPlayingExpanded = true }
                    )

                    if (isMainTab) {
                        // Navigation Bar (80dp)
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 8.dp,
                            modifier = Modifier.height(80.dp)
                        ) {
                            NavigationBarItem(
                                selected = currentScreen == Screen.Home,
                                onClick = { backStack.switchRoot(Screen.Home) },
                                icon = { Icon(Icons.Default.Home, contentDescription = "Home") },
                                label = { Text(stringResource(R.string.nav_home)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = NeonViolet,
                                    selectedTextColor = NeonViolet,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    indicatorColor = NeonViolet.copy(alpha = 0.15f)
                                )
                            )

                            NavigationBarItem(
                                selected = currentScreen == Screen.Search,
                                onClick = { backStack.switchRoot(Screen.Search) },
                                icon = { Icon(Icons.Default.Search, contentDescription = "Search") },
                                label = { Text(stringResource(R.string.nav_search)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = NeonViolet,
                                    selectedTextColor = NeonViolet,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    indicatorColor = NeonViolet.copy(alpha = 0.15f)
                                )
                            )

                            NavigationBarItem(
                                selected = currentScreen == Screen.Library,
                                onClick = { backStack.switchRoot(Screen.Library) },
                                icon = { Icon(Icons.Default.LibraryMusic, contentDescription = "Library") },
                                label = { Text(stringResource(R.string.nav_library)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = NeonViolet,
                                    selectedTextColor = NeonViolet,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    indicatorColor = NeonViolet.copy(alpha = 0.15f)
                                )
                            )

                            NavigationBarItem(
                                selected = currentScreen == Screen.Downloads,
                                onClick = { backStack.switchRoot(Screen.Downloads) },
                                icon = { Icon(Icons.Default.Download, contentDescription = "Downloads") },
                                label = { Text(stringResource(R.string.nav_downloads)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = NeonViolet,
                                    selectedTextColor = NeonViolet,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    indicatorColor = NeonViolet.copy(alpha = 0.15f)
                                )
                            )
                        }
                    }
                }
            }
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                if ((isOfflineModeOnly || !isOnline) &&
                    currentScreen != Screen.Splash &&
                    currentScreen != Screen.Onboarding
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(NeonViolet.copy(alpha = 0.16f))
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isOfflineModeOnly) {
                                "Offline Mode active — only downloaded tracks are playable"
                            } else {
                                "No internet connection — showing downloaded tracks only"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
            when (val screen = currentScreen) {
                is Screen.Splash -> {
                    SplashScreen()
                }

                is Screen.Onboarding -> {
                    OnboardingScreen(
                        onComplete = {
                            scope.launch {
                                container.settingsDataStore.setOnboardingCompleted(true)
                                backStack.replaceAll(Screen.Auth)
                            }
                        }
                    )
                }

                is Screen.Home -> {
                    HomeScreen(
                        quickPicks = quickPicks,
                        jumpBackIn = jumpBackIn,
                        popularArtists = popularArtists,
                        curatedPlaylists = curatedPlaylists,
                        newReleases = newReleases,
                        genres = allGenres,
                        sonicChemistry = sonicChemistry,
                        syncStatus = catalogSyncStatus,
                        onRetrySync = {
                            scope.launch {
                                runCatching { container.catalogRepository.refreshCatalog() }
                            }
                        },
                        onSongClick = { song ->
                            playWithOfflineGuard(song, quickPicks)
                        },
                        onSonicChemistryClick = { tracks ->
                            tracks.firstOrNull()?.let { first ->
                                playWithOfflineGuard(first, tracks)
                            }
                        },
                        onArtistClick = { artistId -> backStack.push(Screen.ArtistDetail(artistId)) },
                        onPlaylistClick = { playlistId -> backStack.push(Screen.PlaylistDetail(playlistId)) },
                        onOpenSettings = { backStack.push(Screen.Settings) }
                    )
                }

                is Screen.Search -> {
                    SearchScreen(
                        onSongClick = { song ->
                            playWithOfflineGuard(song, listOf(song))
                        },
                        onSongMoreClick = { song -> actionSheetSong = song },
                        onArtistClick = { artistId -> backStack.push(Screen.ArtistDetail(artistId)) },
                        onAlbumClick = { albumId -> backStack.push(Screen.AlbumDetail(albumId)) },
                        onPlaylistClick = { playlistId -> backStack.push(Screen.PlaylistDetail(playlistId)) },
                        searchSongs = { q ->
                            allSongs.filter {
                                it.title.contains(q, true) ||
                                    it.artist.contains(q, true) ||
                                    it.artists.any { a -> a.contains(q, true) } ||
                                    it.album.contains(q, true) ||
                                    it.genres.any { genre -> genre.contains(q, true) }
                            }
                        },
                        searchArtists = { q ->
                            popularArtists.filter { it.name.contains(q, true) }
                        },
                        searchAlbums = { q ->
                            allAlbums.filter {
                                it.title.contains(q, true) || it.artist.contains(q, true)
                            }
                        },
                        searchPlaylists = { q ->
                            curatedPlaylists.filter { it.name.contains(q, true) }
                        },
                        genres = allGenres,
                        allSongs = allSongs,
                        catalogVersion = allSongs.size + popularArtists.size + curatedPlaylists.size + allGenres.size,
                        recentSearches = recentSearches,
                        onRecordRecentSearch = { term ->
                            scope.launch {
                                runCatching { container.catalogRepository.saveRecentSearch(term) }
                            }
                        },
                        onClearRecentSearches = {
                            scope.launch {
                                runCatching { container.catalogRepository.clearRecentSearches() }
                            }
                        },
                        isOfflineMode = isOfflineModeOnly || !isOnline,
                        syncStatus = catalogSyncStatus,
                        onRetrySync = {
                            scope.launch {
                                runCatching { container.catalogRepository.refreshCatalog() }
                            }
                        }
                    )
                }

                is Screen.Library -> {
                    LibraryScreen(
                        playlists = userPlaylists,
                        favoriteSongs = favoriteSongs,
                        followedArtists = popularArtists.filter { it.isFollowed },
                        albums = allAlbums,
                        downloadedSongs = downloadedSongs,
                        onPlaylistClick = { id -> backStack.push(Screen.PlaylistDetail(id)) },
                        onLikedSongsClick = { backStack.push(Screen.Favorites) },
                        onHistoryClick = { backStack.push(Screen.History) },
                        onArtistClick = { artistId -> backStack.push(Screen.ArtistDetail(artistId)) },
                        onAlbumClick = { albumId -> backStack.push(Screen.AlbumDetail(albumId)) },
                        onDownloadedSongClick = { song -> playWithOfflineGuard(song, downloadedSongs) },
                        onSongMoreClick = { song -> actionSheetSong = song },
                        onCreatePlaylist = { name, desc, isPublic ->
                            scope.launch {
                                if (currentUser?.isGuest != false) {
                                    snackbarHostState.showSnackbar("Sign in to create playlists")
                                } else {
                                    runCatching {
                                        container.playlistRepository.createPlaylist(name, desc, isPublic)
                                    }.onSuccess {
                                        snackbarHostState.showSnackbar("Created playlist \"$name\"")
                                    }.onFailure {
                                        snackbarHostState.showSnackbar(it.message ?: "Could not create playlist")
                                    }
                                }
                            }
                        },
                        onRenamePlaylist = { id, newName ->
                            scope.launch {
                                container.playlistRepository.renamePlaylist(id, newName)
                                    .onSuccess { snackbarHostState.showSnackbar("Renamed playlist") }
                                    .onFailure { snackbarHostState.showSnackbar(it.message ?: "Rename failed") }
                            }
                        },
                        onUpdatePlaylist = { id, name, desc, isPublic ->
                            scope.launch {
                                container.playlistRepository.updatePlaylist(id, name, desc, isPublic)
                                    .onSuccess { snackbarHostState.showSnackbar("Updated playlist") }
                                    .onFailure { snackbarHostState.showSnackbar(it.message ?: "Update failed") }
                            }
                        },
                        onDeletePlaylist = { id ->
                            scope.launch {
                                container.playlistRepository.deletePlaylist(id)
                                    .onSuccess { snackbarHostState.showSnackbar("Deleted playlist") }
                                    .onFailure { snackbarHostState.showSnackbar(it.message ?: "Delete failed") }
                            }
                        }
                    )
                }

                is Screen.Favorites -> {
                    FavoritesScreen(
                        songs = favoriteSongs,
                        onBack = { backStack.pop() },
                        onSongClick = { song ->
                            playWithOfflineGuard(song, favoriteSongs)
                        },
                        onSongMoreClick = { song -> actionSheetSong = song },
                        onPlayAll = {
                            favoriteSongs.firstOrNull()?.let { first ->
                                playWithOfflineGuard(first, favoriteSongs)
                            }
                        },
                        onShuffleAll = {
                            val shuffled = favoriteSongs.shuffled()
                            shuffled.firstOrNull()?.let { first ->
                                playWithOfflineGuard(first, shuffled)
                            }
                        }
                    )
                }

                is Screen.Downloads, is Screen.OfflineDownloads -> {
                    val isStandaloneOffline = screen is Screen.OfflineDownloads
                    DownloadsScreen(
                        downloadedSongs = downloadedSongs,
                        activeTasks = activeTasks,
                        storageInfo = storageInfo,
                        onSongClick = { song ->
                            playWithOfflineGuard(song, downloadedSongs)
                        },
                        onSongMoreClick = { song -> actionSheetSong = song },
                        onShuffleAll = {
                            if (downloadedSongs.isNotEmpty()) {
                                val shuffled = downloadedSongs.shuffled()
                                playWithOfflineGuard(shuffled.first(), shuffled)
                            }
                        },
                        onDeleteDownload = { songId ->
                            scope.launch { container.downloadRepository.deleteDownload(songId) }
                        },
                        onPauseTask = { songId ->
                            scope.launch { container.downloadRepository.pauseDownload(songId) }
                        },
                        onCancelTask = { songId ->
                            scope.launch { container.downloadRepository.deleteDownload(songId) }
                        },
                        onRetryDownload = { songId ->
                            scope.launch { container.downloadRepository.resumeDownload(songId) }
                        },
                        isStandaloneOfflineMode = isStandaloneOffline,
                        onBackToAuth = { backStack.pop() }
                    )
                }

                is Screen.PlaylistDetail -> {
                    val userOwned = userPlaylists.find { it.id == screen.playlistId }
                    val playlist = userOwned ?: curatedPlaylists.find { it.id == screen.playlistId }
                    PlaylistDetailScreen(
                        playlist = playlist,
                        onBack = { backStack.pop() },
                        onSongClick = { song ->
                            playWithOfflineGuard(song, playlist?.songs ?: listOf(song))
                        },
                        onSongMoreClick = { song -> actionSheetSong = song },
                        onPlayAll = {
                            playlist?.songs?.firstOrNull()?.let { song ->
                                playWithOfflineGuard(song, playlist.songs)
                            }
                        },
                        onShuffleAll = {
                            val shuffled = playlist?.songs?.shuffled().orEmpty()
                            shuffled.firstOrNull()?.let { song ->
                                playWithOfflineGuard(song, shuffled)
                            }
                        },
                        onDownloadAll = {
                            scope.launch {
                                if (currentUser?.isGuest != false) {
                                    snackbarHostState.showSnackbar("Sign in to download songs for offline playback")
                                    return@launch
                                }
                                var queued = 0
                                val waitingWifiSongs = mutableListOf<Song>()
                                var insufficient = 0
                                playlist?.songs?.forEach { s ->
                                    runCatching { container.downloadRepository.enqueueDownload(s) }.onSuccess { outcome ->
                                        when (outcome) {
                                            DownloadEnqueueOutcome.QUEUED -> queued++
                                            DownloadEnqueueOutcome.WAITING_FOR_WIFI -> waitingWifiSongs.add(s)
                                            DownloadEnqueueOutcome.INSUFFICIENT_STORAGE -> insufficient++
                                            else -> Unit
                                        }
                                    }
                                }
                                if (waitingWifiSongs.isNotEmpty()) {
                                    cellularConfirmSongs = waitingWifiSongs
                                }
                                val msg = when {
                                    insufficient > 0 -> "Not enough device storage for $insufficient track(s)"
                                    waitingWifiSongs.isNotEmpty() && queued == 0 -> null
                                    queued > 0 -> "Queued $queued track(s) for download"
                                    else -> "All tracks already downloaded"
                                }
                                if (msg != null) {
                                    snackbarHostState.showSnackbar(msg)
                                }
                            }
                        },
                        isUserPlaylist = userOwned != null,
                        onUpdatePlaylist = if (userOwned != null) {
                            { name, desc, isPublic ->
                                scope.launch {
                                    container.playlistRepository.updatePlaylist(userOwned.id, name, desc, isPublic)
                                        .onSuccess { snackbarHostState.showSnackbar("Updated playlist") }
                                        .onFailure { snackbarHostState.showSnackbar(it.message ?: "Update failed") }
                                }
                            }
                        } else null,
                        onDeletePlaylist = if (userOwned != null) {
                            {
                                backStack.pop()
                                scope.launch {
                                    runCatching { container.playlistRepository.deletePlaylist(userOwned.id) }
                                        .onSuccess { snackbarHostState.showSnackbar("Deleted playlist") }
                                        .onFailure { snackbarHostState.showSnackbar(it.message ?: "Could not delete playlist") }
                                }
                            }
                        } else null,
                        onRemoveSong = if (userOwned != null) {
                            { song ->
                                scope.launch {
                                    runCatching { container.playlistRepository.removeSongFromPlaylist(userOwned.id, song.id) }
                                        .onSuccess { snackbarHostState.showSnackbar("Removed \"${song.title}\"") }
                                        .onFailure { snackbarHostState.showSnackbar(it.message ?: "Could not remove song") }
                                }
                            }
                        } else null,
                        onRemoveSongAt = if (userOwned != null) {
                            { index ->
                                val removedTitle = userOwned.songs.getOrNull(index)?.title
                                scope.launch {
                                    runCatching { container.playlistRepository.removeSongAt(userOwned.id, index) }
                                        .onSuccess {
                                            snackbarHostState.showSnackbar(
                                                if (removedTitle != null) "Removed \"$removedTitle\"" else "Removed song"
                                            )
                                        }
                                        .onFailure { snackbarHostState.showSnackbar(it.message ?: "Could not remove song") }
                                }
                            }
                        } else null,
                        onReorderSongs = if (userOwned != null) {
                            { fromIndex, toIndex ->
                                scope.launch {
                                    container.playlistRepository.reorderPlaylistSongs(userOwned.id, fromIndex, toIndex)
                                        .onFailure { snackbarHostState.showSnackbar(it.message ?: "Could not reorder songs") }
                                }
                            }
                        } else null,
                        onAddSongToPlaylist = if (userOwned != null) {
                            { songId ->
                                addSongToPlaylistWithFeedback(userOwned.id, userOwned.name, songId)
                            }
                        } else null,
                        availableCatalogSongs = allSongs
                    )
                }

                is Screen.ArtistDetail -> {
                    val matchedArtist = popularArtists.find { it.id == screen.artistId }
                        ?: popularArtists.find { it.name.equals(screen.artistId, ignoreCase = true) }
                        ?: run {
                            val artistSongs = allSongs.filter {
                                it.artistId == screen.artistId || it.artist.equals(screen.artistId, ignoreCase = true)
                            }
                            val artistAlbums = allAlbums.filter {
                                it.artistId == screen.artistId || it.artist.equals(screen.artistId, ignoreCase = true)
                            }
                            if (artistSongs.isEmpty() && artistAlbums.isEmpty()) null
                            else com.melodia.app.domain.model.Artist(
                                id = screen.artistId,
                                name = artistSongs.firstOrNull()?.artist ?: artistAlbums.firstOrNull()?.artist ?: "Artist",
                                bio = "",
                                imageUrl = artistSongs.firstOrNull()?.coverUrl ?: artistAlbums.firstOrNull()?.coverUrl.orEmpty(),
                                monthlyListeners = "0",
                                isVerified = false,
                                topSongs = artistSongs,
                                albums = artistAlbums
                            )
                        }
                    ArtistDetailScreen(
                        artist = matchedArtist,
                        onBack = { backStack.pop() },
                        onSongClick = { song ->
                            playWithOfflineGuard(song, matchedArtist?.topSongs ?: listOf(song))
                        },
                        onSongMoreClick = { song -> actionSheetSong = song },
                        onPlayAll = {
                            val tracks = matchedArtist?.topSongs.orEmpty()
                            tracks.firstOrNull()?.let { first ->
                                playWithOfflineGuard(first, tracks)
                            }
                        },
                        onShuffleAll = {
                            val shuffled = matchedArtist?.topSongs?.shuffled().orEmpty()
                            shuffled.firstOrNull()?.let { first ->
                                playWithOfflineGuard(first, shuffled)
                            }
                        },
                        onAlbumClick = { albumId -> backStack.push(Screen.AlbumDetail(albumId)) },
                        onToggleFollow = { artistId ->
                            scope.launch {
                                if (currentUser?.isGuest != false) {
                                    snackbarHostState.showSnackbar("Sign in to follow artists")
                                } else {
                                    runCatching { container.catalogRepository.toggleFollowArtist(artistId) }
                                        .onFailure { snackbarHostState.showSnackbar(it.message ?: "Could not update follow status") }
                                }
                            }
                        }
                    )
                }

                is Screen.AlbumDetail -> {
                    val album by container.catalogRepository.getAlbumById(screen.albumId)
                        .collectAsState(initial = allAlbums.find { it.id == screen.albumId })
                    AlbumDetailScreen(
                        album = album,
                        onBack = { backStack.pop() },
                        onSongClick = { song ->
                            playWithOfflineGuard(song, album?.songs ?: listOf(song))
                        },
                        onSongMoreClick = { song -> actionSheetSong = song },
                        onPlayAll = {
                            val tracks = album?.songs.orEmpty()
                            tracks.firstOrNull()?.let { first ->
                                playWithOfflineGuard(first, tracks)
                            }
                        },
                        onShuffleAll = {
                            val shuffled = album?.songs?.shuffled().orEmpty()
                            shuffled.firstOrNull()?.let { first ->
                                playWithOfflineGuard(first, shuffled)
                            }
                        },
                        onArtistClick = { artistId -> backStack.push(Screen.ArtistDetail(artistId)) }
                    )
                }

                is Screen.History -> {
                    val groupedHistorySongs = remember(listeningHistoryEntries) {
                        HistoryGrouper.groupByDay(listeningHistoryEntries)
                            .flatMap { group -> group.entries.map { it.song } }
                            .distinctBy { it.id }
                    }
                    HistoryScreen(
                        entries = listeningHistoryEntries,
                        onBack = { backStack.pop() },
                        onSongClick = { song ->
                            playWithOfflineGuard(song, groupedHistorySongs)
                        },
                        onSongMoreClick = { song -> actionSheetSong = song },
                        onClearHistory = {
                            scope.launch {
                                runCatching { container.catalogRepository.clearListeningHistory() }
                            }
                        }
                    )
                }

                is Screen.Settings -> {
                    SettingsScreen(
                        currentUser = currentUser,
                        themeMode = themeMode,
                        audioQuality = audioQuality,
                        isWifiOnly = isWifiOnly,
                        isOfflineModeOnly = isOfflineModeOnly,
                        isTextScalingEnabled = isTextScalingEnabled,
                        melodiaUsedBytes = storageInfo.melodiaUsedBytes,
                        onThemeModeChange = { mode ->
                            scope.launch { container.settingsDataStore.setThemeMode(mode) }
                        },
                        onAudioQualityChange = { quality ->
                            scope.launch { container.settingsDataStore.setAudioQuality(quality) }
                        },
                        onWifiOnlyChange = { enabled ->
                            scope.launch { container.settingsDataStore.setWifiOnly(enabled) }
                        },
                        onOfflineModeChange = { enabled ->
                            scope.launch { container.settingsDataStore.setOfflineModeOnly(enabled) }
                        },
                        onTextScalingChange = { enabled ->
                            scope.launch { container.settingsDataStore.setTextScalingEnabled(enabled) }
                        },
                        onClearCache = {
                            runCatching { context.cacheDir.deleteRecursively() }
                        },
                        onOpenArtistStudio = {
                            if (currentUser?.role == "artist") {
                                backStack.push(Screen.ArtistStudio)
                            }
                        },
                        onRequestArtistRole = { stageName ->
                            scope.launch {
                                container.authRepository.requestArtistRole(stageName)
                                    .onSuccess {
                                        snackbarHostState.showSnackbar("Artist request submitted for \"$stageName\". Waiting for Admin approval.")
                                    }
                                    .onFailure { err ->
                                        snackbarHostState.showSnackbar(err.message ?: "Could not submit artist request")
                                    }
                            }
                        },
                        onBack = { backStack.pop() },
                        onLogout = {
                            scope.launch {
                                container.authRepository.logout()
                                backStack.replaceAll(Screen.Auth)
                            }
                        },
                        onOpenAuth = { backStack.push(Screen.Auth) }
                    )
                }

                is Screen.ArtistStudio -> {
                    if (currentUser?.role == "artist") {
                        ArtistStudioScreen(
                            currentUser = currentUser,
                            onBack = { backStack.pop() },
                            catalogRepository = container.catalogRepository
                        )
                    } else {
                        LaunchedEffect(Unit) {
                            backStack.pop()
                        }
                    }
                }

                is Screen.Auth -> {
                    AuthScreen(
                        onLoginSubmit = { email, pass ->
                            scope.launch {
                                authLoading = true
                                authError = null
                                val result = container.authRepository.login(email, pass)
                                authLoading = false
                                result.onSuccess {
                                    backStack.replaceAll(Screen.Home)
                                }.onFailure { err ->
                                    authError = err.message ?: "Login failed"
                                }
                            }
                        },
                        onRegisterSubmit = { user, email, pass, genres ->
                            scope.launch {
                                authLoading = true
                                authError = null
                                val result = container.authRepository.register(user, email, pass)
                                if (result.isSuccess) {
                                    container.authRepository.savePreferredGenres(genres)
                                    authLoading = false
                                    backStack.replaceAll(Screen.Home)
                                } else {
                                    authLoading = false
                                    authError = result.exceptionOrNull()?.message ?: "Registration failed"
                                }
                            }
                        },
                        onGuestLogin = {
                            scope.launch {
                                authLoading = true
                                authError = null
                                container.authRepository.loginAsGuest()
                                authLoading = false
                                backStack.replaceAll(Screen.Home)
                            }
                        },
                        availableGenreNames = allGenres.map { it.name },
                        isLoading = authLoading,
                        errorMessage = authError,
                        onClearError = { authError = null },
                        isOnline = isOnline,
                        onOpenOfflineDownloads = { backStack.push(Screen.OfflineDownloads) }
                    )
                }
            }
                }
            }

            // Full-Screen NowPlaying Overlay with Slide Animation
            AnimatedVisibility(
                visible = isNowPlayingExpanded,
                enter = slideInVertically(initialOffsetY = { it }),
                exit = slideOutVertically(targetOffsetY = { it })
            ) {
                NowPlayingScreen(
                    song = activeSong,
                    isPlaying = isPlaying,
                    isBuffering = isBuffering,
                    currentPositionMs = currentPositionMs,
                    durationMs = durationMs,
                    isShuffle = isShuffle,
                    repeatMode = repeatMode,
                    onClose = { isNowPlayingExpanded = false },
                    onTogglePlayPause = { container.playerRepository.togglePlayPause() },
                    onSeekTo = { pos -> container.playerRepository.seekTo(pos) },
                    onSkipNext = { container.playerRepository.skipToNext() },
                    onSkipPrevious = { container.playerRepository.skipToPrevious() },
                    onToggleShuffle = { container.playerRepository.toggleShuffle() },
                    onToggleRepeat = { container.playerRepository.toggleRepeat() },
                    onToggleFavorite = { id ->
                        scope.launch {
                            if (currentUser?.isGuest != false) {
                                snackbarHostState.showSnackbar("Sign in to save favourite songs")
                            } else {
                                runCatching { container.catalogRepository.toggleFavorite(id) }
                                    .onFailure { snackbarHostState.showSnackbar(it.message ?: "Could not update favorite") }
                            }
                        }
                    },
                    onOpenQueue = { showQueueSheet = true },
                    onOpenSleepTimer = { showSleepTimerSheet = true },
                    onOpenLyrics = { showLyricsSheet = true },
                    onOpenCredits = { creditsSheetSong = activeSong },
                    onArtistClick = { artistId ->
                        isNowPlayingExpanded = false
                        backStack.push(Screen.ArtistDetail(artistId))
                    }
                )
            }
        }
    }

    // Modal Sheets
    if (actionSheetSong != null) {
        SongActionSheet(
            song = actionSheetSong?.let { s -> allSongs.find { it.id == s.id } ?: s },
            onDismiss = { actionSheetSong = null },
            onToggleFavorite = { id ->
                scope.launch {
                    if (currentUser?.isGuest != false) {
                        snackbarHostState.showSnackbar("Sign in to save favourite songs")
                    } else {
                        runCatching { container.catalogRepository.toggleFavorite(id) }
                            .onFailure { snackbarHostState.showSnackbar(it.message ?: "Could not update favorite") }
                    }
                }
            },
            onAddToPlaylist = { id ->
                if (currentUser?.isGuest != false) {
                    scope.launch { snackbarHostState.showSnackbar("Sign in to add songs to playlists") }
                } else {
                    playlistPickerSongId = id
                }
            },
            onPlayNext = { song ->
                runIfPlayable(song) {
                    container.playerRepository.playNext(song)
                    scope.launch {
                        snackbarHostState.showSnackbar("Added \"${song.title}\" to play next")
                    }
                }
            },
            onDownload = { song ->
                scope.launch {
                    if (currentUser?.isGuest != false) {
                        snackbarHostState.showSnackbar("Sign in to download songs for offline playback")
                    } else {
                        runCatching { container.downloadRepository.enqueueDownload(song) }
                            .onSuccess { outcome ->
                                when (outcome) {
                                    DownloadEnqueueOutcome.QUEUED ->
                                        snackbarHostState.showSnackbar("Downloading \"${song.title}\"")
                                    DownloadEnqueueOutcome.WAITING_FOR_WIFI -> {
                                        cellularConfirmSongs = listOf(song)
                                    }
                                    DownloadEnqueueOutcome.INSUFFICIENT_STORAGE ->
                                        snackbarHostState.showSnackbar("Not enough device storage for download")
                                    DownloadEnqueueOutcome.ALREADY_DOWNLOADED ->
                                        snackbarHostState.showSnackbar("Already downloaded")
                                    DownloadEnqueueOutcome.GUEST_BLOCKED ->
                                        snackbarHostState.showSnackbar("Sign in to download songs for offline playback")
                                }
                            }
                            .onFailure { snackbarHostState.showSnackbar(it.message ?: "Download failed") }
                    }
                }
            },
            onOpenSleepTimer = { showSleepTimerSheet = true },
            onViewArtist = { artistId -> backStack.push(Screen.ArtistDetail(artistId)) },
            onViewAlbum = { albumId -> backStack.push(Screen.AlbumDetail(albumId)) },
            onViewCredits = { song -> creditsSheetSong = song }
        )
    }

    if (creditsSheetSong != null) {
        SongCreditsSheet(
            song = creditsSheetSong?.let { s -> allSongs.find { it.id == s.id } ?: s },
            onDismiss = { creditsSheetSong = null },
            onArtistClick = { artistId ->
                creditsSheetSong = null
                isNowPlayingExpanded = false
                backStack.push(Screen.ArtistDetail(artistId))
            }
        )
    }

    playlistPickerSongId?.let { targetSongId ->
        var showInlineCreate by remember(targetSongId) { mutableStateOf(userPlaylists.isEmpty()) }
        var newPlaylistName by remember(targetSongId) { mutableStateOf("") }
        var newPlaylistIsPublic by remember(targetSongId) { mutableStateOf(true) }
        val isValidNewName = newPlaylistName.trim().length in 1..100

        AlertDialog(
            onDismissRequest = { playlistPickerSongId = null },
            title = { Text("Add to Playlist") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (showInlineCreate) {
                        if (userPlaylists.isEmpty()) {
                            Text(
                                text = "You have no playlists yet. Create one below to add this song:",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            TextButton(
                                onClick = { showInlineCreate = false },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text("← Choose existing playlist", color = NeonViolet)
                            }
                        }
                        OutlinedTextField(
                            value = newPlaylistName,
                            onValueChange = { if (it.length <= 100) newPlaylistName = it },
                            label = { Text(stringResource(R.string.playlist_name)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Public Playlist",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Switch(
                                checked = newPlaylistIsPublic,
                                onCheckedChange = { newPlaylistIsPublic = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = NeonViolet
                                )
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 240.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            userPlaylists.forEach { pl ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clickable {
                                            playlistPickerSongId = null
                                            addSongToPlaylistWithFeedback(pl.id, pl.name, targetSongId)
                                        }
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("${pl.name} (${pl.songCount} tracks)")
                                }
                            }
                        }
                        TextButton(
                            onClick = { showInlineCreate = true },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text("+ Create New Playlist", color = NeonViolet)
                        }
                    }
                }
            },
            confirmButton = {
                if (showInlineCreate) {
                    Button(
                        onClick = {
                            val cleanName = newPlaylistName.trim()
                            val isPublic = newPlaylistIsPublic
                            playlistPickerSongId = null
                            scope.launch {
                                runCatching {
                                    container.playlistRepository.createPlaylist(
                                        name = cleanName,
                                        description = "",
                                        isPublic = isPublic,
                                        initialSongIds = listOf(targetSongId)
                                    )
                                }.onSuccess { created ->
                                    snackbarHostState.showSnackbar("Created \"${created.name}\" and added song")
                                }.onFailure {
                                    snackbarHostState.showSnackbar(it.message ?: "Could not create playlist")
                                }
                            }
                        },
                        enabled = isValidNewName,
                        colors = ButtonDefaults.buttonColors(containerColor = NeonViolet)
                    ) {
                        Text("Create & Add")
                    }
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { playlistPickerSongId = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    duplicateConfirmTarget?.let { (plId, sId) ->
        AlertDialog(
            onDismissRequest = { duplicateConfirmTarget = null },
            title = { Text("Song Already in Playlist") },
            text = { Text("This song is already in the selected playlist. Add it again anyway?") },
            confirmButton = {
                Button(
                    onClick = {
                        duplicateConfirmTarget = null
                        scope.launch {
                            runCatching { container.playlistRepository.addSongToPlaylist(plId, sId, allowDuplicate = true) }
                                .onSuccess { outcome ->
                                    when (outcome) {
                                        AddSongOutcome.ADDED -> snackbarHostState.showSnackbar("Song added to playlist")
                                        AddSongOutcome.PLAYLIST_FULL -> snackbarHostState.showSnackbar("Playlist is full (500 tracks max)")
                                        else -> Unit
                                    }
                                }
                                .onFailure { snackbarHostState.showSnackbar(it.message ?: "Could not add song") }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonViolet)
                ) {
                    Text("Add Anyway")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { duplicateConfirmTarget = null }) {
                    Text("Skip")
                }
            }
        )
    }

    if (showLyricsSheet) {
        LyricsSheet(
            song = activeSong,
            currentPositionMs = currentPositionMs,
            onDismiss = { showLyricsSheet = false },
            onSeekToLine = { pos -> container.playerRepository.seekTo(pos) }
        )
    }

    if (showSleepTimerSheet) {
        SleepTimerSheet(
            song = activeSong,
            config = sleepTimerConfig,
            onDismiss = { showSleepTimerSheet = false },
            onStartTimer = { mins, smooth -> container.playerRepository.setSleepTimer(mins, smooth) },
            onCancelTimer = { container.playerRepository.cancelSleepTimer() }
        )
    }

    if (showQueueSheet) {
        QueueSheet(
            currentSong = activeSong,
            queue = currentQueue,
            onDismiss = { showQueueSheet = false },
            onSongClick = { song -> playWithOfflineGuard(song, currentQueue) },
            onRemoveFromQueue = { index -> container.playerRepository.removeFromQueue(index) },
            onClearQueue = { container.playerRepository.clearQueue() },
            onShuffleRemaining = { container.playerRepository.toggleShuffle() },
            onReorderQueue = { fromIndex, toIndex ->
                container.playerRepository.reorderQueue(fromIndex, toIndex)
            }
        )
    }

    if (guestPreviewReached) {
        AlertDialog(
            onDismissRequest = { container.playerRepository.dismissGuestPreviewNotice() },
            title = { Text("30-Second Guest Preview Ended") },
            text = { Text("Sign in with a free Melodia account to stream full tracks, create playlists, and download songs offline.") },
            confirmButton = {
                Button(
                    onClick = {
                        container.playerRepository.dismissGuestPreviewNotice()
                        backStack.replaceAll(Screen.Auth)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonViolet)
                ) {
                    Text("Sign In")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { container.playerRepository.dismissGuestPreviewNotice() }) {
                    Text("Later")
                }
            }
        )
    }

    if (cellularConfirmSongs.isNotEmpty()) {
        val pendingSongs = cellularConfirmSongs
        val trackSummary = if (pendingSongs.size == 1) {
            "\"${pendingSongs.first().title}\""
        } else {
            "${pendingSongs.size} tracks"
        }
        AlertDialog(
            onDismissRequest = { cellularConfirmSongs = emptyList() },
            title = { Text("Wi-Fi Only Enabled") },
            text = {
                Text(
                    "Wi-Fi Only downloads is enabled in Settings and no unmetered Wi-Fi connection is available. Download $trackSummary over mobile data now, or wait for Wi-Fi?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        cellularConfirmSongs = emptyList()
                        scope.launch {
                            var queued = 0
                            pendingSongs.forEach { song ->
                                runCatching {
                                    container.downloadRepository.enqueueDownload(song, allowCellularOnce = true)
                                }.onSuccess { outcome ->
                                    if (outcome == DownloadEnqueueOutcome.QUEUED) queued++
                                }
                            }
                            if (queued > 0) {
                                val msg = if (queued == 1 && pendingSongs.size == 1) {
                                    "Downloading \"${pendingSongs.first().title}\" via mobile data"
                                } else {
                                    "Downloading $queued track(s) via mobile data"
                                }
                                snackbarHostState.showSnackbar(msg)
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonViolet)
                ) {
                    Text("Download via Mobile Data")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { cellularConfirmSongs = emptyList() }) {
                    Text("Wait for Wi-Fi")
                }
            }
        )
    }
}
