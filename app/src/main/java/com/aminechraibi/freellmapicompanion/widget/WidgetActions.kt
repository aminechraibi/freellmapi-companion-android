package com.aminechraibi.freellmapicompanion.widget

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Lightweight, non-blocking Glance ActionCallbacks.
 * Long-running server operations are enqueued onto WorkManager (WidgetCommandWorker)
 * so they never exceed BroadcastReceiver execution limits.
 * Dashboard launching uses Glance's native actionStartActivity() directly.
 */
class StartServerWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetCommandWorker.enqueue(context, WidgetCommandWorker.CMD_START)
    }
}

class StopServerWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetCommandWorker.enqueue(context, WidgetCommandWorker.CMD_STOP)
    }
}

class RestartServerWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetCommandWorker.enqueue(context, WidgetCommandWorker.CMD_RESTART)
    }
}

class ToggleServerWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetCommandWorker.enqueue(context, WidgetCommandWorker.CMD_TOGGLE)
    }
}

class RefreshStatusWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetCommandWorker.enqueue(context, WidgetCommandWorker.CMD_REFRESH)
    }
}

class CopyApiUrlWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val store = WidgetStateStore(context)
        val url = store.readSnapshot().activeApiUrl
        withContext(Dispatchers.Main) {
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText("FreeLLMAPI Base URL", url))
            Toast.makeText(context, "Copied $url", Toast.LENGTH_SHORT).show()
        }
    }
}
