package com.melodia.app.presentation.common

import android.content.Context
import androidx.annotation.StringRes
import com.melodia.app.R
import com.melodia.app.data.local.preferences.AppLocaleManager

enum class AppErrorCategory {
    NO_INTERNET,
    TIMEOUT,
    PERMISSION_DENIED,
    AUTH_INVALID_CREDENTIALS,
    AUTH_EMAIL_IN_USE,
    AUTH_WEAK_PASSWORD,
    AUTH_INVALID_EMAIL,
    AUTH_TOO_MANY_REQUESTS,
    AUTH_ACCOUNT_DISABLED,
    AUTH_SIGNIN_REQUIRED,
    STUDIO_TITLE_REQUIRED,
    STUDIO_TITLE_TOO_LONG,
    STUDIO_ARTIST_REQUIRED,
    STUDIO_ARTIST_TOO_LONG,
    STUDIO_ALBUM_TOO_LONG,
    STUDIO_ALBUM_ID_TOO_LONG,
    STUDIO_DURATION_INVALID,
    STUDIO_AUDIO_URL_REQUIRED,
    STUDIO_AUDIO_URL_INVALID,
    STUDIO_COVER_URL_INVALID,
    STUDIO_LYRICS_TOO_LONG,
    STUDIO_GENRES_TOO_MANY,
    STUDIO_YEAR_INVALID,
    STUDIO_LABEL_REQUIRED,
    STUDIO_LABEL_TOO_LONG,
    STUDIO_BIO_TOO_LONG,
    STUDIO_IMAGE_URL_INVALID,
    STUDIO_DATE_INVALID,
    STUDIO_ALBUM_DELETE_BLOCKED,
    STUDIO_ADMIN_MANAGED,
    PLAYBACK_OFFLINE_MODE,
    PLAYBACK_SOURCE_UNAVAILABLE,
    OTHER
}

/**
 * Classifies and translates raw repository / Firebase / Media3 / validator error strings
 * into the active app language (`en` or `vi`).
 */
object ErrorMessageLocalizer {

    fun classify(rawMessage: String?): AppErrorCategory {
        val msg = rawMessage?.trim().orEmpty()
        if (msg.isEmpty()) return AppErrorCategory.OTHER
        val lower = msg.lowercase()

        return when {
            lower == "title is required" -> AppErrorCategory.STUDIO_TITLE_REQUIRED
            lower == "title must not exceed 200 characters" -> AppErrorCategory.STUDIO_TITLE_TOO_LONG
            lower == "artist name is required" -> AppErrorCategory.STUDIO_ARTIST_REQUIRED
            lower == "artist name must not exceed 200 characters" -> AppErrorCategory.STUDIO_ARTIST_TOO_LONG
            lower == "album name must not exceed 200 characters" -> AppErrorCategory.STUDIO_ALBUM_TOO_LONG
            lower == "album id must not exceed 100 characters" -> AppErrorCategory.STUDIO_ALBUM_ID_TOO_LONG
            lower == "duration must be greater than 0 seconds" ||
                lower == "duration must be between 1 and 86400 seconds" -> AppErrorCategory.STUDIO_DURATION_INVALID
            lower == "audio url is required" -> AppErrorCategory.STUDIO_AUDIO_URL_REQUIRED
            lower == "audio url must start with http:// or https://" -> AppErrorCategory.STUDIO_AUDIO_URL_INVALID
            lower == "cover url must start with http:// or https://" -> AppErrorCategory.STUDIO_COVER_URL_INVALID
            lower == "lyrics must not exceed 20000 characters" -> AppErrorCategory.STUDIO_LYRICS_TOO_LONG
            lower == "you can select at most 20 genres" -> AppErrorCategory.STUDIO_GENRES_TOO_MANY
            lower == "release year must be between 1900 and 2100" -> AppErrorCategory.STUDIO_YEAR_INVALID
            lower == "record label is required" -> AppErrorCategory.STUDIO_LABEL_REQUIRED
            lower == "record label must not exceed 200 characters" -> AppErrorCategory.STUDIO_LABEL_TOO_LONG
            lower == "bio must not exceed 5000 characters" -> AppErrorCategory.STUDIO_BIO_TOO_LONG
            lower == "image url must start with http:// or https://" -> AppErrorCategory.STUDIO_IMAGE_URL_INVALID
            lower.startsWith("invalid release date") -> AppErrorCategory.STUDIO_DATE_INVALID
            lower.contains("cannot delete album while tracks still belong") ||
                lower.contains("move or delete all tracks in this album") -> AppErrorCategory.STUDIO_ALBUM_DELETE_BLOCKED
            lower.contains("admin-managed") -> AppErrorCategory.STUDIO_ADMIN_MANAGED

            lower.contains("offline mode is enabled") -> AppErrorCategory.PLAYBACK_OFFLINE_MODE
            lower.contains("source error") -> AppErrorCategory.PLAYBACK_SOURCE_UNAVAILABLE

            lower.contains("client is offline") ||
                lower.contains("unable to resolve host") ||
                lower.contains("unknownhost") ||
                lower.contains("network error") ||
                lower.contains("network is unreachable") ||
                lower.contains("failed to connect") ||
                lower.contains("no internet") ||
                lower.contains("unavailable") ||
                lower.contains("unable to load songs from firestore") -> AppErrorCategory.NO_INTERNET

            lower.contains("timed out") || lower.contains("timeout") -> AppErrorCategory.TIMEOUT
            lower.contains("permission_denied") || lower.contains("permission denied") ||
                lower.contains("insufficient permissions") -> AppErrorCategory.PERMISSION_DENIED

            lower.contains("email or password is incorrect") ||
                lower == "incorrect password" ||
                lower.contains("invalid email or password") ||
                lower.contains("supplied auth credential is incorrect") ||
                lower.contains("password is invalid") ||
                lower.contains("no user record") -> AppErrorCategory.AUTH_INVALID_CREDENTIALS
            lower.contains("already used") || lower.contains("already in use") -> AppErrorCategory.AUTH_EMAIL_IN_USE
            lower.contains("password should be at least") ||
                lower.contains("at least 8 characters") ||
                lower.contains("weak-password") -> AppErrorCategory.AUTH_WEAK_PASSWORD
            lower.contains("badly formatted") ||
                lower.contains("valid email address") -> AppErrorCategory.AUTH_INVALID_EMAIL
            lower.contains("too many requests") ||
                lower.contains("unusual activity") -> AppErrorCategory.AUTH_TOO_MANY_REQUESTS
            lower.contains("disabled") || lower.contains("suspended") -> AppErrorCategory.AUTH_ACCOUNT_DISABLED
            lower.contains("sign in required") -> AppErrorCategory.AUTH_SIGNIN_REQUIRED
            else -> AppErrorCategory.OTHER
        }
    }

