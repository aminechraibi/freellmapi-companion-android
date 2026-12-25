package com.example

import android.app.Application
import android.content.Context
import com.example.data.logs.DiagnosticLogger
import com.example.data.prefs.SettingsRepository
import com.example.domain.ServerRepository
import com.example.network.LocalHttpGatewayClient
import com.example.network.NetworkMonitor
import com.example.termux.RealTermuxGateway
import com.example.widget.WidgetStateStore
import com.example.widget.WidgetUpdateHelper

class AppContainer(private val context: Context) {
    val settingsRepository = SettingsRepository(context)
    val diagnosticLogger = DiagnosticLogger(context)
    val networkMonitor = NetworkMonitor(context)
    val termuxGateway = RealTermuxGateway(context)
    val httpClient = LocalHttpGatewayClient()
    val widgetStateStore = WidgetStateStore(context)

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
