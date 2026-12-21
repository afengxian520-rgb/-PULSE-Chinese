// app/src/main/java/com/hyperboost/engine/ui/DashboardScreen.kt
package com.hyperboost.engine.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import android.content.Intent
import com.hyperboost.engine.ads.AdManager
import com.hyperboost.engine.ads.UnityBanner
import com.hyperboost.engine.ads.findActivity
import kotlinx.coroutines.launch
import com.hyperboost.engine.core.PerformanceEngine
import com.hyperboost.engine.core.ShizukuManager
import com.hyperboost.engine.telemetry.CapabilityReporter
import com.hyperboost.engine.ui.components.HbCard
import com.hyperboost.engine.ui.components.HbIconBadge
import com.hyperboost.engine.ui.components.HbSwitch
import com.hyperboost.engine.ui.components.SectionHeader
import com.hyperboost.engine.ui.components.StatChip
import com.hyperboost.engine.ui.components.StatTile
import com.hyperboost.engine.ui.theme.DangerRed
import com.hyperboost.engine.ui.theme.DarkBackground
import com.hyperboost.engine.ui.theme.ElectricOrange
import com.hyperboost.engine.ui.theme.NeonCyan
import com.hyperboost.engine.ui.theme.NeonCyanVariant
import com.hyperboost.engine.ui.theme.NeonGreen
import com.hyperboost.engine.ui.theme.TextMuted
import com.hyperboost.engine.ui.theme.TextPrimary
import com.hyperboost.engine.ui.theme.TextSecondary

/** Top-level sections of the dashboard. Each tab shows a focused set of cards. */
private enum class DashTab(val label: String, val icon: ImageVector) {
    Boost("性能", Icons.Default.Bolt),
    Monitor("监控", Icons.Default.Monitor),
    Tools("工具", Icons.Default.Build),
    Games("游戏", Icons.Default.SportsEsports),
    Snapdragon("骁龙 7 Gen 3", Icons.Default.Memory)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: MainViewModel,
    onOpenOverlaySettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onCheckForUpdates: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shizukuStatus by viewModel.shizukuStatus.collectAsState()
    val shizukuVersion by viewModel.shizukuVersion.collectAsState()
    val telemetry by viewModel.telemetryState.collectAsState()
    val games by viewModel.installedGames.collectAsState()
    val isHudRunning by viewModel.isHudRunning.collectAsState()
    val isCrosshairActive by viewModel.isCrosshairActive.collectAsState()
    val isAccessibilityActive by viewModel.isAccessibilityActive.collectAsState()
    val isBusy by viewModel.isBusy.collectAsState()
    val isSnapdragonProfileActive by viewModel.isSnapdragonProfileActive.collectAsState()
    val chipsetName = viewModel.chipsetName
    val isSnapdragon7Gen3 = viewModel.isSnapdragon7Gen3

    // Easy Enable States
    val isMasterTurboActive by viewModel.isMasterTurboActive.collectAsState()
    val isTouchBoostActive by viewModel.isTouchBoostActive.collectAsState()
    val isZeroAnimationActive by viewModel.isZeroAnimationActive.collectAsState()
    val isWifiGamingActive by viewModel.isWifiGamingActive.collectAsState()
    val isCachedFreezerActive by viewModel.isCachedFreezerActive.collectAsState()
    val isAdaptiveBrightnessOff by viewModel.isAdaptiveBrightnessOff.collectAsState()
    val isShowRefreshRateActive by viewModel.isShowRefreshRateActive.collectAsState()
    val selectedRefreshRate by viewModel.selectedRefreshRate.collectAsState()
    val supportedRefreshRates by viewModel.supportedRefreshRates.collectAsState()
    val isGlobalHighRefreshActive by viewModel.isGlobalHighRefreshActive.collectAsState()
    val selectedDns by viewModel.selectedDns.collectAsState()
    val xzActiveModulesCount by viewModel.xzActiveModulesCount.collectAsState()
    val isSustainedPerfActive by viewModel.isSustainedPerfActive.collectAsState()
    val isGameDndActive by viewModel.isGameDndActive.collectAsState()
    val isPhantomProtectionActive by viewModel.isPhantomProtectionActive.collectAsState()
    val isBatteryThrottleOff by viewModel.isBatteryThrottleOff.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    val adContext = LocalContext.current
    val adScope = rememberCoroutineScope()
    val isAdFree by AdManager.isAdFree.collectAsState()
    var showCrosshairDialog by remember { mutableStateOf(false) }
    var showAdbGuideDialog by remember { mutableStateOf(false) }
    var showFeedbackDialog by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var configuringModeGame by remember { mutableStateOf<MainViewModel.GameProfile?>(null) }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val currentTab = DashTab.entries[selectedTab]
    val shizukuAuthorized = shizukuStatus == ShizukuManager.ShizukuStatus.AUTHORIZED

