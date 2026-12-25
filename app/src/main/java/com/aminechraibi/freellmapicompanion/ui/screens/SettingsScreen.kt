package com.aminechraibi.freellmapicompanion.ui.screens

import com.aminechraibi.freellmapicompanion.BuildConfig
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.aminechraibi.freellmapicompanion.data.model.AccentPreset
import com.aminechraibi.freellmapicompanion.data.model.AppSettings
import com.aminechraibi.freellmapicompanion.data.model.ThemeMode
import com.aminechraibi.freellmapicompanion.data.model.UpstreamUpdateState
import com.aminechraibi.freellmapicompanion.ui.components.HairlineCard
import com.aminechraibi.freellmapicompanion.ui.components.SectionHeader
import com.aminechraibi.freellmapicompanion.ui.theme.MonoFontFamily
import com.aminechraibi.freellmapicompanion.ui.theme.StatusAmber
import com.aminechraibi.freellmapicompanion.ui.theme.StatusRed

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    updateState: UpstreamUpdateState,
    onSaveConfig: (
        termuxHome: String,
        installDir: String,
        tmuxSession: String,
        dashboardPort: String,
        apiPort: String,
        localCmd: String,
        lanCmd: String,
        startupTimeout: String
    ) -> String?,
    onUpdateTheme: (ThemeMode, Boolean, AccentPreset) -> Unit,
    onUpdateRefreshInterval: (Int) -> Unit,
    onCheckUpdates: () -> Unit,
    onApplyUpdate: () -> Unit,
    onOpenLogs: () -> Unit,
    onOpenSetup: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenUrl: (String) -> Unit,
    fallbackAlertsEnabled: Boolean = true,
    onRequestNotificationPermission: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var termuxHome by remember(settings.termuxHomePath) { mutableStateOf(settings.termuxHomePath) }
    var installDir by remember(settings.installDir) { mutableStateOf(settings.installDir) }
    var tmuxSession by remember(settings.tmuxSessionName) { mutableStateOf(settings.tmuxSessionName) }
    var dashPort by remember(settings.dashboardPort) { mutableStateOf(settings.dashboardPort.toString()) }
    var apiPort by remember(settings.apiPort) { mutableStateOf(settings.apiPort.toString()) }
    var localCmd by remember(settings.localStartCommand) { mutableStateOf(settings.localStartCommand) }
    var lanCmd by remember(settings.lanStartCommand) { mutableStateOf(settings.lanStartCommand) }
    var startupTimeout by remember(settings.startupTimeoutSeconds) { mutableStateOf(settings.startupTimeoutSeconds.toString()) }
    var validationError by remember { mutableStateOf<String?>(null) }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    text = "Termux paths, gateway ports, updates & diagnostics",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Termux & FreeLLMAPI configuration
            item {
                SectionHeader("Termux & Server Configuration")
                HairlineCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = termuxHome,
                            onValueChange = { termuxHome = it; validationError = null },
                            label = { Text("Termux home path") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = installDir,
                            onValueChange = { installDir = it; validationError = null },
                            label = { Text("FreeLLMAPI directory") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = tmuxSession,
                            onValueChange = { tmuxSession = it; validationError = null },
                            label = { Text("tmux session name") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = dashPort,
                                onValueChange = { dashPort = it; validationError = null },
                                label = { Text("Dashboard port") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = apiPort,
                                onValueChange = { apiPort = it; validationError = null },
                                label = { Text("API port") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        OutlinedTextField(
                            value = localCmd,
                            onValueChange = { localCmd = it; validationError = null },
                            label = { Text("Local start command") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = lanCmd,
                            onValueChange = { lanCmd = it; validationError = null },
                            label = { Text("LAN start command") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = startupTimeout,
                            onValueChange = { startupTimeout = it; validationError = null },
                            label = { Text("Startup timeout (seconds)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )
                        validationError?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusRed
                            )
                        }
                        Button(
                            onClick = {
                                validationError = onSaveConfig(
                                    termuxHome, installDir, tmuxSession,
                                    dashPort, apiPort, localCmd, lanCmd, startupTimeout
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("save_settings_button")
                        ) {
                            Text("Save Configuration")
                        }
                    }
                }
            }

            // Refresh & Power
            item {
                SectionHeader("Battery & Background Refresh")
                HairlineCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Optional periodic check interval", style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0 to "Manual only", 15 to "15m", 30 to "30m", 60 to "60m").forEach { (mins, label) ->
                                FilterChip(
                                    selected = settings.refreshIntervalMinutes == mins,
                                    onClick = { onUpdateRefreshInterval(mins) },
                                    label = { Text(label) }
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Automatic idle shutdown", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Disabled by default. Requires reliable request-activity telemetry from upstream FreeLLMAPI to avoid interrupting active streams.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(checked = false, onCheckedChange = {}, enabled = false)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        OutlinedButton(
                            onClick = onOpenBatterySettings,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Outlined.BatteryAlert, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Samsung / Android Battery Settings")
                        }
                        Text(
                            text = "On Samsung One UI, set both Termux and FreeLLMAPI Companion to 'Unrestricted' battery usage to avoid background kills.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!fallbackAlertsEnabled) {
                            OutlinedButton(
                                onClick = onRequestNotificationPermission,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("enable_fallback_alerts_button")
                            ) {
                                Icon(Icons.Outlined.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Enable Background Fallback Alerts")
                            }
                        }
                    }
                }
            }

            // Appearance
            item {
                SectionHeader("Appearance")
                HairlineCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            ThemeMode.entries.forEachIndexed { i, mode ->
                                SegmentedButton(
                                    selected = settings.themeMode == mode,
                                    onClick = { onUpdateTheme(mode, settings.dynamicColor, settings.accentPreset) },
                                    shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size)
                                ) { Text(mode.label, maxLines = 1) }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Material You dynamic colors", style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = settings.dynamicColor,
                                onCheckedChange = { onUpdateTheme(settings.themeMode, it, settings.accentPreset) }
                            )
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AccentPreset.entries.forEach { preset ->
                                FilterChip(
                                    selected = settings.accentPreset == preset,
                                    onClick = { onUpdateTheme(settings.themeMode, false, preset) },
                                    label = { Text(preset.label) }
                                )
                            }
                        }
                    }
                }
            }

            // Upstream FreeLLMAPI Update Manager
            item {
                SectionHeader("Upstream FreeLLMAPI Updates", "Manual check only — never auto-updates or overwrites local changes")
                HairlineCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val currentLabel = listOfNotNull(
                            updateState.installedVersion?.let { "v$it" },
                            updateState.installedCommit?.let { "($it)" }
                        ).joinToString(" ").ifBlank { "Not checked yet" }
                        Text("Installed: $currentLabel", style = MaterialTheme.typography.bodyMedium)
                        updateState.latestReleaseTag?.let {
                            Text("Latest release: $it", style = MaterialTheme.typography.bodySmall)
                        }
                        updateState.latestCommitSha?.let {
                            Text("Upstream commit: $it", style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily))
                        }
                        updateState.statusMessage?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (updateState.hasLocalModifications == true) {
                            Text(
                                "Local modifications detected in your repo. Back up or stash changes before updating.",
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusAmber
                            )
                        }
                        updateState.errorMessage?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = StatusRed)
                        }
                        updateState.recoveryHint?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = onCheckUpdates,
                                enabled = !updateState.isChecking && !updateState.isUpdating,
                                modifier = Modifier.weight(1f).testTag("check_updates_button")
                            ) {
                                if (updateState.isChecking) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Outlined.SystemUpdateAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                                Spacer(Modifier.width(6.dp))
                                Text("Check")
                            }
                            if (updateState.updateAvailable && updateState.hasLocalModifications != true) {
                                Button(
                                    onClick = onApplyUpdate,
                                    enabled = !updateState.isUpdating,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(if (updateState.isUpdating) "Updating…" else "Update Safely")
                                }
                            }
                        }
                    }
                }
            }

            // Diagnostics & Setup
            item {
                SectionHeader("Diagnostics & Setup")
                HairlineCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(onClick = onOpenLogs, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Logs & Diag")
                        }
                        OutlinedButton(onClick = onOpenSetup, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Setup Wizard")
                        }
                    }
                }
            }

            // About & Upstream Credits
            item {
                SectionHeader("About")
                HairlineCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "FreeLLMAPI Companion v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Unofficial open-source companion app for managing FreeLLMAPI inside Termux. Not affiliated with or endorsed by the FreeLLMAPI or Termux maintainers.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "License: MIT · Zero analytics, zero tracking, zero ads.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        TextButton(onClick = { onOpenUrl("https://github.com/tashfeenahmed/freellmapi") }) {
                            Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Upstream FreeLLMAPI on GitHub")
                        }
                        TextButton(onClick = { onOpenUrl("https://github.com/termux/termux-app/wiki/RUN_COMMAND-Intent") }) {
                            Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Termux RUN_COMMAND Documentation")
                        }
                        TextButton(onClick = { onOpenUrl("https://ko-fi.com/P5P21ZQGK2") }) {
                            Icon(Icons.Outlined.FavoriteBorder, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Support on Ko-fi")
                        }
                    }
                }
            }
        }
    }
}
