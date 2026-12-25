package com.aminechraibi.freellmapicompanion

import com.aminechraibi.freellmapicompanion.data.model.AppSettings
import com.aminechraibi.freellmapicompanion.data.model.EndpointHealth
import com.aminechraibi.freellmapicompanion.data.model.EndpointStatus
import com.aminechraibi.freellmapicompanion.data.model.NetworkMode
import com.aminechraibi.freellmapicompanion.data.model.ServerState
import com.aminechraibi.freellmapicompanion.domain.BackgroundRestrictedException
import com.aminechraibi.freellmapicompanion.domain.ServerRepository
import com.aminechraibi.freellmapicompanion.domain.StartCancelledException
import com.aminechraibi.freellmapicompanion.network.GatewayHttpClient
import com.aminechraibi.freellmapicompanion.network.UpstreamReleaseInfo
import com.aminechraibi.freellmapicompanion.termux.RealTermuxGateway
import com.aminechraibi.freellmapicompanion.termux.TermuxCommandResult
import com.aminechraibi.freellmapicompanion.termux.TermuxGateway
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeTermuxGateway : TermuxGateway {
    var installed = true
    var permitted = true
    var executedScripts = mutableListOf<String>()
    var handler: suspend (String) -> TermuxCommandResult = { TermuxCommandResult(stdout = "OK", exitCode = 0) }

    override fun isTermuxInstalled(): Boolean = installed
    override fun hasRunCommandPermission(): Boolean = permitted
    override fun openTermuxApp(): Boolean = installed
    override suspend fun execute(
        executablePath: String,
        arguments: Array<String>,
        workingDirectory: String?,
        background: Boolean,
        timeoutMs: Long
    ): TermuxCommandResult {
        val script = arguments.lastOrNull().orEmpty()
        executedScripts.add(script)
        return handler(script)
    }
}

private class FakeHttpClient : GatewayHttpClient {
    var dashboard: EndpointHealth = EndpointHealth(EndpointStatus.OFFLINE, message = "refused")
    var api: EndpointHealth = EndpointHealth(EndpointStatus.OFFLINE, message = "refused")
    var releaseInfo: Result<UpstreamReleaseInfo> = Result.success(UpstreamReleaseInfo("v2.0.0", "abc1234", "Notes"))

    override suspend fun checkDashboard(host: String, port: Int): EndpointHealth = dashboard
    override suspend fun checkApi(host: String, port: Int): EndpointHealth = api
    override suspend fun fetchUpstreamReleaseInfo(): Result<UpstreamReleaseInfo> = releaseInfo
}

class ServerRepositoryTest {

    private val defaultSettings = AppSettings(startupTimeoutSeconds = 10)

    @Test
    fun `missing termux reports TERMUX_UNAVAILABLE`() = runTest {
        val termux = FakeTermuxGateway().apply { installed = false }
        val http = FakeHttpClient()
        val repo = ServerRepository(termux, http, null, { "192.168.1.42" }, delayFn = {})

        val snap = repo.refreshStatus(defaultSettings)
        assertEquals(ServerState.TERMUX_UNAVAILABLE, snap.state)
    }

    @Test
    fun `missing permission reports PERMISSION_REQUIRED`() = runTest {
        val termux = FakeTermuxGateway().apply { permitted = false }
        val http = FakeHttpClient()
        val repo = ServerRepository(termux, http, null, { "192.168.1.42" }, delayFn = {})

        val snap = repo.refreshStatus(defaultSettings)
        assertEquals(ServerState.PERMISSION_REQUIRED, snap.state)
    }

    @Test
    fun `missing install dir reports NOT_INSTALLED`() = runTest {
        val termux = FakeTermuxGateway().apply {
            handler = { TermuxCommandResult(stdout = "DIR_EXISTS=false\nTMUX_INSTALLED=true\nSESSION_ALIVE=false", exitCode = 0) }
        }
        val http = FakeHttpClient()
        val repo = ServerRepository(termux, http, null, { "192.168.1.42" }, delayFn = {})

        val snap = repo.refreshStatus(defaultSettings)
        assertEquals(ServerState.NOT_INSTALLED, snap.state)
    }