    LaunchedEffect(Unit) {
        viewModel.userFeedbackMessage.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0B1622), MaterialTheme.colorScheme.background)
                )
            ),
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            Column {
                UnityBanner()
                HorizontalDivider(color = Color(0x14FFFFFF), thickness = 1.dp)
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp
                ) {
                    DashTab.entries.forEachIndexed { index, tab ->
                        NavigationBarItem(
                            selected = index == selectedTab,
                            onClick = { selectedTab = index },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = NeonCyan,
                                selectedTextColor = TextPrimary,
                                indicatorColor = NeonCyan.copy(alpha = 0.14f),
                                unselectedIconColor = TextMuted,
                                unselectedTextColor = TextMuted
                            )
                        )
                    }
                }
            }
        },
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Image(
                            painter = painterResource(id = com.hyperboost.engine.R.drawable.hyperboost_launcher_icon),
                            contentDescription = "XZ 模式图标",
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                        Column {
                            Text(
                                text = "XZ 模式 7.3",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 0.3.sp
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "游戏性能中心",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    letterSpacing = 1.1.sp,
                                    fontWeight = FontWeight.Medium
                                ),
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    StatChip(
                        label = if (shizukuAuthorized) "已连接" else "未连接 ADB",
                        color = if (shizukuAuthorized) NeonGreen else DangerRed
                    )
                    IconButton(
                        onClick = onCheckForUpdates,
                        modifier = Modifier.testTag("check_updates_button")
                    ) {
                        Icon(
                            Icons.Default.SystemUpdate,
                            contentDescription = "检查更新",
                            tint = NeonCyan
                        )
                    }
                    Box {
                        IconButton(onClick = { showOverflowMenu = true }) {
                            Icon(
                                Icons.Default.MoreVert,
                                contentDescription = "更多操作",
                                tint = TextSecondary
                            )
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("意见反馈") },
                                leadingIcon = { Icon(Icons.Default.Feedback, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    showFeedbackDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("刷新授权状态") },
                                leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                                modifier = Modifier.testTag("refresh_status_button"),
                                onClick = {
                                    showOverflowMenu = false
                                    viewModel.reevaluateShizuku()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("设置指南") },
                                leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    showAdbGuideDialog = true
                                }
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = TextPrimary,
                    actionIconContentColor = TextSecondary
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp)
        ) {
            // Shizuku status stays visible on every tab.
            item(key = "shizuku_status") {
                ShizukuStatusBanner(
                    status = shizukuStatus,
                    version = shizukuVersion,
                    onRequestPermission = { viewModel.requestShizukuPermission() },
                    onOpenGuide = { showAdbGuideDialog = true }
                )
            }

            when (currentTab) {
                DashTab.Boost -> {
                    item(key = "snapdragon_7_gen_3_profile") {
                        Snapdragon7Gen3ProfileCard(
                            chipsetName = chipsetName,
                            isSupported = isSnapdragon7Gen3,
                            isActive = isSnapdragonProfileActive,
                            isBusy = isBusy,
                            onApply = {
                                viewModel.applySnapdragon7Gen3Profile()
                                AdManager.onBoostAction(adContext.findActivity())
                            }
                        )
                    }
                    item(key = "xz_mode") {
                        XzModeHeroCard(
                            isActive = isMasterTurboActive,
                            activeCount = xzActiveModulesCount,
                            totalCount = MainViewModel.XZ_MODE_STEPS,
                            isBusy = isBusy,
                            onToggle = {
                                viewModel.toggleXzMode()
                                AdManager.onBoostAction(adContext.findActivity())
                            },
                            onBoost = {
                                viewModel.activateOneTapBoost()
                                AdManager.onBoostAction(adContext.findActivity())
                            }
                        )
                    }
                    item(key = "easy_enable") {
                        EasyEnableOptimizationSection(
                            isTouchBoostActive = isTouchBoostActive,
                            onToggleTouch = { viewModel.toggleTouchBoost() },
                            isZeroAnimationActive = isZeroAnimationActive,
                            onToggleAnimations = { viewModel.toggleZeroAnimations() },
                            isWifiGamingActive = isWifiGamingActive,
                            onToggleWifi = { viewModel.toggleWifiGaming() },
                            isGlobalHighRefreshActive = isGlobalHighRefreshActive,
                            onToggleGlobalHighRefresh = { viewModel.toggleGlobalHighRefresh() },
                            selectedRefreshRate = selectedRefreshRate,
                            supportedRefreshRates = supportedRefreshRates,
                            onSelectRefreshRate = { viewModel.setRefreshRate(it) },
                            selectedDns = selectedDns,
                            onSelectDns = { viewModel.setPrivateDns(it) },
                            onTrimCaches = { viewModel.trimCaches(); AdManager.onFeatureUsed(adContext.findActivity()) }
                        )
                    }
                    item(key = "gaming_tuning") {
                        GamingTuningSection(
                            isCachedFreezerActive = isCachedFreezerActive,
                            onToggleFreezer = { viewModel.toggleCachedAppsFreezer() },
                            isAdaptiveBrightnessOff = isAdaptiveBrightnessOff,
                            onToggleAdaptiveBrightness = { viewModel.toggleAdaptiveBrightness() },
                            isShowRefreshRateActive = isShowRefreshRateActive,
                            onToggleShowRefreshRate = { viewModel.toggleShowRefreshRate() }
                        )
                    }
                    item(key = "advanced_tuning") {
                        AdvancedTuningSection(
                            isSustainedPerfActive = isSustainedPerfActive,
                            onToggleSustainedPerf = { viewModel.toggleFixedPerformanceMode() },
                            isGameDndActive = isGameDndActive,
                            onToggleGameDnd = { viewModel.toggleGameDnd() },
                            isPhantomProtectionActive = isPhantomProtectionActive,
                            onTogglePhantom = { viewModel.togglePhantomProtection() },
                            isBatteryThrottleOff = isBatteryThrottleOff,
                            onToggleBattery = { viewModel.toggleBatteryThrottle() },
                            onKillBackground = { viewModel.killBackgroundApps(); AdManager.onFeatureUsed(adContext.findActivity()) },
                            onStorageMaintenance = { viewModel.runStorageMaintenance(); AdManager.onFeatureUsed(adContext.findActivity()) },
                            onRestoreDefaults = { viewModel.restoreDefaults() }
                        )
                    }
                    item(key = "ad_tile") {
                        ActionTile(
                            modifier = Modifier.fillMaxWidth(),
                            title = if (isAdFree) "暂时已隐藏广告" else "观看视频暂时隐藏广告 1 小时",
                            subtitle = if (isAdFree) "感谢你支持 HyperBoost！" else "观看一段短视频，可暂时隐藏广告。",
                            icon = Icons.Default.Favorite,
                            tint = NeonGreen,
                            onClick = {
                                AdManager.showRewarded(adContext.findActivity()) { msg ->
                                    adScope.launch { snackbarHostState.showSnackbar(msg) }
                                }
                            }
                        )
                    }
                }

                DashTab.Monitor -> {
                    item(key = "telemetry") {
                        LiveTelemetrySection(telemetry = telemetry)
                    }
                }

                DashTab.Tools -> {
                    item(key = "more_tools") {
                        ExtraTweaksSection(viewModel = viewModel)
                    }
                    item(key = "advanced_tweaks") {
                        AdvancedTweaksSection(viewModel = viewModel)
                    }
                    item(key = "hud_controls") {
                        HudControlsCard(
                            isHudRunning = isHudRunning,
                            isCrosshairActive = isCrosshairActive,
                            isAccessibilityActive = isAccessibilityActive,
                            onToggleHud = { viewModel.toggleHudOverlay() },
                            onToggleCrosshair = { viewModel.toggleCrosshair() },
                            onConfigureCrosshair = { showCrosshairDialog = true },
                            onOpenOverlaySettings = onOpenOverlaySettings,
                            onOpenAccessibilitySettings = onOpenAccessibilitySettings
                        )
                    }
                }

                DashTab.Games -> {
                    item(key = "games") {
                        GameLauncherSection(
                            games = games,
                            onLaunchGame = { viewModel.launchGame(it) },
                            onToggleGameOpt = { viewModel.toggleGameOptimization(it) },
                            onCompileShaders = { viewModel.compileGameShaders(it) },
                            onConfigureGameMode = { configuringModeGame = it }
                        )
                    }
                }

                DashTab.Snapdragon -> {
                    item(key = "snapdragon_7_gen_3_center") {
                        Snapdragon7Gen3PerformancePage(
                            chipsetName = chipsetName,
                            isSupported = isSnapdragon7Gen3,
                            isProfileActive = isSnapdragonProfileActive,
                            isBusy = isBusy,
                            telemetry = telemetry,
                            games = games,
                            onToggleProfile = {
                                if (isSnapdragonProfileActive) viewModel.disableSnapdragon7Gen3Profile()
                                else viewModel.applySnapdragon7Gen3Profile()
                            },
                            onToggleWhitelist = { viewModel.toggleGameOptimization(it) },
                            onSetPerformanceMode = { viewModel.setGameMode(it.packageName, "performance") },
                            onCompileAppProfile = { viewModel.compileGameShaders(it) }
                        )
                    }
                }
            }
        }
    }

    if (showCrosshairDialog) {
        CrosshairConfigDialog(
            viewModel = viewModel,
            onDismiss = { showCrosshairDialog = false }
        )
    }

    if (showAdbGuideDialog) {
        AdbGuideDialog(onDismiss = { showAdbGuideDialog = false })
    }
    if (showFeedbackDialog) {
        FeedbackDialog(
            onDismiss = { showFeedbackDialog = false },
            onSubmit = { category, message -> FeedbackRepository.submit(adContext, category, message) },
            onGitHubFallback = { category, message -> FeedbackRepository.issueUrl(adContext, category, message) },
            onResult = { sent ->
                if (sent) showFeedbackDialog = false
                adScope.launch {
                    snackbarHostState.showSnackbar(
                        if (sent) "感谢反馈，内容已成功发送。"
                        else "反馈发送失败，你仍可通过 GitHub 提交。"
                    )
                }
            }
        )
    }
    configuringModeGame?.let { game ->
        GameModeDialog(
            game = game,
            onDismiss = { configuringModeGame = null },
            onSelect = { mode -> viewModel.setGameMode(game.packageName, mode) }
        )
    }
}

