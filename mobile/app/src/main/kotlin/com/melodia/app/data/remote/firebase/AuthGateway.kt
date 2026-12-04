package com.melodia.app.data.remote.firebase

import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.melodia.app.domain.model.User
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.tasks.await

sealed interface UserProfileUpdate {
    data class Active(val user: User) : UserProfileUpdate
    data class Disabled(val status: String) : UserProfileUpdate
    data class MissingOrUnchanged(val fallbackUser: User? = null) : UserProfileUpdate
}

interface AuthGateway {
    fun currentUserId(): String?
    fun cachedUser(uid: String): User? = null
    suspend fun signIn(email: String, password: String): Result<User>
    suspend fun register(username: String, email: String, password: String): Result<User>
    suspend fun signInAnonymously(): Result<User>
    suspend fun fetchUserProfile(uid: String): User?
    fun observeUserProfile(uid: String): Flow<UserProfileUpdate> = emptyFlow()
    suspend fun savePreferredGenres(uid: String, genres: List<String>)
    suspend fun requestArtistRole(uid: String, artistName: String): Result<Unit> = Result.failure(UnsupportedOperationException())
    suspend fun deleteAccount(password: String): Result<Unit> = Result.failure(UnsupportedOperationException())
    suspend fun signOut()
}

class FirebaseAuthGateway(
    private val auth: FirebaseAuth = FirebaseProvider.auth,
    private val firestore: FirebaseFirestore = FirebaseProvider.firestore
) : AuthGateway {

    override fun currentUserId(): String? = auth.currentUser?.uid

    override fun cachedUser(uid: String): User? {
        val current = auth.currentUser?.takeIf { it.uid == uid } ?: return null
        return if (current.isAnonymous) {
            User(
                id = uid,
                email = "guest@melodia.local",
                displayName = "Guest Listener",
                isGuest = true,
                role = "user"
            )
        } else {
            User(
                id = uid,
                email = current.email.orEmpty(),
                displayName = current.displayName ?: current.email?.substringBefore("@") ?: "Listener",
                isGuest = false
            )
        }
    }

    override suspend fun signIn(email: String, password: String): Result<User> {
        return try {
            val result = auth.signInWithEmailAndPassword(email.trim(), password).await()
            val firebaseUser = result.user
                ?: return Result.failure(IllegalStateException("Authentication failed."))
            val profile = fetchUserProfile(firebaseUser.uid)
                ?: User(
                    id = firebaseUser.uid,
                    email = firebaseUser.email ?: email.trim(),
                    displayName = firebaseUser.displayName ?: email.substringBefore("@"),
                    isGuest = false
                )
            Result.success(profile)
        } catch (e: FirebaseAuthInvalidCredentialsException) {
            Result.failure(IllegalArgumentException("Email or password is incorrect"))
        } catch (e: FirebaseAuthInvalidUserException) {
            Result.failure(IllegalArgumentException("Email or password is incorrect"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun register(username: String, email: String, password: String): Result<User> {
        return try {
            val cleanEmail = email.trim()
            val cleanName = username.trim().ifBlank { cleanEmail.substringBefore("@") }.take(100)
            if (!Regex("^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}$").matches(cleanEmail)) {
                return Result.failure(IllegalArgumentException("Please enter a valid email address"))
            }
            if (cleanName.isBlank()) {
                return Result.failure(IllegalArgumentException("Display name is required"))
            }

            val result = auth.createUserWithEmailAndPassword(cleanEmail, password).await()
            val firebaseUser = result.user
                ?: return Result.failure(IllegalStateException("Account creation failed."))

            try {
                val profileUpdate = UserProfileChangeRequest.Builder()
                    .setDisplayName(cleanName)
                    .build()
                firebaseUser.updateProfile(profileUpdate).await()

                val userDoc = mapOf(
                    "email" to cleanEmail,
                    "displayName" to cleanName,
                    "role" to "user",
                    "status" to "active",
                    "preferredGenres" to emptyList<String>(),
                    "avatarUrl" to "",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                firestore.collection("users").document(firebaseUser.uid).set(userDoc).await()
            } catch (e: Exception) {
                runCatching { firebaseUser.delete().await() }
                return Result.failure(e)
            }

            Result.success(
                User(
                    id = firebaseUser.uid,
                    email = cleanEmail,
                    displayName = cleanName,
                    isGuest = false,
                    role = "user"
                )
            )
        } catch (e: FirebaseAuthUserCollisionException) {
            Result.failure(IllegalStateException("Email already used"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun signInAnonymously(): Result<User> {
        return try {
            val result = auth.signInAnonymously().await()
            val uid = result.user?.uid ?: "guest_local"
            Result.success(
                User(
                    id = uid,
                    email = "guest@melodia.local",
                    displayName = "Guest Listener",
                    isGuest = true,
                    role = "user"
                )
            )
        } catch (e: Exception) {
            // Allow local offline guest preview even if network is unavailable on first open
            Result.success(
                User(
                    id = "guest_offline",
                    email = "guest@melodia.local",
                    displayName = "Guest Listener",
                    isGuest = true,
                    role = "user"
                )
            )
        }
    }

    override suspend fun fetchUserProfile(uid: String): User? {
        val current = auth.currentUser
        if (current != null && current.isAnonymous && current.uid == uid) {
            return User(
                id = uid,
                email = "guest@melodia.local",
                displayName = "Guest Listener",
                isGuest = true,
                role = "user"
            )
        }
        return try {
            val snapshot = firestore.collection("users").document(uid).get().await()
            when (val mapped = mapUserSnapshot(uid, snapshot, current)) {
                is UserProfileUpdate.Active -> mapped.user
                is UserProfileUpdate.Disabled -> {
                    auth.signOut()
                    throw IllegalStateException("Account has been ${mapped.status}.")
                }
                is UserProfileUpdate.MissingOrUnchanged -> mapped.fallbackUser
            }
        } catch (e: IllegalStateException) {
            throw e
        } catch (_: Exception) {
            cachedUser(uid)
        }
    }

    override fun observeUserProfile(uid: String): Flow<UserProfileUpdate> = callbackFlow {
        val current = auth.currentUser
        if (current != null && current.isAnonymous && current.uid == uid) {
            awaitClose { }
            return@callbackFlow
        }
        val listener = firestore.collection("users").document(uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) {
                    return@addSnapshotListener
                }
                trySend(mapUserSnapshot(uid, snapshot, auth.currentUser))
            }
        awaitClose { listener.remove() }
    }

    private fun mapUserSnapshot(
        uid: String,
        snapshot: DocumentSnapshot,
        current: FirebaseUser?
    ): UserProfileUpdate {
        if (!snapshot.exists()) {
            val fallback = current?.takeIf { it.uid == uid }?.let {
                User(
                    id = uid,
                    email = it.email.orEmpty(),
                    displayName = it.displayName ?: it.email?.substringBefore("@") ?: "Listener",
                    isGuest = it.isAnonymous
                )
            }
            return UserProfileUpdate.MissingOrUnchanged(fallback)
        }
        val status = snapshot.getString("status") ?: "active"
        if (status != "active") {
            return UserProfileUpdate.Disabled(status)
        }
        val genres = (snapshot.get("preferredGenres") as? List<*>)
            ?.filterIsInstance<String>()
            ?: emptyList()
        val user = User(
            id = uid,
            email = snapshot.getString("email") ?: current?.email.orEmpty(),
            displayName = snapshot.getString("displayName") ?: current?.displayName ?: "Listener",
            avatarUrl = snapshot.getString("avatarUrl").orEmpty(),
            isGuest = false,
            role = snapshot.getString("role") ?: "user",
            preferredGenres = genres,
            artistId = snapshot.getString("artistId"),
            artistRequestStatus = snapshot.getString("artistRequestStatus") ?: "none",
            requestedArtistName = snapshot.getString("requestedArtistName")
        )
        return UserProfileUpdate.Active(user)
    }

    override suspend fun savePreferredGenres(uid: String, genres: List<String>) {
        // Non-blocking write so offline/slow network updates local cache immediately without hanging UI
        firestore.collection("users").document(uid).update(
            mapOf(
                "preferredGenres" to genres,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        )
    }

    override suspend fun requestArtistRole(uid: String, artistName: String): Result<Unit> {
        val cleanName = artistName.trim()
        if (cleanName.isBlank() || cleanName.length > 200) {
            return Result.failure(IllegalArgumentException("Artist name must be between 1 and 200 characters"))
        }
        return runCatching {
            firestore.collection("users").document(uid).update(
                mapOf(
                    "artistRequestStatus" to "pending",
                    "requestedArtistName" to cleanName,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }.map { }
    }

    override suspend fun deleteAccount(password: String): Result<Unit> {
        val current = auth.currentUser
            ?: return Result.failure(IllegalStateException("No signed-in user"))
        if (current.isAnonymous) {
            return Result.failure(IllegalStateException("Guest accounts cannot be deleted"))
        }
        val cleanPassword = password
        if (cleanPassword.isBlank()) {
            return Result.failure(IllegalArgumentException("Please enter your password to confirm"))
        }
        val email = current.email?.takeIf { it.isNotBlank() }
            ?: return Result.failure(IllegalStateException("Account email is unavailable"))

        return try {
            val credential = EmailAuthProvider.getCredential(email, cleanPassword)
            current.reauthenticate(credential).await()

            val uid = current.uid
            val userDocRef = firestore.collection("users").document(uid)
            val subcollections = listOf("playlists", "favorites", "history", "followedArtists", "recentSearches")
            for (sub in subcollections) {
                val snap = userDocRef.collection(sub).get().await()
                if (!snap.isEmpty) {
                    snap.documents.chunked(450).forEach { chunk ->
                        val batch = firestore.batch()
                        chunk.forEach { batch.delete(it.reference) }
                        batch.commit().await()
                    }
                }
            }
            userDocRef.delete().await()
            current.delete().await()
            Result.success(Unit)
        } catch (_: FirebaseAuthInvalidCredentialsException) {
            Result.failure(IllegalArgumentException("Incorrect password"))
        } catch (_: FirebaseAuthRecentLoginRequiredException) {
            Result.failure(IllegalStateException("Please sign in again before deleting your account"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun signOut() {
        auth.signOut()
    }
}
