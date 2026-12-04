package com.melodia.app.data.repository

import com.melodia.app.data.local.security.MemoryTokenStore
import com.melodia.app.data.remote.firebase.AuthGateway
import com.melodia.app.data.remote.firebase.UserProfileUpdate
import com.melodia.app.domain.model.User
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class FakeAuthGateway : AuthGateway {
    var signedInUser: User? = null
    var initialUserId: String? = null
    var cachedUserValue: User? = null
    var fetchProfileException: Throwable? = null
    var nextSignInResult: Result<User>? = null
    var nextRegisterResult: Result<User>? = null
    var nextGuestResult: Result<User>? = null
    var nextDeleteAccountResult: Result<Unit> = Result.success(Unit)
    var signInCalled = false
    var registerCalled = false
    var signOutCalled = false
    var deleteAccountPassword: String? = null
    var savedGenres: Pair<String, List<String>>? = null
    var requestedArtist: Pair<String, String>? = null
    val profileUpdates = MutableSharedFlow<UserProfileUpdate>(extraBufferCapacity = 8)

    override fun currentUserId(): String? = signedInUser?.id ?: initialUserId

    override fun observeUserProfile(uid: String): Flow<UserProfileUpdate> = profileUpdates

    override suspend fun signIn(email: String, password: String): Result<User> {
        signInCalled = true
        return nextSignInResult ?: Result.success(
            User(
                id = "uid_1",
                email = email,
                displayName = email.substringBefore("@"),
                isGuest = false
            )
        ).also { result -> result.onSuccess { signedInUser = it } }
    }

    override suspend fun register(username: String, email: String, password: String): Result<User> {
        registerCalled = true
        return nextRegisterResult ?: Result.success(
            User(
                id = "uid_new",
                email = email,
                displayName = username.ifBlank { email.substringBefore("@") },
                isGuest = false
            )
        ).also { result -> result.onSuccess { signedInUser = it } }
    }

    override suspend fun signInAnonymously(): Result<User> {
        return nextGuestResult ?: Result.success(
            User(
                id = "guest_1",
                email = "guest@melodia.local",
                displayName = "Guest Listener",
                isGuest = true
            )
        ).also { result -> result.onSuccess { signedInUser = it } }
    }

    override suspend fun fetchUserProfile(uid: String): User? {
        fetchProfileException?.let { throw it }
        return signedInUser?.takeIf { it.id == uid }
    }

    override fun cachedUser(uid: String): User? = cachedUserValue?.takeIf { it.id == uid }

    override suspend fun savePreferredGenres(uid: String, genres: List<String>) {
        savedGenres = uid to genres
    }

    override suspend fun requestArtistRole(uid: String, artistName: String): Result<Unit> {
        requestedArtist = uid to artistName
        return Result.success(Unit)
    }

    override suspend fun deleteAccount(password: String): Result<Unit> {
        deleteAccountPassword = password
        return nextDeleteAccountResult.onSuccess {
            signedInUser = null
            initialUserId = null
        }
    }

    override suspend fun signOut() {
        signOutCalled = true
        signedInUser = null
        initialUserId = null
    }
}

class AuthRepositoryTest {

    private lateinit var tokenStore: MemoryTokenStore
    private lateinit var gateway: FakeAuthGateway
    private lateinit var authRepository: AuthRepositoryImpl

    @Before
    fun setUp() {
        tokenStore = MemoryTokenStore()
        gateway = FakeAuthGateway()
        authRepository = AuthRepositoryImpl(tokenStore, gateway)
    }

    @Test
    fun initialUser_isNull_whenNoSignedInSession() = runTest {
        val user = authRepository.getCurrentUser().first()
        assertNull(user)
    }

    @Test
    fun login_withValidCredentials_storesUidAndEmitsUser() = runTest {
        val result = authRepository.login("user@test.com", "validPass123")
        assertTrue(result.isSuccess)
        val user = result.getOrNull()
        assertNotNull(user)
        assertEquals("user@test.com", user!!.email)
        assertEquals(user.id, tokenStore.userId)
        assertFalse(user.isGuest)
    }

