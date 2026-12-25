package com.aminechraibi.freellmapicompanion.termux

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.ConcurrentHashMap

data class TermuxCommandResult(
    val stdout: String = "",
    val stderr: String = "",
    val exitCode: Int? = null,
    val rawErrorCode: Int? = null,
    val hasInternalError: Boolean = false,
    val errorMessage: String? = null,
    val timedOut: Boolean = false,
    val cancelled: Boolean = false
) {
    /**
     * Strict success contract:
     * - Not timed out or cancelled
     * - No Termux internal error (official Termux sets `err = Activity.RESULT_OK (-1)` on no internal error)
     * - No error message
     * - Shell `exitCode` MUST be explicitly present and equal to 0 (missing exit code is NOT success)
     */
    val isSuccess: Boolean
        get() = !timedOut &&
            !cancelled &&
            !hasInternalError &&
            errorMessage.isNullOrBlank() &&
            exitCode == 0

    val isBackgroundRestricted: Boolean
        get() = rawErrorCode == RealTermuxGateway.ERR_BACKGROUND_RESTRICTED

    val errorCode: Int
        get() = when {
            rawErrorCode == null -> 0
            rawErrorCode == Activity.RESULT_OK -> 0
            else -> rawErrorCode
        }

    val combinedError: String?
        get() = when {
            timedOut -> "Command timed out waiting for Termux response."
            cancelled -> "Command was cancelled before Termux responded."
            !errorMessage.isNullOrBlank() -> errorMessage
            hasInternalError -> "Termux reported internal error code ${rawErrorCode ?: "unknown"}."
            exitCode == null -> "Termux did not return a shell exit code."
            exitCode != 0 -> stderr.trim().ifBlank { "Command exited with code $exitCode." }
            else -> null
        }

    companion object {
        /**
         * Official Termux RUN_COMMAND result bundle keys from TermuxConstants.RESULT_SENDER.
         */
        const val KEY_STDOUT = "stdout"
        const val KEY_STDERR = "stderr"
        const val KEY_EXIT_CODE = "exitCode"
        const val KEY_ERR = "err"
        const val KEY_ERRMSG = "errmsg"
        const val TERMUX_RESULT_OK = Activity.RESULT_OK // -1

        /**
         * Normalizes an official Termux result bundle.
         * Termux sets `err = Activity.RESULT_OK (-1)` when no internal error occurred.
         */
        fun fromBundle(resultBundle: Bundle?): TermuxCommandResult {
            if (resultBundle == null) {
                return TermuxCommandResult(
                    rawErrorCode = -2,
                    hasInternalError = true,
                    errorMessage = "Termux returned no result bundle. Ensure allow-external-apps=true in ~/.termux/termux.properties."
                )
            }

            val stdout = resultBundle.getString(KEY_STDOUT) ?: ""
            val stderr = resultBundle.getString(KEY_STDERR) ?: ""
            val exitCode = if (resultBundle.containsKey(KEY_EXIT_CODE)) {
                resultBundle.getInt(KEY_EXIT_CODE)
            } else {
                null
            }
            val rawErr: Int? = if (resultBundle.containsKey(KEY_ERR)) {
                resultBundle.getInt(KEY_ERR)
            } else {
                null
            }
            val errMsg = resultBundle.getString(KEY_ERRMSG)?.takeIf { it.isNotBlank() }

            // Termux sets err == Activity.RESULT_OK (-1) when no internal error occurred.
            // Treat missing `err` as no internal error only if no errmsg is present.
            val internalError = when {
                !errMsg.isNullOrBlank() -> true
                rawErr == null -> false
                rawErr == TERMUX_RESULT_OK || rawErr == 0 -> false
                else -> true
            }

            return TermuxCommandResult(
                stdout = stdout,
                stderr = stderr,
                exitCode = exitCode,
                rawErrorCode = rawErr,
                hasInternalError = internalError,
                errorMessage = errMsg
            )
        }
    }
}

/**
 * In-process correlation bus matching explicit one-shot Termux PendingIntent replies
 * back to the waiting coroutine by unique execution ID.
 */
object TermuxResultBus {
    private val pending = ConcurrentHashMap<String, CompletableDeferred<TermuxCommandResult>>()

    fun register(executionId: String): CompletableDeferred<TermuxCommandResult> {
        val deferred = CompletableDeferred<TermuxCommandResult>()
        pending[executionId] = deferred
        return deferred
    }

    fun hasPending(executionId: String): Boolean = pending.containsKey(executionId)

    fun pendingCount(): Int = pending.size

    fun complete(executionId: String, result: TermuxCommandResult): Boolean {
        val deferred = pending.remove(executionId) ?: return false
        return deferred.complete(result)
    }

    fun cancel(executionId: String) {
        pending.remove(executionId)?.cancel()
    }
}

/**
 * Non-exported BroadcastReceiver invoked exclusively via our explicit one-shot PendingIntent
 * passed to Termux's RunCommandService.
 */
class TermuxResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val expectedComponent = TermuxResultReceiver::class.java.name
        val actualComponent = intent.component?.className
        if (actualComponent != null && actualComponent != expectedComponent) return

        val executionId = intent.getStringExtra(EXTRA_EXECUTION_ID) ?: return
        if (!TermuxResultBus.hasPending(executionId)) return

        val resultBundle = intent.getBundleExtra(TERMUX_EXTRA_RESULT_BUNDLE)
        val result = TermuxCommandResult.fromBundle(resultBundle)
        TermuxResultBus.complete(executionId, result)
    }

    companion object {
        const val EXTRA_EXECUTION_ID = "com.aminechraibi.freellmapicompanion.termux.EXTRA_EXECUTION_ID"
        const val TERMUX_EXTRA_RESULT_BUNDLE = "result"
    }
}
