package com.aminechraibi.freellmapicompanion.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Pending
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import com.aminechraibi.freellmapicompanion.data.model.CheckItemStatus
import com.aminechraibi.freellmapicompanion.data.model.SetupCheckItem
import com.aminechraibi.freellmapicompanion.data.model.SetupWizardState
import com.aminechraibi.freellmapicompanion.ui.components.HairlineCard
import com.aminechraibi.freellmapicompanion.ui.components.MonospaceCommandBox
import com.aminechraibi.freellmapicompanion.ui.theme.StatusAmber
import com.aminechraibi.freellmapicompanion.ui.theme.StatusEmerald
import com.aminechraibi.freellmapicompanion.ui.theme.StatusRed
import com.aminechraibi.freellmapicompanion.ui.theme.StatusSlate

private const val TERMUX_DOWNLOAD_URL = "https://f-droid.org/packages/com.termux/"
private const val EXT_APPS_CMD =
    "mkdir -p ~/.termux && echo 'allow-external-apps=true' >> ~/.termux/termux.properties && termux-reload-settings"
private const val MANUAL_INSTALL_CMD =
    "pkg update && pkg install -y nodejs-lts git tmux && git clone https://github.com/tashfeenahmed/freellmapi ~/freellmapi && cd ~/freellmapi && npm install"

