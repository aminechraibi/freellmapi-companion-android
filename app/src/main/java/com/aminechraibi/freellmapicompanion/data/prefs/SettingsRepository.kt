package com.aminechraibi.freellmapicompanion.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.aminechraibi.freellmapicompanion.data.model.AccentPreset
import com.aminechraibi.freellmapicompanion.data.model.AppSettings
import com.aminechraibi.freellmapicompanion.data.model.NetworkMode
import com.aminechraibi.freellmapicompanion.data.model.ThemeMode
import com.aminechraibi.freellmapicompanion.data.model.WidgetConfig
import com.aminechraibi.freellmapicompanion.data.model.WidgetDensity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.companionDataStore: DataStore<Preferences> by preferencesDataStore(name = "companion_settings")

class SettingsRepository(private val dataStore: DataStore<Preferences>) {
    constructor(context: Context) : this(context.companionDataStore)

    val settings: Flow<AppSettings> = dataStore.data.map { prefs ->
        AppSettings(
            termuxHomePath = prefs[KEY_TERMUX_HOME] ?: "/data/data/com.termux/files/home",
            installDir = prefs[KEY_INSTALL_DIR] ?: "~/freellmapi",
            tmuxSessionName = prefs[KEY_TMUX_SESSION] ?: "freellmapi",
            localStartCommand = prefs[KEY_LOCAL_CMD] ?: "npm run dev",
            lanStartCommand = prefs[KEY_LAN_CMD] ?: "npm run dev:lan",
            dashboardPort = prefs[KEY_DASHBOARD_PORT] ?: 5173,
            apiPort = prefs[KEY_API_PORT] ?: 3001,
            networkMode = enumOrDefault(prefs[KEY_NETWORK_MODE], NetworkMode.LOCAL),
            lanExposureConsented = prefs[KEY_LAN_CONSENTED] ?: false,
            refreshIntervalMinutes = prefs[KEY_REFRESH_INTERVAL] ?: 0,
            startupTimeoutSeconds = prefs[KEY_STARTUP_TIMEOUT] ?: 45,
            autoIdleShutdownEnabled = prefs[KEY_AUTO_IDLE_SHUTDOWN] ?: false,
            themeMode = enumOrDefault(prefs[KEY_THEME_MODE], ThemeMode.SYSTEM),
            dynamicColor = prefs[KEY_DYNAMIC_COLOR] ?: true,
            accentPreset = enumOrDefault(prefs[KEY_ACCENT_PRESET], AccentPreset.TEAL),
            onboardingCompleted = prefs[KEY_ONBOARDING_COMPLETED] ?: false,
            lastDetectedVersion = prefs[KEY_LAST_VERSION] ?: "",
            lastDetectedCommit = prefs[KEY_LAST_COMMIT] ?: ""
        )
    }

    val widgetConfig: Flow<WidgetConfig> = dataStore.data.map { prefs ->
        WidgetConfig(
            themeMode = enumOrDefault(prefs[KEY_W_THEME_MODE], ThemeMode.SYSTEM),
            dynamicColor = prefs[KEY_W_DYNAMIC_COLOR] ?: true,
            accentPreset = enumOrDefault(prefs[KEY_W_ACCENT_PRESET], AccentPreset.TEAL),
            backgroundOpacityPercent = (prefs[KEY_W_OPACITY] ?: 96).coerceIn(50, 100),
            cornerRadiusDp = (prefs[KEY_W_CORNER_RADIUS] ?: 20).coerceIn(8, 32),
            density = enumOrDefault(prefs[KEY_W_DENSITY], WidgetDensity.COMFORTABLE),
            showLabels = prefs[KEY_W_SHOW_LABELS] ?: true,
            showIpAndPort = prefs[KEY_W_SHOW_IP_PORT] ?: true,
            showLastChecked = prefs[KEY_W_SHOW_LAST_CHECKED] ?: true,
            showEndpointBreakdown = prefs[KEY_W_SHOW_BREAKDOWN] ?: true,
            refreshIntervalMinutes = prefs[KEY_W_REFRESH_INTERVAL] ?: 0
        )
    }

