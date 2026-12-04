package com.melodia.app.data.repository

import com.melodia.app.data.local.security.TokenStoreInterface
import com.melodia.app.data.remote.firebase.AuthGateway
import com.melodia.app.data.remote.firebase.FirebaseAuthGateway
import com.melodia.app.data.remote.firebase.UserProfileUpdate
import com.melodia.app.domain.model.User
import com.melodia.app.domain.repository.AuthRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AuthRepositoryImpl(
    private val tokenStore: TokenStoreInterface,
    private val authGateway: AuthGateway = FirebaseAuthGateway(),
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
    private val onLogoutCleanup: suspend () -> Unit = {},
    private val onDeleteAccountCleanup: suspend () -> Unit = onLogoutCleanup
) : AuthRepository {

    private val currentUserFlow = MutableStateFlow<User?>(null)
    private val existingUid = authGateway.currentUserId()?.takeIf { it.isNotBlank() }
    private val _isSessionRestoring = MutableStateFlow(existingUid != null)
    override val isSessionRestoring: StateFlow<Boolean> = _isSessionRestoring.asStateFlow()
    private var profileObserverJob: Job? = null

    init {
        if (existingUid != null) {
            scope.launch {
                try {
                    val restored = try {
                        authGateway.fetchUserProfile(existingUid)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: IllegalStateException) {
                        // Account suspended or deactivated remotely: revoke local session.
                        runCatching { authGateway.signOut() }
                        tokenStore.clear()
                        null
                    } catch (_: Exception) {
                        // Transient network/backend failure: preserve local Firebase Auth user offline.
                        authGateway.cachedUser(existingUid)
                    }
                    currentUserFlow.value = restored
                    if (restored == null) {
                        runCatching { authGateway.signOut() }
                        tokenStore.clear()
                    } else if (!restored.isGuest) {
                        startObservingUserProfile(restored.id)
                    }
                } finally {
                    _isSessionRestoring.value = false
                }
            }
        }
    }

    private fun startObservingUserProfile(uid: String) {
        profileObserverJob?.cancel()
        profileObserverJob = scope.launch {
            authGateway.observeUserProfile(uid).collect { update ->
                val active = currentUserFlow.value
                if (active == null || active.id != uid || active.isGuest) {
                    return@collect
                }
                when (update) {
                    is UserProfileUpdate.Active -> {
                        currentUserFlow.value = update.user
                    }
                    is UserProfileUpdate.Disabled -> {
                        runCatching { onLogoutCleanup() }
                        runCatching { authGateway.signOut() }
                        tokenStore.clear()
                        currentUserFlow.value = null
                        profileObserverJob?.cancel()
                    }
                    is UserProfileUpdate.MissingOrUnchanged -> {
                        // Keep active session intact if document snapshot is temporarily absent.
                    }
                }
            }
        }
    }

    override fun getCurrentUser(): Flow<User?> = currentUserFlow.asStateFlow()

    override suspend fun login(email: String, password: String): Result<User> {
        val trimmedEmail = email.trim()
        if (trimmedEmail.isBlank() || !trimmedEmail.contains("@") || password.length < 6) {
            return Result.failure(IllegalArgumentException("Invalid email or password (min 6 characters)"))
        }

        val result = authGateway.signIn(trimmedEmail, password)
        result.onSuccess { user ->
            tokenStore.userId = user.id
            currentUserFlow.value = user
            if (!user.isGuest) {
                startObservingUserProfile(user.id)
            }
        }
        return result
    }

    override suspend fun register(username: String, email: String, password: String): Result<User> {
        val trimmedEmail = email.trim()
        if (trimmedEmail.isBlank() || !trimmedEmail.contains("@")) {
            return Result.failure(IllegalArgumentException("Please enter a valid email address"))
        }
        if (password.length < 8) {
            return Result.failure(IllegalArgumentException("Password must be at least 8 characters"))
        }

        val result = authGateway.register(username, trimmedEmail, password)
        result.onSuccess { user ->
            tokenStore.userId = user.id
            currentUserFlow.value = user
            if (!user.isGuest) {
                startObservingUserProfile(user.id)
            }
        }
        return result
    }

    override suspend fun loginAsGuest(): User {
        profileObserverJob?.cancel()
        profileObserverJob = null
        tokenStore.clear()
        val guest = authGateway.signInAnonymously().getOrElse {
            User(
                id = "guest_offline",
                email = "guest@melodia.local",
                displayName = "Guest Listener",
                isGuest = true
            )
        }
        currentUserFlow.value = guest
        return guest
    }

    override suspend fun logout() {
        profileObserverJob?.cancel()
        profileObserverJob = null
        runCatching { onLogoutCleanup() }
        runCatching { authGateway.signOut() }
        tokenStore.clear()
        currentUserFlow.value = null
    }

    override suspend fun savePreferredGenres(genres: List<String>) {
        val current = currentUserFlow.value ?: return
        currentUserFlow.value = current.copy(preferredGenres = genres)
        if (!current.isGuest) {
            authGateway.savePreferredGenres(current.id, genres)
        }
    }

    override suspend fun requestArtistRole(artistName: String): Result<Unit> {
        val current = currentUserFlow.value
            ?: return Result.failure(IllegalStateException("Sign in required"))
        if (current.isGuest) {
            return Result.failure(IllegalStateException("Sign in required to apply as an Artist"))
        }
        val cleanName = artistName.trim()
        if (cleanName.isBlank() || cleanName.length > 200) {
            return Result.failure(IllegalArgumentException("Artist name must be between 1 and 200 characters"))
        }
        val result = authGateway.requestArtistRole(current.id, cleanName)
        result.onSuccess {
            currentUserFlow.value = current.copy(
                artistRequestStatus = "pending",
                requestedArtistName = cleanName
            )
        }
        return result
    }

    override suspend fun deleteAccount(password: String): Result<Unit> {
        val current = currentUserFlow.value
            ?: return Result.failure(IllegalStateException("Sign in required"))
        if (current.isGuest) {
            return Result.failure(IllegalStateException("Guest accounts cannot be deleted"))
        }
        val result = authGateway.deleteAccount(password)
        result.onSuccess {
            profileObserverJob?.cancel()
            profileObserverJob = null
            runCatching { onDeleteAccountCleanup() }
            tokenStore.clear()
            currentUserFlow.value = null
        }
        return result
    }
}
