package com.aminechraibi.freellmapicompanion.widget

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.aminechraibi.freellmapicompanion.FreeLLMApplication
import com.aminechraibi.freellmapicompanion.data.model.AppSettings
import com.aminechraibi.freellmapicompanion.data.model.ServerSnapshot
import com.aminechraibi.freellmapicompanion.data.model.ServerState
import com.aminechraibi.freellmapicompanion.domain.BackgroundRestrictedException
import com.aminechraibi.freellmapicompanion.domain.ServerRepository
import com.aminechraibi.freellmapicompanion.domain.StartCancelledException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class WidgetCommandOutcome(
    val command: String,
    val succeeded: Boolean,
    val state: ServerState,
    val errorMessage: String? = null,
    val backgroundRestricted: Boolean = false,
    val supersededCommands: List<String> = emptyList(),
    val cancelledByNewerCommand: Boolean = false
) {
    fun toOutputData(): Data = Data.Builder()
        .putString(WidgetCommandWorker.KEY_COMMAND, command)
        .putString(WidgetCommandWorker.KEY_RESULT_STATE, state.name)
        .putBoolean(WidgetCommandWorker.KEY_BACKGROUND_RESTRICTED, backgroundRestricted)
        .putBoolean(WidgetCommandWorker.KEY_CANCELLED_BY_NEWER, cancelledByNewerCommand)
        .apply {
            if (!errorMessage.isNullOrBlank()) {
                putString(WidgetCommandWorker.KEY_ERROR_MESSAGE, errorMessage)
            }
            if (supersededCommands.isNotEmpty()) {
                putString(WidgetCommandWorker.KEY_SUPERSEDED, supersededCommands.joinToString(","))
            }
        }
        .build()
}

/**
 * Lifecycle-safe WorkManager worker for executing Start/Stop/Restart/Toggle/Refresh
 * actions triggered from Jetpack Glance widgets outside the short BroadcastReceiver window.
 *
 * Uses [WidgetCommandQueue] + an in-process [Mutex] instead of ExistingWorkPolicy.KEEP or
 * APPEND chains so that:
 * - Identical consecutive requests are deduplicated without extra work.
 * - Meaningful subsequent commands (especially Stop during Start) are never silently dropped
 *   and are never cancelled by an upstream WorkManager Result.failure().
 * - Each worker returns an accurate Result.success()/Result.failure() with outcome metadata.
 * - Android background service restrictions trigger a reliable, user-visible fallback in both
 *   the widget UI and an actionable notification (when notifications are permitted).
 */
class WidgetCommandWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? FreeLLMApplication
            ?: return Result.failure(
                Data.Builder()
                    .putString(KEY_ERROR_MESSAGE, "Application context unavailable.")
                    .build()
            )

        val queue = app.container.widgetCommandQueue
        val repo = app.container.serverRepository
        val settingsRepo = app.container.settingsRepository

        val outcome = executionMutex.withLock {
            val polled = queue.pollNext()
            val command = polled?.command
                ?: inputData.getString(KEY_COMMAND)?.takeIf { it.isNotBlank() }
                ?: return@withLock null

            val superseded = polled?.supersededCommands.orEmpty()
            try {
                val settings = settingsRepo.getSettings()
                executeCommand(repo, settings, command, superseded)
            } catch (e: Exception) {
                WidgetCommandOutcome(
                    command = command,
                    succeeded = false,
                    state = repo.snapshot.value.state,
                    errorMessage = e.message ?: "Unexpected error executing $command.",
                    backgroundRestricted = e is BackgroundRestrictedException,
                    supersededCommands = superseded
                )
            } finally {
                if (polled != null) {
                    queue.finishActive(command)
                }
            }
        } ?: return Result.success(
            Data.Builder()
                .putString(KEY_RESULT_STATE, ServerState.UNKNOWN.name)
                .build()
        )

        when {
            outcome.backgroundRestricted -> {
                WidgetFallbackNotifier.showBackgroundBlockedFallback(
                    context = applicationContext,
                    command = outcome.command,
                    errorMessage = outcome.errorMessage
                )
            }
            outcome.succeeded -> {
                WidgetFallbackNotifier.clearFallback(applicationContext)
            }
        }

        WidgetUpdateHelper.updateAllWidgets(applicationContext)

        return if (outcome.succeeded) {
            Result.success(outcome.toOutputData())
        } else {
            Result.failure(outcome.toOutputData())
        }
    }

    companion object {
        const val KEY_COMMAND = "widget_command"
        const val KEY_RESULT_STATE = "widget_result_state"
        const val KEY_ERROR_MESSAGE = "widget_error_message"
        const val KEY_BACKGROUND_RESTRICTED = "widget_background_restricted"
        const val KEY_CANCELLED_BY_NEWER = "widget_cancelled_by_newer"
        const val KEY_SUPERSEDED = "widget_superseded_commands"

        const val CMD_START = "start"
        const val CMD_STOP = "stop"
        const val CMD_RESTART = "restart"
        const val CMD_TOGGLE = "toggle"
        const val CMD_REFRESH = "refresh"

        const val WORK_TAG = "freellmapi_widget_command"

        private val executionMutex = Mutex()

        /**
         * Core command executor shared by WorkManager and JVM/Robolectric regression tests.
         * Returns accurate success/failure outcomes matching actual server operation results.
         */
        internal suspend fun executeCommand(
            repo: ServerRepository,
            settings: AppSettings,
            command: String,
            supersededCommands: List<String> = emptyList()
        ): WidgetCommandOutcome {
            return when (command) {
                CMD_START -> fromRepoResult(command, repo.startServer(settings), repo.snapshot.value, supersededCommands)
                CMD_STOP -> fromRepoResult(command, repo.stopServer(settings), repo.snapshot.value, supersededCommands)
                CMD_RESTART -> fromRepoResult(command, repo.restartServer(settings), repo.snapshot.value, supersededCommands)
                CMD_TOGGLE -> fromRepoResult(command, repo.toggleServer(settings), repo.snapshot.value, supersededCommands)
                CMD_REFRESH -> {
                    val snap = repo.refreshStatus(settings, waitForActive = true)
                    val failed = snap.backgroundRestricted ||
                        snap.state == ServerState.ERROR ||
                        snap.state.isSetupBlocker
                    WidgetCommandOutcome(
                        command = command,
                        succeeded = !failed,
                        state = snap.state,
                        errorMessage = if (failed) (snap.statusDetail ?: snap.state.label) else null,
                        backgroundRestricted = snap.backgroundRestricted,
                        supersededCommands = supersededCommands
                    )
                }
                else -> WidgetCommandOutcome(
                    command = command,
                    succeeded = false,
                    state = repo.snapshot.value.state,
                    errorMessage = "Unsupported widget command: $command",
                    supersededCommands = supersededCommands
                )
            }
        }

        private fun fromRepoResult(
            command: String,
            result: kotlin.Result<ServerSnapshot>,
            fallbackSnapshot: ServerSnapshot,
            supersededCommands: List<String>
        ): WidgetCommandOutcome {
            return result.fold(
                onSuccess = { snap ->
                    WidgetCommandOutcome(
                        command = command,
                        succeeded = true,
                        state = snap.state,
                        supersededCommands = supersededCommands
                    )
                },
                onFailure = { err ->
                    val bgRestricted = err is BackgroundRestrictedException || fallbackSnapshot.backgroundRestricted
                    val cancelled = err is StartCancelledException
                    WidgetCommandOutcome(
                        command = command,
                        succeeded = false,
                        state = fallbackSnapshot.state,
                        errorMessage = err.message ?: "Failed to execute $command.",
                        backgroundRestricted = bgRestricted,
                        supersededCommands = supersededCommands,
                        cancelledByNewerCommand = cancelled
                    )
                }
            )
        }

        /**
         * Enqueues a widget command into the serialized deduplicating queue and dispatches
         * a WorkManager worker if the command was not deduplicated.
         *
         * Returns true if a new worker was enqueued, false if deduplicated or unavailable.
         */
        fun enqueue(context: Context, command: String): Boolean {
            val appContext = context.applicationContext
            val app = appContext as? FreeLLMApplication ?: return false
            val outcome = app.container.widgetCommandQueue.enqueue(command)
            if (outcome is EnqueueOutcome.Deduplicated) {
                return false
            }

            if ((outcome as EnqueueOutcome.Enqueued).interruptActiveStart) {
                app.container.serverRepository.requestCancelActiveStart()
            }

            val data = Data.Builder()
                .putString(KEY_COMMAND, command)
                .build()

            val request = OneTimeWorkRequestBuilder<WidgetCommandWorker>()
                .setInputData(data)
                .addTag(WORK_TAG)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()

            // Enqueue independently so an upstream Result.failure() never cancels a queued Stop.
            // Serialization and deduplication are enforced by WidgetCommandQueue + executionMutex.
            return runCatching {
                WorkManager.getInstance(appContext).enqueue(request)
                true
            }.getOrElse {
                WidgetFallbackNotifier.showBackgroundBlockedFallback(
                    context = appContext,
                    command = command,
                    errorMessage = "Android prevented scheduling $command in the background. Tap to open FreeLLMAPI Companion and retry."
                )
                WidgetUpdateHelper.requestUpdateAsync(appContext)
                false
            }
        }
    }
}
