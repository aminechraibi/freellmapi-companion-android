package com.aminechraibi.freellmapicompanion.termux

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

interface TermuxGateway {
    fun isTermuxInstalled(): Boolean
    fun hasRunCommandPermission(): Boolean
    fun openTermuxApp(): Boolean
    suspend fun execute(
        executablePath: String,
        arguments: Array<String>,
        workingDirectory: String?,
        background: Boolean = true,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS
    ): TermuxCommandResult

    companion object {
        const val TERMUX_PACKAGE = "com.termux"
        const val TERMUX_SERVICE = "com.termux.app.RunCommandService"
        const val TERMUX_ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"
        const val TERMUX_PERMISSION = "com.termux.permission.RUN_COMMAND"
        const val TERMUX_SH_PATH = "/data/data/com.termux/files/usr/bin/sh"
        const val DEFAULT_TIMEOUT_MS = 15_000L

        // Official Termux RUN_COMMAND intent extras
        const val EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH"
        const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
        const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
        const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
        const val EXTRA_SESSION_ACTION = "com.termux.RUN_COMMAND_SESSION_ACTION"
        const val EXTRA_PENDING_INTENT = "com.termux.RUN_COMMAND_PENDING_INTENT"
        const val EXTRA_COMMAND_LABEL = "com.termux.RUN_COMMAND_COMMAND_LABEL"
        const val EXTRA_COMMAND_DESCRIPTION = "com.termux.RUN_COMMAND_COMMAND_DESCRIPTION"
    }
}