    @Test
    fun `stale tmux session without HTTP reports PARTIALLY_AVAILABLE`() = runTest {
        val termux = FakeTermuxGateway().apply {
            handler = { TermuxCommandResult(stdout = "DIR_EXISTS=true\nTMUX_INSTALLED=true\nSESSION_ALIVE=true", exitCode = 0) }
        }
        val http = FakeHttpClient() // both offline
        val repo = ServerRepository(termux, http, null, { null }, delayFn = {})

        val snap = repo.refreshStatus(defaultSettings)
        assertEquals(ServerState.PARTIALLY_AVAILABLE, snap.state)
        assertTrue(snap.statusDetail.orEmpty().contains("stale", ignoreCase = true))
    }

    @Test
    fun `duplicate start is prevented when already running`() = runTest {
        val termux = FakeTermuxGateway().apply {
            handler = { TermuxCommandResult(stdout = "DIR_EXISTS=true\nTMUX_INSTALLED=true\nSESSION_ALIVE=true", exitCode = 0) }
        }
        val http = FakeHttpClient().apply {
            dashboard = EndpointHealth(EndpointStatus.ONLINE, httpCode = 200, latencyMs = 12)
            api = EndpointHealth(EndpointStatus.ONLINE, httpCode = 200, latencyMs = 15)
        }
        val repo = ServerRepository(termux, http, null, { null }, delayFn = {})

        val result = repo.startServer(defaultSettings)
        assertTrue(result.isSuccess)
        assertEquals(ServerState.RUNNING, result.getOrNull()?.state)
        assertFalse(termux.executedScripts.any { it.contains("tmux new-session") })
    }

    @Test
    fun `auth required 401 keeps server running with distinct api health`() = runTest {
        val termux = FakeTermuxGateway().apply {
            handler = { TermuxCommandResult(stdout = "DIR_EXISTS=true\nTMUX_INSTALLED=true\nSESSION_ALIVE=true", exitCode = 0) }
        }
        val http = FakeHttpClient().apply {
            dashboard = EndpointHealth(EndpointStatus.ONLINE, httpCode = 200, latencyMs = 8)
            api = EndpointHealth(EndpointStatus.AUTH_REQUIRED, httpCode = 401, latencyMs = 11)
        }
        val repo = ServerRepository(termux, http, null, { null }, delayFn = {})

        val snap = repo.refreshStatus(defaultSettings)
        assertEquals(ServerState.RUNNING, snap.state)
        assertEquals(EndpointStatus.AUTH_REQUIRED, snap.apiHealth.status)
    }

    @Test
    fun `restart stops server before starting again`() = runTest {
        var fakeTime = 0L
        var running = true
        val sequence = mutableListOf<String>()
        val http = FakeHttpClient().apply {
            dashboard = EndpointHealth(EndpointStatus.ONLINE, 200, 5)
            api = EndpointHealth(EndpointStatus.ONLINE, 200, 5)
        }
        val termux = FakeTermuxGateway().apply {
            handler = { script ->
                when {
                    script.contains("send-keys") -> {
                        sequence.add("stop")
                        running = false
                        http.dashboard = EndpointHealth(EndpointStatus.OFFLINE)
                        http.api = EndpointHealth(EndpointStatus.OFFLINE)
                        TermuxCommandResult(stdout = "STOPPED_GRACEFUL", exitCode = 0)
                    }
                    script.contains("tmux new-session") -> {
                        sequence.add("start")
                        running = true
                        http.dashboard = EndpointHealth(EndpointStatus.ONLINE, 200, 5)
                        http.api = EndpointHealth(EndpointStatus.ONLINE, 200, 5)
                        TermuxCommandResult(stdout = "STARTED", exitCode = 0)
                    }
                    else -> TermuxCommandResult(
                        stdout = "DIR_EXISTS=true\nTMUX_INSTALLED=true\nSESSION_ALIVE=$running",
                        exitCode = 0
                    )
                }
            }
        }
        val repo = ServerRepository(
            termux = termux,
            httpClient = http,
            logger = null,
            localIpProvider = { null },
            clock = { fakeTime += 500L; fakeTime },
            delayFn = {}
        )

        val result = repo.restartServer(defaultSettings)
        assertTrue(result.isSuccess)
        assertEquals(listOf("stop", "start"), sequence)
    }

