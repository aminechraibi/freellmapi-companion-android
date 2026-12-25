package com.aminechraibi.freellmapicompanion.widget

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.aminechraibi.freellmapicompanion.MainActivity
import com.aminechraibi.freellmapicompanion.R

/**
 * Provides a reliable, user-visible fallback when Android 8+ / Samsung One UI / Android 17
 * blocks starting Termux's RunCommandService from a background widget worker.
 *
 * Always persists the pending fallback command into WidgetStateStore so home-screen widgets
 * display an interactive "Tap to open & retry" affordance even if notifications are denied,
 * and posts an actionable local notification whenever notification permission is enabled.
 */
object WidgetFallbackNotifier {
    const val CHANNEL_ID = "widget_background_fallback"
    const val NOTIFICATION_ID = 4102

    fun commandLabel(command: String): String = when (command) {
        WidgetCommandWorker.CMD_START -> "Start"
        WidgetCommandWorker.CMD_STOP -> "Stop"
        WidgetCommandWorker.CMD_RESTART -> "Restart"
        WidgetCommandWorker.CMD_TOGGLE -> "Toggle"
        WidgetCommandWorker.CMD_REFRESH -> "Refresh"
        else -> "Run"
    }

    fun buildRetryActivityIntent(context: Context, command: String): Intent {
        return Intent(context, MainActivity::class.java).apply {
            action = "com.aminechraibi.freellmapicompanion.ACTION_RETRY_WIDGET_COMMAND"
            data = Uri.parse("freellmapi://widget-retry/$command")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(WidgetCommandWorker.KEY_COMMAND, command)
        }
    }

    fun buildBatterySettingsIntent(context: Context): Intent {
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun showBackgroundBlockedFallback(
        context: Context,
        command: String,
        errorMessage: String?
    ): Boolean {
        val appContext = context.applicationContext
        val label = commandLabel(command)
        val detail = errorMessage?.takeIf { it.isNotBlank() }
            ?: "Android blocked $label in the background. Tap to open FreeLLMAPI Companion and retry."

        // 1. Always persist fallback for widget UI display (works even with notifications disabled)
        WidgetStateStore(appContext).saveBackgroundFallback(command, detail)

        // 2. Post actionable local notification when allowed
        ensureChannel(appContext)
        if (!canPostNotifications(appContext)) return false

        val retryIntent = buildRetryActivityIntent(appContext, command)
        val retryPendingIntent = PendingIntent.getActivity(
            appContext,
            RETRY_REQUEST_CODE,
            retryIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val batteryPendingIntent = PendingIntent.getActivity(
            appContext,
            BATTERY_REQUEST_CODE,
            buildBatterySettingsIntent(appContext),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_gateway_logo)
            .setContentTitle("$label blocked in background")
            .setContentText("Tap to open FreeLLMAPI Companion and run $label.")
            .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(retryPendingIntent)
            .addAction(0, "Open & $label", retryPendingIntent)
            .addAction(0, "Battery Settings", batteryPendingIntent)
            .build()

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    appContext,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                false
            } else {
                NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID, notification)
                true
            }
        } catch (_: SecurityException) {
            false
        }
    }

    fun clearFallback(context: Context) {
        val appContext = context.applicationContext
        WidgetStateStore(appContext).clearBackgroundFallback()
        runCatching {
            NotificationManagerCompat.from(appContext).cancel(NOTIFICATION_ID)
        }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_fallback_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notification_channel_fallback_desc)
        }
        manager.createNotificationChannel(channel)
    }

    private const val RETRY_REQUEST_CODE = 4103
    private const val BATTERY_REQUEST_CODE = 4104
}
