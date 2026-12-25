package com.aminechraibi.freellmapicompanion.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aminechraibi.freellmapicompanion.data.model.AppSettings
import com.aminechraibi.freellmapicompanion.data.model.CorrectiveAction
import com.aminechraibi.freellmapicompanion.data.model.EndpointHealth
import com.aminechraibi.freellmapicompanion.data.model.NetworkMode
import com.aminechraibi.freellmapicompanion.data.model.ServerSnapshot
import com.aminechraibi.freellmapicompanion.data.model.ServerState
import com.aminechraibi.freellmapicompanion.ui.components.CopyableUrlRow
import com.aminechraibi.freellmapicompanion.ui.components.HairlineCard
import com.aminechraibi.freellmapicompanion.ui.components.SectionHeader
import com.aminechraibi.freellmapicompanion.ui.components.StatusDot
import com.aminechraibi.freellmapicompanion.ui.components.endpointStatusColor
import com.aminechraibi.freellmapicompanion.ui.components.formatTimestamp
import com.aminechraibi.freellmapicompanion.ui.components.serverStateColor
import com.aminechraibi.freellmapicompanion.ui.theme.MonoFontFamily
import com.aminechraibi.freellmapicompanion.ui.theme.StatusAmber
import com.aminechraibi.freellmapicompanion.ui.theme.StatusRed

