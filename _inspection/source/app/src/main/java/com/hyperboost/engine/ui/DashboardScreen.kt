// app/src/main/java/com/hyperboost/engine/ui/DashboardScreen.kt
package com.hyperboost.engine.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import android.content.res.Configuration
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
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
    Snapdragon("骁龙 7 Gen 3", Icons.Default.Memory),
    AiLab("AI 实验室", Icons.Default.Bolt)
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
    var showLandscapeHome by rememberSaveable { mutableStateOf(true) }
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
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
            if (!isLandscape) {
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
            }
        },
        topBar = {
            if (!isLandscape) TopAppBar(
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
        if (isLandscape && showLandscapeHome) {
            Column(
                modifier = Modifier.fillMaxSize().padding(innerPadding)
            ) {
                LandscapeTopNavigationBar(
                    isHome = true,
                    selectedTab = selectedTab,
                    onHomeClick = { showLandscapeHome = true },
                    onTabClick = { selectedTab = it; showLandscapeHome = false }
                )
                LandscapeGameLauncherScreen(
                    games = games,
                    onLaunchGame = { viewModel.launchGame(it) },
                    onOpenPerformance = { selectedTab = 0; showLandscapeHome = false },
                    onOpenGameManager = { selectedTab = 3; showLandscapeHome = false },
                    onOpenMonitor = { selectedTab = 1; showLandscapeHome = false },
                    onOpenTools = { selectedTab = 2; showLandscapeHome = false },
                    onOpenSnapdragon = { selectedTab = 4; showLandscapeHome = false },
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize().padding(innerPadding)
            ) {
                if (isLandscape) {
                    LandscapeTopNavigationBar(
                        isHome = false,
                        selectedTab = selectedTab,
                        onHomeClick = { showLandscapeHome = true },
                        onTabClick = { selectedTab = it; showLandscapeHome = false }
                    )
                }
                LazyColumn(
                    modifier = (if (isLandscape) Modifier.weight(1f).fillMaxWidth() else Modifier.fillMaxSize())
                        .padding(horizontal = if (isLandscape) 18.dp else 16.dp),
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

                DashTab.AiLab -> {
                    item(key = "ai_experiment_lab") {
                        AiExperimentLabScreen()
                    }
                }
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
@Composable
fun GamingTuningSection(
    isCachedFreezerActive: Boolean,
    onToggleFreezer: () -> Unit,
    isAdaptiveBrightnessOff: Boolean,
    onToggleAdaptiveBrightness: () -> Unit,
    isShowRefreshRateActive: Boolean,
    onToggleShowRefreshRate: () -> Unit
) {
    val activeCount = listOf(
        isCachedFreezerActive,
        isAdaptiveBrightnessOff,
        isShowRefreshRateActive
    ).count { it }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionHeader(
            title = "更多游戏相关设置",
            trailing = "已启用 $activeCount/3 项"
        )

        EasyToggleCard(
            title = "缓存应用冻结",
            description = "更积极地冻结缓存应用（需要安卓 11 或更高版本）。",
            icon = Icons.Default.AcUnit,
            isActive = isCachedFreezerActive,
            onToggle = onToggleFreezer,
            tag = "toggle_cached_freezer",
            status = if (isCachedFreezerActive) "此设备已验证" else null
        )

        EasyToggleCard(
            title = "关闭自动亮度",
            description = "在使用期间保持屏幕亮度固定。",
            icon = Icons.Default.WbSunny,
            isActive = isAdaptiveBrightnessOff,
            onToggle = onToggleAdaptiveBrightness,
            tag = "toggle_adaptive_brightness",
            status = if (isAdaptiveBrightnessOff) "此设备已验证" else null
        )

        EasyToggleCard(
            title = "显示屏幕刷新率",
            description = "显示安卓系统提供的屏幕刷新率信息。",
            icon = Icons.Default.Speed,
            isActive = isShowRefreshRateActive,
            onToggle = onToggleShowRefreshRate,
            tag = "toggle_show_refresh_rate",
            status = if (isShowRefreshRateActive) "此设备已验证" else null
        )
    }
}

/**
 * Advanced rootless tuning: power / thermal / background-process / storage tweaks plus a
 * one-tap "restore my original settings" panic button.
 */
@Composable
fun AdvancedTuningSection(
    isSustainedPerfActive: Boolean,
    onToggleSustainedPerf: () -> Unit,
    isGameDndActive: Boolean,
    onToggleGameDnd: () -> Unit,
    isPhantomProtectionActive: Boolean,
    onTogglePhantom: () -> Unit,
    isBatteryThrottleOff: Boolean,
    onToggleBattery: () -> Unit,
    onKillBackground: () -> Unit,
    onStorageMaintenance: () -> Unit,
    onRestoreDefaults: () -> Unit
) {
    val activeCount = listOf(
        isSustainedPerfActive,
        isGameDndActive,
        isPhantomProtectionActive,
        isBatteryThrottleOff
    ).count { it }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionHeader(
            title = "高级系统调节",
            trailing = "$activeCount/4 active"
        )

        EasyToggleCard(
            title = "设备全局固定性能模式",
            description = "请求设备选择固定的 CPU/GPU 工作档位。这不是最高频率锁定，设备仍可能升温；固件温控保护始终保持启用（需要安卓 11 或更高版本）。",
            icon = Icons.Default.Bolt,
            isActive = isSustainedPerfActive,
            onToggle = onToggleSustainedPerf,
            tag = "toggle_sustained_perf"
        )

        EasyToggleCard(
            title = "后台进程策略（实验性）",
            description = "仅供高级用户使用；可能允许更多后台进程并增加内存压力，不包含在 XZ 一键模式中。",
            icon = Icons.Default.Shield,
            isActive = isPhantomProtectionActive,
            onToggle = onTogglePhantom,
            tag = "toggle_phantom_shield"
        )

        EasyToggleCard(
            title = "关闭省电模式限制（系统级）",
            description = "只调整省电模式和自适应电池策略，不设置 CPU 频率，也不修改温控上限。",
            icon = Icons.Default.BatteryChargingFull,
            isActive = isBatteryThrottleOff,
            onToggle = onToggleBattery,
            tag = "toggle_battery_throttle"
        )

        EasyToggleCard(
            title = "游戏勿扰模式",
            description = "仅启用优先级勿扰，游戏期间减少通知弹窗和横幅打扰。",
            icon = Icons.Default.NotificationsOff,
            isActive = isGameDndActive,
            onToggle = onToggleGameDnd,
            tag = "toggle_game_dnd"
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ActionTile(
                modifier = Modifier.weight(1f),
                title = "清理后台应用",
                subtitle = "清理缓存后台应用",
                icon = Icons.Default.Memory,
                tint = NeonCyan,
                onClick = onKillBackground,
                compact = true
            )
            ActionTile(
                modifier = Modifier.weight(1f),
                title = "存储维护",
                subtitle = "存储整理与应用代码优化",
                icon = Icons.Default.Storage,
                tint = ElectricOrange,
                onClick = onStorageMaintenance,
                compact = true
            )
        }

        ActionTile(
            modifier = Modifier.fillMaxWidth(),
            title = "恢复原始设置",
            subtitle = "将所有已修改设置恢复到操作前保存的原始值。",
            icon = Icons.Default.RestartAlt,
            tint = DangerRed,
            onClick = onRestoreDefaults
        )
    }
}

@Composable
fun ActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    Card(
        modifier = modifier
            .then(if (compact) Modifier.heightIn(min = 88.dp) else Modifier)
            .clip(RoundedCornerShape(18.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, Color(0x12FFFFFF))
    ) {
        if (compact) {
            Column(
                modifier = Modifier.padding(13.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(tint.copy(alpha = 0.13f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(15.dp))
                    }
                    Text(
                        title,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1
                    )
                }
                Text(
                    subtitle,
                    fontSize = 10.5.sp,
                    color = TextMuted,
                    maxLines = 2
                )
            }
        } else {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(tint.copy(alpha = 0.13f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                        maxLines = 1
                    )
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        fontSize = 11.sp,
                        maxLines = 2
                    )
                }
                Icon(
                    Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = TextMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * Reusable Easy-Toggle Card with description, icon, and switch.
 */
@Composable
fun EasyToggleCard(
    title: String,
    description: String,
    icon: ImageVector,
    isActive: Boolean,
    onToggle: () -> Unit,
    tag: String,
    status: String? = null
) {
    HbCard(
        accent = if (isActive) NeonCyan else null,
        onClick = onToggle,
        contentPadding = PaddingValues(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            HbIconBadge(
                icon = icon,
                active = isActive,
                tint = NeonCyan,
                size = 42.dp
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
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
                if (status != null) {
                    Text(
                        text = status,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isActive) NeonGreen else TextMuted,
                        fontSize = 10.sp,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            HbSwitch(
                checked = isActive,
                onCheckedChange = { onToggle() },
                modifier = Modifier.testTag(tag)
            )
        }
    }
}

@Composable
fun ShizukuStatusBanner(
    status: ShizukuManager.ShizukuStatus,
    version: Int,
    onRequestPermission: () -> Unit,
    onOpenGuide: () -> Unit
) {
    val isAuthorized = status == ShizukuManager.ShizukuStatus.AUTHORIZED
    val isRunning = status != ShizukuManager.ShizukuStatus.NOT_RUNNING
    val accent = if (isAuthorized) NeonGreen else DangerRed
    val title = when (status) {
        ShizukuManager.ShizukuStatus.AUTHORIZED -> "Shizuku 已连接"
        ShizukuManager.ShizukuStatus.UNAUTHORIZED -> "需要 Shizuku 授权"
        ShizukuManager.ShizukuStatus.NOT_RUNNING -> "Shizuku 尚未运行"
    }
    val subtitle = if (isAuthorized) {
        "ADB-level privileges active · API v$version"
    } else {
        "Start Shizuku and authorize HyperBoost to use system tuning"
    }

    HbCard(
        accent = accent,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            HbIconBadge(
                icon = if (isAuthorized) Icons.Default.CheckCircle else Icons.Default.Warning,
                active = isAuthorized,
                tint = accent,
                size = 42.dp
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            }
            StatChip(
                label = if (isAuthorized) "已授权" else "需操作",
                color = accent
            )
        }

        if (!isAuthorized) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isRunning) {
                    Button(
                        onClick = onRequestPermission,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("btn_request_shizuku"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NeonCyan,
                            contentColor = DarkBackground
                        )
                    ) {
                        Text("授予权限", fontWeight = FontWeight.Bold)
                    }
                }
                OutlinedButton(
                    onClick = onOpenGuide,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("btn_shizuku_guide")
                ) {
                    Text("设置指南")
                }
            }
        }
    }
}

@Composable
fun LiveTelemetrySection(telemetry: MainViewModel.TelemetryState) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionHeader(
            title = "实时设备性能数据",
            trailing = telemetry.fps?.let { "${it.toInt()} FPS" } ?: "暂无帧率数据"
        )

        val fps = telemetry.fps
        val hz = telemetry.refreshRateHz
        val fpsColor = when {
            fps == null -> TextSecondary
            fps >= hz * 0.9f -> NeonGreen
            fps >= hz * 0.5f -> Color(0xFFFFD54F)
            else -> ElectricOrange
        }
        val jank = telemetry.jankPercentage
        val grey = TextSecondary

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TelemetryCard(Modifier.weight(1f), 125.dp, "实时帧率", Icons.Default.Speed, NeonCyan) {
                Text(
                    text = fps?.let { "${it.toInt()}" } ?: "--",
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontWeight = FontWeight.Black,
                        fontFamily = FontFamily.Monospace
                    ),
                    color = fpsColor
                )
                Text(
                    text = if (fps != null)
                        "1% 低帧率 ${telemetry.onePercentLowFps?.toInt() ?: "--"} · ${hz}Hz 屏幕"
                    else telemetry.statusNote ?: "暂无数据",
                    fontSize = 10.sp,
                    color = grey,
                    maxLines = 2
                )
            }
            TelemetryCard(Modifier.weight(1f), 125.dp, "帧时间", Icons.Default.Timeline, NeonCyan) {
                Text(
                    text = telemetry.frametimeMs?.let { "$it ms" } ?: "--",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    ),
                    color = TextPrimary
                )
                Text(
                    text = jank?.let { "卡顿率：$it%" } ?: "卡顿率：--",
                    fontSize = 11.sp,
                    color = when {
                        jank == null -> grey
                        jank < 5f -> NeonGreen
                        else -> DangerRed
                    }
                )
                Text(
                    text = if (fps != null) "via ${telemetry.frameSource}" else "暂无采样",
                    fontSize = 10.sp,
                    color = grey
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TelemetryCard(Modifier.weight(1f), 120.dp, "CPU / GPU", Icons.Default.Memory, NeonCyan) {
                Text(
                    text = telemetry.cpuUsagePct?.let { "${it.toInt()}% load" } ?: "负载 --",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    color = TextPrimary
                )
                val cpuT = telemetry.cpuTempCelsius?.let { "${it.toInt()}°" } ?: "--"
                val gpuT = telemetry.gpuTempCelsius?.let { "${it.toInt()}°" } ?: "--"
                Text("处理器 $cpuT · 图形处理器 $gpuT", fontSize = 11.sp, color = grey)
                Text(
                    text = telemetry.cpuFrequencySummary?.let { "只读频率 $it" } ?: "处理器频率：无法读取",
                    fontSize = 9.sp,
                    color = grey,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TelemetryCard(Modifier.weight(1f), 120.dp, "MEMORY", Icons.Default.Memory, NeonCyan) {
                Text(
                    text = "${telemetry.ramUsedMb} / ${telemetry.ramTotalMb} MB",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    color = TextPrimary
                )
                val ramFrac = if (telemetry.ramTotalMb > 0)
                    (telemetry.ramUsedMb.toFloat() / telemetry.ramTotalMb.toFloat()).coerceIn(0f, 1f)
                else 0f
                LinearProgressIndicator(
                    progress = { ramFrac },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = if (ramFrac < 0.8f) NeonCyan else DangerRed,
                    trackColor = Color(0x33FFFFFF)
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TelemetryCard(Modifier.weight(1f), 105.dp, "BATTERY / POWER", Icons.Default.DeviceThermostat, ElectricOrange) {
                val bt = telemetry.batteryTempCelsius
                Text(
                    text = bt?.let { "$it°C" } ?: "--",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    ),
                    color = if (bt == null) grey else if (bt < 40f) NeonGreen else DangerRed
                )
                val pw = telemetry.powerDrainMw
                Text(
                    text = when {
                        pw == null -> "功耗不可读取"
                        telemetry.isCharging -> "充电输入 +$pw mW"
                        else -> "当前功耗 $pw mW"
                    },
                    fontSize = 10.sp,
                    color = grey
                )
            }
            TelemetryCard(Modifier.weight(1f), 105.dp, "显示", Icons.Default.Speed, NeonCyan) {
                Text(
                    text = "${hz}Hz",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    ),
                    color = TextPrimary
                )
                Text(text = telemetry.displayResolution, fontSize = 10.sp, color = grey, maxLines = 1)
            }
        }
    }
}

@Composable
private fun TelemetryCard(
    modifier: Modifier,
    height: androidx.compose.ui.unit.Dp,
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier.height(height),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, Color(0x12FFFFFF))
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall.copy(
                        letterSpacing = 0.7.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = TextMuted
                )
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(tint.copy(alpha = 0.13f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
                }
            }
            content()
        }
    }
}

@Composable
fun HudControlsCard(
    isHudRunning: Boolean,
    isCrosshairActive: Boolean,
    isAccessibilityActive: Boolean,
    onToggleHud: () -> Unit,
    onToggleCrosshair: () -> Unit,
    onConfigureCrosshair: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit
) {
    HbCard(contentPadding = PaddingValues(16.dp)) {
            SectionHeader(title = "悬浮窗与系统服务")

            // Telemetry HUD Toggle Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("实时性能悬浮窗", fontWeight = FontWeight.Bold, color = TextPrimary)
                    Text("可拖动查看帧率、帧时间曲线和设备温度。", fontSize = 12.sp, color = TextMuted)
                }
                HbSwitch(
                    checked = isHudRunning,
                    onCheckedChange = { onToggleHud() },
                    modifier = Modifier.testTag("switch_hud_overlay")
                )
            }

            HorizontalDivider(color = Color(0x1FFFFFFF))

            // Crosshair Toggle Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("屏幕中心准星", fontWeight = FontWeight.Bold, color = TextPrimary)
                    Text("为射击类游戏显示屏幕准星悬浮层。", fontSize = 12.sp, color = TextMuted)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(
                        onClick = onConfigureCrosshair,
                        modifier = Modifier.testTag("btn_configure_crosshair")
                    ) {
                        Icon(Icons.Default.Tune, contentDescription = "准星设置", tint = MaterialTheme.colorScheme.primary)
                    }
                    HbSwitch(
                        checked = isCrosshairActive,
                        onCheckedChange = { onToggleCrosshair() },
                        modifier = Modifier.testTag("switch_crosshair")
                    )
                }
            }

            HorizontalDivider(color = Color(0x1FFFFFFF))

            // Permissions helper buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenOverlaySettings,
                    modifier = Modifier.weight(1f).testTag("btn_overlay_permission")
                ) {
                    Text("悬浮窗权限", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = onOpenAccessibilitySettings,
                    modifier = Modifier.weight(1f).testTag("btn_accessibility_service")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (isAccessibilityActive) NeonGreen else DangerRed)
                        )
                        Text("游戏识别服务", fontSize = 12.sp)
                    }
                }
            }
        }
}