    suspend fun getSettings(): AppSettings = settings.first()
    suspend fun getWidgetConfig(): WidgetConfig = widgetConfig.first()

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        dataStore.edit { prefs ->
            val current = AppSettings(
                termuxHomePath = prefs[KEY_TERMUX_HOME] ?: "/data/data/com.termux/files/home",
                installDir = prefs[KEY_INSTALL_DIR] ?: "~/freellmapi",
                tmuxSessionName = prefs[KEY_TMUX_SESSION] ?: "freellmapi",
                localStartCommand = prefs[KEY_LOCAL_CMD] ?: "npm run dev",
                lanStartCommand = prefs[KEY_LAN_CMD] ?: "npm run dev:lan",
                dashboardPort = prefs[KEY_DASHBOARD_PORT] ?: 5173,
                apiPort = prefs[KEY_API_PORT] ?: 3001,
                networkMode = enumOrDefault(prefs[KEY_NETWORK_MODE], NetworkMode.LOCAL),
                lanExposureConsented = prefs[KEY_LAN_CONSENTED] ?: false,
                refreshIntervalMinutes = prefs[KEY_REFRESH_INTERVAL] ?: 0,
                startupTimeoutSeconds = prefs[KEY_STARTUP_TIMEOUT] ?: 45,
                autoIdleShutdownEnabled = prefs[KEY_AUTO_IDLE_SHUTDOWN] ?: false,
                themeMode = enumOrDefault(prefs[KEY_THEME_MODE], ThemeMode.SYSTEM),
                dynamicColor = prefs[KEY_DYNAMIC_COLOR] ?: true,
                accentPreset = enumOrDefault(prefs[KEY_ACCENT_PRESET], AccentPreset.TEAL),
                onboardingCompleted = prefs[KEY_ONBOARDING_COMPLETED] ?: false,
                lastDetectedVersion = prefs[KEY_LAST_VERSION] ?: "",
                lastDetectedCommit = prefs[KEY_LAST_COMMIT] ?: ""
            )
            val next = transform(current)
            prefs[KEY_TERMUX_HOME] = next.termuxHomePath
            prefs[KEY_INSTALL_DIR] = next.installDir
            prefs[KEY_TMUX_SESSION] = next.tmuxSessionName
            prefs[KEY_LOCAL_CMD] = next.localStartCommand
            prefs[KEY_LAN_CMD] = next.lanStartCommand
            prefs[KEY_DASHBOARD_PORT] = next.dashboardPort
            prefs[KEY_API_PORT] = next.apiPort
            prefs[KEY_NETWORK_MODE] = next.networkMode.name
            prefs[KEY_LAN_CONSENTED] = next.lanExposureConsented
            prefs[KEY_REFRESH_INTERVAL] = next.refreshIntervalMinutes
            prefs[KEY_STARTUP_TIMEOUT] = next.startupTimeoutSeconds
            prefs[KEY_AUTO_IDLE_SHUTDOWN] = next.autoIdleShutdownEnabled
            prefs[KEY_THEME_MODE] = next.themeMode.name
            prefs[KEY_DYNAMIC_COLOR] = next.dynamicColor
            prefs[KEY_ACCENT_PRESET] = next.accentPreset.name
            prefs[KEY_ONBOARDING_COMPLETED] = next.onboardingCompleted
            prefs[KEY_LAST_VERSION] = next.lastDetectedVersion
            prefs[KEY_LAST_COMMIT] = next.lastDetectedCommit
        }
    }

    suspend fun updateWidgetConfig(transform: (WidgetConfig) -> WidgetConfig) {
        dataStore.edit { prefs ->
            val current = WidgetConfig(
                themeMode = enumOrDefault(prefs[KEY_W_THEME_MODE], ThemeMode.SYSTEM),
                dynamicColor = prefs[KEY_W_DYNAMIC_COLOR] ?: true,
                accentPreset = enumOrDefault(prefs[KEY_W_ACCENT_PRESET], AccentPreset.TEAL),
                backgroundOpacityPercent = (prefs[KEY_W_OPACITY] ?: 96).coerceIn(50, 100),
                cornerRadiusDp = (prefs[KEY_W_CORNER_RADIUS] ?: 20).coerceIn(8, 32),
                density = enumOrDefault(prefs[KEY_W_DENSITY], WidgetDensity.COMFORTABLE),
                showLabels = prefs[KEY_W_SHOW_LABELS] ?: true,
                showIpAndPort = prefs[KEY_W_SHOW_IP_PORT] ?: true,
                showLastChecked = prefs[KEY_W_SHOW_LAST_CHECKED] ?: true,
                showEndpointBreakdown = prefs[KEY_W_SHOW_BREAKDOWN] ?: true,
                refreshIntervalMinutes = prefs[KEY_W_REFRESH_INTERVAL] ?: 0
            )
            val next = transform(current)
            prefs[KEY_W_THEME_MODE] = next.themeMode.name
            prefs[KEY_W_DYNAMIC_COLOR] = next.dynamicColor
            prefs[KEY_W_ACCENT_PRESET] = next.accentPreset.name
            prefs[KEY_W_OPACITY] = next.backgroundOpacityPercent.coerceIn(50, 100)
            prefs[KEY_W_CORNER_RADIUS] = next.cornerRadiusDp.coerceIn(8, 32)
            prefs[KEY_W_DENSITY] = next.density.name
            prefs[KEY_W_SHOW_LABELS] = next.showLabels
            prefs[KEY_W_SHOW_IP_PORT] = next.showIpAndPort
            prefs[KEY_W_SHOW_LAST_CHECKED] = next.showLastChecked
            prefs[KEY_W_SHOW_BREAKDOWN] = next.showEndpointBreakdown
            prefs[KEY_W_REFRESH_INTERVAL] = next.refreshIntervalMinutes
        }
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, fallback: T): T {
        if (raw == null) return fallback
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
    }

    companion object {
        private val KEY_TERMUX_HOME = stringPreferencesKey("termux_home")
        private val KEY_INSTALL_DIR = stringPreferencesKey("install_dir")
        private val KEY_TMUX_SESSION = stringPreferencesKey("tmux_session")
        private val KEY_LOCAL_CMD = stringPreferencesKey("local_cmd")
        private val KEY_LAN_CMD = stringPreferencesKey("lan_cmd")
        private val KEY_DASHBOARD_PORT = intPreferencesKey("dashboard_port")
        private val KEY_API_PORT = intPreferencesKey("api_port")
        private val KEY_NETWORK_MODE = stringPreferencesKey("network_mode")
        private val KEY_LAN_CONSENTED = booleanPreferencesKey("lan_consented")
        private val KEY_REFRESH_INTERVAL = intPreferencesKey("refresh_interval")
        private val KEY_STARTUP_TIMEOUT = intPreferencesKey("startup_timeout")
        private val KEY_AUTO_IDLE_SHUTDOWN = booleanPreferencesKey("auto_idle_shutdown")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        private val KEY_ACCENT_PRESET = stringPreferencesKey("accent_preset")
        private val KEY_ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        private val KEY_LAST_VERSION = stringPreferencesKey("last_version")
        private val KEY_LAST_COMMIT = stringPreferencesKey("last_commit")

        private val KEY_W_THEME_MODE = stringPreferencesKey("w_theme_mode")
        private val KEY_W_DYNAMIC_COLOR = booleanPreferencesKey("w_dynamic_color")
        private val KEY_W_ACCENT_PRESET = stringPreferencesKey("w_accent_preset")
        private val KEY_W_OPACITY = intPreferencesKey("w_opacity")
        private val KEY_W_CORNER_RADIUS = intPreferencesKey("w_corner_radius")
        private val KEY_W_DENSITY = stringPreferencesKey("w_density")
        private val KEY_W_SHOW_LABELS = booleanPreferencesKey("w_show_labels")
        private val KEY_W_SHOW_IP_PORT = booleanPreferencesKey("w_show_ip_port")
        private val KEY_W_SHOW_LAST_CHECKED = booleanPreferencesKey("w_show_last_checked")
        private val KEY_W_SHOW_BREAKDOWN = booleanPreferencesKey("w_show_breakdown")
        private val KEY_W_REFRESH_INTERVAL = intPreferencesKey("w_refresh_interval")
    }
}