    @Test
    fun login_withBlankEmailOrShortPassword_failsWithoutCallingGateway() = runTest {
        val blankResult = authRepository.login("", "validPass123")
        assertTrue(blankResult.isFailure)
        assertFalse(gateway.signInCalled)

        val shortResult = authRepository.login("user@test.com", "123")
        assertTrue(shortResult.isFailure)
        assertFalse(gateway.signInCalled)
    }

    @Test
    fun login_whenGatewayReturnsError_propagatesFailureAndDoesNotSetUser() = runTest {
        gateway.nextSignInResult = Result.failure(IllegalStateException("Email or password is incorrect"))
        val result = authRepository.login("user@test.com", "wrongPass1")
        assertTrue(result.isFailure)
        assertNull(authRepository.getCurrentUser().first())
        assertNull(tokenStore.userId)
    }

    @Test
    fun register_withShortPassword_failsValidation() = runTest {
        val result = authRepository.register("Linh", "linh@example.com", "short")
        assertTrue(result.isFailure)
        assertFalse(gateway.registerCalled)
    }

    @Test
    fun register_withDuplicateEmailError_propagatesError() = runTest {
        gateway.nextRegisterResult = Result.failure(IllegalStateException("Email already used"))
        val result = authRepository.register("Linh", "linh@example.com", "S3cure!pass")
        assertTrue(result.isFailure)
        assertEquals("Email already used", result.exceptionOrNull()?.message)
        assertNull(authRepository.getCurrentUser().first())
    }

    @Test
    fun loginAsGuest_setsGuestUserWithoutPersistingPermanentToken() = runTest {
        val guest = authRepository.loginAsGuest()
        assertTrue(guest.isGuest)
        val current = authRepository.getCurrentUser().first()
        assertEquals(guest.id, current?.id)
        assertNull(tokenStore.accessToken)
    }

    @Test
    fun logout_clearsUserAndTokenStore() = runTest {
        authRepository.login("user@test.com", "validPass123")
        assertNotNull(tokenStore.userId)

        authRepository.logout()
        assertNull(tokenStore.userId)
        assertNull(tokenStore.accessToken)
        assertNull(authRepository.getCurrentUser().first())
    }

    @Test
    fun savePreferredGenres_updatesUserAndCallsGateway() = runTest {
        authRepository.login("user@test.com", "validPass123")
        val genres = listOf("Synthwave", "Cyberpunk", "Outrun")
        authRepository.savePreferredGenres(genres)

        val user = authRepository.getCurrentUser().first()
        assertEquals(genres, user?.preferredGenres)
        assertEquals(user!!.id to genres, gateway.savedGenres)
    }

