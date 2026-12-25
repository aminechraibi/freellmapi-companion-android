package com.aminechraibi.freellmapicompanion.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

enum class WidgetType(val label: String, val sizeLabel: String, val receiverClass: Class<*>) {
    COMPACT("Compact Status", "2×1", CompactWidgetReceiver::class.java),
    STANDARD("Control Panel", "4×2", StandardWidgetReceiver::class.java),
    EXTENDED("Extended Gateway", "4×3", ExtendedWidgetReceiver::class.java),
    ACTION_START("Quick Start", "1×1", StartActionWidgetReceiver::class.java),
    ACTION_STOP("Quick Stop", "1×1", StopActionWidgetReceiver::class.java),
    ACTION_RESTART("Quick Restart", "1×1", RestartActionWidgetReceiver::class.java),
    ACTION_DASHBOARD("Open Dashboard", "1×1", DashboardActionWidgetReceiver::class.java),
    ACTION_STATUS("Live Status", "1×1", StatusActionWidgetReceiver::class.java)
}

object WidgetUpdateHelper {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun updateAllWidgets(context: Context) {
        val appContext = context.applicationContext
        runCatching { CompactWidget().updateAll(appContext) }
        runCatching { StandardWidget().updateAll(appContext) }
        runCatching { ExtendedWidget().updateAll(appContext) }
        runCatching { StartActionWidget().updateAll(appContext) }
        runCatching { StopActionWidget().updateAll(appContext) }
        runCatching { RestartActionWidget().updateAll(appContext) }
        runCatching { DashboardActionWidget().updateAll(appContext) }
        runCatching { StatusActionWidget().updateAll(appContext) }
    }

    fun requestUpdateAsync(context: Context) {
        scope.launch { updateAllWidgets(context) }
    }

    fun isPinSupported(context: Context): Boolean {
        val manager = context.getSystemService(AppWidgetManager::class.java) ?: return false
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager.isRequestPinAppWidgetSupported
    }

    fun requestPinWidget(context: Context, type: WidgetType): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val manager = context.getSystemService(AppWidgetManager::class.java) ?: return false
        if (!manager.isRequestPinAppWidgetSupported) return false
        val provider = ComponentName(context, type.receiverClass)
        return runCatching {
            manager.requestPinAppWidget(provider, null, null)
        }.getOrDefault(false)
    }
}