@Composable
private fun FeedbackDialog(
    onDismiss: () -> Unit,
    onSubmit: suspend (String, String) -> Result<Unit>,
    onGitHubFallback: (String, String) -> String,
    onResult: (Boolean) -> Unit
) {
    var category by rememberSaveable { mutableStateOf("Idea") }
    var message by rememberSaveable { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var shareCapability by remember { mutableStateOf(CapabilityReporter.isEnabled(context)) }

    fun openOnGitHub() {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, android.net.Uri.parse(onGitHubFallback(category, message.trim())))
            )
            onDismiss()
        }.onFailure { error = "无法打开浏览器。项目地址为 github.com/A-124/hyperboost-engine-pro。" }
    }

    AlertDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        title = { Text("提交反馈") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "欢迎告诉我们你的意见。反馈会包含应用版本、安卓版本和设备型号，不会包含账号或联系方式。",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Idea", "Bug", "Other").forEach { option ->
                        FilterChip(selected = category == option, onClick = { category = option }, label = { Text(option) })
                    }
                }
                OutlinedTextField(
                    value = message,
                    onValueChange = { if (it.length <= 2000) message = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("你的反馈") },
                    placeholder = { Text("请写下你遇到的问题或建议。") },
                    minLines = 4,
                    maxLines = 6,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    supportingText = { Text("${message.length}/2000") }
                )

                // Shown only after a failed attempt: the real reason, plus a path that always works.
                error?.let { reason ->
                    Text(reason, style = MaterialTheme.typography.bodySmall, color = DangerRed)
                    TextButton(
                        onClick = { openOnGitHub() },
                        enabled = message.isNotBlank(),
                        contentPadding = PaddingValues(0.dp)
                    ) { Text("改为在 GitHub 提交") }
                }

                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("分享设备兼容性信息", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "匿名记录设备接受或拒绝了哪些设置，不记录设置值、应用名称或消息内容。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HbSwitch(
                        checked = shareCapability,
                        onCheckedChange = { enabled ->
                            shareCapability = enabled
                            CapabilityReporter.setEnabled(context, enabled)
                            if (enabled) CapabilityReporter.flush()
                        }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = message.isNotBlank() && !submitting,
                onClick = {
                    submitting = true
                    error = null
                    scope.launch {
                        val result = runCatching { onSubmit(category, message.trim()) }
                            .getOrElse { Result.failure(it) }
                        submitting = false
                        if (result.isSuccess) {
                            onResult(true)
                        } else {
                            // Surface the actual reason instead of blaming the connection.
                            error = result.exceptionOrNull()?.message?.take(200)
                                ?: "反馈发送失败。"
                            onResult(false)
                        }
                    }
                }
            ) { if (submitting) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Send") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !submitting) { Text("Cancel") } }
    )
}

