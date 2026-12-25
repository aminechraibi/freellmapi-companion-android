package com.aminechraibi.freellmapicompanion.widget

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity as actionStartIntentActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.aminechraibi.freellmapicompanion.MainActivity
import com.aminechraibi.freellmapicompanion.R
import com.aminechraibi.freellmapicompanion.data.model.EndpointStatus
import com.aminechraibi.freellmapicompanion.data.model.NetworkMode
import com.aminechraibi.freellmapicompanion.data.model.ServerSnapshot
import com.aminechraibi.freellmapicompanion.data.model.ServerState
import com.aminechraibi.freellmapicompanion.data.model.ThemeMode
import com.aminechraibi.freellmapicompanion.data.model.WidgetConfig
import com.aminechraibi.freellmapicompanion.data.model.WidgetDensity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class WidgetPalette(
    val background: Color,
    val surfaceElevated: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val onAccent: Color,
    val divider: Color
)

private fun resolveWidgetPalette(context: Context, config: WidgetConfig): WidgetPalette {
    val systemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    val isDark = when (config.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val alpha = (config.backgroundOpacityPercent / 100f).coerceIn(0.5f, 1f)
    val accentColor = Color(if (isDark) config.accentPreset.darkHex else config.accentPreset.lightHex)

    return if (isDark) {
        WidgetPalette(
            background = Color(0xFF14181E).copy(alpha = alpha),
            surfaceElevated = Color(0xFF1E242D),
            textPrimary = Color(0xFFF1F5F9),
            textSecondary = Color(0xFF94A3B8),
            accent = accentColor,
            onAccent = Color(0xFF0A0F14),
            divider = Color(0xFF2B3442)
        )
    } else {
        WidgetPalette(
            background = Color(0xFFFFFFFF).copy(alpha = alpha),
            surfaceElevated = Color(0xFFF1F5F9),
            textPrimary = Color(0xFF0F172A),
            textSecondary = Color(0xFF64748B),
            accent = accentColor,
            onAccent = Color(0xFFFFFFFF),
            divider = Color(0xFFE2E8F0)
        )
    }
}

private fun statusColor(state: ServerState): Color = when (state) {
    ServerState.RUNNING -> Color(0xFF10B981)
    ServerState.PARTIALLY_AVAILABLE -> Color(0xFFF97316)
    ServerState.STARTING, ServerState.STOPPING, ServerState.CHECKING -> Color(0xFFF59E0B)
    ServerState.STOPPED, ServerState.UNKNOWN -> Color(0xFF64748B)
    ServerState.ERROR, ServerState.PERMISSION_REQUIRED, ServerState.TERMUX_UNAVAILABLE, ServerState.NOT_INSTALLED ->
        Color(0xFFEF4444)
}

private fun endpointColor(status: EndpointStatus): Color = when (status) {
    EndpointStatus.ONLINE -> Color(0xFF10B981)
    EndpointStatus.AUTH_REQUIRED -> Color(0xFFF59E0B)
    EndpointStatus.PROVIDER_ERROR -> Color(0xFFF97316)
    EndpointStatus.OFFLINE -> Color(0xFFEF4444)
    EndpointStatus.UNKNOWN -> Color(0xFF64748B)
}

private fun formatShortTime(epochMs: Long?): String {
    if (epochMs == null || epochMs <= 0L) return "Never"
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(epochMs))
}

private fun dashboardLaunchAction(url: String): androidx.glance.action.Action {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return actionStartIntentActivity(intent)
}

private fun retryInAppAction(context: Context, command: String): androidx.glance.action.Action {
    return actionStartIntentActivity(WidgetFallbackNotifier.buildRetryActivityIntent(context, command))
}

private fun openSetupAction(context: Context): androidx.glance.action.Action {
    val intent = Intent(context, MainActivity::class.java).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        putExtra(MainActivity.EXTRA_OPEN_SETUP, true)
    }
    return actionStartIntentActivity(intent)
}

