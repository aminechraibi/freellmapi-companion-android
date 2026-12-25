package com.aminechraibi.freellmapicompanion.widget

import android.content.Context
import android.content.SharedPreferences
import com.aminechraibi.freellmapicompanion.data.model.AccentPreset
import com.aminechraibi.freellmapicompanion.data.model.EndpointHealth
import com.aminechraibi.freellmapicompanion.data.model.EndpointStatus
import com.aminechraibi.freellmapicompanion.data.model.NetworkMode
import com.aminechraibi.freellmapicompanion.data.model.ServerSnapshot
import com.aminechraibi.freellmapicompanion.data.model.ServerState
import com.aminechraibi.freellmapicompanion.data.model.ThemeMode
import com.aminechraibi.freellmapicompanion.data.model.WidgetConfig
import com.aminechraibi.freellmapicompanion.data.model.WidgetDensity

/**
 * Lightweight SharedPreferences snapshot store for immediate, zero-flicker reads
 * by Jetpack Glance widgets without loading full Compose/DataStore graphs.
 */
class WidgetStateStore(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    )

    fun saveSnapshot(snapshot: ServerSnapshot) {
        prefs.edit()
            .putString(K_STATE, snapshot.state.name)
            .putString(K_DASH_STATUS, snapshot.dashboardHealth.status.name)
            .putString(K_API_STATUS, snapshot.apiHealth.status.name)
            .putString(K_LOCAL_IP, snapshot.localIpAddress ?: "")
            .putInt(K_DASH_PORT, snapshot.dashboardPort)
            .putInt(K_API_PORT, snapshot.apiPort)
            .putString(K_NET_MODE, snapshot.networkMode.name)
            .putBoolean(K_LAN_BOUND, snapshot.isLanBound)
            .putString(K_UPTIME, snapshot.uptimeText ?: "")
            .putLong(K_LAST_CHECK, snapshot.lastCheckedEpochMs ?: 0L)
            .putString(K_DETAIL, snapshot.statusDetail ?: "")
            .putBoolean(K_BG_RESTRICTED, snapshot.backgroundRestricted)
            .apply()
    }

    fun readSnapshot(): ServerSnapshot {
        val state = enumOrDefault(prefs.getString(K_STATE, null), ServerState.UNKNOWN)
        val dashStatus = enumOrDefault(prefs.getString(K_DASH_STATUS, null), EndpointStatus.UNKNOWN)
        val apiStatus = enumOrDefault(prefs.getString(K_API_STATUS, null), EndpointStatus.UNKNOWN)
        val ip = prefs.getString(K_LOCAL_IP, "")?.takeIf { it.isNotBlank() }
        val lastCheck = prefs.getLong(K_LAST_CHECK, 0L).takeIf { it > 0L }
        return ServerSnapshot(
            state = state,
            dashboardHealth = EndpointHealth(status = dashStatus),
            apiHealth = EndpointHealth(status = apiStatus),
            localIpAddress = ip,
            dashboardPort = prefs.getInt(K_DASH_PORT, 5173),
            apiPort = prefs.getInt(K_API_PORT, 3001),
            networkMode = enumOrDefault(prefs.getString(K_NET_MODE, null), NetworkMode.LOCAL),
            isLanBound = prefs.getBoolean(K_LAN_BOUND, false),
            uptimeText = prefs.getString(K_UPTIME, "")?.takeIf { it.isNotBlank() },
            lastCheckedEpochMs = lastCheck,
            statusDetail = prefs.getString(K_DETAIL, "")?.takeIf { it.isNotBlank() },
            backgroundRestricted = prefs.getBoolean(K_BG_RESTRICTED, false)
        )
    }

    fun saveBackgroundFallback(command: String, message: String) {
        prefs.edit()
            .putString(K_FALLBACK_CMD, command)
            .putString(K_FALLBACK_MSG, message)
            .putBoolean(K_BG_RESTRICTED, true)
            .apply()
    }

    fun readBackgroundFallbackCommand(): String? {
        return prefs.getString(K_FALLBACK_CMD, null)?.takeIf { it.isNotBlank() }
    }

    fun readBackgroundFallbackMessage(): String? {
        return prefs.getString(K_FALLBACK_MSG, null)?.takeIf { it.isNotBlank() }
    }

    fun clearBackgroundFallback() {
        prefs.edit()
            .remove(K_FALLBACK_CMD)
            .remove(K_FALLBACK_MSG)
            .putBoolean(K_BG_RESTRICTED, false)
            .apply()
    }

    fun saveConfig(config: WidgetConfig) {
        prefs.edit()
            .putString(W_THEME, config.themeMode.name)
            .putBoolean(W_DYNAMIC, config.dynamicColor)
            .putString(W_ACCENT, config.accentPreset.name)
            .putInt(W_OPACITY, config.backgroundOpacityPercent)
            .putInt(W_CORNER, config.cornerRadiusDp)
            .putString(W_DENSITY, config.density.name)
            .putBoolean(W_LABELS, config.showLabels)
            .putBoolean(W_IP_PORT, config.showIpAndPort)
            .putBoolean(W_LAST_CHECK, config.showLastChecked)
            .putBoolean(W_BREAKDOWN, config.showEndpointBreakdown)
            .putInt(W_REFRESH, config.refreshIntervalMinutes)
            .apply()
    }

    fun readConfig(): WidgetConfig {
        return WidgetConfig(
            themeMode = enumOrDefault(prefs.getString(W_THEME, null), ThemeMode.SYSTEM),
            dynamicColor = prefs.getBoolean(W_DYNAMIC, true),
            accentPreset = enumOrDefault(prefs.getString(W_ACCENT, null), AccentPreset.TEAL),
            backgroundOpacityPercent = prefs.getInt(W_OPACITY, 96).coerceIn(50, 100),
            cornerRadiusDp = prefs.getInt(W_CORNER, 20).coerceIn(8, 32),
            density = enumOrDefault(prefs.getString(W_DENSITY, null), WidgetDensity.COMFORTABLE),
            showLabels = prefs.getBoolean(W_LABELS, true),
            showIpAndPort = prefs.getBoolean(W_IP_PORT, true),
            showLastChecked = prefs.getBoolean(W_LAST_CHECK, true),
            showEndpointBreakdown = prefs.getBoolean(W_BREAKDOWN, true),
            refreshIntervalMinutes = prefs.getInt(W_REFRESH, 0)
        )
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, fallback: T): T {
        if (raw == null) return fallback
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
    }

    companion object {
        private const val PREFS_NAME = "freellmapi_widget_state"
        private const val K_STATE = "state"
        private const val K_DASH_STATUS = "dash_status"
        private const val K_API_STATUS = "api_status"
        private const val K_LOCAL_IP = "local_ip"
        private const val K_DASH_PORT = "dash_port"
        private const val K_API_PORT = "api_port"
        private const val K_NET_MODE = "net_mode"
        private const val K_LAN_BOUND = "lan_bound"
        private const val K_UPTIME = "uptime"
        private const val K_LAST_CHECK = "last_check"
        private const val K_DETAIL = "detail"
        private const val K_BG_RESTRICTED = "bg_restricted"
        private const val K_FALLBACK_CMD = "fallback_cmd"
        private const val K_FALLBACK_MSG = "fallback_msg"

        private const val W_THEME = "w_theme"
        private const val W_DYNAMIC = "w_dynamic"
        private const val W_ACCENT = "w_accent"
        private const val W_OPACITY = "w_opacity"
        private const val W_CORNER = "w_corner"
        private const val W_DENSITY = "w_density"
        private const val W_LABELS = "w_labels"
        private const val W_IP_PORT = "w_ip_port"
        private const val W_LAST_CHECK = "w_last_check"
        private const val W_BREAKDOWN = "w_breakdown"
        private const val W_REFRESH = "w_refresh"
    }
}
