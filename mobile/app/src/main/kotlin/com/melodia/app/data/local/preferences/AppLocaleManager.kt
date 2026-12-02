package com.melodia.app.data.local.preferences

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Manages persisted in-app language selection ("en" / "vi") and provides immediate
 * localized [Context] / [Resources] wrappers for Jetpack Compose UI, repositories, and workers.
 */
object AppLocaleManager {

    const val LANGUAGE_EN = "en"
    const val LANGUAGE_VI = "vi"

    private const val PREFS_NAME = "melodia_locale"
    private const val KEY_LANGUAGE = "app_language"

    private val _languageFlow = MutableStateFlow(defaultDeviceLanguage())
    val languageFlow: StateFlow<String> = _languageFlow.asStateFlow()

    private fun defaultDeviceLanguage(): String =
        if (Locale.getDefault().language.equals(LANGUAGE_VI, ignoreCase = true)) {
            LANGUAGE_VI
        } else {
            LANGUAGE_EN
        }

    fun normalizeLanguage(raw: String?): String = when (raw?.trim()?.lowercase()) {
        LANGUAGE_VI -> LANGUAGE_VI
        LANGUAGE_EN -> LANGUAGE_EN
        else -> defaultDeviceLanguage()
    }

    fun init(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_LANGUAGE, null)
        val resolved = if (saved != null) normalizeLanguage(saved) else defaultDeviceLanguage()
        _languageFlow.value = resolved
        applyJvmDefaultLocale(resolved)
        return resolved
    }

    fun getLanguage(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_LANGUAGE, null)?.let(::normalizeLanguage) ?: _languageFlow.value
    }

    fun setLanguage(context: Context, language: String) {
        val normalized = normalizeLanguage(language)
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LANGUAGE, normalized)
            .apply()
        applyJvmDefaultLocale(normalized)
        _languageFlow.value = normalized
    }

    fun toggleLanguage(context: Context) {
        val next = if (_languageFlow.value == LANGUAGE_VI) LANGUAGE_EN else LANGUAGE_VI
        setLanguage(context, next)
    }

    private fun applyJvmDefaultLocale(language: String) {
        runCatching { Locale.setDefault(Locale.forLanguageTag(language)) }
    }

    fun wrapContext(base: Context, language: String = _languageFlow.value): Context {
        val normalized = normalizeLanguage(language)
        val locale = Locale.forLanguageTag(normalized)
        val config = Configuration(base.resources.configuration).apply {
            setLocale(locale)
            setLayoutDirection(locale)
        }
        val localizedResources = base.createConfigurationContext(config).resources
        return object : ContextWrapper(base) {
            override fun getResources(): Resources = localizedResources
        }
    }
}
