package com.aminechraibi.freellmapicompanion

import android.Manifest
import android.app.Application
import android.content.Context
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import com.aminechraibi.freellmapicompanion.data.model.AppSettings
import com.aminechraibi.freellmapicompanion.data.model.EndpointHealth
import com.aminechraibi.freellmapicompanion.data.model.EndpointStatus
import com.aminechraibi.freellmapicompanion.data.model.ServerState
import com.aminechraibi.freellmapicompanion.domain.ServerRepository
import com.aminechraibi.freellmapicompanion.network.GatewayHttpClient
import com.aminechraibi.freellmapicompanion.network.UpstreamReleaseInfo
import com.aminechraibi.freellmapicompanion.termux.RealTermuxGateway
import com.aminechraibi.freellmapicompanion.termux.TermuxCommandResult
import com.aminechraibi.freellmapicompanion.termux.TermuxGateway
import com.aminechraibi.freellmapicompanion.widget.EnqueueOutcome
import com.aminechraibi.freellmapicompanion.widget.WidgetCommandQueue
import com.aminechraibi.freellmapicompanion.widget.WidgetCommandWorker
import com.aminechraibi.freellmapicompanion.widget.WidgetFallbackNotifier
import com.aminechraibi.freellmapicompanion.widget.WidgetStateStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WidgetCommandQueueAndFallbackTest {

    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WidgetFallbackNotifier.clearFallback(context)
        context.getSharedPreferences("test_widget_queue", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun `deduplicates identical consecutive and active commands`() {
        val queue = WidgetCommandQueue()
        assertTrue(queue.enqueue(WidgetCommandWorker.CMD_START) is EnqueueOutcome.Enqueued)
        assertTrue(queue.enqueue(WidgetCommandWorker.CMD_START) is EnqueueOutcome.Deduplicated)

        val first = queue.pollNext()
        assertEquals(WidgetCommandWorker.CMD_START, first?.command)

        // Matching currently active command with empty queue is deduplicated
        assertTrue(queue.enqueue(WidgetCommandWorker.CMD_START) is EnqueueOutcome.Deduplicated)

        queue.finishActive(WidgetCommandWorker.CMD_START)
        // Once finished, Start can be enqueued again
        assertTrue(queue.enqueue(WidgetCommandWorker.CMD_START) is EnqueueOutcome.Enqueued)
    }

    @Test
    fun `stop during active start is NEVER discarded and requests interrupt`() {
        val queue = WidgetCommandQueue()
        queue.enqueue(WidgetCommandWorker.CMD_START)
        queue.pollNext() // Start is now active

        val stopOutcome = queue.enqueue(WidgetCommandWorker.CMD_STOP)
        assertTrue(stopOutcome is EnqueueOutcome.Enqueued)
        assertTrue((stopOutcome as EnqueueOutcome.Enqueued).interruptActiveStart)

        // Subsequent Start after Stop is also preserved (Start -> Stop -> Start)
        val secondStart = queue.enqueue(WidgetCommandWorker.CMD_START)
        assertTrue(secondStart is EnqueueOutcome.Enqueued)
        assertFalse((secondStart as EnqueueOutcome.Enqueued).interruptActiveStart)

        // Duplicate trailing Start is deduplicated
        assertTrue(queue.enqueue(WidgetCommandWorker.CMD_START) is EnqueueOutcome.Deduplicated)

        assertEquals(
            listOf(WidgetCommandWorker.CMD_STOP, WidgetCommandWorker.CMD_START),
            queue.snapshotPending()
        )
    }

    @Test
    fun `queued start directly followed by stop is superseded by stop`() {
        val queue = WidgetCommandQueue()
        queue.enqueue(WidgetCommandWorker.CMD_START)
        queue.enqueue(WidgetCommandWorker.CMD_STOP)

        val polled = queue.pollNext()
        assertEquals(WidgetCommandWorker.CMD_STOP, polled?.command)
        assertEquals(listOf(WidgetCommandWorker.CMD_START), polled?.supersededCommands)
        assertTrue(queue.snapshotPending().isEmpty())
    }

    @Test
    fun `queue persists and reloads pending commands from SharedPreferences`() {
        val prefs = context.getSharedPreferences("test_widget_queue", Context.MODE_PRIVATE)
        val writer = WidgetCommandQueue(prefs)
        writer.enqueue(WidgetCommandWorker.CMD_REFRESH)
        writer.enqueue(WidgetCommandWorker.CMD_STOP)

        val reloaded = WidgetCommandQueue(prefs)
        assertEquals(
            listOf(WidgetCommandWorker.CMD_REFRESH, WidgetCommandWorker.CMD_STOP),
            reloaded.snapshotPending()
        )
    }

    @Test
    fun `executeCommand returns accurate success and failure outcomes`() = runTest {
        val settings = AppSettings(startupTimeoutSeconds = 10)
        val offlineHttp = object : GatewayHttpClient {
            override suspend fun checkDashboard(host: String, port: Int) = EndpointHealth(EndpointStatus.OFFLINE)
            override suspend fun checkApi(host: String, port: Int) = EndpointHealth(EndpointStatus.OFFLINE)
            override suspend fun fetchUpstreamReleaseInfo() = Result.success(UpstreamReleaseInfo())
        }

        // 1. Refresh returning STOPPED is a valid successful health check
        val stoppedTermux = object : TermuxGateway {
            override fun isTermuxInstalled() = true
            override fun hasRunCommandPermission() = true
            override fun openTermuxApp() = true
            override suspend fun execute(
                executablePath: String,
                arguments: Array<String>,
                workingDirectory: String?,
                background: Boolean,
                timeoutMs: Long
            ) = TermuxCommandResult(stdout = "DIR_EXISTS=true\nTMUX_INSTALLED=true\nSESSION_ALIVE=false", exitCode = 0)
        }
        val stoppedRepo = ServerRepository(stoppedTermux, offlineHttp, null, { null }, delayFn = {})
        val refreshOk = WidgetCommandWorker.executeCommand(stoppedRepo, settings, WidgetCommandWorker.CMD_REFRESH)
        assertTrue(refreshOk.succeeded)
        assertEquals(ServerState.STOPPED, refreshOk.state)

        // 2. Refresh when Termux is unavailable MUST report failure
        val missingTermux = object : TermuxGateway {
            override fun isTermuxInstalled() = false
            override fun hasRunCommandPermission() = false
            override fun openTermuxApp() = false
            override suspend fun execute(
                executablePath: String,
                arguments: Array<String>,
                workingDirectory: String?,
                background: Boolean,
                timeoutMs: Long
            ) = TermuxCommandResult(rawErrorCode = RealTermuxGateway.ERR_TERMUX_NOT_INSTALLED, hasInternalError = true)
        }
        val missingRepo = ServerRepository(missingTermux, offlineHttp, null, { null }, delayFn = {})
        val refreshFail = WidgetCommandWorker.executeCommand(missingRepo, settings, WidgetCommandWorker.CMD_REFRESH)
        assertFalse(refreshFail.succeeded)
        assertEquals(ServerState.TERMUX_UNAVAILABLE, refreshFail.state)

        // 3. Start failing due to background restriction flags outcome accurately
        val bgBlockedTermux = object : TermuxGateway {
            override fun isTermuxInstalled() = true
            override fun hasRunCommandPermission() = true
            override fun openTermuxApp() = true
            override suspend fun execute(
                executablePath: String,
                arguments: Array<String>,
                workingDirectory: String?,
                background: Boolean,
                timeoutMs: Long
            ): TermuxCommandResult {
                val script = arguments.lastOrNull().orEmpty()
                return if (script.contains("tmux new-session")) {
                    TermuxCommandResult(
                        rawErrorCode = RealTermuxGateway.ERR_BACKGROUND_RESTRICTED,
                        hasInternalError = true,
                        errorMessage = "Blocked by OS"
                    )
                } else {
                    TermuxCommandResult(stdout = "DIR_EXISTS=true\nTMUX_INSTALLED=true\nSESSION_ALIVE=false", exitCode = 0)
                }
            }
        }
        val bgRepo = ServerRepository(bgBlockedTermux, offlineHttp, null, { null }, delayFn = {})
        val startBlocked = WidgetCommandWorker.executeCommand(bgRepo, settings, WidgetCommandWorker.CMD_START)
        assertFalse(startBlocked.succeeded)
        assertTrue(startBlocked.backgroundRestricted)
        assertEquals("Blocked by OS", startBlocked.errorMessage)
    }

    @Test
    fun `fallback notifier persists widget retry state and posts notification when permitted`() {
        val shadowApp = Shadows.shadowOf(context)
        shadowApp.grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        val posted = WidgetFallbackNotifier.showBackgroundBlockedFallback(
            context = context,
            command = WidgetCommandWorker.CMD_STOP,
            errorMessage = "Android blocked Stop in the background."
        )
        assertTrue(posted)

        val store = WidgetStateStore(context)
        assertEquals(WidgetCommandWorker.CMD_STOP, store.readBackgroundFallbackCommand())
        assertTrue(store.readSnapshot().backgroundRestricted)

        val nm = context.getSystemService(NotificationManager::class.java)
        val notification = Shadows.shadowOf(nm).getNotification(WidgetFallbackNotifier.NOTIFICATION_ID)
        assertNotNull(notification)

        val retryIntent = WidgetFallbackNotifier.buildRetryActivityIntent(context, WidgetCommandWorker.CMD_STOP)
        assertEquals(
            WidgetCommandWorker.CMD_STOP,
            retryIntent.getStringExtra(WidgetCommandWorker.KEY_COMMAND)
        )
        assertEquals(MainActivity::class.java.name, retryIntent.component?.className)

        WidgetFallbackNotifier.clearFallback(context)
        assertNull(store.readBackgroundFallbackCommand())
        assertFalse(store.readSnapshot().backgroundRestricted)
    }

    @Test
    fun `fallback notifier still persists widget retry state when notification permission is denied`() {
        val shadowApp = Shadows.shadowOf(context)
        shadowApp.denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        val posted = WidgetFallbackNotifier.showBackgroundBlockedFallback(
            context = context,
            command = WidgetCommandWorker.CMD_START,
            errorMessage = "Blocked"
        )
        assertFalse(posted)

        val store = WidgetStateStore(context)
        assertEquals(WidgetCommandWorker.CMD_START, store.readBackgroundFallbackCommand())
        assertTrue(store.readSnapshot().backgroundRestricted)
    }

    @Test
    fun `rollback removes failed-to-schedule command so retry is never deduplicated`() {
        val prefs = context.getSharedPreferences("test_widget_queue", Context.MODE_PRIVATE)
        val queue = WidgetCommandQueue(prefs)
        val first = queue.enqueue(WidgetCommandWorker.CMD_START) as EnqueueOutcome.Enqueued
        assertTrue(queue.rollback(first.id))
        assertTrue(queue.snapshotPending().isEmpty())

        // Retry MUST be enqueued cleanly instead of being deduplicated
        val retry = queue.enqueue(WidgetCommandWorker.CMD_START)
        assertTrue(retry is EnqueueOutcome.Enqueued)
    }

    @Test
    fun `refresh queued ahead of lifecycle command is superseded`() {
        val queue = WidgetCommandQueue()
        queue.enqueue(WidgetCommandWorker.CMD_REFRESH)
        queue.enqueue(WidgetCommandWorker.CMD_STOP)

        val polled = queue.pollNext()
        assertEquals(WidgetCommandWorker.CMD_STOP, polled?.command)
        assertEquals(listOf(WidgetCommandWorker.CMD_REFRESH), polled?.supersededCommands)
    }

    @Test
    fun `process death clears stale active lock and preserves pending commands`() {
        val prefs = context.getSharedPreferences("test_widget_queue", Context.MODE_PRIVATE)
        val beforeDeath = WidgetCommandQueue(prefs)
        beforeDeath.enqueue(WidgetCommandWorker.CMD_START)
        beforeDeath.pollNext() // Start is now persisted as active
        beforeDeath.enqueue(WidgetCommandWorker.CMD_STOP) // Pending in prefs

        // Simulate new process instance loading from SharedPreferences without finishActive()
        val afterRestart = WidgetCommandQueue(prefs)
        assertNull(afterRestart.currentActive())
        assertEquals(WidgetCommandWorker.CMD_START, afterRestart.consumeRecoveredInterruptedCommand())
        assertNull(afterRestart.consumeRecoveredInterruptedCommand())
        assertEquals(listOf(WidgetCommandWorker.CMD_STOP), afterRestart.snapshotPending())
    }

    @Test
    fun `legacy plain string queue tokens still reload safely`() {
        val prefs = context.getSharedPreferences("test_widget_queue", Context.MODE_PRIVATE)
        prefs.edit().putString("pending_widget_commands", "refresh,stop").commit()

        val reloaded = WidgetCommandQueue(prefs)
        assertEquals(
            listOf(WidgetCommandWorker.CMD_REFRESH, WidgetCommandWorker.CMD_STOP),
            reloaded.snapshotPending()
        )
    }

    @Test
    fun `flood eviction prefers dropping refresh and reports dropped command`() {
        val queue = WidgetCommandQueue(maxQueueSize = 3)
        queue.enqueue(WidgetCommandWorker.CMD_START)
        queue.enqueue(WidgetCommandWorker.CMD_REFRESH)
        queue.enqueue(WidgetCommandWorker.CMD_STOP)

        val fourth = queue.enqueue(WidgetCommandWorker.CMD_RESTART) as EnqueueOutcome.Enqueued
        assertEquals(WidgetCommandWorker.CMD_REFRESH, fourth.droppedCommand)
        assertEquals(
            listOf(WidgetCommandWorker.CMD_START, WidgetCommandWorker.CMD_STOP, WidgetCommandWorker.CMD_RESTART),
            queue.snapshotPending()
        )
    }

    @Test
    fun `drainQueue supersedes start ahead of stop and returns null when empty`() = runTest {
        val executedScripts = mutableListOf<String>()
        val fakeTermux = object : TermuxGateway {
            override fun isTermuxInstalled() = true
            override fun hasRunCommandPermission() = true
            override fun openTermuxApp() = true
            override suspend fun execute(
                executablePath: String,
                arguments: Array<String>,
                workingDirectory: String?,
                background: Boolean,
                timeoutMs: Long
            ): TermuxCommandResult {
                val script = arguments.lastOrNull().orEmpty()
                executedScripts.add(script)
                return TermuxCommandResult(
                    stdout = "DIR_EXISTS=true\nTMUX_INSTALLED=true\nSESSION_ALIVE=false\nALREADY_STOPPED",
                    exitCode = 0
                )
            }
        }
        val offlineHttp = object : GatewayHttpClient {
            override suspend fun checkDashboard(host: String, port: Int) = EndpointHealth(EndpointStatus.OFFLINE)
            override suspend fun checkApi(host: String, port: Int) = EndpointHealth(EndpointStatus.OFFLINE)
            override suspend fun fetchUpstreamReleaseInfo() = Result.success(UpstreamReleaseInfo())
        }
        val repo = ServerRepository(fakeTermux, offlineHttp, null, { null }, delayFn = {})
        val queue = WidgetCommandQueue()
        queue.enqueue(WidgetCommandWorker.CMD_START)
        queue.enqueue(WidgetCommandWorker.CMD_STOP)

        val outcome = WidgetCommandWorker.drainQueue(queue, repo) { AppSettings() }
        assertNotNull(outcome)
        assertEquals(WidgetCommandWorker.CMD_STOP, outcome?.command)
        assertEquals(listOf(WidgetCommandWorker.CMD_START), outcome?.supersededCommands)
        assertEquals(1, outcome?.drainedCount)
        assertFalse(executedScripts.any { it.contains("tmux new-session") })

        // Subsequent drain sees an empty queue and returns null instead of resurrecting Start
        assertNull(WidgetCommandWorker.drainQueue(queue, repo) { AppSettings() })
    }
}
