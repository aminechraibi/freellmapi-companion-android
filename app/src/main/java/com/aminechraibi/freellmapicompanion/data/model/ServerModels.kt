package com.aminechraibi.freellmapicompanion.data.model

/**
 * Explicit server lifecycle state machine.
 * Never reports Running solely because a Termux command was dispatched.
 */
enum class ServerState(val label: String, val isTransitioning: Boolean = false) {
    UNKNOWN("Unknown"),
    CHECKING("Checking…", isTransitioning = true),
    STARTING("Starting…", isTransitioning = true),
    RUNNING("Running"),
    PARTIALLY_AVAILABLE("Partially Available"),
    STOPPING("Stopping…", isTransitioning = true),
    STOPPED("Stopped"),
    ERROR("Error"),
    PERMISSION_REQUIRED("Permission Required"),
    TERMUX_UNAVAILABLE("Termux Unavailable"),
    NOT_INSTALLED("Not Installed");

    val isOnlineOrPartial: Boolean
        get() = this == RUNNING || this == PARTIALLY_AVAILABLE

    val isSetupBlocker: Boolean
        get() = this == PERMISSION_REQUIRED || this == TERMUX_UNAVAILABLE || this == NOT_INSTALLED
}

enum class NetworkMode(val label: String) {
    LOCAL("Local only"),
    LAN("LAN access")
}

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

enum class AccentPreset(val label: String, val lightHex: Long, val darkHex: Long) {
    TEAL("Teal", 0xFF0D9488, 0xFF2DD4BF),
    INDIGO("Indigo", 0xFF4F46E5, 0xFF818CF8),
    EMERALD("Emerald", 0xFF059669, 0xFF34D399),
    AMBER("Amber", 0xFFD97706, 0xFFFBBF24),
    CORAL("Coral", 0xFFE11D48, 0xFFFB7185)
}

enum class WidgetDensity(val label: String) {
    COMPACT("Compact"),
    COMFORTABLE("Comfortable")
}

enum class EndpointStatus(val label: String) {
    UNKNOWN("Unknown"),
    ONLINE("Online"),
    AUTH_REQUIRED("Auth Required"),
    PROVIDER_ERROR("Provider Issue"),
    OFFLINE("Offline")
}

data class EndpointHealth(
    val status: EndpointStatus = EndpointStatus.UNKNOWN,
    val httpCode: Int? = null,
    val latencyMs: Long? = null,
    val message: String? = null
) {
    val isReachable: Boolean
        get() = status == EndpointStatus.ONLINE || status == EndpointStatus.AUTH_REQUIRED || status == EndpointStatus.PROVIDER_ERROR
}

data class ServerSnapshot(
    val state: ServerState = ServerState.UNKNOWN,
    val dashboardHealth: EndpointHealth = EndpointHealth(),
    val apiHealth: EndpointHealth = EndpointHealth(),
    val tmuxSessionAlive: Boolean? = null,
    val localIpAddress: String? = null,
    val dashboardPort: Int = 5173,
    val apiPort: Int = 3001,
    val networkMode: NetworkMode = NetworkMode.LOCAL,
    val isLanBound: Boolean = false,
    val uptimeText: String? = null,
    val installedVersion: String? = null,
    val installedCommit: String? = null,
    val lastCheckedEpochMs: Long? = null,
    val lastSuccessfulCheckEpochMs: Long? = null,
    val statusDetail: String? = null,
    val correctiveAction: CorrectiveAction? = null,
    val backgroundRestricted: Boolean = false
) {
    val activeHost: String
        get() = if (networkMode == NetworkMode.LAN && !localIpAddress.isNullOrBlank()) {
            localIpAddress
        } else {
            "localhost"
        }

    val localDashboardUrl: String
        get() = "http://localhost:$dashboardPort"

    val localApiUrl: String
        get() = "http://localhost:$apiPort/v1"

    val lanDashboardUrl: String?
        get() = localIpAddress?.takeIf { it.isNotBlank() }?.let { "http://$it:$dashboardPort" }

    val lanApiUrl: String?
        get() = localIpAddress?.takeIf { it.isNotBlank() }?.let { "http://$it:$apiPort/v1" }

    val activeDashboardUrl: String
        get() = if (networkMode == NetworkMode.LAN && lanDashboardUrl != null) {
            lanDashboardUrl!!
        } else {
            localDashboardUrl
        }

    val activeApiUrl: String
        get() = if (networkMode == NetworkMode.LAN && lanApiUrl != null) {
            lanApiUrl!!
        } else {
            localApiUrl
        }
}

enum class CorrectiveAction(val label: String) {
    OPEN_SETUP_WIZARD("Open Setup Wizard"),
    REQUEST_PERMISSION("Grant Permission"),
    OPEN_TERMUX("Open Termux"),
    VIEW_LOGS("View Logs"),
    RETRY_CHECK("Retry Check"),
    CHECK_NETWORK("Switch to Local")
}

data class AppSettings(
    val termuxHomePath: String = "/data/data/com.termux/files/home",
    val installDir: String = "~/freellmapi",
    val tmuxSessionName: String = "freellmapi",
    val localStartCommand: String = "npm run dev",
    val lanStartCommand: String = "npm run dev:lan",
    val dashboardPort: Int = 5173,
    val apiPort: Int = 3001,
    val networkMode: NetworkMode = NetworkMode.LOCAL,
    val lanExposureConsented: Boolean = false,
    val refreshIntervalMinutes: Int = 0, // 0 = manual / event-driven (battery friendly default)
    val startupTimeoutSeconds: Int = 45,
    val autoIdleShutdownEnabled: Boolean = false, // disabled by default; requires activity tracking
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val accentPreset: AccentPreset = AccentPreset.TEAL,
    val onboardingCompleted: Boolean = false,
    val lastDetectedVersion: String = "",
    val lastDetectedCommit: String = ""
)