    @Test
    fun `command timeout surfaces error state without claiming success`() = runTest {
        val termux = FakeTermuxGateway().apply {
            handler = { TermuxCommandResult(timedOut = true, rawErrorCode = 1004, hasInternalError = true, errorMessage = "Timed out") }
        }
        val http = FakeHttpClient()
        val repo = ServerRepository(termux, http, null, { null }, delayFn = {})

        val snap = repo.refreshStatus(defaultSettings)
        assertEquals(ServerState.ERROR, snap.state)
    }

    @Test
    fun `upstream update aborts cleanly when local modifications exist`() = runTest {
        val termux = FakeTermuxGateway().apply {
            handler = { script ->
                when {
                    script.contains("send-keys") -> TermuxCommandResult(stdout = "ALREADY_STOPPED", exitCode = 0)
                    script.contains("status --porcelain") -> TermuxCommandResult(stdout = "ERR_LOCAL_MODS", exitCode = 3)
                    else -> TermuxCommandResult(stdout = "DIR_EXISTS=true\nTMUX_INSTALLED=true\nSESSION_ALIVE=false", exitCode = 0)
                }
            }
        }
        val http = FakeHttpClient()
        val repo = ServerRepository(termux, http, null, { null }, delayFn = {})

        val res = repo.applyUpstreamUpdate(defaultSettings)
        assertTrue(res.isFailure)
        assertTrue(repo.updateState.value.recoveryHint.orEmpty().contains("git status"))
    }

    @Test
    fun `network IP change updates LAN URLs without hardcoding`() = runTest {
        var ip = "192.168.10.20"
        val repo = ServerRepository(FakeTermuxGateway(), FakeHttpClient(), null, { ip }, delayFn = {})
        val lanSettings = defaultSettings.copy(networkMode = NetworkMode.LAN, lanExposureConsented = true)

        ip = "10.0.0.55"
        repo.updateLocalIp(ip, lanSettings)
        assertEquals("http://10.0.0.55:3001/v1", repo.snapshot.value.activeApiUrl)
    }

    @Test
    fun `concurrent start calls are serialized`() = runTest {
        var startedCount = 0
        val termux = FakeTermuxGateway().apply {
            handler = { script ->
                if (script.contains("tmux new-session")) {
                    startedCount++
                    TermuxCommandResult(stdout = "STARTED", exitCode = 0)
                } else {
                    TermuxCommandResult(stdout = "DIR_EXISTS=true\nTMUX_INSTALLED=true\nSESSION_ALIVE=true", exitCode = 0)
                }
            }
        }
        val http = FakeHttpClient().apply {
            dashboard = EndpointHealth(EndpointStatus.ONLINE, 200, 5)
            api = EndpointHealth(EndpointStatus.ONLINE, 200, 5)
        }
        val repo = ServerRepository(termux, http, null, { null }, delayFn = {})

        val first = async { repo.startServer(defaultSettings) }
        val second = async { repo.startServer(defaultSettings) }
        first.await()
        second.await()
        assertEquals(0, startedCount)
    }