@Composable
fun GameLauncherSection(
    games: List<MainViewModel.GameProfile>,
    onLaunchGame: (MainViewModel.GameProfile) -> Unit,
    onToggleGameOpt: (MainViewModel.GameProfile) -> Unit,
    onCompileShaders: (MainViewModel.GameProfile) -> Unit,
    onConfigureGameMode: (MainViewModel.GameProfile) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionHeader(
            title = "游戏档案",
            trailing = "${games.size} apps"
        )

        if (games.isEmpty()) {
            HbCard(contentPadding = PaddingValues(24.dp)) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text("此设备尚未识别到游戏。", color = TextSecondary)
                }
            }
        } else {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(games) { game ->
                    GameCard(
                        game = game,
                        onLaunch = { onLaunchGame(game) },
                        onToggleOpt = { onToggleGameOpt(game) },
                        onCompile = { onCompileShaders(game) },
                        onConfigureGameMode = { onConfigureGameMode(game) }
                    )
                }
            }
        }
    }
}

@Composable
fun GameCard(
    game: MainViewModel.GameProfile,
    onLaunch: () -> Unit,
    onToggleOpt: () -> Unit,
    onCompile: () -> Unit,
    onConfigureGameMode: () -> Unit
) {
    val modeLabel = when (game.gameMode) {
        "performance" -> "性能优先"
        "standard" -> "标准"
        "battery" -> "省电"
        else -> "系统默认"
    }
    val statusText = when {
        game.isCompiled -> "应用代码预编译完成"
        game.isOptimized -> "已加入游戏白名单"
        else -> "普通配置"
    }
    val statusColor = when {
        game.isCompiled -> NeonGreen
        game.isOptimized -> NeonCyan
        else -> TextSecondary
    }
    Card(
        modifier = Modifier
            .width(176.dp)
            .height(218.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = if (game.isOptimized) {
            BorderStroke(1.dp, Brush.verticalGradient(listOf(NeonCyan.copy(alpha = 0.75f), NeonGreen.copy(alpha = 0.45f))))
        } else {
            BorderStroke(1.dp, Color(0x12FFFFFF))
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(13.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                if (game.icon != null) {
                    val bitmap = remember(game.icon) {
                        game.icon.toBitmap(96, 96).asImageBitmap()
                    }
                    Image(
                        bitmap = bitmap,
                        contentDescription = game.appName,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .border(1.dp, Color(0x10FFFFFF), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.SportsEsports, contentDescription = null, tint = TextSecondary)
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onConfigureGameMode,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            Icons.Default.Tune,
                            contentDescription = "游戏性能模式",
                            tint = TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    HbSwitch(
                        checked = game.isOptimized,
                        onCheckedChange = { onToggleOpt() }
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = game.appName,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    color = TextPrimary
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Text(
                        text = "$statusText · $modeLabel",
                        fontSize = 10.sp,
                        color = statusColor,
                        maxLines = 1
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = onCompile,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(0.dp),
                    border = BorderStroke(1.dp, Color(0x1FFFFFFF))
                ) {
                    Text("预编译应用代码", fontSize = 10.sp, color = TextSecondary)
                }

                Button(
                    onClick = onLaunch,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NeonCyan,
                        contentColor = DarkBackground
                    )
                ) {
                    Text("启动游戏", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun GameModeDialog(
    game: MainViewModel.GameProfile,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    val modes = listOf(
        "performance" to "性能优先",
        "standard" to "标准",
        "battery" to "省电"
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("游戏性能模式") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(game.appName, fontWeight = FontWeight.Bold)
                Text(
                    "需要安卓 12 或更新版本。仅当该游戏加入白名单并进入前台时应用；实际支持情况取决于设备厂商。",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    modes.forEach { (id, label) ->
                        FilterChip(
                            selected = game.gameMode == id,
                            onClick = {
                                onSelect(id)
                                onDismiss()
                            },
                            label = { Text(label) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
fun CrosshairConfigDialog(
    viewModel: MainViewModel,
    onDismiss: () -> Unit
) {
    val currentColorHex by viewModel.crosshairColorHex.collectAsState()
    val currentSize by viewModel.crosshairSizeDp.collectAsState()
    val currentStroke by viewModel.crosshairStrokeDp.collectAsState()

    var selectedColor by remember { mutableStateOf(currentColorHex) }
    var selectedSize by remember { mutableStateOf(currentSize) }
    var selectedStroke by remember { mutableStateOf(currentStroke) }

    val presetColors = listOf(
        0xFF00E5FF.toInt(), // Cyan
        0xFF00E676.toInt(), // Green
        0xFFFF5252.toInt(), // Red
        0xFFFFD600.toInt(), // Yellow
        0xFFFFFFFF.toInt()  // White
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("准星悬浮窗设置") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                // Color Picker Row
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("准星颜色", fontSize = 12.sp, color = TextMuted)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        presetColors.forEach { color ->
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color(color))
                                    .border(
                                        width = if (selectedColor == color) 3.dp else 1.dp,
                                        color = if (selectedColor == color) TextPrimary else Color.Transparent,
                                        shape = CircleShape
                                    )
                                    .clickable { selectedColor = color }
                            )
                        }
                    }
                }

                // Size Slider
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("准星大小：${selectedSize} dp", fontSize = 12.sp, color = TextMuted)
                    Slider(
                        value = selectedSize.toFloat(),
                        onValueChange = { selectedSize = it.toInt() },
                        valueRange = 16f..48f,
                        steps = 7
                    )
                }

                // Stroke Slider
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("线条粗细：${selectedStroke} dp", fontSize = 12.sp, color = TextMuted)
                    Slider(
                        value = selectedStroke.toFloat(),
                        onValueChange = { selectedStroke = it.toInt() },
                        valueRange = 1f..6f,
                        steps = 4
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    viewModel.updateCrosshairSettings(selectedColor, selectedSize, selectedStroke)
                    onDismiss()
                }
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun AdbGuideDialog(onDismiss: () -> Unit) {
    val steps = listOf(
        "1. 从应用商店或 Shizuku 官方页面安装 Shizuku。",
        "2. 打开系统设置中的“关于手机”，连续点击“版本号”以开启开发者选项。",
        "3. 进入开发者选项，开启无线调试，并保持 Wi-Fi 连接。",
        "4. 打开 Shizuku，按照无线调试页面的步骤使用配对码完成配对。",
        "5. 在 Shizuku 中通过无线调试启动服务。",
        "6. 返回本应用，点击顶部刷新按钮，再点击“授予权限”。"
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Shizuku 快速设置指南") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "需要安卓 11 或更新版本，无需电脑。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NeonCyan
                )
                steps.forEach { step ->
                    Text(step, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                Text(
                    "手机重启后，可能需要重新启动 Shizuku 服务。",
                    style = MaterialTheme.typography.bodySmall,
                    color = NeonGreen
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("知道了")
            }
        }
    )
}
// XZ_LANDSCAPE_TOP_NAV_AI_LAB_V2
@Composable
private fun LandscapeTopNavigationBar(
    isHome: Boolean,
    selectedTab: Int,
    onHomeClick: () -> Unit,
    onTabClick: (Int) -> Unit
) {
    val compact = LocalConfiguration.current.screenHeightDp < 430
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (compact) 48.dp else 56.dp)
            .background(Color(0xE8181A1F))
            .padding(horizontal = if (compact) 10.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 10.dp)
    ) {
        Row(
            modifier = Modifier.width(if (compact) 112.dp else 136.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Image(
                painter = painterResource(id = com.hyperboost.engine.R.drawable.hyperboost_launcher_icon),
                contentDescription = "XZ 模式图标",
                modifier = Modifier.size(if (compact) 30.dp else 34.dp).clip(RoundedCornerShape(10.dp))
            )
            Text(
                "XZ 模式",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = if (compact) 14.sp else 16.sp,
                maxLines = 1
            )
        }
        Surface(
            modifier = Modifier.height(if (compact) 34.dp else 38.dp).clickable(onClick = onHomeClick),
            shape = RoundedCornerShape(12.dp),
            color = if (isHome) Color(0xFF4A382B) else Color.Transparent
        ) {
            Row(
                modifier = Modifier.padding(horizontal = if (compact) 9.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Default.Home, contentDescription = null, tint = if (isHome) Color(0xFFFFB46F) else TextMuted, modifier = Modifier.size(18.dp))
                Text("游戏空间", color = if (isHome) Color.White else TextSecondary, fontSize = if (compact) 11.sp else 12.sp, maxLines = 1)
            }
        }
        Row(
            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DashTab.entries.forEachIndexed { index, tab ->
                val selected = !isHome && selectedTab == index
                Surface(
                    modifier = Modifier.height(if (compact) 34.dp else 38.dp).clickable { onTabClick(index) },
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) Color(0xFF263A43) else Color.Transparent
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = if (compact) 8.dp else 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(tab.icon, contentDescription = null, tint = if (selected) NeonCyan else TextMuted, modifier = Modifier.size(17.dp))
                        Text(
                            tab.label,
                            color = if (selected) Color.White else TextSecondary,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            fontSize = if (compact) 10.sp else 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        Text("7.3", color = Color.White.copy(alpha = 0.42f), fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
private fun LandscapeGameLauncherScreen(
    games: List<MainViewModel.GameProfile>,
    onLaunchGame: (MainViewModel.GameProfile) -> Unit,
    onOpenPerformance: () -> Unit,
    onOpenGameManager: () -> Unit,
    onOpenMonitor: () -> Unit,
    onOpenTools: () -> Unit,
    onOpenSnapdragon: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedPackage by rememberSaveable { mutableStateOf<String?>(null) }
    var searchText by rememberSaveable { mutableStateOf("") }
    val visibleGames = remember(games, searchText) {
        if (searchText.isBlank()) games
        else games.filter { it.appName.contains(searchText.trim(), ignoreCase = true) }
    }
    // When a search is active, never leave the launch button pointing at a hidden game.
    val selectedGame = visibleGames.firstOrNull { it.packageName == selectedPackage }
        ?: visibleGames.firstOrNull()
    val heroBitmap = remember(selectedGame?.packageName, selectedGame?.icon) {
        selectedGame?.icon?.toBitmap(640, 640)?.asImageBitmap()
    }
    val compactLandscape = LocalConfiguration.current.screenHeightDp < 430

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF24170F), Color(0xFF33251F), Color(0xFF17191D))
                )
            )
            .padding(horizontal = if (compactLandscape) 14.dp else 20.dp, vertical = if (compactLandscape) 6.dp else 10.dp),
        verticalArrangement = Arrangement.spacedBy(if (compactLandscape) 8.dp else 11.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(if (compactLandscape) 50.dp else 58.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.width(if (compactLandscape) 104.dp else 118.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(17.dp))
                        .background(Color.White.copy(alpha = 0.15f))
                        .clickable(onClick = onOpenGameManager),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.SportsEsports, contentDescription = "游戏管理", tint = Color.White, modifier = Modifier.size(29.dp))
                }
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(17.dp))
                        .background(Color.White.copy(alpha = 0.15f))
                        .clickable(onClick = onOpenPerformance),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.GridView, contentDescription = "游戏设置", tint = Color.White, modifier = Modifier.size(27.dp))
                }
            }
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(visibleGames, key = { it.packageName }) { game ->
                    val bitmap = remember(game.packageName, game.icon) {
                        game.icon?.toBitmap(128, 128)?.asImageBitmap()
                    }
                    Column(
                        modifier = Modifier
                            .width(66.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { selectedPackage = game.packageName }
                            .background(if (selectedGame?.packageName == game.packageName) Color.White.copy(alpha = 0.16f) else Color.Transparent)
                            .padding(horizontal = 5.dp, vertical = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        if (bitmap != null) {
                            Image(bitmap, contentDescription = game.appName, modifier = Modifier.size(42.dp).clip(RoundedCornerShape(11.dp)))
                        } else {
                            Box(Modifier.size(42.dp).clip(RoundedCornerShape(11.dp)).background(Color.White.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.SportsEsports, contentDescription = null, tint = Color.White)
                            }
                        }
                        Text(game.appName, color = Color.White.copy(alpha = 0.86f), fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            OutlinedTextField(
                value = searchText,
                onValueChange = { searchText = it },
                modifier = Modifier.width(220.dp),
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = "搜索游戏", tint = Color.White.copy(alpha = 0.68f)) },
                placeholder = { Text("搜索游戏", color = Color.White.copy(alpha = 0.48f), fontSize = 13.sp) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedContainerColor = Color.White.copy(alpha = 0.10f),
                    unfocusedContainerColor = Color.White.copy(alpha = 0.08f),
                    focusedBorderColor = Color.White.copy(alpha = 0.35f),
                    unfocusedBorderColor = Color.White.copy(alpha = 0.12f),
                    cursorColor = Color.White
                )
            )
            Box(
                modifier = Modifier.size(if (compactLandscape) 36.dp else 42.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.42f)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = com.hyperboost.engine.R.drawable.hyperboost_launcher_icon),
                    contentDescription = "XZ 模式头像",
                    modifier = Modifier.size(if (compactLandscape) 29.dp else 34.dp).clip(CircleShape)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().height(if (compactLandscape) 72.dp else 88.dp),
            horizontalArrangement = Arrangement.spacedBy(if (compactLandscape) 8.dp else 12.dp)
        ) {
            LandscapeFeatureCard(
                modifier = Modifier.weight(1f),
                title = "游戏设置",
                subtitle = "性能调节与模式配置",
                icon = Icons.Default.BarChart,
                onClick = onOpenPerformance
            )
            LandscapeFeatureCard(
                modifier = Modifier.weight(1f),
                title = "游戏加速",
                subtitle = "管理白名单与启动游戏",
                icon = Icons.Default.RocketLaunch,
                onClick = onOpenGameManager
            )
            LandscapeFeatureCard(
                modifier = Modifier.weight(1.12f),
                title = "实时监控与工具",
                subtitle = "帧率、温度与游戏辅助",
                icon = Icons.Default.Tune,
                onClick = onOpenMonitor
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(if (compactLandscape) 8.dp else 12.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1.72f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(26.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF615044), Color(0xFF302722), Color(0xFF202126))
                        )
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(26.dp))
            ) {
                if (heroBitmap != null) {
                    Image(
                        bitmap = heroBitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(alpha = 0.48f)
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    Color(0xF51A1410),
                                    Color(0xB51A1410),
                                    Color(0x531A1410),
                                    Color(0xB51A1410)
                                )
                            )
                        )
                )
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = if (compactLandscape) 14.dp else 22.dp, vertical = if (compactLandscape) 8.dp else 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("XZ 游戏空间 · 当前选中", color = Color.White.copy(alpha = 0.76f), fontSize = 12.sp)
                        Text(
                            selectedGame?.appName ?: "还没有添加游戏",
                            color = Color.White,
                            fontSize = if (compactLandscape) 20.sp else 25.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            when {
                                selectedGame == null -> "前往游戏管理，添加你想启动的游戏。"
                                selectedGame.isOptimized -> "已加入白名单 · 仅在该游戏处于前台时应用游戏级策略。"
                                else -> "普通启动 · 加入白名单后才会启用游戏专属策略。"
                            },
                            color = Color.White.copy(alpha = 0.69f),
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (selectedGame != null) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = Color.White.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f))
                            ) {
                                Text(
                                    if (selectedGame.isOptimized) "白名单已启用" else "普通启动模式",
                                    color = Color.White.copy(alpha = 0.92f),
                                    fontSize = 10.sp,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                    Button(
                        onClick = { selectedGame?.let(onLaunchGame) ?: onOpenGameManager() },
                        enabled = true,
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFE7A36B),
                            contentColor = Color(0xFF21160F),
                            disabledContainerColor = Color.Gray.copy(alpha = 0.35f)
                        ),
                        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 16.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(7.dp))
                        Text(if (selectedGame == null) "管理游戏" else "启动游戏", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Column(
                modifier = Modifier.weight(0.92f).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LandscapeSideCard(
                    modifier = Modifier.weight(1f),
                    title = "骁龙 7 Gen 3",
                    subtitle = "专属性能中心",
                    icon = Icons.Default.Memory,
                    onClick = onOpenSnapdragon
                )
                LandscapeSideCard(
                    modifier = Modifier.weight(1f),
                    title = "游戏工具",
                    subtitle = "悬浮窗与辅助设置",
                    icon = Icons.Default.SportsEsports,
                    onClick = onOpenTools
                )
            }
        }
    }
}

@Composable
private fun LandscapeFeatureCard(
    modifier: Modifier = Modifier,
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier.fillMaxHeight().clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        color = Color.White.copy(alpha = 0.105f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f))
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, color = Color.White, fontSize = if (LocalConfiguration.current.screenHeightDp < 430) 13.sp else 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = Color.White.copy(alpha = 0.62f), fontSize = if (LocalConfiguration.current.screenHeightDp < 430) 9.sp else 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(icon, contentDescription = null, tint = Color.White.copy(alpha = 0.46f), modifier = Modifier.size(30.dp))
        }
    }
}

@Composable
private fun LandscapeSideCard(
    modifier: Modifier = Modifier,
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        color = Color.White.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f))
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(icon, contentDescription = null, tint = Color.White.copy(alpha = 0.66f), modifier = Modifier.size(28.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(subtitle, color = Color.White.copy(alpha = 0.58f), fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun AiExperimentLabScreen() {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("AI 实验室", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            Text("三角洲行动 · 前瞻研究方案。下列功能当前均未实现，不会在后台采集游戏数据或接管操作。", color = TextMuted, fontSize = 12.sp)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AiResearchCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.Headphones,
                title = "AI 实时听脚步 · 预测动向",
                summary = "未来可研究",
                details = "规划方向：在获得合规音频输入后，尝试识别脚步声线索并给出带置信度的方向提示。需要音频采集许可、游戏兼容性验证和专用识别模型；当前未接入。"
            )
            AiResearchCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.SportsEsports,
                title = "AI 实时接管",
                summary = "未来可研究",
                details = "规划方向：仅在游戏明确提供自动化接口且规则允许的前提下研究辅助操作。涉及游戏输入控制、授权和反作弊兼容；当前没有控制代码，不会自动操作游戏。"
            )
            AiResearchCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.Visibility,
                title = "AI 判断对方装备 / 武器",
                summary = "未来可研究",
                details = "规划方向：对玩家明确提供或允许分析的画面做可见装备识别。需要视觉模型和大量标注数据；只能判断画面中可见的信息，不能推断遮挡或未显示的装备。当前未接入。"
            )
        }
        AiFrameSimulationPlanCard()
    }
}

@Composable
private fun AiResearchCard(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    title: String,
    summary: String,
    details: String
) {
    Card(
        modifier = modifier.heightIn(min = 150.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1C2631)),
        border = BorderStroke(1.dp, Color(0x224DD7F5))
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Icon(icon, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(20.dp))
                Surface(color = Color(0x332DAA72), shape = RoundedCornerShape(50)) {
                    Text("暂未实现", color = Color(0xFF86DDB2), fontSize = 9.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                }
            }
            Text(title, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(summary, color = Color(0xFFFFC17E), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            Text(details, color = TextSecondary, fontSize = 11.sp, lineHeight = 16.sp)
        }
    }
}

@Composable
private fun AiFrameSimulationPlanCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF202B36)),
        border = BorderStroke(1.dp, Color(0x3357D9F2))
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.Speed, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(25.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("AI 模拟帧率", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("帧率稳定方案 · 目前仅接入规划说明", color = TextMuted, fontSize = 11.sp)
                }
                Surface(color = Color(0x334E9DD1), shape = RoundedCornerShape(50)) {
                    Text("未启用", color = Color(0xFF9BCDF1), fontSize = 10.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                }
            }
            Text(
                "设计目标：当实时帧率低于本局稳定帧率基线时，先识别卡顿原因，再请求系统为当前白名单游戏提供合适的调度支持。",
                color = TextSecondary,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AiFrameStep(Modifier.weight(1f), "01", "监测帧时间", "计算滚动平均 FPS、1% Low 与卡顿幅度")
                AiFrameStep(Modifier.weight(1f), "02", "分析瓶颈", "区分温控、CPU / GPU 负载和游戏限帧")
                AiFrameStep(Modifier.weight(1f), "03", "请求支持", "仅对当前白名单前台游戏申请系统性能提示")
            }
            Text(
                "重要限制：XZ 应用不能凭空补出游戏没有渲染的帧，也不能从另一个应用外部强制抬高真实 FPS。真正插帧需要游戏、系统或 GPU 厂商提供支持；本功能尚未实现，不会伪报帧率。",
                color = Color(0xFFFFC17E),
                fontSize = 11.sp,
                lineHeight = 16.sp
            )
        }
    }
}

@Composable
private fun AiFrameStep(modifier: Modifier = Modifier, number: String, title: String, detail: String) {
    Column(
        modifier = modifier.clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.045f)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(number, color = NeonCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Text(title, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(detail, color = TextMuted, fontSize = 10.sp, lineHeight = 14.sp)
    }
}
