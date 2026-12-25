package com.aminechraibi.freellmapicompanion.widget

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.aminechraibi.freellmapicompanion.FreeLLMApplication

/**
 * Lifecycle-safe WorkManager worker for executing Start/Stop/Restart/Toggle/Refresh
 * actions triggered from Jetpack Glance widgets outside the short BroadcastReceiver window.
 */
class WidgetCommandWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? FreeLLMApplication ?: return Result.success()
        val command = inputData.getString(KEY_COMMAND) ?: return Result.success()
        val settings = app.container.settingsRepository.getSettings()
        val repo = app.container.serverRepository

        when (command) {
            CMD_START -> repo.startServer(settings)
            CMD_STOP -> repo.stopServer(settings)
            CMD_RESTART -> repo.restartServer(settings)
            CMD_TOGGLE -> repo.toggleServer(settings)
            CMD_REFRESH -> repo.refreshStatus(settings)
        }

        WidgetUpdateHelper.updateAllWidgets(applicationContext)
        return Result.success()
    }

    companion object {
        const val KEY_COMMAND = "widget_command"
        const val CMD_START = "start"
        const val CMD_STOP = "stop"
        const val CMD_RESTART = "restart"
        const val CMD_TOGGLE = "toggle"
        const val CMD_REFRESH = "refresh"

        private const val UNIQUE_WORK_NAME = "freellmapi_widget_command"

        fun enqueue(context: Context, command: String) {
            val data = Data.Builder()
                .putString(KEY_COMMAND, command)
                .build()

            val request = OneTimeWorkRequestBuilder<WidgetCommandWorker>()
                .setInputData(data)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()

            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.KEEP, request)
        }
    }
}