/**
 * XZ mode card: one tap applies the supported rootless modules. Shows verified module count
 * and state, and the whole card is tappable (the switch stays as a precise control).
 */
@Composable
fun XzModeHeroCard(
    isActive: Boolean,
    activeCount: Int,
    totalCount: Int,
    isBusy: Boolean,
    onToggle: () -> Unit,
    onBoost: () -> Unit
) {
    val safeTotal = if (totalCount <= 0) 1 else totalCount
    val shownCount = activeCount.coerceIn(0, safeTotal)
    val targetProgress = (shownCount.toFloat() / safeTotal).coerceIn(0f, 1f)
    val progress by animateFloatAsState(targetValue = targetProgress, label = "xz_mode_progress")
    val statusLabel = when {
        isBusy -> "执行中"
        isActive && shownCount >= safeTotal -> "ENGAGED"
        isActive -> "PARTIAL"
        else -> "STANDBY"
    }

    HbCard(
        modifier = Modifier.testTag("xz_mode_card"),
        accent = if (isActive) NeonCyan else null,
        onClick = if (isBusy) null else onToggle
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            HbIconBadge(
                icon = Icons.Default.Bolt,
                active = isActive,
                tint = NeonCyan,
                size = 56.dp
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "XZ 游戏专属加速",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.3.sp
                        ),
                        color = TextPrimary
                    )
                    if (isActive || isBusy) {
                        StatChip(
                            label = when {
                                isBusy -> "执行中"
                                shownCount >= safeTotal -> "已启用"
                                else -> "部分启用"
                            },
                            color = if (isBusy) NeonCyan else if (shownCount >= safeTotal) NeonGreen else ElectricOrange
                        )
                    }
                }
                Text(
                    text = if (isActive) "仅对当前前台白名单游戏生效；不修改系统级设置" else "仅为前台白名单游戏请求性能模式；普通应用与视频播放器不受影响",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            HbSwitch(
                checked = isActive,
                onCheckedChange = { onToggle() },
                enabled = !isBusy,
                modifier = Modifier.testTag("switch_xz_mode")
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StatTile(
                label = "模块",
                value = "$shownCount/$totalCount",
                valueColor = NeonCyan,
                modifier = Modifier.weight(1f)
            )
            StatTile(
                label = "状态",
                value = when (statusLabel) { "ENGAGED" -> "已启动"; "WORKING" -> "执行中"; "PARTIAL" -> "部分启用"; else -> "未启用" },
                valueColor = when (statusLabel) {
                    "ENGAGED" -> NeonGreen
                    "WORKING" -> NeonCyan
                    "PARTIAL" -> ElectricOrange
                    else -> TextSecondary
                },
                modifier = Modifier.weight(1f)
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0x1FFFFFFF))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .fillMaxHeight()
                    .background(Brush.horizontalGradient(listOf(NeonCyan, NeonGreen)))
            )
        }
        Button(
            onClick = onBoost,
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = NeonCyan,
                contentColor = DarkBackground,
                disabledContainerColor = NeonCyan.copy(alpha = 0.25f)
            ),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Default.Bolt, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (isBusy) "正在应用…" else "一键性能拉满", fontWeight = FontWeight.Bold)
        }
        Text(
            "应用设备支持的 XZ 调度，并为当前识别到的游戏请求 Performance 模式；不突破芯片频率或固件温控限制。",
            color = TextMuted,
            fontSize = 10.sp
        )
    }
}

