package com.aminechraibi.freellmapicompanion.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddToHomeScreen
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aminechraibi.freellmapicompanion.data.model.AccentPreset
import com.aminechraibi.freellmapicompanion.data.model.NetworkMode
import com.aminechraibi.freellmapicompanion.data.model.ServerSnapshot
import com.aminechraibi.freellmapicompanion.data.model.ThemeMode
import com.aminechraibi.freellmapicompanion.data.model.WidgetConfig
import com.aminechraibi.freellmapicompanion.data.model.WidgetDensity
import com.aminechraibi.freellmapicompanion.ui.components.HairlineCard
import com.aminechraibi.freellmapicompanion.ui.components.SectionHeader
import com.aminechraibi.freellmapicompanion.ui.components.endpointStatusColor
import com.aminechraibi.freellmapicompanion.ui.components.serverStateColor
import com.aminechraibi.freellmapicompanion.ui.theme.MonoFontFamily
import com.aminechraibi.freellmapicompanion.ui.theme.StatusAmber
import com.aminechraibi.freellmapicompanion.ui.theme.StatusRed
import com.aminechraibi.freellmapicompanion.widget.WidgetType
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WidgetsScreen(
    snapshot: ServerSnapshot,
    config: WidgetConfig,
    pinSupported: Boolean,
    onUpdateConfig: ((WidgetConfig) -> WidgetConfig) -> Unit,
    onPinWidget: (WidgetType) -> Unit,
    onUpdateRefreshInterval: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var showInstructions by remember { mutableStateOf(false) }

    if (showInstructions) {
        AlertDialog(
            onDismissRequest = { showInstructions = false },
            title = { Text("Add Widgets Manually") },
            text = {
                Text(
                    "If your launcher blocks one-tap pinning:\n\n" +
                        "1. Go to your home screen and touch & hold an empty area.\n" +
                        "2. Tap Widgets.\n" +
                        "3. Find FreeLLMAPI Companion.\n" +
                        "4. Drag Compact (2×1), Control (4×2), Extended (4×3), or any 1×1 shortcut onto your home screen.\n\n" +
                        "Tip for Samsung One UI: disable battery optimization for both Termux and FreeLLMAPI Companion if widget controls stall."
                )
            },
            confirmButton = {
                TextButton(onClick = { showInstructions = false }) { Text("Got it") }
            }
        )
    }

    val systemDark = isSystemInDarkTheme()
    val previewDark = when (config.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val previewBg = (if (previewDark) Color(0xFF14181E) else Color(0xFFFFFFFF))
        .copy(alpha = (config.backgroundOpacityPercent / 100f).coerceIn(0.5f, 1f))
    val previewElevated = if (previewDark) Color(0xFF1E242D) else Color(0xFFF1F5F9)
    val previewText = if (previewDark) Color(0xFFF1F5F9) else Color(0xFF0F172A)
    val previewSub = if (previewDark) Color(0xFF94A3B8) else Color(0xFF64748B)
    val previewAccent = Color(if (previewDark) config.accentPreset.darkHex else config.accentPreset.lightHex)
    val previewOnAccent = if (previewDark) Color(0xFF0A0F14) else Color.White

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Home-Screen Widgets",
                            style = MaterialTheme.typography.headlineMedium
                        )
                        Text(
                            text = "Jetpack Glance · live previews & customization",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { showInstructions = true },
                        modifier = Modifier.testTag("widget_help_button")
                    ) {
                        Icon(Icons.Outlined.HelpOutline, contentDescription = "Manual widget setup")
                    }
                }
            }

            // Live Previews
            item {
                SectionHeader("Compact 2×1", "Status indicator · Start/Stop toggle · Tap status to refresh")
                PreviewBackdrop {
                    WidgetPreviewCompact(
                        snapshot = snapshot,
                        config = config,
                        bg = previewBg,
                        text = previewText,
                        sub = previewSub,
                        accent = previewAccent,
                        onAccent = previewOnAccent
                    )
                }
                Spacer(Modifier.height(6.dp))
                PinRow(WidgetType.COMPACT, pinSupported, onPinWidget) { showInstructions = true }
            }

            item {
                SectionHeader("Standard 4×2", "IP & port · Start, Stop, Restart, Dashboard")
                PreviewBackdrop {
                    WidgetPreviewStandard(
                        snapshot = snapshot,
                        config = config,
                        bg = previewBg,
                        elevated = previewElevated,
                        text = previewText,
                        sub = previewSub,
                        accent = previewAccent,
                        onAccent = previewOnAccent
                    )
                }
                Spacer(Modifier.height(6.dp))
                PinRow(WidgetType.STANDARD, pinSupported, onPinWidget) { showInstructions = true }
            }

            item {
                SectionHeader("Extended 4×3", "Full controls · Dashboard/API status · LAN badge · Copy URL")
                PreviewBackdrop {
                    WidgetPreviewExtended(
                        snapshot = snapshot,
                        config = config,
                        bg = previewBg,
                        elevated = previewElevated,
                        text = previewText,
                        sub = previewSub,
                        accent = previewAccent,
                        onAccent = previewOnAccent
                    )
                }
                Spacer(Modifier.height(6.dp))
                PinRow(WidgetType.EXTENDED, pinSupported, onPinWidget) { showInstructions = true }
            }

            // Individual 1x1 shortcuts
            item {
                SectionHeader("Individual 1×1 Shortcuts", "Tap any tile to pin it to your home screen")
                val tiles = listOf(
                    WidgetType.ACTION_START to "▶",
                    WidgetType.ACTION_STOP to "■",
                    WidgetType.ACTION_RESTART to "↻",
                    WidgetType.ACTION_DASHBOARD to "↗",
                    WidgetType.ACTION_STATUS to "●"
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    tiles.forEach { (type, glyph) ->
                        val isStart = type == WidgetType.ACTION_START
                        val isStatus = type == WidgetType.ACTION_STATUS
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(64.dp)
                                .clickable { onPinWidget(type) }
                                .testTag("pin_tile_${type.name.lowercase()}"),
                            shape = RoundedCornerShape(config.cornerRadiusDp.dp.coerceAtMost(20.dp)),
                            color = if (isStart) previewAccent else previewBg,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                if (isStatus) {
                                    Box(
                                        Modifier
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(serverStateColor(snapshot.state))
                                    )
                                } else {
                                    Text(
                                        text = glyph,
                                        color = if (isStart) previewOnAccent else previewText,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 18.sp
                                    )
                                }
                                if (config.showLabels) {
                                    Text(
                                        text = type.label.removePrefix("Quick ").removePrefix("Open ").removePrefix("Live "),
                                        fontSize = 9.sp,
                                        color = if (isStart) previewOnAccent else previewSub,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Customization Panel
            item {
                SectionHeader("Appearance & Visibility")
                HairlineCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Theme", style = MaterialTheme.typography.titleSmall)
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            ThemeMode.entries.forEachIndexed { i, mode ->
                                SegmentedButton(
                                    selected = config.themeMode == mode,
                                    onClick = { onUpdateConfig { it.copy(themeMode = mode) } },
                                    shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size)
                                ) { Text(mode.label, maxLines = 1) }
                            }
                        }

                        Text("Accent color", style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AccentPreset.entries.forEach { preset ->
                                FilterChip(
                                    selected = config.accentPreset == preset,
                                    onClick = { onUpdateConfig { it.copy(accentPreset = preset) } },
                                    label = { Text(preset.label) },
                                    leadingIcon = {
                                        Box(
                                            Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(Color(preset.lightHex))
                                        )
                                    }
                                )
                            }
                        }

                        Text("Density", style = MaterialTheme.typography.titleSmall)
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            WidgetDensity.entries.forEachIndexed { i, density ->
                                SegmentedButton(
                                    selected = config.density == density,
                                    onClick = { onUpdateConfig { it.copy(density = density) } },
                                    shape = SegmentedButtonDefaults.itemShape(i, WidgetDensity.entries.size)
                                ) { Text(density.label, maxLines = 1) }
                            }
                        }

                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Background opacity", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "${config.backgroundOpacityPercent}%",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Slider(
                                value = config.backgroundOpacityPercent.toFloat(),
                                onValueChange = { value ->
                                    onUpdateConfig { it.copy(backgroundOpacityPercent = value.roundToInt()) }
                                },
                                valueRange = 50f..100f
                            )
                        }

                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Corner radius", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "${config.cornerRadiusDp} dp",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Slider(
                                value = config.cornerRadiusDp.toFloat(),
                                onValueChange = { value ->
                                    onUpdateConfig { it.copy(cornerRadiusDp = value.roundToInt()) }
                                },
                                valueRange = 8f..32f
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        SwitchSettingRow("Material You dynamic color", config.dynamicColor) { v ->
                            onUpdateConfig { it.copy(dynamicColor = v) }
                        }
                        SwitchSettingRow("Show labels", config.showLabels) { v ->
                            onUpdateConfig { it.copy(showLabels = v) }
                        }
                        SwitchSettingRow("Show IP & API port", config.showIpAndPort) { v ->
                            onUpdateConfig { it.copy(showIpAndPort = v) }
                        }
                        SwitchSettingRow("Show last check timestamp", config.showLastChecked) { v ->
                            onUpdateConfig { it.copy(showLastChecked = v) }
                        }
                        SwitchSettingRow("Show endpoint breakdown (4×3)", config.showEndpointBreakdown) { v ->
                            onUpdateConfig { it.copy(showEndpointBreakdown = v) }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Text("Periodic refresh (Android minimum 15m)", style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0 to "Manual", 15 to "15m", 30 to "30m", 60 to "60m").forEach { (mins, label) ->
                                FilterChip(
                                    selected = config.refreshIntervalMinutes == mins,
                                    onClick = { onUpdateRefreshInterval(mins) },
                                    label = { Text(label) }
                                )
                            }
                        }
                        Text(
                            text = "Manual & event-driven updates consume the least battery. Android WorkManager schedules periodic refreshes opportunistically.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewBackdrop(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
            .padding(14.dp),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun PinRow(
    type: WidgetType,
    pinSupported: Boolean,
    onPinWidget: (WidgetType) -> Unit,
    onShowInstructions: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End
    ) {
        OutlinedButton(
            onClick = { if (pinSupported) onPinWidget(type) else onShowInstructions() },
            modifier = Modifier.testTag("pin_widget_${type.name.lowercase()}")
        ) {
            Icon(Icons.Outlined.AddToHomeScreen, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (pinSupported) "Add ${type.sizeLabel} to Home" else "How to Add ${type.sizeLabel}")
        }
    }
}

@Composable
private fun SwitchSettingRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun WidgetPreviewCompact(
    snapshot: ServerSnapshot,
    config: WidgetConfig,
    bg: Color,
    text: Color,
    sub: Color,
    accent: Color,
    onAccent: Color
) {
    val isActive = snapshot.state.isOnlineOrPartial
    Surface(
        modifier = Modifier.widthIn(max = 260.dp).fillMaxWidth(),
        shape = RoundedCornerShape(config.cornerRadiusDp.dp),
        color = bg,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(serverStateColor(snapshot.state))
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (config.showLabels) "FreeLLMAPI" else snapshot.state.label,
                    color = text,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    maxLines = 1
                )
                if (config.showLabels) {
                    Text(snapshot.state.label, color = sub, fontSize = 11.sp, maxLines = 1)
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isActive) StatusRed.copy(alpha = 0.16f) else accent)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (isActive) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                        contentDescription = null,
                        tint = if (isActive) StatusRed else onAccent,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(2.dp))
                    Text(
                        text = if (isActive) "Stop" else "Start",
                        color = if (isActive) StatusRed else onAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun WidgetPreviewStandard(
    snapshot: ServerSnapshot,
    config: WidgetConfig,
    bg: Color,
    elevated: Color,
    text: Color,
    sub: Color,
    accent: Color,
    onAccent: Color
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(config.cornerRadiusDp.dp),
        color = bg,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("FreeLLMAPI", color = text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    if (config.showIpAndPort) {
                        val host = snapshot.localIpAddress?.takeIf { snapshot.networkMode == NetworkMode.LAN } ?: "localhost"
                        Text(
                            "$host:${snapshot.apiPort}",
                            color = sub,
                            fontSize = 11.sp,
                            fontFamily = MonoFontFamily
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(serverStateColor(snapshot.state).copy(alpha = 0.16f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(serverStateColor(snapshot.state))
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(snapshot.state.label, color = text, fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                PreviewPill("Start", accent, onAccent, Modifier.weight(1f))
                PreviewPill("Stop", elevated, text, Modifier.weight(1f))
                PreviewPill("Restart", elevated, text, Modifier.weight(1f))
                PreviewPill("UI", elevated, accent)
            }
            if (config.showLastChecked) {
                Spacer(Modifier.height(6.dp))
                Text("Checked on resume / event", color = sub, fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun WidgetPreviewExtended(
    snapshot: ServerSnapshot,
    config: WidgetConfig,
    bg: Color,
    elevated: Color,
    text: Color,
    sub: Color,
    accent: Color,
    onAccent: Color
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(config.cornerRadiusDp.dp),
        color = bg,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("FreeLLMAPI Companion", color = text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    if (config.showIpAndPort) {
                        Text(
                            snapshot.activeApiUrl,
                            color = sub,
                            fontSize = 11.sp,
                            fontFamily = MonoFontFamily,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            if (snapshot.networkMode == NetworkMode.LAN) StatusAmber.copy(alpha = 0.2f) else elevated
                        )
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = if (snapshot.networkMode == NetworkMode.LAN) "LAN" else "LOCAL",
                        color = if (snapshot.networkMode == NetworkMode.LAN) StatusAmber else sub,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (config.showEndpointBreakdown) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(elevated)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Dashboard :${snapshot.dashboardPort}", color = sub, fontSize = 10.sp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(endpointStatusColor(snapshot.dashboardHealth.status))
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(snapshot.dashboardHealth.status.label, color = text, fontSize = 11.sp)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text("API :${snapshot.apiPort}", color = sub, fontSize = 10.sp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(endpointStatusColor(snapshot.apiHealth.status))
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(snapshot.apiHealth.status.label, color = text, fontSize = 11.sp)
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                PreviewPill("Start", accent, onAccent, Modifier.weight(1f))
                PreviewPill("Stop", elevated, text, Modifier.weight(1f))
                PreviewPill("Restart", elevated, text, Modifier.weight(1f))
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                PreviewPill("Dashboard", elevated, accent, Modifier.weight(1f))
                PreviewPill("Copy API", elevated, text, Modifier.weight(1f))
                PreviewPill("Refresh", elevated, text, Modifier.weight(1f))
            }
            if (config.showLastChecked) {
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(snapshot.state.label, color = serverStateColor(snapshot.state), fontSize = 10.sp)
                    Icon(Icons.Outlined.Refresh, contentDescription = null, tint = sub, modifier = Modifier.size(12.dp))
                }
            }
        }
    }
}

@Composable
private fun PreviewPill(
    label: String,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = fg, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}
