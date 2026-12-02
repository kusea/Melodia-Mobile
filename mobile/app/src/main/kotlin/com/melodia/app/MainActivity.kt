package com.melodia.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Density
import com.melodia.app.data.local.preferences.AppLocaleManager
import com.melodia.app.presentation.MelodiaAppRoot
import com.melodia.app.presentation.theme.MelodiaTheme

class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        val savedLanguage = AppLocaleManager.init(newBase)
        super.attachBaseContext(AppLocaleManager.wrapContext(newBase, savedLanguage))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val appContainer = (application as MelodiaApp).container

        setContent {
            val appLanguage by AppLocaleManager.languageFlow.collectAsState()
            val themeMode by appContainer.settingsDataStore.themeMode.collectAsState(initial = "DARK")
            val isTextScalingEnabled by appContainer.settingsDataStore.isTextScalingEnabled.collectAsState(initial = false)
            val isDark = when (themeMode) {
                "LIGHT" -> false
                "SYSTEM" -> isSystemInDarkTheme()
                else -> true
            }
            val currentDensity = LocalDensity.current
            val scaledDensity = Density(
                density = currentDensity.density,
                fontScale = currentDensity.fontScale * if (isTextScalingEnabled) 1.15f else 1f
            )
            val localizedContext = remember(appLanguage) {
                AppLocaleManager.wrapContext(this@MainActivity, appLanguage)
            }
            val localizedResources = localizedContext.resources
            val localizedConfiguration = localizedResources.configuration

            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedConfiguration,
                LocalResources provides localizedResources,
                LocalDensity provides scaledDensity
            ) {
                MelodiaTheme(darkTheme = isDark) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        MelodiaAppRoot(container = appContainer)
                    }
                }
            }
        }
    }
}