    @Test
    fun `toggleServer refreshes status before acting and stops when actually running`() = runTest {
        var alive = true
        val sequence = mutableListOf<String>()
        val http = FakeHttpClient().apply {
            dashboard = EndpointHealth(EndpointStatus.ONLINE, 200, 10)
            api = EndpointHealth(EndpointStatus.ONLINE, 200, 10)
        }
        val termux = FakeTermuxGateway().apply {
            handler = { script ->
                when {
                    script.contains("send-keys") -> {
                        sequence.add("stop")
                        alive = false
                        http.dashboard = EndpointHealth(EndpointStatus.OFFLINE)
                        http.api = EndpointHealth(EndpointStatus.OFFLINE)
                        TermuxCommandResult(stdout = "STOPPED_GRACEFUL", exitCode = 0)
                    }
                    script.contains("tmux new-session") -> {
                        sequence.add("start")
                        alive = true
                        TermuxCommandResult(stdout = "STARTED", exitCode = 0)
                    }
                    else -> {
                        sequence.add("probe")
                        TermuxCommandResult(stdout = "DIR_EXISTS=true\nTMUX_INSTALLED=true\nSESSION_ALIVE=$alive", exitCode = 0)
                    }
                }
            }
        }
        val repo = ServerRepository(termux, http, null, { null }, delayFn = {})

        // Initial snapshot is UNKNOWN (stale), yet server is actually RUNNING
        val res = repo.toggleServer(defaultSettings)
        assertTrue(res.isSuccess)
        assertEquals("probe", sequence.first())
        assertTrue(sequence.contains("stop"))
        assertFalse(sequence.contains("start"))
    }

    @Test
    fun `applyUpstreamUpdate aborts without running git pull if stop fails`() = runTest {
        var ranUpdateScript = false
        val termux = FakeTermuxGateway().apply {
            handler = { script ->
                when {
                    script.contains("send-keys") -> TermuxCommandResult(exitCode = 1, stderr = "cannot stop")
                    script.contains("pull --ff-only") -> {
                        ranUpdateScript = true
                        TermuxCommandResult(stdout = "UPDATE_DONE", exitCode = 0)
                    }
                    else -> TermuxCommandResult(stdout = "DIR_EXISTS=true\nTMUX_INSTALLED=true\nSESSION_ALIVE=true", exitCode = 0)
                }
            }
        }
        val repo = ServerRepository(termux, FakeHttpClient(), null, { null }, delayFn = {})
        val res = repo.applyUpstreamUpdate(defaultSettings)
        assertTrue(res.isFailure)
        assertFalse(ranUpdateScript)
    }

    @Test
    fun `local mode warns when API is unexpectedly reachable on LAN IP`() = runTest {
        val http = object : GatewayHttpClient {
            override suspend fun checkDashboard(host: String, port: Int) =
                EndpointHealth(EndpointStatus.ONLINE, 200, 5)
            override suspend fun checkApi(host: String, port: Int) =
                EndpointHealth(EndpointStatus.ONLINE, 200, 5)
            override suspend fun fetchUpstreamReleaseInfo() =
                Result.success(UpstreamReleaseInfo())
        }
        val termux = FakeTermuxGateway().apply {
            handler = { TermuxCommandResult(stdout = "DIR_EXISTS=true\nTMUX_INSTALLED=true\nSESSION_ALIVE=true", exitCode = 0) }
        }
        val repo = ServerRepository(termux, http, null, { "192.168.1.77" }, delayFn = {})
        val snap = repo.refreshStatus(defaultSettings.copy(networkMode = NetworkMode.LOCAL))

        assertTrue(snap.isLanBound)
        assertTrue(snap.statusDetail.orEmpty().contains("LAN IP", ignoreCase = true))
    }

