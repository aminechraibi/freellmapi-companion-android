package com.aminechraibi.freellmapicompanion.domain

import com.aminechraibi.freellmapicompanion.data.logs.DiagnosticLogger
import com.aminechraibi.freellmapicompanion.data.model.AppSettings
import com.aminechraibi.freellmapicompanion.data.model.CheckItemStatus
import com.aminechraibi.freellmapicompanion.data.model.CorrectiveAction
import com.aminechraibi.freellmapicompanion.data.model.EndpointHealth
import com.aminechraibi.freellmapicompanion.data.model.EndpointStatus
import com.aminechraibi.freellmapicompanion.data.model.NetworkMode
import com.aminechraibi.freellmapicompanion.data.model.ServerSnapshot
import com.aminechraibi.freellmapicompanion.data.model.ServerState
import com.aminechraibi.freellmapicompanion.data.model.SetupCheckItem
import com.aminechraibi.freellmapicompanion.data.model.SetupWizardState
import com.aminechraibi.freellmapicompanion.data.model.UpstreamUpdateState
import com.aminechraibi.freellmapicompanion.data.model.defaultSetupItems
import com.aminechraibi.freellmapicompanion.network.GatewayHttpClient
import com.aminechraibi.freellmapicompanion.termux.CommandValidator
import com.aminechraibi.freellmapicompanion.termux.TermuxGateway
import com.aminechraibi.freellmapicompanion.termux.TermuxScripts
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

class BackgroundRestrictedException(message: String) : IllegalStateException(message)
class StartCancelledException(message: String) : IllegalStateException(message)

/**
 * Single source of truth coordinating Termux commands, HTTP health probes,
 * explicit lifecycle state machine transitions, concurrency serialization,
 * setup validation, and upstream update management.
 */
