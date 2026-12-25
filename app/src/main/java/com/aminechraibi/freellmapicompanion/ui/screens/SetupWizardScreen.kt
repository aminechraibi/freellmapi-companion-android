package com.aminechraibi.freellmapicompanion.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Pending
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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

@Composable
fun SetupWizardScreen(
    state: SetupWizardState,
    onRunChecks: () -> Unit,
    onRequestPermission: () -> Unit,
    onOpenTermux: () -> Unit,
    onCopyCommand: (String) -> Unit,
    onInstallFreeLlmApi: () -> Unit,
    onFinish: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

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
                            "Validate Termux & existing FreeLLMAPI installation",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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
                                "Only grant this to apps you trust, because any app holding that permission could execute commands in your Termux environment. " +
                                "This companion never exposes arbitrary command execution via exported components.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        MonospaceCommandBox(
                            command = "mkdir -p ~/.termux && echo 'allow-external-apps=true' >> ~/.termux/termux.properties && termux-reload-settings",
                            onCopy = {
                                onCopyCommand("mkdir -p ~/.termux && echo 'allow-external-apps=true' >> ~/.termux/termux.properties && termux-reload-settings")
                            }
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

            items(state.items, key = { it.id }) { item ->
                SetupCheckRow(item = item, onCopyCommand = onCopyCommand)
            }

            // Explicit opt-in install card only when missing
            if (state.freeLlmApiMissing) {
                item {
                    HairlineCard {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("FreeLLMAPI Not Installed", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Install from the official upstream repository (https://github.com/tashfeenahmed/freellmapi)? " +
                                    "Existing files will never be overwritten.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            state.installOutput?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            state.installError?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = StatusRed)
                            }
                            Button(
                                onClick = onInstallFreeLlmApi,
                                enabled = !state.isInstalling,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(if (state.isInstalling) "Installing…" else "Install FreeLLMAPI in Termux")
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