@Composable
fun SetupWizardScreen(
    state: SetupWizardState,
    installDir: String,
    onRunChecks: () -> Unit,
    onRequestPermission: () -> Unit,
    onOpenTermux: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopyCommand: (String) -> Unit,
    onInstallMissingPackages: () -> Unit,
    onInstallDependencies: () -> Unit,
    onInstallFreeLlmApi: () -> Unit,
    onFinish: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    var showInstallConfirmDialog by remember { mutableStateOf(false) }
    var showPackagesConfirmDialog by remember { mutableStateOf(false) }

    if (showInstallConfirmDialog) {
        val pkgNote = if (state.missingTermuxPackages.isNotEmpty()) {
            "\n• Install missing Termux packages: ${state.missingTermuxPackages.joinToString(", ")}"
        } else {
            ""
        }
        AlertDialog(
            onDismissRequest = { showInstallConfirmDialog = false },
            icon = { Icon(Icons.Outlined.Download, contentDescription = null) },
            title = { Text("Install FreeLLMAPI in Termux?") },
            text = {
                Text(
                    "The wizard will run these steps inside Termux:$pkgNote\n" +
                        "• Clone https://github.com/tashfeenahmed/freellmapi into $installDir\n" +
                        "• Run npm install --no-audit --no-fund\n" +
                        "• Verify files, start the server, and check live connectivity\n\n" +
                        "Existing installations, databases, credentials, and configurations will never be overwritten."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showInstallConfirmDialog = false
                        onInstallFreeLlmApi()
                    },
                    modifier = Modifier.testTag("confirm_guided_install_button")
                ) {
                    Text("Install & Verify")
                }
            },
            dismissButton = {
                TextButton(onClick = { showInstallConfirmDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showPackagesConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showPackagesConfirmDialog = false },
            icon = { Icon(Icons.Outlined.Download, contentDescription = null) },
            title = { Text("Install Missing Termux Packages?") },
            text = {
                Text(
                    "Run `pkg update -y && pkg install -y ${state.missingTermuxPackages.joinToString(" ")}` inside Termux?\n\n" +
                        "Your FreeLLMAPI files, databases, and configs will not be modified."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPackagesConfirmDialog = false
                        onInstallMissingPackages()
                    },
                    modifier = Modifier.testTag("confirm_install_packages_button")
                ) {
                    Text("Install")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPackagesConfirmDialog = false }) {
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("setup_back_button")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                    Spacer(Modifier.width(4.dp))
                    Column {
                        Text("Setup Wizard", style = MaterialTheme.typography.headlineMedium)
                        Text(
                            "Detect, repair & verify Termux and FreeLLMAPI",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Summary banner listing exact missing components
            if (state.items.any { it.status != CheckItemStatus.PENDING }) {
                item {
                    val missing = state.missingComponentLabels
                    val accent = when {
                        state.installVerified -> StatusEmerald
                        missing.isEmpty() && state.allCorePassed -> StatusEmerald
                        else -> StatusAmber
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = accent.copy(alpha = 0.1f),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = when {
                                    state.installVerified -> "Verified & Ready"
                                    missing.isEmpty() && state.allCorePassed -> "Core Environment Ready (${state.passedCount}/${state.items.size} checks passed)"
                                    else -> "Action Needed (${state.passedCount}/${state.items.size} checks passed)"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = when {
                                    state.installVerified -> "FreeLLMAPI installation, dependencies, and live Dashboard/API connectivity were verified."
                                    missing.isNotEmpty() -> "Missing: ${missing.joinToString(", ")}"
                                    else -> "Existing installation detected and preserved."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Guided Progress / Error / Manual Restriction Fallback Card
            if (state.isInstalling || state.installError != null || state.installRestrictedFallback || state.installVerified) {
                item {
                    HairlineCard {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (state.isInstalling) {
                                Text(
                                    state.installStep ?: "Working in Termux…",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                val progress = state.installProgressFraction
                                if (progress != null) {
                                    LinearProgressIndicator(
                                        progress = { progress.coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                            }
                            state.installOutput?.let {
                                Text(
                                    it,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (state.installVerified) StatusEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            state.installError?.let {
                                Text(
                                    it,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusRed
                                )
                            }
                            if (state.installRestrictedFallback) {
                                Text(
                                    "Manual setup fallback: Android restricted running Termux in the background. " +
                                        "Copy the command below, run it inside Termux, then tap 'Run All 11 Checks'.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusAmber
                                )
                                MonospaceCommandBox(
                                    command = MANUAL_INSTALL_CMD,
                                    onCopy = { onCopyCommand(MANUAL_INSTALL_CMD) }
                                )
                                OutlinedButton(
                                    onClick = onOpenTermux,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Open Termux")
                                }
                            }
                        }
                    }
                }
            }

            // Security disclosure card for allow-external-apps=true
            item {
                HairlineCard {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Security, contentDescription = null, tint = StatusAmber, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Security Notice: External Commands", style = MaterialTheme.typography.titleSmall)
                        }
                        Text(
                            "Termux requires `allow-external-apps=true` in `~/.termux/termux.properties` and the RUN_COMMAND permission. " +
                                "Only grant this to apps you trust. This companion never overwrites existing installations, databases, or credentials.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        MonospaceCommandBox(
                            command = EXT_APPS_CMD,
                            onCopy = { onCopyCommand(EXT_APPS_CMD) }
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = onRequestPermission, modifier = Modifier.weight(1f)) {
                                Text("Grant Permission", maxLines = 1)
                            }
                            OutlinedButton(onClick = onOpenTermux, modifier = Modifier.weight(1f)) {
                                Text("Open Termux", maxLines = 1)
                            }
                        }
                    }
                }
            }

            item {
                Button(
                    onClick = onRunChecks,
                    enabled = !state.isRunningChecks && !state.isInstalling,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("run_setup_checks_button")
                ) {
                    if (state.isRunningChecks) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Checking environment…")
                    } else {
                        Text("Run All 11 Checks")
                    }
                }
            }

            // Guided Repair Actions when specific components are missing
            if (state.termuxMissing) {
                item {
                    HairlineCard {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Termux Required", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Install Termux from F-Droid or GitHub Releases (not the Play Store build), open it once, then re-run checks.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = { onOpenUrl(TERMUX_DOWNLOAD_URL) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("open_termux_download_button")
                            ) {
                                Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Open Termux on F-Droid")
                            }
                        }
                    }
                }
            }

            if (state.missingTermuxPackages.isNotEmpty() && !state.termuxMissing && !state.permissionMissing && !state.freeLlmApiMissing) {
                item {
                    HairlineCard {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Missing Termux Packages", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Missing: ${state.missingTermuxPackages.joinToString(", ")}. Install only the missing packages without altering FreeLLMAPI data.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = { showPackagesConfirmDialog = true },
                                enabled = !state.isInstalling,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("install_missing_packages_button")
                            ) {
                                Text(if (state.isInstalling) "Installing…" else "Install Missing Packages")
                            }
                        }
                    }
                }
            }

            if (state.dependenciesMissing) {
                item {
                    HairlineCard {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Dependencies Missing (node_modules)", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Your FreeLLMAPI files at $installDir are present and will be preserved. Run npm install to restore dependencies.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = onInstallDependencies,
                                enabled = !state.isInstalling,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("install_dependencies_button")
                            ) {
                                Text(if (state.isInstalling) "Installing…" else "Install Dependencies (npm install)")
                            }
                        }
                    }
                }
            }

            items(state.items, key = { it.id }) { item ->
                SetupCheckRow(item = item, onCopyCommand = onCopyCommand)
            }

            // Explicit opt-in guided install card only when FreeLLMAPI is missing
            if (state.freeLlmApiMissing) {
                item {
                    HairlineCard {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("FreeLLMAPI Not Installed", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Install from the official upstream repository (https://github.com/tashfeenahmed/freellmapi) into $installDir? " +
                                    "Missing Termux packages will be installed first, then connectivity will be verified. " +
                                    "Existing installations, databases, credentials, and configs are never overwritten.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = { showInstallConfirmDialog = true },
                                enabled = !state.isInstalling,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("guided_install_button")
                            ) {
                                Text(
                                    when {
                                        state.isInstalling -> "Installing…"
                                        state.installError != null -> "Retry Guided Installation"
                                        else -> "Install FreeLLMAPI in Termux"
                                    }
                                )
                            }
                        }
                    }
                }
            }

            item {
                Button(
                    onClick = onFinish,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("finish_setup_button")
                ) {
                    Text(if (state.allCorePassed) "Continue to Overview" else "Skip for Now")
                }
            }
        }
    }
}

@Composable
private fun SetupCheckRow(
    item: SetupCheckItem,
    onCopyCommand: (String) -> Unit
) {
    val (icon, tint) = when (item.status) {
        CheckItemStatus.PASSED -> Icons.Outlined.CheckCircle to StatusEmerald
        CheckItemStatus.WARNING -> Icons.Outlined.WarningAmber to StatusAmber
        CheckItemStatus.FAILED -> Icons.Outlined.ErrorOutline to StatusRed
        CheckItemStatus.CHECKING -> Icons.Outlined.Pending to StatusAmber
        CheckItemStatus.PENDING -> Icons.Outlined.Pending to StatusSlate
    }

    HairlineCard {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = item.status.name, tint = tint, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.title, style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = item.detail ?: item.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if ((item.status == CheckItemStatus.FAILED || item.status == CheckItemStatus.WARNING) && !item.manualCommand.isNullOrBlank()) {
                MonospaceCommandBox(
                    command = item.manualCommand,
                    onCopy = { onCopyCommand(item.manualCommand) }
                )
            }
        }
    }
}
