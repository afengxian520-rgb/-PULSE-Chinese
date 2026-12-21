package com.hyperboost.engine.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hyperboost.engine.core.Snapdragon7Gen3Policy
import com.hyperboost.engine.ui.theme.DarkBackground
import com.hyperboost.engine.ui.theme.NeonCyan
import com.hyperboost.engine.ui.theme.NeonGreen
import com.hyperboost.engine.ui.theme.TextMuted
import com.hyperboost.engine.ui.theme.TextPrimary
import com.hyperboost.engine.ui.theme.TextSecondary

@Composable
fun Snapdragon7Gen3PerformancePage(
    chipsetName: String,
    isSupported: Boolean,
    isProfileActive: Boolean,
    isBusy: Boolean,
    telemetry: MainViewModel.TelemetryState,
    games: List<MainViewModel.GameProfile>,
    onToggleProfile: () -> Unit,
    onToggleWhitelist: (MainViewModel.GameProfile) -> Unit,
    onSetPerformanceMode: (MainViewModel.GameProfile) -> Unit,
    onCompileAppProfile: (MainViewModel.GameProfile) -> Unit
) {
    // Thermal status and component temperatures are device-wide signals. Frame metrics are
    // attributed to a game only when the telemetry source identifies a package on the whitelist.
    val measuredGame = games.firstOrNull {
        it.packageName == telemetry.measuredPackage && it.isOptimized
    }
    val measuredGameWhitelisted = measuredGame != null
    val frameFps = telemetry.fps.takeIf { measuredGameWhitelisted }
    val frameTime = telemetry.frametimeMs.takeIf { measuredGameWhitelisted }
    val onePercentLow = telemetry.onePercentLowFps.takeIf { measuredGameWhitelisted }
    val jank = telemetry.jankPercentage.takeIf { measuredGameWhitelisted }
    val assessment = Snapdragon7Gen3Policy.assess(
        thermalStatus = telemetry.thermalStatus,
        fps = frameFps,
        frametimeMs = frameTime,
        onePercentLowFps = onePercentLow,
        jankPercentage = jank,
        preferredGameMode = measuredGame?.gameMode ?: "performance"
    )
    val modeLabel = when (assessment.recommendedGameMode) {
        "performance" -> "性能优先"
        "standard" -> "标准模式"
        "battery" -> "省电模式"
        else -> "系统默认"
    }
    val modeAdvice = when {
        !isProfileActive -> "芯片智能策略尚未启用。"
        measuredGame == null -> "当前没有正在采样的白名单游戏，暂不显示游戏模式建议。"
        else -> "当前白名单游戏建议模式：$modeLabel"
    }
    val frameSourceLabel = when {
        telemetry.frameSource.contains("surface", ignoreCase = true) -> "系统帧统计"
        telemetry.frameSource.contains("gfx", ignoreCase = true) -> "图形统计"
        telemetry.frameSource.contains("none", ignoreCase = true) || telemetry.frameSource == "n/a" -> "暂无帧数据"
        else -> "系统采样"
    }
    val displayChipsetName = when (chipsetName) {
        "Qualcomm Snapdragon 7 Gen 3" -> "高通骁龙 7 Gen 3"
        "SoC 未知" -> "芯片型号未知"
        else -> chipsetName
    }
    val whitelisted = games.count { it.isOptimized }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF10283A)),
            shape = RoundedCornerShape(24.dp)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.linearGradient(listOf(Color(0xFF153B55), Color(0xFF102333))))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "GAME ONLY · 游戏白名单隔离",
                    color = NeonGreen,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.1.sp
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Icon(Icons.Default.Memory, contentDescription = null, tint = NeonCyan)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("骁龙 7 Gen 3 专属性能中心", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                        Text(if (isSupported) "$displayChipsetName · 芯片型号识别成功" else "当前设备：$displayChipsetName · 未匹配支持的芯片型号", color = TextMuted, fontSize = 11.sp)
                    }
                }
                Text(
                    "只在游戏位于前台且已加入白名单时，才会为该游戏包请求性能模式。不会写入全局图形、刷新率、CPU/GPU 频率或系统温控设置；视频播放器、桌面和普通应用不参与。",
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
                Button(
                    onClick = onToggleProfile,
                    enabled = isSupported && !isBusy,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = if (isProfileActive) NeonGreen else NeonCyan, contentColor = DarkBackground),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(if (isProfileActive) "关闭芯片智能策略" else "启用芯片智能策略", fontWeight = FontWeight.Bold)
                }
                Text("已加入白名单：$whitelisted 款游戏", color = NeonGreen, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF132B3B))) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("芯片规格基准（官方平台规格）", color = TextPrimary, fontWeight = FontWeight.Bold)
                Text("中央处理器：1 个超大核最高 2.63 GHz · 3 个性能核最高 2.4 GHz · 4 个能效核最高 1.8 GHz", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                Text("图形处理器：高通 Adreno · 支持 Vulkan 1.3 / OpenCL 2.0 FP · 实际频率由设备固件动态调度", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                Text("注意：以上为平台规格，不是实时频率；本页面不会强制锁定最高频率。", color = TextMuted, fontSize = 11.sp)
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF132B3B))) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Icon(Icons.Default.Thermostat, contentDescription = null, tint = NeonCyan)
                    Spacer(Modifier.width(8.dp))
                    Text("智能温控与持续性能", color = TextPrimary, fontWeight = FontWeight.Bold)
                }
                Text(assessment.thermalTitle, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                Text(assessment.thermalAdvice, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                Text(modeAdvice, color = NeonGreen, fontSize = 12.sp)
                Text("整机处理器温度：${telemetry.cpuTempCelsius?.let { "%.1f°C".format(it) } ?: "不可读取"}  ·  整机图形处理器温度：${telemetry.gpuTempCelsius?.let { "%.1f°C".format(it) } ?: "不可读取"}  ·  电池温度：${telemetry.batteryTempCelsius?.let { "%.1f°C".format(it) } ?: "不可读取"}", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                Text("固件热保护始终保留；本页面不关闭温控、不伪造温度，也不对 CPU/GPU 强制超频。", color = TextMuted, fontSize = 11.sp)
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF132B3B))) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Icon(Icons.Default.Speed, contentDescription = null, tint = NeonCyan)
                    Spacer(Modifier.width(8.dp))
                    Text("实时性能观测", color = TextPrimary, fontWeight = FontWeight.Bold)
                }
                Text("帧率：${frameFps?.let { "%.1f 帧/秒".format(it) } ?: "--"}  ·  帧时间：${frameTime?.let { "%.2f 毫秒".format(it) } ?: "--"}", color = TextPrimary)
                Text("1%低帧率：${onePercentLow?.let { "%.1f 帧/秒".format(it) } ?: "--"}  ·  卡顿率：${jank?.let { "%.1f%%".format(it) } ?: "--"}", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                Text("整机处理器频率实测：${telemetry.cpuFrequencySummary ?: "系统未开放读取"}", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                Text(
                    if (measuredGameWhitelisted) "已识别白名单游戏的帧率数据"
                    else "当前没有可归属到白名单游戏的帧率数据；不会用其他应用或视频的帧率冒充游戏数据。",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall
                )
                Text(assessment.frameTitle, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                Text(assessment.frameAdvice, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                Text("数据来源：${frameSourceLabel} · 当前采样目标：${telemetry.measuredPackage ?: "未识别"}", color = TextMuted, fontSize = 10.sp)
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF132B3B))) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Icon(Icons.Default.Security, contentDescription = null, tint = NeonCyan)
                    Spacer(Modifier.width(8.dp))
                    Text("游戏白名单", color = TextPrimary, fontWeight = FontWeight.Bold)
                }
                Text("只有开关打开的游戏才会触发该芯片档案。新发现的游戏默认关闭，不会自动优化其他应用。", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                games.forEach { game ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text(game.appName, color = TextPrimary, fontWeight = FontWeight.Medium)
                            Text(game.packageName, color = TextMuted, fontSize = 10.sp)
                        }
                        Switch(checked = game.isOptimized, onCheckedChange = { onToggleWhitelist(game) })
                    }
                    if (game.isOptimized) {
                        OutlinedButton(onClick = { onSetPerformanceMode(game) }, modifier = Modifier.fillMaxWidth(), enabled = isSupported && !isBusy) {
                            Text("为 ${game.appName} 设为性能模式")
                        }
                        OutlinedButton(onClick = { onCompileAppProfile(game) }, modifier = Modifier.fillMaxWidth(), enabled = isSupported && !isBusy) {
                            Text(if (game.isCompiled) "重新预编译 ${game.appName} 应用代码" else "预编译 ${game.appName} 应用代码（ART）")
                        }
                    }
                }
                if (games.isEmpty()) Text("尚未识别到可启动的游戏。", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                Text("其他普通应用、视频播放器和桌面应用不在此白名单内。", color = TextMuted, fontSize = 11.sp)
            }
        }
    }
}
