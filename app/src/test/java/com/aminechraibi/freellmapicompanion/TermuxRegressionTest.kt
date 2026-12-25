package com.aminechraibi.freellmapicompanion

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import com.aminechraibi.freellmapicompanion.data.model.AppSettings
import com.aminechraibi.freellmapicompanion.termux.RealTermuxGateway
import com.aminechraibi.freellmapicompanion.termux.TermuxCommandResult
import com.aminechraibi.freellmapicompanion.termux.TermuxResultBus
import com.aminechraibi.freellmapicompanion.termux.TermuxResultReceiver
import com.aminechraibi.freellmapicompanion.termux.TermuxScripts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TermuxRegressionTest {

    @Test
    fun `version metadata is bumped to 1_0_4 and code 5`() {
        assertEquals("1.0.4", BuildConfig.VERSION_NAME)
        assertEquals(5, BuildConfig.VERSION_CODE)
        assertEquals("com.aminechraibi.freellmapicompanion", BuildConfig.APPLICATION_ID)
    }

    @Test
    fun `Termux RESULT_OK (-1) with exitCode 0 is normalized as success`() {
        val bundle = Bundle().apply {
            putInt(TermuxCommandResult.KEY_ERR, Activity.RESULT_OK)
            putInt(TermuxCommandResult.KEY_EXIT_CODE, 0)
            putString(TermuxCommandResult.KEY_STDOUT, "STARTED")
        }
        val result = TermuxCommandResult.fromBundle(bundle)
        assertTrue(result.isSuccess)
        assertFalse(result.hasInternalError)
        assertEquals(0, result.errorCode)
        assertEquals(Activity.RESULT_OK, result.rawErrorCode)
    }

    @Test
    fun `missing exitCode is NEVER treated as success even with RESULT_OK`() {
        val bundle = Bundle().apply {
            putInt(TermuxCommandResult.KEY_ERR, Activity.RESULT_OK)
            putString(TermuxCommandResult.KEY_STDOUT, "partial output")
        }
        val result = TermuxCommandResult.fromBundle(bundle)
        assertFalse(result.isSuccess)
        assertTrue(result.combinedError.orEmpty().contains("exit code", ignoreCase = true))
    }

    @Test
    fun `positive Termux internal error code marks failure`() {
        val bundle = Bundle().apply {
            putInt(TermuxCommandResult.KEY_ERR, 1)
            putString(TermuxCommandResult.KEY_ERRMSG, "Permission denied")
            putInt(TermuxCommandResult.KEY_EXIT_CODE, 0)
        }
        val result = TermuxCommandResult.fromBundle(bundle)
        assertFalse(result.isSuccess)
        assertTrue(result.hasInternalError)
        assertEquals("Permission denied", result.combinedError)
    }

    @Test
    fun `receiver completes matching pending request and ignores unknown IDs`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val receiver = TermuxResultReceiver()
        val deferred = TermuxResultBus.register("exec-123")

        // Unknown execution ID must not complete exec-123
        val strayIntent = Intent(context, TermuxResultReceiver::class.java).apply {
            putExtra(TermuxResultReceiver.EXTRA_EXECUTION_ID, "unknown-999")
            putExtra(
                TermuxResultReceiver.TERMUX_EXTRA_RESULT_BUNDLE,
                Bundle().apply {
                    putInt(TermuxCommandResult.KEY_ERR, Activity.RESULT_OK)
                    putInt(TermuxCommandResult.KEY_EXIT_CODE, 0)
                }
            )
        }
        receiver.onReceive(context, strayIntent)
        assertFalse(deferred.isCompleted)

        // Matching execution ID completes properly
        val validIntent = RealTermuxGateway.buildReplyIntent(context, "exec-123").apply {
            putExtra(
                TermuxResultReceiver.TERMUX_EXTRA_RESULT_BUNDLE,
                Bundle().apply {
                    putInt(TermuxCommandResult.KEY_ERR, Activity.RESULT_OK)
                    putInt(TermuxCommandResult.KEY_EXIT_CODE, 0)
                    putString(TermuxCommandResult.KEY_STDOUT, "OK")
                }
            )
        }
        receiver.onReceive(context, validIntent)
        assertTrue(deferred.isCompleted)
        assertTrue(deferred.getCompleted().isSuccess)
    }

    @Test
    fun `reply intents use unique explicit URIs per execution`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val a = RealTermuxGateway.buildReplyIntent(context, "id-alpha")
        val b = RealTermuxGateway.buildReplyIntent(context, "id-beta")

        assertNotEquals(a.data, b.data)
        assertEquals(context.packageName, a.`package`)
        assertEquals(TermuxResultReceiver::class.java.name, a.component?.className)
    }

    @Test
    fun `stop script uses recursive descendant cleanup and never calls pkill node`() {
        val script = TermuxScripts.buildStopScript(AppSettings()).getOrThrow()
        assertTrue(script.contains("collect_descendants"))
        assertTrue(script.contains("list-panes -s"))
        assertFalse(script.contains("pkill node"))
        assertFalse(script.contains("killall node"))
    }

    @Test
    fun `startService returning null fails with ERR_DISPATCH_FAILED and cleans up pending bus`() = kotlinx.coroutines.test.runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val beforePending = TermuxResultBus.pendingCount()
        val gateway = RealTermuxGateway(
            context = context,
            installedChecker = { true },
            permissionChecker = { true },
            serviceStarter = { false }
        )

        val result = gateway.execute(
            executablePath = "/data/data/com.termux/files/usr/bin/sh",
            arguments = arrayOf("-c", "echo hi"),
            workingDirectory = "/data/data/com.termux/files/home",
            timeoutMs = 2_000L
        )

        assertFalse(result.isSuccess)
        assertTrue(result.hasInternalError)
        assertEquals(RealTermuxGateway.ERR_DISPATCH_FAILED, result.rawErrorCode)
        assertFalse(result.isBackgroundRestricted)
        assertEquals(beforePending, TermuxResultBus.pendingCount())
    }

    @Test
    fun `startService throwing IllegalStateException returns ERR_BACKGROUND_RESTRICTED and cleans up`() = kotlinx.coroutines.test.runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val beforePending = TermuxResultBus.pendingCount()
        val gateway = RealTermuxGateway(
            context = context,
            installedChecker = { true },
            permissionChecker = { true },
            serviceStarter = { throw IllegalStateException("Background start not allowed") }
        )

        val result = gateway.execute(
            executablePath = "/data/data/com.termux/files/usr/bin/sh",
            arguments = arrayOf("-c", "echo hi"),
            workingDirectory = "/data/data/com.termux/files/home",
            timeoutMs = 2_000L
        )

        assertFalse(result.isSuccess)
        assertTrue(result.isBackgroundRestricted)
        assertEquals(RealTermuxGateway.ERR_BACKGROUND_RESTRICTED, result.rawErrorCode)
        assertEquals(beforePending, TermuxResultBus.pendingCount())
    }

    @Test
    fun `startService throwing SecurityException returns ERR_PERMISSION_DENIED and cleans up`() = kotlinx.coroutines.test.runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val beforePending = TermuxResultBus.pendingCount()
        val gateway = RealTermuxGateway(
            context = context,
            installedChecker = { true },
            permissionChecker = { true },
            serviceStarter = { throw SecurityException("Permission denied") }
        )

        val result = gateway.execute(
            executablePath = "/data/data/com.termux/files/usr/bin/sh",
            arguments = arrayOf("-c", "echo hi"),
            workingDirectory = "/data/data/com.termux/files/home",
            timeoutMs = 2_000L
        )

        assertFalse(result.isSuccess)
        assertEquals(RealTermuxGateway.ERR_PERMISSION_DENIED, result.rawErrorCode)
        assertFalse(result.isBackgroundRestricted)
        assertEquals(beforePending, TermuxResultBus.pendingCount())
    }

    @Test
    fun `installPackagesScript enforces strict package allowlist`() {
        val ok = TermuxScripts.buildInstallPackagesScript(listOf("nodejs-lts", "tmux", "tmux"))
        assertTrue(ok.isSuccess)
        assertTrue(ok.getOrThrow().contains("pkg install -y nodejs-lts tmux"))
        assertTrue(ok.getOrThrow().contains("PKGS_OK"))

        val rejected = TermuxScripts.buildInstallPackagesScript(listOf("nodejs-lts; rm -rf /"))
        assertTrue(rejected.isFailure)
    }

    @Test
    fun `installDependenciesScript and installScript never delete or overwrite existing paths`() {
        val deps = TermuxScripts.buildInstallDependenciesScript(AppSettings()).getOrThrow()
        assertTrue(deps.contains("npm install --no-audit --no-fund"))
        assertFalse(deps.contains("rm -rf"))
        assertFalse(deps.contains("rm -f"))

        val install = TermuxScripts.buildInstallScript(AppSettings()).getOrThrow()
        assertTrue(install.contains("if [ -e "))
        assertTrue(install.contains("ALREADY_EXISTS"))
        assertFalse(install.contains("rm -rf"))
    }
}
