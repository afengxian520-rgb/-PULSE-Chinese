// app/src/main/java/com/hyperboost/engine/ui/AdvancedTweaksSection.kt
package com.hyperboost.engine.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hyperboost.engine.ui.components.HbCard
import com.hyperboost.engine.ui.components.HbIconBadge
import com.hyperboost.engine.ui.components.SectionHeader
import com.hyperboost.engine.ui.theme.NeonCyan
import com.hyperboost.engine.ui.theme.TextMuted
import com.hyperboost.engine.ui.theme.TextPrimary

/** System customization, visuals, stability and automation tools (all restored by "Restore"). */
@Composable
fun AdvancedTweaksSection(viewModel: MainViewModel) {
    val active by viewModel.advancedActive.collectAsState()
    val levels by viewModel.levels.collectAsState()
    val guardOn by viewModel.stabilityGuardOn.collectAsState()
    val session by viewModel.sessionAutomation.collectAsState()

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        GroupLabel("SYSTEM CUSTOMIZATION")
        EasyToggleCard(
            title = "保留更多后台缓存应用",
            description = "将缓存应用数量上限从 32 提高到 64，减少游戏和聊天应用重新加载（安卓 12 及以上）。",
            icon = Icons.Default.Memory,
            isActive = "cachedprocs" in active,
            onToggle = { viewModel.toggleCachedProcesses() },
            tag = "toggle_cached_processes"
        )
        EasyToggleCard(
            title = "充电时保持屏幕常亮",
            description = "接入电源时不自动息屏，适合长时间充电使用。",
            icon = Icons.Default.BatteryChargingFull,
            isActive = "stayawake" in active,
            onToggle = { viewModel.toggleStayAwake() },
            tag = "toggle_stay_awake"
        )
        EasyToggleCard(
            title = "锁定横屏",
            description = "将屏幕方向锁定为横屏；退出后恢复原来的自动旋转设置。",
            icon = Icons.Default.ScreenLockLandscape,
            isActive = "landscape" in active,
            onToggle = { viewModel.toggleLandscapeLock() },
            tag = "toggle_landscape_lock"
        )
        EasyToggleCard(
            title = "减少无线后台扫描",
            description = "尝试减少蓝牙后台扫描和 Wi-Fi 并行的蜂窝网络活动；设备支持情况不同。",
            icon = Icons.Default.WifiOff,
            isActive = "radio" in active,
            onToggle = { viewModel.toggleRadioQuiet() },
            tag = "toggle_radio_quiet"
        )
        EasyToggleCard(
            title = "触控位置显示",
            description = "显示触点和实时 X/Y 坐标，可用于设置自动点击位置。",
            icon = Icons.Default.TouchApp,
            isActive = "touchoverlay" in active,
            onToggle = { viewModel.toggleTouchOverlay() },
            tag = "toggle_touch_overlay"
        )
        ChoiceCard(
            title = "屏幕休眠时间",
            description = "延长长时间不触摸屏幕时的自动休眠时间。",
            icon = Icons.Default.Timer,
            options = listOf("Default", "1 min", "5 min", "15 min"),
            selected = levels["timeout"] ?: 0,
            onSelect = { viewModel.setTimeoutLevel(it) }
        )

        GroupLabel("VISUAL TWEAKS")
        EasyToggleCard(
            title = "强制深色主题",
            description = "将整个系统切换为深色主题；部分 OLED 屏幕可能降低显示耗电（安卓 10 及以上）。",
            icon = Icons.Default.DarkMode,
            isActive = "forcedark" in active,
            onToggle = { viewModel.toggleForceDark() },
            tag = "toggle_force_dark"
        )
        EasyToggleCard(
            title = "夜间护眼模式",
            description = "降低屏幕蓝光并使用偏暖色调。",
            icon = Icons.Default.NightsStay,
            isActive = "nightlight" in active,
            onToggle = { viewModel.toggleNightLight() },
            tag = "toggle_night_light"
        )
        EasyToggleCard(
            title = "灰度显示",
            description = "将屏幕显示为灰度；可能降低部分 OLED 内容显示功耗。",
            icon = Icons.Default.FilterBAndW,
            isActive = "grayscale" in active,
            onToggle = { viewModel.toggleGrayscale() },
            tag = "toggle_grayscale"
        )
        ChoiceCard(
            title = "额外调暗",
            description = "将屏幕亮度进一步降低（安卓 12 及以上）。",
            icon = Icons.Default.BrightnessLow,
            options = listOf("Off", "25%", "50%", "75%"),
            selected = levels["dim"] ?: 0,
            onSelect = { viewModel.setDimLevel(it) }
        )
        ChoiceCard(
            title = "系统字体大小",
            description = "调整整个系统的文字缩放比例；较小可显示更多内容，较大更易阅读。",
            icon = Icons.Default.FormatSize,
            options = listOf("Default", "0.85×", "1.15×", "1.3×"),
            selected = levels["font"] ?: 0,
            onSelect = { viewModel.setFontLevel(it) }
        )

        GroupLabel("STABILITY & AUTOMATION")
        EasyToggleCard(
            title = "稳定性保护",
            description = "Caps to 60 Hz when hot (CPU 55°C / GPU 58°C / battery 42°C) or under 15% battery, " +
                "then restores it. Clears background apps mid-game if free RAM drops below 10%",
            icon = Icons.Default.Shield,
            isActive = guardOn,
            onToggle = { viewModel.toggleStabilityGuard() },
            tag = "toggle_stability_guard"
        )
        SessionCard(
            selected = session,
            onToggle = { viewModel.toggleSessionAutomation(it) }
        )
        ActionTile(
            modifier = Modifier.fillMaxWidth(),
            title = "复制设备报告",
            subtitle = "汇总设备、屏幕、内存、温度和当前设置，便于提交问题反馈。",
            icon = Icons.Default.ContentCopy,
            tint = Color(0xFF40C4FF),
            onClick = { viewModel.copyDiagnostics() }
        )
    }
}

