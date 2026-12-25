package com.aminechraibi.freellmapicompanion.domain

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.aminechraibi.freellmapicompanion.FreeLLMApplication
import java.util.concurrent.TimeUnit

/**
 * Optional battery-friendly WorkManager periodic status check.
 * Disabled by default (manual / event-driven refresh). Enforces Android's 15-minute minimum.
 */
class StatusCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? FreeLLMApplication ?: return Result.success()
        val settings = app.container.settingsRepository.getSettings()
        app.container.serverRepository.refreshStatus(settings)
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "freellmapi_periodic_status_check"

        fun schedule(context: Context, intervalMinutes: Int) {
            val wm = WorkManager.getInstance(context)
            if (intervalMinutes <= 0) {
                wm.cancelUniqueWork(WORK_NAME)
                return
            }
            val safeMinutes = intervalMinutes.coerceAtLeast(15).toLong()
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<StatusCheckWorker>(safeMinutes, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            wm.enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }
    }
}
