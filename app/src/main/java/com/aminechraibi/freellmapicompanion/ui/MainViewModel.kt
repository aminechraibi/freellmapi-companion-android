package com.aminechraibi.freellmapicompanion.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aminechraibi.freellmapicompanion.FreeLLMApplication
import com.aminechraibi.freellmapicompanion.data.model.AccentPreset
import com.aminechraibi.freellmapicompanion.data.model.AppSettings
import com.aminechraibi.freellmapicompanion.data.model.CorrectiveAction
import com.aminechraibi.freellmapicompanion.data.model.DiagnosticEntry
import com.aminechraibi.freellmapicompanion.data.model.NetworkMode
import com.aminechraibi.freellmapicompanion.data.model.ServerSnapshot
import com.aminechraibi.freellmapicompanion.data.model.SetupWizardState
import com.aminechraibi.freellmapicompanion.data.model.ThemeMode
import com.aminechraibi.freellmapicompanion.data.model.UpstreamUpdateState
import com.aminechraibi.freellmapicompanion.data.model.WidgetConfig
import com.aminechraibi.freellmapicompanion.data.model.WidgetDensity
import com.aminechraibi.freellmapicompanion.domain.StatusCheckWorker
import com.aminechraibi.freellmapicompanion.termux.CommandValidator
import com.aminechraibi.freellmapicompanion.widget.WidgetFallbackNotifier
import com.aminechraibi.freellmapicompanion.widget.WidgetType
import com.aminechraibi.freellmapicompanion.widget.WidgetUpdateHelper
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface UiEvent {
    data class ShowMessage(val text: String) : UiEvent
    data object RequestTermuxPermission : UiEvent
    data object OpenSetupWizard : UiEvent
    data object OpenLogs : UiEvent
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as FreeLLMApplication).container
    private val settingsRepo = container.settingsRepository
    private val serverRepo = container.serverRepository
    private val logger = container.diagnosticLogger
    private val networkMonitor = container.networkMonitor
    private val widgetStore = container.widgetStateStore

    val settings: StateFlow<AppSettings> = settingsRepo.settings.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        AppSettings()
    )

    val widgetConfig: StateFlow<WidgetConfig> = settingsRepo.widgetConfig.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        WidgetConfig()
    )

    val snapshot: StateFlow<ServerSnapshot> = serverRepo.snapshot
    val actionInFlight: StateFlow<Boolean> = serverRepo.actionInFlight
    val setupState: StateFlow<SetupWizardState> = serverRepo.setupState
    val updateState: StateFlow<UpstreamUpdateState> = serverRepo.updateState
    val tmuxLogs: StateFlow<String> = serverRepo.lastTmuxLogs
    val isFetchingLogs: StateFlow<Boolean> = serverRepo.isFetchingLogs
    val diagnosticEntries: StateFlow<List<DiagnosticEntry>> = logger.entries

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    init {
        viewModelScope.launch {
            logger.loadIfNeeded()
            val initialSettings = settingsRepo.settings.first()
            serverRepo.syncSettingsMetadata(initialSettings)
            widgetStore.saveConfig(settingsRepo.widgetConfig.first())
            serverRepo.refreshStatus(initialSettings)
        }
        viewModelScope.launch {
            networkMonitor.observeLocalIpChanges().collect { ip ->
                serverRepo.updateLocalIp(ip, settings.value)
            }
        }
    }

    fun onResumeRefresh() {
        viewModelScope.launch {
            val current = settingsRepo.getSettings()
            serverRepo.refreshStatus(current)
        }
    }

    fun refreshStatus() {
        viewModelScope.launch {
            val res = serverRepo.refreshStatus(settings.value)
            _events.tryEmit(UiEvent.ShowMessage("Status: ${res.state.label}"))
        }
    }

    fun startServer() {
        viewModelScope.launch {
            val res = serverRepo.startServer(settings.value)
            res.onSuccess {
                WidgetFallbackNotifier.clearFallback(getApplication())
                WidgetUpdateHelper.updateAllWidgets(getApplication())
                _events.tryEmit(UiEvent.ShowMessage("FreeLLMAPI is running."))
            }.onFailure { err ->
                _events.tryEmit(UiEvent.ShowMessage(err.message ?: "Failed to start server."))
            }
        }
    }

    fun stopServer() {
        viewModelScope.launch {
            val res = serverRepo.stopServer(settings.value)
            res.onSuccess {
                WidgetFallbackNotifier.clearFallback(getApplication())
                WidgetUpdateHelper.updateAllWidgets(getApplication())
                _events.tryEmit(UiEvent.ShowMessage(it.statusDetail ?: "FreeLLMAPI stopped."))
            }.onFailure { err ->
                _events.tryEmit(UiEvent.ShowMessage(err.message ?: "Failed to stop server."))
            }
        }
    }

    fun restartServer() {
        viewModelScope.launch {
            val res = serverRepo.restartServer(settings.value)
            res.onSuccess {
                WidgetFallbackNotifier.clearFallback(getApplication())
                WidgetUpdateHelper.updateAllWidgets(getApplication())
                _events.tryEmit(UiEvent.ShowMessage("FreeLLMAPI restarted."))
            }.onFailure { err ->
                _events.tryEmit(UiEvent.ShowMessage(err.message ?: "Failed to restart server."))
            }
        }
    }

    fun executeWidgetCommand(command: String) {
        WidgetFallbackNotifier.clearFallback(getApplication())
        when (command) {
            com.aminechraibi.freellmapicompanion.widget.WidgetCommandWorker.CMD_START -> startServer()
            com.aminechraibi.freellmapicompanion.widget.WidgetCommandWorker.CMD_STOP -> stopServer()
            com.aminechraibi.freellmapicompanion.widget.WidgetCommandWorker.CMD_RESTART -> restartServer()
            com.aminechraibi.freellmapicompanion.widget.WidgetCommandWorker.CMD_TOGGLE -> {
                viewModelScope.launch {
                    serverRepo.toggleServer(settings.value)
                        .onSuccess {
                            WidgetFallbackNotifier.clearFallback(getApplication())
                            WidgetUpdateHelper.updateAllWidgets(getApplication())
                        }
                        .onFailure { _events.tryEmit(UiEvent.ShowMessage(it.message ?: "Toggle failed.")) }
                }
            }
            com.aminechraibi.freellmapicompanion.widget.WidgetCommandWorker.CMD_REFRESH -> refreshStatus()
        }
    }

    fun handleCorrectiveAction(action: CorrectiveAction) {
        when (action) {
            CorrectiveAction.OPEN_SETUP_WIZARD -> _events.tryEmit(UiEvent.OpenSetupWizard)
            CorrectiveAction.REQUEST_PERMISSION -> _events.tryEmit(UiEvent.RequestTermuxPermission)
            CorrectiveAction.OPEN_TERMUX -> openTermux()
            CorrectiveAction.VIEW_LOGS -> _events.tryEmit(UiEvent.OpenLogs)
            CorrectiveAction.RETRY_CHECK -> refreshStatus()
            CorrectiveAction.CHECK_NETWORK -> setNetworkMode(NetworkMode.LOCAL, consented = false)
        }
    }

    fun setNetworkMode(mode: NetworkMode, consented: Boolean) {
        viewModelScope.launch {
            settingsRepo.updateSettings {
                it.copy(
                    networkMode = mode,
                    lanExposureConsented = it.lanExposureConsented || consented
                )
            }
            val updated = settingsRepo.getSettings()
            serverRepo.syncSettingsMetadata(updated)
            serverRepo.refreshStatus(updated)
            _events.tryEmit(UiEvent.ShowMessage("Switched to ${mode.label}."))
        }
    }

    fun confirmNetworkModeRestart(mode: NetworkMode, consented: Boolean) {
        viewModelScope.launch {
            val previous = settingsRepo.getSettings()
            val target = previous.copy(
                networkMode = mode,
                lanExposureConsented = previous.lanExposureConsented || consented
            )
            val res = serverRepo.restartForNetworkMode(
                previousSettings = previous,
                targetSettings = target,
                onVerified = {
                    settingsRepo.updateSettings { current ->
                        current.copy(
                            networkMode = mode,
                            lanExposureConsented = current.lanExposureConsented || consented
                        )
                    }
                }
            )
            res.onSuccess {
                WidgetFallbackNotifier.clearFallback(getApplication())
                _events.tryEmit(UiEvent.ShowMessage("Restarted and switched to ${mode.label}."))
            }.onFailure { err ->
                val detail = err.message ?: "Restart failed."
                _events.tryEmit(
                    UiEvent.ShowMessage(
                        "Could not switch to ${mode.label}: $detail Retained ${previous.networkMode.label}."
                    )
                )
            }
        }
    }

    fun openDashboard() {
        val url = snapshot.value.activeDashboardUrl
        openExternalUrl(url, "Could not open dashboard at $url")
    }

    fun openTermux() {
        val ok = container.termuxGateway.openTermuxApp()
        if (!ok) {
            _events.tryEmit(UiEvent.ShowMessage("Termux app not found on this device."))
        }
    }

    fun openExternalUrl(url: String, errorFallback: String = "No app available to open link.") {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            getApplication<Application>().startActivity(intent)
        }.onFailure {
            _events.tryEmit(UiEvent.ShowMessage(errorFallback))
        }
    }

    fun openAppBatterySettings() {
        val app = getApplication<Application>()
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", app.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { app.startActivity(intent) }
            .onFailure { _events.tryEmit(UiEvent.ShowMessage("Open Android Settings → Apps → Battery.")) }
    }

    fun copyToClipboard(label: String, text: String) {
        val clipboard = getApplication<Application>().getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
        _events.tryEmit(UiEvent.ShowMessage("Copied $label"))
    }

    fun shareConnectionInfo() {
        val snap = snapshot.value
        val text = buildString {
            appendLine("FreeLLMAPI Connection Info")
            appendLine("Mode: ${snap.networkMode.label}")
            appendLine("Dashboard: ${snap.activeDashboardUrl}")
            appendLine("API Base URL: ${snap.activeApiUrl}")
            appendLine("Status: ${snap.state.label}")
            appendLine("Note: API credentials are not included.")
        }.trimEnd()
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "FreeLLMAPI Connection Info")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(intent, "Share Connection Info").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { getApplication<Application>().startActivity(chooser) }
    }

    fun shareDiagnosticLogs() {
        val exportText = logger.formatForExport()
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "FreeLLMAPI Companion Diagnostic Logs")
            putExtra(Intent.EXTRA_TEXT, exportText)
        }
        val chooser = Intent.createChooser(intent, "Export Diagnostic Logs").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { getApplication<Application>().startActivity(chooser) }
    }

    fun copyDiagnosticLogs() {
        copyToClipboard("diagnostic logs", logger.formatForExport())
    }

    fun clearDiagnosticLogs() {
        viewModelScope.launch {
            logger.clear()
            _events.tryEmit(UiEvent.ShowMessage("Diagnostic logs cleared."))
        }
    }

    fun getDiagnosticSizeBytes(): Long = logger.currentSizeBytes()

    fun fetchTmuxLogs() {
        viewModelScope.launch {
            val res = serverRepo.fetchRecentLogs(settings.value)
            res.onFailure { _events.tryEmit(UiEvent.ShowMessage(it.message ?: "Unable to read tmux logs.")) }
        }
    }

    // Setup wizard
    fun runSetupChecks() {
        viewModelScope.launch {
            serverRepo.runSetupDiagnostics(settings.value)
        }
    }

    fun openSetupWizard() {
        _events.tryEmit(UiEvent.OpenSetupWizard)
    }

    fun installMissingTermuxPackages() {
        viewModelScope.launch {
            val res = serverRepo.installMissingTermuxPackages(settings.value)
            res.onSuccess {
                _events.tryEmit(UiEvent.ShowMessage("Termux packages installed and verified."))
            }.onFailure { err ->
                _events.tryEmit(UiEvent.ShowMessage(err.message ?: "Package installation failed."))
            }
        }
    }

    fun installDependencies() {
        viewModelScope.launch {
            val res = serverRepo.installDependencies(settings.value)
            res.onSuccess {
                _events.tryEmit(UiEvent.ShowMessage("Dependencies installed and verified."))
            }.onFailure { err ->
                _events.tryEmit(UiEvent.ShowMessage(err.message ?: "Dependency installation failed."))
            }
        }
    }

    fun installFreeLlmApi() {
        viewModelScope.launch {
            val res = serverRepo.installFreeLlmApi(settings.value)
            res.onSuccess {
                _events.tryEmit(UiEvent.ShowMessage("FreeLLMAPI installed and verified online."))
            }.onFailure { err ->
                _events.tryEmit(UiEvent.ShowMessage(err.message ?: "Installation failed."))
            }
        }
    }

    fun markOnboardingCompleted() {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(onboardingCompleted = true) }
        }
    }

    // Updates
    fun checkForUpstreamUpdates() {
        viewModelScope.launch {
            serverRepo.checkForUpstreamUpdates(settings.value)
        }
    }

    fun applyUpstreamUpdate() {
        viewModelScope.launch {
            val res = serverRepo.applyUpstreamUpdate(settings.value)
            res.onSuccess {
                _events.tryEmit(UiEvent.ShowMessage("Updated safely. Start the server when ready."))
            }.onFailure { err ->
                _events.tryEmit(UiEvent.ShowMessage(err.message ?: "Update aborted."))
            }
        }
    }

    // Settings edits with validation
    fun updateConnectionSettings(
        termuxHome: String,
        installDir: String,
        tmuxSession: String,
        dashboardPortText: String,
        apiPortText: String,
        localCommand: String,
        lanCommand: String,
        startupTimeoutText: String
    ): String? {
        CommandValidator.validateTermuxHomePath(termuxHome).onFailure { return it.message }
        CommandValidator.validateInstallDir(installDir).onFailure { return it.message }
        CommandValidator.validateSessionName(tmuxSession).onFailure { return it.message }
        CommandValidator.validateStartCommand(localCommand).onFailure { return it.message }
        CommandValidator.validateStartCommand(lanCommand).onFailure { return it.message }

        val dashPort = dashboardPortText.trim().toIntOrNull()
            ?: return "Dashboard port must be a valid number."
        val apiPort = apiPortText.trim().toIntOrNull()
            ?: return "API port must be a valid number."
        CommandValidator.validatePort(dashPort).onFailure { return it.message }
        CommandValidator.validatePort(apiPort).onFailure { return it.message }
        if (dashPort == apiPort) return "Dashboard and API ports must be different."

        val timeout = startupTimeoutText.trim().toIntOrNull()?.coerceIn(10, 120)
            ?: return "Startup timeout must be between 10 and 120 seconds."

        viewModelScope.launch {
            settingsRepo.updateSettings {
                it.copy(
                    termuxHomePath = termuxHome.trim().trimEnd('/'),
                    installDir = installDir.trim().trimEnd('/'),
                    tmuxSessionName = tmuxSession.trim(),
                    dashboardPort = dashPort,
                    apiPort = apiPort,
                    localStartCommand = localCommand.trim(),
                    lanStartCommand = lanCommand.trim(),
                    startupTimeoutSeconds = timeout
                )
            }
            val updated = settingsRepo.getSettings()
            serverRepo.syncSettingsMetadata(updated)
            _events.tryEmit(UiEvent.ShowMessage("Configuration saved."))
        }
        return null
    }

    fun updateAppTheme(themeMode: ThemeMode, dynamicColor: Boolean, accentPreset: AccentPreset) {
        viewModelScope.launch {
            settingsRepo.updateSettings {
                it.copy(themeMode = themeMode, dynamicColor = dynamicColor, accentPreset = accentPreset)
            }
        }
    }

    fun updateRefreshInterval(minutes: Int) {
        viewModelScope.launch {
            settingsRepo.updateSettings { it.copy(refreshIntervalMinutes = minutes) }
            settingsRepo.updateWidgetConfig { it.copy(refreshIntervalMinutes = minutes) }
            widgetStore.saveConfig(settingsRepo.getWidgetConfig())
            StatusCheckWorker.schedule(getApplication(), minutes)
            WidgetUpdateHelper.updateAllWidgets(getApplication())
            val desc = if (minutes <= 0) "Manual & event-driven (lowest battery)" else "Every ${minutes}m via WorkManager"
            _events.tryEmit(UiEvent.ShowMessage("Refresh schedule: $desc"))
        }
    }

    fun updateWidgetConfig(transform: (WidgetConfig) -> WidgetConfig) {
        viewModelScope.launch {
            settingsRepo.updateWidgetConfig(transform)
            val saved = settingsRepo.getWidgetConfig()
            widgetStore.saveConfig(saved)
            WidgetUpdateHelper.updateAllWidgets(getApplication())
        }
    }

    fun pinWidget(type: WidgetType): Boolean {
        val ok = WidgetUpdateHelper.requestPinWidget(getApplication(), type)
        if (!ok) {
            _events.tryEmit(UiEvent.ShowMessage("Pinning not supported by this launcher. Add via home-screen long press."))
        } else {
            _events.tryEmit(UiEvent.ShowMessage("Launcher prompt sent for ${type.label}."))
        }
        return ok
    }

    fun isPinSupported(): Boolean = WidgetUpdateHelper.isPinSupported(getApplication())
}
