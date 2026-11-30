package com.melodia.app.data.repository

import com.melodia.app.data.local.security.TokenStoreInterface
import com.melodia.app.data.remote.firebase.AuthGateway
import com.melodia.app.data.remote.firebase.FirebaseAuthGateway
import com.melodia.app.domain.model.User
import com.melodia.app.domain.repository.AuthRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AuthRepositoryImpl(
    private val tokenStore: TokenStoreInterface,
    private val authGateway: AuthGateway = FirebaseAuthGateway(),
    scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
) : AuthRepository {

    private val currentUserFlow = MutableStateFlow<User?>(null)

    init {
        val existingUid = authGateway.currentUserId()
        if (!existingUid.isNullOrBlank()) {
            scope.launch {
                val restored = runCatching { authGateway.fetchUserProfile(existingUid) }.getOrNull()
                if (restored != null) {
                    currentUserFlow.value = restored
                } else {
                    runCatching { authGateway.signOut() }
                    tokenStore.clear()
                    currentUserFlow.value = null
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
        }
        return result
    }

    override suspend fun loginAsGuest(): User {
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
        authGateway.signOut()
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
}