@Composable
fun OverviewScreen(
    snapshot: ServerSnapshot,
    settings: AppSettings,
    actionInFlight: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onRestart: () -> Unit,
    onRefresh: () -> Unit,
    onOpenDashboard: () -> Unit,
    onOpenTermux: () -> Unit,
    onOpenLogs: () -> Unit,
    onOpenSetup: () -> Unit,
    onCopyUrl: (label: String, url: String) -> Unit,
    onShareConnection: () -> Unit,
    onSelectNetworkMode: (NetworkMode, Boolean) -> Unit,
    onConfirmNetworkModeRestart: (NetworkMode, Boolean) -> Unit,
    onCorrectiveAction: (CorrectiveAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val isServerRunning = snapshot.state.isOnlineOrPartial || snapshot.tmuxSessionAlive == true
    val isBusy = actionInFlight || snapshot.state.isTransitioning
    var showLanConsentDialog by rememberSaveable { mutableStateOf(false) }
    var pendingRestartModeName by rememberSaveable { mutableStateOf<String?>(null) }

    if (showLanConsentDialog) {
        AlertDialog(
            onDismissRequest = { showLanConsentDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.Security,
                    contentDescription = null,
                    tint = StatusAmber
                )
            },
            title = {
                Text(if (isServerRunning) "Restart to Enable LAN Access?" else "Enable LAN Access?")
            },
            text = {
                val restartNote = if (isServerRunning) {
                    "\n\nFreeLLMAPI is currently running and will restart to apply LAN access. " +
                        "If you cancel, ${settings.networkMode.label} stays active. " +
                        "App and widget status will update only after the restart is verified."
                } else {
                    ""
                }
                Text(
                    "LAN mode binds FreeLLMAPI using '${settings.lanStartCommand}' so devices on your local Wi-Fi network can reach it.\n\n" +
                        "Warning: FreeLLMAPI endpoints may not enforce authentication by default on your local network. " +
                        "Only enable this on trusted private Wi-Fi networks.$restartNote"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showLanConsentDialog = false
                        if (isServerRunning) {
                            onConfirmNetworkModeRestart(NetworkMode.LAN, true)
                        } else {
                            onSelectNetworkMode(NetworkMode.LAN, true)
                        }
                    },
                    modifier = Modifier.testTag("confirm_lan_consent_button")
                ) {
                    Text(if (isServerRunning) "Restart & Enable LAN" else "Enable LAN")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showLanConsentDialog = false },
                    modifier = Modifier.testTag("cancel_lan_consent_button")
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    val pendingRestartMode = pendingRestartModeName?.let { name ->
        runCatching { NetworkMode.valueOf(name) }.getOrNull()
    }
    if (pendingRestartMode != null) {
        val targetCommand = if (pendingRestartMode == NetworkMode.LAN) {
            settings.lanStartCommand
        } else {
            settings.localStartCommand
        }
        val modeDetails = if (pendingRestartMode == NetworkMode.LAN) {
            "FreeLLMAPI is currently running. Switching to LAN access will restart the server using '$targetCommand' so devices on your local Wi-Fi network can reach it."
        } else {
            "FreeLLMAPI is currently running. Switching to Local only will restart the server using '$targetCommand' to keep access on this device."
        }
        AlertDialog(
            onDismissRequest = { pendingRestartModeName = null },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.RestartAlt,
                    contentDescription = null,
                    tint = if (pendingRestartMode == NetworkMode.LAN) StatusAmber else MaterialTheme.colorScheme.primary
                )
            },
            title = { Text("Restart to apply ${pendingRestartMode.label}?") },
            text = {
                Text(
                    "$modeDetails\n\n" +
                        "If you cancel, ${settings.networkMode.label} stays active. " +
                        "App and widget status will update only after the restart is verified."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingRestartModeName = null
                        onConfirmNetworkModeRestart(pendingRestartMode, settings.lanExposureConsented)
                    },
                    modifier = Modifier.testTag("confirm_network_mode_restart_button")
                ) {
                    Text("Restart & Apply")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingRestartModeName = null },
                    modifier = Modifier.testTag("cancel_network_mode_restart_button")
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top bar title + refresh & setup icons
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "FreeLLMAPI",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "Termux gateway controller",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onRefresh,
                            enabled = !actionInFlight,
                            modifier = Modifier.testTag("refresh_status_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "Refresh status"
                            )
                        }
                        IconButton(
                            onClick = onShareConnection,
                            modifier = Modifier.testTag("share_connection_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Share,
                                contentDescription = "Share connection info"
                            )
                        }
                    }
                }
            }

            // Hero Status Card
            item {
                HeroStatusCard(
                    snapshot = snapshot,
                    actionInFlight = actionInFlight,
                    onStart = onStart,
                    onStop = onStop,
                    onRestart = onRestart,
                    onOpenDashboard = onOpenDashboard,
                    onOpenSetup = onOpenSetup,
                    onRequestPermission = { onCorrectiveAction(CorrectiveAction.REQUEST_PERMISSION) }
                )
            }

            // Compact contextual error / corrective action banner
            item {
                AnimatedVisibility(visible = !snapshot.statusDetail.isNullOrBlank()) {
                    val accent = if (snapshot.state == ServerState.ERROR || snapshot.state.isSetupBlocker) {
                        StatusRed
                    } else {
                        StatusAmber
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = accent.copy(alpha = 0.1f),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.Top) {
                                Icon(
                                    imageVector = Icons.Outlined.WarningAmber,
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = snapshot.statusDetail.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            snapshot.correctiveAction?.let { action ->
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    TextButton(
                                        onClick = { onCorrectiveAction(action) },
                                        modifier = Modifier.testTag("corrective_action_button")
                                    ) {
                                        Text(action.label)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Endpoint health breakdown
            item {
                SectionHeader("Service Connectivity")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    EndpointHealthCard(
                        title = "Dashboard",
                        port = snapshot.dashboardPort,
                        health = snapshot.dashboardHealth,
                        modifier = Modifier.weight(1f)
                    )
                    EndpointHealthCard(
                        title = "OpenAI API",
                        port = snapshot.apiPort,
                        health = snapshot.apiHealth,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Network Mode Selector (Local vs LAN)
            item {
                HairlineCard {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Network Exposure",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = snapshot.localIpAddress ?: "No Wi-Fi IP",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            NetworkMode.entries.forEachIndexed { index, mode ->
                                SegmentedButton(
                                    selected = settings.networkMode == mode,
                                    enabled = !isBusy,
                                    onClick = {
                                        if (mode == settings.networkMode) return@SegmentedButton
                                        if (mode == NetworkMode.LAN && !settings.lanExposureConsented) {
                                            showLanConsentDialog = true
                                        } else if (isServerRunning) {
                                            pendingRestartModeName = mode.name
                                        } else {
                                            onSelectNetworkMode(mode, settings.lanExposureConsented)
                                        }
                                    },
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index = index,
                                        count = NetworkMode.entries.size
                                    ),
                                    modifier = Modifier.testTag("network_mode_${mode.name.lowercase()}")
                                ) {
                                    Text(mode.label, maxLines = 1)
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Spacer(Modifier.height(8.dp))

                        CopyableUrlRow(
                            label = "Local Dashboard",
                            url = snapshot.localDashboardUrl,
                            testTag = "copy_local_dashboard",
                            onCopy = { onCopyUrl("Dashboard URL", snapshot.localDashboardUrl) }
                        )
                        CopyableUrlRow(
                            label = "Local API Base URL",
                            url = snapshot.localApiUrl,
                            testTag = "copy_local_api",
                            onCopy = { onCopyUrl("API Base URL", snapshot.localApiUrl) }
                        )
                        if (snapshot.lanDashboardUrl != null && snapshot.lanApiUrl != null) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                            CopyableUrlRow(
                                label = "LAN Dashboard",
                                url = snapshot.lanDashboardUrl!!,
                                testTag = "copy_lan_dashboard",
                                onCopy = { onCopyUrl("LAN Dashboard URL", snapshot.lanDashboardUrl!!) }
                            )
                            CopyableUrlRow(
                                label = "LAN API Base URL",
                                url = snapshot.lanApiUrl!!,
                                testTag = "copy_lan_api",
                                onCopy = { onCopyUrl("LAN API Base URL", snapshot.lanApiUrl!!) }
                            )
                        }
                    }
                }
            }

            // Quick Utilities Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenTermux,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_termux_button")
                    ) {
                        Icon(
                            Icons.Outlined.Terminal,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Termux", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onOpenLogs,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_logs_button")
                    ) {
                        Icon(
                            Icons.Outlined.Description,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Logs", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onOpenSetup,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_setup_button")
                    ) {
                        Text("Setup", maxLines = 1)
                    }
                }
            }

            // Runtime metadata footer
            item {
                HairlineCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MetadataRow("tmux session", settings.tmuxSessionName)
                        MetadataRow(
                            "Session uptime",
                            snapshot.uptimeText ?: "—"
                        )
                        MetadataRow(
                            "FreeLLMAPI version",
                            listOfNotNull(
                                snapshot.installedVersion?.let { "v$it" },
                                snapshot.installedCommit?.let { "($it)" }
                            ).joinToString(" ").ifBlank { "Not detected" }
                        )
                        MetadataRow(
                            "Last successful check",
                            formatTimestamp(snapshot.lastSuccessfulCheckEpochMs)
                        )
                    }
                }
            }

            item {
                Text(
                    text = "Unofficial companion app for FreeLLMAPI & Termux. Never logs API keys or credentials.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun HeroStatusCard(
    snapshot: ServerSnapshot,
    actionInFlight: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onRestart: () -> Unit,
    onOpenDashboard: () -> Unit,
    onOpenSetup: () -> Unit,
    onRequestPermission: () -> Unit
) {
    val stateColor = serverStateColor(snapshot.state)
    val isActive = snapshot.state.isOnlineOrPartial
    val isSetupBlocker = snapshot.state.isSetupBlocker
    val isBusy = actionInFlight || snapshot.state.isTransitioning

    HairlineCard {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(stateColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            color = stateColor,
                            strokeWidth = 2.5.dp
                        )
                    } else {
                        StatusDot(color = stateColor, pulsing = snapshot.state == ServerState.RUNNING, size = 18.dp)
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = snapshot.state.label,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Last checked: ${formatTimestamp(snapshot.lastCheckedEpochMs)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            // Primary Start / Stop / Setup CTA
            Button(
                onClick = when {
                    isActive -> onStop
                    snapshot.state == ServerState.PERMISSION_REQUIRED -> onRequestPermission
                    isSetupBlocker -> onOpenSetup
                    else -> onStart
                },
                enabled = !isBusy,
                shape = RoundedCornerShape(14.dp),
                colors = if (isActive) {
                    ButtonDefaults.buttonColors(
                        containerColor = StatusRed.copy(alpha = 0.14f),
                        contentColor = StatusRed
                    )
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("primary_start_stop_button")
            ) {
                Icon(
                    imageVector = if (isActive) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when {
                        snapshot.state == ServerState.STARTING -> "Starting…"
                        snapshot.state == ServerState.STOPPING -> "Stopping…"
                        isActive -> "Stop Server"
                        snapshot.state == ServerState.PERMISSION_REQUIRED -> "Grant Permission"
                        snapshot.state == ServerState.TERMUX_UNAVAILABLE -> "Install Termux"
                        snapshot.state == ServerState.NOT_INSTALLED -> "Set Up FreeLLMAPI"
                        else -> "Start Server"
                    },
                    style = MaterialTheme.typography.labelLarge
                )
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onRestart,
                    enabled = !isBusy && !isSetupBlocker,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("restart_server_button")
                ) {
                    Icon(Icons.Outlined.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Restart", maxLines = 1)
                }
                FilledTonalButton(
                    onClick = onOpenDashboard,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("open_dashboard_button")
                ) {
                    Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Dashboard", maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun EndpointHealthCard(
    title: String,
    port: Int,
    health: EndpointHealth,
    modifier: Modifier = Modifier
) {
    val dotColor = endpointStatusColor(health.status)
    HairlineCard(modifier = modifier) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = ":$port",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(color = dotColor, size = 8.dp)
                Spacer(Modifier.width(6.dp))
                Text(
                    text = health.status.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(4.dp))
            val detail = buildString {
                if (health.httpCode != null) append("HTTP ${health.httpCode}")
                if (health.latencyMs != null) {
                    if (isNotEmpty()) append(" · ")
                    append("${health.latencyMs} ms")
                }
                if (isEmpty()) append(health.message ?: "Not probed yet")
            }
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MetadataRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.Medium
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