@Composable
private fun Snapdragon7Gen3ProfileCard(
    chipsetName: String,
    isSupported: Boolean,
    isActive: Boolean,
    isBusy: Boolean,
    onApply: () -> Unit
) {
    HbCard(accent = if (isActive) NeonGreen else NeonCyan) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HbIconBadge(
                icon = Icons.Default.Memory,
                active = isActive,
                tint = NeonCyan,
                size = 48.dp
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("骁龙 7 Gen 3 专属优化", color = TextPrimary, fontWeight = FontWeight.Bold)
                Text(
                    text = if (isSupported) chipsetName else "SoC：$chipsetName · 未匹配专属配置",
                    color = TextMuted,
                    fontSize = 11.sp
                )
            }
            if (isActive) StatChip(label = "已启用", color = NeonGreen)
        }
        Text(
            text = if (isSupported) {
                "只对游戏白名单中的游戏应用芯片策略；使用系统 Game Mode 与动态温控，不修改全局图形或频率。"
            } else {
                "当前设备未识别为骁龙 7 Gen 3（SM7550），不会套用不匹配的芯片参数。"
            },
            color = TextSecondary,
            style = MaterialTheme.typography.bodySmall
        )
        Button(
            onClick = onApply,
            enabled = isSupported && !isBusy,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = NeonGreen,
                contentColor = DarkBackground,
                disabledContainerColor = NeonGreen.copy(alpha = 0.18f)
            ),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Default.Tune, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (isActive) "重新应用骁龙配置" else "启用骁龙专属配置", fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * Easy Enable Optimization Section: Clear, interactive toggles for all modules.
 */
