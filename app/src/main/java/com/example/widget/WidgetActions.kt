package com.example.widget

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import com.example.FreeLLMApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Glance ActionCallbacks invoking real Repository commands, refreshing widgets immediately.
 */
class StartServerWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = context.applicationContext as? FreeLLMApplication ?: return
        val settings = app.container.settingsRepository.getSettings()
        app.container.serverRepository.startServer(settings)
        WidgetUpdateHelper.updateAllWidgets(context)
    }
}

class StopServerWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = context.applicationContext as? FreeLLMApplication ?: return
        val settings = app.container.settingsRepository.getSettings()
        app.container.serverRepository.stopServer(settings)
        WidgetUpdateHelper.updateAllWidgets(context)
    }
}

class RestartServerWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = context.applicationContext as? FreeLLMApplication ?: return
        val settings = app.container.settingsRepository.getSettings()
        app.container.serverRepository.restartServer(settings)
        WidgetUpdateHelper.updateAllWidgets(context)
    }
}

class ToggleServerWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = context.applicationContext as? FreeLLMApplication ?: return
        val settings = app.container.settingsRepository.getSettings()
        val current = app.container.serverRepository.snapshot.value.state
        if (current.isOnlineOrPartial) {
            app.container.serverRepository.stopServer(settings)
        } else {
            app.container.serverRepository.startServer(settings)
        }
        WidgetUpdateHelper.updateAllWidgets(context)
    }
}

class RefreshStatusWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = context.applicationContext as? FreeLLMApplication ?: return
        val settings = app.container.settingsRepository.getSettings()
        app.container.serverRepository.refreshStatus(settings)
        WidgetUpdateHelper.updateAllWidgets(context)
    }
}

class OpenDashboardWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val store = WidgetStateStore(context)
        val url = store.readSnapshot().activeDashboardUrl
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        withContext(Dispatchers.Main) {
            runCatching { context.startActivity(intent) }.onFailure {
                Toast.makeText(context, "No browser found for $url", Toast.LENGTH_SHORT).show()
            }
        }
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
