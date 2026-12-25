package com.example.termux

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.ConcurrentHashMap

data class TermuxCommandResult(
    val stdout: String = "",
    val stderr: String = "",
    val exitCode: Int? = null,
    val errorCode: Int = 0,
    val errorMessage: String? = null,
    val timedOut: Boolean = false
) {
    val isSuccess: Boolean
        get() = !timedOut && errorCode == 0 && (exitCode == null || exitCode == 0)

    val combinedError: String?
        get() = when {
            timedOut -> "Command timed out waiting for Termux response."
            !errorMessage.isNullOrBlank() -> errorMessage
            exitCode != null && exitCode != 0 -> stderr.trim().ifBlank { "Command exited with code $exitCode." }
            else -> null
        }
}

/**
 * In-process correlation bus matching explicit Termux PendingIntent replies
 * back to the waiting coroutine by unique execution ID.
 */
object TermuxResultBus {
    private val pending = ConcurrentHashMap<String, CompletableDeferred<TermuxCommandResult>>()

    fun register(executionId: String): CompletableDeferred<TermuxCommandResult> {
        val deferred = CompletableDeferred<TermuxCommandResult>()
        pending[executionId] = deferred
        return deferred
    }

    fun complete(executionId: String, result: TermuxCommandResult) {
        pending.remove(executionId)?.complete(result)
    }

    fun cancel(executionId: String) {
        pending.remove(executionId)?.cancel()
    }
}

/**
 * Non-exported BroadcastReceiver invoked exclusively via our explicit PendingIntent
 * passed to Termux's RunCommandService.
 */
class TermuxResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val executionId = intent.getStringExtra(EXTRA_EXECUTION_ID) ?: return
        val resultBundle = intent.getBundleExtra(TERMUX_EXTRA_RESULT_BUNDLE)

        val result = if (resultBundle != null) {
            val stdout = resultBundle.getString("stdout") ?: ""
            val stderr = resultBundle.getString("stderr") ?: ""
            val exitCode = if (resultBundle.containsKey("exitCode")) {
                resultBundle.getInt("exitCode")
            } else {
                null
            }
            val err = resultBundle.getInt("err", 0)
            val errMsg = resultBundle.getString("errmsg")
            TermuxCommandResult(
                stdout = stdout,
                stderr = stderr,
                exitCode = exitCode,
                errorCode = err,
                errorMessage = errMsg
            )
        } else {
            TermuxCommandResult(
                errorCode = -1,
                errorMessage = "Termux returned no result bundle. Ensure allow-external-apps=true in ~/.termux/termux.properties."
            )
        }

        TermuxResultBus.complete(executionId, result)
    }

    companion object {
        const val EXTRA_EXECUTION_ID = "com.example.termux.EXTRA_EXECUTION_ID"
        const val TERMUX_EXTRA_RESULT_BUNDLE = "result"
    }
}