    @StringRes
    fun stringResFor(category: AppErrorCategory): Int? = when (category) {
        AppErrorCategory.NO_INTERNET -> R.string.err_no_internet_action
        AppErrorCategory.TIMEOUT -> R.string.err_timeout
        AppErrorCategory.PERMISSION_DENIED -> R.string.err_permission_denied
        AppErrorCategory.AUTH_INVALID_CREDENTIALS -> R.string.err_auth_invalid_credentials
        AppErrorCategory.AUTH_EMAIL_IN_USE -> R.string.err_auth_email_in_use
        AppErrorCategory.AUTH_WEAK_PASSWORD -> R.string.err_auth_weak_password
        AppErrorCategory.AUTH_INVALID_EMAIL -> R.string.err_auth_invalid_email
        AppErrorCategory.AUTH_TOO_MANY_REQUESTS -> R.string.err_auth_too_many_requests
        AppErrorCategory.AUTH_ACCOUNT_DISABLED -> R.string.err_auth_account_disabled
        AppErrorCategory.AUTH_SIGNIN_REQUIRED -> R.string.err_auth_signin_required
        AppErrorCategory.STUDIO_TITLE_REQUIRED -> R.string.err_studio_title_required
        AppErrorCategory.STUDIO_TITLE_TOO_LONG -> R.string.err_studio_title_too_long
        AppErrorCategory.STUDIO_ARTIST_REQUIRED -> R.string.err_studio_artist_required
        AppErrorCategory.STUDIO_ARTIST_TOO_LONG -> R.string.err_studio_artist_too_long
        AppErrorCategory.STUDIO_ALBUM_TOO_LONG -> R.string.err_studio_album_too_long
        AppErrorCategory.STUDIO_ALBUM_ID_TOO_LONG -> R.string.err_studio_album_id_too_long
        AppErrorCategory.STUDIO_DURATION_INVALID -> R.string.err_studio_duration_invalid
        AppErrorCategory.STUDIO_AUDIO_URL_REQUIRED -> R.string.err_studio_audio_url_required
        AppErrorCategory.STUDIO_AUDIO_URL_INVALID -> R.string.err_studio_audio_url_invalid
        AppErrorCategory.STUDIO_COVER_URL_INVALID -> R.string.err_studio_cover_url_invalid
        AppErrorCategory.STUDIO_LYRICS_TOO_LONG -> R.string.err_studio_lyrics_too_long
        AppErrorCategory.STUDIO_GENRES_TOO_MANY -> R.string.err_studio_genres_too_many
        AppErrorCategory.STUDIO_YEAR_INVALID -> R.string.err_studio_year_invalid
        AppErrorCategory.STUDIO_LABEL_REQUIRED -> R.string.err_studio_label_required
        AppErrorCategory.STUDIO_LABEL_TOO_LONG -> R.string.err_studio_label_too_long
        AppErrorCategory.STUDIO_BIO_TOO_LONG -> R.string.err_studio_bio_too_long
        AppErrorCategory.STUDIO_IMAGE_URL_INVALID -> R.string.err_studio_image_url_invalid
        AppErrorCategory.STUDIO_DATE_INVALID -> R.string.err_studio_date_invalid
        AppErrorCategory.STUDIO_ALBUM_DELETE_BLOCKED -> R.string.err_studio_album_delete_blocked
        AppErrorCategory.STUDIO_ADMIN_MANAGED -> R.string.artist_studio_err_admin_edit
        AppErrorCategory.PLAYBACK_OFFLINE_MODE -> R.string.offline_msg_mode_enabled
        AppErrorCategory.PLAYBACK_SOURCE_UNAVAILABLE -> R.string.player_err_source_unavailable
        AppErrorCategory.OTHER -> null
    }

    fun localize(
        context: Context,
        rawMessage: String?,
        @StringRes fallbackRes: Int,
        isOnline: Boolean = true
    ): String {
        val localizedCtx = AppLocaleManager.wrapContext(context)
        if (!isOnline && (rawMessage.isNullOrBlank() || classify(rawMessage) == AppErrorCategory.OTHER)) {
            return localizedCtx.getString(R.string.err_no_internet_action)
        }
        val category = classify(rawMessage)
        val mappedRes = stringResFor(category)
        if (mappedRes != null) {
            return localizedCtx.getString(mappedRes)
        }
        return rawMessage?.takeIf { it.isNotBlank() } ?: localizedCtx.getString(fallbackRes)
    }
}
