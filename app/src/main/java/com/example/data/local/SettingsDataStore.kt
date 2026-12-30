package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AppSettings
import com.example.data.model.SecurityLevel
import com.example.data.model.TorEngineMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.onionSettingsDataStore by preferencesDataStore(name = "onionpulse_settings")

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val AUTO_SWITCH = booleanPreferencesKey("auto_switch_enabled")
        val CHECK_INTERVAL_SEC = intPreferencesKey("check_interval_seconds")
        val LATENCY_THRESHOLD_MS = intPreferencesKey("latency_threshold_ms")
        val PROBE_TIMEOUT_MS = intPreferencesKey("probe_timeout_ms")
        val SWITCH_ON_PAGE_ERROR = booleanPreferencesKey("switch_on_page_error")
        val BLOCK_WITHOUT_TOR = booleanPreferencesKey("block_without_tor")
        val ENGINE_MODE = stringPreferencesKey("engine_mode")
        val EXTERNAL_SOCKS_HOST = stringPreferencesKey("external_socks_host")
        val EXTERNAL_SOCKS_PORT = intPreferencesKey("external_socks_port")
        val EXTERNAL_CONTROL_PORT = intPreferencesKey("external_control_port")
        val SECURITY_LEVEL = stringPreferencesKey("security_level")
        val DESKTOP_MODE = booleanPreferencesKey("desktop_mode")
        val CLEAR_ON_EXIT = booleanPreferencesKey("clear_on_exit")
    }

    val settingsFlow: Flow<AppSettings> = context.onionSettingsDataStore.data.map { prefs ->
        AppSettings(
            autoSwitchEnabled = prefs[Keys.AUTO_SWITCH] ?: true,
            checkIntervalSeconds = (prefs[Keys.CHECK_INTERVAL_SEC] ?: 10).coerceIn(5, 30),
            latencyThresholdMs = (prefs[Keys.LATENCY_THRESHOLD_MS] ?: 1500).coerceIn(400, 3000),
            probeTimeoutMs = (prefs[Keys.PROBE_TIMEOUT_MS] ?: 2500).coerceIn(1000, 5000),
            switchOnPageError = prefs[Keys.SWITCH_ON_PAGE_ERROR] ?: true,
            blockWithoutTor = prefs[Keys.BLOCK_WITHOUT_TOR] ?: true,
            engineMode = prefs[Keys.ENGINE_MODE]?.let {
                runCatching { TorEngineMode.valueOf(it) }.getOrNull()
            } ?: TorEngineMode.EMBEDDED,
            externalSocksHost = prefs[Keys.EXTERNAL_SOCKS_HOST] ?: "127.0.0.1",
            externalSocksPort = prefs[Keys.EXTERNAL_SOCKS_PORT] ?: 9050,
            externalControlPort = prefs[Keys.EXTERNAL_CONTROL_PORT] ?: 9051,
            securityLevel = prefs[Keys.SECURITY_LEVEL]?.let {
                runCatching { SecurityLevel.valueOf(it) }.getOrNull()
            } ?: SecurityLevel.SAFER,
            desktopMode = prefs[Keys.DESKTOP_MODE] ?: false,
            clearOnExit = prefs[Keys.CLEAR_ON_EXIT] ?: false
        )
    }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        context.onionSettingsDataStore.edit { prefs ->
            val current = AppSettings(
                autoSwitchEnabled = prefs[Keys.AUTO_SWITCH] ?: true,
                checkIntervalSeconds = prefs[Keys.CHECK_INTERVAL_SEC] ?: 10,
                latencyThresholdMs = prefs[Keys.LATENCY_THRESHOLD_MS] ?: 1500,
                probeTimeoutMs = prefs[Keys.PROBE_TIMEOUT_MS] ?: 2500,
                switchOnPageError = prefs[Keys.SWITCH_ON_PAGE_ERROR] ?: true,
                blockWithoutTor = prefs[Keys.BLOCK_WITHOUT_TOR] ?: true,
                engineMode = prefs[Keys.ENGINE_MODE]?.let {
                    runCatching { TorEngineMode.valueOf(it) }.getOrNull()
                } ?: TorEngineMode.EMBEDDED,
                externalSocksHost = prefs[Keys.EXTERNAL_SOCKS_HOST] ?: "127.0.0.1",
                externalSocksPort = prefs[Keys.EXTERNAL_SOCKS_PORT] ?: 9050,
                externalControlPort = prefs[Keys.EXTERNAL_CONTROL_PORT] ?: 9051,
                securityLevel = prefs[Keys.SECURITY_LEVEL]?.let {
                    runCatching { SecurityLevel.valueOf(it) }.getOrNull()
                } ?: SecurityLevel.SAFER,
                desktopMode = prefs[Keys.DESKTOP_MODE] ?: false,
                clearOnExit = prefs[Keys.CLEAR_ON_EXIT] ?: false
            )
            val updated = transform(current)
            prefs[Keys.AUTO_SWITCH] = updated.autoSwitchEnabled
            prefs[Keys.CHECK_INTERVAL_SEC] = updated.checkIntervalSeconds.coerceIn(5, 30)
            prefs[Keys.LATENCY_THRESHOLD_MS] = updated.latencyThresholdMs.coerceIn(400, 3000)
            prefs[Keys.PROBE_TIMEOUT_MS] = updated.probeTimeoutMs.coerceIn(1000, 5000)
            prefs[Keys.SWITCH_ON_PAGE_ERROR] = updated.switchOnPageError
            prefs[Keys.BLOCK_WITHOUT_TOR] = updated.blockWithoutTor
            prefs[Keys.ENGINE_MODE] = updated.engineMode.name
            prefs[Keys.EXTERNAL_SOCKS_HOST] = updated.externalSocksHost.trim().ifBlank { "127.0.0.1" }
            prefs[Keys.EXTERNAL_SOCKS_PORT] = updated.externalSocksPort.coerceIn(1, 65535)
            prefs[Keys.EXTERNAL_CONTROL_PORT] = updated.externalControlPort.coerceIn(1, 65535)
            prefs[Keys.SECURITY_LEVEL] = updated.securityLevel.name
            prefs[Keys.DESKTOP_MODE] = updated.desktopMode
            prefs[Keys.CLEAR_ON_EXIT] = updated.clearOnExit
        }
    }
}
