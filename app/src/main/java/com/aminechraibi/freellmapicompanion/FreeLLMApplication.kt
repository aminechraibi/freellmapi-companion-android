package com.aminechraibi.freellmapicompanion

import android.app.Application
import android.content.Context
import com.aminechraibi.freellmapicompanion.data.logs.DiagnosticLogger
import com.aminechraibi.freellmapicompanion.data.prefs.SettingsRepository
import com.aminechraibi.freellmapicompanion.domain.ServerRepository
import com.aminechraibi.freellmapicompanion.network.LocalHttpGatewayClient
import com.aminechraibi.freellmapicompanion.network.NetworkMonitor
import com.aminechraibi.freellmapicompanion.termux.RealTermuxGateway
import com.aminechraibi.freellmapicompanion.widget.WidgetCommandQueue
import com.aminechraibi.freellmapicompanion.widget.WidgetStateStore
import com.aminechraibi.freellmapicompanion.widget.WidgetUpdateHelper

class AppContainer(private val context: Context) {
    val settingsRepository = SettingsRepository(context)
    val diagnosticLogger = DiagnosticLogger(context)
    val networkMonitor = NetworkMonitor(context)
    val termuxGateway = RealTermuxGateway(context)
    val httpClient = LocalHttpGatewayClient()
    val widgetStateStore = WidgetStateStore(context)
    val widgetCommandQueue = WidgetCommandQueue(
        context.getSharedPreferences("freellmapi_widget_command_queue", Context.MODE_PRIVATE)
    )

    val serverRepository = ServerRepository(
        termux = termuxGateway,
        httpClient = httpClient,
        logger = diagnosticLogger,
        localIpProvider = { networkMonitor.getCurrentLocalIp() },
        onSnapshotChanged = { snapshot ->
            widgetStateStore.saveSnapshot(snapshot)
            WidgetUpdateHelper.updateAllWidgets(context)
        }
    )
}

class FreeLLMApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