@Composable
private fun WidgetActionPill(
    label: String,
    backgroundColor: Color,
    textColor: Color,
    compact: Boolean,
    modifier: GlanceModifier = GlanceModifier,
    onClick: androidx.glance.action.Action
) {
    Box(
        modifier = modifier
            .cornerRadius(10.dp)
            .background(ColorProvider(backgroundColor))
            .clickable(onClick)
            .padding(horizontal = if (compact) 8.dp else 10.dp, vertical = if (compact) 6.dp else 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = TextStyle(
                color = ColorProvider(textColor),
                fontSize = if (compact) 11.sp else 12.sp,
                fontWeight = FontWeight.Medium
            ),
            maxLines = 1
        )
    }
}

/* ==================== 1. COMPACT 2×1 WIDGET ==================== */

class CompactWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val store = WidgetStateStore(context)
        provideContent {
            val snapshot = store.readSnapshot()
            val config = store.readConfig()
            val fallbackCmd = store.readBackgroundFallbackCommand()
            val palette = resolveWidgetPalette(context, config)
            val compact = config.density == WidgetDensity.COMPACT
            val pad = if (compact) 8.dp else 12.dp

            Row(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .cornerRadius(config.cornerRadiusDp.dp)
                    .background(ColorProvider(palette.background))
                    .padding(horizontal = pad, vertical = if (compact) 6.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = GlanceModifier
                        .defaultWeight()
                        .clickable(
                            if (fallbackCmd != null) {
                                retryInAppAction(context, fallbackCmd)
                            } else {
                                actionRunCallback<RefreshStatusWidgetAction>()
                            }
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = GlanceModifier
                            .size(10.dp)
                            .cornerRadius(5.dp)
                            .background(ColorProvider(statusColor(snapshot.state)))
                    ) {}
                    Spacer(GlanceModifier.width(8.dp))
                    Column {
                        Text(
                            text = if (config.showLabels) "FreeLLMAPI" else snapshot.state.label,
                            style = TextStyle(
                                color = ColorProvider(palette.textPrimary),
                                fontSize = if (compact) 12.sp else 13.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                        if (config.showLabels) {
                            Text(
                                text = if (fallbackCmd != null) {
                                    "Tap to retry ${WidgetFallbackNotifier.commandLabel(fallbackCmd)}"
                                } else {
                                    snapshot.state.label
                                },
                                style = TextStyle(
                                    color = ColorProvider(if (fallbackCmd != null) Color(0xFFF59E0B) else palette.textSecondary),
                                    fontSize = 10.sp
                                ),
                                maxLines = 1
                            )
                        }
                    }
                }
                Spacer(GlanceModifier.width(6.dp))
                val isActive = snapshot.state.isOnlineOrPartial
                val needsSetup = fallbackCmd == null && snapshot.state.isSetupBlocker
                WidgetActionPill(
                    label = when {
                        fallbackCmd != null -> "Open"
                        needsSetup -> "Setup"
                        isActive -> "Stop"
                        else -> "Start"
                    },
                    backgroundColor = when {
                        fallbackCmd != null || needsSetup -> Color(0xFFF59E0B).copy(alpha = 0.2f)
                        isActive -> Color(0xFFEF4444).copy(alpha = 0.18f)
                        else -> palette.accent
                    },
                    textColor = when {
                        fallbackCmd != null || needsSetup -> Color(0xFFF59E0B)
                        isActive -> Color(0xFFEF4444)
                        else -> palette.onAccent
                    },
                    compact = true,
                    onClick = when {
                        fallbackCmd != null -> retryInAppAction(context, fallbackCmd)
                        needsSetup -> openSetupAction(context)
                        else -> actionRunCallback<ToggleServerWidgetAction>()
                    }
                )
            }
        }
    }
}

/* ==================== 2. STANDARD 4×2 WIDGET ==================== */

class StandardWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val store = WidgetStateStore(context)
        provideContent {
            val snapshot = store.readSnapshot()
            val config = store.readConfig()
            val fallbackCmd = store.readBackgroundFallbackCommand()
            val palette = resolveWidgetPalette(context, config)
            val compact = config.density == WidgetDensity.COMPACT
            val pad = if (compact) 10.dp else 14.dp

            Column(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .cornerRadius(config.cornerRadiusDp.dp)
                    .background(ColorProvider(palette.background))
                    .padding(pad)
            ) {
                // Header
                Row(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .clickable(actionStartActivity<MainActivity>()),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_gateway_logo),
                        contentDescription = "FreeLLMAPI",
                        modifier = GlanceModifier.size(22.dp)
                    )
                    Spacer(GlanceModifier.width(8.dp))
                    Column(modifier = GlanceModifier.defaultWeight()) {
                        Text(
                            text = "FreeLLMAPI",
                            style = TextStyle(
                                color = ColorProvider(palette.textPrimary),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                        if (config.showIpAndPort) {
                            val host = snapshot.localIpAddress?.takeIf { snapshot.networkMode == NetworkMode.LAN } ?: "localhost"
                            Text(
                                text = "$host:${snapshot.apiPort}",
                                style = TextStyle(
                                    color = ColorProvider(palette.textSecondary),
                                    fontSize = 11.sp
                                ),
                                maxLines = 1
                            )
                        }
                    }
                    Row(
                        modifier = GlanceModifier
                            .cornerRadius(99.dp)
                            .background(ColorProvider(statusColor(snapshot.state).copy(alpha = 0.16f)))
                            .clickable(actionRunCallback<RefreshStatusWidgetAction>())
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = GlanceModifier
                                .size(7.dp)
                                .cornerRadius(4.dp)
                                .background(ColorProvider(statusColor(snapshot.state)))
                        ) {}
                        Spacer(GlanceModifier.width(5.dp))
                        Text(
                            text = snapshot.state.label,
                            style = TextStyle(
                                color = ColorProvider(palette.textPrimary),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            maxLines = 1
                        )
                    }
                }

                Spacer(GlanceModifier.defaultWeight())

                // Action Row
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WidgetActionPill(
                        label = "Start",
                        backgroundColor = palette.accent,
                        textColor = palette.onAccent,
                        compact = compact,
                        modifier = GlanceModifier.defaultWeight(),
                        onClick = actionRunCallback<StartServerWidgetAction>()
                    )
                    Spacer(GlanceModifier.width(6.dp))
                    WidgetActionPill(
                        label = "Stop",
                        backgroundColor = palette.surfaceElevated,
                        textColor = palette.textPrimary,
                        compact = compact,
                        modifier = GlanceModifier.defaultWeight(),
                        onClick = actionRunCallback<StopServerWidgetAction>()
                    )
                    Spacer(GlanceModifier.width(6.dp))
                    WidgetActionPill(
                        label = "Restart",
                        backgroundColor = palette.surfaceElevated,
                        textColor = palette.textPrimary,
                        compact = compact,
                        modifier = GlanceModifier.defaultWeight(),
                        onClick = actionRunCallback<RestartServerWidgetAction>()
                    )
                    Spacer(GlanceModifier.width(6.dp))
                    WidgetActionPill(
                        label = "UI",
                        backgroundColor = palette.surfaceElevated,
                        textColor = palette.accent,
                        compact = compact,
                        onClick = dashboardLaunchAction(snapshot.activeDashboardUrl)
                    )
                }

                if (fallbackCmd != null) {
                    Spacer(GlanceModifier.height(6.dp))
                    Text(
                        text = "Blocked in background · Tap to retry ${WidgetFallbackNotifier.commandLabel(fallbackCmd)}",
                        style = TextStyle(
                            color = ColorProvider(Color(0xFFF59E0B)),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 1,
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .clickable(retryInAppAction(context, fallbackCmd))
                    )
                } else if (snapshot.state.isSetupBlocker) {
                    Spacer(GlanceModifier.height(6.dp))
                    Text(
                        text = "${snapshot.state.label} · Tap to open Setup Wizard",
                        style = TextStyle(
                            color = ColorProvider(Color(0xFFF59E0B)),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 1,
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .clickable(openSetupAction(context))
                    )
                } else if (config.showLastChecked) {
                    Spacer(GlanceModifier.height(6.dp))
                    Text(
                        text = "Checked ${formatShortTime(snapshot.lastCheckedEpochMs)}",
                        style = TextStyle(
                            color = ColorProvider(palette.textSecondary),
                            fontSize = 10.sp
                        ),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/* ==================== 3. EXTENDED 4×3 WIDGET ==================== */

class ExtendedWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val store = WidgetStateStore(context)
        provideContent {
            val snapshot = store.readSnapshot()
            val config = store.readConfig()
            val fallbackCmd = store.readBackgroundFallbackCommand()
            val palette = resolveWidgetPalette(context, config)
            val compact = config.density == WidgetDensity.COMPACT
            val pad = if (compact) 12.dp else 16.dp

            Column(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .cornerRadius(config.cornerRadiusDp.dp)
                    .background(ColorProvider(palette.background))
                    .padding(pad)
            ) {
                // Header with LAN badge
                Row(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .clickable(actionStartActivity<MainActivity>()),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_gateway_logo),
                        contentDescription = "FreeLLMAPI",
                        modifier = GlanceModifier.size(24.dp)
                    )
                    Spacer(GlanceModifier.width(8.dp))
                    Column(modifier = GlanceModifier.defaultWeight()) {
                        Text(
                            text = "FreeLLMAPI Companion",
                            style = TextStyle(
                                color = ColorProvider(palette.textPrimary),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                        if (config.showIpAndPort) {
                            Text(
                                text = snapshot.activeApiUrl,
                                style = TextStyle(
                                    color = ColorProvider(palette.textSecondary),
                                    fontSize = 11.sp
                                ),
                                maxLines = 1
                            )
                        }
                    }
                    Box(
                        modifier = GlanceModifier
                            .cornerRadius(8.dp)
                            .background(
                                ColorProvider(
                                    if (snapshot.networkMode == NetworkMode.LAN) {
                                        Color(0xFFF59E0B).copy(alpha = 0.2f)
                                    } else {
                                        palette.surfaceElevated
                                    }
                                )
                            )
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = if (snapshot.networkMode == NetworkMode.LAN) "LAN" else "LOCAL",
                            style = TextStyle(
                                color = ColorProvider(
                                    if (snapshot.networkMode == NetworkMode.LAN) Color(0xFFF59E0B) else palette.textSecondary
                                ),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                    }
                }

                Spacer(GlanceModifier.height(10.dp))

                // Separate Dashboard & API status strip
                if (config.showEndpointBreakdown) {
                    Row(
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .cornerRadius(12.dp)
                            .background(ColorProvider(palette.surfaceElevated))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        EndpointMiniStatus(
                            label = "Dashboard :${snapshot.dashboardPort}",
                            status = snapshot.dashboardHealth.status,
                            palette = palette,
                            modifier = GlanceModifier.defaultWeight()
                        )
                        Spacer(GlanceModifier.width(8.dp))
                        EndpointMiniStatus(
                            label = "API :${snapshot.apiPort}",
                            status = snapshot.apiHealth.status,
                            palette = palette,
                            modifier = GlanceModifier.defaultWeight()
                        )
                    }
                }

                Spacer(GlanceModifier.defaultWeight())

                // Primary control row
                Row(modifier = GlanceModifier.fillMaxWidth()) {
                    WidgetActionPill(
                        label = "Start",
                        backgroundColor = palette.accent,
                        textColor = palette.onAccent,
                        compact = compact,
                        modifier = GlanceModifier.defaultWeight(),
                        onClick = actionRunCallback<StartServerWidgetAction>()
                    )
                    Spacer(GlanceModifier.width(6.dp))
                    WidgetActionPill(
                        label = "Stop",
                        backgroundColor = palette.surfaceElevated,
                        textColor = palette.textPrimary,
                        compact = compact,
                        modifier = GlanceModifier.defaultWeight(),
                        onClick = actionRunCallback<StopServerWidgetAction>()
                    )
                    Spacer(GlanceModifier.width(6.dp))
                    WidgetActionPill(
                        label = "Restart",
                        backgroundColor = palette.surfaceElevated,
                        textColor = palette.textPrimary,
                        compact = compact,
                        modifier = GlanceModifier.defaultWeight(),
                        onClick = actionRunCallback<RestartServerWidgetAction>()
                    )
                }

                Spacer(GlanceModifier.height(6.dp))

                // Secondary utility row
                Row(modifier = GlanceModifier.fillMaxWidth()) {
                    WidgetActionPill(
                        label = "Dashboard",
                        backgroundColor = palette.surfaceElevated,
                        textColor = palette.accent,
                        compact = compact,
                        modifier = GlanceModifier.defaultWeight(),
                        onClick = dashboardLaunchAction(snapshot.activeDashboardUrl)
                    )
                    Spacer(GlanceModifier.width(6.dp))
                    WidgetActionPill(
                        label = "Copy API",
                        backgroundColor = palette.surfaceElevated,
                        textColor = palette.textPrimary,
                        compact = compact,
                        modifier = GlanceModifier.defaultWeight(),
                        onClick = actionRunCallback<CopyApiUrlWidgetAction>()
                    )
                    Spacer(GlanceModifier.width(6.dp))
                    WidgetActionPill(
                        label = "Refresh",
                        backgroundColor = palette.surfaceElevated,
                        textColor = palette.textPrimary,
                        compact = compact,
                        modifier = GlanceModifier.defaultWeight(),
                        onClick = actionRunCallback<RefreshStatusWidgetAction>()
                    )
                }

                if (fallbackCmd != null) {
                    Spacer(GlanceModifier.height(6.dp))
                    Text(
                        text = "Blocked in background · Tap to open & retry ${WidgetFallbackNotifier.commandLabel(fallbackCmd)}",
                        style = TextStyle(
                            color = ColorProvider(Color(0xFFF59E0B)),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 1,
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .clickable(retryInAppAction(context, fallbackCmd))
                    )
                } else if (snapshot.state.isSetupBlocker) {
                    Spacer(GlanceModifier.height(6.dp))
                    Text(
                        text = "${snapshot.state.label} · Tap to open Setup Wizard",
                        style = TextStyle(
                            color = ColorProvider(Color(0xFFF59E0B)),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 1,
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .clickable(openSetupAction(context))
                    )
                } else if (config.showLastChecked) {
                    Spacer(GlanceModifier.height(6.dp))
                    Row(modifier = GlanceModifier.fillMaxWidth()) {
                        Text(
                            text = snapshot.state.label,
                            style = TextStyle(
                                color = ColorProvider(statusColor(snapshot.state)),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            maxLines = 1
                        )
                        Spacer(GlanceModifier.defaultWeight())
                        Text(
                            text = "Updated ${formatShortTime(snapshot.lastCheckedEpochMs)}",
                            style = TextStyle(
                                color = ColorProvider(palette.textSecondary),
                                fontSize = 10.sp
                            ),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EndpointMiniStatus(
    label: String,
    status: EndpointStatus,
    palette: WidgetPalette,
    modifier: GlanceModifier = GlanceModifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = TextStyle(color = ColorProvider(palette.textSecondary), fontSize = 10.sp),
            maxLines = 1
        )
        Spacer(GlanceModifier.height(2.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = GlanceModifier
                    .size(7.dp)
                    .cornerRadius(4.dp)
                    .background(ColorProvider(endpointColor(status)))
            ) {}
            Spacer(GlanceModifier.width(4.dp))
            Text(
                text = status.label,
                style = TextStyle(
                    color = ColorProvider(palette.textPrimary),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                ),
                maxLines = 1
            )
        }
    }
}

/* ==================== 4. INDIVIDUAL 1×1 WIDGETS ==================== */

abstract class SingleTileWidget(
    private val title: String,
    private val shortGlyph: String,
    private val useAccent: Boolean,
    private val useStatusColor: Boolean = false
) : GlanceAppWidget() {
    abstract fun tileAction(): androidx.glance.action.Action

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val store = WidgetStateStore(context)
        provideContent {
            val snapshot = store.readSnapshot()
            val config = store.readConfig()
            val palette = resolveWidgetPalette(context, config)
            val bg = when {
                useAccent -> palette.accent
                else -> palette.background
            }
            val fg = if (useAccent) palette.onAccent else palette.textPrimary
            val indicator = if (useStatusColor) statusColor(snapshot.state) else fg

            Column(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .cornerRadius(config.cornerRadiusDp.dp)
                    .background(ColorProvider(bg))
                    .clickable(tileAction())
                    .padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (useStatusColor) {
                    Box(
                        modifier = GlanceModifier
                            .size(16.dp)
                            .cornerRadius(8.dp)
                            .background(ColorProvider(indicator))
                    ) {}
                } else {
                    Text(
                        text = shortGlyph,
                        style = TextStyle(
                            color = ColorProvider(fg),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                }
                if (config.showLabels) {
                    Spacer(GlanceModifier.height(2.dp))
                    Text(
                        text = if (useStatusColor) snapshot.state.label.take(7) else title,
                        style = TextStyle(
                            color = ColorProvider(if (useAccent) palette.onAccent else palette.textSecondary),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

class StartActionWidget : SingleTileWidget("Start", "▶", useAccent = true) {
    override fun tileAction() = actionRunCallback<StartServerWidgetAction>()
}

class StopActionWidget : SingleTileWidget("Stop", "■", useAccent = false) {
    override fun tileAction() = actionRunCallback<StopServerWidgetAction>()
}

class RestartActionWidget : SingleTileWidget("Restart", "↻", useAccent = false) {
    override fun tileAction() = actionRunCallback<RestartServerWidgetAction>()
}

class DashboardActionWidget : SingleTileWidget("UI", "↗", useAccent = false) {
    override fun tileAction(): androidx.glance.action.Action {
        return actionStartActivity<MainActivity>()
    }

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val store = WidgetStateStore(context)
        val url = store.readSnapshot().activeDashboardUrl
        provideContent {
            val config = store.readConfig()
            val palette = resolveWidgetPalette(context, config)
            Column(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .cornerRadius(config.cornerRadiusDp.dp)
                    .background(ColorProvider(palette.background))
                    .clickable(dashboardLaunchAction(url))
                    .padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "↗",
                    style = TextStyle(
                        color = ColorProvider(palette.textPrimary),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1
                )
                if (config.showLabels) {
                    Spacer(GlanceModifier.height(2.dp))
                    Text(
                        text = "UI",
                        style = TextStyle(
                            color = ColorProvider(palette.textSecondary),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

class StatusActionWidget : SingleTileWidget("Status", "●", useAccent = false, useStatusColor = true) {
    override fun tileAction() = actionRunCallback<RefreshStatusWidgetAction>()
}

/* ==================== GLANCE RECEIVERS ==================== */

class CompactWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CompactWidget()
}

class StandardWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StandardWidget()
}

class ExtendedWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ExtendedWidget()
}

class StartActionWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StartActionWidget()
}

class StopActionWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StopActionWidget()
}

class RestartActionWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = RestartActionWidget()
}

class DashboardActionWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DashboardActionWidget()
}

class StatusActionWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StatusActionWidget()
}
