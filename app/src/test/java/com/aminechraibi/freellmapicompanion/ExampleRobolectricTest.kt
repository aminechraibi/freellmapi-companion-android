package com.aminechraibi.freellmapicompanion

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.aminechraibi.freellmapicompanion.data.model.AccentPreset
import com.aminechraibi.freellmapicompanion.data.model.EndpointHealth
import com.aminechraibi.freellmapicompanion.data.model.EndpointStatus
import com.aminechraibi.freellmapicompanion.data.model.NetworkMode
import com.aminechraibi.freellmapicompanion.data.model.ServerSnapshot
import com.aminechraibi.freellmapicompanion.data.model.ServerState
import com.aminechraibi.freellmapicompanion.data.model.WidgetConfig
import com.aminechraibi.freellmapicompanion.network.LocalHttpGatewayClient
import com.aminechraibi.freellmapicompanion.termux.RealTermuxGateway
import com.aminechraibi.freellmapicompanion.termux.TermuxGateway
import com.aminechraibi.freellmapicompanion.widget.WidgetStateStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `app name matches FreeLLMAPI Companion`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("FreeLLMAPI Companion", context.getString(R.string.app_name))
    }

    @Test
    fun `run command intent uses official Termux contract`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val reply = PendingIntent.getBroadcast(
            context,
            1,
            Intent("test"),
            PendingIntent.FLAG_IMMUTABLE
        )
        val intent = RealTermuxGateway.buildRunCommandIntent(
            executablePath = TermuxGateway.TERMUX_SH_PATH,
            arguments = arrayOf("-c", "echo hi"),
            workingDirectory = "/data/data/com.termux/files/home/freellmapi",
            background = true,
            pendingIntent = reply
        )

        assertEquals(TermuxGateway.TERMUX_ACTION_RUN_COMMAND, intent.action)
        assertEquals(TermuxGateway.TERMUX_PACKAGE, intent.component?.packageName)
        assertEquals(TermuxGateway.TERMUX_SERVICE, intent.component?.className)
        assertEquals(true, intent.getBooleanExtra(TermuxGateway.EXTRA_BACKGROUND, false))
        assertEquals(
            "/data/data/com.termux/files/home/freellmapi",
            intent.getStringExtra(TermuxGateway.EXTRA_WORKDIR)
        )
    }

    @Test
    fun `widget state store round-trips snapshot and config`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = WidgetStateStore(context)
        val snapshot = ServerSnapshot(
            state = ServerState.RUNNING,
            dashboardHealth = EndpointHealth(EndpointStatus.ONLINE, 200, 14),
            apiHealth = EndpointHealth(EndpointStatus.AUTH_REQUIRED, 401, 18),
            localIpAddress = "192.168.1.99",
            dashboardPort = 5173,
            apiPort = 3001,
            networkMode = NetworkMode.LAN,
            lastCheckedEpochMs = 123456789L
        )
        val config = WidgetConfig(
            accentPreset = AccentPreset.INDIGO,
            backgroundOpacityPercent = 88,
            cornerRadiusDp = 24,
            showLabels = false
        )
        store.saveSnapshot(snapshot)
        store.saveConfig(config)

        val readSnap = store.readSnapshot()
        val readCfg = store.readConfig()

        assertEquals(ServerState.RUNNING, readSnap.state)
        assertEquals("192.168.1.99", readSnap.localIpAddress)
        assertEquals(EndpointStatus.AUTH_REQUIRED, readSnap.apiHealth.status)
        assertEquals(AccentPreset.INDIGO, readCfg.accentPreset)
        assertEquals(88, readCfg.backgroundOpacityPercent)
        assertFalse(readCfg.showLabels)
    }

    @Test
    fun `http client allows only local and private LAN hosts for cleartext`() {
        assertTrue(LocalHttpGatewayClient.isAllowedLocalHost("localhost"))
        assertTrue(LocalHttpGatewayClient.isAllowedLocalHost("127.0.0.1"))
        assertTrue(LocalHttpGatewayClient.isAllowedLocalHost("192.168.1.50"))
        assertTrue(LocalHttpGatewayClient.isAllowedLocalHost("10.0.0.12"))
        assertTrue(LocalHttpGatewayClient.isAllowedLocalHost("172.16.4.2"))
        assertFalse(LocalHttpGatewayClient.isAllowedLocalHost("example.com"))
        assertFalse(LocalHttpGatewayClient.isAllowedLocalHost("8.8.8.8"))
    }
}