data class WidgetConfig(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val accentPreset: AccentPreset = AccentPreset.TEAL,
    val backgroundOpacityPercent: Int = 96,
    val cornerRadiusDp: Int = 20,
    val density: WidgetDensity = WidgetDensity.COMFORTABLE,
    val showLabels: Boolean = true,
    val showIpAndPort: Boolean = true,
    val showLastChecked: Boolean = true,
    val showEndpointBreakdown: Boolean = true,
    val refreshIntervalMinutes: Int = 0 // 0 = manual/event-driven
)

enum class CheckItemStatus {
    PENDING,
    CHECKING,
    PASSED,
    WARNING,
    FAILED
}

data class SetupCheckItem(
    val id: String,
    val title: String,
    val description: String,
    val status: CheckItemStatus = CheckItemStatus.PENDING,
    val detail: String? = null,
    val manualCommand: String? = null
)

data class SetupWizardState(
    val isRunningChecks: Boolean = false,
    val isInstalling: Boolean = false,
    val installStep: String? = null,
    val installProgressFraction: Float? = null,
    val installOutput: String? = null,
    val installError: String? = null,
    val installRestrictedFallback: Boolean = false,
    val installVerified: Boolean = false,
    val items: List<SetupCheckItem> = defaultSetupItems(),
    val supportedScripts: List<String> = emptyList(),
    val externalAppsEnabled: Boolean? = null,
    val missingTermuxPackages: List<String> = emptyList()
) {
    val allCorePassed: Boolean
        get() = items.filter { it.id != "connectivity" }.all {
            it.status == CheckItemStatus.PASSED || it.status == CheckItemStatus.WARNING
        }

    val freeLlmApiMissing: Boolean
        get() = items.firstOrNull { it.id == "install_dir" }?.status == CheckItemStatus.FAILED

    val dependenciesMissing: Boolean
        get() = items.firstOrNull { it.id == "install_dir" }?.status == CheckItemStatus.PASSED &&
            items.firstOrNull { it.id == "dependencies" }?.status == CheckItemStatus.FAILED

    val termuxMissing: Boolean
        get() = items.firstOrNull { it.id == "termux_installed" }?.status == CheckItemStatus.FAILED

    val permissionMissing: Boolean
        get() = items.firstOrNull { it.id == "termux_installed" }?.status == CheckItemStatus.PASSED &&
            items.firstOrNull { it.id == "run_permission" }?.status == CheckItemStatus.FAILED

    val missingComponentLabels: List<String>
        get() = items
            .filter { it.status == CheckItemStatus.FAILED }
            .map { it.title }

    val passedCount: Int
        get() = items.count { it.status == CheckItemStatus.PASSED }
}

fun defaultSetupItems(): List<SetupCheckItem> = listOf(
    SetupCheckItem("termux_installed", "Termux installation", "Verify com.termux is installed and visible"),
    SetupCheckItem("run_permission", "RUN_COMMAND permission", "Verify Android permission to control Termux"),
    SetupCheckItem("external_apps", "External command execution", "allow-external-apps=true in ~/.termux/termux.properties", manualCommand = "mkdir -p ~/.termux && echo 'allow-external-apps=true' >> ~/.termux/termux.properties && termux-reload-settings"),
    SetupCheckItem("node", "Node.js runtime", "Node.js LTS (v20+ / v24 LTS recommended)", manualCommand = "pkg update && pkg install -y nodejs-lts"),
    SetupCheckItem("npm", "npm package manager", "Verify npm is available in PATH", manualCommand = "node -v && npm -v"),
    SetupCheckItem("git", "Git CLI", "Needed for upstream updates and version checks", manualCommand = "pkg install -y git"),
    SetupCheckItem("tmux", "tmux multiplexer", "Dedicated background session management", manualCommand = "pkg install -y tmux"),
    SetupCheckItem("install_dir", "FreeLLMAPI installation", "Check existing directory (default ~/freellmapi)", manualCommand = "git clone https://github.com/tashfeenahmed/freellmapi ~/freellmapi"),
    SetupCheckItem("dependencies", "Installed dependencies", "Verify node_modules exists without reinstalling", manualCommand = "cd ~/freellmapi && npm install"),
    SetupCheckItem("scripts", "Startup commands", "Validate package.json scripts (dev / dev:lan)", manualCommand = "cd ~/freellmapi && node -e \"console.log(Object.keys(require('./package.json').scripts||{}).join(', '))\""),
    SetupCheckItem("connectivity", "Dashboard & API health", "Probe configured dashboard and API endpoints")
)

data class UpstreamUpdateState(
    val isChecking: Boolean = false,
    val isUpdating: Boolean = false,
    val installedVersion: String? = null,
    val installedCommit: String? = null,
    val latestReleaseTag: String? = null,
    val latestCommitSha: String? = null,
    val changelogSummary: String? = null,
    val hasLocalModifications: Boolean? = null,
    val updateAvailable: Boolean = false,
    val lastCheckedEpochMs: Long? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val recoveryHint: String? = null
)

data class DiagnosticEntry(
    val timestampMs: Long,
    val level: String, // INFO, WARN, ERROR
    val operation: String,
    val message: String,
    val exitCode: Int? = null,
    val repeatCount: Int = 1
)