    @Test
    fun requestArtistRole_blocksGuestAndBlankName_andUpdatesSignedInUserToPending() = runTest {
        authRepository.loginAsGuest()
        assertTrue(authRepository.requestArtistRole("DJ Guest").isFailure)

        authRepository.login("user@test.com", "validPass123")
        assertTrue(authRepository.requestArtistRole("   ").isFailure)

        val result = authRepository.requestArtistRole("Aurora Waves")
        assertTrue(result.isSuccess)
        val user = authRepository.getCurrentUser().first()
        assertEquals("pending", user?.artistRequestStatus)
        assertEquals("Aurora Waves", user?.requestedArtistName)
        assertEquals(user!!.id to "Aurora Waves", gateway.requestedArtist)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun coldStart_preservesCachedUser_whenFetchProfileThrowsTransientError() = runTest {
        val cached = User(
            id = "uid_1",
            email = "u@test.com",
            displayName = "User",
            isGuest = false
        )
        tokenStore.userId = "uid_1"
        gateway.initialUserId = "uid_1"
        gateway.fetchProfileException = RuntimeException("network offline")
        gateway.cachedUserValue = cached

        val repo = AuthRepositoryImpl(
            tokenStore = tokenStore,
            authGateway = gateway,
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        )
        advanceUntilIdle()

        assertFalse(repo.isSessionRestoring.value)
        assertEquals("uid_1", repo.getCurrentUser().first()?.id)
        assertEquals("uid_1", tokenStore.userId)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun coldStart_signsOutAndClearsToken_whenProfileSuspended() = runTest {
        tokenStore.userId = "uid_1"
        gateway.initialUserId = "uid_1"
        gateway.fetchProfileException = IllegalStateException("Account has been suspended.")
        gateway.cachedUserValue = User("uid_1", "u@test.com", "User", isGuest = false)

        val repo = AuthRepositoryImpl(
            tokenStore = tokenStore,
            authGateway = gateway,
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        )
        advanceUntilIdle()

        assertFalse(repo.isSessionRestoring.value)
        assertNull(repo.getCurrentUser().first())
        assertNull(tokenStore.userId)
        assertTrue(gateway.signOutCalled)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun logout_invokesCleanupCallback_andClearsTokenStore() = runTest {
        var cleanupCount = 0
        val repo = AuthRepositoryImpl(
            tokenStore = tokenStore,
            authGateway = gateway,
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            onLogoutCleanup = { cleanupCount++ }
        )
        repo.login("user@test.com", "validPass123")
        assertNotNull(tokenStore.userId)

        repo.logout()

        assertEquals(1, cleanupCount)
        assertNull(tokenStore.userId)
        assertNull(repo.getCurrentUser().first())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun realtimeProfileUpdate_promotesUserToArtistWithoutRelogin() = runTest {
        val repo = AuthRepositoryImpl(
            tokenStore = tokenStore,
            authGateway = gateway,
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        )
        repo.login("user@test.com", "validPass123")
        assertEquals("user", repo.getCurrentUser().first()?.role)

        gateway.profileUpdates.emit(
            UserProfileUpdate.Active(
                User(
                    id = "uid_1",
                    email = "user@test.com",
                    displayName = "user",
                    isGuest = false,
                    role = "artist",
                    artistId = "art_99",
                    artistRequestStatus = "approved",
                    requestedArtistName = "Aurora Waves"
                )
            )
        )
        advanceUntilIdle()

        val updated = repo.getCurrentUser().first()
        assertEquals("artist", updated?.role)
        assertEquals("art_99", updated?.artistId)
        assertEquals("approved", updated?.artistRequestStatus)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun realtimeProfileDisabled_signsOutAndClearsSessionImmediately() = runTest {
        var cleanupCount = 0
        val repo = AuthRepositoryImpl(
            tokenStore = tokenStore,
            authGateway = gateway,
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            onLogoutCleanup = { cleanupCount++ }
        )
        repo.login("user@test.com", "validPass123")
        assertNotNull(repo.getCurrentUser().first())

        gateway.profileUpdates.emit(UserProfileUpdate.Disabled("suspended"))
        advanceUntilIdle()

        assertEquals(1, cleanupCount)
        assertTrue(gateway.signOutCalled)
        assertNull(tokenStore.userId)
        assertNull(repo.getCurrentUser().first())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun deleteAccount_whenSignedInAndValidPassword_clearsSessionAndRunsDeleteCleanup() = runTest {
        var deleteCleanupCount = 0
        val repo = AuthRepositoryImpl(
            tokenStore = tokenStore,
            authGateway = gateway,
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            onDeleteAccountCleanup = { deleteCleanupCount++ }
        )
        repo.login("user@test.com", "validPass123")
        assertNotNull(tokenStore.userId)

        val res = repo.deleteAccount("validPass123")

        assertTrue(res.isSuccess)
        assertEquals("validPass123", gateway.deleteAccountPassword)
        assertEquals(1, deleteCleanupCount)
        assertNull(tokenStore.userId)
        assertNull(repo.getCurrentUser().first())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun deleteAccount_whenGatewayFails_keepsActiveSession() = runTest {
        var deleteCleanupCount = 0
        gateway.nextDeleteAccountResult = Result.failure(IllegalArgumentException("Incorrect password"))
        val repo = AuthRepositoryImpl(
            tokenStore = tokenStore,
            authGateway = gateway,
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            onDeleteAccountCleanup = { deleteCleanupCount++ }
        )
        repo.login("user@test.com", "validPass123")

        val res = repo.deleteAccount("wrongPass")

        assertTrue(res.isFailure)
        assertEquals(0, deleteCleanupCount)
        assertNotNull(tokenStore.userId)
        assertNotNull(repo.getCurrentUser().first())
    }

    @Test
    fun deleteAccount_forGuestUser_isRejected() = runTest {
        authRepository.loginAsGuest()
        val res = authRepository.deleteAccount("anything")
        assertTrue(res.isFailure)
        assertNull(gateway.deleteAccountPassword)
    }
}
