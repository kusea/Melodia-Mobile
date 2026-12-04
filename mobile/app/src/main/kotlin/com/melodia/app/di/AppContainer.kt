package com.melodia.app.di

import android.content.Context
import com.melodia.app.data.local.downloads.LocalDownloadStore
import com.melodia.app.data.local.network.NetworkMonitor
import com.melodia.app.data.local.preferences.PlaybackQueueStore
import com.melodia.app.data.local.preferences.SettingsDataStore
import com.melodia.app.data.local.security.TokenStore
import com.melodia.app.data.remote.firebase.FirebaseAuthGateway
import com.melodia.app.data.remote.firebase.FirebaseProvider
import com.melodia.app.data.remote.firebase.FirestoreCatalogDataSource
import com.melodia.app.data.remote.firebase.FirestorePlaylistDataSource
import com.melodia.app.data.remote.firebase.RemoteConfigManager
import com.melodia.app.data.repository.AuthRepositoryImpl
import com.melodia.app.data.repository.CatalogRepositoryImpl
import com.melodia.app.data.repository.DownloadRepositoryImpl
import com.melodia.app.data.repository.PlayerRepositoryImpl
import com.melodia.app.data.repository.PlaylistRepositoryImpl
import com.melodia.app.domain.repository.AuthRepository
import com.melodia.app.domain.repository.CatalogRepository
import com.melodia.app.domain.repository.DownloadRepository
import com.melodia.app.domain.repository.PlayerRepository
import com.melodia.app.domain.repository.PlaylistRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File

interface AppContainer {
    val tokenStore: TokenStore
    val settingsDataStore: SettingsDataStore
    val localDownloadStore: LocalDownloadStore
    val networkMonitor: NetworkMonitor
    val remoteConfigManager: RemoteConfigManager
    val catalogRepository: CatalogRepository
    val playlistRepository: PlaylistRepository
    val authRepository: AuthRepository
    val downloadRepository: DownloadRepository
    val playerRepository: PlayerRepository
}

class DefaultAppContainer(private val context: Context) : AppContainer {
    override val tokenStore: TokenStore by lazy { TokenStore(context) }
    override val settingsDataStore: SettingsDataStore by lazy { SettingsDataStore(context) }
    override val remoteConfigManager: RemoteConfigManager by lazy { RemoteConfigManager() }
    override val localDownloadStore: LocalDownloadStore by lazy {
        val initialUid = runCatching {
            FirebaseProvider.auth.currentUser?.takeIf { !it.isAnonymous }?.uid
        }.getOrNull() ?: tokenStore.userId?.takeIf { it.isNotBlank() }
        LocalDownloadStore.getInstance(
            baseDir = File(context.filesDir, "melodia_downloads"),
            userScoped = true,
            initialUserId = initialUid
        )
    }
    override val networkMonitor: NetworkMonitor by lazy {
        NetworkMonitor(context)
    }
    override val catalogRepository: CatalogRepository by lazy {
        CatalogRepositoryImpl(
            catalogDataSource = FirestoreCatalogDataSource(FirebaseProvider.firestore),
            authRepository = authRepository,
            downloadedSongIdsFlow = localDownloadStore.recordsFlow.map { records ->
                records.map { it.songId }.toSet()
            },
            localRecentSearchStore = settingsDataStore
        )
    }
    override val playlistRepository: PlaylistRepository by lazy {
        PlaylistRepositoryImpl(
            playlistDataSource = FirestorePlaylistDataSource(FirebaseProvider.firestore),
            authRepository = authRepository,
            catalogRepository = catalogRepository
        )
    }
    override val authRepository: AuthRepository by lazy {
        AuthRepositoryImpl(
            tokenStore = tokenStore,
            authGateway = FirebaseAuthGateway(FirebaseProvider.auth, FirebaseProvider.firestore),
            onLogoutCleanup = {
                downloadRepository.clearTransientDownloadsOnLogout()
                playerRepository.clearQueue()
            },
            onDeleteAccountCleanup = {
                downloadRepository.clearAllDownloads()
                localDownloadStore.setActiveUser(null)
                playbackQueueStore.clear()
                playerRepository.clearQueue()
            }
        )
    }
    override val downloadRepository: DownloadRepository by lazy {
        DownloadRepositoryImpl(
            context = context,
            localDownloadStore = localDownloadStore,
            settingsDataStore = settingsDataStore,
            authRepository = authRepository,
            catalogRepository = catalogRepository,
            isOnlineProvider = { networkMonitor.isOnline.value }
        )
    }
    private val playbackQueueStore: PlaybackQueueStore by lazy {
        PlaybackQueueStore(File(context.filesDir, "melodia_queue"))
    }
    @Volatile
    private var offlineModeOnlySnapshot: Boolean = false

    private val settingsObserverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO).apply {
        launch {
            settingsDataStore.isOfflineModeOnly.collect { enabled ->
                offlineModeOnlySnapshot = enabled
            }
        }
        launch {
            combine(
                authRepository.getCurrentUser(),
                authRepository.isSessionRestoring
            ) { user, restoring ->
                user to restoring
            }.collect { (user, restoring) ->
                if (user != null) {
                    localDownloadStore.setActiveUser(if (user.isGuest) null else user.id)
                } else if (!restoring) {
                    localDownloadStore.setActiveUser(null)
                }
            }
        }
    }

    override val playerRepository: PlayerRepository by lazy {
        PlayerRepositoryImpl(
            context = context,
            authRepository = authRepository,
            catalogRepository = catalogRepository,
            resolveLocalEncryptedPath = localDownloadStore::getLocalFilePath,
            playbackQueueStore = playbackQueueStore,
            isOnlineProvider = { networkMonitor.isOnline.value },
            isOfflineModeProvider = { offlineModeOnlySnapshot },
            isStreamingDisabledProvider = { remoteConfigManager.config.value.killSwitchStreaming }
        )
    }
}
