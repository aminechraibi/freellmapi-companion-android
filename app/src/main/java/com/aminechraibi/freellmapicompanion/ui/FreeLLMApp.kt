package com.aminechraibi.freellmapicompanion.ui

import android.Manifest
import android.annotation.SuppressLint
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aminechraibi.freellmapicompanion.termux.TermuxGateway
import com.aminechraibi.freellmapicompanion.ui.screens.LogsScreen
import com.aminechraibi.freellmapicompanion.ui.screens.OverviewScreen
import com.aminechraibi.freellmapicompanion.ui.screens.SettingsScreen
import com.aminechraibi.freellmapicompanion.ui.screens.SetupWizardScreen
import com.aminechraibi.freellmapicompanion.ui.screens.WidgetsScreen
import com.aminechraibi.freellmapicompanion.widget.WidgetFallbackNotifier

private enum class AppTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    OVERVIEW("Overview", Icons.Filled.Dashboard, Icons.Outlined.Dashboard),
    WIDGETS("Widgets", Icons.Filled.Widgets, Icons.Outlined.Widgets),
    SETTINGS("Settings", Icons.Filled.Settings, Icons.Outlined.Settings)
}

private enum class OverlayScreen {
    NONE,
    SETUP_WIZARD,
    LOGS
}

@SuppressLint("UnusedBoxWithConstraintsScope")
@Composable
fun FreeLLMApp(viewModel: MainViewModel) {
    val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val widgetConfig by viewModel.widgetConfig.collectAsStateWithLifecycle()
    val actionInFlight by viewModel.actionInFlight.collectAsStateWithLifecycle()
    val setupState by viewModel.setupState.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val tmuxLogs by viewModel.tmuxLogs.collectAsStateWithLifecycle()
    val isFetchingLogs by viewModel.isFetchingLogs.collectAsStateWithLifecycle()
    val diagnosticEntries by viewModel.diagnosticEntries.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(AppTab.OVERVIEW) }
    var overlay by rememberSaveable { mutableStateOf(OverlayScreen.NONE) }
    val snackbarHostState = remember { SnackbarHostState() }

    val context = LocalContext.current
    var fallbackAlertsEnabled by remember {
        mutableStateOf(WidgetFallbackNotifier.canPostNotifications(context))
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        fallbackAlertsEnabled = WidgetFallbackNotifier.canPostNotifications(context)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.refreshStatus()
            if (overlay == OverlayScreen.SETUP_WIZARD) {
                viewModel.runSetupChecks()
            }
        } else {
            viewModel.openAppBatterySettings()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is UiEvent.ShowMessage -> snackbarHostState.showSnackbar(event.text)
                UiEvent.RequestTermuxPermission -> permissionLauncher.launch(TermuxGateway.TERMUX_PERMISSION)
                UiEvent.OpenSetupWizard -> {
                    overlay = OverlayScreen.SETUP_WIZARD
                    viewModel.runSetupChecks()
                }
                UiEvent.OpenLogs -> overlay = OverlayScreen.LOGS
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail && overlay == OverlayScreen.NONE) {
                    NavigationBar {
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail && overlay == OverlayScreen.NONE) {
                    NavigationRail {
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("rail_${tab.name.lowercase()}")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (overlay) {
                        OverlayScreen.SETUP_WIZARD -> SetupWizardScreen(
                            state = setupState,
                            installDir = settings.installDir,
                            onRunChecks = viewModel::runSetupChecks,
                            onRequestPermission = { permissionLauncher.launch(TermuxGateway.TERMUX_PERMISSION) },
                            onOpenTermux = viewModel::openTermux,
                            onOpenUrl = { viewModel.openExternalUrl(it) },
                            onCopyCommand = { viewModel.copyToClipboard("command", it) },
                            onInstallMissingPackages = viewModel::installMissingTermuxPackages,
                            onInstallDependencies = viewModel::installDependencies,
                            onInstallFreeLlmApi = viewModel::installFreeLlmApi,
                            onFinish = {
                                viewModel.markOnboardingCompleted()
                                overlay = OverlayScreen.NONE
                                viewModel.refreshStatus()
                            },
                            onBack = { overlay = OverlayScreen.NONE }
                        )

                        OverlayScreen.LOGS -> LogsScreen(
                            entries = diagnosticEntries,
                            sizeBytes = viewModel.getDiagnosticSizeBytes(),
                            tmuxLogs = tmuxLogs,
                            isFetchingTmuxLogs = isFetchingLogs,
                            onFetchTmuxLogs = viewModel::fetchTmuxLogs,
                            onCopyDiagnostics = viewModel::copyDiagnosticLogs,
                            onShareDiagnostics = viewModel::shareDiagnosticLogs,
                            onClearDiagnostics = viewModel::clearDiagnosticLogs,
                            onCopyTmuxLogs = { viewModel.copyToClipboard("tmux output", tmuxLogs) },
                            onBack = { overlay = OverlayScreen.NONE }
                        )

                        OverlayScreen.NONE -> when (currentTab) {
                            AppTab.OVERVIEW -> OverviewScreen(
                                snapshot = snapshot,
                                settings = settings,
                                actionInFlight = actionInFlight,
                                onStart = viewModel::startServer,
                                onStop = viewModel::stopServer,
                                onRestart = viewModel::restartServer,
                                onRefresh = viewModel::refreshStatus,
                                onOpenDashboard = viewModel::openDashboard,
                                onOpenTermux = viewModel::openTermux,
                                onOpenLogs = { overlay = OverlayScreen.LOGS },
                                onOpenSetup = {
                                    overlay = OverlayScreen.SETUP_WIZARD
                                    viewModel.runSetupChecks()
                                },
                                onCopyUrl = viewModel::copyToClipboard,
                                onShareConnection = viewModel::shareConnectionInfo,
                                onSelectNetworkMode = viewModel::setNetworkMode,
                                onConfirmNetworkModeRestart = viewModel::confirmNetworkModeRestart,
                                onCorrectiveAction = viewModel::handleCorrectiveAction
                            )

                            AppTab.WIDGETS -> WidgetsScreen(
                                snapshot = snapshot,
                                config = widgetConfig,
                                pinSupported = viewModel.isPinSupported(),
                                onUpdateConfig = viewModel::updateWidgetConfig,
                                onPinWidget = viewModel::pinWidget,
                                onUpdateRefreshInterval = viewModel::updateRefreshInterval
                            )

                            AppTab.SETTINGS -> SettingsScreen(
                                settings = settings,
                                updateState = updateState,
                                onSaveConfig = viewModel::updateConnectionSettings,
                                onUpdateTheme = viewModel::updateAppTheme,
                                onUpdateRefreshInterval = viewModel::updateRefreshInterval,
                                onCheckUpdates = viewModel::checkForUpstreamUpdates,
                                onApplyUpdate = viewModel::applyUpstreamUpdate,
                                onOpenLogs = { overlay = OverlayScreen.LOGS },
                                onOpenSetup = {
                                    overlay = OverlayScreen.SETUP_WIZARD
                                    viewModel.runSetupChecks()
                                },
                                onOpenBatterySettings = viewModel::openAppBatterySettings,
                                onOpenUrl = { viewModel.openExternalUrl(it) },
                                fallbackAlertsEnabled = fallbackAlertsEnabled,
                                onRequestNotificationPermission = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        viewModel.openAppBatterySettings()
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