class ServerRepository(
    private val termux: TermuxGateway,
    private val httpClient: GatewayHttpClient,
    private val logger: DiagnosticLogger?,
    private val localIpProvider: () -> String?,
    private val onSnapshotChanged: suspend (ServerSnapshot) -> Unit = {},
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val delayFn: suspend (Long) -> Unit = { delay(it) }
) {
    private val actionMutex = Mutex()
    private val startCancelRequested = AtomicBoolean(false)

    /**
     * Requests cooperative cancellation of an active startup polling loop so a
     * subsequent Stop/Restart command can acquire the mutex and run promptly.
     */
    fun requestCancelActiveStart() {
        startCancelRequested.set(true)
    }

    private val _snapshot = MutableStateFlow(
        ServerSnapshot(localIpAddress = localIpProvider())
    )
    val snapshot: StateFlow<ServerSnapshot> = _snapshot.asStateFlow()

    private val _actionInFlight = MutableStateFlow(false)
    val actionInFlight: StateFlow<Boolean> = _actionInFlight.asStateFlow()

    private val _lastTmuxLogs = MutableStateFlow("")
    val lastTmuxLogs: StateFlow<String> = _lastTmuxLogs.asStateFlow()

    private val _isFetchingLogs = MutableStateFlow(false)
    val isFetchingLogs: StateFlow<Boolean> = _isFetchingLogs.asStateFlow()

    private val _setupState = MutableStateFlow(SetupWizardState())
    val setupState: StateFlow<SetupWizardState> = _setupState.asStateFlow()

    private val _updateState = MutableStateFlow(UpstreamUpdateState())
    val updateState: StateFlow<UpstreamUpdateState> = _updateState.asStateFlow()

    suspend fun updateLocalIp(ip: String?, settings: AppSettings) {
        val current = _snapshot.value
        val next = current.copy(
            localIpAddress = ip,
            dashboardPort = settings.dashboardPort,
            apiPort = settings.apiPort,
            networkMode = settings.networkMode
        )
        if (next != current) {
            emitSnapshot(next)
        }
    }

    suspend fun syncSettingsMetadata(settings: AppSettings) {
        val current = _snapshot.value
        emitSnapshot(
            current.copy(
                dashboardPort = settings.dashboardPort,
                apiPort = settings.apiPort,
                networkMode = settings.networkMode,
                localIpAddress = localIpProvider(),
                installedVersion = settings.lastDetectedVersion.takeIf { it.isNotBlank() } ?: current.installedVersion,
                installedCommit = settings.lastDetectedCommit.takeIf { it.isNotBlank() } ?: current.installedCommit
            )
        )
    }

    /**
     * Checks Termux availability, permissions, tmux session status, and real HTTP responses.
     * Never reports Running solely from tmux presence.
     */
    suspend fun refreshStatus(settings: AppSettings, waitForActive: Boolean = false): ServerSnapshot {
        if (waitForActive) {
            return actionMutex.withLock {
                _actionInFlight.value = true
                try {
                    performStatusCheck(settings, keepTransitionLabel = false)
                } finally {
                    _actionInFlight.value = false
                }
            }
        }
        if (!actionMutex.tryLock()) {
            return _snapshot.value
        }
        return try {
            _actionInFlight.value = true
            performStatusCheck(settings, keepTransitionLabel = false)
        } finally {
            _actionInFlight.value = false
            actionMutex.unlock()
        }
    }

    /**
     * Idempotent Start: verifies prerequisites, prevents duplicate sessions,
     * dispatches Termux RUN_COMMAND, and polls HTTP endpoints until Running or timeout.
     */
    suspend fun startServer(settings: AppSettings): Result<ServerSnapshot> {
        return actionMutex.withLock {
            _actionInFlight.value = true
            startCancelRequested.set(false)
            try {
                val blocker = checkPreconditions(settings)
                if (blocker != null) {
                    emitSnapshot(blocker)
                    return@withLock Result.failure(IllegalStateException(blocker.statusDetail ?: blocker.state.label))
                }

                val prevCheck = performStatusCheck(settings, keepTransitionLabel = false)
                if (prevCheck.state == ServerState.RUNNING) {
                    logger?.info("start", "Server is already running; duplicate start prevented.")
                    return@withLock Result.success(prevCheck)
                }

                if (startCancelRequested.get()) {
                    return@withLock Result.failure(StartCancelledException("Start cancelled before launch because a newer command was requested."))
                }

                emitSnapshot(
                    prevCheck.copy(
                        state = ServerState.STARTING,
                        dashboardPort = settings.dashboardPort,
                        apiPort = settings.apiPort,
                        networkMode = settings.networkMode,
                        localIpAddress = localIpProvider(),
                        statusDetail = "Launching FreeLLMAPI in tmux (${settings.tmuxSessionName})…",
                        correctiveAction = null,
                        backgroundRestricted = false
                    )
                )

                val script = TermuxScripts.buildStartScript(settings, settings.networkMode)
                    .getOrElse { err ->
                        val failed = failSnapshot(settings, ServerState.ERROR, err.message ?: "Invalid configuration", CorrectiveAction.OPEN_SETUP_WIZARD)
                        emitSnapshot(failed)
                        logger?.error("start", err.message ?: "Validation failed")
                        return@withLock Result.failure(err)
                    }

                val execResult = runShell(script, settings, timeoutMs = 15_000L)
                if (!execResult.isSuccess) {
                    val msg = when {
                        execResult.stdout.contains("ERR_NO_TMUX") -> "tmux is not installed in Termux."
                        execResult.stdout.contains("ERR_NO_DIR") -> "FreeLLMAPI directory (${settings.installDir}) not found."
                        execResult.stdout.contains("ERR_NO_PKG") -> "package.json not found in ${settings.installDir}."
                        execResult.stdout.contains("ERR_START_FAILED") -> "tmux session exited immediately after start. Check logs."
                        else -> execResult.combinedError ?: "Failed to start FreeLLMAPI."
                    }
                    val newState = when {
                        execResult.stdout.contains("ERR_NO_DIR") || execResult.stdout.contains("ERR_NO_PKG") -> ServerState.NOT_INSTALLED
                        else -> ServerState.ERROR
                    }
                    val action = when {
                        execResult.isBackgroundRestricted -> CorrectiveAction.OPEN_TERMUX
                        newState == ServerState.NOT_INSTALLED -> CorrectiveAction.OPEN_SETUP_WIZARD
                        else -> CorrectiveAction.VIEW_LOGS
                    }
                    val failed = failSnapshot(
                        settings = settings,
                        state = newState,
                        detail = msg,
                        action = action,
                        backgroundRestricted = execResult.isBackgroundRestricted
                    )
                    emitSnapshot(failed)
                    logger?.error("start", msg, execResult.exitCode)
                    val failure = if (execResult.isBackgroundRestricted) {
                        BackgroundRestrictedException(msg)
                    } else {
                        IllegalStateException(msg)
                    }
                    return@withLock Result.failure(failure)
                }

                logger?.info("start", "Start command dispatched (${execResult.stdout.trim()}). Verifying HTTP endpoints…")

                // Poll actual dashboard & API endpoints until Running, cancelled by Stop, or timeout
                val deadlineMs = clock() + (settings.startupTimeoutSeconds.coerceIn(10, 120) * 1000L)
                var latest = _snapshot.value
                while (clock() < deadlineMs) {
                    if (startCancelRequested.get()) {
                        logger?.info("start", "Startup polling interrupted because Stop/Restart was requested.")
                        return@withLock Result.failure(StartCancelledException("Start cancelled because Stop/Restart was requested."))
                    }
                    delayFn(1500L)
                    if (startCancelRequested.get()) {
                        logger?.info("start", "Startup polling interrupted because Stop/Restart was requested.")
                        return@withLock Result.failure(StartCancelledException("Start cancelled because Stop/Restart was requested."))
                    }
                    latest = performStatusCheck(settings, keepTransitionLabel = true)
                    if (latest.backgroundRestricted) {
                        val msg = latest.statusDetail ?: "Android blocked starting Termux in the background."
                        return@withLock Result.failure(BackgroundRestrictedException(msg))
                    }
                    if (latest.state == ServerState.RUNNING) {
                        logger?.info("start", "Server verified online on dashboard:${settings.dashboardPort} and api:${settings.apiPort}.")
                        return@withLock Result.success(latest)
                    }
                    if (latest.tmuxSessionAlive == false && !latest.dashboardHealth.isReachable && !latest.apiHealth.isReachable) {
                        val msg = "Server process exited during startup. Open logs for details."
                        val errSnap = failSnapshot(settings, ServerState.ERROR, msg, CorrectiveAction.VIEW_LOGS)
                        emitSnapshot(errSnap)
                        logger?.error("start", msg)
                        return@withLock Result.failure(IllegalStateException(msg))
                    }
                }

                // Timeout reached: report actual observed state, never fabricate Running
                val finalSnap = if (latest.dashboardHealth.isReachable || latest.apiHealth.isReachable) {
                    latest.copy(
                        state = ServerState.PARTIALLY_AVAILABLE,
                        statusDetail = "Startup timeout reached; only one endpoint responded.",
                        correctiveAction = CorrectiveAction.VIEW_LOGS
                    )
                } else {
                    latest.copy(
                        state = ServerState.ERROR,
                        statusDetail = "Server did not respond within ${settings.startupTimeoutSeconds}s. Check tmux logs.",
                        correctiveAction = CorrectiveAction.VIEW_LOGS
                    )
                }
                emitSnapshot(finalSnap)
                logger?.warn("start", finalSnap.statusDetail ?: "Startup timed out")
                Result.failure(IllegalStateException(finalSnap.statusDetail ?: "Startup timed out"))
            } finally {
                startCancelRequested.set(false)
                _actionInFlight.value = false
            }
        }
    }

    /**
     * Graceful Stop: interrupts any in-flight startup polling loop, then waits for
     * exclusive access and cleans up only child processes belonging to the managed tmux pane.
     */
    suspend fun stopServer(settings: AppSettings): Result<ServerSnapshot> {
        requestCancelActiveStart()
        return actionMutex.withLock {
            _actionInFlight.value = true
            try {
                performStopInternal(settings)
            } finally {
                _actionInFlight.value = false
            }
        }
    }

    /**
     * Always checks fresh server status before deciding whether to Start or Stop,
     * preventing stale widget toggles from issuing the wrong action.
     */
    suspend fun toggleServer(settings: AppSettings): Result<ServerSnapshot> {
        val fresh = refreshStatus(settings, waitForActive = true)
        return when {
            fresh.backgroundRestricted -> Result.failure(
                BackgroundRestrictedException(fresh.statusDetail ?: "Android blocked starting Termux in the background.")
            )
            fresh.state.isOnlineOrPartial -> stopServer(settings)
            fresh.state.isSetupBlocker -> Result.failure(
                IllegalStateException(fresh.statusDetail ?: fresh.state.label)
            )
            else -> startServer(settings)
        }
    }

    /**
     * Restart: waits until graceful shutdown completes before starting again.
     */
    suspend fun restartServer(settings: AppSettings): Result<ServerSnapshot> {
        requestCancelActiveStart()
        return actionMutex.withLock {
            _actionInFlight.value = true
            startCancelRequested.set(false)
            try {
                logger?.info("restart", "Restart requested: stopping server first…")
                val stopRes = performStopInternal(settings)
                if (stopRes.isFailure) {
                    return@withLock stopRes
                }
                delayFn(500L)
                val blocker = checkPreconditions(settings)
                if (blocker != null) {
                    emitSnapshot(blocker)
                    return@withLock Result.failure(IllegalStateException(blocker.statusDetail ?: blocker.state.label))
                }

                emitSnapshot(
                    _snapshot.value.copy(
                        state = ServerState.STARTING,
                        statusDetail = "Restarting FreeLLMAPI…",
                        correctiveAction = null,
                        backgroundRestricted = false
                    )
                )
                val startScript = TermuxScripts.buildStartScript(settings, settings.networkMode)
                    .getOrElse { return@withLock Result.failure(it) }
                val startExec = runShell(startScript, settings, timeoutMs = 15_000L)
                if (!startExec.isSuccess) {
                    val msg = startExec.combinedError ?: "Failed to start server after shutdown."
                    val action = if (startExec.isBackgroundRestricted) CorrectiveAction.OPEN_TERMUX else CorrectiveAction.VIEW_LOGS
                    val failed = failSnapshot(
                        settings = settings,
                        state = ServerState.ERROR,
                        detail = msg,
                        action = action,
                        backgroundRestricted = startExec.isBackgroundRestricted
                    )
                    emitSnapshot(failed)
                    logger?.error("restart", msg, startExec.exitCode)
                    val failure = if (startExec.isBackgroundRestricted) {
                        BackgroundRestrictedException(msg)
                    } else {
                        IllegalStateException(msg)
                    }
                    return@withLock Result.failure(failure)
                }

                val deadlineMs = clock() + (settings.startupTimeoutSeconds.coerceIn(10, 120) * 1000L)
                var latest = _snapshot.value
                while (clock() < deadlineMs) {
                    if (startCancelRequested.get()) {
                        return@withLock Result.failure(StartCancelledException("Restart polling cancelled by a newer command."))
                    }
                    delayFn(1500L)
                    latest = performStatusCheck(settings, keepTransitionLabel = true)
                    if (latest.backgroundRestricted) {
                        val msg = latest.statusDetail ?: "Android blocked starting Termux in the background."
                        return@withLock Result.failure(BackgroundRestrictedException(msg))
                    }
                    if (latest.state == ServerState.RUNNING) {
                        logger?.info("restart", "Server restarted and verified online.")
                        return@withLock Result.success(latest)
                    }
                    if (latest.tmuxSessionAlive == false && !latest.dashboardHealth.isReachable && !latest.apiHealth.isReachable) {
                        val msg = "Server process exited during restart. Open logs for details."
                        val errSnap = failSnapshot(settings, ServerState.ERROR, msg, CorrectiveAction.VIEW_LOGS)
                        emitSnapshot(errSnap)
                        logger?.error("restart", msg)
                        return@withLock Result.failure(IllegalStateException(msg))
                    }
                }
                val timedOut = latest.copy(
                    state = if (latest.dashboardHealth.isReachable || latest.apiHealth.isReachable) {
                        ServerState.PARTIALLY_AVAILABLE
                    } else {
                        ServerState.ERROR
                    },
                    statusDetail = "Restart timed out waiting for dashboard and API.",
                    correctiveAction = CorrectiveAction.VIEW_LOGS
                )
                emitSnapshot(timedOut)
                Result.failure(IllegalStateException(timedOut.statusDetail))
            } finally {
                startCancelRequested.set(false)
                _actionInFlight.value = false
            }
        }
    }

    /**
     * Restarts a running server to apply a new network mode while leaving app
     * and widget snapshots untouched until the restarted server is verified
     * online in the target mode.
     */
    suspend fun restartForNetworkMode(
        previousSettings: AppSettings,
        targetSettings: AppSettings,
        onVerified: suspend (ServerSnapshot) -> Unit = {}
    ): Result<ServerSnapshot> {
        requestCancelActiveStart()
        return actionMutex.withLock {
            _actionInFlight.value = true
            startCancelRequested.set(false)
            try {
                val blocker = checkPreconditions(targetSettings)
                if (blocker != null) {
                    val msg = blocker.statusDetail ?: blocker.state.label
                    logger?.warn("network_mode", msg)
                    return@withLock Result.failure(IllegalStateException(msg))
                }

                if (targetSettings.networkMode == NetworkMode.LAN && localIpProvider().isNullOrBlank()) {
                    val msg = "Connect to Wi-Fi before switching a running server to LAN access."
                    logger?.warn("network_mode", msg)
                    return@withLock Result.failure(IllegalStateException(msg))
                }

                val startScript = TermuxScripts.buildStartScript(targetSettings, targetSettings.networkMode)
                    .getOrElse { err ->
                        logger?.error("network_mode", err.message ?: "Invalid start command")
                        return@withLock Result.failure(err)
                    }

                logger?.info(
                    "network_mode",
                    "Restarting to switch from ${previousSettings.networkMode.label} to ${targetSettings.networkMode.label}…"
                )
                val stopRes = performStopInternal(previousSettings, emitUpdates = false)
                if (stopRes.isFailure) {
                    return@withLock stopRes
                }

                delayFn(500L)
                val postStopBlocker = checkPreconditions(targetSettings)
                if (postStopBlocker != null) {
                    val msg = postStopBlocker.statusDetail ?: postStopBlocker.state.label
                    logger?.warn("network_mode", msg)
                    return@withLock Result.failure(IllegalStateException(msg))
                }

                val startExec = runShell(startScript, targetSettings, timeoutMs = 15_000L)
                if (!startExec.isSuccess) {
                    val msg = startExec.combinedError ?: "Failed to start server in ${targetSettings.networkMode.label}."
                    logger?.error("network_mode", msg, startExec.exitCode)
                    val failure = if (startExec.isBackgroundRestricted) {
                        BackgroundRestrictedException(msg)
                    } else {
                        IllegalStateException(msg)
                    }
                    return@withLock Result.failure(failure)
                }

                val deadlineMs = clock() + (targetSettings.startupTimeoutSeconds.coerceIn(10, 120) * 1000L)
                var latest = _snapshot.value
                while (clock() < deadlineMs) {
                    if (startCancelRequested.get()) {
                        return@withLock Result.failure(
                            StartCancelledException("Network mode restart cancelled by a newer command.")
                        )
                    }
                    delayFn(1500L)
                    if (startCancelRequested.get()) {
                        return@withLock Result.failure(
                            StartCancelledException("Network mode restart cancelled by a newer command.")
                        )
                    }
                    latest = performStatusCheck(
                        settings = targetSettings,
                        keepTransitionLabel = true,
                        emitUpdates = false
                    )
                    if (latest.backgroundRestricted) {
                        val msg = latest.statusDetail ?: "Android blocked starting Termux in the background."
                        logger?.error("network_mode", msg)
                        return@withLock Result.failure(BackgroundRestrictedException(msg))
                    }
                    if (latest.state == ServerState.RUNNING) {
                        onVerified(latest)
                        emitSnapshot(latest)
                        logger?.info("network_mode", "Restart verified in ${targetSettings.networkMode.label}.")
                        return@withLock Result.success(latest)
                    }
                    if (latest.tmuxSessionAlive == false && !latest.dashboardHealth.isReachable && !latest.apiHealth.isReachable) {
                        val msg = "Server process exited during restart. Open logs for details."
                        logger?.error("network_mode", msg)
                        return@withLock Result.failure(IllegalStateException(msg))
                    }
                }

                val msg = if (latest.dashboardHealth.isReachable || latest.apiHealth.isReachable) {
                    "Restart timed out; only one endpoint responded in ${targetSettings.networkMode.label}."
                } else {
                    "Restart timed out waiting for dashboard and API in ${targetSettings.networkMode.label}."
                }
                logger?.warn("network_mode", msg)
                Result.failure(IllegalStateException(msg))
            } finally {
                startCancelRequested.set(false)
                _actionInFlight.value = false
            }
        }
    }

    suspend fun fetchRecentLogs(settings: AppSettings, lines: Int = 120): Result<String> {
        _isFetchingLogs.value = true
        return try {
            val blocker = checkPreconditions(settings)
            if (blocker != null) {
                return Result.failure(IllegalStateException(blocker.statusDetail ?: blocker.state.label))
            }
            val script = TermuxScripts.buildLogsScript(settings, lines)
                .getOrElse { return Result.failure(it) }
            val result = runShell(script, settings, timeoutMs = 10_000L)
            if (!result.isSuccess) {
                val msg = result.combinedError ?: "Unable to fetch tmux logs."
                logger?.warn("logs", msg, result.exitCode)
                return Result.failure(IllegalStateException(msg))
            }
            val output = result.stdout.trimEnd()
            _lastTmuxLogs.value = output.ifBlank { "No recent output in session '${settings.tmuxSessionName}'." }
            Result.success(_lastTmuxLogs.value)
        } finally {
            _isFetchingLogs.value = false
        }
    }

    suspend fun runSetupDiagnostics(settings: AppSettings) {
        _setupState.value = _setupState.value.copy(isRunningChecks = true)
        val items = defaultSetupItems().toMutableList()

        fun updateItem(id: String, status: CheckItemStatus, detail: String? = null) {
            val idx = items.indexOfFirst { it.id == id }
            if (idx >= 0) {
                items[idx] = items[idx].copy(status = status, detail = detail)
                _setupState.value = _setupState.value.copy(items = items.toList())
            }
        }

        // 1. Termux installed
        val installed = termux.isTermuxInstalled()
        updateItem(
            "termux_installed",
            if (installed) CheckItemStatus.PASSED else CheckItemStatus.FAILED,
            if (installed) "Termux detected (com.termux)" else "Install Termux from F-Droid or GitHub"
        )
        if (!installed) {
            _setupState.value = _setupState.value.copy(isRunningChecks = false)
            return
        }

        // 2. Permission
        val hasPerm = termux.hasRunCommandPermission()
        updateItem(
            "run_permission",
            if (hasPerm) CheckItemStatus.PASSED else CheckItemStatus.FAILED,
            if (hasPerm) "Permission granted" else "Tap 'Grant Permission' to allow RUN_COMMAND"
        )
        if (!hasPerm) {
            _setupState.value = _setupState.value.copy(isRunningChecks = false)
            return
        }

        // 3–10. Environment probe inside Termux
        val probeScript = TermuxScripts.buildEnvironmentProbeScript(settings).getOrNull()
        if (probeScript == null) {
            updateItem("install_dir", CheckItemStatus.FAILED, "Invalid install directory in Settings.")
            _setupState.value = _setupState.value.copy(isRunningChecks = false)
            return
        }

        val probeResult = runShell(probeScript, settings, timeoutMs = 15_000L)
        if (!probeResult.isSuccess) {
            val msg = probeResult.combinedError ?: "Could not execute check inside Termux."
            updateItem("external_apps", CheckItemStatus.FAILED, msg)
            logger?.warn("setup_check", msg, probeResult.exitCode)
            _setupState.value = _setupState.value.copy(isRunningChecks = false, externalAppsEnabled = false)
            return
        }

        val kv = TermuxScripts.parseKeyValueOutput(probeResult.stdout)
        val extApps = kv["EXT_APPS"] == "true"
        updateItem(
            "external_apps",
            if (extApps) CheckItemStatus.PASSED else CheckItemStatus.FAILED,
            if (extApps) "allow-external-apps=true confirmed" else "Add allow-external-apps=true in ~/.termux/termux.properties"
        )

        val nodeVer = kv["NODE_VER"].orEmpty()
        val nodeOk = nodeVer.startsWith("v")
        updateItem(
            "node",
            if (nodeOk) CheckItemStatus.PASSED else CheckItemStatus.FAILED,
            if (nodeOk) "Detected $nodeVer" else "Node.js not found"
        )

        val npmVer = kv["NPM_VER"].orEmpty()
        val npmOk = npmVer.isNotBlank() && npmVer != "MISSING"
        updateItem(
            "npm",
            if (npmOk) CheckItemStatus.PASSED else CheckItemStatus.FAILED,
            if (npmOk) "npm $npmVer" else "npm not found"
        )

        val gitVer = kv["GIT_VER"].orEmpty()
        val gitOk = gitVer.isNotBlank() && gitVer != "MISSING"
        updateItem(
            "git",
            if (gitOk) CheckItemStatus.PASSED else CheckItemStatus.WARNING,
            if (gitOk) gitVer else "Git missing (needed for upstream updates)"
        )

        val tmuxVer = kv["TMUX_VER"].orEmpty()
        val tmuxOk = tmuxVer.isNotBlank() && tmuxVer != "MISSING"
        updateItem(
            "tmux",
            if (tmuxOk) CheckItemStatus.PASSED else CheckItemStatus.FAILED,
            if (tmuxOk) tmuxVer else "tmux is required for managed background sessions"
        )

        val dirExists = kv["DIR_EXISTS"] == "true"
        val dirIsFile = kv["DIR_IS_FILE"] == "true"
        val pkgJsonExists = kv["PKG_JSON_EXISTS"] == "true"
        updateItem(
            "install_dir",
            when {
                dirExists && pkgJsonExists -> CheckItemStatus.PASSED
                dirExists && !pkgJsonExists -> CheckItemStatus.WARNING
                dirIsFile -> CheckItemStatus.FAILED
                else -> CheckItemStatus.FAILED
            },
            when {
                dirExists && pkgJsonExists -> "Found existing installation at ${settings.installDir} (preserved)"
                dirExists && !pkgJsonExists -> "Directory exists at ${settings.installDir}, but package.json is missing"
                dirIsFile -> "A file exists at ${settings.installDir}; refusing to overwrite"
                else -> "Not found at ${settings.installDir}"
            }
        )

        val depsExists = kv["DEPS_EXISTS"] == "true"
        updateItem(
            "dependencies",
            when {
                !dirExists || !pkgJsonExists -> CheckItemStatus.PENDING
                depsExists -> CheckItemStatus.PASSED
                else -> CheckItemStatus.FAILED
            },
            when {
                !dirExists -> "Waiting for installation"
                !pkgJsonExists -> "Requires valid package.json"
                depsExists -> "node_modules present (reusing existing install)"
                else -> "node_modules missing; tap 'Install Dependencies'"
            }
        )

        val scripts = kv["PKG_SCRIPTS"]
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            .orEmpty()
        val hasLocalCmd = settings.localStartCommand.removePrefix("npm run ").trim() in scripts || scripts.contains("dev")
        val hasLanCmd = settings.lanStartCommand.removePrefix("npm run ").trim() in scripts || scripts.contains("dev:lan")
        updateItem(
            "scripts",
            when {
                !dirExists || !pkgJsonExists -> CheckItemStatus.PENDING
                hasLocalCmd && hasLanCmd -> CheckItemStatus.PASSED
                hasLocalCmd -> CheckItemStatus.WARNING
                else -> CheckItemStatus.FAILED
            },
            when {
                !dirExists -> "Waiting for installation"
                !pkgJsonExists -> "Waiting for package.json"
                scripts.isEmpty() -> "Could not read scripts from package.json"
                else -> "Found: ${scripts.joinToString(", ")}"
            }
        )

        // 11. Connectivity
        val ip = localIpProvider()
        val host = if (settings.networkMode == NetworkMode.LAN && !ip.isNullOrBlank()) ip else "localhost"
        val dash = httpClient.checkDashboard(host, settings.dashboardPort)
        val api = httpClient.checkApi(host, settings.apiPort)
        val connStatus = when {
            dash.isReachable && api.isReachable -> CheckItemStatus.PASSED
            dash.isReachable || api.isReachable -> CheckItemStatus.WARNING
            else -> CheckItemStatus.PENDING
        }
        updateItem(
            "connectivity",
            connStatus,
            "Dashboard: ${dash.status.label} · API: ${api.status.label}"
        )

        val missingPkgs = buildList {
            if (!nodeOk || !npmOk) add("nodejs-lts")
            if (!gitOk) add("git")
            if (!tmuxOk) add("tmux")
        }

        _setupState.value = _setupState.value.copy(
            isRunningChecks = false,
            supportedScripts = scripts,
            externalAppsEnabled = extApps,
            missingTermuxPackages = missingPkgs
        )

        val ver = kv["PKG_VERSION"]?.takeIf { it.isNotBlank() }
        val commit = kv["GIT_COMMIT"]?.takeIf { it.isNotBlank() }
        if (ver != null || commit != null) {
            emitSnapshot(
                _snapshot.value.copy(
                    installedVersion = ver ?: _snapshot.value.installedVersion,
                    installedCommit = commit ?: _snapshot.value.installedCommit
                )
            )
        }
    }

    suspend fun installMissingTermuxPackages(
        settings: AppSettings,
        packages: List<String> = _setupState.value.missingTermuxPackages
    ): Result<String> {
        if (_setupState.value.isInstalling) {
            return Result.failure(IllegalStateException("Setup operation already running."))
        }
        val toInstall = packages.distinct().filter { it in TermuxScripts.ALLOWED_TERMUX_PACKAGES }
        if (toInstall.isEmpty()) {
            return Result.failure(IllegalArgumentException("No missing packages to install."))
        }
        _setupState.value = _setupState.value.copy(
            isInstalling = true,
            installStep = "Installing Termux packages: ${toInstall.joinToString(", ")}…",
            installProgressFraction = 0.35f,
            installError = null,
            installRestrictedFallback = false,
            installVerified = false,
            installOutput = "Running pkg update -y && pkg install -y ${toInstall.joinToString(" ")}…"
        )
        return try {
            val script = TermuxScripts.buildInstallPackagesScript(toInstall).getOrElse { err ->
                _setupState.value = _setupState.value.copy(isInstalling = false, installStep = null, installProgressFraction = null, installError = err.message)
                return Result.failure(err)
            }
            val res = runShell(script, settings, timeoutMs = 180_000L)
            if (res.isSuccess && res.stdout.contains("PKGS_OK")) {
                _setupState.value = _setupState.value.copy(
                    installStep = "Verifying installed packages…",
                    installProgressFraction = 0.85f,
                    installOutput = "Packages installed. Re-running checks…"
                )
                logger?.info("setup_install", "Installed Termux packages: ${toInstall.joinToString(", ")}")
                runSetupDiagnostics(settings)
                _setupState.value = _setupState.value.copy(
                    isInstalling = false,
                    installStep = null,
                    installProgressFraction = null,
                    installOutput = "Packages installed and verified."
                )
                Result.success(res.stdout)
            } else {
                val msg = if (res.isBackgroundRestricted) {
                    "Android blocked automatic execution in Termux. Run the manual command in Termux."
                } else {
                    res.combinedError ?: "Failed to install Termux packages."
                }
                _setupState.value = _setupState.value.copy(
                    isInstalling = false,
                    installStep = null,
                    installProgressFraction = null,
                    installError = msg,
                    installRestrictedFallback = res.isBackgroundRestricted,
                    installOutput = res.stdout.takeLast(500).ifBlank { null }
                )
                logger?.error("setup_install", msg, res.exitCode)
                Result.failure(if (res.isBackgroundRestricted) BackgroundRestrictedException(msg) else IllegalStateException(msg))
            }
        } finally {
            _setupState.value = _setupState.value.copy(isInstalling = false)
        }
    }

    suspend fun installDependencies(settings: AppSettings): Result<String> {
        if (_setupState.value.isInstalling) {
            return Result.failure(IllegalStateException("Setup operation already running."))
        }
        _setupState.value = _setupState.value.copy(
            isInstalling = true,
            installStep = "Installing npm dependencies (preserving existing data)…",
            installProgressFraction = 0.4f,
            installError = null,
            installRestrictedFallback = false,
            installVerified = false,
            installOutput = "Running npm install --no-audit --no-fund in ${settings.installDir}…"
        )
        return try {
            val script = TermuxScripts.buildInstallDependenciesScript(settings).getOrElse { err ->
                _setupState.value = _setupState.value.copy(isInstalling = false, installStep = null, installProgressFraction = null, installError = err.message)
                return Result.failure(err)
            }
            val res = runShell(script, settings, timeoutMs = 180_000L)
            if (res.isSuccess && res.stdout.contains("DEPS_OK")) {
                _setupState.value = _setupState.value.copy(
                    installStep = "Re-checking environment…",
                    installProgressFraction = 0.85f,
                    installOutput = "Dependencies installed. Verifying environment…"
                )
                logger?.info("setup_deps", "Installed npm dependencies in ${settings.installDir}")
                runSetupDiagnostics(settings)
                _setupState.value = _setupState.value.copy(
                    isInstalling = false,
                    installStep = null,
                    installProgressFraction = null,
                    installOutput = "Dependencies installed without overwriting existing files or configs."
                )
                Result.success(res.stdout)
            } else {
                val msg = when {
                    res.isBackgroundRestricted -> "Android blocked automatic execution in Termux. Run npm install manually in Termux."
                    res.stdout.contains("ERR_NO_DIR") -> "FreeLLMAPI directory (${settings.installDir}) not found."
                    res.stdout.contains("ERR_NO_PKG") -> "package.json not found in ${settings.installDir}."
                    res.stdout.contains("ERR_NO_NPM") -> "Install Node.js LTS first: pkg install -y nodejs-lts"
                    else -> res.combinedError ?: "npm install failed."
                }
                _setupState.value = _setupState.value.copy(
                    isInstalling = false,
                    installStep = null,
                    installProgressFraction = null,
                    installError = msg,
                    installRestrictedFallback = res.isBackgroundRestricted,
                    installOutput = res.stdout.takeLast(500).ifBlank { null }
                )
                logger?.error("setup_deps", msg, res.exitCode)
                Result.failure(if (res.isBackgroundRestricted) BackgroundRestrictedException(msg) else IllegalStateException(msg))
            }
        } finally {
            _setupState.value = _setupState.value.copy(isInstalling = false)
        }
    }

    /**
     * Guided, non-destructive installation of official upstream FreeLLMAPI:
     * 1) Installs missing Termux runtime packages (if any).
     * 2) Clones upstream repository (refuses to overwrite any existing path) & runs npm install.
     * 3) Re-runs full diagnostics to verify installation files and scripts.
     * 4) Starts the server and verifies real Dashboard & API connectivity before reporting success.
     */
    suspend fun installFreeLlmApi(settings: AppSettings): Result<String> {
        if (_setupState.value.isInstalling) {
            return Result.failure(IllegalStateException("Installation already running."))
        }
        _setupState.value = _setupState.value.copy(
            isInstalling = true,
            installError = null,
            installRestrictedFallback = false,
            installVerified = false,
            installStep = "Step 1/4: Checking prerequisites…",
            installProgressFraction = 0.15f,
            installOutput = "Preparing safe installation (existing files will never be overwritten)."
        )
        return try {
            val missingPkgs = _setupState.value.missingTermuxPackages
                .filter { it in TermuxScripts.ALLOWED_TERMUX_PACKAGES }
            if (missingPkgs.isNotEmpty()) {
                _setupState.value = _setupState.value.copy(
                    installStep = "Step 1/4: Installing ${missingPkgs.joinToString(", ")}…",
                    installProgressFraction = 0.25f,
                    installOutput = "Running pkg install -y ${missingPkgs.joinToString(" ")}…"
                )
                val pkgScript = TermuxScripts.buildInstallPackagesScript(missingPkgs).getOrElse { err ->
                    _setupState.value = _setupState.value.copy(isInstalling = false, installStep = null, installProgressFraction = null, installError = err.message)
                    return Result.failure(err)
                }
                val pkgRes = runShell(pkgScript, settings, timeoutMs = 180_000L)
                if (!pkgRes.isSuccess || !pkgRes.stdout.contains("PKGS_OK")) {
                    val msg = if (pkgRes.isBackgroundRestricted) {
                        "Android blocked automatic Termux execution. Complete setup manually in Termux."
                    } else {
                        pkgRes.combinedError ?: "Failed to install required Termux packages."
                    }
                    _setupState.value = _setupState.value.copy(
                        isInstalling = false,
                        installStep = null,
                        installProgressFraction = null,
                        installError = msg,
                        installRestrictedFallback = pkgRes.isBackgroundRestricted,
                        installOutput = pkgRes.stdout.takeLast(500).ifBlank { null }
                    )
                    logger?.error("install", msg, pkgRes.exitCode)
                    return Result.failure(if (pkgRes.isBackgroundRestricted) BackgroundRestrictedException(msg) else IllegalStateException(msg))
                }
            }

            _setupState.value = _setupState.value.copy(
                installStep = "Step 2/4: Cloning FreeLLMAPI & installing dependencies…",
                installProgressFraction = 0.50f,
                installOutput = "Cloning https://github.com/tashfeenahmed/freellmapi into ${settings.installDir} and running npm install…"
            )
            val script = TermuxScripts.buildInstallScript(settings).getOrElse { err ->
                _setupState.value = _setupState.value.copy(isInstalling = false, installStep = null, installProgressFraction = null, installError = err.message)
                return Result.failure(err)
            }
            val res = runShell(script, settings, timeoutMs = 180_000L)
            if (!res.isSuccess || !res.stdout.contains("INSTALL_OK")) {
                val msg = when {
                    res.isBackgroundRestricted -> "Android blocked automatic Termux execution. Run the manual clone & npm install commands in Termux."
                    res.stdout.contains("ALREADY_EXISTS") -> "Path ${settings.installDir} already exists; refusing to overwrite existing data, credentials, or configs."
                    res.stdout.contains("ERR_NO_GIT") -> "Install git first: pkg install -y git"
                    res.stdout.contains("ERR_NO_NPM") -> "Install Node.js LTS first: pkg install -y nodejs-lts"
                    else -> res.combinedError ?: "Installation failed."
                }
                _setupState.value = _setupState.value.copy(
                    isInstalling = false,
                    installStep = null,
                    installProgressFraction = null,
                    installError = msg,
                    installRestrictedFallback = res.isBackgroundRestricted,
                    installOutput = res.stdout.takeLast(500).ifBlank { null }
                )
                logger?.error("install", msg, res.exitCode)
                return Result.failure(if (res.isBackgroundRestricted) BackgroundRestrictedException(msg) else IllegalStateException(msg))
            }

            logger?.info("install", "Installed FreeLLMAPI at ${settings.installDir}; verifying files and connectivity…")
            _setupState.value = _setupState.value.copy(
                installStep = "Step 3/4: Verifying installed files & scripts…",
                installProgressFraction = 0.75f,
                installOutput = "Running environment checks…"
            )
            runSetupDiagnostics(settings)

            if (!_setupState.value.allCorePassed) {
                val msg = "Files installed, but some checks still need attention: ${_setupState.value.missingComponentLabels.joinToString(", ")}."
                _setupState.value = _setupState.value.copy(
                    isInstalling = false,
                    installStep = null,
                    installProgressFraction = null,
                    installError = msg
                )
                return Result.failure(IllegalStateException(msg))
            }

            _setupState.value = _setupState.value.copy(
                installStep = "Step 4/4: Starting server & verifying connectivity…",
                installProgressFraction = 0.90f,
                installOutput = "Launching FreeLLMAPI and probing Dashboard & API endpoints…"
            )
            val startRes = startServer(settings)
            runSetupDiagnostics(settings)
            return if (startRes.isSuccess) {
                _setupState.value = _setupState.value.copy(
                    isInstalling = false,
                    installStep = null,
                    installProgressFraction = 1.0f,
                    installVerified = true,
                    installError = null,
                    installOutput = "Installation and live Dashboard/API connectivity verified."
                )
                logger?.info("install", "FreeLLMAPI installation and server connectivity verified.")
                Result.success(res.stdout)
            } else {
                val err = startRes.exceptionOrNull()
                val msg = "FreeLLMAPI was installed, but server startup could not be verified yet: ${err?.message ?: "Check logs."}"
                _setupState.value = _setupState.value.copy(
                    isInstalling = false,
                    installStep = null,
                    installProgressFraction = null,
                    installVerified = false,
                    installRestrictedFallback = err is BackgroundRestrictedException,
                    installError = msg
                )
                logger?.warn("install", msg)
                Result.failure(err ?: IllegalStateException(msg))
            }
        } finally {
            _setupState.value = _setupState.value.copy(isInstalling = false)
        }
    }

    suspend fun checkForUpstreamUpdates(settings: AppSettings) {
        _updateState.value = _updateState.value.copy(isChecking = true, errorMessage = null, statusMessage = null)
        val gitRes = TermuxScripts.buildGitStatusScript(settings).getOrNull()?.let { script ->
            runShell(script, settings, timeoutMs = 20_000L)
        }
        val kv = if (gitRes != null && gitRes.isSuccess) TermuxScripts.parseKeyValueOutput(gitRes.stdout) else emptyMap()
        val localCommit = kv["COMMIT"]?.takeIf { it.isNotBlank() }
        val localVer = kv["PKG_VERSION"]?.takeIf { it.isNotBlank() }
        val dirtyCount = kv["DIRTY"]?.toIntOrNull()
        val behindCount = kv["BEHIND"]?.toIntOrNull() ?: 0

        val remote = httpClient.fetchUpstreamReleaseInfo().getOrNull()
        val hasUpdate = behindCount > 0 ||
            (!localCommit.isNullOrBlank() && !remote?.latestCommitSha.isNullOrBlank() && localCommit != remote?.latestCommitSha)

        _updateState.value = _updateState.value.copy(
            isChecking = false,
            installedVersion = localVer ?: _snapshot.value.installedVersion,
            installedCommit = localCommit ?: _snapshot.value.installedCommit,
            latestReleaseTag = remote?.latestTag,
            latestCommitSha = remote?.latestCommitSha ?: kv["REMOTE_COMMIT"]?.takeIf { it.isNotBlank() },
            changelogSummary = remote?.summary,
            hasLocalModifications = dirtyCount?.let { it > 0 },
            updateAvailable = hasUpdate,
            lastCheckedEpochMs = clock(),
            statusMessage = when {
                gitRes != null && gitRes.stdout.contains("NO_GIT") -> "Installation is not a Git repository; update manually."
                dirtyCount != null && dirtyCount > 0 -> "Local modifications detected ($dirtyCount file(s)). Resolve before updating."
                hasUpdate -> "An upstream update is available."
                localCommit != null -> "Already up to date ($localCommit)."
                remote?.latestCommitSha != null -> "Latest upstream commit: ${remote.latestCommitSha}."
                else -> "Could not compare versions. Check Termux and network access."
            }
        )
    }

    /**
     * Stops server first, refuses to discard local edits, runs ff-only pull,
     * and installs dependencies only when package files changed.
     */
    suspend fun applyUpstreamUpdate(settings: AppSettings): Result<Unit> {
        if (!actionMutex.tryLock()) {
            return Result.failure(IllegalStateException("Wait for the active server operation to finish."))
        }
        return try {
            _actionInFlight.value = true
            _updateState.value = _updateState.value.copy(
                isUpdating = true,
                errorMessage = null,
                recoveryHint = null,
                statusMessage = "Stopping server before update…"
            )
            val stopRes = performStopInternal(settings)
            if (stopRes.isFailure) {
                val msg = "Update aborted because the server could not be stopped safely."
                _updateState.value = _updateState.value.copy(
                    isUpdating = false,
                    errorMessage = msg,
                    recoveryHint = "Stop FreeLLMAPI in Termux before retrying the update."
                )
                return Result.failure(IllegalStateException(msg))
            }

            val script = TermuxScripts.buildSafeUpdateScript(settings)
                .getOrElse { return Result.failure(it) }
            val result = runShell(script, settings, timeoutMs = 120_000L)
            if (result.isSuccess && result.stdout.contains("UPDATE_DONE")) {
                val kv = TermuxScripts.parseKeyValueOutput(result.stdout)
                val newCommit = kv["COMMIT"]?.takeIf { it.isNotBlank() }
                _updateState.value = _updateState.value.copy(
                    isUpdating = false,
                    installedCommit = newCommit ?: _updateState.value.installedCommit,
                    updateAvailable = false,
                    statusMessage = "Updated safely${newCommit?.let { " to $it" } ?: ""}. You can start the server now."
                )
                logger?.info("update", "Upstream update succeeded (${newCommit ?: "ok"}). Server left stopped for review.")
                Result.success(Unit)
            } else {
                val errMsg = when {
                    result.stdout.contains("ERR_LOCAL_MODS") -> "Aborted: local modifications detected. No files were overwritten."
                    result.stdout.contains("ERR_NO_GIT") -> "Aborted: installation directory is not a Git repository."
                    else -> result.combinedError ?: "Update failed during git pull or npm install."
                }
                val hint = "Recovery: open Termux, run `cd ${settings.installDir} && git status`, and back up custom edits before retrying."
                _updateState.value = _updateState.value.copy(
                    isUpdating = false,
                    errorMessage = errMsg,
                    recoveryHint = hint
                )
                logger?.error("update", errMsg, result.exitCode)
                Result.failure(IllegalStateException(errMsg))
            }
        } finally {
            _actionInFlight.value = false
            actionMutex.unlock()
        }
    }

    private suspend fun performStopInternal(
        settings: AppSettings,
        emitUpdates: Boolean = true
    ): Result<ServerSnapshot> {
        val blocker = checkPreconditions(settings)
        if (blocker != null) {
            if (emitUpdates) emitSnapshot(blocker)
            return Result.failure(IllegalStateException(blocker.statusDetail ?: blocker.state.label))
        }

        if (emitUpdates) {
            emitSnapshot(
                _snapshot.value.copy(
                    state = ServerState.STOPPING,
                    statusDetail = "Sending graceful stop to tmux (${settings.tmuxSessionName})…",
                    correctiveAction = null
                )
            )
        }

        val script = TermuxScripts.buildStopScript(settings).getOrElse { err ->
            val failed = failSnapshot(settings, ServerState.ERROR, err.message ?: "Invalid configuration", CorrectiveAction.OPEN_SETUP_WIZARD)
            if (emitUpdates) emitSnapshot(failed)
            return Result.failure(err)
        }

        val execResult = runShell(script, settings, timeoutMs = 15_000L)
        if (!execResult.isSuccess) {
            val msg = execResult.combinedError ?: "Failed to stop FreeLLMAPI."
            val action = if (execResult.isBackgroundRestricted) CorrectiveAction.OPEN_TERMUX else CorrectiveAction.VIEW_LOGS
            val failed = failSnapshot(
                settings = settings,
                state = ServerState.ERROR,
                detail = msg,
                action = action,
                backgroundRestricted = execResult.isBackgroundRestricted
            )
            if (emitUpdates) emitSnapshot(failed)
            logger?.error("stop", msg, execResult.exitCode)
            val failure = if (execResult.isBackgroundRestricted) {
                BackgroundRestrictedException(msg)
            } else {
                IllegalStateException(msg)
            }
            return Result.failure(failure)
        }

        delayFn(300L)
        val after = performStatusCheck(settings, keepTransitionLabel = false, emitUpdates = emitUpdates)
        return if (after.state == ServerState.STOPPED || after.tmuxSessionAlive == false) {
            val detail = when {
                execResult.stdout.contains("STOPPED_GRACEFUL") -> "Stopped gracefully."
                execResult.stdout.contains("STOPPED_CLEANUP") -> "Stopped managed server processes."
                execResult.stdout.contains("ALREADY_STOPPED") -> "Server was already stopped."
                else -> "Stopped."
            }
            val finalSnap = after.copy(
                state = if (after.dashboardHealth.isReachable || after.apiHealth.isReachable) {
                    ServerState.PARTIALLY_AVAILABLE
                } else {
                    ServerState.STOPPED
                },
                statusDetail = detail,
                correctiveAction = null
            )
            if (emitUpdates) emitSnapshot(finalSnap)
            logger?.info("stop", detail)
            Result.success(finalSnap)
        } else {
            val msg = "Shutdown command finished, but endpoints still responded."
            val warnSnap = after.copy(
                state = ServerState.PARTIALLY_AVAILABLE,
                statusDetail = msg,
                correctiveAction = CorrectiveAction.OPEN_TERMUX
            )
            if (emitUpdates) emitSnapshot(warnSnap)
            logger?.warn("stop", msg)
            Result.failure(IllegalStateException(msg))
        }
    }

    private suspend fun performStatusCheck(
        settings: AppSettings,
        keepTransitionLabel: Boolean,
        emitUpdates: Boolean = true
    ): ServerSnapshot {
        val now = clock()
        val ip = localIpProvider()
        val probeHost = if (settings.networkMode == NetworkMode.LAN && !ip.isNullOrBlank()) ip else "localhost"

        if (!keepTransitionLabel && emitUpdates) {
            emitSnapshot(
                _snapshot.value.copy(
                    state = ServerState.CHECKING,
                    localIpAddress = ip,
                    dashboardPort = settings.dashboardPort,
                    apiPort = settings.apiPort,
                    networkMode = settings.networkMode
                )
            )
        }

        val termuxInstalled = termux.isTermuxInstalled()
        val hasPerm = termuxInstalled && termux.hasRunCommandPermission()

        // Probe HTTP endpoints regardless of Termux status so we detect running services accurately
        val dashboardHealth = httpClient.checkDashboard(probeHost, settings.dashboardPort)
        val apiHealth = httpClient.checkApi(probeHost, settings.apiPort)

        var tmuxAlive: Boolean? = null
        var dirExists: Boolean? = null
        var uptimeText: String? = null
        var version: String? = _snapshot.value.installedVersion
        var commit: String? = _snapshot.value.installedCommit
        var termuxError: String? = null
        var backgroundRestricted = false

        if (termuxInstalled && hasPerm) {
            val probeScript = TermuxScripts.buildStatusProbeScript(settings).getOrNull()
            if (probeScript != null) {
                val res = runShell(probeScript, settings, timeoutMs = 10_000L)
                if (res.isSuccess) {
                    val kv = TermuxScripts.parseKeyValueOutput(res.stdout)
                    dirExists = kv["DIR_EXISTS"]?.let { it == "true" }
                    tmuxAlive = kv["SESSION_ALIVE"]?.let { it == "true" }
                    uptimeText = TermuxScripts.formatUptime(
                        kv["SESSION_CREATED"]?.toLongOrNull(),
                        kv["NOW_EPOCH"]?.toLongOrNull()
                    )
                    kv["PKG_VERSION"]?.takeIf { it.isNotBlank() }?.let { version = it }
                    kv["GIT_COMMIT"]?.takeIf { it.isNotBlank() }?.let { commit = it }
                } else {
                    termuxError = res.combinedError
                    backgroundRestricted = res.isBackgroundRestricted
                }
            }
        }

        // Verify actual LAN binding vs local-only exposure
        var lanBound = false
        var bindingWarning: String? = null
        if (!ip.isNullOrBlank()) {
            if (settings.networkMode == NetworkMode.LAN) {
                lanBound = apiHealth.isReachable || dashboardHealth.isReachable
                if (!lanBound && tmuxAlive == true) {
                    val localDash = httpClient.checkDashboard("localhost", settings.dashboardPort)
                    val localApi = httpClient.checkApi("localhost", settings.apiPort)
                    if (localDash.isReachable || localApi.isReachable) {
                        bindingWarning = "Server is reachable on localhost only, not bound to LAN IP $ip."
                    }
                }
            } else if (apiHealth.isReachable || dashboardHealth.isReachable) {
                val lanApiProbe = httpClient.checkApi(ip, settings.apiPort)
                if (lanApiProbe.isReachable) {
                    lanBound = true
                    bindingWarning = "Warning: API is reachable on LAN IP $ip:${settings.apiPort} even though Local mode is selected."
                }
            }
        }

        val derivedState = deriveServerState(
            termuxInstalled = termuxInstalled,
            hasPermission = hasPerm,
            dirExists = dirExists,
            tmuxAlive = tmuxAlive,
            dashboardHealth = dashboardHealth,
            apiHealth = apiHealth,
            termuxError = termuxError,
            keepTransition = keepTransitionLabel
        )

        val (baseDetail, corrective) = describeState(
            state = derivedState,
            settings = settings,
            tmuxAlive = tmuxAlive,
            dashboardHealth = dashboardHealth,
            apiHealth = apiHealth,
            termuxError = termuxError,
            localIp = ip
        )
        val detail = bindingWarning ?: baseDetail

        val next = ServerSnapshot(
            state = derivedState,
            dashboardHealth = dashboardHealth,
            apiHealth = apiHealth,
            tmuxSessionAlive = tmuxAlive,
            localIpAddress = ip,
            dashboardPort = settings.dashboardPort,
            apiPort = settings.apiPort,
            networkMode = settings.networkMode,
            isLanBound = lanBound,
            uptimeText = if (tmuxAlive == true) uptimeText else null,
            installedVersion = version,
            installedCommit = commit,
            lastCheckedEpochMs = now,
            lastSuccessfulCheckEpochMs = if (termuxError == null) now else _snapshot.value.lastSuccessfulCheckEpochMs,
            statusDetail = detail,
            correctiveAction = if (bindingWarning != null && corrective == null) CorrectiveAction.OPEN_TERMUX else corrective,
            backgroundRestricted = backgroundRestricted
        )
        if (emitUpdates) {
            emitSnapshot(next)
        }
        return next
    }

    private fun checkPreconditions(settings: AppSettings): ServerSnapshot? {
        if (!termux.isTermuxInstalled()) {
            return failSnapshot(
                settings,
                ServerState.TERMUX_UNAVAILABLE,
                "Termux (com.termux) is not installed on this device.",
                CorrectiveAction.OPEN_SETUP_WIZARD
            )
        }
        if (!termux.hasRunCommandPermission()) {
            return failSnapshot(
                settings,
                ServerState.PERMISSION_REQUIRED,
                "Grant the RUN_COMMAND permission so the companion can control FreeLLMAPI.",
                CorrectiveAction.REQUEST_PERMISSION
            )
        }
        return null
    }

    private fun failSnapshot(
        settings: AppSettings,
        state: ServerState,
        detail: String,
        action: CorrectiveAction?,
        backgroundRestricted: Boolean = false
    ): ServerSnapshot {
        return _snapshot.value.copy(
            state = state,
            dashboardPort = settings.dashboardPort,
            apiPort = settings.apiPort,
            networkMode = settings.networkMode,
            localIpAddress = localIpProvider(),
            lastCheckedEpochMs = clock(),
            statusDetail = detail,
            correctiveAction = action,
            backgroundRestricted = backgroundRestricted
        )
    }

    private suspend fun runShell(
        script: String,
        settings: AppSettings,
        timeoutMs: Long
    ) = termux.execute(
        executablePath = TermuxGateway.TERMUX_SH_PATH,
        arguments = arrayOf("-c", script),
        workingDirectory = CommandValidator.resolveToTermuxAbsolutePath(
            if (CommandValidator.validateInstallDir(settings.installDir).isSuccess) settings.installDir else "~",
            if (CommandValidator.validateTermuxHomePath(settings.termuxHomePath).isSuccess) settings.termuxHomePath else "/data/data/com.termux/files/home"
        ),
        background = true,
        timeoutMs = timeoutMs
    )

    private suspend fun emitSnapshot(next: ServerSnapshot) {
        _snapshot.value = next
        onSnapshotChanged(next)
    }

    companion object {
        fun deriveServerState(
            termuxInstalled: Boolean,
            hasPermission: Boolean,
            dirExists: Boolean?,
            tmuxAlive: Boolean?,
            dashboardHealth: EndpointHealth,
            apiHealth: EndpointHealth,
            termuxError: String?,
            keepTransition: Boolean = false
        ): ServerState {
            val dashUp = dashboardHealth.isReachable
            val apiUp = apiHealth.isReachable

            // Both endpoints responding => Running (even if auth required or provider warning, noted in detail)
            if (dashUp && apiUp) {
                return if (apiHealth.status == EndpointStatus.PROVIDER_ERROR) {
                    ServerState.PARTIALLY_AVAILABLE
                } else {
                    ServerState.RUNNING
                }
            }
            if (dashUp xor apiUp) return ServerState.PARTIALLY_AVAILABLE

            if (!termuxInstalled) return ServerState.TERMUX_UNAVAILABLE
            if (!hasPermission) return ServerState.PERMISSION_REQUIRED
            if (dirExists == false) return ServerState.NOT_INSTALLED
            if (termuxError != null) return ServerState.ERROR

            if (keepTransition) return ServerState.STARTING

            // Stale tmux session: process alive in tmux, but neither HTTP port responds
            if (tmuxAlive == true) return ServerState.PARTIALLY_AVAILABLE

            return ServerState.STOPPED
        }

        private fun describeState(
            state: ServerState,
            settings: AppSettings,
            tmuxAlive: Boolean?,
            dashboardHealth: EndpointHealth,
            apiHealth: EndpointHealth,
            termuxError: String?,
            localIp: String?
        ): Pair<String?, CorrectiveAction?> {
            return when (state) {
                ServerState.RUNNING -> when (apiHealth.status) {
                    EndpointStatus.AUTH_REQUIRED ->
                        "API is online and requires authentication (HTTP ${apiHealth.httpCode})." to null
                    else -> null to null
                }
                ServerState.PARTIALLY_AVAILABLE -> when {
                    apiHealth.status == EndpointStatus.PROVIDER_ERROR ->
                        "API reachable, but provider returned HTTP ${apiHealth.httpCode}." to CorrectiveAction.VIEW_LOGS
                    tmuxAlive == true && !dashboardHealth.isReachable && !apiHealth.isReachable ->
                        "tmux session '${settings.tmuxSessionName}' is running, but HTTP ports are unreachable (stale or still booting)." to CorrectiveAction.VIEW_LOGS
                    dashboardHealth.isReachable && !apiHealth.isReachable ->
                        "Dashboard is online, but API port ${settings.apiPort} is unreachable." to CorrectiveAction.VIEW_LOGS
                    !dashboardHealth.isReachable && apiHealth.isReachable ->
                        "API is online, but dashboard port ${settings.dashboardPort} is unreachable." to CorrectiveAction.VIEW_LOGS
                    else -> "Service partially available." to CorrectiveAction.RETRY_CHECK
                }
                ServerState.TERMUX_UNAVAILABLE ->
                    "Install Termux to manage FreeLLMAPI on this device." to CorrectiveAction.OPEN_SETUP_WIZARD
                ServerState.PERMISSION_REQUIRED ->
                    "Grant Termux RUN_COMMAND permission to inspect and control the server." to CorrectiveAction.REQUEST_PERMISSION
                ServerState.NOT_INSTALLED ->
                    "FreeLLMAPI was not found at ${settings.installDir}." to CorrectiveAction.OPEN_SETUP_WIZARD
                ServerState.ERROR ->
                    (termuxError ?: "Unable to query Termux. Ensure allow-external-apps=true.") to CorrectiveAction.OPEN_SETUP_WIZARD
                ServerState.STOPPED ->
                    if (settings.networkMode == NetworkMode.LAN && localIp.isNullOrBlank()) {
                        "No Wi-Fi / LAN IP detected. Connect to Wi-Fi or switch to Local mode." to CorrectiveAction.CHECK_NETWORK
                    } else {
                        null to null
                    }
                else -> null to null
            }
        }
    }
}