    @Test
    fun `stopServer interrupts active startServer polling and completes STOPPED`() = runTest {
        var alive = false
        val startedPolling = CompletableDeferred<Unit>()
        val allowStopToResume = CompletableDeferred<Unit>()
        var fakeTime = 0L

        val http = FakeHttpClient() // offline during boot
        val termux = FakeTermuxGateway().apply {
            handler = { script ->
                when {
                    script.contains("tmux new-session") -> {
                        alive = true
                        TermuxCommandResult(stdout = "STARTED", exitCode = 0)
                    }
                    script.contains("send-keys") -> {
                        alive = false
                        TermuxCommandResult(stdout = "STOPPED_GRACEFUL", exitCode = 0)
                    }
                    else -> TermuxCommandResult(
                        stdout = "DIR_EXISTS=true\nTMUX_INSTALLED=true\nSESSION_ALIVE=$alive",
                        exitCode = 0
                    )
                }
            }
        }
        val repo = ServerRepository(
            termux = termux,
            httpClient = http,
            logger = null,
            localIpProvider = { null },
            clock = { fakeTime += 100L; fakeTime },
            delayFn = {
                if (!startedPolling.isCompleted) {
                    startedPolling.complete(Unit)
                    allowStopToResume.await()
                }
            }
        )

        val startDeferred = async { repo.startServer(defaultSettings) }
        startedPolling.await()

        val stopDeferred = async { repo.stopServer(defaultSettings) }
        allowStopToResume.complete(Unit)

        val startResult = startDeferred.await()
        val stopResult = stopDeferred.await()

        assertTrue(startResult.isFailure)
        assertTrue(startResult.exceptionOrNull() is StartCancelledException)
        assertTrue(stopResult.isSuccess)
        assertEquals(ServerState.STOPPED, stopResult.getOrNull()?.state)
    }

    @Test
    fun `background restricted dispatch returns BackgroundRestrictedException and flags snapshot`() = runTest {
        val termux = FakeTermuxGateway().apply {
            handler = { script ->
                if (script.contains("tmux new-session")) {
                    TermuxCommandResult(
                        rawErrorCode = RealTermuxGateway.ERR_BACKGROUND_RESTRICTED,
                        hasInternalError = true,
                        errorMessage = "Android blocked starting Termux in the background."
                    )
                } else {
                    TermuxCommandResult(stdout = "DIR_EXISTS=true\nTMUX_INSTALLED=true\nSESSION_ALIVE=false", exitCode = 0)
                }
            }
        }
        val repo = ServerRepository(termux, FakeHttpClient(), null, { null }, delayFn = {})

        val res = repo.startServer(defaultSettings)
        assertTrue(res.isFailure)
        assertTrue(res.exceptionOrNull() is BackgroundRestrictedException)
        assertTrue(repo.snapshot.value.backgroundRestricted)
    }

    @Test
    fun `restartForNetworkMode switches LOCAL to LAN and emits app and widget updates only after verification`() = runTest {
        var fakeTime = 0L
        var running = true
        val sequence = mutableListOf<String>()
        val emitted = mutableListOf<com.aminechraibi.freellmapicompanion.data.model.ServerSnapshot>()
        val http = FakeHttpClient().apply {
            dashboard = EndpointHealth(EndpointStatus.ONLINE, 200, 5)
            api = EndpointHealth(EndpointStatus.ONLINE, 200, 5)
        }
        val termux = FakeTermuxGateway().apply {
            handler = { script ->
                when {
                    script.contains("send-keys") -> {
                        sequence.add("stop")
                        running = false
                        http.dashboard = EndpointHealth(EndpointStatus.OFFLINE)
                        http.api = EndpointHealth(EndpointStatus.OFFLINE)
                        TermuxCommandResult(stdout = "STOPPED_GRACEFUL", exitCode = 0)
                    }
                    script.contains("tmux new-session") -> {
                        sequence.add(if (script.contains("dev:lan")) "start_lan" else "start_local")
                        running = true
                        http.dashboard = EndpointHealth(EndpointStatus.ONLINE, 200, 5)
                        http.api = EndpointHealth(EndpointStatus.ONLINE, 200, 5)
                        TermuxCommandResult(stdout = "STARTED", exitCode = 0)
                    }
                    else -> TermuxCommandResult(
                        stdout = "DIR_EXISTS=true\nTMUX_INSTALLED=true\nSESSION_ALIVE=$running",
                        exitCode = 0
                    )
                }
            }
        }
        val repo = ServerRepository(
            termux = termux,
            httpClient = http,
            logger = null,
            localIpProvider = { "192.168.1.50" },
            onSnapshotChanged = { emitted.add(it) },
            clock = { fakeTime += 500L; fakeTime },
            delayFn = {}
        )

        val initial = repo.refreshStatus(defaultSettings.copy(networkMode = NetworkMode.LOCAL))
        assertEquals(ServerState.RUNNING, initial.state)
        emitted.clear()

        val target = defaultSettings.copy(networkMode = NetworkMode.LAN, lanExposureConsented = true)
        val res = repo.restartForNetworkMode(
            previousSettings = defaultSettings,
            targetSettings = target,
            onVerified = { sequence.add("persist_settings") }
        )

        assertTrue(res.isSuccess)
        assertEquals(listOf("stop", "start_lan", "persist_settings"), sequence)
        // Only the final verified RUNNING snapshot in LAN mode should be emitted.
        assertEquals(1, emitted.size)
        assertEquals(ServerState.RUNNING, emitted.single().state)
        assertEquals(NetworkMode.LAN, emitted.single().networkMode)
        assertTrue(emitted.single().isLanBound)
    }