@Composable
fun EasyEnableOptimizationSection(
    isTouchBoostActive: Boolean,
    onToggleTouch: () -> Unit,
    isZeroAnimationActive: Boolean,
    onToggleAnimations: () -> Unit,
    isWifiGamingActive: Boolean,
    onToggleWifi: () -> Unit,
    isGlobalHighRefreshActive: Boolean,
    onToggleGlobalHighRefresh: () -> Unit,
    selectedRefreshRate: Int,
    supportedRefreshRates: List<Int>,
    onSelectRefreshRate: (Int) -> Unit,
    selectedDns: String?,
    onSelectDns: (String?) -> Unit,
    onTrimCaches: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionHeader(
            title = "游戏专属性能控制",
            trailing = "严格白名单隔离"
        )
        HbCard(contentPadding = PaddingValues(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Security, contentDescription = null, tint = NeonGreen)
                    Text(
                        "仅当前前台白名单游戏可启用加速",
                        color = TextPrimary,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
                Text(
                    "XZ 7.3 只向已加入白名单且处于前台的游戏包发送 Android Game Mode 请求和经核验的 ART 指令。离开游戏或移出白名单后，立即停止请求并恢复该游戏原模式。",
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        HbCard(contentPadding = PaddingValues(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("其他应用隔离保护", color = TextPrimary, style = MaterialTheme.typography.titleMedium)
                Text(
                    "全局刷新率、Vulkan、SurfaceFlinger、系统触控、窗口动画、Wi-Fi、省电模式、固定性能模式、私人 DNS 和后台清理均不会由 XZ 游戏加速启用。相关全局性能开关已锁定为恢复优先，避免影响视频播放、桌面和普通应用。",
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        HbCard(contentPadding = PaddingValues(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("系统显示由设备管理", color = TextPrimary, style = MaterialTheme.typography.titleMedium)
                Text(
                    "屏幕刷新率、图形渲染器和温控由 Android 与设备固件自行管理。XZ 不写入全局刷新率或 CPU/GPU 频率节点，不关闭固件温控。",
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}
