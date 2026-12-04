package com.melodia.app.data.remote.firebase

import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigSettings
import com.melodia.app.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

data class AppControlConfig(
    val maintenanceEnabled: Boolean = false,
    val maintenanceMessage: String = "",
    val maintenanceBlocking: Boolean = false,
    val minSupportedVersionCode: Long = 1L,
    val killSwitchStreaming: Boolean = false,
    val killSwitchDownloads: Boolean = false,
    val privacyPolicyUrl: String = ""
)

class RemoteConfigManager(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val currentVersionCode: Long = BuildConfig.VERSION_CODE.toLong()
) {
    companion object {
        const val KEY_MAINTENANCE_ENABLED = "maintenance_enabled"
        const val KEY_MAINTENANCE_MESSAGE = "maintenance_message"
        const val KEY_MAINTENANCE_BLOCKING = "maintenance_blocking"
        const val KEY_MIN_SUPPORTED_VERSION_CODE = "min_supported_version_code"
        const val KEY_KILL_SWITCH_STREAMING = "kill_switch_streaming"
        const val KEY_KILL_SWITCH_DOWNLOADS = "kill_switch_downloads"
        const val KEY_PRIVACY_POLICY_URL = "privacy_policy_url"
    }

    private val _config = MutableStateFlow(AppControlConfig())
    val config: StateFlow<AppControlConfig> = _config.asStateFlow()

    val isForceUpdateRequired: Boolean
        get() = currentVersionCode < _config.value.minSupportedVersionCode

    fun initialize() {
        scope.launch {
            runCatching {
                val remoteConfig = FirebaseRemoteConfig.getInstance()
                val settings = FirebaseRemoteConfigSettings.Builder()
                    .setMinimumFetchIntervalInSeconds(if (BuildConfig.DEBUG) 60L else 300L)
                    .build()
                remoteConfig.setConfigSettingsAsync(settings).await()
                remoteConfig.setDefaultsAsync(
                    mapOf(
                        KEY_MAINTENANCE_ENABLED to false,
                        KEY_MAINTENANCE_MESSAGE to "",
                        KEY_MAINTENANCE_BLOCKING to false,
                        KEY_MIN_SUPPORTED_VERSION_CODE to 1L,
                        KEY_KILL_SWITCH_STREAMING to false,
                        KEY_KILL_SWITCH_DOWNLOADS to false,
                        KEY_PRIVACY_POLICY_URL to ""
                    )
                ).await()
                publishSnapshot(remoteConfig)
                remoteConfig.fetchAndActivate().await()
                publishSnapshot(remoteConfig)
            }
        }
    }

    suspend fun refresh(): Result<AppControlConfig> = runCatching {
        val remoteConfig = FirebaseRemoteConfig.getInstance()
        remoteConfig.fetchAndActivate().await()
        publishSnapshot(remoteConfig)
        _config.value
    }

    private fun publishSnapshot(remoteConfig: FirebaseRemoteConfig) {
        _config.value = AppControlConfig(
            maintenanceEnabled = remoteConfig.getBoolean(KEY_MAINTENANCE_ENABLED),
            maintenanceMessage = remoteConfig.getString(KEY_MAINTENANCE_MESSAGE).trim(),
            maintenanceBlocking = remoteConfig.getBoolean(KEY_MAINTENANCE_BLOCKING),
            minSupportedVersionCode = remoteConfig.getLong(KEY_MIN_SUPPORTED_VERSION_CODE)
                .coerceAtLeast(1L),
            killSwitchStreaming = remoteConfig.getBoolean(KEY_KILL_SWITCH_STREAMING),
            killSwitchDownloads = remoteConfig.getBoolean(KEY_KILL_SWITCH_DOWNLOADS),
            privacyPolicyUrl = remoteConfig.getString(KEY_PRIVACY_POLICY_URL).trim()
        )
    }
}
