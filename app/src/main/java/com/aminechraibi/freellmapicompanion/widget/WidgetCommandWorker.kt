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
    val cancelledByNewerCommand: Boolean = false,
    val alreadyHandled: Boolean = false,
    val drainedCount: Int = 1
) {
    fun toOutputData(): Data = Data.Builder()
        .putString(WidgetCommandWorker.KEY_COMMAND, command)
        .putString(WidgetCommandWorker.KEY_RESULT_STATE, state.name)
        .putBoolean(WidgetCommandWorker.KEY_BACKGROUND_RESTRICTED, backgroundRestricted)
        .putBoolean(WidgetCommandWorker.KEY_CANCELLED_BY_NEWER, cancelledByNewerCommand)
        .putBoolean(WidgetCommandWorker.KEY_ALREADY_HANDLED, alreadyHandled)
        .putInt(WidgetCommandWorker.KEY_DRAINED_COUNT, drainedCount)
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
 * Guarantees:
 * - Never falls back to stale worker inputData when the queue is empty, preventing
 *   resurrection of superseded Start commands or duplicate execution after process recovery.
 * - Drains all queued commands inside a single executionMutex critical section so no
 *   command is silently stranded.
 * - Rolls back the queue entry if WorkManager.enqueue() throws, preventing phantom deduplication.
 * - Returns accurate Result.success()/Result.failure() with outcome metadata.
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
        val logger = app.container.diagnosticLogger

        queue.consumeRecoveredInterruptedCommand()?.let { interrupted ->
            logger.warn("widget_queue", "Recovered after process death while '$interrupted' was active; cleared stale lock.")
        }
        queue.consumeLastDroppedCommand()?.let { dropped ->
            logger.warn("widget_queue", "Queue reached capacity; dropped oldest '$dropped' to preserve newer commands.")
        }

        val outcome = executionMutex.withLock {
            drainQueue(queue, repo) { settingsRepo.getSettings() }
        } ?: WidgetCommandOutcome(
            command = inputData.getString(KEY_COMMAND).orEmpty(),
            succeeded = true,
            state = repo.snapshot.value.state,
            alreadyHandled = true,
            drainedCount = 0
        )

        if (!outcome.alreadyHandled) {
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
        }

        return if (outcome.succeeded || outcome.alreadyHandled) {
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
        const val KEY_ALREADY_HANDLED = "widget_already_handled"
        const val KEY_DRAINED_COUNT = "widget_drained_count"

        const val CMD_START = "start"
        const val CMD_STOP = "stop"
        const val CMD_RESTART = "restart"
        const val CMD_TOGGLE = "toggle"
        const val CMD_REFRESH = "refresh"

        const val WORK_TAG = "freellmapi_widget_command"

        private val executionMutex = Mutex()

        /**
         * Drains pending commands strictly from [queue] without EVER falling back to stale
         * WorkManager inputData. Ensures superseded commands are skipped and later commands
         * queued mid-execution are processed immediately in FIFO order.
         */
        internal suspend fun drainQueue(
            queue: WidgetCommandQueue,
            repo: ServerRepository,
            settingsProvider: suspend () -> AppSettings
        ): WidgetCommandOutcome? {
            var lastOutcome: WidgetCommandOutcome? = null
            val allSuperseded = mutableListOf<String>()
            var executed = 0

            while (true) {
                val polled = queue.pollNext() ?: break
                allSuperseded.addAll(polled.supersededCommands)
                try {
                    val settings = settingsProvider()
                    val current = executeCommand(repo, settings, polled.command, allSuperseded.toList())
                    executed += 1
                    lastOutcome = current.copy(drainedCount = executed)
                } catch (e: Exception) {
                    executed += 1
                    lastOutcome = WidgetCommandOutcome(
                        command = polled.command,
                        succeeded = false,
                        state = repo.snapshot.value.state,
                        errorMessage = e.message ?: "Unexpected error executing ${polled.command}.",
                        backgroundRestricted = e is BackgroundRestrictedException,
                        supersededCommands = allSuperseded.toList(),
                        drainedCount = executed
                    )
                } finally {
                    queue.finishActive(polled.command, polled.id)
                }
            }

            return lastOutcome
        }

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
         * Rolls back the queue entry if WorkManager rejects scheduling.
         */
        fun enqueue(context: Context, command: String): Boolean {
            val appContext = context.applicationContext
            val app = appContext as? FreeLLMApplication ?: return false
            val queue = app.container.widgetCommandQueue
            val outcome = queue.enqueue(command)
            if (outcome is EnqueueOutcome.Deduplicated) {
                return false
            }

            val enqueued = outcome as EnqueueOutcome.Enqueued
            if (enqueued.interruptActiveStart) {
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

            return runCatching {
                WorkManager.getInstance(appContext).enqueue(request)
                true
            }.getOrElse {
                // Roll back so the user's retry is never silently deduplicated as "already queued".
                queue.rollback(enqueued.id)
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