    @Test
    fun `restartForNetworkMode retains previous snapshot and skips persist when restart fails`() = runTest {
        var fakeTime = 0L
        var running = true
        var verifiedCalled = false
        val emitted = mutableListOf<com.aminechraibi.freellmapicompanion.data.model.ServerSnapshot>()
        val http = FakeHttpClient().apply {
            dashboard = EndpointHealth(EndpointStatus.ONLINE, 200, 5)
            api = EndpointHealth(EndpointStatus.ONLINE, 200, 5)
        }
        val termux = FakeTermuxGateway().apply {
            handler = { script ->
                when {
                    script.contains("send-keys") -> {
                        running = false
                        http.dashboard = EndpointHealth(EndpointStatus.OFFLINE)
                        http.api = EndpointHealth(EndpointStatus.OFFLINE)
                        TermuxCommandResult(stdout = "STOPPED_GRACEFUL", exitCode = 0)
                    }
                    script.contains("tmux new-session") -> {
                        TermuxCommandResult(exitCode = 1, stderr = "launch failed")
                    }
                    else -> TermuxCommandResult(
                        stdout = "DIR_EXISTS=true\nTMUX_INSTALLED=true\nSESSION_ALIVE=$running",
                        exitCode = 0
                    )
                }
            }
        }
        val repo = ServerRepository(
            termux = termux,
            httpClient = http,
            logger = null,
            localIpProvider = { "192.168.1.50" },
            onSnapshotChanged = { emitted.add(it) },
            clock = { fakeTime += 500L; fakeTime },
            delayFn = {}
        )

        val initial = repo.refreshStatus(defaultSettings.copy(networkMode = NetworkMode.LOCAL))
        assertEquals(ServerState.RUNNING, initial.state)
        emitted.clear()

        val target = defaultSettings.copy(networkMode = NetworkMode.LAN, lanExposureConsented = true)
        val res = repo.restartForNetworkMode(
            previousSettings = defaultSettings,
            targetSettings = target,
            onVerified = { verifiedCalled = true }
        )

        assertTrue(res.isFailure)
        assertFalse(verifiedCalled)
        assertTrue(emitted.isEmpty())
        assertEquals(ServerState.RUNNING, repo.snapshot.value.state)
        assertEquals(NetworkMode.LOCAL, repo.snapshot.value.networkMode)
    }

