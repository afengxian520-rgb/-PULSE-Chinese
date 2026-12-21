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
            title = "保留更多后台缓存应用（已锁定）",
            description = "该设置会改变全系统后台进程管理。XZ 7.3 已锁定此项，避免影响其他应用。",
            icon = Icons.Default.Memory,
            isActive = "cachedprocs" in active,
            onToggle = { viewModel.toggleCachedProcesses() },
            tag = "toggle_cached_processes"
        )
        EasyToggleCard(
            title = "充电时保持屏幕常亮（已锁定）",
            description = "该设置会影响所有应用的屏幕行为。XZ 7.3 不再修改系统级常亮设置。",
            icon = Icons.Default.BatteryChargingFull,
            isActive = "stayawake" in active,
            onToggle = { viewModel.toggleStayAwake() },
            tag = "toggle_stay_awake"
        )
        EasyToggleCard(
            title = "锁定横屏（已锁定）",
            description = "强制旋转会影响桌面和视频应用。XZ 7.3 保留恢复能力，不再强制改变系统方向。",
            icon = Icons.Default.ScreenLockLandscape,
            isActive = "landscape" in active,
            onToggle = { viewModel.toggleLandscapeLock() },
            tag = "toggle_landscape_lock"
        )
        EasyToggleCard(
            title = "减少无线后台扫描（已锁定）",
            description = "此设置会改变全局蓝牙和移动网络策略。XZ 7.3 不再写入这些系统设置。",
            icon = Icons.Default.WifiOff,
            isActive = "radio" in active,
            onToggle = { viewModel.toggleRadioQuiet() },
            tag = "toggle_radio_quiet"
        )
        EasyToggleCard(
            title = "触控位置显示（已锁定）",
            description = "系统触点浮层会显示在其他应用上方。XZ 7.3 不再启用全局触控坐标。",
            icon = Icons.Default.TouchApp,
            isActive = "touchoverlay" in active,
            onToggle = { viewModel.toggleTouchOverlay() },
            tag = "toggle_touch_overlay"
        )
        ChoiceCard(
            title = "屏幕休眠时间（已锁定）",
            description = "系统休眠时间会影响所有应用。XZ 7.3 仅保留原设置恢复功能。",
            icon = Icons.Default.Timer,
            options = listOf("Default", "1 min", "5 min", "15 min"),
            selected = levels["timeout"] ?: 0,
            onSelect = { viewModel.setTimeoutLevel(it) }
        )

        GroupLabel("VISUAL TWEAKS")
        EasyToggleCard(
            title = "强制深色主题（已锁定）",
            description = "系统主题会影响桌面和全部应用。XZ 7.3 不再强制修改系统主题。",
            icon = Icons.Default.DarkMode,
            isActive = "forcedark" in active,
            onToggle = { viewModel.toggleForceDark() },
            tag = "toggle_force_dark"
        )
        EasyToggleCard(
            title = "夜间护眼模式（已锁定）",
            description = "护眼显示设置属于系统级偏好。XZ 7.3 只保留恢复旧设置的能力。",
            icon = Icons.Default.NightsStay,
            isActive = "nightlight" in active,
            onToggle = { viewModel.toggleNightLight() },
            tag = "toggle_night_light"
        )
        EasyToggleCard(
            title = "灰度显示（已锁定）",
            description = "灰度设置会改变整个系统的颜色显示。XZ 7.3 不再启用该全局效果。",
            icon = Icons.Default.FilterBAndW,
            isActive = "grayscale" in active,
            onToggle = { viewModel.toggleGrayscale() },
            tag = "toggle_grayscale"
        )
        ChoiceCard(
            title = "额外调暗（已锁定）",
            description = "额外调暗会作用于所有应用。XZ 7.3 不再写入全局调暗设置。",
            icon = Icons.Default.BrightnessLow,
            options = listOf("Off", "25%", "50%", "75%"),
            selected = levels["dim"] ?: 0,
            onSelect = { viewModel.setDimLevel(it) }
        )
        ChoiceCard(
            title = "系统字体大小（已锁定）",
            description = "系统字体比例会影响全部应用布局。XZ 7.3 不再修改全局字体比例。",
            icon = Icons.Default.FormatSize,
            options = listOf("系统默认", "0.85×", "1.15×", "1.3×"),
            selected = levels["font"] ?: 0,
            onSelect = { viewModel.setFontLevel(it) }
        )

        GroupLabel("稳定性与自动化")
        EasyToggleCard(
            title = "稳定性保护",
            description = "只读监测设备温度、电量和内存；不锁定全局刷新率、不结束后台应用，设备温控由固件管理。",
            icon = Icons.Default.Shield,
            isActive = guardOn,
            onToggle = { viewModel.toggleStabilityGuard() },
            tag = "toggle_stability_guard"
        )
        HbCard(contentPadding = PaddingValues(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("系统级会话自动化已停用", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                Text(
                    "勿扰、强制横屏、屏幕常亮和清理后台都可能影响其他应用。XZ 7.3 不再自动执行这些系统级动作。",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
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
        "dnd" to "勿扰模式",
        "clean" to "清理运行内存",
        "stayawake" to "保持屏幕常亮",
        "landscape" to "横屏锁定"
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
                    text = "游戏会话自动化",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Text(
                    text = "已启用优化的游戏进入前台时执行；离开游戏时，只恢复本次会话自行开启的设置。",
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