@Composable
private fun GroupLabel(text: String) {
    SectionHeader(title = text)
}

@Composable
private fun ChoiceCard(
    title: String,
    description: String,
    icon: ImageVector,
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit
) {
    val active = selected != 0
    HbCard(
        accent = if (active) NeonCyan else null,
        contentPadding = PaddingValues(16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            HbIconBadge(
                icon = icon,
                active = active,
                tint = NeonCyan,
                size = 38.dp
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    fontSize = 11.sp
                )
            }
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEachIndexed { index, label ->
                FilterChip(
                    selected = index == selected,
                    onClick = { onSelect(index) },
                    label = { Text(label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = NeonCyan.copy(alpha = 0.16f),
                        selectedLabelColor = NeonCyan,
                        labelColor = TextMuted
                    )
                )
            }
        }
    }
}

@Composable
private fun SessionCard(selected: Set<String>, onToggle: (String) -> Unit) {
    val options = listOf(
        "dnd" to "Do Not Disturb",
        "clean" to "Clean RAM",
        "stayawake" to "Stay awake",
        "landscape" to "Landscape lock"
    )
    HbCard(contentPadding = PaddingValues(16.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            HbIconBadge(
                icon = Icons.Default.AutoFixHigh,
                tint = NeonCyan,
                size = 38.dp
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Game Session Automation",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Text(
                    text = "Runs when a game with Optimize on comes to the front, and undoes only what it switched on when you leave",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    fontSize = 11.sp
                )
            }
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEach { (key, label) ->
                FilterChip(
                    selected = key in selected,
                    onClick = { onToggle(key) },
                    label = { Text(label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = NeonCyan.copy(alpha = 0.16f),
                        selectedLabelColor = NeonCyan,
                        labelColor = TextMuted
                    )
                )
            }
        }
    }
}