    @Test
    fun `restartForNetworkMode does not stop running server when switching to LAN without Wi-Fi IP`() = runTest {
        var stopCalled = false
        val termux = FakeTermuxGateway().apply {
            handler = { script ->
                if (script.contains("send-keys")) stopCalled = true
                TermuxCommandResult(stdout = "DIR_EXISTS=true\nTMUX_INSTALLED=true\nSESSION_ALIVE=true", exitCode = 0)
            }
        }
        val http = FakeHttpClient().apply {
            dashboard = EndpointHealth(EndpointStatus.ONLINE, 200, 5)
            api = EndpointHealth(EndpointStatus.ONLINE, 200, 5)
        }
        val repo = ServerRepository(termux, http, null, { null }, delayFn = {})
        repo.refreshStatus(defaultSettings.copy(networkMode = NetworkMode.LOCAL))

        val res = repo.restartForNetworkMode(
            previousSettings = defaultSettings,
            targetSettings = defaultSettings.copy(networkMode = NetworkMode.LAN, lanExposureConsented = true)
        )

        assertTrue(res.isFailure)
        assertFalse(stopCalled)
        assertEquals(NetworkMode.LOCAL, repo.snapshot.value.networkMode)
    }

    @Test
    fun `restartForNetworkMode switches LAN back to LOCAL using localStartCommand`() = runTest {
        var fakeTime = 0L
        var running = true
        val sequence = mutableListOf<String>()
        val emitted = mutableListOf<com.aminechraibi.freellmapicompanion.data.model.ServerSnapshot>()
        val lanSettings = defaultSettings.copy(networkMode = NetworkMode.LAN, lanExposureConsented = true)
        val localSettings = lanSettings.copy(networkMode = NetworkMode.LOCAL)
        val http = object : GatewayHttpClient {
            var localOnly = false
            override suspend fun checkDashboard(host: String, port: Int): EndpointHealth {
                if (!running) return EndpointHealth(EndpointStatus.OFFLINE)
                if (localOnly && host != "localhost") return EndpointHealth(EndpointStatus.OFFLINE)
                return EndpointHealth(EndpointStatus.ONLINE, 200, 5)
            }
            override suspend fun checkApi(host: String, port: Int): EndpointHealth {
                if (!running) return EndpointHealth(EndpointStatus.OFFLINE)
                if (localOnly && host != "localhost") return EndpointHealth(EndpointStatus.OFFLINE)
                return EndpointHealth(EndpointStatus.ONLINE, 200, 5)
            }
            override suspend fun fetchUpstreamReleaseInfo() = Result.success(UpstreamReleaseInfo())
        }
        val termux = FakeTermuxGateway().apply {
            handler = { script ->
                when {
                    script.contains("send-keys") -> {
                        sequence.add("stop")
                        running = false
                        TermuxCommandResult(stdout = "STOPPED_GRACEFUL", exitCode = 0)
                    }
                    script.contains("tmux new-session") -> {
                        sequence.add(if (script.contains("dev:lan")) "start_lan" else "start_local")
                        http.localOnly = !script.contains("dev:lan")
                        running = true
                        TermuxCommandResult(stdout = "STARTED", exitCode = 0)
                    }
                    else -> TermuxCommandResult(
                        stdout = "DIR_EXISTS=true\nTMUX_INSTALLED=true\nSESSION_ALIVE=$running",
                        exitCode = 0
                    )
                }
            }
        }
        val repo = ServerRepository(
            termux = termux,
            httpClient = http,
            logger = null,
            localIpProvider = { "192.168.1.50" },
            onSnapshotChanged = { emitted.add(it) },
            clock = { fakeTime += 500L; fakeTime },
            delayFn = {}
        )

        repo.refreshStatus(lanSettings)
        emitted.clear()

        val res = repo.restartForNetworkMode(
            previousSettings = lanSettings,
            targetSettings = localSettings,
            onVerified = { sequence.add("persist_local") }
        )

        assertTrue(res.isSuccess)
        assertEquals(listOf("stop", "start_local", "persist_local"), sequence)
        assertEquals(1, emitted.size)
        assertEquals(NetworkMode.LOCAL, emitted.single().networkMode)
        assertFalse(emitted.single().isLanBound)
    }
}