class RealTermuxGateway @JvmOverloads constructor(
    private val context: Context,
    private val installedChecker: (() -> Boolean)? = null,
    private val permissionChecker: (() -> Boolean)? = null,
    private val serviceStarter: ((Intent) -> Boolean)? = null
) : TermuxGateway {
    private val requestCodeCounter = AtomicInteger(1000)

    override fun isTermuxInstalled(): Boolean {
        installedChecker?.let { return it() }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    TermuxGateway.TERMUX_PACKAGE,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(TermuxGateway.TERMUX_PACKAGE, 0)
            }
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    override fun hasRunCommandPermission(): Boolean {
        permissionChecker?.let { return it() }
        return ContextCompat.checkSelfPermission(
            context,
            TermuxGateway.TERMUX_PERMISSION
        ) == PackageManager.PERMISSION_GRANTED
    }

    override fun openTermuxApp(): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(TermuxGateway.TERMUX_PACKAGE)
            ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launchIntent)
            true
        }.getOrDefault(false)
    }

    override suspend fun execute(
        executablePath: String,
        arguments: Array<String>,
        workingDirectory: String?,
        background: Boolean,
        timeoutMs: Long
    ): TermuxCommandResult {
        if (!isTermuxInstalled()) {
            return TermuxCommandResult(
                rawErrorCode = ERR_TERMUX_NOT_INSTALLED,
                hasInternalError = true,
                errorMessage = "Termux (com.termux) is not installed."
            )
        }
        if (!hasRunCommandPermission()) {
            return TermuxCommandResult(
                rawErrorCode = ERR_PERMISSION_DENIED,
                hasInternalError = true,
                errorMessage = "Missing com.termux.permission.RUN_COMMAND permission."
            )
        }

        val executionId = UUID.randomUUID().toString()
        val deferred = TermuxResultBus.register(executionId)

        val resultIntent = buildReplyIntent(context, executionId)

        // FLAG_ONE_SHOT ensures single use; FLAG_MUTABLE (API 31+) is required so Termux can
        // populate the `result` Bundle extra on the explicit broadcast reply.
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_ONE_SHOT
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCodeCounter.incrementAndGet(),
            resultIntent,
            flags
        )

        val runIntent = buildRunCommandIntent(
            executablePath = executablePath,
            arguments = arguments,
            workingDirectory = workingDirectory,
            background = background,
            pendingIntent = pendingIntent
        )

        var completedNormally = false
        try {
            val started = try {
                if (serviceStarter != null) {
                    serviceStarter.invoke(runIntent)
                } else {
                    context.startService(runIntent) != null
                }
            } catch (e: SecurityException) {
                return TermuxCommandResult(
                    rawErrorCode = ERR_PERMISSION_DENIED,
                    hasInternalError = true,
                    errorMessage = "Termux denied RUN_COMMAND: ${e.message ?: "check allow-external-apps=true and permissions"}"
                )
            } catch (e: IllegalStateException) {
                // Background service start restrictions on Android 8+ / One UI / Android 17
                return TermuxCommandResult(
                    rawErrorCode = ERR_BACKGROUND_RESTRICTED,
                    hasInternalError = true,
                    errorMessage = "Android blocked starting Termux in the background. Open FreeLLMAPI Companion or Termux and try again."
                )
            } catch (e: Exception) {
                return TermuxCommandResult(
                    rawErrorCode = ERR_DISPATCH_FAILED,
                    hasInternalError = true,
                    errorMessage = "Failed to invoke Termux RunCommandService: ${e.message}"
                )
            }

            if (!started) {
                return TermuxCommandResult(
                    rawErrorCode = ERR_DISPATCH_FAILED,
                    hasInternalError = true,
                    errorMessage = "Termux service could not be started (startService returned null). Ensure Termux is installed and allow-external-apps=true."
                )
            }

            val result = withTimeoutOrNull(timeoutMs) {
                deferred.await()
            }
            if (result != null) {
                completedNormally = true
                return result
            }
            return TermuxCommandResult(
                timedOut = true,
                rawErrorCode = ERR_TIMEOUT,
                hasInternalError = true,
                errorMessage = "Timed out after ${timeoutMs / 1000}s waiting for Termux. Verify allow-external-apps=true in ~/.termux/termux.properties and disable battery optimization for Termux."
            )
        } catch (ce: CancellationException) {
            throw ce
        } finally {
            if (!completedNormally) {
                TermuxResultBus.cancel(executionId)
                runCatching { pendingIntent.cancel() }
            }
        }
    }

    companion object {
        const val ERR_TERMUX_NOT_INSTALLED = 1001
        const val ERR_PERMISSION_DENIED = 1002
        const val ERR_DISPATCH_FAILED = 1003
        const val ERR_TIMEOUT = 1004
        const val ERR_BACKGROUND_RESTRICTED = 1005

        fun buildReplyIntent(context: Context, executionId: String): Intent {
            return Intent(context, TermuxResultReceiver::class.java).apply {
                `package` = context.packageName
                // Unique data URI prevents Android from ever coalescing concurrent PendingIntents
                data = Uri.parse("freellmapi://termux-result/$executionId")
                putExtra(TermuxResultReceiver.EXTRA_EXECUTION_ID, executionId)
            }
        }

        fun buildRunCommandIntent(
            executablePath: String,
            arguments: Array<String>,
            workingDirectory: String?,
            background: Boolean,
            pendingIntent: PendingIntent
        ): Intent {
            return Intent(TermuxGateway.TERMUX_ACTION_RUN_COMMAND).apply {
                setClassName(TermuxGateway.TERMUX_PACKAGE, TermuxGateway.TERMUX_SERVICE)
                putExtra(TermuxGateway.EXTRA_COMMAND_PATH, executablePath)
                putExtra(TermuxGateway.EXTRA_ARGUMENTS, arguments)
                if (!workingDirectory.isNullOrBlank()) {
                    putExtra(TermuxGateway.EXTRA_WORKDIR, workingDirectory)
                }
                putExtra(TermuxGateway.EXTRA_BACKGROUND, background)
                putExtra(TermuxGateway.EXTRA_SESSION_ACTION, "0")
                putExtra(TermuxGateway.EXTRA_PENDING_INTENT, pendingIntent)
                putExtra(TermuxGateway.EXTRA_COMMAND_LABEL, "FreeLLMAPI Companion")
                putExtra(TermuxGateway.EXTRA_COMMAND_DESCRIPTION, "Managed FreeLLMAPI server command")
            }
        }
    }
}
