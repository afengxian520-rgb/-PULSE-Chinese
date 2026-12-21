// app/src/main/java/com/hyperboost/engine/ui/ExtraTweaksSection.kt
package com.hyperboost.engine.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hyperboost.engine.services.AutoTapService
import com.hyperboost.engine.ui.components.HbSwitch
import com.hyperboost.engine.ui.components.SectionHeader
import com.hyperboost.engine.ui.theme.TextMuted

/**
 * Tools ported from Benimaru Tool's feature set, plus their safety rails:
 * window blur, firmware-managed thermal protection, gyro check, auto tap and freeze apps.
 * The 720p display change is confirmed here too (it reverts after a short countdown).
 */
@Composable
fun ExtraTweaksSection(viewModel: MainViewModel) {
    val isBlurDisabled by viewModel.isBlurDisabled.collectAsState()
    val isAutoTapRunning by viewModel.isAutoTapRunning.collectAsState()

    var showAutoTapDialog by remember { mutableStateOf(false) }
    var showFreezeDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionHeader(title = "更多系统工具", trailing = "5 项工具")

        EasyToggleCard(
            title = "关闭窗口背景模糊",
            description = "关闭面板和对话框后方的实时背景模糊（安卓 12 及以上）。",
            icon = Icons.Default.BlurOff,
            isActive = isBlurDisabled,
            onToggle = { viewModel.toggleWindowBlur() },
            tag = "toggle_window_blur"
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x12FFFFFF))
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.Thermostat, contentDescription = null, tint = Color(0xFF40C4FF))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("温控保护", fontWeight = FontWeight.Bold)
                    Text(
                        "Managed by device firmware. XZ mode never overrides temperature limits.",
                        fontSize = 11.sp,
                        color = TextMuted
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ActionTile(
                modifier = Modifier.weight(1f),
                title = "陀螺仪检测",
                subtitle = "关闭省电模式后测量陀螺仪采样频率。",
                icon = Icons.Default.Sensors,
                tint = Color(0xFFB388FF),
                onClick = { viewModel.runGyroCheck() },
                compact = true
            )
            ActionTile(
                modifier = Modifier.weight(1f),
                title = if (isAutoTapRunning) "Stop Auto Tap" else "自动点击",
                subtitle = if (isAutoTapRunning) "Running. Tap ■ to stop" else "Floating tap or swipe",
                icon = Icons.Default.TouchApp,
                tint = Color(0xFF00E676),
                onClick = {
                    if (isAutoTapRunning) viewModel.stopAutoTap() else showAutoTapDialog = true
                },
                compact = true
            )
        }

        ActionTile(
            modifier = Modifier.fillMaxWidth(),
            title = "网络延迟测试",
            subtitle = "通过 Shizuku 测量到 Cloudflare 的四次网络往返延迟。",
            icon = Icons.Default.Speed,
            tint = Color(0xFF40C4FF),
            onClick = { viewModel.runNetworkPing() }
        )

        ActionTile(
            modifier = Modifier.fillMaxWidth(),
            title = "冻结应用",
            subtitle = "停用暂时不用的应用；应用数据会保留，可通过恢复功能重新启用。",
            icon = Icons.Default.AcUnit,
            tint = Color(0xFF40C4FF),
            onClick = {
                viewModel.loadUserApps()
                showFreezeDialog = true
            }
        )
    }

    if (showAutoTapDialog) {
        AutoTapDialog(
            onDismiss = { showAutoTapDialog = false },
            onStart = { config ->
                viewModel.startAutoTap(config)
                showAutoTapDialog = false
            }
        )
    }

    if (showFreezeDialog) {
        FreezeAppsDialog(
            viewModel = viewModel,
            onDismiss = { showFreezeDialog = false }
        )
    }
}

@Composable
private fun AutoTapDialog(
    onDismiss: () -> Unit,
    onStart: (AutoTapService.Config) -> Unit
) {
    var mode by remember { mutableStateOf(AutoTapService.Mode.TAP) }
    var x by remember { mutableStateOf("540") }
    var y by remember { mutableStateOf("1200") }
    var dx by remember { mutableStateOf("0") }
    var dy by remember { mutableStateOf("-300") }
    var intervalMs by remember { mutableStateOf("1000") }
    var swipeMs by remember { mutableStateOf("250") }

    // Keeps only digits, plus a leading minus sign for the swipe offsets.
    fun digits(text: String) = text.filter { it.isDigit() || it == '-' }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自动点击") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = mode == AutoTapService.Mode.TAP,
                        onClick = { mode = AutoTapService.Mode.TAP },
                        label = { Text("点击") }
                    )
                    FilterChip(
                        selected = mode == AutoTapService.Mode.SWIPE,
                        onClick = { mode = AutoTapService.Mode.SWIPE },
                        label = { Text("滑动") }
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = x,
                        onValueChange = { x = digits(it) },
                        label = { Text("X 坐标（像素）") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = y,
                        onValueChange = { y = digits(it) },
                        label = { Text("Y 坐标（像素）") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (mode == AutoTapService.Mode.SWIPE) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = dx,
                            onValueChange = { dx = digits(it) },
                            label = { Text("滑动 X 距离") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = dy,
                            onValueChange = { dy = digits(it) },
                            label = { Text("滑动 Y 距离") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = swipeMs,
                        onValueChange = { swipeMs = digits(it) },
                        label = { Text("滑动时长（毫秒）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                OutlinedTextField(
                    value = intervalMs,
                    onValueChange = { intervalMs = digits(it) },
                    label = { Text("Interval (ms, min ${AutoTapService.MIN_INTERVAL_MS})") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    "Find exact coordinates with Developer options → Pointer location. " +
                        "Automated input can get accounts banned in some games. " +
                        "It stops by itself after ${AutoTapService.MAX_RUN_MS / 60_000} minutes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    fontSize = 11.sp
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onStart(
                        AutoTapService.Config(
                            mode = mode,
                            x = x.toIntOrNull() ?: 0,
                            y = y.toIntOrNull() ?: 0,
                            dx = dx.toIntOrNull() ?: 0,
                            dy = dy.toIntOrNull() ?: 0,
                            intervalMs = intervalMs.toLongOrNull() ?: 1_000L,
                            swipeMs = swipeMs.toLongOrNull() ?: 250L
                        )
                    )
                }
            ) { Text("开始") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun FreezeAppsDialog(
    viewModel: MainViewModel,
    onDismiss: () -> Unit
) {
    val apps by viewModel.userApps.collectAsState()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Freeze apps") },
        text = {
            Column {
                Text(
                    "Freeze stops an app until you unfreeze it. Background limit can delay its notifications and sync. " +
                        "Only user-installed apps are listed; Restore returns changed policies.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    fontSize = 11.sp
                )
                Spacer(modifier = Modifier.height(8.dp))
                if (apps.isEmpty()) {
                    Text("未找到用户安装的应用。", style = MaterialTheme.typography.bodyMedium)
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                        items(apps, key = { it.packageName }) { app ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = app.appName,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = app.packageName,
                                        fontSize = 11.sp,
                                        color = TextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Column {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("冻结", fontSize = 10.sp, modifier = Modifier.padding(end = 4.dp))
                                        HbSwitch(
                                            checked = app.frozen,
                                            onCheckedChange = { viewModel.setAppFrozen(app.packageName, it) }
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("限制后台", fontSize = 10.sp, modifier = Modifier.padding(end = 4.dp))
                                        HbSwitch(
                                            checked = app.backgroundRestricted,
                                            onCheckedChange = {
                                                viewModel.setAppBackgroundRestricted(app.packageName, it)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        }
    )
}
