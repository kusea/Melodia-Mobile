package com.melodia.app.presentation.common

import com.melodia.app.R
import com.melodia.app.data.local.preferences.AppLocaleManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ErrorMessageLocalizerAndLocaleTest {

    @Test
    fun classify_mapsNetworkAndFirestoreOfflineMessages() {
        assertEquals(
            AppErrorCategory.NO_INTERNET,
            ErrorMessageLocalizer.classify("Failed to get document because the client is offline.")
        )
        assertEquals(
            AppErrorCategory.NO_INTERNET,
            ErrorMessageLocalizer.classify("Unable to resolve host \"firestore.googleapis.com\": No address associated with hostname")
        )
        assertEquals(
            AppErrorCategory.NO_INTERNET,
            ErrorMessageLocalizer.classify("Unable to load songs from Firestore")
        )
        assertEquals(
            R.string.err_no_internet_action,
            ErrorMessageLocalizer.stringResFor(AppErrorCategory.NO_INTERNET)
        )
    }

    @Test
    fun classify_mapsPlaybackSourceAndOfflineMessages() {
        assertEquals(
            AppErrorCategory.PLAYBACK_SOURCE_UNAVAILABLE,
            ErrorMessageLocalizer.classify("Cannot play this song: Source error")
        )
        assertEquals(
            R.string.player_err_source_unavailable,
            ErrorMessageLocalizer.stringResFor(AppErrorCategory.PLAYBACK_SOURCE_UNAVAILABLE)
        )
        assertEquals(
            AppErrorCategory.PLAYBACK_OFFLINE_MODE,
            ErrorMessageLocalizer.classify("Offline mode is enabled. Play downloaded songs or turn off Offline mode.")
        )
        assertEquals(
            R.string.offline_msg_mode_enabled,
            ErrorMessageLocalizer.stringResFor(AppErrorCategory.PLAYBACK_OFFLINE_MODE)
        )
    }

    @Test
    fun classify_mapsAuthAndPermissionAndTimeoutErrors() {
        assertEquals(
            AppErrorCategory.AUTH_INVALID_CREDENTIALS,
            ErrorMessageLocalizer.classify("The supplied auth credential is incorrect, malformed or has expired.")
        )
        assertEquals(
            AppErrorCategory.AUTH_EMAIL_IN_USE,
            ErrorMessageLocalizer.classify("The email address is already in use by another account.")
        )
        assertEquals(
            AppErrorCategory.PERMISSION_DENIED,
            ErrorMessageLocalizer.classify("PERMISSION_DENIED: Missing or insufficient permissions.")
        )
        assertEquals(
            AppErrorCategory.TIMEOUT,
            ErrorMessageLocalizer.classify("DEADLINE_EXCEEDED: Request timed out")
        )
    }

    @Test
    fun classify_mapsArtistStudioValidatorErrorsAndFallback() {
        assertEquals(
            AppErrorCategory.STUDIO_TITLE_REQUIRED,
            ErrorMessageLocalizer.classify("Title is required")
        )
        assertEquals(
            R.string.err_studio_title_required,
            ErrorMessageLocalizer.stringResFor(AppErrorCategory.STUDIO_TITLE_REQUIRED)
        )
        assertEquals(
            AppErrorCategory.STUDIO_DATE_INVALID,
            ErrorMessageLocalizer.classify("Invalid release date (expected yyyy-MM-dd)")
        )
        assertEquals(
            AppErrorCategory.STUDIO_ADMIN_MANAGED,
            ErrorMessageLocalizer.classify("Track editing is admin-managed.")
        )
        assertEquals(
            AppErrorCategory.OTHER,
            ErrorMessageLocalizer.classify("Some unexpected unknown message")
        )
        assertNull(ErrorMessageLocalizer.stringResFor(AppErrorCategory.OTHER))
    }

    @Test
    fun normalizeLanguage_acceptsEnglishAndVietnamese_andNormalizesCase() {
        assertEquals(AppLocaleManager.LANGUAGE_EN, AppLocaleManager.normalizeLanguage("en"))
        assertEquals(AppLocaleManager.LANGUAGE_EN, AppLocaleManager.normalizeLanguage(" EN "))
        assertEquals(AppLocaleManager.LANGUAGE_VI, AppLocaleManager.normalizeLanguage("vi"))
        assertEquals(AppLocaleManager.LANGUAGE_VI, AppLocaleManager.normalizeLanguage("VI"))
        val fallback = AppLocaleManager.normalizeLanguage("fr")
        assertEquals(true, fallback == AppLocaleManager.LANGUAGE_EN || fallback == AppLocaleManager.LANGUAGE_VI)
    }
}
